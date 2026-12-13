// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.dropbox.differ.SimpleImageComparator
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.captureRoboImage
import com.kostavukicevic.plants.LocalBoris
import com.kostavukicevic.plants.data.AlertEvent
import com.kostavukicevic.plants.data.AlertKind
import com.kostavukicevic.plants.engine.AlertType
import com.kostavukicevic.plants.engine.PromptReason
import com.kostavukicevic.plants.ui.theme.Overgrown
import com.kostavukicevic.plants.ui.theme.OvergrownTheme
import com.kostavukicevic.plants.ui.theme.Spacing
import kotlinx.datetime.LocalDate
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Golden images of Today's quiet header in both voices, the "This week" sheet and the soil and bring-in Why sheets
 * (D114 item 7), light and dark at 1.0x and light at 2.0x font scale. The sheets are captured as their content, not
 * in a bottom-sheet window. Any changed pixel fails.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w400dp-h2400dp-xhdpi")
class BorisScreenshotTest(private val dark: Boolean, private val fontScale: Float) {

    private val suffix = "${if (dark) "dark" else "light"}_${fontScale}x"

    private val exact = RoborazziOptions(
        compareOptions = RoborazziOptions.CompareOptions(changeThreshold = 0f, imageComparator = SimpleImageComparator(maxDistance = 0f)),
    )

    private fun capture(name: String, boris: Boolean = false, content: @Composable () -> Unit) =
        captureRoboImage("src/test/snapshots/boris_${name}_$suffix.png", roborazziOptions = exact) {
            FontScaled(fontScale) {
                CompositionLocalProvider(LocalBoris provides boris) {
                    OvergrownTheme(dark = dark) {
                        Box(Modifier.width(400.dp).background(Overgrown.colors.ground).padding(Spacing.screen)) { content() }
                    }
                }
            }
        }

    private val week = fullToday()
    private val frost = AlertEvent(AlertKind.COLD, LocalDate(2026, 11, 25), LocalDate(2026, 11, 26), AlertType.FROST, listOf(week.first().plant))

    @Test
    fun header() = capture("header") { BorisHeader(week, listOf(frost), TODAY, onPlant = {}) }

    @Test
    fun headerInBorisVoice() = capture("header_boris", boris = true) { BorisHeader(week, listOf(frost), TODAY, onPlant = {}) }

    @Test
    fun headerWithNothingToday() = capture("header_next") {
        BorisHeader(listOf(fixture("Fern", next = LocalDate(2026, 11, 28))), emptyList(), TODAY, onPlant = {})
    }

    @Test
    fun weekSheet() = capture("week_sheet") { WeekSheetContent(weekItems(week, TODAY), listOf(frost), TODAY, onPlant = {}) }

    @Test
    fun soilWhy() = capture("why_soil") { WhyContent { SoilWhy(PromptReason.UNCERTAIN) } }

    @Test
    fun soilWhyInBorisVoice() = capture("why_soil_boris", boris = true) { WhyContent { SoilWhy(PromptReason.UNCERTAIN) } }

    @Test
    fun bringInWhy() = capture("why_bring_in") { WhyContent { BringInWhy(BringIn(week.first().plant, BALCONY, frost), TODAY) } }

    @Test
    fun bringInWhyInBorisVoice() = capture("why_bring_in_boris", boris = true) { WhyContent { BringInWhy(BringIn(week.first().plant, BALCONY, frost), TODAY) } }

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "dark={0} scale={1}")
        fun params() = listOf(arrayOf<Any>(false, 1.0f), arrayOf<Any>(true, 1.0f), arrayOf<Any>(false, 2.0f))
    }
}
