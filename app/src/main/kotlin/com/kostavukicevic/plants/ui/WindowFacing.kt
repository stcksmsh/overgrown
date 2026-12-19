// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.ui

import android.hardware.Sensor
import android.hardware.SensorManager
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.kostavukicevic.plants.R
import com.kostavukicevic.plants.engine.WindowFacing
import kotlin.math.roundToInt

/**
 * "Which way does the window face?" as one tap: North, East, South, West or Not sure, with Not sure for null, which the
 * engine reads as the mean of the four (D141). [value] and [onSelect] carry a WindowFacing name.
 */
@Composable
internal fun WindowFacingChoice(value: String?, onSelect: (String?) -> Unit) {
    Choice(
        stringResource(R.string.window_facing),
        WindowFacing.entries.map { it.name to stringResource(facingLabel(it)) } + (null to stringResource(R.string.window_not_sure)),
        value,
        onSelect = onSelect,
    )
    CompassCheck(value) { onSelect(it.name) }
}

@StringRes
internal fun facingLabel(f: WindowFacing) = when (f) {
    WindowFacing.NORTH -> R.string.window_north
    WindowFacing.EAST -> R.string.window_east
    WindowFacing.SOUTH -> R.string.window_south
    WindowFacing.WEST -> R.string.window_west
}

/**
 * The nearest of the four to a compass [headingDeg], clockwise from north. A heading exactly between two goes to the
 * next one clockwise (45 is East), as rounding half up does; the phone's reading is not that exact anyway.
 */
internal fun facingOf(headingDeg: Double): WindowFacing {
    val quarter = (((headingDeg % 360) + 360) % 360 / 90).roundToInt() % 4
    return listOf(WindowFacing.NORTH, WindowFacing.EAST, WindowFacing.SOUTH, WindowFacing.WEST)[quarter]
}

/**
 * Suggests the window's direction from the rotation-vector sensor, held flat with its top pointing out of the window.
 * Needs no permission. Shows nothing on a device without the sensor. The heading is magnetic; a few degrees of
 * declination do not change which of the four is nearest except right at the boundary.
 */
@Composable
private fun CompassCheck(selected: String?, onFacing: (WindowFacing) -> Unit) = SensorCheck(
    Sensor.TYPE_ROTATION_VECTOR, SensorManager.SENSOR_DELAY_UI, COMPASS_MS,
    SensorCheckText(R.string.compass_how, R.string.compass_use, R.string.compass_reading, R.string.compass_result, R.string.compass_none),
    selected, { it.name }, ::facingLabel,
    // The fused reading settles within a moment of the phone being still; the last one is used.
    interpret = { readings ->
        val matrix = FloatArray(9)
        SensorManager.getRotationMatrixFromVector(matrix, readings.last())
        facingOf(Math.toDegrees(SensorManager.getOrientation(matrix, FloatArray(3))[0].toDouble()))
    },
    onResult = onFacing,
)

private const val COMPASS_MS = 1_000L
