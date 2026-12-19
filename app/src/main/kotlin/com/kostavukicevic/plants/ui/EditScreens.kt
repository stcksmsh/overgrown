// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.ui

import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.kostavukicevic.plants.R
import com.kostavukicevic.plants.data.PlaceEntity
import com.kostavukicevic.plants.data.PlantEntity
import com.kostavukicevic.plants.data.Warmth
import com.kostavukicevic.plants.engine.LightClass
import com.kostavukicevic.plants.engine.WaterBalance
import com.kostavukicevic.plants.weather.PlaceMatch
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun EditPlaceScreen(placeId: Long?, onDone: () -> Unit) {
    val g = rememberGraph()
    val scope = rememberCoroutineScope()
    var loaded by remember { mutableStateOf<PlaceEntity?>(null) }
    var name by remember { mutableStateOf("") }
    var query by remember { mutableStateOf("") }
    var matches by remember { mutableStateOf<List<PlaceMatch>>(emptyList()) }
    var searchError by remember { mutableStateOf<String?>(null) }
    var searched by remember { mutableStateOf(false) }
    var lat by remember { mutableStateOf("") }
    var lon by remember { mutableStateOf("") }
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
        loaded = p; name = p.name; lat = p.latitude.toString(); lon = p.longitude.toString(); rain = p.rainExposure; wind = p.windExposure
        outdoor = p.outdoor; dryAir = p.dryAir; warmth = Warmth.of(p.warmth)
    }

    Page(stringResource(R.string.edit_place_title), onBack = onDone) {
        OutlinedTextField(name, { name = it }, label = { Text(stringResource(R.string.field_name)) }, isError = showErrors && name.isBlank(), modifier = Modifier.fillMaxWidth())
        Choice(stringResource(R.string.field_place_kind), listOf(true to stringResource(R.string.place_outdoor), false to stringResource(R.string.place_indoor)), outdoor) { outdoor = it }
        if (blocked) Text(stringResource(R.string.place_indoor_blocked), color = MaterialTheme.colorScheme.error)
        OutlinedTextField(query, { query = it }, label = { Text(stringResource(R.string.field_city)) }, modifier = Modifier.fillMaxWidth())
        TextButton(onClick = {
            scope.launch {
                g.openMeteo.searchPlaces(query)
                    .onSuccess { matches = it; searchError = null; searched = true }
                    .onFailure { searchError = it.message ?: it.toString(); matches = emptyList() }
            }
        }) { Text(stringResource(R.string.city_search)) }
        searchError?.let { Text(stringResource(R.string.city_error, it), color = MaterialTheme.colorScheme.error) }
        if (searched && matches.isEmpty() && searchError == null) Text(stringResource(R.string.city_none))
        for (m in matches) {
            Text(stringResource(R.string.list_pair, m.name, m.region), Modifier.fillMaxWidth().clickable {
                lat = m.latitude.toString(); lon = m.longitude.toString(); if (name.isBlank()) name = m.name; matches = emptyList()
            }.padding(vertical = 6.dp))
        }
        OutlinedTextField(lat, { lat = it }, label = { Text(stringResource(R.string.field_latitude)) },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth())
        OutlinedTextField(lon, { lon = it }, label = { Text(stringResource(R.string.field_longitude)) },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth())
        Text(stringResource(if (outdoor) R.string.location_privacy else R.string.location_indoor), style = MaterialTheme.typography.bodySmall)

        if (outdoor) {
            RainChoice(rain) { rain = it }
            WindChoice(wind) { wind = it }
        } else {
            WarmthChoice(warmth) { warmth = it }
            SwitchRow(stringResource(R.string.field_dry_air), dryAir) { dryAir = it }
        }

        val la = lat.replace(',', '.').toDoubleOrNull()?.takeIf { it in -90.0..90.0 }
        val lo = lon.replace(',', '.').toDoubleOrNull()?.takeIf { it in -180.0..180.0 }
        if (showErrors && (la == null || lo == null)) Text(stringResource(R.string.invalid_coordinates), color = MaterialTheme.colorScheme.error)
        Button(onClick = {
            if (blocked) return@Button
            if (name.isBlank() || la == null || lo == null) { showErrors = true; return@Button }
            val entity = (loaded ?: PlaceEntity(name = "", outdoor = outdoor, latitude = la, longitude = lo))
                .copy(
                    name = name.trim(), outdoor = outdoor, latitude = la, longitude = lo, rainExposure = rain, windExposure = wind,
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
        }) { Text(stringResource(R.string.save)) }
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
    TextButton(onClick = { run++ }, enabled = !checking) {
        Text(stringResource(if (checking) text.reading else text.button))
    }
    result?.let { Text(stringResource(text.result, stringResource(label(it)))) }
    if (noReading) Text(stringResource(text.none), color = MaterialTheme.colorScheme.error)
}

/** Readings fluctuate with hand and cloud movement; the median of about 3 s of them is used. */
private const val LIGHT_CHECK_MS = 3_000L
