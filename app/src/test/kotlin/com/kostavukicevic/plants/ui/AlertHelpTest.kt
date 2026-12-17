// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.ui

import android.Manifest
import android.app.Application
import android.app.NotificationManager
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.dropbox.differ.SimpleImageComparator
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.captureRoboImage
import com.kostavukicevic.plants.App
import com.kostavukicevic.plants.Graph
import com.kostavukicevic.plants.MainActivity
import com.kostavukicevic.plants.R
import com.kostavukicevic.plants.Screen
import com.kostavukicevic.plants.Texts
import com.kostavukicevic.plants.data.AlertAck
import com.kostavukicevic.plants.data.AlertEvent
import com.kostavukicevic.plants.data.AlertKind
import com.kostavukicevic.plants.data.EventNight
import com.kostavukicevic.plants.data.PlantEntity
import com.kostavukicevic.plants.data.WeatherDayEntity
import com.kostavukicevic.plants.engine.AlertType
import com.kostavukicevic.plants.notify.Notifier
import com.kostavukicevic.plants.ui.theme.Overgrown
import com.kostavukicevic.plants.ui.theme.OvergrownTheme
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.plus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The "What to do" page a cold alert opens, from the Today card and from its notification. */
@RunWith(RobolectricTestRunner::class)
class AlertHelpTest {

    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(RegisterHostActivity()).around(compose)

    private val app = ApplicationProvider.getApplicationContext<Application>()

    private fun s(id: Int, vararg args: Any) = compose.activity.getString(id, *args)

    private fun waitFor(text: String, description: Boolean = false) =
        compose.waitUntil(10_000) { compose.onAllNodes(if (description) hasContentDescription(text) else hasText(text)).fetchSemanticsNodes().isNotEmpty() }

    /**
     * Boris, a potted conifer in a 0.5 L pot on the balcony, with a week of nights from -2 to -5.2 from 24 November.
     * The -2 night is too mild for his pot, so his root freeze event runs over the six nights after it.
     */
    private fun boris(): Pair<Graph, AlertEvent> {
        val (g, db) = fixedClockGraph()
        val placeId = runBlocking { g.garden.savePlace(BALCONY.copy(id = 0)) }
        val today = g.garden.today()
        val fetched = PLANT_TEST_NOW.toEpochMilliseconds()
        val days = listOf(-2.0, -3.1, -3.6, -4.2, -5.2, -4.4, -3.3).mapIndexed { n, t ->
            WeatherDayEntity(placeId, today.plus(DatePeriod(days = n)).toString(), t, t + 6, 0.0, provider = "OPEN_METEO", fetchedAtEpochMs = fetched)
        }
        runBlocking { db.dao().upsertWeather(days) }
        runBlocking {
            g.garden.savePlant(
                PlantEntity(name = "Boris", placeId = placeId, archetypeId = "hardy-potted-conifer", canopyWidthCm = 20.0, potVolumeL = 0.5, acquiredOn = "2026-01-01"),
            )
        }
        return g to runBlocking { g.garden.alertEvents() }.single()
    }

    @Test
    fun tappingAColdCardOpensThePageWithEveryNightItsMinimumAndTheColdestMarked() {
        val (g, e) = boris()
        assertEquals(AlertKind.COLD, e.kind)
        assertEquals(AlertType.ROOT_FREEZE_CAUTION, e.severity)
        compose.setContent { OvergrownTheme { App(null) } }
        val card = Texts.eventCard(compose.activity, e, g.garden.today())
        waitFor(card)
        compose.onNodeWithText(card).performScrollTo().performSemanticsAction(SemanticsActions.OnClick)

        waitFor(s(R.string.help_bring_in))
        // 24 November 2026 is a Tuesday; the event's six nights run from Wednesday the 25th.
        for (spoken in listOf(
            "Wednesday 25 November, low minus 3.1 degrees",
            "Thursday 26 November, low minus 3.6 degrees",
            "Friday 27 November, low minus 4.2 degrees",
            "Saturday 28 November, low minus 5.2 degrees, ${s(R.string.help_mark_coldest)}",
            "Sunday 29 November, low minus 4.4 degrees",
            "Monday 30 November, low minus 3.3 degrees",
        )) compose.onNode(hasContentDescription(spoken)).assertExists()
        compose.onAllNodes(hasContentDescription(", ${s(R.string.help_mark_coldest)}", substring = true)).assertCountEquals(1)
        // The mild night before the event is not on the page.
        compose.onAllNodes(hasContentDescription("Tuesday 24 November", substring = true)).assertCountEquals(0)
        compose.onNodeWithText(s(R.string.help_plants, "Boris")).assertExists()
    }

    @Test
    fun theTitleAndSectionsAreHeadings() {
        compose.setContent { OvergrownTheme { AlertHelpContent(sample(AlertType.FROST, 2), nightsOf(AlertType.FROST, 1.5, 0.4), TODAY, onBack = {}, onDone = {}) } }
        for (h in listOf(R.string.help_title, R.string.help_why, R.string.help_bring_in, R.string.help_stay_out)) {
            compose.onNode(hasText(s(h)) and SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading)).assertExists()
        }
    }

    @Test
    fun frostLeadsWithBringingThePlantInOrCoveringItAndShowsItsStepsAndWhy() {
        assertEquals(R.string.help_step_bring_in, helpSteps(AlertType.FROST).first())
        assertEquals(R.string.help_step_bring_in, helpSteps(AlertType.COLD).first())
        assertEquals(R.string.help_step_shelter, helpSteps(AlertType.ROOT_FREEZE_STRONG).first())
        var asked = 0
        compose.setContent { OvergrownTheme { AlertHelpContent(sample(AlertType.FROST, 2), nightsOf(AlertType.FROST, 1.5, 0.4), TODAY, onBack = {}, onBringIn = { asked++ }, onDone = {}) } }
        // Two numbered lists: bringing it in, and if it stays outside.
        compose.onAllNodesWithText("1.").assertCountEquals(2)
        compose.onNodeWithText(s(R.string.help_step_bring_in)).assertExists()
        for (step in helpSteps(AlertType.FROST)) compose.onNodeWithText(s(step)).performScrollTo()
        compose.onNodeWithText(s(R.string.help_why_frost)).performScrollTo()
        // A root freeze step is not a tender plant's.
        compose.onAllNodesWithText(s(R.string.help_step_wall)).assertCountEquals(0)
        compose.onNodeWithText(s(R.string.notif_action_brought_in)).performScrollTo().performClick()
        assertEquals(1, asked)
    }

    @Test
    fun theColdPageReadsWhyThenBringingInThenStayingOutAndHasNoTicksOrDone() {
        compose.setContent { OvergrownTheme { AlertHelpContent(sample(AlertType.FROST, 2), nightsOf(AlertType.FROST, 1.5, 0.4), TODAY, onBack = {}, onBringIn = {}, onDone = {}) } }
        fun y(text: String) = compose.onNodeWithText(text).fetchSemanticsNode().positionInRoot.y
        val night = Texts.spokenDay(compose.activity, AlertKind.COLD, LocalDate(2026, 11, 25), 1.5)
        // The why with the nights' lows, the bring-in steps, then what to do for a plant left outside.
        val order = listOf(
            y(s(R.string.help_why)),
            y(s(R.string.help_why_frost)),
            compose.onNode(hasContentDescription(night, substring = true)).fetchSemanticsNode().positionInRoot.y,
            y(s(R.string.help_bring_in)),
            y(s(R.string.help_step_bring_in)),
            y(s(R.string.help_stay_out)),
            y(s(R.string.help_step_cover)),
        )
        assertEquals(order.sorted(), order)
        assertEquals(listOf(R.string.help_step_bring_in, R.string.help_step_indoor_spot), bringInSteps(AlertType.FROST))
        // "No unheated room?" follows the shelter step it answers, at both root freeze levels.
        for (level in listOf(AlertType.ROOT_FREEZE_CAUTION, AlertType.ROOT_FREEZE_STRONG)) {
            assertEquals(listOf(R.string.help_step_shelter, R.string.help_step_night_in, R.string.help_step_back_out), bringInSteps(level))
        }
        assertTrue(R.string.help_step_cover in stayOutSteps(AlertType.FROST))
        // Nothing to tick off and no Done: a cold spell is answered by bringing the plants in.
        compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.ToggleableState)).assertCountEquals(0)
        compose.onAllNodesWithText(s(R.string.alert_done)).assertCountEquals(0)
        compose.onAllNodesWithText(s(R.string.alert_dismiss)).assertCountEquals(0)
    }

    @Test
    fun aNightWithoutAForecastShowsNoNumberAndStrongNightsAreMarkedInAMixedEvent() {
        val nights = listOf(
            EventNight(LocalDate(2026, 11, 25), -7.0, AlertType.ROOT_FREEZE_CAUTION),
            EventNight(LocalDate(2026, 11, 26), -10.6, AlertType.ROOT_FREEZE_STRONG),
            EventNight(LocalDate(2026, 11, 27), null, AlertType.ROOT_FREEZE_CAUTION),
        )
        compose.setContent { OvergrownTheme { AlertHelpContent(sample(AlertType.ROOT_FREEZE_STRONG, nights.size), nights, TODAY, onBack = {}, onDone = {}) } }
        compose.onNode(hasContentDescription("Thursday 26 November, low minus 10.6 degrees, ${s(R.string.help_mark_coldest)}, ${s(R.string.help_mark_severe)}")).assertExists()
        compose.onNode(hasContentDescription("Wednesday 25 November, low minus 7.0 degrees")).assertExists()
        compose.onNode(hasContentDescription("Friday 27 November, ${s(R.string.help_no_forecast).lowercase()}")).assertExists()
        compose.onAllNodesWithText("0.0", substring = true).assertCountEquals(0)
    }

    @Test
    fun aColdNotificationOpensItsEventsPageAndAStaleForecastNotificationOpensTheApp() {
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        Notifier.createChannels(app)
        val nm = shadowOf(app.getSystemService(NotificationManager::class.java))
        fun contentIntent(e: AlertEvent) = run {
            Notifier.postAlert(app, e, TODAY, boris = false)
            shadowOf(nm.getNotification(Notifier.ALERT_TAG, Notifier.alertId(AlertAck.of(e))).contentIntent).savedIntent
        }

        val cold = contentIntent(event(AlertKind.COLD, AlertType.ROOT_FREEZE_CAUTION, 25, 27, "Boris"))
        assertEquals("COLD", cold.getStringExtra(MainActivity.EXTRA_ALERT_KIND))
        assertEquals("2026-11-25", cold.getStringExtra(MainActivity.EXTRA_ALERT_START))
        assertEquals(Screen.AlertHelp(AlertKind.COLD, LocalDate(2026, 11, 25)), MainActivity.alertScreen(cold))

        // Every alert kind now opens its page (AlertHelpOtherKindsTest); the stale-forecast notification still opens the app.
        Notifier.postStale(app, boris = false)
        val stale = shadowOf(nm.getNotification(null, Notifier.STALE_ID).contentIntent).savedIntent
        assertNull(stale.getStringExtra(MainActivity.EXTRA_ALERT_KIND))
        assertEquals(-1L, stale.getLongExtra(MainActivity.EXTRA_PLANT, 0L))
        assertNull(stale.data)
        assertNull(MainActivity.alertScreen(stale))
    }

    @Test
    fun aTappedNotificationForAnEventThatNoLongerExistsOpensToday() {
        useTestDatabase()
        compose.setContent { OvergrownTheme { App(null, openAlert = Screen.AlertHelp(AlertKind.COLD, LocalDate(2026, 11, 25))) } }
        compose.waitUntil(10_000) { compose.onAllNodes(hasText(s(R.string.today_title)) and isHeading()).fetchSemanticsNodes().isNotEmpty() }
        compose.onAllNodesWithText(s(R.string.help_bring_in)).assertCountEquals(0)
    }

    @Test
    fun aNotificationTappedAfterTheEventMovedOffItsDayOpensToday() {
        boris()
        // Posted for an event from 1 December that the forecast no longer has: Boris's ends on 30 November.
        compose.setContent { OvergrownTheme { App(null, openAlert = Screen.AlertHelp(AlertKind.COLD, LocalDate(2026, 12, 1))) } }
        compose.waitUntil(10_000) { compose.onAllNodes(hasText(s(R.string.today_title)) and isHeading()).fetchSemanticsNodes().isNotEmpty() }
        compose.onAllNodesWithText(s(R.string.help_bring_in)).assertCountEquals(0)
    }

    @Test
    fun aNotificationTappedWhileTheAppIsOpenReplacesWhatIsShownWithThePage() {
        val (_, e) = boris()
        var asked by mutableStateOf<Screen.AlertHelp?>(null)
        compose.setContent { OvergrownTheme { App(null, newAlert = asked, onNewAlertShown = { asked = null }) } }
        compose.waitUntil(10_000) { compose.onAllNodes(hasText(s(R.string.today_title)) and isHeading()).fetchSemanticsNodes().isNotEmpty() }
        asked = Screen.AlertHelp(e.kind, e.start)
        waitFor(s(R.string.help_bring_in))
        compose.waitUntil(10_000) { asked == null }
    }

    @Test
    fun thePageSurvivesStateRestore() {
        val (_, e) = boris()
        val restore = StateRestorationTester(compose)
        restore.setContent { OvergrownTheme { App(null, openAlert = Screen.AlertHelp(e.kind, e.start)) } }
        waitFor(s(R.string.help_bring_in))
        restore.emulateSavedInstanceStateRestore()
        waitFor(s(R.string.help_bring_in))
        assertEquals(Screen.AlertHelp(e.kind, e.start), Screen.parse(Screen.AlertHelp(e.kind, e.start).key()))
        assertEquals(Screen.Home, Screen.parse("alerthelp:NOPE:2026-11-25"))
        assertEquals(Screen.Home, Screen.parse("alerthelp:COLD"))
    }
}

/** One plant's cold event of [nights] nights from 25 November. */
internal fun sample(severity: AlertType, nights: Int, name: String = "Boris"): AlertEvent {
    val start = LocalDate(2026, 11, 25)
    return AlertEvent(
        AlertKind.COLD, start, start.plus(DatePeriod(days = nights - 1)), severity,
        listOf(PlantEntity(id = 1, name = name, placeId = 1, canopyWidthCm = 20.0, potVolumeL = 0.5, acquiredOn = "2026-01-01")),
    )
}

internal fun nightsOf(severity: AlertType, vararg mins: Double?): List<EventNight> =
    mins.mapIndexed { i, t -> EventNight(LocalDate(2026, 11, 25).plus(DatePeriod(days = i)), t, severity) }

/** The page for the three cold severities, light and dark. Any changed pixel fails. */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w400dp-h1600dp-xhdpi")
class AlertHelpScreenshotTest(private val dark: Boolean) {

    private val exact = RoborazziOptions(
        compareOptions = RoborazziOptions.CompareOptions(changeThreshold = 0f, imageComparator = SimpleImageComparator(maxDistance = 0f)),
    )

    private fun capture(name: String, e: AlertEvent, nights: List<EventNight>) =
        captureRoboImage("src/test/snapshots/alert_help_${name}_${if (dark) "dark" else "light"}.png", roborazziOptions = exact) {
            OvergrownTheme(dark = dark) {
                Box(Modifier.width(400.dp).background(Overgrown.colors.ground)) { AlertHelpContent(e, nights, TODAY, onBack = {}, onDone = {}) }
            }
        }

    // Boris: one plant in a 0.5 L pot, a week of root freeze caution nights down to -5.2. -2 does not alert for
    // his pot, so the week runs from -3.0.
    @Test
    fun rootFreezeCaution() {
        val mins = doubleArrayOf(-3.0, -3.4, -4.1, -4.6, -5.2, -4.4, -3.6)
        capture("caution", sample(AlertType.ROOT_FREEZE_CAUTION, mins.size), nightsOf(AlertType.ROOT_FREEZE_CAUTION, *mins.toTypedArray()))
    }

    // Caution and strong nights in one event, and a night past the forecast's end.
    @Test
    fun rootFreezeStrong() {
        val nights = listOf(
            EventNight(LocalDate(2026, 11, 25), -7.0, AlertType.ROOT_FREEZE_CAUTION),
            EventNight(LocalDate(2026, 11, 26), -9.4, AlertType.ROOT_FREEZE_STRONG),
            EventNight(LocalDate(2026, 11, 27), -10.6, AlertType.ROOT_FREEZE_STRONG),
            EventNight(LocalDate(2026, 11, 28), null, AlertType.ROOT_FREEZE_CAUTION),
        )
        capture("strong", sample(AlertType.ROOT_FREEZE_STRONG, nights.size), nights)
    }

    @Test
    fun frostTender() {
        capture("frost", sample(AlertType.FROST, 3, name = "Basil"), nightsOf(AlertType.FROST, 1.5, 0.4, -0.8))
    }

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "dark={0}")
        fun params() = listOf(arrayOf<Any>(false), arrayOf<Any>(true))
    }
}
