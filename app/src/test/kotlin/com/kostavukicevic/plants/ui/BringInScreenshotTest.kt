// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.dropbox.differ.SimpleImageComparator
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.captureRoboImage
import com.kostavukicevic.plants.data.ColdStay
import com.kostavukicevic.plants.data.PlaceEntity
import com.kostavukicevic.plants.data.Warmth
import com.kostavukicevic.plants.engine.AlertType
import com.kostavukicevic.plants.engine.LightClass
import com.kostavukicevic.plants.ui.theme.Overgrown
import com.kostavukicevic.plants.ui.theme.OvergrownTheme
import com.kostavukicevic.plants.ui.theme.Spacing
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.time.Instant

/**
 * The bring-in flow (D115): the cold event's Details page, the card on Today first time and later, the spot chooser
 * with two saved spots, the light asked for a picked one (D136) and a new one, and the take-out card (D110). Light
 * and dark at 1.0x, and light at 2.0x font scale. Any changed pixel fails.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w400dp-h2400dp-xhdpi")
class BringInScreenshotTest(private val dark: Boolean, private val fontScale: Float) {

    private val suffix = "${if (dark) "dark" else "light"}_${fontScale}x"

    private val exact = RoborazziOptions(
        compareOptions = RoborazziOptions.CompareOptions(changeThreshold = 0f, imageComparator = SimpleImageComparator(maxDistance = 0f)),
    )

    private val hall = PlaceEntity(id = 2, name = "Hall", outdoor = false, latitude = 44.8, longitude = 20.5, warmth = Warmth.COOL_SPOT.name, lightClass = LightClass.HIGH.name)
    private val kitchen = PlaceEntity(id = 3, name = "Kitchen", outdoor = false, latitude = 44.8, longitude = 20.5)

    /** Boris's week of root freeze caution, from the "What to do" page's own captures; its coldest night is -5.2 °C. */
    private val caution = sample(AlertType.ROOT_FREEZE_CAUTION, 7)
    private val mins = doubleArrayOf(-3.0, -3.4, -4.1, -4.6, -5.2, -4.4, -3.6)
    private val nights = nightsOf(AlertType.ROOT_FREEZE_CAUTION, *mins.toTypedArray())
    private val boris = BringIn(caution.plants.single(), BALCONY, caution, nights.minBy { it.value!! })

    private fun capture(name: String, padded: Boolean = true, content: @Composable () -> Unit) =
        captureRoboImage("src/test/snapshots/${name}_$suffix.png", roborazziOptions = exact) {
            FontScaled(fontScale) {
                OvergrownTheme(dark = dark) {
                    Box(Modifier.width(400.dp).background(Overgrown.colors.ground).let { if (padded) it.padding(Spacing.screen) else it }) { content() }
                }
            }
        }

    @Test
    fun detailsPage() = capture("alert_help_bring_in", padded = false) {
        AlertHelpContent(caution, nights, TODAY, onBack = {}, onBringIn = {}, onDone = {})
    }

    @Test
    fun cardTheFirstTime() = capture("today_bring_in_card_first") { BringInCard(boris, TODAY, explain = true, onBroughtIn = {}, onDetails = {}) }

    @Test
    fun cardLater() = capture("today_bring_in_card") { BringInCard(boris, TODAY, explain = false, onBroughtIn = {}, onDetails = {}) }

    @Test
    fun chooserWithTwoSavedSpots() = capture("bring_in_chooser") {
        Column(verticalArrangement = Arrangement.spacedBy(Spacing.grid * 2)) {
            BringInChooser("Boris", listOf(hall, kitchen), "Indoors", ownLight = null, onSpot = { _, _, _ -> }, onChange = {}, onNewSpot = { _, _, _, _ -> })
        }
    }

    /** A saved spot just picked: the plant's light there, starting from the light the hall stored. */
    @Test
    fun lightStep() = capture("bring_in_light_step") {
        Column(verticalArrangement = Arrangement.spacedBy(Spacing.grid * 2)) {
            BringInChooser("Boris", listOf(hall, kitchen), "Indoors", ownLight = null, onSpot = { _, _, _ -> }, onChange = {}, onNewSpot = { _, _, _, _ -> }, startSpot = hall.id)
        }
    }

    @Test
    fun newSpot() = capture("bring_in_new_spot") {
        Column(verticalArrangement = Arrangement.spacedBy(Spacing.grid * 2)) {
            BringInChooser("Boris", emptyList(), "Indoors", ownLight = null, onSpot = { _, _, _ -> }, onChange = {}, onNewSpot = { _, _, _, _ -> }, startAdding = true)
        }
    }

    /** The window's direction, asked with the light in the wizard and here, Not sure to start (D141). */
    @Test
    fun windowFacing() = capture("window_facing") {
        Column(verticalArrangement = Arrangement.spacedBy(Spacing.grid * 2)) { WindowFacingChoice(null) {} }
    }

    @Test
    fun takeOutCard() = capture("today_take_out_card") {
        TakeOutCard(ColdStay(boris.plant, BALCONY, hall, 1, Instant.parse("2026-12-01T08:00:00Z"))) {}
    }

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "dark={0} scale={1}")
        fun params() = listOf(arrayOf<Any>(false, 1.0f), arrayOf<Any>(true, 1.0f), arrayOf<Any>(false, 2.0f))
    }
}
