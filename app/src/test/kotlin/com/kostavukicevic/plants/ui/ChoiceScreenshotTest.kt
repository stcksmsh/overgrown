// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.ui

import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import com.dropbox.differ.SimpleImageComparator
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.captureRoboImage
import com.kostavukicevic.plants.R
import com.kostavukicevic.plants.engine.LightClass
import com.kostavukicevic.plants.ui.theme.Overgrown
import com.kostavukicevic.plants.ui.theme.OvergrownTheme
import com.kostavukicevic.plants.ui.theme.Spacing
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Golden images of the shared answer pickers' selection marks, light and dark: the chips' check and the tiles' check. */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w400dp-h1600dp-xhdpi")
class ChoiceScreenshotTest(private val dark: Boolean) {

    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(RegisterHostActivity()).around(compose)

    private val suffix = if (dark) "dark" else "light"

    // Any changed pixel fails, as in ThemeScreenshotTest. Built per instance, inside the Robolectric sandbox.
    private val exact = RoborazziOptions(
        compareOptions = RoborazziOptions.CompareOptions(changeThreshold = 0f, imageComparator = SimpleImageComparator(maxDistance = 0f)),
    )

    @Test
    fun theSelectedChipCarriesACheckMark() {
        compose.setContent {
            OvergrownTheme(dark = dark) {
                Column(Modifier.width(400.dp).background(Overgrown.colors.ground).padding(Spacing.screen)) {
                    Choice("Pot", listOf(1 to "Plastic", 2 to "Terracotta", 3 to "Glazed"), selected = 2, onSelect = {})
                }
            }
        }
        compose.waitForIdle()
        assertEquals(1, compose.onAllNodesWithTag(SELECTED_MARK, useUnmergedTree = true).fetchSemanticsNodes().size)
        compose.onRoot().captureRoboImage("src/test/snapshots/choice_chip_$suffix.png", roborazziOptions = exact)
    }

    /** The same picker twice, Direct sun picked on the left only: the two Direct sun tiles are the same height. */
    @Test
    fun aSelectedTileIsAsTallAsAnUnselectedOne() {
        compose.setContent {
            OvergrownTheme(dark = dark) {
                Row(
                    Modifier.width(400.dp).background(Overgrown.colors.ground).padding(Spacing.screen),
                    horizontalArrangement = Arrangement.spacedBy(Spacing.grid * 2),
                ) {
                    Column(Modifier.weight(1f)) { LightChoice(LightClass.DIRECT.name) {} }
                    Column(Modifier.weight(1f)) { LightChoice("") {} }
                }
            }
        }
        compose.waitForIdle()
        val direct = compose.activity.getString(R.string.wizard_light_direct)
        val heights = compose.onAllNodesWithText(direct).fetchSemanticsNodes().map { it.boundsInRoot.height }
        assertEquals(2, heights.size)
        assertEquals(heights[0], heights[1], 0f)
        compose.onRoot().captureRoboImage("src/test/snapshots/choice_tiles_$suffix.png", roborazziOptions = exact)
    }

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "dark={0}")
        fun params() = listOf(arrayOf<Any>(false), arrayOf<Any>(true))
    }
}
