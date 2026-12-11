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
import com.kostavukicevic.plants.engine.AlertType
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
 * The bring-in flow (D115): the cold event's page, the card on Today with its one-time explainer, the spot chooser,
 * and the take-out card (D110). Light and dark at 1.0x, and light at 2.0x font scale. Any changed pixel fails.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w400dp-h2400dp-xhdpi")
class BringInScreenshotTest(private val dark: Boolean, private val fontScale: Float) {

    private val suffix = "${if (dark) "dark" else "light"}_${fontScale}x"

    private val exact = RoborazziOptions(
        compareOptions = RoborazziOptions.CompareOptions(changeThreshold = 0f, imageComparator = SimpleImageComparator(maxDistance = 0f)),
    )

    private val hall = PlaceEntity(id = 2, name = "Hall", outdoor = false, latitude = 44.8, longitude = 20.5)
    private val kitchen = PlaceEntity(id = 3, name = "Kitchen", outdoor = false, latitude = 44.8, longitude = 20.5)

    /** Boris's week of root freeze caution, from the "What to do" page's own captures. */
    private val caution = sample(AlertType.ROOT_FREEZE_CAUTION, 7)
    private val boris = BringIn(caution.plants.single(), BALCONY, caution)

    private fun capture(name: String, padded: Boolean = true, content: @Composable () -> Unit) =
        captureRoboImage("src/test/snapshots/${name}_$suffix.png", roborazziOptions = exact) {
            FontScaled(fontScale) {
                OvergrownTheme(dark = dark) {
                    Box(Modifier.width(400.dp).background(Overgrown.colors.ground).let { if (padded) it.padding(Spacing.screen) else it }) { content() }
                }
            }
        }

    @Test
    fun theColdPage() = capture("alert_help_bring_in", padded = false) {
        val mins = doubleArrayOf(-3.0, -3.4, -4.1, -4.6, -5.2, -4.4, -3.6)
        AlertHelpContent(caution, nightsOf(AlertType.ROOT_FREEZE_CAUTION, *mins.toTypedArray()), TODAY, onBack = {}, onBringIn = {}, onDone = {})
    }

    @Test
    fun cardOnToday() = capture("today_bring_in_card") {
        Column(verticalArrangement = Arrangement.spacedBy(Spacing.cardGap)) {
            BringInExplainer {}
            BringInCard(boris, TODAY, onBroughtIn = {}, onDetails = {})
        }
    }

    @Test
    fun chooserWithTheSpotUsedLast() = capture("bring_in_chooser_saved") {
        SpotChooser(boris, kitchen, listOf(hall, kitchen), onSpot = {}, onCreate = { _, _ -> }, onOtherName = {})
    }

    @Test
    fun chooserWithNoSpotUsedYet() = capture("bring_in_chooser_spots") {
        SpotChooser(boris, null, listOf(hall, kitchen), onSpot = {}, onCreate = { _, _ -> }, onOtherName = {})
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
