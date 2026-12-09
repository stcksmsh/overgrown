// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.dropbox.differ.SimpleImageComparator
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.captureRoboImage
import com.kostavukicevic.plants.ui.theme.Overgrown
import com.kostavukicevic.plants.ui.theme.OvergrownTheme
import com.kostavukicevic.plants.ui.theme.Spacing
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.util.TimeZone as JavaTimeZone

/** The weighing list with Edit and Delete on each entry, and with one entry open for editing. Light and dark at 1.0x, light at 2.0x. */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w400dp-h2400dp-xhdpi")
class WeighingEditScreenshotTest(private val dark: Boolean, private val fontScale: Float) {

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

    private fun capture(name: String, editing: Long?) =
        captureRoboImage("src/test/snapshots/${name}_$suffix.png", roborazziOptions = exact) {
            FontScaled(fontScale) {
                OvergrownTheme(dark = dark) {
                    Surface(Modifier.width(400.dp), color = Overgrown.colors.ground) { Box(Modifier.padding(Spacing.screen)) {
                        SurfaceCard { Column { CalibrationEntries(entries, editing, onEdit = {}, onSave = { _, _, _ -> }, onDelete = { _, _ -> }) } } }
                    }
                }
            }
        }

    @Test
    fun entriesWithEditAndDelete() = capture("weighing_entries", editing = null)

    @Test
    fun oneEntryOpenForEditing() = capture("weighing_edit", editing = 3)

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "dark={0} scale={1}")
        fun params() = listOf(arrayOf<Any>(false, 1.0f), arrayOf<Any>(true, 1.0f), arrayOf<Any>(false, 2.0f))
    }
}
