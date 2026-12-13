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
import com.kostavukicevic.plants.data.AwayPeriod
import com.kostavukicevic.plants.data.BeforeYouGo
import com.kostavukicevic.plants.data.alertEvents
import com.kostavukicevic.plants.data.beforeYouGo
import com.kostavukicevic.plants.data.tickedOn
import com.kostavukicevic.plants.engine.Action
import com.kostavukicevic.plants.engine.HoldReason
import com.kostavukicevic.plants.engine.PromptReason
import com.kostavukicevic.plants.ui.theme.Overgrown
import com.kostavukicevic.plants.ui.theme.OvergrownTheme
import com.kostavukicevic.plants.ui.theme.Spacing
import kotlinx.datetime.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Golden images of "Before you go", light and dark, at 1.0x and 2.0x font scale: nothing ticked, partly ticked, ready, and a plant held for frost. */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w400dp-h1600dp-xhdpi")
class BeforeYouGoScreenshotTest(private val dark: Boolean, private val fontScale: Float) {

    private val suffix = "${if (dark) "dark" else "light"}_${fontScale}x"

    private val exact = RoborazziOptions(
        compareOptions = RoborazziOptions.CompareOptions(changeThreshold = 0f, imageComparator = SimpleImageComparator(maxDistance = 0f)),
    )

    private fun capture(name: String, plan: BeforeYouGo) =
        captureRoboImage("src/test/snapshots/before_${name}_$suffix.png", roborazziOptions = exact) {
            FontScaled(fontScale) {
                OvergrownTheme(dark = dark) {
                    Box(Modifier.width(400.dp).background(Overgrown.colors.ground).padding(Spacing.screen)) {
                        BeforeYouGoCard(plan, TODAY, emptyMap(), emptySet(), onWatered = { _, _, _ -> }, onMoist = { _, _, _ -> }, onTick = {}, onUntick = {}, onOpen = {})
                    }
                }
            }
        }

    @Test
    fun nothingTicked() = capture("open", tripPlan(emptySet()))

    @Test
    fun partlyTicked() {
        val all = tripPlan(emptySet())
        assertEquals(listOf("Pothos", "Snake plant"), all.water.map { it.status.plant.name })
        assertEquals(listOf("Boris"), all.protect.single().event.plants.map { it.name })
        assertEquals(listOf("Fern", "Moth orchid"), all.fine.map { it.name })
        capture("partly", tripPlan(setOf(all.water.first().tick)))
    }

    @Test
    fun readyToGo() {
        val all = tripPlan(emptySet())
        capture("ready", tripPlan((all.water.map { it.tick } + all.protect.map { it.tick }).toSet()))
    }

    @Test
    fun heldForFrost() {
        val held = tripPlan(emptySet(), heldFern = true)
        assertEquals(listOf("Fern"), held.held.map { it.status.plant.name })
        capture("held", held)
    }

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "dark={0} fontScale={1}")
        fun params() = listOf(1.0f, 2.0f).flatMap { scale -> listOf(arrayOf<Any>(false, scale), arrayOf<Any>(true, scale)) }
    }
}

/** Leaving today, back Friday: two plants to water, Boris to protect from a cold night, two fine. */
internal fun tripPlan(ticks: Set<String>, heldFern: Boolean = false): BeforeYouGo {
    val statuses = fullToday().map { s ->
        when (s.plant.name) {
            "Pothos", "Snake plant" -> s.copy(nextPrompt = TODAY to Action.CheckSoil(PromptReason.DRY_BY_MODEL))
            "Boris" -> s.copy(nextPrompt = null)
            "Fern" -> if (heldFern) s.copy(today = Action.Hold(HoldReason.FROST), nextPrompt = LocalDate(2026, 11, 26) to Action.CheckSoil(PromptReason.DRY_BY_MODEL)) else s
            else -> s
        }
    }
    val trip = AwayPeriod(TODAY, LocalDate(2026, 11, 27))
    return beforeYouGo(statuses, alertEvents(statuses, TODAY), trip, TODAY, ticks.map { tickedOn(it, TODAY) }.toSet())!!
}
