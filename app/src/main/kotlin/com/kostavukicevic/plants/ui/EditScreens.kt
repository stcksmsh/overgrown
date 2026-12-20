// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.ui

import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.annotation.StringRes
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.kostavukicevic.plants.R
import com.kostavukicevic.plants.data.PlaceEntity
import com.kostavukicevic.plants.data.Warmth
import com.kostavukicevic.plants.engine.LightClass
import com.kostavukicevic.plants.engine.WaterBalance
import com.kostavukicevic.plants.ui.theme.Overgrown
import com.kostavukicevic.plants.ui.theme.Radius
import com.kostavukicevic.plants.ui.theme.Spacing
import com.kostavukicevic.plants.ui.theme.Type
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** The editor's place name and location, kept as typed; the city search and "Use my location" fill them. */
private class EditedLocation : PlaceLocation {
    override var placeName by mutableStateOf("")
    override var cityQuery by mutableStateOf("")
    override var cityPicked by mutableStateOf<String?>(null)
    override var lat by mutableStateOf("")
    override var lon by mutableStateOf("")
    override var placeAdvanced by mutableStateOf(false)
}

@Composable
fun EditPlaceScreen(placeId: Long?, onDone: () -> Unit) {
    val g = rememberGraph()
    val c = Overgrown.colors
    val context = LocalContext.current
    val far = stringResource(R.string.wizard_city_far)
    val pair = stringResource(R.string.wizard_city_country)
    val scope = rememberCoroutineScope()
    var loaded by remember { mutableStateOf<PlaceEntity?>(null) }
    val loc = remember { EditedLocation() }
    var rain by remember { mutableStateOf("PARTIAL") }
    var wind by remember { mutableStateOf("NORMAL") }
    var outdoor by remember { mutableStateOf(true) }
    var dryAir by remember { mutableStateOf(false) }
    var warmth by remember { mutableStateOf(Warmth.WARM) }
    var showErrors by remember { mutableStateOf(false) }
    val plants by g.garden.plants.collectAsState(emptyList())
    // Outdoor plants have no light of their own, and an indoor place's plants would silently get Medium; moving them
    // first lets the wizard ask each plant's light.
    val blocked = loaded?.outdoor == true && !outdoor && plants.any { it.placeId == loaded?.id }

    LaunchedEffect(placeId) {
        val p = placeId?.let { g.garden.place(it) } ?: return@LaunchedEffect
        loaded = p; loc.placeName = p.name; loc.lat = p.latitude.toString(); loc.lon = p.longitude.toString(); rain = p.rainExposure; wind = p.windExposure
        outdoor = p.outdoor; dryAir = p.dryAir; warmth = Warmth.of(p.warmth)
        // No city is stored with a place, so "Near" names the nearest one; the coordinates stay exactly as stored.
        loc.cityPicked = nearestCity(loadCities(context), p.latitude, p.longitude)?.let { cityLabel(it, far, pair) }
    }

    Page(stringResource(R.string.edit_place_title), onBack = onDone) {
        OutlinedTextField(loc.placeName, { loc.placeName = it }, label = { Text(stringResource(R.string.field_name)) }, isError = showErrors && loc.placeName.isBlank(), modifier = Modifier.fillMaxWidth())
        Choice(stringResource(R.string.field_place_kind), listOf(false to stringResource(R.string.place_indoor), true to stringResource(R.string.place_outdoor)), outdoor) { outdoor = it }
        if (blocked) Text(stringResource(R.string.place_indoor_blocked), color = MaterialTheme.colorScheme.error)
        LocationFields(loc, outdoor, showErrors)

        if (outdoor) {
            RainChoice(rain) { rain = it }
            WindChoice(wind) { wind = it }
        } else {
            WarmthChoice(warmth) { warmth = it }
            SwitchRow(stringResource(R.string.field_dry_air), dryAir) { dryAir = it }
        }

        val la = loc.latitude()
        val lo = loc.longitude()
        Button(
            onClick = {
                if (blocked) return@Button
                if (loc.placeName.isBlank() || la == null || lo == null) { showErrors = true; return@Button }
                val entity = (loaded ?: PlaceEntity(name = "", outdoor = outdoor, latitude = la, longitude = lo))
                    .copy(
                        name = loc.placeName.trim(), outdoor = outdoor, latitude = la, longitude = lo, rainExposure = rain, windExposure = wind,
                        dryAir = if (outdoor) loaded?.dryAir ?: false else dryAir,
                        warmth = if (outdoor) loaded?.warmth ?: Warmth.WARM.name else warmth.name,
                        // Light is each plant's own (D136); a light stored before stays, unseen, for plants brought in then.
                        lightClass = loaded?.lightClass,
                    )
                scope.launch {
                    // The save outlives the screen; only going back waits on it here.
                    g.outlive {
                        g.garden.savePlace(entity)
                        if (outdoor) g.garden.refreshWeather(foreground = true)
                        g.scheduler.reschedule(); g.changed()
                    }
                    onDone()
                }
            },
            // The wizard's bottom button: full width, ink.
            shape = RoundedCornerShape(Radius.button),
            colors = ButtonDefaults.buttonColors(containerColor = c.ink, contentColor = c.onInk),
            modifier = Modifier.fillMaxWidth().heightIn(min = Spacing.buttonHeight),
        ) { Text(stringResource(R.string.save), style = Type.label) }
    }
}

internal fun warmthName(w: Warmth) = when (w) {
    Warmth.WARM -> R.string.warmth_warm
    Warmth.COOL_SPOT -> R.string.warmth_cool_spot
    Warmth.COLD_ROOM -> R.string.warmth_cold_room
    Warmth.VERY_COLD -> R.string.warmth_very_cold
    Warmth.BY_HEATER -> R.string.warmth_by_heater
}

internal fun warmthHint(w: Warmth) = when (w) {
    Warmth.WARM -> R.string.warmth_warm_hint
    Warmth.COOL_SPOT -> R.string.warmth_cool_spot_hint
    Warmth.COLD_ROOM -> R.string.warmth_cold_room_hint
    Warmth.VERY_COLD -> R.string.warmth_very_cold_hint
    Warmth.BY_HEATER -> R.string.warmth_by_heater_hint
}

/**
 * Suggests a light class from the ambient light sensor. Only the class is passed on, never the
 * lux reading (D28). Shows nothing on a device without a light sensor.
 */
@Composable
internal fun LightCheck(selected: String, onClass: (LightClass) -> Unit) = SensorCheck(
    Sensor.TYPE_LIGHT, SensorManager.SENSOR_DELAY_NORMAL, LIGHT_CHECK_MS,
    SensorCheckText(R.string.light_check_how, R.string.light_check, R.string.light_checking, R.string.light_check_result, R.string.light_check_none),
    selected, { it.name }, ::lightLabel,
    interpret = { readings ->
        val sorted = readings.map { it[0] }.sorted()
        val mid = sorted.size / 2
        val median = if (sorted.size % 2 == 1) sorted[mid].toDouble() else (sorted[mid - 1] + sorted[mid]) / 2.0
        WaterBalance.lightClassOf(median)
    },
    onResult = onClass,
)

/** The texts of a [SensorCheck]: how to hold the phone, the button, while reading, the result (%1$s), no reading. */
internal class SensorCheckText(
    @StringRes val how: Int, @StringRes val button: Int, @StringRes val reading: Int, @StringRes val result: Int, @StringRes val none: Int,
)

/**
 * A button that reads [sensorType] for [durationMs], turns the readings into a suggestion with [interpret] and passes it
 * to [onResult], which selects it above. Shows nothing on a device without the sensor.
 */
@Composable
internal fun <T> SensorCheck(
    sensorType: Int,
    rate: Int,
    durationMs: Long,
    text: SensorCheckText,
    selected: String?,
    name: (T) -> String,
    label: (T) -> Int,
    interpret: (List<FloatArray>) -> T,
    onResult: (T) -> Unit,
) {
    val context = LocalContext.current
    val sensors = remember { context.getSystemService(SensorManager::class.java) }
    val sensor = remember { sensors?.getDefaultSensor(sensorType) }
    if (sensors == null || sensor == null) return
    var run by remember { mutableIntStateOf(0) }
    var checking by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<T?>(null) }
    var noReading by remember { mutableStateOf(false) }
    // An answer picked by hand after a check makes "Selected above" untrue, so the message goes.
    LaunchedEffect(selected) {
        val shown = result?.let(name)
        if (shown != null && shown != selected) result = null
    }

    LaunchedEffect(run) {
        if (run == 0) return@LaunchedEffect
        checking = true; noReading = false; result = null
        val readings = mutableListOf<FloatArray>()
        // Registered without a handler, so events arrive on the main thread, like this effect.
        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) { readings += event.values.clone() }
            override fun onAccuracyChanged(sensor: Sensor, accuracy: Int) = Unit
        }
        sensors.registerListener(listener, sensor, rate)
        // Leaving the screen cancels the effect, which unregisters here too.
        try { delay(durationMs) } finally { sensors.unregisterListener(listener) }
        checking = false
        if (readings.isEmpty()) { noReading = true; return@LaunchedEffect }
        val suggested = interpret(readings)
        result = suggested
        onResult(suggested)
    }

    Text(stringResource(text.how), style = MaterialTheme.typography.bodySmall)
    TextAction(stringResource(if (checking) text.reading else text.button), { run++ }, enabled = !checking)
    result?.let { Text(stringResource(text.result, stringResource(label(it)))) }
    if (noReading) Text(stringResource(text.none), color = MaterialTheme.colorScheme.error)
}

/** Readings fluctuate with hand and cloud movement; the median of about 3 s of them is used. */
private const val LIGHT_CHECK_MS = 3_000L
