// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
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
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.plus
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Golden images of Today's top with Boris in each pose of the day (D149), light and dark at 1.0x. A state that asks
 * something (an alert, a plant due) draws the big header; the others draw the compact one, as the app does. On the
 * dark theme Boris sits on a moss-tint card. Any changed pixel fails.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w400dp-h1600dp-xhdpi")
class BorisDayScreenshotTest(private val dark: Boolean) {

    private val exact = RoborazziOptions(
        compareOptions = RoborazziOptions.CompareOptions(changeThreshold = 0f, imageComparator = SimpleImageComparator(maxDistance = 0f)),
    )

    private val fern = fixture("Fern", next = LocalDate(2026, 11, 28), archetype = "indoor-moisture-loving", depletion = 0.45)
    private val pothos = fixture("Pothos", Action.WaterNow(680, PromptReason.DRY_BY_MODEL), depletion = 0.8)

    private fun event(kind: AlertKind, type: AlertType) = AlertEvent(kind, TODAY, TODAY.plus(DatePeriod(days = 1)), type, listOf(fern.plant))

    private fun capture(
        name: String,
        list: List<PlantStatus> = listOf(fern),
        events: List<AlertEvent> = emptyList(),
        back: LocalDate? = null,
        answers: TodayAnswers = TodayAnswers(),
    ) = captureRoboImage("src/test/snapshots/boris_day_${name}_${if (dark) "dark" else "light"}.png", roborazziOptions = exact) {
        CompositionLocalProvider(LocalBoris provides true) {
            OvergrownTheme(dark = dark) {
                Box(Modifier.width(400.dp).background(Overgrown.colors.ground).padding(Spacing.screen)) {
                    HomeContent(list, TODAY, events, onPlant = {}, onAdd = {}, onWatered = { _, _ -> }, onAnswer = { _, _ -> }, back = back, answers = answers, weather = {})
                }
            }
        }
    }

    @Test
    fun cold() = capture("cold", events = listOf(event(AlertKind.COLD, AlertType.FROST)))

    @Test
    fun broughtIn() = capture("brought_in", answers = TodayAnswers(broughtIn = true))

    @Test
    fun hot() = capture("hot", events = listOf(event(AlertKind.HEAT, AlertType.HEAT)))

    @Test
    fun windy() = capture("windy", events = listOf(event(AlertKind.WIND, AlertType.WIND)))

    @Test
    fun tooWet() = capture("too_wet", events = listOf(event(AlertKind.HEAVY_RAIN, AlertType.HEAVY_RAIN)))

    @Test
    fun asleep() = capture("asleep", list = listOf(pothos, fern), back = TODAY.plus(DatePeriod(days = 3)))

    @Test
    fun thirsty() = capture("thirsty", list = listOf(pothos, fern))

    @Test
    fun justWatered() = capture("just_watered", answers = TodayAnswers(watered = true, any = true))

    @Test
    fun allDone() = capture("all_done", answers = TodayAnswers(any = true))

    @Test
    fun fine() = capture("fine")

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "dark={0}")
        fun params() = listOf(arrayOf<Any>(false), arrayOf<Any>(true))
    }
}
