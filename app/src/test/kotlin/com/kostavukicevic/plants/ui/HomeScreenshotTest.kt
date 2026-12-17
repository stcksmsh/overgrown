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
import com.kostavukicevic.plants.data.PlantStatus
import com.kostavukicevic.plants.engine.Action
import com.kostavukicevic.plants.engine.AlertType
import com.kostavukicevic.plants.engine.PromptReason
import com.kostavukicevic.plants.ui.theme.Overgrown
import com.kostavukicevic.plants.ui.theme.OvergrownTheme
import com.kostavukicevic.plants.ui.theme.Spacing
import kotlinx.datetime.LocalDate
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.util.TimeZone

/**
 * Golden images of the single home screen: idle, one ask, several asks, a frost alert and no plants, each in
 * Boris's voice and the plain voice, plus one ask in dark mode and at 1.3x font scale in Boris's voice.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w400dp-h1600dp-xhdpi")
class HomeScreenshotTest {

    // Any changed pixel fails, as in ThemeScreenshotTest. Built per instance, inside the Robolectric sandbox.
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

    private val resting = listOf(
        fixture("Fern", next = LocalDate(2026, 11, 28), archetype = "indoor-moisture-loving", depletion = 0.45),
        fixture("Moth orchid", next = LocalDate(2026, 12, 6), archetype = "indoor-epiphytic-orchid", depletion = 0.2),
        fixture("Aloe", next = LocalDate(2026, 12, 6), archetype = "indoor-succulent", depletion = 0.55),
    )
    private val pothos = fixture("Pothos", Action.WaterNow(680, PromptReason.DRY_BY_MODEL), depletion = 0.8)
    private val frost = AlertEvent(AlertKind.COLD, LocalDate(2026, 11, 25), LocalDate(2026, 11, 26), AlertType.FROST, listOf(resting.first().plant))

    private fun capture(
        name: String,
        list: List<PlantStatus>,
        boris: Boolean,
        events: List<AlertEvent> = emptyList(),
        dark: Boolean = false,
        fontScale: Float = 1.0f,
    ) = captureRoboImage("src/test/snapshots/home_$name.png", roborazziOptions = exact) {
        FontScaled(fontScale) {
            CompositionLocalProvider(LocalBoris provides boris) {
                OvergrownTheme(dark = dark) {
                    Box(Modifier.width(SCREEN_WIDTH).background(Overgrown.colors.ground).padding(Spacing.screen)) {
                        Home(list, events)
                    }
                }
            }
        }
    }

    @Composable
    private fun Home(list: List<PlantStatus>, events: List<AlertEvent>) =
        HomeContent(list, TODAY, events, onPlant = {}, onAdd = {}, onWatered = { _, _ -> }, onAnswer = { _, _ -> }) { FixedWeather() }

    @Test
    fun idleBoris() = capture("idle_boris", resting, boris = true)

    @Test
    fun idlePlain() = capture("idle_plain", resting, boris = false)

    @Test
    fun oneAskBoris() = capture("one_ask_boris", resting + pothos, boris = true)

    @Test
    fun oneAskPlain() = capture("one_ask_plain", resting + pothos, boris = false)

    @Test
    fun severalAsksBoris() = capture("several_asks_boris", fullToday(), boris = true)

    @Test
    fun severalAsksPlain() = capture("several_asks_plain", fullToday(), boris = false)

    @Test
    fun frostBoris() = capture("frost_boris", resting, boris = true, events = listOf(frost))

    @Test
    fun frostPlain() = capture("frost_plain", resting, boris = false, events = listOf(frost))

    @Test
    fun emptyBoris() = capture("empty_boris", emptyList(), boris = true)

    @Test
    fun emptyPlain() = capture("empty_plain", emptyList(), boris = false)

    @Test
    fun oneAskDarkBoris() = capture("one_ask_dark_boris", resting + pothos, boris = true, dark = true)

    @Test
    fun oneAskLargeFontBoris() = capture("one_ask_font130_boris", resting + pothos, boris = true, fontScale = 1.3f)

    companion object {
        private val SCREEN_WIDTH = 400.dp
    }
}
