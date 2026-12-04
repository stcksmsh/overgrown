// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import com.kostavukicevic.plants.R
import com.kostavukicevic.plants.Texts
import com.kostavukicevic.plants.data.AlertEvent
import com.kostavukicevic.plants.data.BeforeYouGo
import com.kostavukicevic.plants.data.PlantStatus
import com.kostavukicevic.plants.ui.theme.Overgrown
import com.kostavukicevic.plants.ui.theme.Radius
import com.kostavukicevic.plants.ui.theme.Spacing
import com.kostavukicevic.plants.ui.theme.Type
import kotlinx.datetime.LocalDate

/**
 * "Before you go" on Today, from saving a trip to the end of its leave day: the plants to water, the plants to protect
 * from the weather while away, and those fine until the return. Each line is ticked once done, by [onWatered] (which
 * logs a watering) or [onTick]; [ticked] are the ticks not yet stored. A protect line opens its "What to do" page by
 * [onOpen]. All ticked, the card is only "Ready to go".
 */
@Composable
internal fun BeforeYouGoCard(
    plan: BeforeYouGo,
    today: LocalDate,
    ticked: Set<String>,
    onWatered: (PlantStatus, String) -> Unit,
    onTick: (String) -> Unit,
    onOpen: (AlertEvent) -> Unit,
) {
    val c = LocalContext.current
    val ink = Overgrown.colors.ink
    val muted = Overgrown.colors.muted
    val done = plan.ticks + ticked
    val lines = plan.water.map { it.tick } + plan.protect.map { it.tick }
    Column(
        Modifier.fillMaxWidth().background(Overgrown.colors.surface, RoundedCornerShape(Radius.card)).padding(Spacing.cardPadding),
        verticalArrangement = Arrangement.spacedBy(Spacing.grid * 2),
    ) {
        Text(stringResource(R.string.before_title), Modifier.semantics { heading() }, style = Type.cardTitle, color = ink)
        if (lines.isNotEmpty() && lines.all { it in done }) {
            Text(stringResource(R.string.before_ready), style = Type.body, color = ink)
            return@Column
        }
        for (w in plan.water) {
            val name = w.status.plant.name
            TickLine(
                text = stringResource(R.string.before_water, name, Texts.roundDose(w.doseMl)),
                ticked = w.tick in done,
                button = stringResource(R.string.plant_watered),
                buttonLabel = stringResource(R.string.before_watered_label, name),
                onTick = { onWatered(w.status, w.tick) },
            )
        }
        for (p in plan.protect) {
            TickLine(
                text = Texts.eventCard(c, p.event, today),
                ticked = p.tick in done,
                button = stringResource(R.string.alert_done),
                buttonLabel = stringResource(R.string.before_protect_label, Texts.eventPlants(c, p.event)),
                onTick = { onTick(p.tick) },
                onOpen = { onOpen(p.event) },
            )
        }
        if (plan.fine.isNotEmpty()) {
            val names = plan.fine.map { it.name }.reduce { acc, n -> stringResource(R.string.today_day_list, acc, n) }
            val fine = stringResource(R.string.before_fine, names)
            Text(plan.forecastEnd?.let { stringResource(R.string.before_forecast_end, fine, Texts.night(it)) } ?: fine, style = Type.secondary, color = muted)
        }
    }
}

/**
 * One thing to do: its sentence, and the tick button until done, then "Done". TalkBack reads the line with its state;
 * [onOpen] makes the sentence open the line's page.
 */
@Composable
private fun TickLine(text: String, ticked: Boolean, button: String, buttonLabel: String, onTick: () -> Unit, onOpen: (() -> Unit)? = null) {
    val state = stringResource(if (ticked) R.string.before_done else R.string.before_to_do)
    val color = if (ticked) Overgrown.colors.muted else Overgrown.colors.ink
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.grid * 2)) {
        val open = onOpen?.let { Modifier.heightIn(min = Spacing.minTouchTarget).clickable(onClickLabel = stringResource(R.string.help_open), role = Role.Button, onClick = it) }
        Text(
            text,
            Modifier.weight(1f).then(open ?: Modifier).wrapContentHeight().semantics { stateDescription = state },
            style = Type.body,
            color = color,
        )
        if (ticked) {
            // The line already says it is done.
            Text(state, Modifier.clearAndSetSemantics {}, style = Type.label, color = Overgrown.colors.muted)
        } else {
            TextButton(onClick = onTick, modifier = Modifier.heightIn(min = Spacing.minTouchTarget).semantics { contentDescription = buttonLabel }) {
                Text(button, style = Type.label, color = Overgrown.colors.ink)
            }
        }
    }
}
