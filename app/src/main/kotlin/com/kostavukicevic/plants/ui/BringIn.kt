// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.kostavukicevic.plants.R
import com.kostavukicevic.plants.Texts
import com.kostavukicevic.plants.data.AlertEvent
import com.kostavukicevic.plants.data.AlertKind
import com.kostavukicevic.plants.data.ColdStay
import com.kostavukicevic.plants.data.PlaceEntity
import com.kostavukicevic.plants.data.PlantEntity
import com.kostavukicevic.plants.data.PlantStatus
import com.kostavukicevic.plants.data.Warmth
import com.kostavukicevic.plants.data.eventFor
import com.kostavukicevic.plants.engine.AlertType
import com.kostavukicevic.plants.ui.theme.Overgrown
import com.kostavukicevic.plants.ui.theme.Radius
import com.kostavukicevic.plants.ui.theme.Spacing
import com.kostavukicevic.plants.ui.theme.StateBlock
import com.kostavukicevic.plants.ui.theme.Type
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDate

/** One outdoor plant, outside at [from], that the cold [event] names. */
data class BringIn(val plant: PlantEntity, val from: PlaceEntity, val event: AlertEvent)

/** The outdoor plants of the cold event [e] that are not inside yet; none for another kind of event. */
internal fun bringIns(e: AlertEvent, statuses: List<PlantStatus>): List<BringIn> =
    if (e.kind != AlertKind.COLD) emptyList()
    else e.plants.mapNotNull { p -> statuses.find { it.plant.id == p.id }?.takeIf { it.place.outdoor && it.inside == null }?.let { BringIn(it.plant, it.place, e) } }

/**
 * The steps for bringing a plant in, only the sourced ones of the "What to do" page (strings_alert_help.xml): a tender
 * plant goes in for the night and away from radiators and drafts; a pot whose roots may freeze goes to an unheated
 * shelter if it can, else in for the night, and not for long. The page's other steps are for a plant left outside.
 */
internal fun bringInSteps(severity: AlertType): List<Int> = when (severity) {
    AlertType.COLD, AlertType.FROST -> listOf(R.string.help_step_bring_in, R.string.help_step_indoor_spot)
    AlertType.ROOT_FREEZE_STRONG -> listOf(R.string.help_step_shelter, R.string.help_step_night_in, R.string.help_step_back_out)
    AlertType.ROOT_FREEZE_CAUTION -> listOf(R.string.help_step_night_in, R.string.help_step_back_out)
    else -> emptyList()
}

/**
 * Look B, the one look (D115): one plant's card on Today. Its title, the event in one line, "Brought in", which
 * opens the spot chooser, and "Details", which opens the event's page.
 */
@Composable
internal fun BringInCard(b: BringIn, today: LocalDate, onBroughtIn: () -> Unit, onDetails: () -> Unit) {
    val c = LocalContext.current
    val block = StateBlock.Brick
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.card)).background(block.fill).padding(Spacing.cardPadding),
        verticalArrangement = Arrangement.spacedBy(Spacing.grid * 3),
    ) {
        Text(stringResource(R.string.bring_in_title, b.plant.name, b.from.name), style = Type.label, color = block.text)
        Text(Texts.eventWhat(c, b.event, today), style = Type.body, color = block.text)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.grid * 2), verticalArrangement = Arrangement.spacedBy(Spacing.grid * 2)) {
            OnBlockButton(stringResource(R.string.notif_action_brought_in), onBroughtIn)
            OnBlockButton(stringResource(R.string.notif_action_details), onDetails)
        }
    }
}

/** Above the first bring-in card, once: what the card asks and what follows. "Got it" puts it away for good. */
@Composable
internal fun BringInExplainer(onGotIt: () -> Unit) {
    val ink = Overgrown.colors.ink
    SurfaceCard {
        Text(stringResource(R.string.bring_in_explainer), style = Type.body, color = ink)
        TextButton(onClick = onGotIt, modifier = Modifier.heightIn(min = Spacing.minTouchTarget)) {
            Text(stringResource(R.string.bring_in_got_it), style = Type.label, color = ink)
        }
    }
}

/**
 * Where the plants of the cold event of [kind] covering [start] went (D115): one chooser per plant still outside, or
 * only [plantId]'s when given. A tap on a spot stores it; once no plant is left to choose for, the page goes back.
 * [onNewSpot] opens the full place editor, for a spot named other than the chooser's rooms.
 */
@Composable
fun BringInScreen(kind: AlertKind, start: LocalDate, plantId: Long?, onBack: () -> Unit, onNewSpot: () -> Unit) {
    val g = rememberGraph()
    val c = LocalContext.current
    val tick = changeTick()
    // Null until loaded; then the plants still outside with the spot each went to last, if any.
    val loaded by produceState<List<Pair<BringIn, PlaceEntity?>>?>(null, tick) {
        val statuses = g.garden.statuses()
        val e = eventFor(g.garden.alertEvents(statuses), kind, start, g.garden.today())
        val plants = e?.let { bringIns(it, statuses) }.orEmpty().filter { plantId == null || it.plant.id == plantId }
        value = plants.map { it to g.garden.lastIndoorPlace(it.plant.id) }
    }
    val places by g.garden.places.collectAsState(null)
    // A tap hides the plant at once, until the reload after storing it.
    var stored by remember(loaded) { mutableStateOf(emptySet<Long>()) }
    LaunchedEffect(loaded) { if (loaded?.isEmpty() == true) onBack() }
    fun store(b: BringIn, spot: suspend () -> Long) {
        if (b.plant.id in stored) return
        stored += b.plant.id
        // A first "Brought in" from anywhere puts the explainer on Today away (D115).
        Onboarding.explainBringIn(c)
        g.scope.launch { g.scheduler.broughtIn(b.plant.id, spot()); g.scheduler.reschedule(); g.changed() }
    }
    Page(stringResource(R.string.notif_action_brought_in), onBack = onBack) {
        for ((b, saved) in loaded.orEmpty().filter { it.first.plant.id !in stored }) key(b.plant.id) {
            SpotChooser(
                b,
                saved,
                places?.filter { !it.outdoor },
                onSpot = { spot -> store(b) { spot.id } },
                // At the plant's own place's location: indoors it only sets the day length, so nothing is asked.
                onCreate = { name, warmth ->
                    store(b) { g.garden.savePlace(PlaceEntity(name = name, outdoor = false, latitude = b.from.latitude, longitude = b.from.longitude, warmth = warmth.name)) }
                },
                onOtherName = onNewSpot,
            )
        }
    }
}

/** The rooms "New spot" offers by name, so a spot is made without typing (D115). */
internal val SPOT_ROOMS = listOf(R.string.spot_living_room, R.string.spot_kitchen, R.string.spot_bedroom, R.string.spot_hallway)

/**
 * One plant's chooser, all by taps (D115). With a [saved] spot: that spot, "Change" to see every spot, and "New
 * spot"; without one, or after "Change": every indoor spot and "New spot". A tap on a spot stores it, nothing is
 * selected first. "New spot" asks which room (a room already a spot is left out) and how warm it is, and the second
 * tap makes the spot and stores the plant there; "Other name" opens the place editor. [spots] is null until loaded.
 */
@Composable
internal fun SpotChooser(
    b: BringIn,
    saved: PlaceEntity?,
    spots: List<PlaceEntity>?,
    onSpot: (PlaceEntity) -> Unit,
    onCreate: (String, Warmth) -> Unit,
    onOtherName: () -> Unit,
) {
    var changing by rememberSaveable(b.plant.id) { mutableStateOf(false) }
    var adding by rememberSaveable(b.plant.id) { mutableStateOf(false) }
    var room by rememberSaveable(b.plant.id) { mutableStateOf<String?>(null) }
    val ink = Overgrown.colors.ink
    // A saved spot made outdoor or deleted since is no longer offered.
    val last = saved?.takeIf { s -> spots?.any { it.id == s.id } == true }
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.grid * 3)) {
        Text(stringResource(R.string.bring_in_where_plant, b.plant.name), style = Type.cardTitle, color = ink)
        if (spots == null) return@Column
        val chosen = room
        when {
            chosen != null -> {
                Text(stringResource(R.string.field_warmth), style = Type.label, color = ink)
                for (w in Warmth.entries) WarmthButton(w) { onCreate(chosen, w) }
                TextButton(onClick = { room = null }, modifier = Modifier.heightIn(min = Spacing.minTouchTarget)) {
                    Text(stringResource(R.string.back), style = Type.label, color = ink)
                }
            }
            adding -> {
                Text(stringResource(R.string.bring_in_which_room), style = Type.label, color = ink)
                val names = spots.map { it.name.trim().lowercase() }.toSet()
                FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.grid * 2), verticalArrangement = Arrangement.spacedBy(Spacing.grid * 2)) {
                    for (r in SPOT_ROOMS) {
                        val name = stringResource(r)
                        if (name.lowercase() !in names) SecondaryButton(name, { room = name })
                    }
                    SecondaryButton(stringResource(R.string.bring_in_other_name), onOtherName)
                }
                TextButton(onClick = { adding = false }, modifier = Modifier.heightIn(min = Spacing.minTouchTarget)) {
                    Text(stringResource(R.string.back), style = Type.label, color = ink)
                }
            }
            else -> FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.grid * 2), verticalArrangement = Arrangement.spacedBy(Spacing.grid * 2)) {
                if (last != null && !changing) {
                    PrimaryButton(last.name, { onSpot(last) })
                    SecondaryButton(stringResource(R.string.bring_in_change), { changing = true })
                } else {
                    for (spot in spots) SecondaryButton(spot.name, { onSpot(spot) })
                }
                SecondaryButton(stringResource(R.string.bring_in_new_spot), { adding = true })
            }
        }
    }
}

/** One warmth pick as a button: its name, and under it the hint in the user's words (D114). */
@Composable
private fun WarmthButton(w: Warmth, onClick: () -> Unit) {
    val c = Overgrown.colors
    Button(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().heightIn(min = Spacing.buttonHeight),
        shape = RoundedCornerShape(Radius.button),
        colors = ButtonDefaults.buttonColors(containerColor = c.surface, contentColor = c.ink),
    ) {
        Column(Modifier.fillMaxWidth()) {
            Text(stringResource(warmthName(w)), style = Type.label)
            Text(stringResource(warmthHint(w)), style = Type.secondary, color = c.muted)
        }
    }
}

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
