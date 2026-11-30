// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.ui

import android.hardware.Sensor
import android.hardware.SensorManager
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.dropbox.differ.SimpleImageComparator
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.captureScreenRoboImage
import com.kostavukicevic.plants.Graph
import com.kostavukicevic.plants.R
import com.kostavukicevic.plants.data.PlaceEntity
import com.kostavukicevic.plants.ui.theme.OvergrownTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowSensor

/** The place editor once light moved to the plant (D87): no light choice and no light check, and the old values left alone. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w400dp-h800dp-xhdpi")
class PlaceEditorTest {

    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(RegisterHostActivity()).around(compose)

    private lateinit var g: Graph
    private var done = false

    @Before
    fun setUp() {
        g = useTestDatabase()
    }

    private fun s(id: Int) = compose.activity.getString(id)

    @OptIn(ExperimentalRoborazziApi::class)
    @Test
    fun anIndoorPlaceHasNoLightChoiceAndSavingLeavesItsOldLightAlone() {
        // With a sensor the light check would show if the editor still had it.
        shadowOf(compose.activity.getSystemService(SensorManager::class.java)).addSensor(ShadowSensor.newInstance(Sensor.TYPE_LIGHT))
        val id = runBlocking {
            g.garden.savePlace(PlaceEntity(name = "Living room", outdoor = false, latitude = 44.8, longitude = 20.5, lightClass = "HIGH", lux = 6200.0))
        }
        compose.setContent { OvergrownTheme { EditPlaceScreen(id, onDone = { done = true }) } }
        compose.waitUntil(5_000) { compose.onAllNodes(hasText("Living room")).fetchSemanticsNodes().isNotEmpty() }

        for (text in listOf(R.string.light_low, R.string.light_medium, R.string.light_high, R.string.light_direct, R.string.light_check)) {
            compose.onNodeWithText(s(text)).assertDoesNotExist()
        }
        compose.onNodeWithContentDescription(s(R.string.field_dry_air)).assertExists()
        captureScreenRoboImage(
            "src/test/snapshots/place_editor_indoor_light_1.0x.png",
            roborazziOptions = RoborazziOptions(
                compareOptions = RoborazziOptions.CompareOptions(changeThreshold = 0f, imageComparator = SimpleImageComparator(maxDistance = 0f)),
            ),
        )

        compose.onNodeWithContentDescription(s(R.string.field_dry_air)).performScrollTo().performClick()
        compose.onNodeWithText(s(R.string.save)).performScrollTo().performClick()
        compose.waitUntil(5_000) { done }
        val p = runBlocking { g.garden.place(id) }!!
        assertTrue(p.dryAir)
        // Not read any more, and not rewritten either.
        assertEquals("HIGH", p.lightClass)
        assertEquals(6200.0, p.lux!!, 0.0)
    }
}
