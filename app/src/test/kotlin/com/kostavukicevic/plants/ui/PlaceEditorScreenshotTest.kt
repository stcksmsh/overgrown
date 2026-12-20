// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import com.dropbox.differ.SimpleImageComparator
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.captureScreenRoboImage
import com.kostavukicevic.plants.R
import com.kostavukicevic.plants.data.PlaceEntity
import com.kostavukicevic.plants.ui.theme.OvergrownTheme
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The editor of an indoor place, whole, light at 1.0x and 2.0x. */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w400dp-h1800dp-xhdpi")
class PlaceEditorScreenshotTest(private val fontScale: Float) {

    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(RegisterHostActivity()).around(compose)

    @OptIn(ExperimentalRoborazziApi::class)
    @Test
    fun indoorPlace() {
        val g = useTestDatabase()
        val id = runBlocking { g.garden.savePlace(PlaceEntity(name = "Living room", outdoor = false, latitude = 44.8, longitude = 20.5)) }
        compose.setContent { FontScaled(fontScale) { OvergrownTheme { EditPlaceScreen(id, onDone = {}) } } }
        compose.waitUntil(5_000) { compose.onAllNodes(hasText("Living room")).fetchSemanticsNodes().isNotEmpty() }
        // The nearest city is read from a file after the place loads.
        val near = compose.activity.getString(R.string.wizard_city_picked, "Belgrade, Serbia")
        compose.waitUntil(5_000) { compose.onAllNodes(hasText(near)).fetchSemanticsNodes().isNotEmpty() }
        captureScreenRoboImage(
            "src/test/snapshots/place_editor_indoor_light_${fontScale}x_full.png",
            roborazziOptions = RoborazziOptions(
                compareOptions = RoborazziOptions.CompareOptions(changeThreshold = 0f, imageComparator = SimpleImageComparator(maxDistance = 0f)),
            ),
        )
    }

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "scale={0}")
        fun params() = listOf(arrayOf<Any>(1.0f), arrayOf<Any>(2.0f))
    }
}
