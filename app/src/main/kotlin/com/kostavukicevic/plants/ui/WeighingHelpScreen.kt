// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.ui

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.kostavukicevic.plants.R
import com.kostavukicevic.plants.data.CalibrationEntity
import com.kostavukicevic.plants.ui.theme.Overgrown
import com.kostavukicevic.plants.ui.theme.Spacing
import com.kostavukicevic.plants.ui.theme.Type
import kotlinx.datetime.TimeZone
import kotlinx.datetime.daysUntil
import kotlinx.datetime.toLocalDateTime
import java.util.Locale
import kotlin.math.abs
import kotlin.time.Instant

/** How to weigh a pot for the calibration log, and what its readings show. Laid out as an alert's "What to do" page. */
@Composable
fun WeighingHelpScreen(onBack: () -> Unit) {
    val ink = Overgrown.colors.ink
    Page(stringResource(R.string.weigh_title), onBack = onBack) {
        WeekHeading(stringResource(R.string.weigh_steps))
        SurfaceCard {
            WEIGH_STEPS.forEachIndexed { i, step ->
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.grid * 3)) {
                    // A fixed column, so the steps line up whatever the width of their number.
                    Text("${i + 1}.", Modifier.width(Spacing.grid * 5), style = Type.label, color = ink)
                    Text(stringResource(step), Modifier.weight(1f), style = Type.body, color = ink)
                }
            }
        }
        WeekHeading(stringResource(R.string.weigh_numbers))
        for (line in WEIGH_NUMBERS) Text(stringResource(line), style = Type.body, color = ink)
    }
}

internal val WEIGH_STEPS = listOf(
    R.string.weigh_step_inner,
    R.string.weigh_step_note,
    R.string.weigh_step_full,
    R.string.weigh_step_soon,
    R.string.weigh_step_dry,
    R.string.weigh_step_frozen,
)

private val WEIGH_NUMBERS = listOf(
    R.string.weigh_numbers_drop,
    R.string.weigh_numbers_daily,
    R.string.weigh_numbers_range,
    R.string.weigh_numbers_not_used,
)

/** The change in grams from the entry before, and per day when the two are on different days. */
internal data class MassChange(val grams: Double, val perDay: Double?)

/**
 * Each entry's change from the one before it in time, keyed by id; the earliest has none. Days are calendar days
 * in [zone], so two weighings on one day give no per-day figure.
 */
internal fun massChanges(entries: List<CalibrationEntity>, zone: TimeZone): Map<Long, MassChange> =
    entries.sortedBy { it.atEpochMs }.zipWithNext { a, b ->
        val days = day(a, zone).daysUntil(day(b, zone))
        val grams = b.grams - a.grams
        b.id to MassChange(grams, if (days > 0) grams / days else null)
    }.toMap()

private fun day(e: CalibrationEntity, zone: TimeZone) = Instant.fromEpochMilliseconds(e.atEpochMs).toLocalDateTime(zone).date

/** "−3 g, −1.5 g/day", with a true minus sign, or "+180 g". */
internal fun massChangeText(c: Context, m: MassChange): String =
    m.perDay?.let { c.getString(R.string.weigh_change_rate, signed(c, m.grams), signed(c, it)) } ?: c.getString(R.string.weigh_change, signed(c, m.grams))

/** For TalkBack: "3 grams less, 1.5 grams a day". */
internal fun massChangeSpoken(c: Context, m: MassChange): String {
    val n = rounded(m.grams)
    val change = when {
        n == "0" -> c.getString(R.string.weigh_change_none)
        m.grams < 0 -> c.resources.getQuantityString(R.plurals.weigh_change_less, quantity(n), grams(c, m.grams))
        else -> c.resources.getQuantityString(R.plurals.weigh_change_more, quantity(n), grams(c, m.grams))
    }
    val perDay = m.perDay?.takeIf { rounded(it) != "0" } ?: return change
    val rate = rounded(perDay)
    return c.getString(R.string.list_pair, change, c.resources.getQuantityString(R.plurals.weigh_rate_spoken, quantity(rate), grams(c, perDay)))
}

/** To the nearest tenth, without the sign and without a trailing ".0", in ASCII: "1.5", "180". Decides zero and plural. */
private fun rounded(g: Double): String = String.format(Locale.ROOT, "%.1f", abs(g)).removeSuffix(".0")

/** [rounded] as shown, with the app locale's digits and decimal separator: "1,5" in German. */
private fun grams(c: Context, g: Double): String {
    val locale = c.resources.configuration.locales[0]
    val n = rounded(g)
    return if ('.' in n) String.format(locale, "%.1f", abs(g)) else String.format(locale, "%d", n.toLong())
}

private fun signed(c: Context, g: Double): String {
    val n = grams(c, g)
    return when {
        rounded(g) == "0" -> n
        g < 0 -> "−$n"
        else -> "+$n"
    }
}

// "1" is the only shown number that takes the singular; 1.5 and 0.5 take the plural.
private fun quantity(n: String) = if (n == "1") 1 else 2
