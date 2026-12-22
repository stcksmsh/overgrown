// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.ui

import android.content.Context
import android.content.res.Resources
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kostavukicevic.plants.R
import com.kostavukicevic.plants.Texts
import com.kostavukicevic.plants.data.EventEntity
import com.kostavukicevic.plants.data.OutlookDay
import com.kostavukicevic.plants.data.PlaceEntity
import com.kostavukicevic.plants.data.PlantEntity
import com.kostavukicevic.plants.engine.Alert
import com.kostavukicevic.plants.engine.AlertType
import com.kostavukicevic.plants.engine.Moisture
import com.kostavukicevic.plants.engine.WaterStrategy
import com.kostavukicevic.plants.ui.theme.Overgrown
import com.kostavukicevic.plants.ui.theme.PotGauge
import com.kostavukicevic.plants.ui.theme.PotGaugeSize
import com.kostavukicevic.plants.ui.theme.Radius
import com.kostavukicevic.plants.ui.theme.Spacing
import com.kostavukicevic.plants.ui.theme.StateBlock
import com.kostavukicevic.plants.ui.theme.Type
import com.kostavukicevic.plants.ui.theme.waterLeftPercent
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.isoDayNumber
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import kotlin.math.cos
import kotlin.math.sin

/** The answers offered on the plant screen: the Today three plus Bone dry (owner decision P1). */
val PLANT_ANSWERS = listOf(Moisture.TOO_WET, Moisture.OK, Moisture.DRY, Moisture.BONE_DRY)

/** Learning shows this many dots; the card's text says "about", since the engine has no fixed count. */
private const val LEARNING_DOTS = 8

private const val STRIP_BAR_DP = 56
private const val STRIP_MARK_DP = 14

/** The words for an answer, in the words of the plant's [strategy] (Texts.soilWords). */
fun answerLabel(c: Context, m: Moisture, strategy: WaterStrategy): String = c.getString(Texts.soilWords(strategy, m))

/** [places] names the indoor place a plant was brought into; one since deleted is left unnamed. */
fun historyLine(c: Context, e: EventEntity, strategy: WaterStrategy, places: List<PlaceEntity> = emptyList()): String {
    val d = Texts.date(c, LocalDate.parse(e.date))
    return when (e.type) {
        "WATERED" -> c.getString(if (e.ranOutOfBottom == true) R.string.history_watered_ran_out else R.string.history_watered, d)
        "CHECK_IN" -> c.getString(R.string.plant_history_check_in, d, e.moisture?.let { answerLabel(c, Moisture.valueOf(it), strategy) } ?: "")
        "MOVED" -> c.getString(R.string.history_moved, d)
        "REPOTTED" -> c.getString(R.string.history_repotted, d)
        "FED" -> c.getString(R.string.history_fed, d)
        "BROUGHT_IN" -> places.firstOrNull { it.id == e.placeId }?.let { c.getString(R.string.history_brought_inside, d, it.name) }
            ?: c.getString(R.string.history_brought_inside_gone, d)
        "TAKEN_OUT" -> c.getString(R.string.history_taken_out, d)
        "SNOOZED" -> c.getString(R.string.history_snoozed, d)
        "SIZED" -> c.getString(R.string.history_sized, d, e.widthCm?.let(::plain).orEmpty())
        // No such type is stored; if one ever is, its day is all that is known.
        else -> d
    }
}

/** The Monday of [d]'s week. */
fun weekStart(d: LocalDate): LocalDate = d.minus(DatePeriod(days = d.dayOfWeek.isoDayNumber - 1))

/** Groups items, already newest first, by the Monday of their week, keeping that order. */
fun <T> byWeek(items: List<T>, date: (T) -> LocalDate): List<Pair<LocalDate, List<T>>> =
    items.groupBy { weekStart(date(it)) }.toList()

fun weekHeading(c: Context, monday: LocalDate, today: LocalDate): String {
    val thisWeek = weekStart(today)
    return when (monday) {
        thisWeek -> c.getString(R.string.plant_week_this)
        thisWeek.minus(DatePeriod(days = 7)) -> c.getString(R.string.plant_week_last)
        else -> c.getString(R.string.plant_week_of, Texts.date(c, monday))
    }
}

private fun dayName(res: Resources, d: LocalDate) = Texts.dateNames(res).weekdayShort(d)

@Composable
fun SurfaceCard(content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.card)).background(Overgrown.colors.surface).padding(Spacing.cardPadding),
        verticalArrangement = Arrangement.spacedBy(Spacing.cardGap),
        content = content,
    )
}

/**
 * A list inside a card that scrolls within [Spacing.listCap] once it is longer, so it no longer pushes the rest of the
 * page down; a shorter one takes only its own height. Spaced like the card around it.
 */
@Composable
internal fun CappedList(tag: String, content: @Composable ColumnScope.() -> Unit) {
    val scroll = rememberScrollState()
    Column(
        // A list that fits is no scroll container of its own, so TalkBack does not call it scrollable and the page's
        // scroll reaches its rows.
        Modifier.fillMaxWidth().heightIn(max = Spacing.listCap).testTag(tag).verticalScroll(scroll, enabled = scroll.maxValue > 0),
        verticalArrangement = Arrangement.spacedBy(Spacing.cardGap),
        content = content,
    )
}

internal const val HISTORY_LIST_TAG = "history_list"
internal const val WEIGHING_LIST_TAG = "weighing_list"

@Composable
fun PrimaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val c = Overgrown.colors
    Button(
        onClick = onClick,
        modifier = modifier.heightIn(min = Spacing.buttonHeight),
        shape = RoundedCornerShape(Radius.button),
        colors = ButtonDefaults.buttonColors(containerColor = c.ink, contentColor = c.onInk),
    ) { Text(text, style = Type.label) }
}

/** Surface fill on ground; no outline. */
@Composable
fun SecondaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, textAlign: TextAlign = TextAlign.Unspecified) {
    val c = Overgrown.colors
    Button(
        onClick = onClick,
        modifier = modifier.heightIn(min = Spacing.buttonHeight),
        shape = RoundedCornerShape(Radius.button),
        colors = ButtonDefaults.buttonColors(containerColor = c.surface, contentColor = c.ink),
        contentPadding = PaddingValues(horizontal = Spacing.grid * 2, vertical = Spacing.grid * 2),
    ) { Text(text, style = Type.label, textAlign = textAlign) }
}

/** The full moss card at the top: back and edit, name, type and place, glyph, and the 84 dp gauge. */
@Composable
fun NameBlock(
    plant: PlantEntity,
    typeAndPlace: String,
    waterLeft: Float,
    onBack: () -> Unit,
    onEdit: () -> Unit,
    onPicture: (() -> Unit)? = null,
) {
    val block = StateBlock.Moss
    val key = "plant:${plant.id}"
    val name = plant.name
    Column(
        Modifier.fillMaxWidth().sharedPlant("card", key).clip(RoundedCornerShape(Radius.card)).background(block.fill)
            .padding(start = Spacing.grid * 2, end = Spacing.grid * 2, top = Spacing.grid, bottom = Spacing.cardPaddingLarge),
        verticalArrangement = Arrangement.spacedBy(Spacing.grid * 2),
    ) {
        // Back and Edit on the name's edges.
        Row(Modifier.fillMaxWidth().padding(horizontal = Spacing.grid * 3), horizontalArrangement = Arrangement.SpaceBetween) {
            TextAction(stringResource(R.string.back), onBack, color = block.text)
            TextAction(stringResource(R.string.edit), onEdit, flush = Flush.End, color = block.text)
        }
        BoxWithConstraints(Modifier.padding(horizontal = Spacing.grid * 3)) {
            val autoSize = WholeWords(Type.display.fontSize)
            val glyphSize = 72.dp
            // Only a photo opens: the glyph has nothing larger to show.
            val open = onPicture?.takeIf { plant.pictureId != null }
            val openLabel = stringResource(R.string.photos_open)
            val glyph = @Composable {
                Box(if (open != null) Modifier.clickable(onClickLabel = openLabel, role = Role.Button, onClick = open) else Modifier) {
                    PlantIcon(plant, block.text, glyphSize)
                }
            }
            val texts = @Composable {
                Text(name, Modifier.sharedPlant("name", key).semantics { heading() }, color = block.text, autoSize = autoSize, style = Type.display)
                Text(typeAndPlace, style = Type.label, color = block.text)
            }
            // The glyph goes under the name only when, beside it, the name would break a word even at its smallest
            // size, as a 12-letter name does at 2.0x font scale on a narrow phone.
            val room = constraints.maxWidth - with(LocalDensity.current) { glyphSize.roundToPx() }
            val measurer = rememberTextMeasurer()
            val beside = room > 0 && !measurer.measure(name, Type.display.copy(fontSize = autoSize.smallest), constraints = Constraints(maxWidth = room)).breaksAWord()
            if (beside) {
                Row(verticalAlignment = Alignment.Bottom) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Spacing.grid)) { texts() }
                    glyph()
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(Spacing.grid)) {
                    texts()
                    glyph()
                }
            }
        }
        Row(
            Modifier.padding(horizontal = Spacing.grid * 3),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.cardPadding),
        ) {
            PotGauge(waterLeft, PotGaugeSize.Large, block = block)
            // The gauge already says "Water left: N percent" to TalkBack; the numeral would repeat it.
            Column(Modifier.clearAndSetSemantics {}) {
                Text(stringResource(R.string.plant_water_left_percent, waterLeftPercent(waterLeft)), style = Type.title, color = block.text)
                Text(stringResource(R.string.plant_water_left), style = Type.secondary, color = block.text)
            }
        }
    }
}

/** The strip's word for a frost day: the cold-name table's, so a strong root freeze reads "severe frost" as everywhere else. */
internal fun stripFrost(res: android.content.res.Resources, d: OutlookDay): String =
    if (d.strong) res.getString(Texts.coldName(AlertType.ROOT_FREEZE_STRONG), "").trim().removeSuffix(".").trim().lowercase()
    else res.getString(R.string.plant_strip_frost)

/** Runs of consecutive days in the strip's words: "Fri-Sun", "Tue". */
private fun dayRunNames(res: Resources, dates: List<LocalDate>): List<String> = Texts.dayRuns(dates).map { (first, last) ->
    if (first == last) dayName(res, first) else res.getString(R.string.today_day_range, dayName(res, first), dayName(res, last))
}

/** What each cold kind asks for, after its name. */
private val COLD_ADVICE = mapOf(
    AlertType.COLD to R.string.plant_cold_advice_cold,
    AlertType.FROST to R.string.plant_cold_advice_frost,
    AlertType.ROOT_FREEZE_CAUTION to R.string.plant_cold_advice_root_caution,
    AlertType.ROOT_FREEZE_STRONG to R.string.plant_cold_advice_root_strong,
)

/**
 * The plant screen's alert lines. Each cold kind is one line naming all its nights as the day strip does, under the
 * kind's one name (D124): "Frost Fri and Mon. Move the pot against a wall or insulate it." Other alerts keep a line each.
 */
internal fun alertLines(c: Context, alerts: List<Alert>): List<String> {
    val res = c.resources
    val shown = mutableSetOf<AlertType>()
    return alerts.mapNotNull { a ->
        val advice = COLD_ADVICE[a.type] ?: return@mapNotNull Texts.alert(c, a)
        if (!shown.add(a.type)) return@mapNotNull null
        val runs = dayRunNames(res, alerts.filter { it.type == a.type }.map { it.date })
        // Two read "Fri and Mon"; more take the strip's list, "Fri, Mon, Wed".
        val days = if (runs.size == 2) res.getString(R.string.event_names_last, runs[0], runs[1]) else runs.reduce { acc, run -> res.getString(R.string.today_day_list, acc, run) }
        res.getString(R.string.two_sentences, res.getString(Texts.coldName(a.type), days), res.getString(advice))
    }
}

/** Ten days of predicted water left with frost, rain and heat marks; the next day with something to do is ink and bold. */
@Composable
fun DayStrip(days: List<OutlookDay>, next: LocalDate?) {
    val res = LocalResources.current
    val colors = Overgrown.colors
    val frost = days.filter { it.frost }
    val sentences = buildList {
        add(res.getString(R.string.plant_next_days))
        for (d in days) {
            val parts = buildList {
                val pct = waterLeftPercent(d.waterLeft.toFloat())
                add(res.getQuantityString(R.plurals.plant_strip_day, pct, dayName(res, d.date), pct))
                if (d.frost) add(stripFrost(res, d))
                if (d.rain) add(res.getString(R.string.plant_strip_rain))
                if (d.heat) add(res.getString(R.string.plant_strip_heat))
                if (d.date == next) add(res.getString(R.string.plant_strip_next))
            }
            add(Texts.joined(res, parts))
        }
    }
    val description = sentences.map { res.getString(R.string.sentence, it) }.reduce { acc, s -> res.getString(R.string.two_sentences, acc, s) }
    SurfaceCard {
        Column(Modifier.clearAndSetSemantics { contentDescription = description }, verticalArrangement = Arrangement.spacedBy(Spacing.grid * 3)) {
            Row(Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.plant_next_days), style = Type.label, color = colors.ink, modifier = Modifier.weight(1f))
                if (frost.isNotEmpty()) {
                    // Runs of consecutive days, as in the alert texts: "Fri-Sun, Tue"; a gap day never sits inside a range.
                    val runs = dayRunNames(res, frost.map { it.date }).reduce { acc, run -> res.getString(R.string.today_day_list, acc, run) }
                    Text(
                        stringResource(R.string.plant_frost_days, runs),
                        style = Type.label,
                        color = colors.errorText,
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.Bottom) {
                for (d in days) StripColumn(d, isNext = d.date == next)
            }
        }
    }
}

@Composable
private fun RowScope.StripColumn(d: OutlookDay, isNext: Boolean) {
    val res = LocalResources.current
    val colors = Overgrown.colors
    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        WeatherMark(d, Modifier.size(STRIP_MARK_DP.dp))
        Box(Modifier.fillMaxWidth().height(STRIP_BAR_DP.dp).clip(RoundedCornerShape(Radius.bar)).background(colors.ground), contentAlignment = Alignment.BottomCenter) {
            Box(Modifier.fillMaxWidth().fillMaxHeight(d.waterLeft.toFloat().coerceIn(0f, 1f)).background(if (isNext) colors.ink else colors.gaugeFill))
        }
        // One letter in a tenth of the card: at 2.0x a wide letter such as W is shrunk to fit its column.
        Text(
            dayName(res, d.date).take(1),
            style = Type.secondary.copy(fontWeight = if (isNext) FontWeight.ExtraBold else FontWeight.Normal),
            color = if (isNext) colors.ink else colors.muted,
            softWrap = false,
            maxLines = 1,
            autoSize = TextAutoSize.StepBased(minFontSize = 8.sp, maxFontSize = Type.secondary.fontSize),
        )
    }
}

/** One mark per day: frost first, then heat, then rain. Frost is brick (the error-text role, brick in light). */
@Composable
private fun WeatherMark(d: OutlookDay, modifier: Modifier) {
    val colors = Overgrown.colors
    val frostColor = colors.errorText
    val ink = colors.ink
    Canvas(modifier) {
        val s = size.width
        val stroke = s * 0.14f
        val mid = Offset(s / 2, s / 2)
        when {
            d.frost -> for (i in 0 until 3) {
                val a = Math.toRadians(90.0 + i * 60.0)
                val dx = (cos(a) * s * 0.42).toFloat()
                val dy = (sin(a) * s * 0.42).toFloat()
                drawLine(frostColor, mid - Offset(dx, dy), mid + Offset(dx, dy), strokeWidth = stroke, cap = StrokeCap.Round)
            }
            d.heat -> {
                drawCircle(ink, radius = s * 0.22f, center = mid)
                for (i in 0 until 8) {
                    val a = Math.toRadians(i * 45.0)
                    val dir = Offset(cos(a).toFloat(), sin(a).toFloat())
                    drawLine(ink, mid + dir * (s * 0.34f), mid + dir * (s * 0.48f), strokeWidth = stroke * 0.8f, cap = StrokeCap.Round)
                }
            }
            d.rain -> {
                val drop = Path().apply {
                    moveTo(s / 2, s * 0.05f)
                    lineTo(s * 0.8f, s * 0.6f)
                    lineTo(s * 0.2f, s * 0.6f)
                    close()
                }
                drawPath(drop, ink)
                drawCircle(ink, radius = s * 0.3f, center = Offset(s / 2, s * 0.66f))
            }
        }
    }
}

/** "Still learning <name>: N of about 8 answers" with eight dots, or one line once the plant is learned. */
@Composable
fun LearningDots(name: String, answers: Int, learned: Boolean) {
    val colors = Overgrown.colors
    SurfaceCard {
        if (learned) {
            Text(stringResource(R.string.plant_knows_well, name), style = Type.body.copy(fontWeight = FontWeight.SemiBold), color = colors.ink)
            return@SurfaceCard
        }
        // "about 8" is a guide, not a limit; past it the app is still learning, and "11 of about 8" reads as a mistake.
        Text(stringResource(R.string.plant_still_learning, name, answers.coerceAtMost(LEARNING_DOTS)), style = Type.body.copy(fontWeight = FontWeight.SemiBold), color = colors.ink)
        // The text above carries the count for TalkBack.
        Row(Modifier.clearAndSetSemantics {}, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            for (i in 0 until LEARNING_DOTS) {
                Box(
                    Modifier.weight(1f).height(10.dp).clip(RoundedCornerShape(Radius.barNarrow))
                        // Ground nearly matches the surface in dark; outline is the token for marks on surface in both themes (D43).
                        .background(if (i < answers) StateBlock.Marigold.fill else colors.outline),
                )
            }
        }
    }
}

/**
 * The four answers as equal surface buttons, in the words of the plant's [strategy], laid out as Today's soil card
 * lays them: side by side when every label fits on one line, else stacked at full width, with their lines centred.
 */
@Composable
fun AnswerButtons(strategy: WaterStrategy, onAnswer: (Moisture) -> Unit) {
    val c = LocalContext.current
    AnswerRows {
        for (m in PLANT_ANSWERS) SecondaryButton(answerLabel(c, m, strategy), onClick = { onAnswer(m) }, textAlign = TextAlign.Center)
    }
}

/** A week heading in the history. */
@Composable
fun WeekHeading(text: String) {
    Text(text, style = Type.label, color = Overgrown.colors.ink, modifier = Modifier.padding(top = Spacing.grid * 2).semantics { heading() })
}

/**
 * One logged event with a quiet overflow holding Edit and Delete: a red Delete on every row would make the
 * history loud. The overflow and both items name the entry for TalkBack. A [selected] entry, the one being edited
 * elsewhere on the card, has a check mark and heavier text, and TalkBack says it is selected.
 */
@Composable
fun HistoryRow(line: String, onEdit: () -> Unit, onDelete: () -> Unit, selected: Boolean = false) {
    val colors = Overgrown.colors
    val editLabel = stringResource(R.string.edit_named, line)
    val deleteLabel = stringResource(R.string.delete_named, line)
    Row(Modifier.fillMaxWidth().heightIn(min = Spacing.minTouchTarget), verticalAlignment = Alignment.CenterVertically) {
        if (selected) {
            Check(colors.ink)
            Spacer(Modifier.width(Spacing.grid))
        }
        Text(
            line,
            // Nothing on the other rows: "not selected" on each would be noise.
            Modifier.weight(1f).then(if (selected) Modifier.semantics { this.selected = true } else Modifier),
            style = Type.secondary,
            fontWeight = if (selected) FontWeight.SemiBold else null,
            color = colors.ink,
        )
        OverflowMenu(stringResource(R.string.entry_menu_named, line)) { close ->
            DropdownMenuItem(
                text = { Text(stringResource(R.string.edit)) },
                onClick = { close(); onEdit() },
                modifier = Modifier.semantics { contentDescription = editLabel },
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.delete)) },
                onClick = { close(); onDelete() },
                modifier = Modifier.semantics { contentDescription = deleteLabel },
            )
        }
    }
}

/**
 * Changes an entry's date with Day before / Day after, and its answer (check-in) or drained flag
 * (watering). The answers are the plant screen's four, and the quick "Dry" of Today and the notifications for an entry
 * stored with it. [error] is shown under the fields; the caller refuses a future date.
 */
@Composable
fun EditEntryDialog(event: EventEntity, error: String?, onDismiss: () -> Unit, onSave: (EventEntity) -> Unit, strategy: WaterStrategy) {
    val c = LocalContext.current
    val colors = Overgrown.colors
    var date by remember(event.id) { mutableStateOf(LocalDate.parse(event.date)) }
    var moisture by remember(event.id) { mutableStateOf(event.moisture) }
    var drained by remember(event.id) { mutableStateOf(event.ranOutOfBottom ?: false) }
    val scroll = rememberScrollState()
    var saves by remember(event.id) { mutableIntStateOf(0) }
    // The error is under fields that can be taller than the dialog, and it says why Save did nothing. A second Save
    // refused for the same reason leaves the text as it was, so the taps count too.
    LaunchedEffect(error, saves) {
        if (error == null) return@LaunchedEffect
        withFrameNanos {} // The error is laid out in this frame; only then is there an end to scroll to.
        scroll.scrollTo(scroll.maxValue)
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.surface,
        title = { Text(stringResource(R.string.plant_edit_entry), Modifier.semantics { heading() }, style = Type.cardTitle, color = colors.ink) },
        text = {
            // AlertDialog cuts text taller than the screen; it does not scroll it.
            Column(Modifier.verticalScroll(scroll), verticalArrangement = Arrangement.spacedBy(Spacing.grid * 3)) {
                Text(Texts.date(c, date), style = Type.cardTitle, color = colors.ink)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.grid * 2), verticalArrangement = Arrangement.spacedBy(Spacing.grid * 2)) {
                    OutlineButton(stringResource(R.string.plant_day_before)) { date = date.minus(DatePeriod(days = 1)) }
                    OutlineButton(stringResource(R.string.plant_day_after)) { date = date.plus(DatePeriod(days = 1)) }
                }
                when (event.type) {
                    // One answer of these: each says it is a radio button and whether it is the chosen one. The chosen one
                    // also has a check mark: its moss fill is under 3:1 on the dialog's surface in dark (ContrastTest).
                    "CHECK_IN" -> FlowRow(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(Spacing.grid * 2), verticalArrangement = Arrangement.spacedBy(Spacing.grid * 2)) {
                        for (m in Moisture.entries.filter { it in PLANT_ANSWERS || it.name == event.moisture }) {
                            val label = answerLabel(c, m, strategy)
                            val chosen = Modifier.semantics { role = Role.RadioButton; selected = moisture == m.name }
                            if (moisture == m.name) {
                                Button(
                                    onClick = {},
                                    modifier = chosen.heightIn(min = Spacing.buttonHeight),
                                    shape = RoundedCornerShape(Radius.button),
                                    colors = ButtonDefaults.buttonColors(containerColor = StateBlock.Moss.fill, contentColor = StateBlock.Moss.text),
                                ) {
                                    Check(StateBlock.Moss.text)
                                    Spacer(Modifier.width(Spacing.grid))
                                    Text(label, style = Type.label)
                                }
                            } else {
                                OutlineButton(label, chosen) { moisture = m.name }
                            }
                        }
                    }
                    "WATERED" -> SwitchRow(stringResource(R.string.plant_entry_drained), drained) { drained = it }
                }
                error?.let { Text(it, style = Type.secondary, color = colors.errorText) }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                saves++
                onSave(event.copy(date = date.toString(), moisture = moisture, ranOutOfBottom = if (event.type == "WATERED") drained else event.ranOutOfBottom))
            }) { Text(stringResource(R.string.save), style = Type.label, color = colors.ink) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel), style = Type.label, color = colors.ink) } },
    )
}

/** Secondary button on surface: surface fill with an outline. */
@Composable
private fun OutlineButton(text: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val colors = Overgrown.colors
    OutlinedButton(
        onClick = onClick,
        modifier = modifier.heightIn(min = Spacing.buttonHeight),
        shape = RoundedCornerShape(Radius.button),
        border = BorderStroke(1.dp, colors.outline),
        colors = ButtonDefaults.outlinedButtonColors(containerColor = colors.surface, contentColor = colors.ink),
    ) { Text(text, style = Type.label) }
}

