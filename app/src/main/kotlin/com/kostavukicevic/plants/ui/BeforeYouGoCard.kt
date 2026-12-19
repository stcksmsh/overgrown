// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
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
import com.kostavukicevic.plants.data.WaterBefore
import com.kostavukicevic.plants.engine.Action
import com.kostavukicevic.plants.engine.Moisture
import com.kostavukicevic.plants.ui.theme.Overgrown
import com.kostavukicevic.plants.ui.theme.Radius
import com.kostavukicevic.plants.ui.theme.Spacing
import com.kostavukicevic.plants.ui.theme.Type
import kotlinx.datetime.LocalDate

/**
 * "Before you go" on Today, from saving a trip to the end of its leave day: the plants to water, the plants to protect
 * from the weather while away, those held today that are due while away, and those fine until the return, then, for a
 * trip back after the forecast, that the later days use typical weather. Each line is ticked once done, by [onWatered] (which
 * logs a watering, with the answer to [ranOutAnswers] for a pot with holes), [onMoist] (a soil check line's "Still moist", which logs that answer) or [onTick], and a ticked
 * line is unticked by tapping it ([onUntick]). [ticked] and [unticked] are the changes not yet stored; [ticked] maps a
 * tick to true when it was "Still moist". A protect line opens its "What to do" page by [onOpen]. All ticked, the card
 * is only "Ready to go".
 */
@Composable
internal fun BeforeYouGoCard(
    plan: BeforeYouGo,
    today: LocalDate,
    ticked: Map<String, Boolean>,
    unticked: Set<String>,
    onWatered: (PlantStatus, String, ranOutOfBottom: Boolean) -> Unit,
    onMoist: (PlantStatus, Moisture, String) -> Unit,
    onTick: (String) -> Unit,
    onUntick: (String) -> Unit,
    onOpen: (AlertEvent) -> Unit,
) {
    val c = LocalContext.current
    val ink = Overgrown.colors.ink
    val done = plan.ticks + ticked.keys - unticked
    val lines = plan.lines
    // The water line whose Watered was tapped on a pot with holes: it asks whether water ran out before logging.
    var asking by remember { mutableStateOf<String?>(null) }
    Column(
        Modifier.fillMaxWidth().background(Overgrown.colors.surface, RoundedCornerShape(Radius.card)).padding(Spacing.cardPadding),
        verticalArrangement = Arrangement.spacedBy(Spacing.grid * 2),
    ) {
        if (lines.isNotEmpty() && lines.all { it in done }) {
            Text(stringResource(R.string.before_ready), Modifier.semantics { heading() }, style = Type.cardTitle, color = ink)
            return@Column
        }
        Text(stringResource(R.string.before_title), Modifier.semantics { heading() }, style = Type.cardTitle, color = ink)
        for (w in plan.water) {
            TickLine(
                text = waterLine(w),
                ticked = w.tick in done,
                action = stringResource(R.string.plant_watered),
                actionLabel = stringResource(R.string.before_watered_label, w.status.plant.name),
                state = stringResource(if (ticked[w.tick] ?: (w.tick in plan.checked)) R.string.before_checked else R.string.plant_watered),
                onTick = { if (w.status.plant.drainageHoles) asking = w.tick else onWatered(w.status, w.tick, false) },
                onUntick = { onUntick(w.tick) },
                // The soil check card's wettest answer, logged as that card logs it (D82).
                second = if (w.checkFirst) {
                    SecondAction(stringResource(R.string.before_moist), stringResource(R.string.before_moist_label, w.status.plant.name)) {
                        onMoist(w.status, Texts.todaySoilAnswers(w.status).first().second, w.tick)
                    }
                } else {
                    null
                },
            )
            if (asking == w.tick && w.tick !in done) {
                Text(stringResource(R.string.plant_watered_question), style = Type.body, color = ink)
                FlowRow {
                    for ((label, ran) in ranOutAnswers) {
                        TextButton(onClick = { asking = null; onWatered(w.status, w.tick, ran) }, modifier = Modifier.heightIn(min = Spacing.minTouchTarget)) {
                            Text(stringResource(label), style = Type.label, color = ink)
                        }
                    }
                    TextButton(onClick = { asking = null }, modifier = Modifier.heightIn(min = Spacing.minTouchTarget)) {
                        Text(stringResource(R.string.cancel), style = Type.label, color = ink)
                    }
                }
            }
        }
        for (p in plan.protect) {
            TickLine(
                text = Texts.eventCard(c, p.event, today),
                ticked = p.tick in done,
                action = stringResource(R.string.before_done_it),
                actionLabel = stringResource(R.string.before_protect_label, Texts.eventPlants(c, p.event)),
                state = stringResource(R.string.before_done),
                onTick = { onTick(p.tick) },
                onUntick = { onUntick(p.tick) },
                onOpen = { onOpen(p.event) },
            )
        }
        for (h in plan.held) {
            TickLine(
                text = stringResource(R.string.before_held, h.status.plant.name, Texts.action(c, Action.Hold(h.reason))),
                ticked = h.tick in done,
                action = stringResource(R.string.before_held_ok),
                actionLabel = stringResource(R.string.before_protect_label, h.status.plant.name),
                state = stringResource(R.string.before_done),
                onTick = { onTick(h.tick) },
                onUntick = { onUntick(h.tick) },
            )
        }
        if (plan.fine.isNotEmpty()) {
            val names = plan.fine.map { it.name }.reduce { acc, n -> stringResource(R.string.today_day_list, acc, n) }
            Text(stringResource(R.string.before_fine, names), style = Type.secondary, color = Overgrown.colors.muted)
        }
        plan.forecastEnd?.let { Text(stringResource(R.string.away_typical, Texts.night(c, it)), style = Type.secondary, color = Overgrown.colors.muted) }
    }
}

/** A soil check where the planner asks for one, so the line agrees with the plant's card on Today. */
@Composable
internal fun waterLine(w: WaterBefore): String =
    stringResource(if (w.checkFirst) R.string.before_check else R.string.before_water, w.status.plant.name, Texts.roundDose(w.doseMl))

/** A line's other answer, shown before its main action. */
internal class SecondAction(val text: String, val label: String, val onClick: () -> Unit)

/**
 * One thing to do. Not done: its sentence and an [action] button, after the [second] one if any. Done: the sentence
 * muted, a check and the past [state], and the whole row unticks. TalkBack reads the line with "Done" or "Not done
 * yet". Large text, and two actions at any size, put the actions under the sentence, starting where it starts and
 * wrapping if they do not fit side by side, so the sentence keeps the width. [onOpen] makes the sentence open the
 * line's page while not done.
 */
@Composable
internal fun TickLine(
    text: String,
    ticked: Boolean,
    action: String,
    actionLabel: String,
    state: String,
    onTick: () -> Unit,
    onUntick: () -> Unit,
    onOpen: (() -> Unit)? = null,
    second: SecondAction? = null,
) {
    val stacked = LocalDensity.current.fontScale > 1.5f || second != null && !ticked
    val doneWord = stringResource(R.string.before_done)
    val toDo = stringResource(R.string.before_to_do)
    val untick = stringResource(R.string.before_untick)
    val openLabel = stringResource(R.string.help_open)
    val row = if (ticked) {
        Modifier.clickable(onClickLabel = untick, role = Role.Button, onClick = onUntick).semantics { stateDescription = doneWord }
    } else {
        Modifier
    }
    val sentence: @Composable (Modifier) -> Unit = { m ->
        val extra = when {
            ticked -> Modifier
            onOpen != null -> Modifier.heightIn(min = Spacing.minTouchTarget).clickable(onClickLabel = openLabel, role = Role.Button, onClick = onOpen)
                .semantics { stateDescription = toDo }
            else -> Modifier.semantics { stateDescription = toDo }
        }
        Text(text, m.then(extra).wrapContentHeight(), style = Type.body, color = if (ticked) Overgrown.colors.muted else Overgrown.colors.ink)
    }
    val end: @Composable () -> Unit = {
        if (ticked) {
            // The button's own inset, so done and to-do lines end on one edge. The row already says it is done.
            Row(
                Modifier.heightIn(min = Spacing.minTouchTarget).padding(ButtonDefaults.TextButtonContentPadding).clearAndSetSemantics {},
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Spacing.grid),
            ) {
                CheckMark(Overgrown.colors.muted)
                Text(state, style = Type.label, color = Overgrown.colors.muted)
            }
        } else {
            FlowRow {
                second?.let { b ->
                    TextButton(onClick = b.onClick, modifier = Modifier.heightIn(min = Spacing.minTouchTarget).semantics { contentDescription = b.label }) {
                        Text(b.text, style = Type.label, color = Overgrown.colors.ink)
                    }
                }
                TextButton(onClick = onTick, modifier = Modifier.heightIn(min = Spacing.minTouchTarget).semantics { contentDescription = actionLabel }) {
                    Text(action, style = Type.label, color = Overgrown.colors.ink)
                }
            }
        }
    }
    if (stacked) {
        // Moved back by the button's inset, so the action's word starts in line with the sentence.
        val inset = ButtonDefaults.TextButtonContentPadding.calculateStartPadding(LocalLayoutDirection.current)
        Column(row.fillMaxWidth()) {
            sentence(Modifier.fillMaxWidth())
            Box(Modifier.offset(x = -inset)) { end() }
        }
    } else {
        Row(row, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.grid * 2)) {
            sentence(Modifier.weight(1f))
            end()
        }
    }
}

/** A drawn check the size of the label beside it, so a done line differs from a to-do line by shape, not colour alone. */
@Composable
private fun CheckMark(color: Color) {
    Canvas(Modifier.size(with(LocalDensity.current) { Type.label.fontSize.toDp() })) {
        val w = size.width
        val path = Path().apply {
            moveTo(w * 0.15f, w * 0.55f)
            lineTo(w * 0.4f, w * 0.78f)
            lineTo(w * 0.85f, w * 0.25f)
        }
        drawPath(path, color, style = Stroke(width = w * 0.12f, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}
