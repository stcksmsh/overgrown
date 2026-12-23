// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.ui

import android.app.Application
import android.content.ComponentName
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.room.Room
import androidx.sqlite.driver.AndroidSQLiteDriver
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.WorkManager
import com.kostavukicevic.plants.App
import com.kostavukicevic.plants.Graph
import com.kostavukicevic.plants.R
import com.kostavukicevic.plants.UrlTransport
import com.kostavukicevic.plants.data.DbResponseStore
import com.kostavukicevic.plants.data.Garden
import com.kostavukicevic.plants.data.GardenDao
import com.kostavukicevic.plants.data.GardenDb
import com.kostavukicevic.plants.data.PlaceEntity
import com.kostavukicevic.plants.data.PlantEntity
import com.kostavukicevic.plants.graph
import com.kostavukicevic.plants.ui.theme.OvergrownTheme
import com.kostavukicevic.plants.weather.MetNorway
import com.kostavukicevic.plants.weather.WeatherService
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.io.File
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Method
import java.lang.reflect.Proxy
import kotlin.time.Clock

/** Home and its back stack, the top-bar menu, delete with Undo, and opening a plant from a notification, against a real database. */
@RunWith(RobolectricTestRunner::class)
class NavigationTest {

    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(RegisterHostActivity()).around(compose)

    private lateinit var g: Graph

    @Before
    fun setUp() {
        g = useTestDatabase()
    }

    private fun s(id: Int, vararg args: Any) = compose.activity.getString(id, *args)
    private fun start(openPlant: Long? = null) = compose.setContent { OvergrownTheme { App(openPlant) } }
    private fun back() = compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }

    /** A screen shows its name once, in the top bar; there are no tabs to show it again (D128). */
    private fun assertOn(title: Int) {
        compose.waitForIdle()
        compose.onAllNodesWithText(s(title)).assertCountEquals(1)
        compose.onAllNodes(isTab).assertCountEquals(0)
    }

    private fun waitFor(text: String, description: Boolean = false) =
        compose.waitUntil(5_000) { compose.onAllNodes(if (description) hasContentDescription(text) else hasText(text)).fetchSemanticsNodes().isNotEmpty() }

    private fun openMenu(item: Int) {
        compose.onNodeWithContentDescription(s(R.string.top_menu)).performClick()
        compose.onNodeWithText(s(item)).performClick()
    }

    @Test
    fun backFromAPushedScreenGoesHomeAndBackFromHomeLeaves() {
        start()
        assertOn(R.string.today_title)
        openMenu(R.string.places_title)
        waitFor(s(R.string.places_empty))
        assertOn(R.string.places_title)
        back()
        assertOn(R.string.today_title)
        assertFalse(compose.activity.isFinishing)
        back()
        assertTrue(compose.activity.isFinishing)
    }

    @Test
    fun homeAndStackSurviveStateRestore() {
        val restore = StateRestorationTester(compose)
        restore.setContent { OvergrownTheme { App(null) } }
        openMenu(R.string.places_title)
        waitFor(s(R.string.places_empty))

        restore.emulateSavedInstanceStateRestore()
        waitFor(s(R.string.places_empty))
        assertOn(R.string.places_title)
        back()
        assertOn(R.string.today_title)
        assertFalse("home is still under the pushed screen", compose.activity.isFinishing)
    }

    @Test
    fun placesAndSettingsOpenFromTheTopBarOnHome() {
        start()
        assertOn(R.string.today_title)

        openMenu(R.string.places_title)
        compose.onNodeWithText(s(R.string.places_title)).assertExists()
        waitFor(s(R.string.places_empty))
        compose.onAllNodes(isTab).assertCountEquals(0)
        back()
        assertOn(R.string.today_title)

        openMenu(R.string.settings)
        compose.onNodeWithText(s(R.string.about_title)).assertExists()
        compose.onAllNodes(isTab).assertCountEquals(0)
        back()
        assertOn(R.string.today_title)
    }

    @Test
    fun deletingAPlantFromItsScreenRemovesItAndItsEvents() {
        val fern = plant(g, "Fern", place(g, "Hall"))
        runBlocking { g.garden.watered(fern, ranOutOfBottom = false) }
        start(fern)
        waitFor(s(R.string.delete))

        compose.onNodeWithText(s(R.string.delete)).performScrollTo().performClick()
        assertNotNull("deleted before the confirm", runBlocking { g.garden.plant(fern) })
        compose.onNode(hasText(s(R.string.delete)) and hasAnyAncestor(isDialog())).performClick()
        compose.waitUntil(5_000) { runBlocking { g.garden.plant(fern) == null } }
        assertTrue(runBlocking { g.garden.events(fern).first().isEmpty() })
        assertOn(R.string.today_title)
        compose.onNodeWithText("Fern").assertDoesNotExist()
    }

    @Test
    fun aSecondDeleteCommitsTheFirst() {
        val shed = place(g, "Shed")
        val attic = place(g, "Attic")
        start()
        openMenu(R.string.places_title)
        waitFor(s(R.string.delete_named, "Shed"), description = true)

        compose.onNodeWithContentDescription(s(R.string.delete_named, "Shed")).performClick()
        compose.onNodeWithContentDescription(s(R.string.delete_named, "Attic")).performClick()
        compose.waitUntil(5_000) { runBlocking { g.garden.place(shed) == null } }
        compose.onNodeWithText(s(R.string.deleted, "Attic")).assertExists()
        assertNotNull(runBlocking { g.garden.place(attic) })
    }

    @Test
    fun undoKeepsAnEmptyPlace() {
        val shed = place(g, "Shed")
        start()
        openMenu(R.string.places_title)
        val delete = s(R.string.delete_named, "Shed")
        waitFor(delete, description = true)

        compose.onNodeWithContentDescription(delete).performClick()
        compose.onNodeWithContentDescription(delete).assertDoesNotExist()
        compose.onNodeWithText(s(R.string.undo)).performClick()
        waitFor(delete, description = true)

        compose.mainClock.advanceTimeBy(SNACKBAR_GONE)
        compose.waitForIdle()
        assertNotNull(runBlocking { g.garden.place(shed) })
    }

    @Test
    fun withoutUndoAnEmptyPlaceIsDeletedWhenTheSnackbarGoes() {
        val shed = place(g, "Shed")
        start()
        openMenu(R.string.places_title)
        val delete = s(R.string.delete_named, "Shed")
        waitFor(delete, description = true)

        compose.onNodeWithContentDescription(delete).performClick()
        compose.mainClock.advanceTimeBy(SNACKBAR_GONE)
        compose.waitUntil(5_000) { runBlocking { g.garden.place(shed) == null } }
    }

    @Test
    fun aPlaceInUseIsNotDeletedAndItsPlantsAreNamed() {
        val hall = place(g, "Hall")
        plant(g, "Fern", hall)
        plant(g, "Boris", hall)
        start()
        openMenu(R.string.places_title)
        val delete = s(R.string.delete_named, "Hall")
        waitFor(delete, description = true)

        compose.onNodeWithContentDescription(delete).performClick()
        compose.onNodeWithText(s(R.string.place_in_use, "Hall", "Boris, Fern")).assertExists()
        compose.onNodeWithText(s(R.string.undo)).assertDoesNotExist()
        compose.onNodeWithContentDescription(delete).assertExists()

        compose.mainClock.advanceTimeBy(SNACKBAR_GONE)
        compose.waitForIdle()
        runBlocking {
            assertNotNull(g.garden.place(hall))
            assertEquals(2, g.garden.plants.first().size)
        }
    }

    @Test
    fun aSpotWithAPlantInsideForTheWinterIsNotDeletedAndThePlantIsNamed() {
        val boris = plant(g, "Boris", outdoorPlace("Balcony"))
        val hall = place(g, "Hall")
        runBlocking { g.garden.broughtInside(boris, hall) }
        start()
        openMenu(R.string.places_title)
        val delete = s(R.string.delete_named, "Hall")
        waitFor(delete, description = true)

        compose.onNodeWithContentDescription(delete).performClick()
        compose.onNodeWithText(s(R.string.place_in_use, "Hall", "Boris")).assertExists()
        compose.onNodeWithText(s(R.string.undo)).assertDoesNotExist()
        compose.mainClock.advanceTimeBy(SNACKBAR_GONE)
        compose.waitForIdle()
        compose.onNodeWithContentDescription(delete).assertExists()
        assertNotNull(runBlocking { g.garden.place(hall) })
    }

    @Test
    fun aPlantThatGoesInWhileTheSnackbarShowsKeepsTheSpot() {
        val boris = plant(g, "Boris", outdoorPlace("Balcony"))
        val hall = place(g, "Hall")
        start()
        openMenu(R.string.places_title)
        val delete = s(R.string.delete_named, "Hall")
        waitFor(delete, description = true)

        compose.onNodeWithContentDescription(delete).performClick()
        compose.onNodeWithContentDescription(delete).assertDoesNotExist()
        runBlocking { g.garden.broughtInside(boris, hall) }
        compose.mainClock.advanceTimeBy(SNACKBAR_GONE)
        waitFor(delete, description = true)
        assertNotNull(runBlocking { g.garden.place(hall) })
    }

    private fun outdoorPlace(name: String) =
        runBlocking { g.garden.savePlace(PlaceEntity(name = name, outdoor = true, latitude = 44.8, longitude = 20.5)) }

    @Test
    fun aPlaceCannotBeDeletedBeforeThePlantsHaveLoaded() {
        val hall = place(g, "Hall")
        plant(g, "Boris", hall)
        val plantsGate = CompletableDeferred<Unit>()
        // One flag per places query, set once it has emitted; the screen asks again on each recomposition.
        val placesEmitted = mutableListOf<Boolean>()
        interceptDao(g) { method, args, real ->
            when (method.name) {
                "plants" -> flow { plantsGate.await(); emitAll(real.plants()) }
                "places" -> placesEmitted.size.let { i -> placesEmitted += false; real.places().onEach { placesEmitted[i] = true } }
                else -> callReal(method, args, real)
            }
        }
        start()
        openMenu(R.string.places_title)
        compose.waitForIdle()
        compose.waitUntil(5_000) { placesEmitted.isNotEmpty() && placesEmitted.all { it } }
        compose.waitForIdle()
        // With the places known and the plants not, there is no Delete to tap: a tap now could not run the in-use check.
        val delete = s(R.string.delete_named, "Hall")
        compose.onNodeWithContentDescription(delete).assertDoesNotExist()

        plantsGate.complete(Unit)
        waitFor(delete, description = true)
        compose.onNodeWithContentDescription(delete).performClick()
        compose.onNodeWithText(s(R.string.place_in_use, "Hall", "Boris")).assertExists()
        compose.mainClock.advanceTimeBy(SNACKBAR_GONE)
        compose.waitForIdle()
        assertNotNull(runBlocking { g.garden.place(hall) })
    }

    @Test
    fun aNotificationOpensItsPlant() {
        val boris = plant(g, "Boris", place(g, "Hall"))
        start(openPlant = boris)
        waitFor("Boris")
        compose.onNodeWithText(s(R.string.edit)).assertExists()
        compose.onAllNodes(isTab).assertCountEquals(0)
        back()
        assertOn(R.string.today_title)
    }

    @Test
    fun aDeleteThatFailsBringsTheItemBackAndSaysSo() {
        compose.setContent {
            OvergrownTheme {
                val snackbar = remember { SnackbarHostState() }
                val scope = rememberCoroutineScope()
                val undo = remember { UndoDelete(snackbar, scope) }
                Box {
                    ListPage(
                        title = "Plants",
                        onBack = null,
                        addLabel = "Add plant",
                        onAdd = {},
                        empty = "No plants yet.",
                        undo = undo,
                        items = listOf(
                            ListItem("plant:1", "Boris", null, null, onEdit = {}, onDelete = {
                                undo.delete("plant:1", s(R.string.deleted, "Boris"), s(R.string.undo), s(R.string.delete_failed, "Boris")) {
                                    throw IllegalStateException("database is closed")
                                }
                            }),
                        ),
                    )
                    SnackbarHost(snackbar)
                }
            }
        }
        val delete = s(R.string.delete_named, "Boris")
        compose.onNodeWithContentDescription(delete).performClick()
        compose.onNodeWithContentDescription(delete).assertDoesNotExist()

        // Past the 4 s "Deleted" snackbar but not past the failure message that follows it.
        compose.mainClock.advanceTimeBy(5_000)
        waitFor(s(R.string.delete_failed, "Boris"))
        compose.onNodeWithText(s(R.string.deleted, "Boris")).assertDoesNotExist()
        compose.onNodeWithContentDescription(delete).assertExists()
    }

    /**
     * An UndoDelete in a scope that lives while [onScreen] is true, as a screen's rememberCoroutineScope does; the
     * snackbar host stays, as the app's does. Returns the UndoDelete once composed.
     */
    private fun undoOnAScreen(onScreen: MutableState<Boolean>): UndoDelete {
        var undo: UndoDelete? = null
        compose.setContent {
            OvergrownTheme {
                val snackbar = remember { SnackbarHostState() }
                Box {
                    if (onScreen.value) {
                        val scope = rememberCoroutineScope()
                        undo = remember { UndoDelete(snackbar, scope) }
                    }
                    SnackbarHost(snackbar)
                }
            }
        }
        compose.waitForIdle()
        return undo!!
    }

    private fun deleteFirstEvent(undo: UndoDelete, plantId: Long) {
        val id = runBlocking { g.garden.events(plantId).first().single().id }
        compose.runOnUiThread {
            undo.delete("event:$id", s(R.string.deleted, "Watered"), s(R.string.undo), s(R.string.delete_failed, "Watered")) {
                g.garden.deleteEvent(id)
            }
        }
        waitFor(s(R.string.deleted, "Watered"))
    }

    @Test
    fun leavingTheScreenWhileTheSnackbarShowsStillDeletes() {
        val boris = plant(g, "Boris", place(g, "Hall"))
        runBlocking { g.garden.watered(boris, ranOutOfBottom = false) }
        val onScreen = mutableStateOf(true)
        val undo = undoOnAScreen(onScreen)
        deleteFirstEvent(undo, boris)

        // The clock moves well short of the 4 s snackbar, so only leaving the screen can end it.
        compose.mainClock.autoAdvance = false
        compose.runOnUiThread { onScreen.value = false }
        // One frame drops the screen and cancels its scope; the time after it lets the cancelled coroutine run.
        compose.mainClock.advanceTimeByFrame()
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitUntil(5_000) {
            // The delete resumes on the composition's dispatcher after each database read, and waiting alone does not
            // run it. No time passes, so the snackbar still cannot time out.
            compose.mainClock.advanceTimeBy(0, ignoreFrameDuration = true)
            runBlocking { g.garden.events(boris).first().isEmpty() }
        }
    }

    @Test
    fun undoThenLeavingTheScreenKeepsTheEvent() {
        val boris = plant(g, "Boris", place(g, "Hall"))
        runBlocking { g.garden.watered(boris, ranOutOfBottom = false) }
        val onScreen = mutableStateOf(true)
        val undo = undoOnAScreen(onScreen)
        deleteFirstEvent(undo, boris)

        compose.onNodeWithText(s(R.string.undo)).performClick()
        compose.waitUntil(5_000) { undo.hidden.isEmpty() }
        compose.runOnUiThread { onScreen.value = false }
        compose.mainClock.advanceTimeBy(SNACKBAR_GONE)
        compose.waitForIdle()
        assertEquals(1, runBlocking { g.garden.events(boris).first().size })
    }

    @Test
    fun undoAndLeavingTheScreenInOneFrameKeepsTheEvent() {
        val boris = plant(g, "Boris", place(g, "Hall"))
        runBlocking { g.garden.watered(boris, ranOutOfBottom = false) }
        val onScreen = mutableStateOf(true)
        var screenScope: CoroutineScope? = null
        var undo: UndoDelete? = null
        compose.setContent {
            OvergrownTheme {
                val snackbar = remember { SnackbarHostState() }
                Box {
                    if (onScreen.value) {
                        val scope = rememberCoroutineScope()
                        screenScope = scope
                        undo = remember { UndoDelete(snackbar, scope) }
                    }
                    SnackbarHost(snackbar)
                }
            }
        }
        compose.waitForIdle()
        val id = runBlocking { g.garden.events(boris).first().single().id }
        var committed = false
        compose.runOnUiThread {
            undo!!.delete("event:$id", s(R.string.deleted, "Watered"), s(R.string.undo), s(R.string.delete_failed, "Watered")) {
                committed = true
                g.garden.deleteEvent(id)
            }
        }
        waitFor(s(R.string.deleted, "Watered"))

        compose.mainClock.autoAdvance = false
        val undoButton = compose.onNodeWithText(s(R.string.undo)).fetchSemanticsNode()
        // The Undo click and the screen going away land before the coroutine waiting on the snackbar runs again: its
        // scope is cancelled in the same call, as when the frame that drops the screen comes before that coroutine.
        compose.runOnUiThread {
            undoButton.config[SemanticsActions.OnClick].action!!.invoke()
            onScreen.value = false
            screenScope!!.cancel()
        }
        compose.mainClock.advanceTimeByFrame()
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(SNACKBAR_GONE)
        compose.waitForIdle()
        assertFalse(committed)
        assertEquals(1, runBlocking { g.garden.events(boris).first().size })
    }

    private companion object {
        /** Longer than any snackbar duration. */
        const val SNACKBAR_GONE = 15_000L
    }
}

internal val isTab = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)

/** The compose rule hosts its content in a bare ComponentActivity, which the app's manifest does not declare. */
internal class RegisterHostActivity : ExternalResource() {
    override fun before() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        shadowOf(app.packageManager).addActivityIfNotPresent(ComponentName(app, ComponentActivity::class.java))
    }
}

/**
 * The app's database uses the bundled SQLite driver, whose native library is built for Android only and does not
 * load under Robolectric on the host JVM. Tests put a Garden over an in-memory database on the platform driver
 * in its place; everything above the database is the app's own code.
 */
internal fun useTestDatabase(): Graph {
    val app = ApplicationProvider.getApplicationContext<Application>()
    if (!WorkManager.isInitialized()) WorkManager.initialize(app, Configuration.Builder().build())
    val g = app.graph
    val db = Room.inMemoryDatabaseBuilder(app, GardenDb::class.java)
        .setDriver(AndroidSQLiteDriver())
        .setQueryCoroutineContext(Dispatchers.IO)
        .build()
    val now = { Clock.System.now() }
    val metNorway = MetNorway(UrlTransport, DbResponseStore(db.dao()), now, g.versionName, TimeZone.UTC)
    val garden = Garden(
        db, g.settings, WeatherService(g.openMeteo, metNorway, g.settings), g.openMeteo, { null }, now,
        { TimeZone.currentSystemDefault() }, File(app.filesDir, "photos"),
    )
    Graph::class.java.getDeclaredField("garden").apply { isAccessible = true }.set(g, garden)
    // The same database under the graph, for what reads past days from it directly.
    Graph::class.java.getDeclaredField("db").apply { isAccessible = true }.set(g, db)
    return g
}

/**
 * Puts [handler] in front of the test garden's DAO: it gets every call with the real DAO, so a test can hold back a
 * query or make a write fail. [callReal] passes a call through.
 */
internal fun interceptDao(g: Graph, handler: (method: Method, args: Array<Any?>, real: GardenDao) -> Any?) {
    val field = Garden::class.java.getDeclaredField("dao").apply { isAccessible = true }
    val real = field.get(g.garden) as GardenDao
    val proxy = Proxy.newProxyInstance(GardenDao::class.java.classLoader, arrayOf(GardenDao::class.java)) { _, method, args ->
        handler(method, args ?: emptyArray(), real)
    }
    field.set(g.garden, proxy)
}

internal fun callReal(method: Method, args: Array<Any?>, real: GardenDao): Any? = try {
    method.invoke(real, *args)
} catch (e: InvocationTargetException) {
    throw e.targetException
}

internal fun place(g: Graph, name: String): Long =
    runBlocking { g.garden.savePlace(PlaceEntity(name = name, outdoor = false, latitude = 44.8, longitude = 20.5)) }

internal fun plant(g: Graph, name: String, placeId: Long): Long =
    runBlocking { g.garden.savePlant(PlantEntity(name = name, placeId = placeId, canopyWidthCm = 27.0, potVolumeL = 2.0, acquiredOn = "2026-01-01")) }
