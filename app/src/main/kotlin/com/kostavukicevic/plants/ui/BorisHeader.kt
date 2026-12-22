// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.ui

import android.content.Context
import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.kostavukicevic.plants.LocalBoris
import com.kostavukicevic.plants.R
import com.kostavukicevic.plants.Texts
import com.kostavukicevic.plants.data.AlertEvent
import com.kostavukicevic.plants.data.AlertKind
import com.kostavukicevic.plants.data.PlantEntity
import com.kostavukicevic.plants.data.PlantStatus
import com.kostavukicevic.plants.engine.Action
import com.kostavukicevic.plants.engine.AlertType
import com.kostavukicevic.plants.ui.theme.Overgrown
import com.kostavukicevic.plants.ui.theme.Spacing
import com.kostavukicevic.plants.ui.theme.StateBlock
import com.kostavukicevic.plants.ui.theme.Type
import com.kostavukicevic.plants.voicedPlural
import com.kostavukicevic.plants.voicedResource
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.plus

/** The days the header and its sheet cover: today and the six after it. */
internal const val WEEK_DAYS = 7

/** Boris's mark in the header when nothing is asked, away mode too (D131: the owner's pick from captures). */
internal val HEADER_MARK = 96.dp

/** [AppMark]'s footprint in the plain voice (D114: 44-48 dp); the Boris sizes do not apply to it. */
internal val APP_MARK = 44.dp

/** The week's last day. */
private fun weekEnd(today: LocalDate) = today.plus(DatePeriod(days = WEEK_DAYS - 1))

/** One prompt the coming week holds: [plant] is asked to [action] on [date]. */
internal data class WeekItem(val date: LocalDate, val plant: PlantEntity, val action: Action)

/**
 * Each plant's next prompt within [WEEK_DAYS] days from [today], in day order: today's "Do now" action, else the
 * first day the engine expects to prompt. Only the first is known, so a plant is listed once. The [waiting] plants,
 * due while a trip pauses today (D147), are listed on [back], the return day, also past the week, so the week never
 * looks empty while a plant waits.
 */
internal fun weekItems(list: List<PlantStatus>, today: LocalDate, waiting: Set<Long> = emptySet(), back: LocalDate = today): List<WeekItem> {
    val last = weekEnd(today)
    return list.mapNotNull { s ->
        when {
            s.plant.id in waiting -> WeekItem(back, s.plant, s.today)
            s.today.isDoNow -> WeekItem(today, s.plant, s.today)
            else -> s.nextPrompt?.takeIf { (d, _) -> d > today && d <= last }?.let { (d, a) -> WeekItem(d, s.plant, a) }
        }
    }.sortedWith(compareBy({ it.date }, { it.plant.name }))
}

/** The weather events of [events] that touch the week from [today]. */
internal fun weekEvents(events: List<AlertEvent>, today: LocalDate): List<AlertEvent> {
    val last = weekEnd(today)
    return events.filter { it.end >= today && it.start <= last }
}

/**
 * At the top of home: a quiet row with the mark and one line on the week, in the chosen voice. A tap opens the
 * "This week" sheet. No card, no fill: it sits on the ground like the page title. [onPlant] opens a plant from the
 * sheet; [waiting] and [back] as in [weekItems]. [mark] is the Boris front pose (v3 art, replaced by v4 under the same file name) in the Boris voice and
 * [AppMark] in the plain voice, at [HEADER_MARK] and [APP_MARK]; home passes the day's pose instead ([BorisDayMark], D149).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BorisHeader(
    list: List<PlantStatus>,
    events: List<AlertEvent>,
    today: LocalDate,
    onPlant: (Long) -> Unit,
    waiting: Set<Long> = emptySet(),
    back: LocalDate = today,
    mark: @Composable () -> Unit = { if (LocalBoris.current) BorisMotionPose(R.drawable.boris_front, Modifier.fillMaxSize().testTag(BORIS_MARK_TAG)) else AppMark() },
) {
    val c = LocalContext.current
    var open by rememberSaveable { mutableStateOf(false) }
    val items = weekItems(list, today, waiting, back)
    val dueToday = items.count { it.date == today }
    val line = when {
        dueToday > 0 -> voicedPlural(R.plurals.week_summary_today, dueToday, dueToday)
        items.isNotEmpty() -> voicedResource(R.string.week_summary_next, Texts.day(c, items.first().date, today))
        else -> voicedResource(R.string.week_summary_none)
    }
    // Clickable before wrapContentHeight, so the whole row of at least 48 dp is the tap target.
    val tap = Modifier.fillMaxWidth().heightIn(min = Spacing.minTouchTarget)
        .clickable(onClickLabel = stringResource(R.string.week_open), role = Role.Button) { open = true }
        .wrapContentHeight()
    // As over the top card: beside Boris at a large font the line is a word or two wide, so it goes under him.
    if (LocalBoris.current && LocalDensity.current.fontScale >= STACK_FONT_SCALE) {
        Column(tap, verticalArrangement = Arrangement.spacedBy(Spacing.grid * 2)) {
            Box(Modifier.size(HEADER_MARK)) { mark() }
            Text(line, style = Type.body, color = Overgrown.colors.ink)
        }
    } else {
        Row(tap, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.grid * 3)) {
            Box(Modifier.size(if (LocalBoris.current) HEADER_MARK else APP_MARK)) { mark() }
            // No line limit: at a large font the line wraps and the row grows, so it is never cut.
            Text(line, Modifier.weight(1f), style = Type.body, color = Overgrown.colors.ink)
        }
    }
    if (!open) return
    val sheet = rememberBottomSheetState(initialValue = SheetValue.Hidden, enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded))
    ModalBottomSheet(onDismissRequest = { open = false }, sheetState = sheet, containerColor = Overgrown.colors.ground) {
        WeekSheetContent(items, weekEvents(events, today), today, onPlant = { open = false; onPlant(it) })
    }
}

/** Test tags of the two header marks. */
internal const val BORIS_MARK_TAG = "boris-mark"
internal const val APP_MARK_TAG = "app-mark"

/** A Boris pose, decorative: the text beside it says everything. */
@Composable
internal fun BorisPose(@DrawableRes id: Int, modifier: Modifier = Modifier) {
    Image(painterResource(id), contentDescription = null, modifier)
}

/**
 * The plain-voice mark: a drop over a leaf on moss, drawn round. Not the launcher icon, which is Boris (D175).
 * Decorative, as the line beside it says everything.
 */
@Composable
internal fun AppMark() {
    Box(Modifier.fillMaxSize().testTag(APP_MARK_TAG).clip(CircleShape).background(StateBlock.Moss.fill)) {
        Image(painterResource(R.drawable.mark_plain), contentDescription = null, Modifier.fillMaxSize())
    }
}

/**
 * The "This week" sheet: day by day, each plant's prompt and each weather event. Plain in both voices: these are the
 * app's plans, and the plain line is already exact. Later days are forecast and say so at the end.
 */
@Composable
internal fun WeekSheetContent(items: List<WeekItem>, events: List<AlertEvent>, today: LocalDate, onPlant: (Long) -> Unit) {
    val c = LocalContext.current
    val ink = Overgrown.colors.ink
    // An event is listed on the first day of the week it touches.
    val eventsByDay = events.groupBy { maxOf(it.start, today) }
    val days = (items.map { it.date } + eventsByDay.keys).distinct().sorted()
    // Scrolls: a full week of plants, or large text, can be taller than the screen.
    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
            .padding(start = Spacing.screen, end = Spacing.screen, bottom = Spacing.screen),
        verticalArrangement = Arrangement.spacedBy(Spacing.grid * 2),
    ) {
        Text(stringResource(R.string.week_title), Modifier.semantics { heading() }, style = Type.cardTitle, color = ink)
        if (days.isEmpty()) Text(stringResource(R.string.week_nothing), style = Type.body, color = ink)
        for (d in days) {
            // The heading sits on its own day's rows, nearer than they sit to each other, so it reads with its day (D119).
            Column {
                WeekHeading(if (d == today) stringResource(R.string.today_title) else Texts.day(c, d, today))
                // A text row has no 48 dp touch height like a plant row, so it needs its own air under the heading.
                Column(Modifier.padding(top = Spacing.grid), verticalArrangement = Arrangement.spacedBy(Spacing.grid * 2)) {
                    // The same 48 dp row as a plant's, so a text alert has the same air under the heading.
                    for (e in eventsByDay[d].orEmpty()) Text(weekEventLine(c, e, today), Modifier.fillMaxWidth().heightIn(min = Spacing.minTouchTarget).wrapContentHeight(), style = Type.body, color = ink)
                    for (item in items.filter { it.date == d }) {
                        Text(
                            stringResource(weekLine(item.action), item.plant.name),
                            // Clickable before wrapContentHeight, so the whole 48 dp row opens the plant.
                            Modifier.fillMaxWidth().heightIn(min = Spacing.minTouchTarget)
                                .clickable(onClickLabel = stringResource(R.string.week_open_plant), role = Role.Button) { onPlant(item.plant.id) }
                                .wrapContentHeight(),
                            style = Type.body,
                            color = ink,
                        )
                    }
                }
            }
        }
        if (days.isNotEmpty()) Text(stringResource(R.string.week_forecast_note), style = Type.secondary, color = Overgrown.colors.muted)
    }
}

/** A weather event in the sheet, on one line with its plants: "Frost Wed–Thu: Boris and Fern". */
internal fun weekEventLine(c: Context, e: AlertEvent, today: LocalDate): String {
    val plants = Texts.eventPlants(c, e)
    fun line(id: Int) = c.getString(id, Texts.eventDays(c, e, today, enDash = true), plants)
    return when (e.kind) {
        AlertKind.COLD -> line(
            when (e.severity) {
                AlertType.COLD -> R.string.week_event_cold_nights
                AlertType.ROOT_FREEZE_STRONG -> R.string.week_event_cold_strong
                else -> R.string.week_event_cold
            },
        )
        AlertKind.HEAT -> line(R.string.week_event_heat)
        AlertKind.HEAVY_RAIN -> line(R.string.week_event_heavy_rain)
        AlertKind.WIND -> line(R.string.week_event_wind)
        // Its wet days are past, so it has no days to name.
        AlertKind.WATERLOGGING -> c.getString(R.string.week_event_waterlogging, plants)
    }
}

/** A prompt in the sheet, by kind: "Basil: water", "Fern: check the soil". [weekItems] holds only these three. */
private fun weekLine(a: Action): Int = when (a) {
    is Action.WaterNow -> R.string.week_line_water
    is Action.CheckSoil -> R.string.week_line_soil
    Action.RepotOrWaterDaily -> R.string.week_line_repot
    is Action.Hold, Action.None -> error("not a prompt: $a")
}
