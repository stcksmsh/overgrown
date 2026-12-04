// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.dropbox.differ.SimpleImageComparator
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.captureRoboImage
import com.kostavukicevic.plants.data.AlertKind
import com.kostavukicevic.plants.data.AwayPeriod
import com.kostavukicevic.plants.data.alertEvents
import com.kostavukicevic.plants.notify.Waited
import com.kostavukicevic.plants.notify.WelcomeBack
import com.kostavukicevic.plants.ui.theme.Overgrown
import com.kostavukicevic.plants.ui.theme.OvergrownTheme
import com.kostavukicevic.plants.ui.theme.Spacing
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.minus
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Golden images of "Welcome back", light and dark, at 1.0x and 2.0x font scale: plants and weather, and nothing. */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w400dp-h1600dp-xhdpi")
class WelcomeBackScreenshotTest(private val dark: Boolean, private val fontScale: Float) {

    private val suffix = "${if (dark) "dark" else "light"}_${fontScale}x"

    private val exact = RoborazziOptions(
        compareOptions = RoborazziOptions.CompareOptions(changeThreshold = 0f, imageComparator = SimpleImageComparator(maxDistance = 0f)),
    )

    /** Back today from three nights away, Saturday to Tuesday. */
    private val trip = AwayPeriod(TODAY.minus(DatePeriod(days = 3)), TODAY)

    private fun capture(name: String, back: WelcomeBack) =
        captureRoboImage("src/test/snapshots/back_${name}_$suffix.png", roborazziOptions = exact) {
            FontScaled(fontScale) {
                OvergrownTheme(dark = dark) {
                    Box(Modifier.width(400.dp).background(Overgrown.colors.ground).padding(Spacing.screen)) {
                        WelcomeBackCard(back, onPlant = {}, onClose = {})
                    }
                }
            }
        }

    @Test
    fun plantsAndWeather() {
        val statuses = fullToday()
        val plants = statuses.associate { it.plant.name to it.plant }
        // The fixture's cold nights fall after this return; moved to the trip's last night, where a past one would be.
        val cold = alertEvents(statuses, trip.leave).filter { it.kind == AlertKind.COLD }
            .map { it.copy(start = TODAY, end = TODAY) }
        assertEquals(listOf("Boris"), cold.single().plants.map { it.name })
        val waited = listOf(Waited(plants.getValue("Snake plant"), trip.leave), Waited(plants.getValue("Pothos"), TODAY.minus(DatePeriod(days = 1))))
        capture("plants", WelcomeBack(trip, waited, cold))
    }

    @Test
    fun nothingWaited() = capture("empty", WelcomeBack(trip, emptyList(), emptyList()))

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "dark={0} fontScale={1}")
        fun params() = listOf(1.0f, 2.0f).flatMap { scale -> listOf(arrayOf<Any>(false, scale), arrayOf<Any>(true, scale)) }
    }
}
