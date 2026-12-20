// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.ui

import android.Manifest
import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.dropbox.differ.SimpleImageComparator
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.captureScreenRoboImage
import com.kostavukicevic.plants.Graph
import com.kostavukicevic.plants.R
import com.kostavukicevic.plants.data.AwayPeriod
import com.kostavukicevic.plants.data.PlantEntity
import com.kostavukicevic.plants.notify.Notifier
import com.kostavukicevic.plants.ui.theme.OvergrownTheme
import java.util.TimeZone
import kotlin.time.Instant
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.LocalDate
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Golden images of "Going away" (D95), light at 1.0x: Today with the entry, the sheet open, and the banner while away;
 * the sheet with every return day (D137) at 1.0x and 2.0x; Today with two plants due while away (D147), light and
 * dark at 1.0x and 2.0x, and with them due the day before a trip.
 * Thursday 26 November 2026 at 17:00, so the sheet leaves tomorrow.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w400dp-h800dp-xhdpi")
class AwayScreenshotTest {

    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(RegisterHostActivity()).around(compose)

    private val exact = RoborazziOptions(
        compareOptions = RoborazziOptions.CompareOptions(changeThreshold = 0f, imageComparator = SimpleImageComparator(maxDistance = 0f)),
    )

    private lateinit var g: Graph
    private var zone: TimeZone? = null

    @Before
    fun setUp() {
        zone = TimeZone.getDefault()
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
        // Reminders on, so Today shows no reminders-off line above the cards.
        val app = ApplicationProvider.getApplicationContext<Application>()
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        Notifier.createChannels(app)
        g = fixedClockGraph({ Instant.parse("2026-11-26T17:00:00Z") }).first
        runBlocking { g.settings.clearAway() }
        val hall = place(g, "Hall")
        plant(g, "Fern", hall)
        plant(g, "Pachira", hall)
    }

    @After
    fun restoreZone() = TimeZone.setDefault(zone)

    private fun s(id: Int) = compose.activity.getString(id)

    private var dark = false

    private fun show() = compose.setContent {
        OvergrownTheme(dark = dark) { HomeScreen(onPlant = {}, onAdd = {}, onPlaces = {}, onSettings = {}) }
    }

    private fun waitFor(text: String) = compose.waitUntil(10_000) { compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty() }

    private fun open() {
        waitFor(s(R.string.away_going))
        compose.onNodeWithText(s(R.string.away_going)).performScrollTo().performClick()
    }

    @OptIn(ExperimentalRoborazziApi::class)
    private fun capture(name: String, scale: String = "1.0") {
        compose.waitForIdle()
        captureScreenRoboImage("src/test/snapshots/away_${name}_${if (dark) "dark" else "light"}_${scale}x.png", roborazziOptions = exact)
    }

    /** The sheet with every return day: "Longer…" tapped. */
    private fun openLonger() {
        show()
        open()
        waitFor(s(R.string.away_longer))
        compose.onNodeWithText(s(R.string.away_longer)).performScrollTo().performClick()
        compose.waitUntil(10_000) { compose.onAllNodes(hasText(s(R.string.away_longer))).fetchSemanticsNodes().isEmpty() }
    }

    @Test
    fun chipsClosed() {
        show()
        waitFor(s(R.string.away_going))
        compose.onNodeWithText(s(R.string.away_going)).performScrollTo()
        capture("A_closed")
    }

    @Test
    fun chipsSheet() {
        show()
        open()
        waitFor(s(R.string.away_back_on))
        capture("A_sheet")
    }

    @Test
    fun longerSheet() {
        openLonger()
        capture("longer")
    }

    @Test
    @Config(qualifiers = "w400dp-h800dp-xhdpi", fontScale = 2.0f)
    fun longerSheetAtLargeText() {
        openLonger()
        capture("longer", scale = "2.0")
    }

    @Test
    fun banner() {
        // Left today: a trip leaving tomorrow is still upcoming (D137).
        runBlocking { g.garden.setAway(AwayPeriod(LocalDate(2026, 11, 26), LocalDate(2026, 11, 30))) }
        show()
        waitFor(compose.activity.getString(R.string.away_until, "Monday"))
        capture("banner")
    }

    /** Two evenly moist plants acquired a week ago, so each asks for a soil check today, as in CheckInTest. */
    private fun twoDue() = runBlocking {
        val acquired = LocalDate.fromEpochDays(g.garden.today().toEpochDays() - 7).toString()
        val landing = place(g, "Landing")
        for (name in listOf("Asparagus fern", "Boston fern")) {
            g.garden.savePlant(PlantEntity(name = name, placeId = landing, archetypeId = "indoor-moisture-loving", canopyWidthCm = 27.0, potVolumeL = 2.0, acquiredOn = acquired))
        }
    }

    /**
     * Away since yesterday with [twoDue] and the two resting plants due too: the quiet line in place of their cards, and
     * their tiles saying they wait. Since yesterday, as on the leave day "Before you go" lists them and the line leaves
     * them out.
     */
    private fun dueWhileAway(scale: String) {
        twoDue()
        runBlocking { g.garden.setAway(AwayPeriod(LocalDate(2026, 11, 25), LocalDate(2026, 11, 30))) }
        show()
        compose.waitUntil(10_000) { compose.onAllNodes(hasTestTag(AWAY_WAITING_TAG)).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag(AWAY_WAITING_TAG).performScrollTo()
        capture("due", scale)
    }

    @Test
    fun dueWhileAwayLight() = dueWhileAway("1.0")

    @Test
    fun dueWhileAwayDark() {
        dark = true
        dueWhileAway("1.0")
    }

    @Test
    @Config(qualifiers = "w400dp-h800dp-xhdpi", fontScale = 2.0f)
    fun dueWhileAwayAtLargeText() = dueWhileAway("2.0")

    @Test
    @Config(qualifiers = "w400dp-h800dp-xhdpi", fontScale = 2.0f)
    fun dueWhileAwayDarkAtLargeText() {
        dark = true
        dueWhileAway("2.0")
    }

    @Test
    fun dueTheDayBeforeATrip() {
        twoDue()
        runBlocking { g.garden.setAway(AwayPeriod(LocalDate(2026, 11, 27), LocalDate(2026, 11, 30))) }
        show()
        waitFor(s(R.string.today_soil_question))
        capture("tomorrow")
    }
}
