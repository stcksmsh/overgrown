// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.SheetValue
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import com.kostavukicevic.plants.R
import com.kostavukicevic.plants.Texts
import com.kostavukicevic.plants.data.AwayPeriod
import com.kostavukicevic.plants.data.Planner
import com.kostavukicevic.plants.data.PlantStatus
import com.kostavukicevic.plants.ui.theme.Overgrown
import com.kostavukicevic.plants.ui.theme.Radius
import com.kostavukicevic.plants.ui.theme.Spacing
import com.kostavukicevic.plants.ui.theme.Type
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.daysUntil
import kotlinx.datetime.format
import kotlinx.datetime.minus
import kotlinx.datetime.plus

/** How many return days the sheet offers at first; "Longer…" offers the rest up to [AWAY_MAX_DAYS] (D137). */
private const val AWAY_FIRST_DAYS = 14

/** The longest trip, in days (D137). */
internal const val AWAY_MAX_DAYS = 28

/** The latest leave day, in days from today (D137). */
internal const val AWAY_LATEST_LEAVE = 14

/** A return chip's label: "Fri" within a week of [today], where each weekday comes once, then "Mon 14 Dec". */
internal fun returnChipLabel(n: Texts.DateNames, d: LocalDate, today: LocalDate): String =
    d.format(if (today.daysUntil(d) <= 7) n.weekdayFormat else n.nightFormat)

/** A return day in a sentence: "Monday" within six days of [today], else "Mon 14 Dec". */
internal fun returnDay(n: Texts.DateNames, d: LocalDate, today: LocalDate): String =
    d.format(if (today.daysUntil(d) in 0..6) n.weekdayFullFormat else n.nightFormat)

/**
 * Near the top of Today (under the header) while a trip is stored: before it starts, when it runs and "Cancel trip";
 * while away, when it ends and "I'm back". [onEnd] ends it now.
 */
@Composable
internal fun AwayBanner(trip: AwayPeriod, today: LocalDate, onEnd: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().background(Overgrown.colors.surface, RoundedCornerShape(Radius.card))
            .padding(start = Spacing.cardPadding, end = Spacing.grid * 2),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val names = Texts.dateNames(LocalResources.current)
        val upcoming = trip.leave > today
        val text = if (upcoming) {
            stringResource(R.string.away_upcoming, returnDay(names, trip.leave, today), returnDay(names, trip.back, today))
        } else {
            stringResource(R.string.away_until, returnDay(names, trip.back, today))
        }
        Text(text, Modifier.weight(1f), style = Type.label, color = Overgrown.colors.ink)
        TextAction(stringResource(if (upcoming) R.string.away_cancel else R.string.away_im_back), onEnd, flush = Flush.End, color = Overgrown.colors.ink)
    }
}

internal const val AWAY_WAITING_TAG = "away-waiting"

/**
 * Today's due plants while a trip pauses the day (D147), in one quiet sentence in place of their cards: no answers, as
 * nobody is home to feel the soil. The cards come back on the return day or after "I'm back". On the ground, no card,
 * like Boris's quiet row; each plant keeps its tile, which opens it.
 */
@Composable
internal fun WaitingLine(waiting: List<PlantStatus>) {
    if (waiting.isEmpty()) return
    val names = Texts.plantNames(LocalContext.current, waiting.map { it.plant.name })
    Text(
        pluralStringResource(R.plurals.away_due, waiting.size, names),
        Modifier.fillMaxWidth().testTag(AWAY_WAITING_TAG),
        style = Type.secondary,
        color = Overgrown.colors.muted,
    )
}

/**
 * "Going away" at the bottom of Today, and the sheet it opens. [defaultLeave] is today, or tomorrow late in the day;
 * [onSave] gets the trip, which replaces any other.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun GoingAway(today: LocalDate, defaultLeave: LocalDate, onSave: (AwayPeriod) -> Unit) {
    var open by remember { mutableStateOf(false) }
    TextAction(stringResource(R.string.away_going), { open = true }, color = Overgrown.colors.muted, style = Type.secondary)
    if (open) AwaySheet(today, defaultLeave, onClose = { open = false }, onSave = onSave)
}

/**
 * The "Back on…" sheet. A tap on a return day closes it with [onClose] and passes the trip to [onSave]. Without
 * [leaveDays] it only moves the return of a trip already under way, "Not yet" on its return day (D164): leaving today.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AwaySheet(today: LocalDate, defaultLeave: LocalDate, leaveDays: Boolean = true, onClose: () -> Unit, onSave: (AwayPeriod) -> Unit) {
    val sheet = rememberBottomSheetState(initialValue = SheetValue.Hidden, enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded))
    ModalBottomSheet(onDismissRequest = onClose, sheetState = sheet, containerColor = Overgrown.colors.ground) {
        val save = { p: AwayPeriod -> onClose(); onSave(p) }
        Column(
            // Scrolls when every leave and return day is shown at large text sizes.
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = Spacing.screen, end = Spacing.screen, bottom = Spacing.screen),
            verticalArrangement = Arrangement.spacedBy(Spacing.grid * 4),
        ) {
            ChipsSheet(today, defaultLeave, leaveDays, save)
            Text(stringResource(R.string.away_paused), style = Type.secondary, color = Overgrown.colors.muted)
        }
    }
}

/**
 * "Back on…", the leave day, and one chip per return day; a tap on a return day saves. Leaving today or tomorrow is one
 * tap; "Later…" offers the days after, up to [AWAY_LATEST_LEAVE] from today. The first [AWAY_FIRST_DAYS] return days
 * show at once and "Longer…" adds the rest up to [AWAY_MAX_DAYS]. Return days after the forecast come under a line
 * saying they are planned on typical weather, and TalkBack says it on each.
 */
@Composable
private fun ChipsSheet(today: LocalDate, defaultLeave: LocalDate, leaveDays: Boolean, onSave: (AwayPeriod) -> Unit) {
    var leave by remember { mutableStateOf(defaultLeave) }
    var later by remember { mutableStateOf(false) }
    var longer by remember { mutableStateOf(false) }
    val tomorrow = today.plus(DatePeriod(days = 1))
    val names = Texts.dateNames(LocalResources.current)
    val gap = Arrangement.spacedBy(Spacing.grid * 2)
    Text(stringResource(R.string.away_back_on), style = Type.cardTitle, color = Overgrown.colors.ink)
    if (leaveDays) FlowRow(Modifier.selectableGroup(), horizontalArrangement = gap, verticalArrangement = gap) {
        LeaveChip(stringResource(R.string.away_leaving_today), leave == today) { leave = today }
        LeaveChip(stringResource(R.string.away_leaving_tomorrow), leave == tomorrow) { leave = tomorrow }
        LeaveChip(stringResource(R.string.away_leaving_later), leave > tomorrow) { later = !later }
    }
    if (later) {
        FlowRow(Modifier.selectableGroup(), horizontalArrangement = gap, verticalArrangement = gap) {
            for (n in 2..AWAY_LATEST_LEAVE) {
                val day = today.plus(DatePeriod(days = n))
                LeaveChip(returnChipLabel(names, day, today), leave == day) { leave = day }
            }
        }
    }
    // Back on this day or before, every night away is in the forecast, which ends the day before.
    val forecastBack = today.plus(DatePeriod(days = Planner.FORECAST_DAYS))
    val backs = (1..if (longer) AWAY_MAX_DAYS else AWAY_FIRST_DAYS).map { leave.plus(DatePeriod(days = it)) }
    val (forecast, typical) = backs.partition { it <= forecastBack }
    if (forecast.isNotEmpty()) ReturnChips(forecast, today, names, null) { onSave(AwayPeriod(leave, it)) }
    // Never empty: the first return days reach past the forecast even when leaving today.
    Text(
        stringResource(R.string.away_typical, forecastBack.minus(DatePeriod(days = 1)).format(names.nightFormat)),
        style = Type.secondary,
        color = Overgrown.colors.muted,
    )
    val onLonger = { longer = true }
    ReturnChips(typical, today, names, stringResource(R.string.away_typical_day), onLonger.takeUnless { longer }) { onSave(AwayPeriod(leave, it)) }
}

/**
 * A chip per return day in [days]; a tap passes the day to [onBack]. TalkBack reads [state], if any, after each.
 * [onMore], if any, is a last "Longer…" chip.
 */
@Composable
private fun ReturnChips(
    days: List<LocalDate>, today: LocalDate, names: Texts.DateNames, state: String?, onMore: (() -> Unit)? = null, onBack: (LocalDate) -> Unit,
) {
    val gap = Arrangement.spacedBy(Spacing.grid * 2)
    FlowRow(horizontalArrangement = gap, verticalArrangement = gap) {
        for (back in days) {
            FilterChip(
                selected = false,
                onClick = { onBack(back) },
                label = { Text(returnChipLabel(names, back, today), Modifier.padding(vertical = Spacing.grid * 2), style = Type.label) },
                modifier = if (state != null) Modifier.semantics { stateDescription = state } else Modifier,
            )
        }
        if (onMore != null) {
            FilterChip(
                selected = false,
                onClick = onMore,
                label = { Text(stringResource(R.string.away_longer), Modifier.padding(vertical = Spacing.grid * 2), style = Type.label) },
            )
        }
    }
}

/** A leave day: a radio choice, so TalkBack says which is selected. */
@Composable
private fun LeaveChip(label: String, selected: Boolean, onClick: () -> Unit) = FilterChip(
    selected = selected,
    onClick = onClick,
    label = { Text(label, Modifier.padding(vertical = Spacing.grid * 2), style = Type.label) },
    modifier = Modifier.semantics { role = Role.RadioButton },
)
