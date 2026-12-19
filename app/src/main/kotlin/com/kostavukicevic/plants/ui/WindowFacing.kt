// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.ui

import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.annotation.StringRes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.kostavukicevic.plants.R
import com.kostavukicevic.plants.engine.WindowFacing
import kotlinx.coroutines.delay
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
private fun CompassCheck(selected: String?, onFacing: (WindowFacing) -> Unit) {
    val context = LocalContext.current
    val sensors = remember { context.getSystemService(SensorManager::class.java) }
    val sensor = remember { sensors?.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR) }
    if (sensors == null || sensor == null) return
    var run by remember { mutableIntStateOf(0) }
    var reading by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<WindowFacing?>(null) }
    var noReading by remember { mutableStateOf(false) }
    // A direction picked by hand after a reading makes "Selected above" untrue, so the message goes.
    LaunchedEffect(selected) { if (result != null && result?.name != selected) result = null }

    LaunchedEffect(run) {
        if (run == 0) return@LaunchedEffect
        reading = true; noReading = false; result = null
        var last: FloatArray? = null
        // Registered without a handler, so events arrive on the main thread, like this effect.
        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) { last = event.values.clone() }
            override fun onAccuracyChanged(sensor: Sensor, accuracy: Int) = Unit
        }
        sensors.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_UI)
        // The fused reading settles within a moment of the phone being still; the last one is used.
        try { delay(COMPASS_MS) } finally { sensors.unregisterListener(listener) }
        reading = false
        val vector = last ?: run { noReading = true; return@LaunchedEffect }
        val matrix = FloatArray(9)
        SensorManager.getRotationMatrixFromVector(matrix, vector)
        val orientation = SensorManager.getOrientation(matrix, FloatArray(3))
        val facing = facingOf(Math.toDegrees(orientation[0].toDouble()))
        result = facing
        onFacing(facing)
    }

    Text(stringResource(R.string.compass_how), style = MaterialTheme.typography.bodySmall)
    TextButton(onClick = { run++ }, enabled = !reading) {
        Text(stringResource(if (reading) R.string.compass_reading else R.string.compass_use))
    }
    result?.let { Text(stringResource(R.string.compass_result, stringResource(facingLabel(it)))) }
    if (noReading) Text(stringResource(R.string.compass_none), color = MaterialTheme.colorScheme.error)
}

private const val COMPASS_MS = 1_000L
