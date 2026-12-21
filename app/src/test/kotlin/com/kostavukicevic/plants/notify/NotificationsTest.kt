// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.notify

import android.Manifest
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkQuery
import com.kostavukicevic.plants.Graph
import com.kostavukicevic.plants.MainActivity
import com.kostavukicevic.plants.R
import com.kostavukicevic.plants.Texts
import com.kostavukicevic.plants.data.AlertAck
import com.kostavukicevic.plants.data.AlertEvent
import com.kostavukicevic.plants.data.AlertKind
import com.kostavukicevic.plants.data.AwayPeriod
import com.kostavukicevic.plants.data.CareSource
import com.kostavukicevic.plants.data.PlantStatus
import com.kostavukicevic.plants.engine.CareProfile
import com.kostavukicevic.plants.engine.WaterStrategy
import com.kostavukicevic.plants.ui.fixedClockGraph
import com.kostavukicevic.plants.ui.fixture
import com.kostavukicevic.plants.data.Reminder
import com.kostavukicevic.plants.engine.AlertType
import com.kostavukicevic.plants.data.Garden
import com.kostavukicevic.plants.data.GardenDb
import com.kostavukicevic.plants.data.WeatherDayEntity
import com.kostavukicevic.plants.engine.Action
import com.kostavukicevic.plants.data.PlantEntity
import com.kostavukicevic.plants.data.isPrompt
import com.kostavukicevic.plants.data.waterTick
import com.kostavukicevic.plants.engine.PromptReason
import com.kostavukicevic.plants.engine.Solar
import com.kostavukicevic.plants.ui.BALCONY
import com.kostavukicevic.plants.Screen
import com.kostavukicevic.plants.ui.moves
import com.kostavukicevic.plants.ui.heatWave
import com.kostavukicevic.plants.ui.place
import com.kostavukicevic.plants.ui.plant
import com.kostavukicevic.plants.ui.useTestDatabase
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.isoDayNumber
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atTime
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
import kotlin.time.Clock
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

/** What the notifications offer and what their actions store, through the real ActionReceiver. */
@RunWith(RobolectricTestRunner::class)
class NotificationsTest {

    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val nm get() = shadowOf(app.getSystemService(NotificationManager::class.java))
    private lateinit var g: Graph

    @Before
    fun setUp() {
        g = useTestDatabase()
        Notifier.createChannels(app)
        // WorkManager outlives a test and plant ids repeat, so an earlier test's job could stand in for this one's.
        WorkManager.getInstance(app).cancelAllWork().result.get()
    }

    private fun allow(granted: Boolean = true) =
        if (granted) shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        else shadowOf(app).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)

    /**
     * Taps [action] as the system would: its saved intent goes to the manifest's receiver. Returns once the
     * receiver's work, which ends with a reschedule, is done: left running, that reschedule would cancel or replace
     * jobs in the next test, since WorkManager is shared across tests.
     */
    private fun tap(action: Notification.Action) {
        val before = g.changes.value
        app.sendBroadcast(shadowOf(action.actionIntent).savedIntent)
        shadowOf(Looper.getMainLooper()).idle()
        waitUntil("the receiver to finish") { g.changes.value > before }
    }

    private fun waitUntil(what: String, condition: () -> Boolean) {
        val end = System.currentTimeMillis() + 10_000
        while (!condition()) {
            check(System.currentTimeMillis() < end) { "timed out waiting for $what" }
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(20)
        }
    }

    /** Moves the garden's clock [days] ahead, as if the person came back to the app later. */
    private fun passDays(days: Int) {
        val at = Clock.System.now() + days.days
        val now: () -> Instant = { at }
        Garden::class.java.getDeclaredField("now").apply { isAccessible = true }.set(g.garden, now)
    }

    private fun answers(plantId: Long) = runBlocking { g.garden.events(plantId).first() }.filter { it.type == "CHECK_IN" }.sortedBy { it.id }.map { it.moisture }

    private fun soilCheck(plantId: Long, name: String): Notification {
        assertTrue(Notifier.postPrompt(app, plantId, name, Action.CheckSoil(PromptReason.UNCERTAIN), emptyList(), boris = false))
        return nm.getNotification(Notifier.promptId(plantId))
    }

    @Test
    fun soilCheckOffersTheFingerTestAnswersAndEachStoresItsAnswer() {
        allow()
        val hall = place(g, "Hall")
        val fern = plant(g, "Fern", hall)
        val ivy = plant(g, "Ivy", hall)
        val labels = listOf(R.string.answer_top_3cm_dry, R.string.answer_dry_past_3cm_not_light, R.string.answer_dry_through_pot_light).map { app.getString(it) }
        val fernActions = soilCheck(fern, "Fern").actions.toList()
        val ivyActions = soilCheck(ivy, "Ivy").actions.toList()
        assertEquals(labels, fernActions.map { it.title.toString() })
        assertEquals(labels, ivyActions.map { it.title.toString() })

        // Interleaved across two plants: a PendingIntent shared between them would store the wrong plant or answer.
        tap(fernActions[0])
        waitUntil("OK on Fern") { answers(fern).size == 1 }
        tap(ivyActions[1])
        waitUntil("Dry on Ivy") { answers(ivy).size == 1 }
        tap(fernActions[2])
        waitUntil("Bone dry on Fern") { answers(fern).size == 2 }
        assertEquals(listOf("OK", "BONE_DRY"), answers(fern))
        assertEquals(listOf("DRY"), answers(ivy))
        waitUntil("the notification is taken down") { nm.getNotification(Notifier.promptId(fern)) == null }
    }

    /** A soil check for a plant whose care data gives [strategy]; null is a plant without care data. */
    private fun soilStatus(plantId: Long, name: String, strategy: WaterStrategy?): PlantStatus {
        val entity = runBlocking { g.garden.plant(plantId)!! }
        val base = fixture(name, Action.CheckSoil(PromptReason.UNCERTAIN), plant = entity)
        return if (strategy == null) base else base.copy(careSource = CareSource.ARCHETYPE, engine = base.engine.copy(profile = CareProfile(strategy)))
    }

    @Test
    fun aSoilCheckOffersItsStrategysAnswersInBothVoicesAndEachStoresItsBand() {
        allow()
        val hall = place(g, "Hall")
        val expected = mapOf(
            WaterStrategy.DRY_OUT_FULLY to listOf(R.string.answer_damp_most_of_the_way to "OK", R.string.answer_damp_deep_or_pot_heavy to "DRY", R.string.answer_dry_deep_pot_light to "BONE_DRY"),
            WaterStrategy.DRY_TOP_PART to listOf(R.string.answer_top_3cm_dry to "OK", R.string.answer_dry_past_3cm_not_light to "DRY", R.string.answer_dry_through_pot_light to "BONE_DRY"),
            WaterStrategy.EVENLY_MOIST to listOf(R.string.answer_sticks_to_finger to "TOO_WET", R.string.answer_not_sticky_damp_below to "OK", R.string.answer_dry_under_surface to "DRY_OR_BONE_DRY"),
            WaterStrategy.WET_FEET to listOf(R.string.answer_sticks_to_finger to "TOO_WET", R.string.answer_not_sticky_damp_below to "OK", R.string.answer_dry_under_surface to "DRY_OR_BONE_DRY"),
            WaterStrategy.EPIPHYTE_SOAK to listOf(R.string.answer_mix_still_damp to "OK", R.string.answer_mix_nearly_dry to "DRY", R.string.answer_dry_through_pot_light to "BONE_DRY"),
            null to listOf(R.string.answer_top_3cm_dry to "OK", R.string.answer_dry_past_3cm_not_light to "DRY", R.string.answer_dry_through_pot_light to "BONE_DRY"),
        )
        assertEquals(WaterStrategy.entries.toSet() + null, expected.keys)
        for (voice in listOf(false, true)) for ((strategy, answers) in expected) {
            val id = plant(g, "Plant", hall)
            val soil = Texts.soilQuestion(soilStatus(id, "Plant", strategy))
            assertTrue(Notifier.postPrompt(app, id, "Plant", Action.CheckSoil(PromptReason.UNCERTAIN), emptyList(), voice, soil))
            val actions = nm.getNotification(Notifier.promptId(id)).actions.toList()
            assertEquals("$strategy", answers.map { app.getString(it.first) }, actions.map { it.title.toString() })
            for ((i, action) in actions.withIndex()) {
                tap(action)
                waitUntil("answer $i on $strategy") { answers(id).size == i + 1 }
            }
            assertEquals("$strategy", answers.map { it.second }, answers(id))
        }
    }

    @Test
    fun thePromptJobOffersTheFernsOwnAnswers() {
        allow()
        // A garden that reads the bundled care data, so the fern's archetype gives its strategy.
        g = fixedClockGraph({ Clock.System.now() }).first
        val acquired = g.garden.today().minus(DatePeriod(days = 7)).toString()
        val fern = runBlocking {
            g.garden.savePlant(PlantEntity(name = "Fern", placeId = place(g, "Hall"), archetypeId = "indoor-moisture-loving", canopyWidthCm = 27.0, potVolumeL = 2.0, acquiredOn = acquired))
        }
        assertTrue(runBlocking { g.garden.status(fern)!! }.today is Action.CheckSoil)
        runBlocking {
            g.settings.setReminderTime(hoursAgo(1))
            g.scheduler.runPrompt(fern)
        }
        val labels = listOf(R.string.answer_sticks_to_finger, R.string.answer_not_sticky_damp_below, R.string.answer_dry_under_surface).map { app.getString(it) }
        assertEquals(labels, nm.getNotification(Notifier.promptId(fern)).actions.map { it.title.toString() })
    }

    @Test
    fun aWateringPromptStillOffersWateredAndSnooze() {
        allow()
        val pothos = plant(g, "Pothos", place(g, "Hall"))
        assertTrue(Notifier.postPrompt(app, pothos, "Pothos", Action.WaterNow(700, PromptReason.DRY_BY_MODEL), emptyList(), boris = false))
        val n = nm.getNotification(Notifier.promptId(pothos))
        assertEquals(app.getString(R.string.notif_water_title, "Pothos"), n.extras.getString(Notification.EXTRA_TITLE))
        assertEquals(listOf(R.string.notif_action_watered, R.string.notif_action_snooze).map { app.getString(it) }, n.actions.map { it.title.toString() })
    }

    private fun waterings(plantId: Long) = runBlocking { g.garden.events(plantId).first() }.filter { it.type == "WATERED" }

    private fun wateredAction(plantId: Long) =
        nm.getNotification(Notifier.promptId(plantId)).actions.single { it.title.toString() == app.getString(R.string.notif_action_watered) }

    @Test
    fun wateredOnAPotWithHolesRecordsNothingAndOpensTheQuestion() {
        allow()
        val pothos = plant(g, "Pothos", place(g, "Hall"))
        assertTrue(runBlocking { g.garden.plant(pothos)!!.drainageHoles })
        assertTrue(Notifier.postPrompt(app, pothos, "Pothos", Action.WaterNow(700, PromptReason.DRY_BY_MODEL), emptyList(), boris = false, drainageHoles = true))
        val tapped = shadowOf(wateredAction(pothos).actionIntent)
        // It opens the app, not the receiver, so nothing can be recorded before the person answers.
        assertTrue(tapped.isActivityIntent)
        assertEquals(Screen.Plant(pothos, askWatered = true), MainActivity.notificationScreen(tapped.savedIntent))
        wateredAction(pothos).actionIntent.send()
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(waterings(pothos).isEmpty())
    }

    @Test
    fun anOlderWateredBroadcastForAPotWithHolesRecordsNothingAndPostsTheQuestion() {
        allow()
        val pothos = plant(g, "Pothos", place(g, "Hall"))
        // "Dry" makes today's prompt a watering, as when the old notification was posted.
        runBlocking { g.garden.checkIn(pothos, "DRY") }
        assertTrue(runBlocking { g.garden.status(pothos) }!!.today is Action.WaterNow)
        val before = g.changes.value
        app.sendBroadcast(
            android.content.Intent(app, ActionReceiver::class.java).setAction(ActionReceiver.ACTION_WATERED).putExtra(ActionReceiver.EXTRA_PLANT, pothos),
        )
        shadowOf(Looper.getMainLooper()).idle()
        waitUntil("the receiver to finish") { g.changes.value > before }
        assertTrue(waterings(pothos).isEmpty())
        // Android 10+ does not let a receiver open the app, so the notification comes back with a Watered that does.
        val tapped = shadowOf(wateredAction(pothos).actionIntent)
        assertTrue(tapped.isActivityIntent)
        assertEquals(Screen.Plant(pothos, askWatered = true), MainActivity.notificationScreen(tapped.savedIntent))
    }

    @Test
    fun wateredOnAPotWithoutHolesRecordsNotRunOut() {
        allow()
        val basil = runBlocking { g.garden.savePlant(g.garden.plant(plant(g, "Basil", place(g, "Hall")))!!.copy(id = 0, drainageHoles = false)) }
        assertTrue(Notifier.postPrompt(app, basil, "Basil", Action.WaterNow(700, PromptReason.DRY_BY_MODEL), emptyList(), boris = false, drainageHoles = false))
        tap(wateredAction(basil))
        assertEquals(listOf(false), waterings(basil).map { it.ranOutOfBottom })
    }

    /** The title and body of the notification [post] puts up under [id], or under [tag] and [id]. */
    private fun posted(id: Int, tag: String? = null, post: () -> Unit): Pair<String, String> {
        app.getSystemService(NotificationManager::class.java).cancelAll()
        post()
        val n = if (tag == null) nm.getNotification(id) else nm.getNotification(tag, id)
        return n.extras.getCharSequence(Notification.EXTRA_TITLE).toString() to n.extras.getCharSequence(Notification.EXTRA_TEXT).toString()
    }

    /** Voice rule 2, over every kind of notification the app posts: Boris writes only the body, never the title. */
    @Test
    fun titlesAreTheSameInBothVoices() {
        allow()
        val boris = plant(g, "Boris", place(g, "Balcony"))
        val entity = runBlocking { g.garden.plant(boris)!! }
        val today = g.garden.today()
        val prompts = listOf(
            Action.WaterNow(700, PromptReason.DRY_BY_MODEL) to emptyList(),
            Action.CheckSoil(PromptReason.UNCERTAIN) to emptyList(),
            Action.RepotOrWaterDaily to emptyList(),
            Action.WaterNow(300, PromptReason.WINTER_FLOOR) to listOf(Reminder.FEED),
            Action.None to listOf(Reminder.FEED, Reminder.REPOT),
        )
        val events = listOf(
            AlertEvent(AlertKind.COLD, today, today, AlertType.ROOT_FREEZE_CAUTION, listOf(entity)),
            AlertEvent(AlertKind.COLD, today, today.plus(DatePeriod(days = 1)), AlertType.ROOT_FREEZE_STRONG, listOf(entity)),
            AlertEvent(AlertKind.COLD, today, today, AlertType.COLD, listOf(entity)),
            AlertEvent(AlertKind.COLD, today, today, AlertType.FROST, listOf(entity)),
            AlertEvent(AlertKind.HEAT, today, today, AlertType.HEAT, listOf(entity)),
            AlertEvent(AlertKind.HEAVY_RAIN, today, today, AlertType.HEAVY_RAIN, listOf(entity)),
            AlertEvent(AlertKind.WIND, today, today, AlertType.WIND, listOf(entity)),
            AlertEvent(AlertKind.WATERLOGGING, today, today, AlertType.WATERLOGGING, listOf(entity)),
        )
        val kinds: List<(Boolean) -> Pair<String, String>> =
            prompts.map { (action, reminders) ->
                { voice: Boolean -> posted(Notifier.promptId(boris)) { assertTrue(Notifier.postPrompt(app, boris, "Boris", action, reminders, voice)) } }
            } + events.map { e ->
                { voice: Boolean -> posted(Notifier.alertId(AlertAck.of(e)), Notifier.ALERT_TAG) { assertTrue(Notifier.postAlert(app, e, today, voice)) } }
            } + events.filter { it.kind == AlertKind.COLD }.flatMap { e ->
                val slot = Notifier.alertId(AlertAck.of(e))
                listOf(
                    { voice: Boolean -> posted(slot, Notifier.ALERT_TAG) { assertTrue(Notifier.postNight(app, AlertAck.of(e), e, -5.2, voice)) } },
                    { voice: Boolean -> posted(slot, Notifier.ALERT_TAG) { assertTrue(Notifier.postMorning(app, AlertAck.of(e), e, voice)) } },
                )
            } + listOf { voice: Boolean -> posted(Notifier.STALE_ID) { Notifier.postStale(app, voice) } }
        var voiced = 0
        for (kind in kinds) {
            val (plainTitle, plainText) = kind(false)
            val (borisTitle, borisText) = kind(true)
            assertEquals(plainTitle, borisTitle)
            assertTrue(plainTitle.isNotEmpty() && borisText.isNotEmpty())
            if (borisText != plainText) voiced++
        }
        // Only the reminder-only notification has no Boris body: feed and repot reminders have no twin.
        assertEquals(kinds.size - 1, voiced)
    }

    @Test
    fun anAnswerForADeletedPlantIsIgnored() {
        allow()
        val hall = place(g, "Hall")
        val fern = plant(g, "Fern", hall)
        val ok = soilCheck(fern, "Fern").actions[1]
        runBlocking { g.garden.deletePlant(fern) }
        tap(ok)
        waitUntil("the notification is taken down") { nm.getNotification(Notifier.promptId(fern)) == null }
        assertTrue(answers(fern).isEmpty())
    }

    @Test
    fun twoPlantsInOneEventPostOneNotificationAndDoneStoresDone() {
        allow()
        heatWave(g, "Boris", "Fern")
        val e = runBlocking { g.garden.alertEvents() }.single()
        assertTrue(runBlocking { g.scheduler.postEvent(AlertAck.of(e)) })
        // Once per event: the same event does not post again.
        assertFalse(runBlocking { g.scheduler.postEvent(AlertAck.of(e)) })
        assertEquals(1, nm.allNotifications.size)
        val n = nm.getNotification(Notifier.ALERT_TAG, Notifier.alertId(AlertAck.of(e)))
        val title = n.extras.getString(Notification.EXTRA_TITLE)!!
        assertEquals(Texts.eventTitle(app, e, g.garden.today()), title)
        assertTrue(title, title.startsWith("Heat ") && title.endsWith(": Boris and Fern"))
        // Boris is the default voice; the body is his line, starting with the plain instruction.
        assertEquals(Texts.eventAdvice(app, e, boris = true), n.extras.getCharSequence(Notification.EXTRA_TEXT).toString())
        assertTrue(Texts.eventAdvice(app, e, boris = true).startsWith(Texts.eventAdvice(app, e)))
        assertEquals(listOf(R.string.alert_done, R.string.alert_dismiss).map { app.getString(it) }, n.actions.map { it.title.toString() })

        tap(n.actions[0])
        waitUntil("Done is stored") { runBlocking { g.garden.alertEvents() }.isEmpty() }
        assertNull(runBlocking { g.settings.alertAcks() }.single().dismissedOn)
        waitUntil("the notification is taken down") { nm.allNotifications.isEmpty() }
    }

    @Test
    fun dismissFromTheNotificationStoresDismiss() {
        allow()
        heatWave(g, "Boris")
        val e = runBlocking { g.garden.alertEvents() }.single()
        assertTrue(runBlocking { g.scheduler.postEvent(AlertAck.of(e)) })
        tap(nm.getNotification(Notifier.ALERT_TAG, Notifier.alertId(AlertAck.of(e))).actions[1])
        waitUntil("Dismiss is stored") { runBlocking { g.garden.alertEvents() }.isEmpty() }
        assertEquals(g.garden.today().toString(), runBlocking { g.settings.alertAcks() }.single().dismissedOn)
    }

    @Test
    fun anEventThatGetsANewPlantAfterDonePostsAgain() {
        allow()
        val ids = heatWave(g, "Boris")
        val first = runBlocking { g.garden.alertEvents() }.single()
        assertTrue(runBlocking { g.scheduler.postEvent(AlertAck.of(first)) })
        runBlocking { g.garden.done(first) }
        // Fern joins Boris's place, so the same heat now reaches a plant that was not in it at Done time.
        plant(g, "Fern", runBlocking { g.garden.plant(ids.single())!!.placeId })
        val back = runBlocking { g.garden.alertEvents() }.single()
        assertTrue(back.key != first.key)
        assertTrue(runBlocking { g.scheduler.postEvent(AlertAck.of(back)) })
    }

    @Test
    fun withoutPermissionNothingIsPostedOrMarkedPosted() {
        allow(granted = false)
        heatWave(g, "Boris")
        val e = runBlocking { g.garden.alertEvents() }.single()
        assertFalse(runBlocking { g.scheduler.postEvent(AlertAck.of(e)) })
        assertFalse(g.scheduler.eventPosted(e, g.garden.today()))
        assertTrue(nm.allNotifications.isEmpty())
    }

    @Test
    fun anEventPostedTheEveningBeforeIsNotPostedAgainOnItsLaterDays() {
        allow()
        heatWave(g, "Boris")
        val first = runBlocking { g.garden.alertEvents() }.single()
        assertTrue(runBlocking { g.scheduler.postEvent(AlertAck.of(first)) })
        for (day in 1..3) {
            passDays(day)
            val e = runBlocking { g.garden.alertEvents() }.single()
            // Its start is now today, so it is not the event that was posted by its own day-bound key.
            assertEquals(g.garden.today(), e.start)
            assertFalse("day $day", runBlocking { g.scheduler.postEvent(AlertAck.of(e)) })
            runBlocking { g.scheduler.reschedule() }
        }
        assertEquals(1, nm.allNotifications.size)
    }

    @Test
    fun doneFromYesterdaysNotificationStillStoresDone() {
        allow()
        heatWave(g, "Boris")
        val e = runBlocking { g.garden.alertEvents() }.single()
        assertTrue(runBlocking { g.scheduler.postEvent(AlertAck.of(e)) })
        val n = nm.getNotification(Notifier.ALERT_TAG, Notifier.alertId(AlertAck.of(e)))
        passDays(1)
        tap(n.actions[0])
        waitUntil("Done is stored") { runBlocking { g.garden.alertEvents() }.isEmpty() }
        waitUntil("the notification is taken down") { nm.allNotifications.isEmpty() }
    }

    @Test
    fun aPerPlantAlertPostedBeforeTheUpdateIsNotPostedAgain() {
        allow()
        val boris = heatWave(g, "Boris").single()
        val e = runBlocking { g.garden.alertEvents() }.single()
        // The key the per-plant alerts used: plant, alert type, day.
        app.getSharedPreferences("posted_alerts", 0).edit().putBoolean("$boris-HEAT-${e.start}", true).commit()
        assertFalse(runBlocking { g.scheduler.postEvent(AlertAck.of(e)) })
        assertTrue(nm.allNotifications.isEmpty())
    }

    @Test
    fun alertsArePostedUnderTheirOwnTagSoNoIdMeetsAPrompt() {
        allow()
        heatWave(g, "Boris")
        val e = runBlocking { g.garden.alertEvents() }.single()
        assertTrue(runBlocking { g.scheduler.postEvent(AlertAck.of(e)) })
        val id = Notifier.alertId(AlertAck.of(e))
        assertNull(nm.getNotification(id))
        assertTrue(nm.getNotification(Notifier.ALERT_TAG, id) != null)
    }

    /** The pending prompt job for [plantId] (named by day, today to the day after tomorrow), or null when none is. */
    private fun promptJob(plantId: Long): WorkInfo? {
        val today = runBlocking { g.garden.today() }
        val names = (0..2).map { "prompt-$plantId-${today.plus(DatePeriod(days = it))}" }
        return WorkManager.getInstance(app).getWorkInfos(WorkQuery.fromUniqueWorkNames(names)).get()
            .filter { it.state == WorkInfo.State.ENQUEUED }.also { assertTrue("more than one prompt job", it.size <= 1) }.singleOrNull()
    }

    /**
     * When the pending prompt job for [plantId] will run, in local time, or null when none is pending. Rounded to
     * the nearest minute: the delay is cut to whole milliseconds, which can put a job at 19:59:59.999.
     */
    private fun promptJobAt(plantId: Long): LocalDateTime? =
        promptJob(plantId)?.let { Instant.fromEpochMilliseconds(it.nextScheduleTimeMillis + 30_000).toLocalDateTime(TimeZone.currentSystemDefault()) }

    private fun LocalDateTime.minuteOnly() = date.atTime(hour, minute)

    private fun nextPromptDate(plantId: Long): LocalDate = runBlocking { g.garden.status(plantId) }!!.nextPrompt!!.first

    @Test
    fun promptsComeAtTheChosenReminderTime() {
        val fern = plant(g, "Fern", place(g, "Hall"))
        // Hours away from now, so neither the one-minute minimum delay nor a time just passing moves the job.
        val time = LocalTime((Clock.System.now().toLocalDateTime(TimeZone.currentSystemDefault()).hour + 3) % 24, 30)
        runBlocking {
            g.settings.setReminderTime(time)
            g.scheduler.reschedule()
        }
        val at = promptJobAt(fern)!!
        assertEquals(time, LocalTime(at.hour, at.minute))
    }

    @Test
    fun aTimeAlreadyPastTodayWaitsForTomorrowAndATodaysPostedPromptComesBackTomorrow() {
        val fern = plant(g, "Fern", place(g, "Hall"))
        val today = runBlocking { g.garden.today() }
        assertEquals("a plant with no history is asked about today", today, nextPromptDate(fern))
        // Midnight has always passed, so today's prompt is not posted at once but at the next midnight.
        runBlocking {
            g.settings.setReminderTime(LocalTime(0, 0))
            g.scheduler.reschedule()
        }
        assertEquals(today.plus(DatePeriod(days = 1)).atTime(0, 0), promptJobAt(fern)!!.minuteOnly())

        // Shown today: not again today, but tomorrow at the chosen time if still unanswered.
        g.scheduler.markPromptPosted(fern, today)
        runBlocking { g.settings.setReminderTime(LocalTime(23, 59)) }
        runBlocking { g.scheduler.reschedule() }
        assertEquals(today.plus(DatePeriod(days = 1)).atTime(23, 59), promptJobAt(fern)!!.minuteOnly())
    }

    @Test
    fun aPromptShownYesterdayAndUnansweredIsPostedTodayEvenWhenItsTimeHasPassed() {
        val fern = plant(g, "Fern", place(g, "Hall"))
        val today = runBlocking { g.garden.today() }
        assertEquals(today, nextPromptDate(fern))
        // Yesterday's prompt was ignored and today's job was replaced by a reschedule after the chosen time.
        g.scheduler.markPromptPosted(fern, today.minus(DatePeriod(days = 1)))
        runBlocking {
            g.settings.setReminderTime(LocalTime(0, 0))
            g.scheduler.reschedule()
        }
        val wait = promptJob(fern)!!.nextScheduleTimeMillis - System.currentTimeMillis()
        assertTrue("today's prompt waits $wait ms", wait <= 2 * 60_000)
    }

    /**
     * The local time [hours] ago, to the minute: a chosen time the job is not late for, day or night. Never before
     * today's midnight: soon after it, [hours] ago is a time of yesterday, which today has still to come.
     */
    private fun hoursAgo(hours: Int): LocalTime {
        val now = Clock.System.now()
        val zone = TimeZone.currentSystemDefault()
        val t = (now - hours.hours).toLocalDateTime(zone)
        return if (t.date < now.toLocalDateTime(zone).date) LocalTime(0, 0) else LocalTime(t.hour, t.minute)
    }

    @Test
    fun thePromptJobPostsOnceAndArmsTomorrows() {
        allow()
        val fern = plant(g, "Fern", place(g, "Hall"))
        val today = runBlocking { g.garden.today() }
        val time = hoursAgo(1)
        runBlocking {
            g.settings.setReminderTime(time)
            g.scheduler.runPrompt(fern)
        }
        assertTrue(g.scheduler.promptPosted(fern, today))
        assertEquals(1, nm.allNotifications.size)
        assertEquals(today.plus(DatePeriod(days = 1)).atTime(time), promptJobAt(fern)!!.minuteOnly())
        // A second run the same day (a late duplicate) posts nothing new.
        app.getSystemService(NotificationManager::class.java).cancelAll()
        runBlocking { g.scheduler.runPrompt(fern) }
        assertEquals(0, nm.allNotifications.size)
    }

    @Test
    fun anImportOrADeleteForgetsWhichPromptsWereShown() {
        val fern = plant(g, "Fern", place(g, "Hall"))
        val today = runBlocking { g.garden.today() }
        g.scheduler.markPromptPosted(fern, today)
        g.scheduler.markPromptPosted(fern + 1000, today)
        runBlocking { g.scheduler.reschedule() }
        assertTrue(g.scheduler.promptPosted(fern, today))
        assertFalse("a plant that no longer exists", g.scheduler.promptPosted(fern + 1000, today))
        g.scheduler.forgetPrompts()
        assertFalse(g.scheduler.promptPosted(fern, today))
    }

    @Test
    fun aPromptThatCannotBePostedStillArmsTomorrowsAndNotSooner() {
        allow(granted = false)
        val fern = plant(g, "Fern", place(g, "Hall"))
        val today = runBlocking { g.garden.today() }
        val time = hoursAgo(1)
        runBlocking {
            g.settings.setReminderTime(time)
            g.scheduler.runPrompt(fern)
        }
        assertTrue(nm.allNotifications.isEmpty())
        assertFalse(g.scheduler.promptPosted(fern, today))
        // Tomorrow at the chosen time: neither lost until a refresh nor retried at once.
        assertEquals(today.plus(DatePeriod(days = 1)).atTime(time), promptJobAt(fern)!!.minuteOnly())
    }

    @Test
    fun anImportKeepsTheShownPromptOfAPlantThatIsStillThere() {
        val hall = place(g, "Hall")
        val fern = plant(g, "Fern", hall)
        val ivy = plant(g, "Ivy", hall)
        val today = runBlocking { g.garden.today() }
        g.scheduler.markPromptPosted(fern, today)
        g.scheduler.markPromptPosted(ivy, today)
        runBlocking {
            val before = g.garden.plants.first()
            // The same garden, except that Ivy's id now belongs to another plant.
            g.garden.importJson(g.garden.exportJson("test").replace("\"Ivy\"", "\"Cactus\""))
            g.scheduler.imported(before)
        }
        assertTrue("the same plant was prompted today", g.scheduler.promptPosted(fern, today))
        assertFalse("another plant under a reused id", g.scheduler.promptPosted(ivy, today))
    }

    @Test
    fun twoWorkersPostingOneEventAtOncePostItOnce() {
        allow()
        heatWave(g, "Boris")
        val e = runBlocking { g.garden.alertEvents() }.single()
        val prefs = app.getSharedPreferences("posted_alerts", 0)
        repeat(20) { round ->
            prefs.edit().clear().commit()
            val start = CountDownLatch(1)
            val posted = AtomicInteger()
            val workers = (1..4).map {
                thread {
                    start.await()
                    if (runBlocking { g.scheduler.postEvent(AlertAck.of(e)) }) posted.incrementAndGet()
                }
            }
            start.countDown()
            workers.forEach { it.join(10_000) }
            assertTrue("round $round", workers.none { it.isAlive })
            assertEquals("round $round", 1, posted.get())
        }
    }

    @Test
    fun doneOnANotificationCoversBothPartsOfAnEventARefreshSplit() {
        allow()
        heatWave(g, "Boris")
        val e = runBlocking { g.garden.alertEvents() }.single()
        assertTrue(runBlocking { g.scheduler.postEvent(AlertAck.of(e)) })
        val n = nm.getNotification(Notifier.ALERT_TAG, Notifier.alertId(AlertAck.of(e)))
        // A refresh finds the middle day mild, so the posted heat wave is now two events.
        val db = Garden::class.java.getDeclaredField("db").apply { isAccessible = true }.get(g.garden) as GardenDb
        val middle = e.start.plus(DatePeriod(days = 1))
        val placeId = runBlocking { g.garden.plant(e.plants.single().id) }!!.placeId
        runBlocking {
            db.dao().upsertWeather(listOf(WeatherDayEntity(placeId, middle.toString(), 18.0, 22.0, 0.0, provider = "OPEN_METEO", fetchedAtEpochMs = Clock.System.now().toEpochMilliseconds())))
        }
        assertEquals(2, runBlocking { g.garden.alertEvents() }.size)
        tap(n.actions[0])
        waitUntil("Done is stored for both parts") { runBlocking { g.garden.alertEvents() }.isEmpty() }
    }

    /** Runs [block] in a zone where it is now between 02:00 and 03:00, whatever the clock says. */
    private fun atNight(block: () -> Unit) = atHour(2, block)

    /** Runs [block] in a zone where it is now between [hour]:00 and [hour]:59, whatever the clock says. */
    private fun atHour(hour: Int, block: () -> Unit) {
        val saved = java.util.TimeZone.getDefault()
        try {
            val utc = Clock.System.now().toLocalDateTime(TimeZone.UTC)
            val offset = ((hour - utc.hour) % 24 + 24) % 24
            val hours = if (offset > 14) offset - 24 else offset
            java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone("GMT" + (if (hours < 0) "-" else "+") + "%02d:00".format(kotlin.math.abs(hours))))
            assertEquals(hour, Clock.System.now().toLocalDateTime(TimeZone.currentSystemDefault()).hour)
            block()
        } finally {
            java.util.TimeZone.setDefault(saved)
        }
    }

    @Test
    fun aJobHeldUpIntoTheNightWaitsForTheChosenTime() {
        allow()
        atNight {
            val fern = plant(g, "Fern", place(g, "Hall"))
            val today = runBlocking { g.garden.today() }
            // Yesterday's 20:00 prompt, delayed past midnight: not posted at night, armed for 20:00 today.
            runBlocking {
                g.settings.setReminderTime(LocalTime(20, 0))
                g.scheduler.runPrompt(fern)
            }
            assertTrue(nm.allNotifications.isEmpty())
            assertFalse(g.scheduler.promptPosted(fern, today))
            assertEquals(today.atTime(20, 0), promptJobAt(fern)!!.minuteOnly())
            // A chosen time at night is kept: a job an hour after it posts.
            runBlocking {
                g.settings.setReminderTime(hoursAgo(1))
                g.scheduler.runPrompt(fern)
            }
            assertEquals(1, nm.allNotifications.size)
        }
    }

    // ---- Cold nights, timed by the sun ----------------------------------------------------

    private val zone get() = TimeZone.currentSystemDefault()

    private fun day(n: Int) = g.garden.today().plus(DatePeriod(days = n))

    /**
     * Boris, a potted conifer on the balcony, with cold nights (-8 °C) ending on days 2, 3 and 4 from today and mild
     * ones around them. Day 3 stays below freezing (high -1 °C); days 2 and 4 rise above it.
     */
    private fun coldSpell(): AlertEvent {
        val shipped: () -> com.kostavukicevic.plants.caredb.CareDb? = { g.careDb }
        Garden::class.java.getDeclaredField("careDb").apply { isAccessible = true }.set(g.garden, shipped)
        val db = Garden::class.java.getDeclaredField("db").apply { isAccessible = true }.get(g.garden) as GardenDb
        val placeId = runBlocking { g.garden.savePlace(BALCONY.copy(id = 0)) }
        val fetched = Clock.System.now().toEpochMilliseconds()
        val highs = mapOf(2 to 3.0, 3 to -1.0, 4 to 2.0)
        val days = (0..9).map { n ->
            WeatherDayEntity(placeId, day(n).toString(), if (n in highs) -8.0 else 5.0, highs[n] ?: 12.0, 0.0, provider = "OPEN_METEO", fetchedAtEpochMs = fetched)
        }
        runBlocking {
            db.dao().upsertWeather(days)
            g.garden.savePlant(PlantEntity(name = "Boris", placeId = placeId, archetypeId = "hardy-potted-conifer", canopyWidthCm = 20.0, potVolumeL = 0.5, acquiredOn = "2026-01-01"))
        }
        val e = runBlocking { g.garden.alertEvents() }.single()
        assertEquals(AlertKind.COLD to (day(2) to day(4)), e.kind to (e.start to e.end))
        return e
    }

    private fun pending(names: List<String>): List<WorkInfo> =
        WorkManager.getInstance(app).getWorkInfos(WorkQuery.fromUniqueWorkNames(names)).get().filter { it.state == WorkInfo.State.ENQUEUED }

    /** When the pending job named [name] runs, or null when none is pending. */
    private fun jobAt(name: String): Instant? =
        pending(listOf(name)).also { assertTrue("more than one $name", it.size <= 1) }.singleOrNull()?.let { Instant.fromEpochMilliseconds(it.nextScheduleTimeMillis) }

    private fun assertAbout(expected: Instant, actual: Instant?, what: String) {
        assertTrue("$what at $actual, expected $expected", actual != null && (actual - expected).absoluteValue < 1.minutes)
    }

    private fun coldJobs() = (0..9).flatMap { listOf("night-${day(it)}", "morning-${day(it)}") }

    @Test
    fun aColdSpellGetsAnEveningAlertAtSunsetBeforeEachNightAndAMorningNudgeOnDaysAboveFreezing() {
        coldSpell()
        runBlocking { g.scheduler.reschedule() }
        val nights = (0..9).filter { jobAt("night-${day(it)}") != null }
        assertEquals(listOf(2, 3, 4), nights)
        for (n in nights) {
            val sunset = Solar.sunriseSunset(BALCONY.latitude, BALCONY.longitude, day(n - 1), zone)!!.second
            assertAbout(sunset, jobAt("night-${day(n)}"), "evening before day $n")
        }
        // Day 3 stays below freezing, so the plants stay in.
        val mornings = (0..9).filter { jobAt("morning-${day(it)}") != null }
        assertEquals(listOf(2, 4), mornings)
        for (n in mornings) {
            val sunrise = Solar.sunriseSunset(BALCONY.latitude, BALCONY.longitude, day(n), zone)!!.first
            assertAbout(sunrise + 2.hours, jobAt("morning-${day(n)}"), "morning of day $n")
        }
    }

    @Test
    fun aLaterColdEveningPostsTonightsLowOnceInTheEventsSlot() {
        allow()
        val e = coldSpell()
        // The first evening posts the event's own alert.
        runBlocking { g.scheduler.runNight(AlertAck.of(e), day(2)) }
        assertEquals(1, nm.allNotifications.size)
        runBlocking { g.scheduler.runNight(AlertAck.of(e), day(3)) }
        val n = nm.getNotification(Notifier.ALERT_TAG, Notifier.alertId(AlertAck.of(e)))
        assertEquals(1, nm.allNotifications.size)
        assertEquals("Tonight about −8 °C: Boris", n.extras.getString(Notification.EXTRA_TITLE))
        assertEquals(Texts.eventAdvice(app, e, boris = true), n.extras.getCharSequence(Notification.EXTRA_TEXT).toString())
        // A cold spell is answered by bringing the plants in: "Brought in" and "Details", no Done or Dismiss (D115).
        assertEquals(listOf(R.string.notif_action_brought_in, R.string.bring_in_details).map { app.getString(it) }, n.actions.map { it.title.toString() })
        // Run again, as after a reschedule past sunset: nothing new.
        app.getSystemService(NotificationManager::class.java).cancelAll()
        runBlocking {
            g.scheduler.runNight(AlertAck.of(e), day(2))
            g.scheduler.runNight(AlertAck.of(e), day(3))
        }
        assertTrue(nm.allNotifications.isEmpty())
    }

    @Test
    fun reschedulingTwiceSchedulesNoDuplicates() {
        coldSpell()
        heatWave(g, "Fern", place = "Roof", from = 6)
        fun jobs() = WorkManager.getInstance(app).getWorkInfos(WorkQuery.fromTags("notify")).get().filter { it.state == WorkInfo.State.ENQUEUED }
        runBlocking { g.scheduler.reschedule() }
        val first = jobs()
        runBlocking { g.scheduler.reschedule() }
        val second = jobs()
        assertEquals(first.size, second.size)
        assertEquals(5, pending(coldJobs()).size)
    }

    /**
     * The first evening's notification taken down without an answer (swiped away, or opened) leaves the spell on Today,
     * and its later evenings and mornings are still scheduled and posted, also after the next day's reschedule.
     */
    @Test
    fun aColdEveningNotificationTakenDownKeepsTheLaterNights() {
        allow()
        val e = coldSpell()
        val (d2, d3, d4) = Triple(day(2), day(3), day(4))
        runBlocking {
            g.scheduler.reschedule()
            g.scheduler.runNight(AlertAck.of(e), d2)
        }
        Notifier.cancelAlert(app, AlertAck.of(e))
        assertTrue(nm.allNotifications.isEmpty())
        assertEquals(listOf(e.key), runBlocking { g.garden.alertEvents() }.map { it.key })
        assertEquals(5, pending(coldJobs()).size)
        // The next day, as the daily refresh would.
        passDays(1)
        runBlocking { g.scheduler.reschedule() }
        for (job in listOf("night-$d3", "night-$d4", "morning-$d2", "morning-$d4")) assertTrue(job, jobAt(job) != null)
        passDays(2)
        runBlocking { g.scheduler.runMorning(AlertAck.of(e), d2) }
        assertEquals("Above freezing today: Boris", nm.allNotifications.single().extras.getString(Notification.EXTRA_TITLE))
        runBlocking { g.scheduler.runNight(AlertAck.of(e), d3) }
        assertEquals("Tonight about −8 °C: Boris", nm.allNotifications.single().extras.getString(Notification.EXTRA_TITLE))
    }

    @Test
    fun doneOnTheCardStopsTheSpellsEveningsAndMornings() {
        allow()
        val e = coldSpell()
        val d3 = day(3)
        runBlocking { g.scheduler.reschedule() }
        assertEquals(5, pending(coldJobs()).size)
        // As the card's Done on Today does it.
        runBlocking {
            g.garden.done(e)
            g.scheduler.cancelEvent(e)
            g.scheduler.reschedule()
        }
        assertTrue(pending(coldJobs()).isEmpty())
        passDays(1)
        runBlocking { g.scheduler.reschedule() }
        assertTrue(pending(coldJobs()).isEmpty())
        // A job already running finds the event gone and posts nothing.
        runBlocking { g.scheduler.runNight(AlertAck.of(e), d3) }
        assertTrue(nm.allNotifications.isEmpty())
    }

    @Test
    fun dismissOnTheCardHidesTheSpellTodayOnly() {
        allow()
        val e = coldSpell()
        runBlocking {
            g.garden.dismiss(e)
            g.scheduler.cancelEvent(e)
            g.scheduler.reschedule()
        }
        assertTrue(runBlocking { g.garden.alertEvents() }.isEmpty())
        // Every evening and morning of this spell is after today, so all of them still come.
        assertEquals(5, pending(coldJobs()).size)
        passDays(1)
        assertEquals(listOf(e.key), runBlocking { g.garden.alertEvents() }.map { it.key })
    }

    @Test
    fun aHeatAlertComesAtSunsetTheEveningBefore() {
        // Pinned to Belgrade in December, where sunset (about 16:00) is far from the old 18:00.
        val saved = java.util.TimeZone.getDefault()
        try {
            java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone("Europe/Belgrade"))
            val belgrade = TimeZone.of("Europe/Belgrade")
            val year = Clock.System.now().toLocalDateTime(belgrade).year + 1
            val at = LocalDate(year, 12, 1).atTime(10, 0).toInstant(belgrade)
            val now: () -> Instant = { at }
            Garden::class.java.getDeclaredField("now").apply { isAccessible = true }.set(g.garden, now)
            heatWave(g, "Boris", from = 2)
            val e = runBlocking { g.garden.alertEvents() }.single()
            assertEquals(LocalDate(year, 12, 3), e.start)
            runBlocking { g.scheduler.reschedule() }
            val sunset = Solar.sunriseSunset(BALCONY.latitude, BALCONY.longitude, LocalDate(year, 12, 2), belgrade)!!.second
            assertTrue(sunset.toLocalDateTime(belgrade).hour < 17)
            assertAbout(sunset, jobAt("alert-${e.key}"), "the heat alert")
        } finally {
            java.util.TimeZone.setDefault(saved)
        }
    }

    /** A plant with a repot reminder due today and no watering prompt. */
    private fun remindedPlant(): Long {
        // The test garden has no care data of its own; the shipped one holds the orchid archetype.
        val shipped: () -> com.kostavukicevic.plants.caredb.CareDb? = { g.careDb }
        Garden::class.java.getDeclaredField("careDb").apply { isAccessible = true }.set(g.garden, shipped)
        // Acquired long ago, and the orchid archetype repots every 24 months.
        val fern = runBlocking {
            g.garden.savePlant(PlantEntity(name = "Orchid", placeId = place(g, "Hall"), archetypeId = "indoor-epiphytic-orchid", canopyWidthCm = 20.0, potVolumeL = 1.0, acquiredOn = "2020-01-01"))
        }
        // Watered today, so the watering prompt does not carry the reminders.
        runBlocking { g.garden.watered(fern, ranOutOfBottom = false) }
        val s = runBlocking { g.garden.status(fern) }!!
        assertTrue(s.reminders.isNotEmpty())
        assertFalse(s.today.isPrompt())
        return fern
    }

    @Test
    fun aReminderJobRunningLateStillBelongsToTheDayItWasArmedFor() {
        allow()
        val fern = remindedPlant()
        val today = runBlocking { g.garden.today() }
        val armedFor = today.minus(DatePeriod(days = 1))
        runBlocking {
            g.settings.setReminderTime(hoursAgo(1))
            g.scheduler.runReminder(fern, armedFor)
        }
        assertEquals(1, nm.allNotifications.size)
        assertTrue(g.scheduler.alertPosted(Scheduler.remindersKey(fern, armedFor)))
        assertFalse(g.scheduler.alertPosted(Scheduler.remindersKey(fern, today)))
    }

    @Test
    fun remindersAreHeldUpAtNightLikeWateringPrompts() {
        allow()
        atNight {
            val fern = remindedPlant()
            val today = runBlocking { g.garden.today() }
            runBlocking {
                g.settings.setReminderTime(LocalTime(20, 0))
                g.scheduler.runReminder(fern, today.minus(DatePeriod(days = 1)))
            }
            assertTrue(nm.allNotifications.isEmpty())
            assertFalse(g.scheduler.alertPosted(Scheduler.remindersKey(fern, today)))
            // A chosen time an hour ago is not late, so the same job posts.
            runBlocking {
                g.settings.setReminderTime(hoursAgo(1))
                g.scheduler.runReminder(fern, today)
            }
            assertEquals(1, nm.allNotifications.size)
        }
    }

    /** The day names of the pending prompt and reminder jobs of [plants] on [days]. */
    private fun jobsOn(plants: List<Long>, days: List<LocalDate>): List<String> {
        val names = plants.flatMap { p -> days.flatMap { d -> listOf("prompt-$p-$d", "reminder-$p-$d") } }
        return names.filter { name ->
            WorkManager.getInstance(app).getWorkInfos(WorkQuery.fromUniqueWorkNames(listOf(name))).get().any { it.state == WorkInfo.State.ENQUEUED }
        }
    }

    @Test
    fun awayFridayToMondayPausesPromptsAndRemindersUntilImBack() {
        allow()
        // The garden's clock on the coming Friday; the jobs are timed by the real clock, so Friday is still ahead.
        val real = runBlocking { g.garden.today() }
        val toFriday = ((DayOfWeek.FRIDAY.isoDayNumber - real.dayOfWeek.isoDayNumber) % 7 + 7) % 7 + if (real.dayOfWeek == DayOfWeek.FRIDAY) 7 else 0
        passDays(toFriday)
        val fri = runBlocking { g.garden.today() }
        assertEquals(DayOfWeek.FRIDAY, fri.dayOfWeek)
        val (sat, sun, mon) = (1..3).map { fri.plus(DatePeriod(days = it)) }
        val fern = plant(g, "Fern", place(g, "Hall"))
        val orchid = remindedPlant()
        val plants = listOf(fern, orchid)
        runBlocking {
            g.settings.setReminderTime(LocalTime(9, 0))
            g.scheduler.reschedule()
        }
        // Without a trip, the fern is asked about on Friday and the orchid reminded then.
        assertEquals(listOf("prompt-$fern-$fri", "reminder-$orchid-$fri"), jobsOn(plants, listOf(fri)))

        runBlocking {
            g.garden.setAway(AwayPeriod(fri, mon))
            g.scheduler.reschedule()
        }
        assertEquals(emptyList<String>(), jobsOn(plants, listOf(fri, sat, sun)))
        // So does the orchid's next prompt, where it falls within the trip.
        val monday = jobsOn(plants, listOf(mon))
        assertTrue(monday.toString(), monday.containsAll(listOf("prompt-$fern-$mon", "reminder-$orchid-$mon")))

        // A job that runs on Saturday all the same posts nothing.
        passDays(toFriday + 1)
        assertTrue(runBlocking { g.garden.status(fern) }!!.today.isPrompt())
        runBlocking {
            g.settings.setReminderTime(hoursAgo(1))
            g.scheduler.runPrompt(fern)
            g.scheduler.runReminder(orchid, sat)
        }
        assertTrue(nm.allNotifications.isEmpty())
        assertFalse(g.scheduler.promptPosted(fern, sat))

        // "I'm back" on Friday: the prompts and reminders are planned again from that day.
        passDays(toFriday)
        runBlocking {
            g.settings.setReminderTime(LocalTime(9, 0))
            g.garden.endAway()
            g.scheduler.reschedule()
        }
        assertEquals(listOf("prompt-$fern-$fri", "reminder-$orchid-$fri"), jobsOn(plants, listOf(fri)))
    }

    @Test
    fun aTripLeavingInFiveDaysStillPostsTodaysPrompt() {
        allow()
        val real = runBlocking { g.garden.today() }
        val toFriday = ((DayOfWeek.FRIDAY.isoDayNumber - real.dayOfWeek.isoDayNumber) % 7 + 7) % 7 + if (real.dayOfWeek == DayOfWeek.FRIDAY) 7 else 0
        val fern = plant(g, "Fern", place(g, "Hall"))
        passDays(toFriday + 1)
        val today = runBlocking { g.garden.today() }
        assertTrue(runBlocking { g.garden.status(fern) }!!.today.isPrompt())
        runBlocking {
            g.settings.setReminderTime(hoursAgo(1))
            g.garden.setAway(AwayPeriod(today.plus(DatePeriod(days = 5)), today.plus(DatePeriod(days = 8))))
            g.scheduler.runPrompt(fern)
        }
        assertTrue(g.scheduler.promptPosted(fern, today))
    }

    // ---- Before you go -----------------------------------------------------------------

    private fun before(): Notification? = nm.getNotification(Notifier.BEFORE_TAG, 0)

    private fun beforeText(water: Int) = app.getString(R.string.before_notify, app.resources.getQuantityString(R.plurals.before_notify_water, water, water))

    @Test
    fun beforeYouGoPostsAtTheReminderTimeTheDayBeforeLeavingAndOpensToday() {
        allow()
        runBlocking { g.settings.clearAway() }
        plant(g, "Fern", place(g, "Hall"))
        runBlocking {
            g.settings.setReminderTime(LocalTime(9, 0))
            g.garden.setAway(AwayPeriod(day(3), day(6)))
            g.scheduler.reschedule()
            g.scheduler.reschedule()
        }
        assertEquals(1, pending(listOf("before")).size)
        assertAbout(day(2).atTime(LocalTime(9, 0)).toInstant(zone), jobAt("before"), "before you go")

        assertTrue(runBlocking { g.scheduler.runBefore() })
        val n = before()!!
        assertEquals(beforeText(1), n.extras.getCharSequence(Notification.EXTRA_TITLE).toString())
        val open = shadowOf(n.contentIntent).savedIntent
        assertEquals(MainActivity::class.java.name, open.component?.className)
        assertEquals(-1L, open.getLongExtra(MainActivity.EXTRA_PLANT, 0L))
    }

    @Test
    fun aTripSavedForTodayPastTheReminderTimePostsAtOnceAndOnlyOnce() {
        allow()
        runBlocking { g.settings.clearAway() }
        plant(g, "Fern", place(g, "Hall"))
        runBlocking {
            g.settings.setReminderTime(hoursAgo(1))
            g.garden.setAway(AwayPeriod(day(0), day(3)))
            g.scheduler.reschedule()
            g.scheduler.reschedule()
        }
        assertAbout(Clock.System.now() + 1.minutes, jobAt("before"), "before you go")

        assertTrue(runBlocking { g.scheduler.runBefore() })
        assertEquals(beforeText(1), before()!!.extras.getCharSequence(Notification.EXTRA_TITLE).toString())
        // Posted for this trip: rescheduling arms nothing more, and a job left over posts nothing.
        runBlocking { g.scheduler.reschedule() }
        assertNull(jobAt("before"))
        assertFalse(runBlocking { g.scheduler.runBefore() })
        assertEquals(1, nm.allNotifications.size)
    }

    @Test
    fun beforeYouGoIsNotPostedWhenNothingIsLeftToDo() {
        allow()
        runBlocking {
            g.settings.clearAway()
            g.settings.setReminderTime(hoursAgo(1))
            g.garden.setAway(AwayPeriod(day(0), day(3)))
            g.scheduler.reschedule()
        }
        // No plants.
        assertNull(jobAt("before"))
        assertFalse(runBlocking { g.scheduler.runBefore() })

        // Its one line already ticked on Today.
        val fern = plant(g, "Fern", place(g, "Hall"))
        runBlocking {
            g.garden.tickBefore(waterTick(fern))
            g.scheduler.reschedule()
        }
        assertNull(jobAt("before"))
        assertFalse(runBlocking { g.scheduler.runBefore() })
        assertNull(before())
    }

    @Test
    fun aPlantHeldForFrostCountsAsLeftToDoUntilItsLineIsTicked() {
        allow()
        // A hardy plant found bone dry outdoors, with frost tonight and after: held today, due again while away.
        val db = Garden::class.java.getDeclaredField("db").apply { isAccessible = true }.get(g.garden) as GardenDb
        val placeId = runBlocking { g.garden.savePlace(BALCONY.copy(id = 0)) }
        val fetched = Clock.System.now().toEpochMilliseconds()
        val days = (0..9).map { n -> WeatherDayEntity(placeId, day(n).toString(), if (n >= 1) -2.0 else 5.0, 8.0, 0.0, provider = "OPEN_METEO", fetchedAtEpochMs = fetched) }
        val boris = runBlocking {
            g.settings.clearAway()
            db.dao().upsertWeather(days)
            val id = g.garden.savePlant(PlantEntity(name = "Boris", placeId = placeId, archetypeId = "hardy-potted-conifer", canopyWidthCm = 30.0, potVolumeL = 2.0, acquiredOn = "2026-01-01"))
            g.garden.checkIn(id, "BONE_DRY")
            g.settings.setReminderTime(hoursAgo(1))
            g.garden.setAway(AwayPeriod(day(0), day(3)))
            g.scheduler.reschedule()
            id
        }
        val plan = runBlocking { g.garden.statuses().let { g.garden.beforeYouGo(it, g.garden.alertEvents(it)) } }!!
        assertEquals(listOf("held-$boris"), plan.lines)
        assertNotNull(jobAt("before"))
        assertTrue(runBlocking { g.scheduler.runBefore() })
        val held = app.getString(R.string.before_notify, app.resources.getQuantityString(R.plurals.before_notify_held, 1, 1))
        assertEquals(held, before()!!.extras.getCharSequence(Notification.EXTRA_TITLE).toString())

        // Ticked on Today, nothing is left: a new trip arms no notification.
        runBlocking {
            g.settings.clearAway()
            g.garden.setAway(AwayPeriod(day(0), day(2)))
            g.garden.tickBefore("held-$boris")
            g.scheduler.reschedule()
        }
        assertNull(jobAt("before"))
    }

    @Test
    fun imBackTakesBeforeYouGoDownAndANewTripPostsItsOwn() {
        allow()
        runBlocking { g.settings.clearAway() }
        plant(g, "Fern", place(g, "Hall"))
        runBlocking {
            g.settings.setReminderTime(hoursAgo(1))
            g.garden.setAway(AwayPeriod(day(0), day(3)))
            g.scheduler.reschedule()
            g.scheduler.runBefore()
        }
        assertTrue(before() != null)

        runBlocking {
            g.garden.endAway()
            g.scheduler.reschedule()
        }
        assertNull(before())
        assertNull(jobAt("before"))

        // A trip saved again is a new one: it has its own notification.
        runBlocking {
            g.garden.setAway(AwayPeriod(day(0), day(2)))
            g.scheduler.reschedule()
        }
        assertTrue(jobAt("before") != null)

        // A replacing trip with nothing posted yet takes the pending one's place.
        runBlocking {
            g.garden.setAway(AwayPeriod(day(4), day(6)))
            g.scheduler.reschedule()
        }
        val time = runBlocking { g.settings.reminderTime.first() }
        assertAbout(day(3).atTime(time).toInstant(zone), jobAt("before"), "the new trip's")
    }

    @Test
    fun replacingATripTakesDownTheOnePostedForTheOldOne() {
        allow()
        runBlocking { g.settings.clearAway() }
        plant(g, "Fern", place(g, "Hall"))
        runBlocking {
            g.settings.setReminderTime(hoursAgo(1))
            g.garden.setAway(AwayPeriod(day(0), day(3)))
            g.scheduler.reschedule()
            g.scheduler.runBefore()
        }
        assertTrue(before() != null)

        // Leaving next week instead: nothing to say until the day before that.
        runBlocking {
            g.garden.setAway(AwayPeriod(day(7), day(9)))
            g.scheduler.reschedule()
        }
        assertNull(before())
        val time = runBlocking { g.settings.reminderTime.first() }
        assertAbout(day(6).atTime(time).toInstant(zone), jobAt("before"), "the new trip's")
    }

    // ---- Welcome back ------------------------------------------------------------------

    private fun back(): Notification? = nm.getNotification(Notifier.BACK_TAG, 0)

    private fun backText(plants: Int) = app.resources.getQuantityString(R.plurals.back_notify, plants, plants)

    /** A plant in [placeId] that was in the app for the whole trip, never watered since January. */
    private fun oldPlant(name: String, placeId: Long) = runBlocking {
        g.dao.upsertPlant(PlantEntity(name = name, placeId = placeId, canopyWidthCm = 20.0, potVolumeL = 2.0, acquiredOn = "2026-01-01", addedOn = day(-30).toString()))
    }

    /** Back today from three nights away: the trip is saved the day before leaving, as it would be, with the reminder time an hour ago. */
    private fun backFromThreeNights() {
        val home = runBlocking { g.garden.today() }
        passDays(-4)
        runBlocking {
            g.garden.setAway(AwayPeriod(home.minus(DatePeriod(days = 3)), home))
            g.scheduler.reschedule()
        }
        passDays(0)
        runBlocking {
            g.settings.setReminderTime(hoursAgo(1))
            g.scheduler.reschedule()
        }
    }

    @Test
    fun theReturnMorningPostsOneWelcomeBackInPlaceOfThePromptsThatWaited() = returnMorning()

    /** The local hour Belgrade has at 23:20 UTC in winter, when an hour ago was yesterday evening. */
    @Test
    fun theReturnMorningJustAfterMidnightPostsTheWelcomeBackAtOnce() = atHour(0) { returnMorning() }

    private fun returnMorning() {
        allow()
        runBlocking { g.settings.clearAway() }
        val hall = place(g, "Hall")
        val fern = oldPlant("Fern", hall)
        val ivy = oldPlant("Ivy", hall)
        backFromThreeNights()
        assertAbout(Clock.System.now() + 1.minutes, jobAt("back"), "welcome back")

        // The waited plants' own prompt jobs that morning, and the welcome back job.
        runBlocking {
            g.scheduler.runPrompt(fern)
            g.scheduler.runPrompt(ivy)
            g.scheduler.runBack()
        }
        assertEquals(1, nm.allNotifications.size)
        val n = back()!!
        assertEquals("Back today? 2 plants are waiting.", backText(2))
        assertEquals(backText(2), n.extras.getCharSequence(Notification.EXTRA_TITLE).toString())
        assertEquals(Notifier.CHANNEL_PROMPTS, n.channelId)
        assertTrue(n.actions.isNullOrEmpty())
        val open = shadowOf(n.contentIntent).savedIntent
        assertEquals(MainActivity::class.java.name, open.component?.className)
        assertEquals(-1L, open.getLongExtra(MainActivity.EXTRA_PLANT, 0L))
        val today = runBlocking { g.garden.today() }
        assertTrue(g.scheduler.promptPosted(fern, today) && g.scheduler.promptPosted(ivy, today))
    }

    @Test
    fun aWaitedPlantKeepsItsOwnPromptWhenWelcomeBackCouldNotBePosted() {
        allow()
        runBlocking { g.settings.clearAway() }
        val fern = oldPlant("Fern", place(g, "Hall"))
        backFromThreeNights()
        val today = runBlocking { g.garden.today() }
        // Notifications turned off: nothing can be posted, so the prompt is not recorded as told.
        allow(granted = false)
        runBlocking { g.scheduler.runPrompt(fern) }
        assertFalse(g.scheduler.promptPosted(fern, today))
        assertNull(back())
        // Turned on again, the next run tells it in the "Welcome back".
        allow()
        runBlocking { g.scheduler.runPrompt(fern) }
        assertTrue(g.scheduler.promptPosted(fern, today))
        assertEquals(backText(1), back()!!.extras.getCharSequence(Notification.EXTRA_TITLE).toString())
        assertEquals(1, nm.allNotifications.size)
    }

    @Test
    fun aWaitedPlantsPromptStaysHeldTheDayAfterAnUnconfirmedReturnUntilImBack() {
        allow()
        runBlocking { g.settings.clearAway() }
        val hall = place(g, "Hall")
        val fern = oldPlant("Fern", hall)
        val ivy = oldPlant("Ivy", hall)
        backFromThreeNights()
        runBlocking {
            g.scheduler.runPrompt(fern)
            g.scheduler.runPrompt(ivy)
            g.scheduler.runBack()
        }
        app.getSystemService(NotificationManager::class.java).cancelAll()
        // The day after, Today still holds both behind the return card: the Welcome back is the only word.
        passDays(1)
        runBlocking { g.scheduler.runPrompt(fern) }
        assertNull(nm.getNotification(Notifier.promptId(fern)))
        // Confirmed, they are due like any plant: the next prompt posts.
        runBlocking { g.homecoming.confirm(g.homecoming.welcome()!!.trip) }
        runBlocking { g.scheduler.runPrompt(ivy) }
        assertTrue(nm.getNotification(Notifier.promptId(ivy)) != null)
    }

    @Test
    fun aPlantFirstDueTheDayAfterPostsNoPromptThoughNoWelcomeBackWentOut() {
        allow()
        runBlocking { g.settings.clearAway() }
        val hall = place(g, "Hall")
        backFromThreeNights()
        // Nothing due on the return day, so there was nothing to welcome back with.
        assertFalse(runBlocking { g.scheduler.runBack() })
        passDays(1)
        val basil = plant(g, "Basil", hall)
        runBlocking { g.scheduler.runPrompt(basil) }
        assertEquals(0, nm.allNotifications.size)
    }

    @Test
    fun aPlantFirstDueOnTheReturnDayPostsNoPromptOfItsOwn() {
        allow()
        runBlocking { g.settings.clearAway() }
        val hall = place(g, "Hall")
        val fern = oldPlant("Fern", hall)
        backFromThreeNights()
        // Added today, so its prompt never fell on a day away, but nothing asks before "I'm back" (D164).
        val basil = plant(g, "Basil", hall)
        assertTrue(runBlocking { g.garden.status(basil) }!!.today.isPrompt())
        runBlocking {
            g.scheduler.runPrompt(fern)
            g.scheduler.runPrompt(basil)
        }
        assertEquals(backText(2), back()!!.extras.getCharSequence(Notification.EXTRA_TITLE).toString())
        assertNull(nm.getNotification(Notifier.promptId(basil)))
        assertEquals(1, nm.allNotifications.size)
    }

    @Test
    fun imBackOnTheCardBeforeTheReturnNotificationLeavesEachPlantItsOwnPrompt() {
        allow()
        runBlocking { g.settings.clearAway() }
        val fern = oldPlant("Fern", place(g, "Hall"))
        backFromThreeNights()
        runBlocking {
            g.homecoming.confirm(g.homecoming.welcome()!!.trip)
            // The job armed before the tap.
            assertFalse(g.scheduler.runBack())
            g.scheduler.runPrompt(fern)
        }
        assertNull(back())
        assertTrue(nm.getNotification(Notifier.promptId(fern)) != null)
    }

    @Test
    fun imBackWhileTheReturnNotificationIsBeingWorkedOutLeavesNone() {
        allow()
        runBlocking { g.settings.clearAway() }
        oldPlant("Fern", place(g, "Hall"))
        backFromThreeNights()
        val trip = runBlocking { g.homecoming.welcome()!!.trip }
        // The job reads the care data for each plant's status: the tap lands there, before anything is posted.
        var tapped = false
        val tapping: () -> com.kostavukicevic.plants.caredb.CareDb? = {
            if (!tapped) {
                tapped = true
                g.homecoming.confirm(trip)
            }
            g.careDb
        }
        Garden::class.java.getDeclaredField("careDb").apply { isAccessible = true }.set(g.garden, tapping)
        assertFalse(runBlocking { g.scheduler.runBack() })
        assertTrue(tapped)
        assertNull(back())
    }

    @Test
    fun imBackMidTripAfterTheReminderTimePostsNoReturnNotification() {
        allow()
        runBlocking { g.settings.clearAway() }
        val fern = oldPlant("Fern", place(g, "Hall"))
        runBlocking {
            g.settings.setReminderTime(hoursAgo(1))
            g.garden.setAway(AwayPeriod(day(-2), day(2)))
            g.scheduler.reschedule()
            g.homecoming.imBack()
            g.scheduler.reschedule()
            assertFalse(g.scheduler.runBack())
            g.scheduler.runPrompt(fern)
        }
        assertNull(back())
        assertTrue(nm.getNotification(Notifier.promptId(fern)) != null)
    }

    @Test
    fun imBackTakesDownTheReturnNotification() {
        allow()
        runBlocking { g.settings.clearAway() }
        oldPlant("Fern", place(g, "Hall"))
        backFromThreeNights()
        assertTrue(runBlocking { g.scheduler.runBack() })
        back()!!
        runBlocking { g.homecoming.confirm(g.homecoming.welcome()!!.trip) }
        assertNull(back())
    }

    @Test
    fun aHeldPlantsFeedOrRepotReminderStaysQuietAndComesOnceTheHoldIsConfirmed() {
        allow()
        runBlocking { g.settings.clearAway() }
        val shipped: () -> com.kostavukicevic.plants.caredb.CareDb? = { g.careDb }
        Garden::class.java.getDeclaredField("careDb").apply { isAccessible = true }.set(g.garden, shipped)
        // Acquired long ago, so the orchid archetype's repot is due, and never watered.
        val orchid = runBlocking {
            g.dao.upsertPlant(
                PlantEntity(name = "Orchid", placeId = place(g, "Hall"), archetypeId = "indoor-epiphytic-orchid", canopyWidthCm = 20.0, potVolumeL = 1.0, acquiredOn = "2020-01-01", addedOn = day(-30).toString()),
            )
        }
        backFromThreeNights()
        runBlocking {
            g.scheduler.runPrompt(orchid)
            g.scheduler.runReminder(orchid, g.garden.today())
        }
        // Held: the return notification is the only one.
        assertEquals(1, nm.allNotifications.size)
        runBlocking { g.homecoming.confirm(g.homecoming.welcome()!!.trip) }
        app.getSystemService(NotificationManager::class.java).cancelAll()
        passDays(1)
        runBlocking { g.scheduler.runPrompt(orchid) }
        assertTrue(nm.getNotification(Notifier.promptId(orchid)) != null)
        assertTrue(g.scheduler.alertPosted(Scheduler.remindersKey(orchid, runBlocking { g.garden.today() })))
    }

    @Test
    fun aHeldPlantsFeedOrRepotReminderComesAfterAHoldThatExpiredUnconfirmed() {
        allow()
        runBlocking { g.settings.clearAway() }
        val shipped: () -> com.kostavukicevic.plants.caredb.CareDb? = { g.careDb }
        Garden::class.java.getDeclaredField("careDb").apply { isAccessible = true }.set(g.garden, shipped)
        // Acquired long ago, so the orchid archetype's repot is due, and never watered.
        val orchid = runBlocking {
            g.dao.upsertPlant(
                PlantEntity(name = "Orchid", placeId = place(g, "Hall"), archetypeId = "indoor-epiphytic-orchid", canopyWidthCm = 20.0, potVolumeL = 1.0, acquiredOn = "2020-01-01", addedOn = day(-30).toString()),
            )
        }
        backFromThreeNights()
        // The return day and the day after: held, so neither job says anything about the plant.
        for (days in 0..1) {
            passDays(days)
            runBlocking {
                g.scheduler.runPrompt(orchid)
                g.scheduler.runReminder(orchid, g.garden.today())
            }
            assertNull(nm.getNotification(Notifier.promptId(orchid)))
        }
        app.getSystemService(NotificationManager::class.java).cancelAll()
        passDays(2)
        assertTrue(runBlocking { g.garden.status(orchid) }!!.reminders.isNotEmpty())
        runBlocking { g.scheduler.runPrompt(orchid) }
        assertTrue(nm.getNotification(Notifier.promptId(orchid)) != null)
        assertTrue(g.scheduler.alertPosted(Scheduler.remindersKey(orchid, runBlocking { g.garden.today() })))
    }

    @Test
    fun aWaitedPlantsFeedOrRepotReminderIsLeftForItsOwnJob() {
        allow()
        runBlocking { g.settings.clearAway() }
        val shipped: () -> com.kostavukicevic.plants.caredb.CareDb? = { g.careDb }
        Garden::class.java.getDeclaredField("careDb").apply { isAccessible = true }.set(g.garden, shipped)
        // Acquired long ago, so the orchid archetype's repot is due, and never watered.
        val orchid = runBlocking {
            g.dao.upsertPlant(
                PlantEntity(name = "Orchid", placeId = place(g, "Hall"), archetypeId = "indoor-epiphytic-orchid", canopyWidthCm = 20.0, potVolumeL = 1.0, acquiredOn = "2020-01-01", addedOn = day(-30).toString()),
            )
        }
        backFromThreeNights()
        val s = runBlocking { g.garden.status(orchid) }!!
        assertTrue(s.today.isPrompt() && s.reminders.isNotEmpty())
        runBlocking { g.scheduler.runPrompt(orchid) }
        assertEquals(backText(1), back()!!.extras.getCharSequence(Notification.EXTRA_TITLE).toString())
        assertFalse(g.scheduler.alertPosted(Scheduler.remindersKey(orchid, runBlocking { g.garden.today() })))
    }

    @Test
    fun welcomeBackIsNotPostedWhenNothingWaited() {
        allow()
        runBlocking { g.settings.clearAway() }
        // No plants.
        backFromThreeNights()
        assertFalse(runBlocking { g.scheduler.runBack() })

        // A plant watered on the return day before the job ran no longer needs anyone.
        val fern = oldPlant("Fern", place(g, "Hall"))
        runBlocking { g.garden.watered(fern, ranOutOfBottom = true) }
        assertFalse(runBlocking { g.scheduler.runBack() })
        assertTrue(nm.allNotifications.isEmpty())

        // A trip ended by "I'm back" on its leave day had no nights: nothing is armed.
        runBlocking {
            g.garden.setAway(AwayPeriod(day(0), day(3)))
            g.scheduler.reschedule()
            g.homecoming.imBack()
            g.scheduler.reschedule()
        }
        assertNull(jobAt("back"))
        assertFalse(runBlocking { g.scheduler.runBack() })
        assertTrue(nm.allNotifications.isEmpty())
    }

    @Test
    fun welcomeBackIsPostedOncePerTrip() {
        allow()
        runBlocking { g.settings.clearAway() }
        oldPlant("Fern", place(g, "Hall"))
        backFromThreeNights()
        assertTrue(runBlocking { g.scheduler.runBack() })
        back()!!
        app.getSystemService(NotificationManager::class.java).cancelAll()
        // Posted for this trip: rescheduling arms nothing more, and a job left over posts nothing.
        runBlocking { g.scheduler.reschedule() }
        assertNull(jobAt("back"))
        assertFalse(runBlocking { g.scheduler.runBack() })
        assertTrue(nm.allNotifications.isEmpty())
    }

    // ---- Bringing a plant in for the cold, and taking it back out (D110) -----------------------

    /** Sets the garden's clock to [at]. */
    private fun setNow(at: Instant) {
        val now: () -> Instant = { at }
        Garden::class.java.getDeclaredField("now").apply { isAccessible = true }.set(g.garden, now)
    }

    private fun coldNotification(e: AlertEvent): Notification {
        runBlocking { g.scheduler.runNight(AlertAck.of(e), day(2)) }
        return nm.getNotification(Notifier.ALERT_TAG, Notifier.alertId(AlertAck.of(e)))
    }

    private fun boris(): Long = runBlocking { g.garden.plants.first() }.single { it.name == "Boris" }.id

    private fun stays() = runBlocking { g.garden.coldStays(g.garden.statuses()) { p, d -> g.scheduler.morningAt(p, d, zone) } }

    @Test
    fun broughtInOnTheColdNotificationAsksWhereEvenWithOneIndoorPlaceAndDetailsOpensThePage() {
        allow()
        val e = coldSpell()
        place(g, "Hall")
        val n = coldNotification(e)
        assertEquals(listOf(R.string.notif_action_brought_in, R.string.bring_in_details).map { app.getString(it) }, n.actions.map { it.title.toString() })
        // An activity, so with the app closed it starts on the chooser; nothing is stored by the tap itself.
        val broughtIn = shadowOf(n.actions[0].actionIntent).savedIntent
        assertEquals(MainActivity::class.java.name, broughtIn.component?.className)
        assertEquals(Screen.BringIn(listOf(boris())), MainActivity.notificationScreen(broughtIn))
        assertEquals(Screen.AlertHelp(AlertKind.COLD, e.start), MainActivity.notificationScreen(shadowOf(n.actions[1].actionIntent).savedIntent))
        assertNull(runBlocking { g.garden.status(boris()) }!!.inside)
    }

    @Test
    fun withSeveralPlantsBroughtInAsksForEachOfThem() {
        allow()
        coldSpell()
        val balcony = runBlocking { g.garden.plant(boris()) }!!.placeId
        val juniper = runBlocking { g.garden.savePlant(PlantEntity(name = "Juniper", placeId = balcony, archetypeId = "hardy-potted-conifer", canopyWidthCm = 20.0, potVolumeL = 0.5, acquiredOn = "2026-01-01")) }
        val both = runBlocking { g.garden.alertEvents() }.single()
        assertEquals(2, both.plants.size)
        assertTrue(Notifier.postNight(app, AlertAck.of(both), both, -8.0, boris = false))
        val n = nm.getNotification(Notifier.ALERT_TAG, Notifier.alertId(AlertAck.of(both)))
        assertEquals(Screen.BringIn(listOf(boris(), juniper)), MainActivity.notificationScreen(shadowOf(n.actions[0].actionIntent).savedIntent))
    }

    @Test
    fun storingTheLastPlantInsideTakesTheNotificationDown() {
        allow()
        val e = coldSpell()
        val hall = place(g, "Hall")
        coldNotification(e)
        assertTrue(runBlocking { g.scheduler.broughtIn(boris(), hall) })
        // Nothing of the event is left outside, so it is gone and its notification with it.
        assertTrue(runBlocking { g.garden.alertEvents() }.isEmpty())
        assertTrue(nm.allNotifications.isEmpty())
    }

    @Test
    fun aSecondStoreForAPlantAlreadyInsideAddsNoStay() {
        allow()
        coldSpell()
        val hall = place(g, "Hall")
        val kitchen = place(g, "Kitchen")
        assertTrue(runBlocking { g.scheduler.broughtIn(boris(), hall) })
        // A double tap, or a tap for a plant already inside, stores nothing more.
        assertFalse(runBlocking { g.scheduler.broughtIn(boris(), hall) })
        assertFalse(runBlocking { g.scheduler.broughtIn(boris(), kitchen) })
        assertEquals(listOf("BROUGHT_IN"), moves(g, boris()))
        assertEquals(hall, runBlocking { g.garden.status(boris()) }!!.inside?.id)
    }

    @Test
    fun storingIntoAPlaceNoLongerIndoorsStoresNothingAndLeavesTheNotificationUp() {
        allow()
        val e = coldSpell()
        val hall = place(g, "Hall")
        coldNotification(e)
        // The hall was made an outdoor place after the chooser was shown.
        runBlocking { g.garden.savePlace(g.garden.place(hall)!!.copy(outdoor = true)) }
        assertFalse(runBlocking { g.scheduler.broughtIn(boris(), hall) })
        assertNull(runBlocking { g.garden.status(boris()) }!!.inside)
        assertNotNull(nm.getNotification(Notifier.ALERT_TAG, Notifier.alertId(AlertAck.of(e))))
    }

    @Test
    fun noTakeOutWhileAColdNightIsAheadThenOneOnTheMorningAfterTheLast() {
        allow()
        coldSpell()
        val hall = place(g, "Hall")
        val id = boris()
        assertTrue(runBlocking { g.scheduler.broughtIn(id, hall) })
        val balcony = runBlocking { g.garden.places.first() }.single { it.outdoor }
        val out = g.scheduler.morningAt(balcony, day(4), zone)
        assertEquals(out, stays().single().outAt)

        // Today, and up to the morning after the last cold night: no prompt; the job waits for that morning.
        runBlocking { g.scheduler.reschedule() }
        assertAbout(out, jobAt("takeout-$id"), "take-out")
        for (at in listOf(Clock.System.now(), out - 12.hours, out - 1.minutes)) {
            setNow(at)
            assertTrue(runBlocking { g.garden.takeOuts(g.garden.statuses()) { p, d -> g.scheduler.morningAt(p, d, zone) } }.isEmpty())
            assertFalse(runBlocking { g.scheduler.runTakeOut(id) })
        }
        assertTrue(nm.allNotifications.isEmpty())

        // The morning after it.
        setNow(out + 1.minutes)
        assertTrue(runBlocking { g.scheduler.runTakeOut(id) })
        // Once per stay.
        assertFalse(runBlocking { g.scheduler.runTakeOut(id) })
        val n = nm.getNotification(Notifier.TAKE_OUT_TAG, id.toInt())
        assertEquals("Take Boris back out to Balcony", n.extras.getString(Notification.EXTRA_TITLE))
        assertEquals(listOf(app.getString(R.string.inside_taken_out)), n.actions.map { it.title.toString() })

        tap(n.actions[0])
        waitUntil("the plant is back out") { runBlocking { g.garden.status(id) }?.inside == null }
        assertEquals(listOf("BROUGHT_IN", "TAKEN_OUT"), moves(g, id))
        waitUntil("the notification is taken down") { nm.allNotifications.isEmpty() }
        // The stay is over: nothing more to take out.
        assertTrue(stays().isEmpty())
    }

    @Test
    fun aPlantBroughtInWithNoColdAheadGetsNoTakeOut() {
        allow()
        val placeId = runBlocking { g.garden.savePlace(BALCONY.copy(id = 0)) }
        val id = plant(g, "Boris", placeId)
        val hall = place(g, "Hall")
        assertTrue(runBlocking { g.scheduler.broughtIn(id, hall) })
        assertTrue(stays().isEmpty())
        runBlocking { g.scheduler.reschedule() }
        assertNull(jobAt("takeout-$id"))
        assertFalse(runBlocking { g.scheduler.runTakeOut(id) })
    }

    @Test
    fun broughtInToAPlaceThatIsNotIndoorsStoresNothing() {
        coldSpell()
        val balcony = runBlocking { g.garden.places.first() }.single { it.outdoor }
        assertFalse(runBlocking { g.scheduler.broughtIn(boris(), balcony.id) })
        assertNull(runBlocking { g.garden.status(boris()) }!!.inside)
    }
}
