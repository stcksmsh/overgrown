// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.dropbox.differ.SimpleImageComparator
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.captureRoboImage
import com.kostavukicevic.plants.LocalBoris
import com.kostavukicevic.plants.data.AlertKind
import com.kostavukicevic.plants.data.AwayPeriod
import com.kostavukicevic.plants.data.alertEvents
import com.kostavukicevic.plants.notify.Waited
import com.kostavukicevic.plants.notify.WelcomeBack
import com.kostavukicevic.plants.ui.theme.OvergrownTheme
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.minus
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.util.TimeZone

/**
 * Golden images of "Welcome back" (D164), light and dark, at 1.0x and 2.0x font scale, in Boris's voice: Today on the
 * return day with its card, and Back home with two plants that waited and a cold night.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w400dp-h1600dp-xhdpi")
class WelcomeBackScreenshotTest(private val dark: Boolean, private val fontScale: Float) {

    private val suffix = "${if (dark) "dark" else "light"}_${fontScale}x"

    private val exact = RoborazziOptions(
        compareOptions = RoborazziOptions.CompareOptions(changeThreshold = 0f, imageComparator = SimpleImageComparator(maxDistance = 0f)),
    )

    private var zone: TimeZone? = null

    // The forecast time is shown in the device's zone; pin it so the captures match on every machine.
    @Before
    fun pinZone() {
        zone = TimeZone.getDefault()
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
    }

    @After
    fun restoreZone() = TimeZone.setDefault(zone)

    /** Back today from three nights away, Saturday to Tuesday. */
    private val trip = AwayPeriod(TODAY.minus(DatePeriod(days = 3)), TODAY)

    /** The snake plant waited since Saturday, the pothos since Monday, and Boris had a cold night on the balcony. */
    private fun back(): WelcomeBack {
        val statuses = fullToday()
        val plants = statuses.associate { it.plant.name to it.plant }
        // The fixture's cold nights fall after this return; moved to the trip's last night, where a past one would be.
        val cold = alertEvents(statuses, trip.leave).filter { it.kind == AlertKind.COLD }
            .map { it.copy(start = TODAY, end = TODAY) }
        assertEquals(listOf("Boris"), cold.single().plants.map { it.name })
        val waited = listOf(Waited(plants.getValue("Snake plant"), trip.leave), Waited(plants.getValue("Pothos"), TODAY.minus(DatePeriod(days = 1))))
        return WelcomeBack(trip, waited, cold)
    }

    private fun capture(name: String, content: @Composable () -> Unit) =
        captureRoboImage("src/test/snapshots/back_${name}_$suffix.png", roborazziOptions = exact) {
            FontScaled(fontScale) {
                CompositionLocalProvider(LocalBoris provides true) {
                    OvergrownTheme(dark = dark) { Box(Modifier.width(SCREEN_WIDTH)) { content() } }
                }
            }
        }

    @Test
    fun returnCard() = capture("card") {
        HomePage(onAdd = {}, onPlaces = {}, onSettings = {}) {
            HomeContent(fullToday(), TODAY, emptyList(), onPlant = {}, onAdd = {}, onWatered = { _, _ -> }, onAnswer = { _, _ -> }, returning = back()) { FixedWeather() }
        }
    }

    @Test
    fun backHome() = capture("home") {
        BackHomePage(onBack = {}) {
            BackHomeContent(back(), fullToday(), onPlant = {}, onWatered = { _, _ -> }, onAnswer = { _, _ -> }, onTakenOut = {}, onDone = {})
        }
    }

    companion object {
        private val SCREEN_WIDTH = 400.dp

        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "dark={0} fontScale={1}")
        fun params() = listOf(1.0f, 2.0f).flatMap { scale -> listOf(arrayOf<Any>(false, scale), arrayOf<Any>(true, scale)) }
    }
}
