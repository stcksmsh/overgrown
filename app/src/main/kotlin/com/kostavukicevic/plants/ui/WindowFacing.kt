// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.ui

import android.hardware.Sensor
import android.hardware.SensorManager
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.kostavukicevic.plants.R
import com.kostavukicevic.plants.engine.WindowFacing
import kotlin.math.abs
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
 * Suggests the window's direction from the rotation-vector sensor, the phone held up with its back pointing out of the
 * window like a photo of the view (owner's choice, D141). Held within 60 degrees of upright, the heading is where the
 * back faces; held nearer flat, where the top points. Needs no permission. Shows nothing on a device without the sensor. The heading is magnetic; a few degrees of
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
        // matrix[8] is the up component of the screen's normal: 0 upright, 1 flat, sin 60 degrees at the cut-off.
        val upright = abs(matrix[8]) < UPRIGHT_LIMIT
        val heading = if (upright) {
            // Remapped so the back of the phone stands for the top: its azimuth is where the back faces.
            FloatArray(9).also { SensorManager.remapCoordinateSystem(matrix, SensorManager.AXIS_X, SensorManager.AXIS_Z, it) }
        } else matrix
        facingOf(Math.toDegrees(SensorManager.getOrientation(heading, FloatArray(3))[0].toDouble()))
    },
    onResult = onFacing,
)

private const val COMPASS_MS = 1_000L

/** sin(60 degrees): beyond 60 degrees from upright the phone counts as flat. */
private const val UPRIGHT_LIMIT = 0.866f
