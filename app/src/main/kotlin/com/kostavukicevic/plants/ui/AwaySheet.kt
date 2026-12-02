// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.SheetValue
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.kostavukicevic.plants.R
import com.kostavukicevic.plants.data.AwayPeriod
import com.kostavukicevic.plants.ui.theme.Overgrown
import com.kostavukicevic.plants.ui.theme.Radius
import com.kostavukicevic.plants.ui.theme.Spacing
import com.kostavukicevic.plants.ui.theme.Type
import com.kostavukicevic.plants.voicedPlural
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.daysUntil
import kotlinx.datetime.format
import kotlinx.datetime.format.DayOfWeekNames
import kotlinx.datetime.format.MonthNames
import kotlinx.datetime.format.char
import kotlinx.datetime.format.Padding
import kotlinx.datetime.plus

/** The two ways to say "I'm away" (D95), both built so the owner can choose from captures; not a user setting. */
enum class AwayEntry { CHIPS, NIGHTS }

/** The entry Today uses. */
val AWAY_ENTRY = AwayEntry.CHIPS

/** How many return days or nights the sheet offers. */
private const val AWAY_MAX_DAYS = 14

/** Nights the nights sheet starts at: Friday morning to Monday. */
private const val AWAY_DEFAULT_NIGHTS = 3

private val weekdayShort = LocalDate.Format { dayOfWeek(DayOfWeekNames.ENGLISH_ABBREVIATED) }
private val weekdayFull = LocalDate.Format { dayOfWeek(DayOfWeekNames.ENGLISH_FULL) }
private val datedDay = LocalDate.Format {
    dayOfWeek(DayOfWeekNames.ENGLISH_ABBREVIATED); char(' '); day(Padding.NONE); char(' '); monthName(MonthNames.ENGLISH_ABBREVIATED)
}

/** A return chip's label: "Fri" within a week of [today], where each weekday comes once, then "Mon 14 Dec". */
internal fun returnChipLabel(d: LocalDate, today: LocalDate): String = d.format(if (today.daysUntil(d) <= 7) weekdayShort else datedDay)

/** A return day in a sentence: "Monday" within six days of [today], else "Mon 14 Dec". */
internal fun returnDay(d: LocalDate, today: LocalDate): String = d.format(if (today.daysUntil(d) in 0..6) weekdayFull else datedDay)

/** While away, at the top of Today: when the trip ends, and "I'm back" to end it now. */
@Composable
internal fun AwayBanner(back: LocalDate, today: LocalDate, onBack: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().background(Overgrown.colors.surface, RoundedCornerShape(Radius.card))
            .padding(start = Spacing.cardPadding, end = Spacing.grid * 2),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(stringResource(R.string.away_until, returnDay(back, today)), Modifier.weight(1f), style = Type.label, color = Overgrown.colors.ink)
        TextButton(onClick = onBack, modifier = Modifier.heightIn(min = Spacing.minTouchTarget)) {
            Text(stringResource(R.string.away_im_back), style = Type.label, color = Overgrown.colors.ink)
        }
    }
}

/**
 * "Going away" at the bottom of Today, and the sheet it opens. [defaultLeave] is today, or tomorrow late in the day;
 * [onSave] gets the trip, which replaces any other.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun GoingAway(today: LocalDate, defaultLeave: LocalDate, onSave: (AwayPeriod) -> Unit, variant: AwayEntry = AWAY_ENTRY) {
    var open by remember { mutableStateOf(false) }
    TextButton(onClick = { open = true }, modifier = Modifier.heightIn(min = Spacing.minTouchTarget), contentPadding = PaddingValues(0.dp)) {
        Text(stringResource(R.string.away_going), style = Type.secondary, color = Overgrown.colors.muted)
    }
    if (!open) return
    val sheet = rememberBottomSheetState(initialValue = SheetValue.Hidden, enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded))
    ModalBottomSheet(onDismissRequest = { open = false }, sheetState = sheet, containerColor = Overgrown.colors.ground) {
        val save = { p: AwayPeriod -> open = false; onSave(p) }
        Column(
            Modifier.fillMaxWidth().padding(start = Spacing.screen, end = Spacing.screen, bottom = Spacing.screen),
            verticalArrangement = Arrangement.spacedBy(Spacing.grid * 4),
        ) {
            when (variant) {
                AwayEntry.CHIPS -> ChipsSheet(today, defaultLeave, save)
                AwayEntry.NIGHTS -> NightsSheet(today, defaultLeave, save)
            }
            Text(stringResource(R.string.away_paused), style = Type.secondary, color = Overgrown.colors.muted)
        }
    }
}

/** Variant A: "Back on…", leaving today or tomorrow, and one chip per return day; a tap saves. */
@Composable
private fun ChipsSheet(today: LocalDate, defaultLeave: LocalDate, onSave: (AwayPeriod) -> Unit) {
    var leave by remember { mutableStateOf(defaultLeave) }
    val tomorrow = today.plus(DatePeriod(days = 1))
    Text(stringResource(R.string.away_back_on), style = Type.cardTitle, color = Overgrown.colors.ink)
    Row(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(Spacing.grid * 2)) {
        LeaveChip(stringResource(R.string.away_leaving_today), leave == today) { leave = today }
        LeaveChip(stringResource(R.string.away_leaving_tomorrow), leave == tomorrow) { leave = tomorrow }
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.grid * 2), verticalArrangement = Arrangement.spacedBy(Spacing.grid * 2)) {
        for (n in 1..AWAY_MAX_DAYS) {
            val back = leave.plus(DatePeriod(days = n))
            FilterChip(
                selected = false,
                onClick = { onSave(AwayPeriod(leave, back)) },
                label = { Text(returnChipLabel(back, today), Modifier.padding(vertical = Spacing.grid * 2), style = Type.label) },
            )
        }
    }
}

/** Variant B: "Away for − 3 nights +, leaving today | tomorrow", the return day under it, and Save. */
@Composable
private fun NightsSheet(today: LocalDate, defaultLeave: LocalDate, onSave: (AwayPeriod) -> Unit) {
    var leave by remember { mutableStateOf(defaultLeave) }
    var nights by remember { mutableIntStateOf(AWAY_DEFAULT_NIGHTS) }
    val tomorrow = today.plus(DatePeriod(days = 1))
    val back = leave.plus(DatePeriod(days = nights))
    val ink = Overgrown.colors.ink
    FlowRow(verticalArrangement = Arrangement.Center, itemVerticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.away_for), style = Type.body, color = ink)
        Stepper("−", stringResource(R.string.away_fewer), enabled = nights > 1) { nights-- }
        Text(voicedPlural(R.plurals.away_nights, nights, nights), style = Type.label, color = ink)
        Stepper("+", stringResource(R.string.away_more), enabled = nights < AWAY_MAX_DAYS) { nights++ }
        Text(stringResource(R.string.away_leaving), Modifier.padding(end = Spacing.grid * 2), style = Type.body, color = ink)
        Row(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(Spacing.grid * 2)) {
            LeaveChip(stringResource(R.string.away_today), leave == today) { leave = today }
            LeaveChip(stringResource(R.string.away_tomorrow), leave == tomorrow) { leave = tomorrow }
        }
    }
    Text(stringResource(R.string.away_back_day, returnDay(back, today)), style = Type.label, color = ink)
    Button(
        onClick = { onSave(AwayPeriod(leave, back)) },
        modifier = Modifier.fillMaxWidth().heightIn(min = Spacing.buttonHeight),
        shape = RoundedCornerShape(Radius.button),
        colors = ButtonDefaults.buttonColors(containerColor = ink, contentColor = Overgrown.colors.onInk),
    ) { Text(stringResource(R.string.save), style = Type.label) }
}

/** One of the two leave days: a radio choice, so TalkBack says which is selected. */
@Composable
private fun LeaveChip(label: String, selected: Boolean, onClick: () -> Unit) = FilterChip(
    selected = selected,
    onClick = onClick,
    label = { Text(label, Modifier.padding(vertical = Spacing.grid * 2), style = Type.label) },
    modifier = Modifier.semantics { role = Role.RadioButton },
)

/** The − or + beside the nights, named for TalkBack, which would read the sign alone as nothing useful. */
@Composable
private fun Stepper(sign: String, description: String, enabled: Boolean, onClick: () -> Unit) = TextButton(
    onClick = onClick,
    enabled = enabled,
    modifier = Modifier.heightIn(min = Spacing.minTouchTarget).semantics { contentDescription = description },
) { Text(sign, style = Type.cardTitle, color = if (enabled) Overgrown.colors.ink else Overgrown.colors.muted.copy(alpha = 0.38f)) }
