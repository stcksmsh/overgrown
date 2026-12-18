// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.ui

import android.Manifest
import android.app.Application
import android.app.NotificationManager
import android.content.Intent
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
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
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The "What to do" page for heat, heavy rain, wind and waterlogging, from the Today card and the notification. */
@RunWith(RobolectricTestRunner::class)
class AlertHelpOtherKindsTest {

    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(RegisterHostActivity()).around(compose)

    private val app = ApplicationProvider.getApplicationContext<Application>()

    private fun s(id: Int, vararg args: Any) = compose.activity.getString(id, *args)

    private fun waitFor(text: String) =
        compose.waitUntil(10_000) { compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty() }

    /** A fetched day [n] days from today (Tuesday 24 November): mild nights, so no cold alert joins in. */
    private class Day(val n: Int, val max: Double = 22.0, val rain: Double = 0.0, val wind: Double? = null)

    /**
     * One plant on a balcony with [days] of weather and nothing else fetched; returns its one event. [basil] is the
     * shipped basil (waterlogging sensitive) in a pot with no drainage holes; otherwise a plant with no care data.
     */
    private fun garden(vararg days: Day, basil: Boolean = false): AlertEvent {
        val (g, db) = fixedClockGraph()
        val placeId = runBlocking { g.garden.savePlace(BALCONY.copy(id = 0)) }
        val today = g.garden.today()
        val fetched = PLANT_TEST_NOW.toEpochMilliseconds()
        runBlocking {
            db.dao().upsertWeather(
                days.map {
                    WeatherDayEntity(
                        placeId, today.plus(DatePeriod(days = it.n)).toString(), 15.0, it.max, it.rain, meanWindMs = it.wind,
                        provider = "OPEN_METEO", fetchedAtEpochMs = fetched,
                    )
                },
            )
        }
        val plant = PlantEntity(name = "Boris", placeId = placeId, canopyWidthCm = 20.0, potVolumeL = 2.0, acquiredOn = "2026-01-01")
        runBlocking {
            g.garden.savePlant(
                if (basil) {
                    plant.copy(name = "Basil", speciesSlug = "ocimum-basilicum", archetypeId = "outdoor-leafy-herb", drainageHoles = false)
                } else {
                    plant
                },
            )
        }
        return runBlocking { g.garden.alertEvents() }.single()
    }

    private fun heat() = garden(Day(0), Day(1, max = 34.0), Day(2, max = 36.2), Day(3, max = 33.5))
    private fun rain() = garden(Day(0), Day(1, rain = 24.5), Day(2, rain = 31.0), Day(3))
    private fun wind() = garden(Day(0, wind = 4.0), Day(1, wind = 11.0), Day(2, wind = 13.4), Day(3, wind = 10.2))

    // Four wet days to yesterday, the first cut off by a dry day before the last three.
    private fun waterlogging() = garden(
        Day(-5, rain = 9.0), Day(-4, rain = 0.0), Day(-3, rain = 6.0), Day(-2, rain = 12.5), Day(-1, rain = 3.0), Day(0), Day(1),
        basil = true,
    )

    /** Opens Today, taps [e]'s card and checks that its page shows [heading] and exactly [spoken] as its days. */
    private fun tapCardAndExpect(e: AlertEvent, heading: Int, peak: Int, vararg spoken: String) {
        compose.setContent { OvergrownTheme { App(null) } }
        val card = Texts.eventCard(compose.activity, e, TODAY)
        waitFor(card)
        compose.onNodeWithText(card).performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
        waitFor(s(heading))
        for (line in spoken) compose.onNode(hasContentDescription(line)).assertExists()
        compose.onAllNodes(hasContentDescription(", ${s(peak)}", substring = true)).assertCountEquals(1)
        // Today, the day before the event, is not on the page.
        compose.onAllNodes(hasContentDescription("Tuesday 24 November", substring = true)).assertCountEquals(0)
        compose.onNodeWithText(s(R.string.help_plants, e.plants.single().name)).assertExists()
    }

    @Test
    fun tappingAHeatCardOpensThePageWithEachDaysMaximumAndTheHottestMarked() {
        val e = heat()
        assertEquals(AlertKind.HEAT, e.kind)
        tapCardAndExpect(
            e, R.string.help_days, R.string.help_mark_hottest,
            "Wednesday 25 November, high 34.0 degrees",
            "Thursday 26 November, high 36.2 degrees, ${s(R.string.help_mark_hottest)}",
            "Friday 27 November, high 33.5 degrees",
        )
        compose.onNodeWithText("36.2 °C", useUnmergedTree = true).assertExists()
    }

    @Test
    fun tappingAHeavyRainCardOpensThePageWithEachDaysRainAndTheWettestMarked() {
        val e = rain()
        assertEquals(AlertKind.HEAVY_RAIN, e.kind)
        tapCardAndExpect(
            e, R.string.help_days, R.string.help_mark_wettest,
            "Wednesday 25 November, rain 24.5 millimetres",
            "Thursday 26 November, rain 31.0 millimetres, ${s(R.string.help_mark_wettest)}",
        )
        compose.onNodeWithText("31.0 mm", useUnmergedTree = true).assertExists()
    }

    @Test
    fun tappingAWindCardOpensThePageWithEachDaysMeanWindAndTheWindiestMarked() {
        val e = wind()
        assertEquals(AlertKind.WIND, e.kind)
        tapCardAndExpect(
            e, R.string.help_days, R.string.help_mark_windiest,
            "Wednesday 25 November, wind 11.0 metres per second",
            "Thursday 26 November, wind 13.4 metres per second, ${s(R.string.help_mark_windiest)}",
            "Friday 27 November, wind 10.2 metres per second",
        )
        compose.onNodeWithText("13.4 m/s", useUnmergedTree = true).assertExists()
    }

    @Test
    fun tappingAWaterloggingCardOpensThePageWithTheWetDaysThatRaisedItAndTheWettestMarked() {
        val e = waterlogging()
        assertEquals(AlertKind.WATERLOGGING, e.kind)
        tapCardAndExpect(
            e, R.string.help_wet_days, R.string.help_mark_wettest,
            "Saturday 21 November, rain 6.0 millimetres",
            "Sunday 22 November, rain 12.5 millimetres, ${s(R.string.help_mark_wettest)}",
            "Monday 23 November, rain 3.0 millimetres",
        )
        // The wet day before the dry one did not count towards the alert.
        compose.onAllNodes(hasContentDescription("Thursday 19 November", substring = true)).assertCountEquals(0)
    }

    @Test
    fun eachKindsNotificationOpensItsPage() {
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        Notifier.createChannels(app)
        val nm = shadowOf(app.getSystemService(NotificationManager::class.java))
        for ((kind, type) in listOf(
            AlertKind.HEAT to AlertType.HEAT,
            AlertKind.HEAVY_RAIN to AlertType.HEAVY_RAIN,
            AlertKind.WIND to AlertType.WIND,
            AlertKind.WATERLOGGING to AlertType.WATERLOGGING,
        )) {
            val e = event(kind, type, 25, 26, "Boris")
            Notifier.postAlert(app, e, TODAY, boris = false)
            val intent: Intent = shadowOf(nm.getNotification(Notifier.ALERT_TAG, Notifier.alertId(AlertAck.of(e))).contentIntent).savedIntent
            assertEquals(kind.name, intent.getStringExtra(MainActivity.EXTRA_ALERT_KIND))
            assertEquals("2026-11-25", intent.getStringExtra(MainActivity.EXTRA_ALERT_START))
            assertEquals("overgrown://alert/$kind/2026-11-25", intent.dataString)
            assertEquals(Screen.AlertHelp(kind, LocalDate(2026, 11, 25)), MainActivity.alertScreen(intent))
        }
    }

    @Test
    fun aNotificationTappedAfterAHeatWaveEndedOpensToday() {
        heat()
        // Posted for a heat wave from 1 December the forecast no longer has.
        compose.setContent { OvergrownTheme { App(null, openAlert = Screen.AlertHelp(AlertKind.HEAT, LocalDate(2026, 12, 1))) } }
        compose.waitUntil(10_000) { compose.onAllNodes(hasText(s(R.string.today_title)) and isHeading()).fetchSemanticsNodes().isNotEmpty() }
        compose.onAllNodesWithText(s(R.string.help_days)).assertCountEquals(0)
    }

    @Test
    fun aNotificationTappedForAWaterloggingAlertThatCleared() {
        useTestDatabase()
        compose.setContent { OvergrownTheme { App(null, openAlert = Screen.AlertHelp(AlertKind.WATERLOGGING, TODAY)) } }
        compose.waitUntil(10_000) { compose.onAllNodes(hasText(s(R.string.today_title)) and isHeading()).fetchSemanticsNodes().isNotEmpty() }
        compose.onAllNodesWithText(s(R.string.help_wet_days)).assertCountEquals(0)
    }

    /** The page for [type] shows its steps in order, numbered, then its Why line, and Done answers it. */
    private fun showsStepsAndWhy(kind: AlertKind, type: AlertType, first: Int, why: Int, days: List<EventNight>) {
        assertEquals(first, helpSteps(type).first())
        assertEquals(why, helpWhy(type))
        var done = 0
        compose.setContent { OvergrownTheme { AlertHelpContent(otherEvent(kind, type, days.size), days, TODAY, onBack = {}, onDone = { done++ }) } }
        for ((i, step) in helpSteps(type).withIndex()) {
            compose.onNodeWithText(s(step)).performScrollTo()
            compose.onNodeWithText("${i + 1}.").assertExists()
        }
        compose.onNodeWithText(s(why)).performScrollTo()
        // No cold step on a page for another kind.
        compose.onAllNodesWithText(s(R.string.help_step_bring_in)).assertCountEquals(0)
        compose.onAllNodesWithText(s(R.string.help_step_wall)).assertCountEquals(0)
        for (h in listOf(R.string.help_title, R.string.help_steps, R.string.help_why)) {
            compose.onNode(hasText(s(h)) and SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading)).assertExists()
        }
        compose.onNodeWithText(s(R.string.alert_done)).performScrollTo().performClick()
        assertEquals(1, done)
    }

    @Test
    fun heatShowsItsStepsAndWhy() =
        showsStepsAndWhy(AlertKind.HEAT, AlertType.HEAT, R.string.help_step_heat_shade, R.string.help_why_heat, daysOf(AlertType.HEAT, 34.0, 36.2))

    @Test
    fun heavyRainShowsItsStepsAndWhy() =
        showsStepsAndWhy(AlertKind.HEAVY_RAIN, AlertType.HEAVY_RAIN, R.string.help_step_rain_drain, R.string.help_why_rain, daysOf(AlertType.HEAVY_RAIN, 24.5))

    @Test
    fun windShowsItsStepsAndWhy() =
        showsStepsAndWhy(AlertKind.WIND, AlertType.WIND, R.string.help_step_wind_shelter, R.string.help_why_wind, daysOf(AlertType.WIND, 11.0, 13.4))

    @Test
    fun waterloggingShowsItsStepsAndWhy() =
        showsStepsAndWhy(AlertKind.WATERLOGGING, AlertType.WATERLOGGING, R.string.help_step_wet_tip, R.string.help_why_wet, daysOf(AlertType.WATERLOGGING, 6.0, 12.5))

    @Test
    fun aDayWithoutAReadingShowsNoNumberAndTheDaysAreAHeading() {
        compose.setContent {
            OvergrownTheme { AlertHelpContent(otherEvent(AlertKind.WIND, AlertType.WIND, 2), daysOf(AlertType.WIND, 12.0, null), TODAY, onBack = {}, onDone = {}) }
        }
        compose.onNode(hasContentDescription("Thursday 26 November, ${s(R.string.help_no_forecast).lowercase()}")).assertExists()
        compose.onAllNodesWithText("0.0", substring = true).assertCountEquals(0)
        compose.onNode(hasText(s(R.string.help_days)) and SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading)).assertExists()
    }

    @Test
    fun waterloggingWithNoWetDaysAtHandShowsOnlyItsDate() {
        val days = listOf(EventNight(TODAY, null, AlertType.WATERLOGGING))
        compose.setContent { OvergrownTheme { AlertHelpContent(otherEvent(AlertKind.WATERLOGGING, AlertType.WATERLOGGING, 1), days, TODAY, onBack = {}, onDone = {}) } }
        compose.onNode(hasContentDescription("Tuesday 24 November")).assertExists()
        compose.onAllNodesWithText(s(R.string.help_no_forecast)).assertCountEquals(0)
        compose.onNodeWithText(s(R.string.help_why_wet)).performScrollTo()
    }
}

/** An event of [kind] over [days] days from 25 November (waterlogging: on 24 November), for [names]. */
internal fun otherEvent(kind: AlertKind, type: AlertType, days: Int, vararg names: String = arrayOf("Boris")): AlertEvent {
    val start = if (kind == AlertKind.WATERLOGGING) TODAY else LocalDate(2026, 11, 25)
    return AlertEvent(
        kind, start, if (kind == AlertKind.WATERLOGGING) start else start.plus(DatePeriod(days = days - 1)), type,
        names.mapIndexed { i, n -> PlantEntity(id = i + 1L, name = n, placeId = 1, canopyWidthCm = 20.0, potVolumeL = 2.0, acquiredOn = "2026-01-01") },
    )
}

/** Days from 25 November with [values]; for waterlogging, the wet days running up to 24 November. */
internal fun daysOf(type: AlertType, vararg values: Double?): List<EventNight> {
    val first = if (type == AlertType.WATERLOGGING) TODAY.plus(DatePeriod(days = -values.size)) else LocalDate(2026, 11, 25)
    return values.mapIndexed { i, v -> EventNight(first.plus(DatePeriod(days = i)), v, type) }
}

/** The page for heat (light and dark), heavy rain, wind and waterlogging (light). Any changed pixel fails. */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w400dp-h1600dp-xhdpi")
class AlertHelpOtherKindsScreenshotTest(private val dark: Boolean) {

    private val exact = RoborazziOptions(
        compareOptions = RoborazziOptions.CompareOptions(changeThreshold = 0f, imageComparator = SimpleImageComparator(maxDistance = 0f)),
    )

    private fun capture(name: String, e: AlertEvent, days: List<EventNight>) =
        captureRoboImage("src/test/snapshots/alert_help_${name}_${if (dark) "dark" else "light"}.png", roborazziOptions = exact) {
            OvergrownTheme(dark = dark) {
                Box(Modifier.width(400.dp).background(Overgrown.colors.ground)) { AlertHelpContent(e, days, TODAY, onBack = {}, onDone = {}) }
            }
        }

    // Three hot days for two plants, so the page lists both.
    @Test
    fun heat() = capture("heat", otherEvent(AlertKind.HEAT, AlertType.HEAT, 3, "Boris", "Fern"), daysOf(AlertType.HEAT, 34.0, 36.2, 33.5))

    @Test
    fun heavyRain() {
        if (!dark) capture("heavy_rain", otherEvent(AlertKind.HEAVY_RAIN, AlertType.HEAVY_RAIN, 2), daysOf(AlertType.HEAVY_RAIN, 24.5, 31.0))
    }

    // A day past the forecast's end has no number.
    @Test
    fun wind() {
        if (!dark) capture("wind", otherEvent(AlertKind.WIND, AlertType.WIND, 3), daysOf(AlertType.WIND, 11.0, 13.4, null))
    }

    @Test
    fun waterlogging() {
        if (!dark) capture("waterlogging", otherEvent(AlertKind.WATERLOGGING, AlertType.WATERLOGGING, 1, "Basil"), daysOf(AlertType.WATERLOGGING, 6.0, 12.5, 3.0))
    }

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "dark={0}")
        fun params() = listOf(arrayOf<Any>(false), arrayOf<Any>(true))
    }
}
