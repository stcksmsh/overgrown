// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants

import android.app.Application
import android.content.Context
import com.kostavukicevic.plants.caredb.CareDb
import com.kostavukicevic.plants.data.AndroidStorage
import com.kostavukicevic.plants.data.DbResponseStore
import com.kostavukicevic.plants.data.Garden
import com.kostavukicevic.plants.data.GardenDao
import com.kostavukicevic.plants.data.Settings
import com.kostavukicevic.plants.notify.Homecoming
import com.kostavukicevic.plants.notify.Notifier
import com.kostavukicevic.plants.notify.Scheduler
import com.kostavukicevic.plants.ui.StepTicks
import com.kostavukicevic.plants.weather.FetchResult
import com.kostavukicevic.plants.weather.HttpResponse
import com.kostavukicevic.plants.weather.HttpTransport
import com.kostavukicevic.plants.weather.MetNorway
import com.kostavukicevic.plants.weather.OpenMeteo
import com.kostavukicevic.plants.weather.WeatherService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.cancel
import kotlinx.coroutines.job
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.datetime.TimeZone
import java.net.HttpURLConnection
import java.net.URL
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

class OvergrownApp : Application() {
    lateinit var graph: Graph
        private set

    override fun onCreate() {
        super.onCreate()
        graph = Graph(this)
        Notifier.createChannels(this)
    }

    /**
     * Never called on a device. Robolectric calls it when a test ends, before it tears the context down, so work a
     * test started in [Graph.scope] finishes here instead of touching a torn-down context during the next test.
     */
    override fun onTerminate() {
        if (::graph.isInitialized) graph.finishWork(10.seconds)
        super.onTerminate()
    }
}

val Context.graph: Graph get() = (applicationContext as OvergrownApp).graph

/** The app's objects, created once. */
class Graph(context: Context) {
    val settings: Settings = AndroidStorage.settings(context)
    private val db = AndroidStorage.database(context)
    private val now = { Clock.System.now() }
    private val zone = { TimeZone.currentSystemDefault() }
    val openMeteo = OpenMeteo(UrlTransport, DbResponseStore(db.dao()), now)
    /** From the package, which takes it from the static literal in app/build.gradle.kts. */
    val versionName: String = context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "unknown"
    private val metNorway = MetNorway(UrlTransport, DbResponseStore(db.dao()), now, versionName, TimeZone.currentSystemDefault())

    /** The compiled care database shipped as an asset. Only reviewed entries are in it. */
    val careDb: CareDb? by lazy {
        runCatching { context.assets.open("caredb.json").bufferedReader().use { CareDb.parse(it.readText()) } }
            .onFailure { android.util.Log.e("Overgrown", "care database asset unreadable", it) }
            .getOrNull()
    }

    val garden = Garden(db, settings, WeatherService(openMeteo, metNorway, settings), openMeteo, { careDb }, now, zone, AndroidStorage.photos(context))
    val scheduler = Scheduler(context.applicationContext, this)
    val homecoming = Homecoming(context.applicationContext, this)

    /** For replaying days already past, which [Garden] does not offer. */
    internal val dao: GardenDao get() = db.dao()

    /**
     * Where writes and rescheduling run, so leaving a screen does not cancel them halfway (D76). One at a time, as
     * on the main thread the screens' own scopes use, so writes started in order start in order. A failure is not
     * caught here: it ends the app as it did from a screen's scope.
     */
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default.limitedParallelism(1))

    /**
     * Waits for the work in [scope], then cancels it. Only for an emulated process's end ([OvergrownApp.onTerminate]):
     * it blocks the calling thread. Work still running after [timeout] is cancelled and reported as an error.
     */
    internal fun finishWork(timeout: Duration) = runBlocking {
        val finished = withTimeoutOrNull(timeout) {
            // Work can start more work, so wait until none is left.
            while (true) {
                val work = scope.coroutineContext.job.children.toList()
                if (work.isEmpty()) break
                work.joinAll()
            }
        }
        scope.cancel()
        check(finished != null) { "work in the app scope still running $timeout after the test ended" }
    }

    /**
     * [block] in [scope], awaited, for a screen that acts on the result (a message, navigating away). A caller that
     * is cancelled stops waiting while [block] goes on; a failure no caller will see then is logged.
     */
    suspend fun <T> outlive(block: suspend () -> T): T {
        val work = scope.async { block() }
        try {
            return work.await()
        } catch (e: CancellationException) {
            work.invokeOnCompletion { t -> if (t != null && t !is CancellationException) android.util.Log.e("Overgrown", "write failed after its screen was left", t) }
            throw e
        }
    }

    /** Bumped after any change, so screens recompute. */
    val changes = kotlinx.coroutines.flow.MutableStateFlow(0)
    // Called from the app scope's thread, the main thread and workers; value++ could lose a bump.
    fun changed() { changes.update { it + 1 } }

    /** The bring-in steps ticked per plant (D110). In memory only: not stored and not in the export. */
    val bringInTicks = MutableStateFlow(emptyMap<Long, StepTicks>())

    private val fetchCount = MutableStateFlow(0)
    private val lastFetchFailed = MutableStateFlow(false)

    /**
     * True while a weather fetch started through [refreshWeather] runs, so Today can say so whoever started it.
     * Derived from one counter, so two overlapping fetches end once both have. Unconfined keeps it in step with the count.
     */
    val fetching: StateFlow<Boolean> = fetchCount.map { it > 0 }
        .stateIn(CoroutineScope(SupervisorJob() + Dispatchers.Unconfined), SharingStarted.Eagerly, false)

    /** The last finished fetch through [refreshWeather] got no forecast anywhere and a request failed. */
    val fetchFailed: StateFlow<Boolean> = lastFetchFailed

    /** [Garden.refreshWeather], counted in [fetching]. A cancelled fetch did not fail, so it leaves [fetchFailed] as it was. */
    suspend fun refreshWeather(foreground: Boolean): Map<Long, FetchResult> {
        fetchCount.update { it + 1 }
        try {
            return garden.refreshWeather(foreground).also { lastFetchFailed.value = failedEverywhere(it) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            lastFetchFailed.value = true
            throw e
        } finally {
            fetchCount.update { it - 1 }
        }
    }

    /** A rate limit or a fresh cache is not a failure. */
    private fun failedEverywhere(results: Map<Long, FetchResult>): Boolean =
        results.values.any { it is FetchResult.Failed } && results.values.none { it is FetchResult.Fresh || it is FetchResult.Cached }
}

/** HttpURLConnection, from the platform: no HTTP library needed. */
object UrlTransport : HttpTransport {
    override suspend fun get(url: String, headers: Map<String, String>): HttpResponse = withContext(Dispatchers.IO) {
        val conn = URL(url).openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 15_000
            conn.readTimeout = 30_000
            conn.useCaches = false
            headers.forEach { (k, v) -> conn.setRequestProperty(k, v) }
            val status = conn.responseCode
            val body = (if (status in 200..299) conn.inputStream else conn.errorStream)?.bufferedReader()?.use { it.readText() } ?: ""
            val responseHeaders = conn.headerFields.filterKeys { it != null }.mapKeys { it.key.lowercase() }.mapValues { it.value.firstOrNull() ?: "" }
            HttpResponse(status, responseHeaders, body)
        } finally {
            conn.disconnect()
        }
    }
}
