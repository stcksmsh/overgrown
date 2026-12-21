// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.ui

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.dp
import com.dropbox.differ.SimpleImageComparator
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.captureRoboImage
import com.kostavukicevic.plants.R
import com.kostavukicevic.plants.ui.theme.Overgrown
import com.kostavukicevic.plants.ui.theme.OvergrownTheme
import com.kostavukicevic.plants.ui.theme.Spacing
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.util.TimeZone as JavaTimeZone

/** The weighing list with Edit and Delete on each entry, and the whole card with one entry being edited. Light and dark at 1.0x and 2.0x. */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w400dp-h2400dp-xhdpi")
class WeighingEditScreenshotTest(private val dark: Boolean, private val fontScale: Float) {

    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(RegisterHostActivity()).around(compose)

    private val suffix = "${if (dark) "dark" else "light"}_${fontScale}x"

    private val exact = RoborazziOptions(
        compareOptions = RoborazziOptions.CompareOptions(changeThreshold = 0f, imageComparator = SimpleImageComparator(maxDistance = 0f)),
    )

    private val entries = calibrationFixture(1).mapIndexed { i, e -> e.copy(id = i + 1L) }

    private var zone: JavaTimeZone? = null

    // Entry times are shown in the device's zone; pin it so the captures match on every machine.
    @Before
    fun pinZone() {
        zone = JavaTimeZone.getDefault()
        JavaTimeZone.setDefault(JavaTimeZone.getTimeZone("UTC"))
    }

    @After
    fun restoreZone() = JavaTimeZone.setDefault(zone)

    @Test
    fun entriesWithEditAndDelete() =
        captureRoboImage("src/test/snapshots/weighing_entries_$suffix.png", roborazziOptions = exact) {
            FontScaled(fontScale) {
                OvergrownTheme(dark = dark) {
                    Surface(Modifier.width(400.dp), color = Overgrown.colors.ground) { Box(Modifier.padding(Spacing.screen)) {
                        SurfaceCard { Column { CalibrationEntries(entries, editing = null, onEdit = {}, onDelete = { _, _ -> }) } } }
                    }
                }
            }
        }

    /** The whole card with the middle entry being edited, in the narrowest supported window. */
    @OptIn(ExperimentalRoborazziApi::class)
    @Test
    fun oneEntryBeingEdited() {
        val (g, db) = fixedClockGraph()
        val id = plant(g, "Boris", place(g, "Balcony"))
        runBlocking { calibrationFixture(id).forEach { db.dao().insertCalibration(it) } }
        compose.setContent {
            FontScaled(fontScale) {
                OvergrownTheme(dark = dark) {
                    Surface(Modifier.width(360.dp).testTag(CARD), color = Overgrown.colors.ground) {
                        Box(Modifier.padding(Spacing.screen)) { SurfaceCard { Calibration(id, onHelp = {}, undo = testUndo()) } }
                    }
                }
            }
        }
        val menu = hasContentDescription("997\u00A0g", substring = true)
        compose.waitUntil(10_000) { compose.onAllNodes(menu).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(menu).performSemanticsAction(SemanticsActions.OnClick)
        compose.onNode(hasContentDescription("997\u00A0g", substring = true) and hasText(compose.activity.getString(R.string.edit))).performClick()
        compose.waitUntil(10_000) { compose.onAllNodes(isFocused()).fetchSemanticsNodes().isNotEmpty() }
        compose.waitForIdle()
        compose.onNodeWithTag(CARD).captureRoboImage("src/test/snapshots/weighing_edit_$suffix.png", roborazziOptions = exact)
    }

    companion object {
        private const val CARD = "card"

        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "dark={0} scale={1}")
        fun params() = listOf(arrayOf<Any>(false, 1.0f), arrayOf<Any>(true, 1.0f), arrayOf<Any>(false, 2.0f), arrayOf<Any>(true, 2.0f))
    }
}
