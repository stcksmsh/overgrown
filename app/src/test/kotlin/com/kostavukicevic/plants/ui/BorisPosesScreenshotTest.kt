// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.dropbox.differ.SimpleImageComparator
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.captureRoboImage
import com.kostavukicevic.plants.ui.theme.Overgrown
import com.kostavukicevic.plants.ui.theme.OvergrownTheme
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** All twelve Boris poses in sheet order, four to a row, at 160 dp and at 44 dp, on the light or the dark ground. */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w720dp-h1400dp-xhdpi")
class BorisPosesScreenshotTest(private val dark: Boolean) {

    private val exact = RoborazziOptions(
        compareOptions = RoborazziOptions.CompareOptions(changeThreshold = 0f, imageComparator = SimpleImageComparator(maxDistance = 0f)),
    )

    private fun sheet(size: Dp) {
        val gap = if (size > 60.dp) 16.dp else 8.dp
        captureRoboImage("src/test/snapshots/boris_poses_${size.value.toInt()}dp_${if (dark) "dark" else "light"}.png", roborazziOptions = exact) {
            OvergrownTheme(dark = dark) {
                Surface(color = Overgrown.colors.ground) {
                    Column(Modifier.padding(gap / 2)) {
                        for (row in BORIS_POSES.chunked(4)) {
                            Row {
                                for ((_, id, _) in row) BorisPose(id, Modifier.padding(gap / 2).size(size))
                            }
                        }
                    }
                }
            }
        }
    }

    @Test
    fun sheetAt160dp() = sheet(160.dp)

    @Test
    fun sheetAt44dp() = sheet(44.dp)

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "dark={0}")
        fun params() = listOf(arrayOf<Any>(false), arrayOf<Any>(true))
    }
}
