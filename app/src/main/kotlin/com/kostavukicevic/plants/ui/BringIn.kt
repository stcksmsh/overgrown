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
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import com.kostavukicevic.plants.R
import com.kostavukicevic.plants.data.AlertEvent
import com.kostavukicevic.plants.data.AlertKind
import com.kostavukicevic.plants.data.ColdStay
import com.kostavukicevic.plants.data.PlaceEntity
import com.kostavukicevic.plants.data.PlantEntity
import com.kostavukicevic.plants.data.PlantStatus
import com.kostavukicevic.plants.engine.AlertType
import com.kostavukicevic.plants.ui.theme.Overgrown
import com.kostavukicevic.plants.ui.theme.Radius
import com.kostavukicevic.plants.ui.theme.Spacing
import com.kostavukicevic.plants.ui.theme.StateBlock
import com.kostavukicevic.plants.ui.theme.Type
import kotlinx.datetime.LocalDate

/** Where the prompt to bring a plant in lives. The owner picks one; the other then goes (D110). */
enum class BringInLook {
    /** The steps and the place buttons on the cold alert's "What to do" page. */
    WhatToDoPage,

    /** A card per plant on Today, with the place buttons on it and the steps behind "How?". */
    TodayCard,
}

/** The look in use until the owner has picked one. Not a setting: screenshot tests provide the other through [LocalBringInLook]. */
internal val BRING_IN_LOOK = BringInLook.WhatToDoPage

internal val LocalBringInLook = staticCompositionLocalOf { BRING_IN_LOOK }

/** One outdoor plant, outside at [from], that the cold [event] names. */
data class BringIn(val plant: PlantEntity, val from: PlaceEntity, val event: AlertEvent)

/** The outdoor plants of the cold event [e] that are not inside yet; none for another kind of event. */
internal fun bringIns(e: AlertEvent, statuses: List<PlantStatus>): List<BringIn> =
    if (e.kind != AlertKind.COLD) emptyList()
    else e.plants.mapNotNull { p -> statuses.find { it.plant.id == p.id }?.takeIf { it.place.outdoor && it.inside == null }?.let { BringIn(it.plant, it.place, e) } }

/**
 * The steps for bringing a plant in, only the sourced ones of the "What to do" page (strings_alert_help.xml): a tender
 * plant goes in for the night and away from radiators and drafts; a pot whose roots may freeze goes to an unheated
 * shelter if it can, else in for the night, and not for long.
 */
internal fun bringInSteps(severity: AlertType): List<Int> = when (severity) {
    AlertType.COLD, AlertType.FROST -> listOf(R.string.help_step_bring_in, R.string.help_step_indoor_spot)
    AlertType.ROOT_FREEZE_STRONG -> listOf(R.string.help_step_shelter, R.string.help_step_night_in, R.string.help_step_back_out)
    AlertType.ROOT_FREEZE_CAUTION -> listOf(R.string.help_step_night_in, R.string.help_step_back_out)
    else -> emptyList()
}

/**
 * The steps ticked for one plant in the cold event over [start]..[end]. Kept in memory only, not stored or exported:
 * they count while the event lasts, also when a new forecast moves its ends, and a new event starts unticked.
 */
data class StepTicks(val start: LocalDate, val end: LocalDate, val steps: Set<Int>)

internal fun Map<Long, StepTicks>.ticked(b: BringIn): Set<Int> =
    get(b.plant.id)?.takeIf { it.start <= b.event.end && b.event.start <= it.end }?.steps ?: emptySet()

internal fun Map<Long, StepTicks>.toggled(b: BringIn, step: Int, on: Boolean): Map<Long, StepTicks> {
    val steps = ticked(b).let { if (on) it + step else it - step }
    return this + (b.plant.id to StepTicks(b.event.start, b.event.end, steps))
}

/** What a bring-in prompt does when tapped. */
internal class BringInActions(
    /** The indoor places; null until loaded, so "Add an indoor place" shows only once it is known there is none. */
    val indoor: List<PlaceEntity>?,
    val ticks: Map<Long, StepTicks>,
    val onTick: (BringIn, Int, Boolean) -> Unit,
    val onBroughtIn: (BringIn, PlaceEntity) -> Unit,
    val onAddPlace: () -> Unit,
)

/** Look A: one plant's part of the "What to do" page. Its title, its steps each with a tick, and where it went. */
@Composable
internal fun BringInSection(b: BringIn, a: BringInActions) {
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.grid * 3)) {
        Text(stringResource(R.string.bring_in_title, b.plant.name, b.from.name), style = Type.cardTitle, color = Overgrown.colors.ink)
        StepTickCard(b, a)
        Text(stringResource(R.string.bring_in_where), style = Type.label, color = Overgrown.colors.ink)
        PlaceButtons(a.indoor, onPlace = { a.onBroughtIn(b, it) }, onAddPlace = a.onAddPlace) { label, onClick -> SecondaryButton(label, onClick) }
    }
}

/** Look B: one plant's card on Today. Where it went on the card; the steps behind "How?"; the reason behind "Why?". */
@Composable
internal fun BringInCard(b: BringIn, a: BringInActions, today: LocalDate) {
    val block = StateBlock.Brick
    var how by rememberSaveable(b.plant.id) { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.grid * 2)) {
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.card)).background(block.fill).padding(Spacing.cardPadding),
            verticalArrangement = Arrangement.spacedBy(Spacing.grid * 3),
        ) {
            Text(stringResource(R.string.bring_in_title, b.plant.name, b.from.name), style = Type.label, color = block.text)
            Text(stringResource(R.string.bring_in_where), style = Type.body, color = block.text)
            PlaceButtons(a.indoor, onPlace = { a.onBroughtIn(b, it) }, onAddPlace = a.onAddPlace) { label, onClick -> OnBlockButton(label, onClick) }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.grid * 2), verticalArrangement = Arrangement.spacedBy(Spacing.grid * 2)) {
                TextButton(onClick = { how = !how }, modifier = Modifier.heightIn(min = Spacing.minTouchTarget)) {
                    Text(stringResource(R.string.bring_in_how), style = Type.label, color = block.text)
                }
                WhyButton(stringResource(R.string.why_bring_in_spoken, b.plant.name), block.text) { BringInWhy(b, today) }
            }
        }
        if (how) StepTickCard(b, a)
    }
}

@Composable
private fun StepTickCard(b: BringIn, a: BringInActions) {
    val ticked = a.ticks.ticked(b)
    SurfaceCard {
        bringInSteps(b.event.severity).forEachIndexed { i, step ->
            TickLine(
                text = stringResource(step),
                ticked = step in ticked,
                action = stringResource(R.string.before_done_it),
                actionLabel = stringResource(R.string.bring_in_step_label, i + 1),
                state = stringResource(R.string.before_done),
                onTick = { a.onTick(b, step, true) },
                onUntick = { a.onTick(b, step, false) },
            )
        }
    }
}

/** One button per indoor place; a tap stores it, nothing is selected first. With none, the button to add one. */
@Composable
private fun PlaceButtons(
    indoor: List<PlaceEntity>?,
    onPlace: (PlaceEntity) -> Unit,
    onAddPlace: () -> Unit,
    button: @Composable (String, () -> Unit) -> Unit,
) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.grid * 2), verticalArrangement = Arrangement.spacedBy(Spacing.grid * 2)) {
        if (indoor?.isEmpty() == true) button(stringResource(R.string.inside_add_place), onAddPlace)
        for (place in indoor.orEmpty()) button(place.name) { onPlace(place) }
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
