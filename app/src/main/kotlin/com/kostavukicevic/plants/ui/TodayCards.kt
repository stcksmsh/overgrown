// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import com.kostavukicevic.plants.R
import com.kostavukicevic.plants.Texts
import com.kostavukicevic.plants.data.AlertEvent
import com.kostavukicevic.plants.data.AlertKind
import com.kostavukicevic.plants.data.Garden
import com.kostavukicevic.plants.data.PlantEntity
import com.kostavukicevic.plants.data.PlantStatus
import com.kostavukicevic.plants.data.alertEvents
import com.kostavukicevic.plants.engine.Action
import com.kostavukicevic.plants.engine.Moisture
import com.kostavukicevic.plants.ui.theme.LightColors
import com.kostavukicevic.plants.ui.theme.Overgrown
import com.kostavukicevic.plants.ui.theme.PotGauge
import com.kostavukicevic.plants.ui.theme.PotGaugeSize
import com.kostavukicevic.plants.ui.theme.Radius
import com.kostavukicevic.plants.ui.theme.Spacing
import com.kostavukicevic.plants.ui.theme.StateBlock
import com.kostavukicevic.plants.ui.theme.Type
import com.kostavukicevic.plants.ui.theme.waterLeftPercent
import com.kostavukicevic.plants.voicedResource
import kotlinx.datetime.LocalDate
import kotlin.math.roundToInt
import kotlin.math.sign

/** An action that asks the person for something today: a "Do now" card. Holds wait, so they are not. */
internal val Action.isDoNow get() = this is Action.WaterNow || this is Action.CheckSoil || this == Action.RepotOrWaterDaily

/** Today's plants in the order they are shown, below the alert cards: "Do now", then "All fine". */
internal class TodayGroups(list: List<PlantStatus>) {
    val doNow = list.filter { it.today.isDoNow }
    val fine = list.filterNot { it.today.isDoNow }
}

/** Water left, 0 to 1, as the plant screen reads it from the engine's state. */
private val PlantStatus.waterLeft get() = 1 - state.depletion

/**
 * "Watered" on Today and on "Before you go", with the answer to [ranOutAnswers]. Only a pot with drainage holes is
 * asked; one without cannot run out, so it records false.
 */
internal suspend fun waterFromToday(garden: Garden, plant: PlantEntity, ranOutOfBottom: Boolean) = garden.watered(plant.id, ranOutOfBottom = ranOutOfBottom)

/**
 * The answers to "Did water run out of the bottom?", each with what it records. "A little" records true: any water
 * at the bottom means the whole pot was wetted through to the holes, which is what a run-through watering tells the
 * engine. A top-up that wets only the top is "No".
 */
internal val ranOutAnswers = listOf(R.string.ran_out_yes to true, R.string.ran_out_little to true, R.string.no to false)

/**
 * The Today screen below its top bar. With no plants, one sentence and one button and nothing else. Otherwise
 * one alert card per visible [events] entry, "Do now" cards and "All fine" tiles, then [weather], which the caller
 * leaves empty where no weather applies. [events] defaults to every event in [list], with no Done or Dismiss applied.
 */
@Composable
internal fun TodayContent(
    list: List<PlantStatus>,
    today: LocalDate,
    onPlant: (Long) -> Unit,
    onAdd: () -> Unit,
    onWatered: (PlantStatus, ranOutOfBottom: Boolean) -> Unit,
    onAnswer: (PlantStatus, Moisture) -> Unit,
    events: List<AlertEvent> = alertEvents(list, today),
    /** An outdoor plant that was brought inside is back out. */
    onTakenOut: (PlantStatus) -> Unit = {},
    onDone: (AlertEvent) -> Unit = {},
    onDismiss: (AlertEvent) -> Unit = {},
    /** A cold card was tapped: open its "What to do" page. */
    onOpen: (AlertEvent) -> Unit = {},
    /** The bring-in and take-out cards (D110), under the alert cards. */
    prompts: @Composable () -> Unit = {},
    weather: @Composable () -> Unit,
) {
    if (list.isEmpty()) {
        EmptyToday(onAdd)
        return
    }
    val c = LocalContext.current
    val groups = TodayGroups(list)
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.cardGap)) {
        for (e in events) AlertCard(e, today, onDone = { onDone(e) }, onDismiss = { onDismiss(e) }, onOpen = { onOpen(e) })
        prompts()
        if (groups.doNow.isEmpty()) {
            Text(
                if (events.isEmpty()) voicedResource(R.string.today_all_fine)
                else "${voicedResource(R.string.today_nothing_to_water)} ${Texts.eventSummary(c, events, today)}",
                style = Type.body,
                color = Overgrown.colors.ink,
            )
        }
        for (s in groups.doNow) ActionCard(s, onOpen = { onPlant(s.plant.id) }, onWatered = { onWatered(s, it) }, onAnswer = { onAnswer(s, it) }, onTakenOut = { onTakenOut(s) })
        for (row in groups.fine.chunked(2)) {
            // Tiles in a row share the taller one's height.
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(Spacing.cardGap)) {
                for (s in row) RestingTile(s, today, Modifier.weight(1f).fillMaxHeight(), onOpen = { onPlant(s.plant.id) }, onTakenOut = { onTakenOut(s) })
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
        }
        weather()
    }
}

@Composable
internal fun EmptyToday(onAdd: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.grid * 4)) {
        Text(voicedResource(R.string.today_empty), style = Type.body, color = Overgrown.colors.ink)
        Button(
            onClick = onAdd,
            modifier = Modifier.fillMaxWidth().heightIn(min = Spacing.buttonHeight),
            shape = RoundedCornerShape(Radius.button),
            colors = ButtonDefaults.buttonColors(containerColor = Overgrown.colors.ink, contentColor = Overgrown.colors.onInk),
        ) { Text(stringResource(R.string.today_add_first), style = Type.label) }
    }
}

/**
 * One brick card per weather event, naming every plant it affects. Done says the plants are protected; Dismiss
 * hides it for today (D35). The card names several plants, so it opens none of them; it opens its event's
 * "What to do" page instead.
 */
@Composable
internal fun AlertCard(e: AlertEvent, today: LocalDate, onDone: () -> Unit, onDismiss: () -> Unit, onOpen: () -> Unit = {}) {
    val c = LocalContext.current
    val block = StateBlock.Brick
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.card)).background(block.fill)
            .clickable(onClickLabel = stringResource(R.string.help_open), role = Role.Button, onClick = onOpen).padding(Spacing.cardPadding),
        verticalArrangement = Arrangement.spacedBy(Spacing.grid * 3),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.grid * 3)) {
            // Decorative: the sentence says what the alert is.
            Icon(painterResource(e.kind.icon), contentDescription = null, Modifier.padding(top = Spacing.grid / 2).size(Spacing.grid * 7), tint = block.text)
            Text(Texts.eventCard(c, e, today), Modifier.weight(1f), style = Type.label, color = block.text)
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.grid * 2)) {
            OnBlockButton(stringResource(R.string.alert_done), onDone)
            TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = Spacing.minTouchTarget)) {
                Text(stringResource(R.string.alert_dismiss), style = Type.label, color = block.text)
            }
        }
    }
}

/** The icon for an alert card, one per kind of weather. */
private val AlertKind.icon get() = when (this) {
    AlertKind.COLD -> R.drawable.ic_alert_cold
    AlertKind.HEAT -> R.drawable.ic_alert_heat
    AlertKind.HEAVY_RAIN, AlertKind.WATERLOGGING -> R.drawable.ic_alert_rain
    AlertKind.WIND -> R.drawable.ic_alert_wind
}

/** A "Do now" card: sky when the plant needs water, marigold when the app has a question. */
@Composable
internal fun ActionCard(s: PlantStatus, onOpen: () -> Unit, onWatered: (ranOutOfBottom: Boolean) -> Unit, onAnswer: (Moisture) -> Unit, onTakenOut: () -> Unit = {}) {
    val c = LocalContext.current
    // Watered was tapped on a pot with holes: the card asks whether water ran out before anything is recorded.
    var asking by remember(s.plant.id) { mutableStateOf(false) }
    val action = s.today
    val block = if (action is Action.WaterNow) StateBlock.Sky else StateBlock.Marigold
    Column(
        Modifier.fillMaxWidth().sharedPlant("card", "plant:${s.plant.id}").clip(RoundedCornerShape(Radius.card)).background(block.fill)
            .clickable(onClick = onOpen).padding(Spacing.cardPaddingLarge),
        verticalArrangement = Arrangement.spacedBy(Spacing.grid * 3),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.grid * 3)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Spacing.grid / 2)) {
                Text(s.plant.name, Modifier.sharedPlant("name", "plant:${s.plant.id}"), style = Type.title, color = block.text, autoSize = WholeWords(Type.title.fontSize))
                val body = when (action) {
                    is Action.WaterNow -> stringResource(R.string.today_water_dose, Texts.roundDose(action.doseMl))
                    is Action.CheckSoil -> stringResource(R.string.today_soil_question)
                    else -> Texts.action(c, action)
                }
                Text(body, style = Type.body, color = block.text)
                if (action is Action.CheckSoil) Texts.soilQuestion(s).hint?.let { Text(stringResource(it), style = Type.secondary, color = block.text) }
                for (r in s.reminders) Text(Texts.reminder(c, r), style = Type.secondary, color = block.text)
                s.inside?.let { Text(stringResource(R.string.inside_at, it.name), style = Type.secondary, color = block.text) }
            }
            PlantIcon(s.plant, block.text, Spacing.grid * 16)
        }
        when (action) {
            is Action.WaterNow -> BesideOrUnder(under = Spacing.grid * 3, main = {
                Row(Modifier.padding(end = Spacing.grid * 3), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.grid * 3)) {
                    PotGauge(s.waterLeft.toFloat(), PotGaugeSize.Medium, block = block)
                    Text(
                        stringResource(R.string.today_level, Texts.waterLevel(c, s.waterLeft), waterLeftPercent(s.waterLeft.toFloat())),
                        Modifier.weight(1f),
                        style = Type.secondary,
                        color = block.text,
                    )
                }
            }) {
                // Primary on a state block: the block's own ink, the same in both themes like the block itself.
                Button(
                    onClick = { if (s.plant.drainageHoles) asking = true else onWatered(false) },
                    modifier = Modifier.heightIn(min = Spacing.buttonHeight),
                    shape = RoundedCornerShape(Radius.button),
                    colors = ButtonDefaults.buttonColors(containerColor = block.text, contentColor = LightColors.onInk),
                ) { Text(stringResource(R.string.plant_watered), style = Type.label) }
            }
            is Action.CheckSoil -> {
                AnswerRows {
                    // The answers run to four words and may wrap at a large font, so their lines are centred.
                    for ((label, moisture) in Texts.todaySoilAnswers(s)) OnBlockButton(stringResource(label), { onAnswer(moisture) }, textAlign = TextAlign.Center)
                }
                WhyButton(stringResource(R.string.why_soil_spoken, s.plant.name), block.text, flushStart = true) { SoilWhy(action.reason) }
            }
            else -> Unit
        }
        if (asking && action is Action.WaterNow) {
            Text(stringResource(R.string.plant_watered_question), style = Type.body, color = block.text)
            AnswerRows {
                for ((label, ran) in ranOutAnswers) OnBlockButton(stringResource(label), { asking = false; onWatered(ran) }, textAlign = TextAlign.Center)
            }
            TextButton(onClick = { asking = false }, modifier = Modifier.heightIn(min = Spacing.minTouchTarget)) {
                Text(stringResource(R.string.cancel), style = Type.label, color = block.text)
            }
        }
        if (s.inside != null) OnBlockButton(stringResource(R.string.inside_taken_out), onTakenOut)
    }
}

/** An "All fine" tile: always surface, half width. */
@Composable
internal fun RestingTile(s: PlantStatus, today: LocalDate, modifier: Modifier = Modifier, onTakenOut: () -> Unit = {}, onOpen: () -> Unit) {
    val c = LocalContext.current
    val res = LocalResources.current
    val colors = Overgrown.colors
    val line = when {
        s.reminders.isNotEmpty() -> s.reminders.map { Texts.reminder(c, it) }.reduce { a, b -> res.getString(R.string.two_sentences, a, b) }
        s.today is Action.Hold -> Texts.action(c, s.today)
        else -> s.nextPrompt?.let { voicedResource(R.string.tile_fine_check, Texts.day(c, it.first, today)) } ?: voicedResource(R.string.tile_fine)
    }
    Column(
        modifier.sharedPlant("card", "plant:${s.plant.id}").clip(RoundedCornerShape(Radius.card)).background(colors.surface)
            .clickable(onClick = onOpen).padding(Spacing.cardPadding),
        verticalArrangement = Arrangement.spacedBy(Spacing.grid * 2),
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            // A solid moss chip with a white glyph (DESIGN.md section 9.8), the same in both themes, round like a picture.
            PlantIcon(s.plant, StateBlock.Moss.text, Spacing.grid * 12, glyphSize = Spacing.grid * 8, chip = StateBlock.Moss.fill)
            PotGauge(s.waterLeft.toFloat(), PotGaugeSize.Small)
        }
        // No line limit: a long name wraps and the tile grows, so it is never cut.
        Text(s.plant.name, Modifier.sharedPlant("name", "plant:${s.plant.id}"), style = Type.cardTitle, color = colors.ink, autoSize = WholeWords(Type.cardTitle.fontSize))
        Text(line, style = Type.secondary, color = colors.ink)
        s.inside?.let {
            Text(stringResource(R.string.inside_at, it.name), style = Type.secondary, color = colors.ink)
            // A secondary button turned inside out: ground fill on the surface tile, as the surface fill is on ground.
            Button(
                onClick = onTakenOut,
                modifier = Modifier.heightIn(min = Spacing.buttonHeight),
                shape = RoundedCornerShape(Radius.button),
                colors = ButtonDefaults.buttonColors(containerColor = colors.ground, contentColor = colors.ink),
            ) { Text(stringResource(R.string.inside_taken_out), style = Type.label) }
        }
    }
}

/**
 * The soil answers, all the same height: side by side when every label fits its share on one line, otherwise one
 * under another at full width, so a long label never leaves another alone at half width.
 */
@Composable
private fun AnswerRows(content: @Composable () -> Unit) = Layout(content) { items, constraints ->
    val gap = (Spacing.grid * 2).roundToPx()
    val n = items.size.coerceAtLeast(1)
    // Unbounded, as when a parent asks for the intrinsic width: one row, each at the widest label's width.
    val width = if (constraints.hasBoundedWidth) constraints.maxWidth else (items.maxOfOrNull { it.maxIntrinsicWidth(constraints.maxHeight) } ?: 0) * n + gap * (n - 1)
    // Shares as EvenRows gives them: the rounded even share, with what rounding left over or short spread one
    // pixel each over the first items.
    val space = (width - gap * (n - 1)).coerceAtLeast(0)
    val share = (space.toFloat() / n).roundToInt()
    var rest = space - share * n
    val shares = List(n) { val one = rest.sign; rest -= one; share + one }
    val oneRow = !constraints.hasBoundedWidth || items.withIndex().all { (i, it) -> it.maxIntrinsicWidth(constraints.maxHeight) <= shares[i] }
    val widths = if (oneRow) shares else List(n) { width }
    val h = items.withIndex().maxOfOrNull { (i, it) -> it.minIntrinsicHeight(widths[i]) } ?: 0
    val placed = items.mapIndexed { i, it -> it.measure(Constraints.fixed(widths[i], h)) }
    val height = if (oneRow) h else h * placed.size + gap * (placed.size - 1).coerceAtLeast(0)
    layout(width, height) {
        var x = 0
        placed.forEachIndexed { i, p ->
            if (oneRow) { p.placeRelative(x, 0); x += p.width + gap } else p.placeRelative(0, i * (h + gap))
        }
    }
}
