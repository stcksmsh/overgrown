// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.ui

import android.Manifest
import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.dropbox.differ.SimpleImageComparator
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.captureScreenRoboImage
import com.kostavukicevic.plants.Graph
import com.kostavukicevic.plants.R
import androidx.test.core.app.ApplicationProvider
import com.kostavukicevic.plants.data.AwayPeriod
import com.kostavukicevic.plants.notify.Notifier
import com.kostavukicevic.plants.ui.theme.OvergrownTheme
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
import java.util.TimeZone
import kotlin.time.Instant

/**
 * Golden images of "Going away" (D95), light at 1.0x: Today with the entry, the sheet open, and the banner while away;
 * and the sheet with every return day (D137) at 1.0x and 2.0x.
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

    private fun show() = compose.setContent {
        OvergrownTheme(dark = false) { HomeScreen(onPlant = {}, onAdd = {}, onPlaces = {}, onSettings = {}) }
    }

    private fun waitFor(text: String) = compose.waitUntil(10_000) { compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty() }

    private fun open() {
        waitFor(s(R.string.away_going))
        compose.onNodeWithText(s(R.string.away_going)).performScrollTo().performClick()
    }

    @OptIn(ExperimentalRoborazziApi::class)
    private fun capture(name: String, scale: String = "1.0") {
        compose.waitForIdle()
        captureScreenRoboImage("src/test/snapshots/away_${name}_light_${scale}x.png", roborazziOptions = exact)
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
}
