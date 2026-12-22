// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.ui

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import com.kostavukicevic.plants.R
import com.kostavukicevic.plants.Texts
import com.kostavukicevic.plants.data.AlertEvent
import com.kostavukicevic.plants.data.AlertKind
import com.kostavukicevic.plants.data.ColdStay
import com.kostavukicevic.plants.data.EventNight
import com.kostavukicevic.plants.data.PlaceEntity
import com.kostavukicevic.plants.data.PlantEntity
import com.kostavukicevic.plants.data.PlantStatus
import com.kostavukicevic.plants.data.Warmth
import com.kostavukicevic.plants.data.eventNights
import com.kostavukicevic.plants.engine.AlertType
import com.kostavukicevic.plants.engine.LightClass
import com.kostavukicevic.plants.ui.theme.Overgrown
import com.kostavukicevic.plants.ui.theme.Radius
import com.kostavukicevic.plants.ui.theme.Spacing
import com.kostavukicevic.plants.ui.theme.StateBlock
import com.kostavukicevic.plants.ui.theme.Type
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDate
import kotlin.math.roundToInt

/** One outdoor plant, outside at [from], that the cold [event] names; [coldest] is the event's coldest forecast night. */
data class BringIn(val plant: PlantEntity, val from: PlaceEntity, val event: AlertEvent, val coldest: EventNight? = null)

/** The outdoor plants of the cold event [e] that are not inside yet; none for another kind of event. */
internal fun bringIns(e: AlertEvent, statuses: List<PlantStatus>): List<BringIn> {
    if (e.kind != AlertKind.COLD) return emptyList()
    val outside = e.plants.mapNotNull { p -> statuses.find { it.plant.id == p.id }?.takeIf { it.place.outdoor && it.inside == null } }
    if (outside.isEmpty()) return emptyList()
    val coldest = eventNights(e, statuses).filter { it.value != null }.minByOrNull { it.value!! }
    return outside.map { BringIn(it.plant, it.place, e, coldest) }
}

/**
 * The steps for bringing a plant in, from the sourced steps of the "What to do" page (strings_alert_help.xml): a
 * tender plant goes in for the night and away from radiators and drafts; a pot whose roots may freeze goes to an
 * unheated shelter if it can, else in for the night, and not for long. The shelter step leads for root freeze
 * caution too, so "No unheated room?" follows the step it answers.
 */
internal fun bringInSteps(severity: AlertType): List<Int> = when (severity) {
    AlertType.COLD, AlertType.FROST -> listOf(R.string.help_step_bring_in, R.string.help_step_indoor_spot)
    AlertType.ROOT_FREEZE_STRONG, AlertType.ROOT_FREEZE_CAUTION -> listOf(R.string.help_step_shelter, R.string.help_step_night_in, R.string.help_step_back_out)
    else -> emptyList()
}

/** The rest of a cold event's steps: what to do for a plant that stays outside (cover it, group and wrap the pots). */
internal fun stayOutSteps(severity: AlertType): List<Int> = helpSteps(severity) - bringInSteps(severity).toSet()

/**
 * The card's reason: the coldest night and its low in whole degrees, as the notification's title gives it, or the
 * event's nights where no low is forecast yet. A low that rounds to 0 reads "0 °C", never "−0 °C".
 */
internal fun bringInReason(c: Context, b: BringIn, today: LocalDate): String {
    val low = b.coldest?.value ?: return Texts.eventWhat(c, b.event, today)
    val whole = low.roundToInt()
    val degrees = c.getString(R.string.help_low, if (whole < 0) "\u2212${-whole}" else "$whole")
    return c.getString(R.string.bring_in_reason, degrees, Texts.night(c, b.coldest.date))
}

/**
 * One plant's card on Today: what to do, why in one line, "Brought in", "Details" and "Why?". [explain] adds the one-time
 * line on why a pot needs it, on the first card ever shown.
 */
@Composable
internal fun BringInCard(b: BringIn, today: LocalDate, explain: Boolean, onBroughtIn: () -> Unit, onDetails: () -> Unit) {
    val c = LocalContext.current
    val block = StateBlock.Brick
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.card)).background(block.fill).padding(Spacing.cardPadding),
        verticalArrangement = Arrangement.spacedBy(Spacing.grid * 3),
    ) {
        Text(stringResource(R.string.bring_in_title, b.plant.name, b.from.name), style = Type.label, color = block.text)
        Text(bringInReason(c, b, today), style = Type.body, color = block.text)
        if (explain) Text(stringResource(R.string.bring_in_explainer), style = Type.secondary, color = block.text)
        // Wraps: two buttons do not always fit one line at large text sizes.
        FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.grid * 2), verticalArrangement = Arrangement.spacedBy(Spacing.grid * 2)) {
            OnBlockButton(stringResource(R.string.notif_action_brought_in), onBroughtIn)
            TextAction(stringResource(R.string.bring_in_details), onDetails, flush = Flush.None, color = block.text)
        }
        // On its own row, so its word starts at the first button's edge at any font size.
        WhyButton(stringResource(R.string.why_bring_in_spoken, b.plant.name), block.text, flushStart = true) { BringInWhy(b, today) }
    }
}

/**
 * Whether this visit to Today shows the one-time explainer. Read once per screen, so the line stays for the visit it
 * first appears in; marked shown once a card is there, so it never comes back, also after a restart.
 */
@Composable
internal fun rememberBringInExplainer(cardShown: Boolean): Boolean {
    val c = LocalContext.current
    val first = remember { !Onboarding.bringInExplained(c) }
    LaunchedEffect(cardShown) { if (cardShown && first) Onboarding.explainBringIn(c) }
    return first
}

/**
 * Where each plant of [plantIds] that is still outside went, one plant at a time: a saved spot or a new one, and the
 * light the plant gets there, which is stored as the plant's own (D136); then the next plant is asked; with none left
 * it goes back. Asked every time, because the spot can differ from the last time. [onChange] opens a spot's editor.
 */
@Composable
fun BringInScreen(plantIds: List<Long>, onBack: () -> Unit, onChange: (Long) -> Unit) {
    val g = rememberGraph()
    val tick = changeTick()
    val waiting by produceState<List<PlantStatus>?>(null, tick) {
        value = plantIds.mapNotNull { g.garden.status(it) }.filter { it.place.outdoor && it.inside == null }
    }
    val places by g.garden.places.collectAsState(null)
    // Stored at the tap, before the reload: a second tap neither stores the plant twice nor asks for it again.
    var stored by remember { mutableStateOf(emptySet<Long>()) }
    // Read once: inside the effect, waiting would be the state's value when the effect runs, which can be the loaded
    // list while current is still the null composed before it loaded, and the chooser would close on its own.
    val loaded = waiting
    val current = loaded?.firstOrNull { it.plant.id !in stored }
    LaunchedEffect(loaded, current) { if (loaded != null && current == null) onBack() }
    // The spot it went to last comes first; null until known, which keeps the stored order.
    val last by produceState<Long?>(null, current?.plant?.id) { value = current?.let { g.garden.lastIndoorPlace(it.plant.id)?.id } }
    val c = LocalContext.current
    Page(stringResource(R.string.bring_in_where_named, current?.plant?.name ?: ""), onBack = onBack) {
        val s = current ?: return@Page
        val all = places ?: return@Page
        fun put(light: LightClass, facing: String?, newSpot: Boolean = false, placeId: suspend () -> Long) {
            if (s.plant.id in stored) return
            stored += s.plant.id
            g.scope.launch {
                // The move first: when it is refused, the plant never got this light and keeps its own.
                val spotId = placeId()
                if (g.scheduler.broughtIn(s.plant.id, spotId)) {
                    // Answered again at this spot, so the light counts as set today even when it is the same as before (D141).
                    g.garden.plant(s.plant.id)?.let { g.garden.savePlant(it.copy(lightClass = light.name, windowFacing = facing), confirmedLight = true, keepWidth = true) }
                } else if (newSpot && g.garden.statuses().none { it.inside?.id == spotId }) {
                    // Made for this move, so it goes with it. deletePlace keeps a spot that is a plant's own, but does not
                    // see one inside for the winter, hence the check before it.
                    g.garden.deletePlace(spotId)
                }
                g.scheduler.reschedule(); g.changed()
            }
        }
        BringInChooser(
            plantName = s.plant.name,
            spots = all.filter { !it.outdoor }.sortedByDescending { it.id == last },
            newSpotName = newSpotName(c, all.map { it.name }),
            ownLight = s.plant.lightClass?.let { n -> LightClass.entries.find { it.name == n } },
            ownFacing = s.plant.windowFacing,
            onSpot = { p, light, facing -> put(light, facing) { p.id } },
            onChange = { onChange(it.id) },
            onNewSpot = { name, warmth, light, facing ->
                put(light, facing, newSpot = true) {
                    g.garden.savePlace(
                        PlaceEntity(name = name, outdoor = false, latitude = s.place.latitude, longitude = s.place.longitude, warmth = warmth.name),
                    )
                }
            },
            // Keyed on the plant, so the next plant's New spot starts unanswered.
            key = s.plant.id,
        )
    }
}

/** "Indoors", or "Indoors 2", "Indoors 3"..., the first not [taken]. */
internal fun newSpotName(c: Context, taken: Collection<String>): String =
    generateSequence(1) { it + 1 }.map { if (it == 1) c.getString(R.string.new_spot_name) else c.getString(R.string.new_spot_name_n, it) }.first { it !in taken }

/**
 * The saved indoor [spots], each with its warmth in words and "Change" beside it, and "New spot", which shows warmth
 * and the plant's light by taps, Warm to start; the name is optional and defaults to [newSpotName]. With no spot yet
 * only "New spot" shows. A tap on a saved spot asks the plant's light there before it is stored. The light starts at
 * the plant's own [ownLight] from an earlier stay, else the light the spot stored before light became the plant's,
 * else Medium, so one more tap keeps the plan as it was (D136). The window's direction, asked with the light, starts at
 * the plant's own [ownFacing] from an earlier stay, else Not sure (D141).
 */
@Composable
internal fun BringInChooser(
    plantName: String,
    spots: List<PlaceEntity>,
    newSpotName: String,
    ownLight: LightClass?,
    onSpot: (PlaceEntity, LightClass, String?) -> Unit,
    onChange: (PlaceEntity) -> Unit,
    onNewSpot: (String, Warmth, LightClass, String?) -> Unit,
    ownFacing: String? = null,
    key: Long = 0,
    startAdding: Boolean = false,
    startSpot: Long? = null,
) {
    val colors = Overgrown.colors
    var picked by rememberSaveable(key) { mutableStateOf(startSpot) }
    fun startLight(p: PlaceEntity?) = ownLight ?: p?.lightClass?.let { n -> LightClass.entries.find { it.name == n } } ?: LightClass.MEDIUM
    var light by rememberSaveable(key) { mutableStateOf(startLight(spots.find { it.id == startSpot })) }
    var facing by rememberSaveable(key) { mutableStateOf(ownFacing) }
    val spot = spots.find { it.id == picked }
    if (spot != null) {
        // The light step, on the page as New spot is: the plant's light at the spot just picked.
        Column(verticalArrangement = Arrangement.spacedBy(Spacing.cardGap)) {
            Text(spot.name, style = Type.cardTitle, color = colors.ink)
            LightChoice(light.name, stringResource(R.string.bring_in_light, plantName)) { light = LightClass.valueOf(it) }
            WindowFacingChoice(facing) { facing = it }
            PrimaryButton(stringResource(R.string.spot_put_here), onClick = { onSpot(spot, light, facing) }, Modifier.fillMaxWidth())
            SecondaryButton(stringResource(R.string.spot_other), onClick = { picked = null }, Modifier.fillMaxWidth())
        }
        return
    }
    for (p in spots) {
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.card)).background(colors.surface)
                .clickable(role = Role.Button) { light = startLight(p); picked = p.id }.padding(start = Spacing.cardPadding, top = Spacing.grid * 2, bottom = Spacing.grid * 2),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Spacing.grid)) {
                Text(p.name, style = Type.label, color = colors.ink)
                Text(spotWords(LocalContext.current, p), style = Type.secondary, color = colors.muted)
            }
            TextAction(stringResource(R.string.spot_change), { onChange(p) }, flush = Flush.End, color = colors.ink)
        }
    }
    var adding by rememberSaveable(key) { mutableStateOf(startAdding) }
    var warmth by rememberSaveable(key) { mutableStateOf(Warmth.WARM) }
    var name by rememberSaveable(key) { mutableStateOf("") }
    if (!adding) {
        SecondaryButton(stringResource(R.string.spot_new), onClick = { light = startLight(null); adding = true })
        return
    }
    // On the page, not in a card: the wizard's tiles are the card colour and would not show on one.
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.cardGap)) {
        Text(stringResource(R.string.spot_new), style = Type.cardTitle, color = colors.ink)
        WarmthChoice(warmth) { warmth = it }
        LightChoice(light.name, stringResource(R.string.bring_in_light, plantName)) { light = LightClass.valueOf(it) }
        WindowFacingChoice(facing) { facing = it }
        OutlinedTextField(
            name, { name = it },
            label = { Text(stringResource(R.string.spot_name_optional)) },
            placeholder = { Text(newSpotName) },
            modifier = Modifier.fillMaxWidth(),
        )
        // Warm is what the engine assumes for an indoor place, so with the light preselected one tap stores the spot and the plant in it.
        PrimaryButton(stringResource(R.string.spot_put_here), onClick = { onNewSpot(name.trim().ifEmpty { newSpotName }, warmth, light, facing) }, Modifier.fillMaxWidth())
    }
}

/** A spot's warmth in words, named as in the picker: "Cool spot". Its light is not shown: light is each plant's (D136). */
internal fun spotWords(c: Context, p: PlaceEntity): String = c.getString(warmthName(Warmth.of(p.warmth)))

/** On Today once the cold has passed: "Take Boris back out to Balcony", with "Taken out" (D110). */
@Composable
internal fun TakeOutCard(stay: ColdStay, onTakenOut: () -> Unit) {
    val block = StateBlock.Moss
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.card)).background(block.fill).padding(Spacing.cardPadding),
        verticalArrangement = Arrangement.spacedBy(Spacing.grid * 3),
    ) {
        Text(stringResource(R.string.take_out_title, stay.plant.name, stay.place.name), style = Type.label, color = block.text)
        Text(stringResource(R.string.inside_at, stay.inside.name), style = Type.body, color = block.text)
        OnBlockButton(stringResource(R.string.inside_taken_out), onTakenOut)
    }
}
