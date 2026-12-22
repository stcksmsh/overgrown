// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.ui

import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.dropbox.differ.SimpleImageComparator
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.captureRoboImage
import com.github.takahirom.roborazzi.captureScreenRoboImage
import com.kostavukicevic.plants.R
import com.kostavukicevic.plants.data.PlaceEntity
import com.kostavukicevic.plants.data.PlantEntity
import com.kostavukicevic.plants.engine.Action
import com.kostavukicevic.plants.engine.PromptReason
import com.kostavukicevic.plants.ui.theme.Overgrown
import com.kostavukicevic.plants.ui.theme.OvergrownTheme
import com.kostavukicevic.plants.ui.theme.Spacing
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Golden images of "Did water run out of the bottom?" where Watered asks it: on Today's card, on a before-you-go
 * line, and in the plant screen's dialog, light and dark, at 1.0x, 1.3x and 2.0x font scale.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w400dp-h1600dp-xhdpi")
class RanOutScreenshotTest(private val dark: Boolean, private val fontScale: Float) {

    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(RegisterHostActivity()).around(DeviceFontScale(fontScale)).around(compose)

    private val suffix = "${if (dark) "dark" else "light"}_${fontScale}x"

    private val exact = RoborazziOptions(
        compareOptions = RoborazziOptions.CompareOptions(changeThreshold = 0f, imageComparator = SimpleImageComparator(maxDistance = 0f)),
    )

    private fun s(id: Int, vararg args: Any) = compose.activity.getString(id, *args)

    private fun show(content: @Composable () -> Unit) = compose.setContent {
        FontScaled(fontScale) {
            OvergrownTheme(dark = dark) {
                Box(Modifier.width(400.dp).background(Overgrown.colors.ground).padding(Spacing.screen)) { content() }
            }
        }
    }

    private fun asked() = compose.waitUntil(10_000) {
        compose.onAllNodes(hasText(s(R.string.plant_watered_question))).fetchSemanticsNodes().isNotEmpty()
    }

    @Test
    fun todayCard() {
        show { ActionCard(fixture("Pothos", Action.WaterNow(680, PromptReason.DRY_BY_MODEL), depletion = 0.8), onOpen = {}, onWatered = {}, onAnswer = {}) }
        compose.onNodeWithText(s(R.string.plant_watered)).performClick()
        asked()
        compose.onRoot().captureRoboImage("src/test/snapshots/ran_out_today_$suffix.png", roborazziOptions = exact)
    }

    @Test
    fun beforeYouGoLine() {
        show {
            BeforeYouGoCard(tripPlan(emptySet()), TODAY, emptyMap(), emptySet(), onWatered = { _, _, _ -> }, onMoist = { _, _, _ -> }, onTick = {}, onUntick = {}, onOpen = {})
        }
        compose.onNodeWithContentDescription(s(R.string.before_watered_label, "Pothos")).performClick()
        asked()
        compose.onRoot().captureRoboImage("src/test/snapshots/ran_out_before_$suffix.png", roborazziOptions = exact)
    }

    @OptIn(ExperimentalRoborazziApi::class)
    @Test
    fun plantDialog() {
        val g = fixedClockGraph().first
        val id = runBlocking {
            val hall = g.garden.savePlace(PlaceEntity(name = "Hall", outdoor = false, latitude = 44.8, longitude = 20.5))
            g.garden.savePlant(PlantEntity(name = "Pothos", placeId = hall, canopyWidthCm = 30.0, potVolumeL = 2.0, acquiredOn = "2026-11-01"))
        }
        compose.setContent { FontScaled(fontScale) { OvergrownTheme(dark = dark) { PlantScreen(id, onBack = {}, onEdit = {}, careDb = g.careDb, askWatered = true) } } }
        asked()
        // The page under the dialog fills in from its own queries; captured once its strip and history are there.
        compose.waitUntil(15_000) {
            compose.onAllNodes(hasContentDescription(s(R.string.plant_next_days), substring = true)).fetchSemanticsNodes().isNotEmpty() &&
                compose.onAllNodes(hasText(s(R.string.plant_history_empty))).fetchSemanticsNodes().isNotEmpty()
        }
        compose.waitForIdle()
        captureScreenRoboImage("src/test/snapshots/ran_out_dialog_$suffix.png", roborazziOptions = exact)
    }

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "dark={0} fontScale={1}")
        fun params() = listOf(1.0f, 1.3f, 2.0f).flatMap { scale -> listOf(arrayOf<Any>(false, scale), arrayOf<Any>(true, scale)) }
    }
}
