// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.ui

import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import com.dropbox.differ.SimpleImageComparator
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.captureRoboImage
import com.kostavukicevic.plants.data.PlantEntity
import com.kostavukicevic.plants.ui.theme.Overgrown
import com.kostavukicevic.plants.ui.theme.OvergrownTheme
import com.kostavukicevic.plants.ui.theme.Spacing
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private const val SHOT = "growth-shot"

/**
 * Golden images of the growth card (D172) in a 360 dp window, light and dark, at 1.0x and 2.0x: the question, its number
 * field and the saved line. In each, no text is cut and every target is 48 dp.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w360dp-h1600dp-xhdpi")
class GrowthCardScreenshotTest(private val dark: Boolean, private val fontScale: Float) {

    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(RegisterHostActivity()).around(compose)

    private val suffix = "${if (dark) "dark" else "light"}_${fontScale}x"

    private val exact = RoborazziOptions(
        compareOptions = RoborazziOptions.CompareOptions(changeThreshold = 0f, imageComparator = SimpleImageComparator(maxDistance = 0f)),
    )

    private fun plant(name: String, widthCm: Double): PlantEntity =
        fixture(name, archetype = "hardy-potted-conifer").plant.copy(canopyWidthCm = widthCm)

    private fun show(card: @Composable () -> Unit) = compose.setContent {
        FontScaled(fontScale) {
            OvergrownTheme(dark = dark) {
                Box(Modifier.testTag(SHOT).fillMaxWidth().background(Overgrown.colors.ground).padding(Spacing.screen)) { card() }
            }
        }
    }

    private fun ask(plant: PlantEntity) = show { GrowthCard(plant, onAnswer = {}, onNotNow = {}) }

    private fun check(name: String) {
        compose.assertNoClippedText("growth $name $suffix")
        compose.assertTouchTargets("growth $name $suffix")
    }

    private fun capture(name: String) {
        check(name)
        compose.onNodeWithTag(SHOT).captureRoboImage("src/test/snapshots/growth_${name}_$suffix.png", roborazziOptions = exact)
    }

    @Test
    fun question() {
        ask(plant("Boris", 40.0))
        capture("question")
    }

    /** The field empty as it opens is only checked; the picture has a width typed and refused, so its error line is in it too. */
    @Test
    fun otherWidth() {
        ask(plant("Boris", 40.0))
        compose.onNodeWithText("Other width").performClick()
        check("field")
        compose.onNode(hasSetTextAction()).performTextInput("400")
        compose.onNodeWithText("Save").performClick()
        capture("other_width")
    }

    @Test
    fun saved() {
        show { GrowthSavedCard(50.0, onUndo = {}, onPhoto = {}) }
        capture("saved")
    }

    /** I3: a 12-letter name, with widths of three figures. */
    @Test
    fun aLongNameAndWideWidthsFit() {
        ask(plant("Philodendron", 250.0))
        check("long name")
    }

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "dark={0} fontScale={1}")
        fun params() = listOf(1.0f, 2.0f).flatMap { scale -> listOf(arrayOf<Any>(false, scale), arrayOf<Any>(true, scale)) }
    }
}
