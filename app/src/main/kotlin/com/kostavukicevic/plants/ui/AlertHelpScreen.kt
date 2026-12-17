// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import com.kostavukicevic.plants.R
import com.kostavukicevic.plants.Texts
import com.kostavukicevic.plants.data.AlertEvent
import com.kostavukicevic.plants.data.AlertKind
import com.kostavukicevic.plants.data.EventNight
import com.kostavukicevic.plants.data.eventFor
import com.kostavukicevic.plants.data.eventNights
import com.kostavukicevic.plants.data.lowestIsPeak
import com.kostavukicevic.plants.engine.AlertType
import com.kostavukicevic.plants.ui.theme.Overgrown
import com.kostavukicevic.plants.ui.theme.Radius
import com.kostavukicevic.plants.ui.theme.Spacing
import com.kostavukicevic.plants.ui.theme.StateBlock
import com.kostavukicevic.plants.ui.theme.Type
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDate

/**
 * What to do about the event of [kind] covering [start]. An event that has ended, been answered or moved off
 * that day has no page: it goes back, to Today when it was opened from a notification.
 */
@Composable
fun AlertHelpScreen(kind: AlertKind, start: LocalDate, onBack: () -> Unit, onBringIn: (List<Long>) -> Unit = {}) {
    val g = rememberGraph()
    val tick = changeTick()
    // Null until loaded; then the event, or null in first place when there is none.
    val loaded by produceState<Triple<AlertEvent?, List<EventNight>, List<BringIn>>?>(null, tick) {
        val statuses = g.garden.statuses()
        val e = eventFor(g.garden.alertEvents(statuses), kind, start, g.garden.today())
        value = Triple(e, e?.let { eventNights(it, statuses) } ?: emptyList(), e?.let { bringIns(it, statuses) } ?: emptyList())
    }
    val (e, nights, bringIns) = loaded ?: Triple(null, emptyList(), emptyList())
    LaunchedEffect(loaded) { if (loaded != null && e == null) onBack() }
    if (e == null) {
        Page(stringResource(R.string.help_title), onBack = onBack) {}
        return
    }
    // With no plant of the event left outside, the event is gone and the page goes back.
    val bringIn = if (bringIns.isEmpty()) null else { { onBringIn(bringIns.map { it.plant.id }) } }
    AlertHelpContent(e, nights, g.garden.today(), onBack, bringIn) {
        // As Done on the card: in the app's scope, so leaving the page does not cut it short.
        g.scope.launch { g.garden.done(e); g.scheduler.cancelEvent(e); g.scheduler.reschedule(); g.changed() }
        onBack()
    }
}

/**
 * A cold event's page reads as why (the nights' lows and the reason), the steps for bringing a plant in, then those for
 * one that stays outside, and ends on "Brought in" while a plant is still out ([onBringIn]); it has no Done, as a cold
 * spell is answered by bringing the plants in (D115). Every other kind shows its days, steps and why, then Done.
 */
@Composable
internal fun AlertHelpContent(
    e: AlertEvent,
    nights: List<EventNight>,
    today: LocalDate,
    onBack: () -> Unit,
    onBringIn: (() -> Unit)? = null,
    onDone: () -> Unit,
) {
    val c = LocalContext.current
    val ink = Overgrown.colors.ink
    Page(stringResource(R.string.help_title), onBack = onBack) {
        val block = StateBlock.Brick
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.card)).background(block.fill).padding(Spacing.cardPadding),
            verticalArrangement = Arrangement.spacedBy(Spacing.grid * 2),
        ) {
            Text(Texts.eventWhat(c, e, today), style = Type.cardTitle, color = block.text)
            Text(stringResource(R.string.help_plants, Texts.eventPlants(c, e)), style = Type.body, color = block.text)
        }
        if (e.kind == AlertKind.COLD) {
            WeekHeading(stringResource(R.string.help_why))
            Text(stringResource(helpWhy(e.severity)), style = Type.body, color = ink)
            SurfaceCard { Nights(e.kind, nights) }
            WeekHeading(stringResource(R.string.help_bring_in))
            SurfaceCard { Steps(bringInSteps(e.severity)) }
            val stayOut = stayOutSteps(e.severity)
            if (stayOut.isNotEmpty()) {
                WeekHeading(stringResource(R.string.help_stay_out))
                SurfaceCard { Steps(stayOut) }
            }
            if (onBringIn != null) PrimaryButton(stringResource(R.string.notif_action_brought_in), onBringIn, Modifier.fillMaxWidth().padding(top = Spacing.grid * 2))
            return@Page
        }

        WeekHeading(
            stringResource(
                when (e.kind) {
                    AlertKind.COLD -> R.string.help_nights
                    AlertKind.WATERLOGGING -> R.string.help_wet_days
                    else -> R.string.help_days
                },
            ),
        )
        SurfaceCard { Nights(e.kind, nights) }

        WeekHeading(stringResource(R.string.help_steps))
        SurfaceCard { Steps(helpSteps(e.severity)) }

        WeekHeading(stringResource(R.string.help_why))
        Text(stringResource(helpWhy(e.severity)), style = Type.body, color = ink)

        PrimaryButton(stringResource(R.string.alert_done), onDone, Modifier.fillMaxWidth().padding(top = Spacing.grid * 2))
    }
}

/** Numbered [steps]. */
@Composable
private fun Steps(steps: List<Int>) {
    val ink = Overgrown.colors.ink
    // A fixed column as wide as "10." at the current font scale, so the steps line up whatever the width of
    // their number and no number breaks over two lines.
    val measurer = rememberTextMeasurer()
    val numberWidth = with(LocalDensity.current) { measurer.measure("10.", Type.label).size.width.toDp() }
    steps.forEachIndexed { i, step ->
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.grid * 3)) {
            Text("${i + 1}.", Modifier.width(numberWidth), style = Type.label, color = ink, maxLines = 1)
            Text(stringResource(step), Modifier.weight(1f), style = Type.body, color = ink)
        }
    }
}

/**
 * One row per day (for cold, per night) with the reading of [kind]. The peak is marked (the coldest, hottest, wettest
 * or windiest), and where a cold event has nights at both levels the strong ones are too. TalkBack reads each row as
 * one sentence in words, not "−4.5 °C".
 */
@Composable
private fun Nights(kind: AlertKind, nights: List<EventNight>) {
    val c = LocalContext.current
    val ink = Overgrown.colors.ink
    val muted = Overgrown.colors.muted
    val values = nights.mapNotNull { it.value }
    val peak = if (kind.lowestIsPeak) values.minOrNull() else values.maxOrNull()
    val peakMark = when (kind) {
        AlertKind.COLD -> R.string.help_mark_coldest
        AlertKind.HEAT -> R.string.help_mark_hottest
        AlertKind.WIND -> R.string.help_mark_windiest
        AlertKind.HEAVY_RAIN, AlertKind.WATERLOGGING -> R.string.help_mark_wettest
    }
    val res = LocalResources.current
    val mixed = nights.any { it.strong } && nights.any { it.severity != null && !it.strong }
    for (n in nights) {
        val marks = buildList {
            if (n.value != null && n.value == peak) add(stringResource(peakMark))
            if (mixed && n.strong) add(stringResource(if (n.severity == AlertType.FROST) R.string.help_mark_frost else R.string.help_mark_severe))
        }
        val spoken = (listOf(Texts.spokenDay(c, kind, n.date, n.value)) + marks).reduce { a, b -> res.getString(R.string.list_pair, a, b) }
        Row(
            Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = spoken },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.grid * 3),
        ) {
            Text(Texts.night(c, n.date), Modifier.weight(1f), style = Type.body, color = ink)
            if (marks.isNotEmpty()) Text(marks.joinToString(" · "), style = Type.secondary, color = muted)
            val value = n.value
            if (value != null) {
                Text(Texts.reading(c, kind, value), style = Type.label.copy(fontWeight = if (marks.isEmpty()) FontWeight.SemiBold else FontWeight.ExtraBold), color = ink)
            } else if (kind != AlertKind.WATERLOGGING) {
                // A recent day has no forecast to wait for: it shows only its date.
                Text(stringResource(R.string.help_no_forecast), style = Type.secondary, color = muted)
            }
        }
    }
}

/**
 * The steps for a severity, each from a public source (comments in strings_alert_help.xml). A tender plant's first
 * step is bringing it in or covering it; a pot that may freeze through starts with the strongest shelter it needs.
 */
internal fun helpSteps(severity: AlertType): List<Int> = when (severity) {
    AlertType.FROST -> TENDER_STEPS + listOf(R.string.help_step_drain, R.string.help_step_no_frozen_water)
    AlertType.COLD -> TENDER_STEPS
    AlertType.ROOT_FREEZE_STRONG -> listOf(R.string.help_step_shelter) + ROOT_STEPS
    AlertType.ROOT_FREEZE_CAUTION -> ROOT_STEPS
    AlertType.HEAT -> listOf(R.string.help_step_heat_shade, R.string.help_step_heat_water, R.string.help_step_heat_pots, R.string.help_step_heat_wait)
    AlertType.HEAVY_RAIN -> listOf(R.string.help_step_rain_drain, R.string.help_step_rain_skip)
    AlertType.WIND -> listOf(R.string.help_step_wind_shelter, R.string.help_step_wind_tall, R.string.help_step_wind_check)
    AlertType.WATERLOGGING -> listOf(R.string.help_step_wet_tip, R.string.help_step_wet_holes, R.string.help_step_wet_dry)
}

@StringRes
internal fun helpWhy(severity: AlertType): Int = when (severity) {
    AlertType.FROST -> R.string.help_why_frost
    AlertType.COLD -> R.string.help_why_cold
    AlertType.ROOT_FREEZE_CAUTION, AlertType.ROOT_FREEZE_STRONG -> R.string.help_why_root
    AlertType.HEAT -> R.string.help_why_heat
    AlertType.HEAVY_RAIN -> R.string.help_why_rain
    AlertType.WIND -> R.string.help_why_wind
    AlertType.WATERLOGGING -> R.string.help_why_wet
}

private val TENDER_STEPS = listOf(R.string.help_step_bring_in, R.string.help_step_cover, R.string.help_step_uncover, R.string.help_step_indoor_spot)

private val ROOT_STEPS = listOf(
    R.string.help_step_wall,
    R.string.help_step_floor,
    R.string.help_step_wrap,
    R.string.help_step_night_in,
    R.string.help_step_back_out,
    R.string.help_step_drain,
    R.string.help_step_no_frozen_water,
)
