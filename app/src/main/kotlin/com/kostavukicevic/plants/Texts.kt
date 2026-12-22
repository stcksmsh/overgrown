// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants

import android.content.Context
import android.content.res.Resources
import android.text.format.DateFormat
import androidx.annotation.StringRes
import com.kostavukicevic.plants.data.AlertEvent
import com.kostavukicevic.plants.data.AlertKind
import com.kostavukicevic.plants.data.CareSource
import com.kostavukicevic.plants.data.PlantStatus
import com.kostavukicevic.plants.data.Reminder
import com.kostavukicevic.plants.engine.Action
import com.kostavukicevic.plants.engine.Alert
import com.kostavukicevic.plants.engine.AlertType
import com.kostavukicevic.plants.engine.CareProfile
import com.kostavukicevic.plants.engine.Coefficients
import com.kostavukicevic.plants.engine.HoldReason
import com.kostavukicevic.plants.engine.Learning
import com.kostavukicevic.plants.engine.Moisture
import com.kostavukicevic.plants.engine.PromptReason
import com.kostavukicevic.plants.engine.WaterStrategy
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.daysUntil
import kotlinx.datetime.isoDayNumber
import kotlinx.datetime.plus
import kotlinx.datetime.format.DayOfWeekNames
import kotlinx.datetime.format.MonthNames
import kotlinx.datetime.format.Padding
import kotlinx.datetime.format.char
import kotlinx.datetime.format
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import java.math.BigDecimal
import java.text.DecimalFormatSymbols
import java.util.Date
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.time.Instant

/** Words for what the engine says. All text comes from resources. */
object Texts {
    /**
     * The weekday and month names in strings_dates.xml, as kotlinx-datetime takes them: weekdays Monday first,
     * months January first. The English arrays equal its ENGLISH_ABBREVIATED and ENGLISH_FULL constants.
     * kotlinx-datetime throws unless a list has exactly 7 or 12 different, non-blank names, so a list that a
     * translation got wrong falls back to the English names instead of crashing the screen.
     */
    class DateNames(
        weekdaysShort: List<String>,
        weekdaysFull: List<String>,
        monthsShort: List<String>,
        monthsFull: List<String>,
    ) {
        val weekdaysShort = valid(weekdaysShort, DayOfWeekNames.ENGLISH_ABBREVIATED.names)
        val weekdaysFull = valid(weekdaysFull, DayOfWeekNames.ENGLISH_FULL.names)
        val monthsShort = valid(monthsShort, MonthNames.ENGLISH_ABBREVIATED.names)
        val monthsFull = valid(monthsFull, MonthNames.ENGLISH_FULL.names)

        private val weekdayShortNames = DayOfWeekNames(this.weekdaysShort)
        private val weekdayFullNames = DayOfWeekNames(this.weekdaysFull)
        private val monthShortNames = MonthNames(this.monthsShort)
        private val monthFullNames = MonthNames(this.monthsFull)

        val dayFormat = LocalDate.Format { day(Padding.NONE); char(' '); monthName(monthShortNames) }
        val weekdayFormat = LocalDate.Format { dayOfWeek(weekdayShortNames) }
        val weekdayFullFormat = LocalDate.Format { dayOfWeek(weekdayFullNames) }
        // A no-break space keeps "6 Dec" on one line.
        val shortDayFormat = LocalDate.Format { day(Padding.NONE); char('\u00A0'); monthName(monthShortNames) }
        val nightFormat = LocalDate.Format { dayOfWeek(weekdayShortNames); char(' '); day(Padding.NONE); char(' '); monthName(monthShortNames) }
        val spokenNightFormat = LocalDate.Format { dayOfWeek(weekdayFullNames); char(' '); day(Padding.NONE); char(' '); monthName(monthFullNames) }

        /** The short weekday name: "Mon". */
        fun weekdayShort(d: LocalDate): String = weekdaysShort[d.dayOfWeek.isoDayNumber - 1]

        /** The full weekday name: "Monday". */
        fun weekdayFull(d: LocalDate): String = weekdaysFull[d.dayOfWeek.isoDayNumber - 1]

        private fun valid(names: List<String>, english: List<String>): List<String> =
            if (names.size == english.size && names.none { it.isBlank() } && names.distinct().size == names.size) names else english
    }

    /** The arrays the cached names were built from, and the names. */
    @Volatile private var cachedNames: Pair<List<List<String>>, DateNames>? = null

    /** The date names for [c]'s current language; rebuilt only when the resources give other names. */
    fun dateNames(c: Context): DateNames = dateNames(c.resources)

    /** As [dateNames] for a Context, for callers that hold only the resources. */
    fun dateNames(r: Resources): DateNames {
        val ws = r.getStringArray(R.array.weekday_names_short).toList()
        val wf = r.getStringArray(R.array.weekday_names_full).toList()
        val ms = r.getStringArray(R.array.month_names_short).toList()
        val mf = r.getStringArray(R.array.month_names_full).toList()
        val arrays = listOf(ws, wf, ms, mf)
        cachedNames?.let { (from, names) -> if (from == arrays) return names }
        return DateNames(ws, wf, ms, mf).also { cachedNames = arrays to it }
    }

    /** Items joined through [R.string.list_pair], so each language sets its own separator; "" for none. */
    fun joined(r: Resources, items: List<String>): String =
        items.reduceOrNull { a, b -> r.getString(R.string.list_pair, a, b) } ?: ""

    fun date(c: Context, d: LocalDate): String = d.format(dateNames(c).dayFormat)

    /** A day seen from [today]: the weekday within six days, where it cannot be mistaken, else "6 Dec". */
    fun day(c: Context, d: LocalDate, today: LocalDate): String {
        val n = dateNames(c)
        return d.format(if (today.daysUntil(d) in 0..6) n.weekdayFormat else n.shortDayFormat)
    }

    /**
     * The word for a share of water left, on the engine's check-in answer bands (as depletion, 1 - water left):
     * below [Coefficients.BAND_TOO_WET_MAX] is wet, below [Coefficients.BAND_OK_MAX] moist,
     * below [Coefficients.BAND_DRY_MAX] getting dry, and dry from there.
     */
    fun waterLevel(c: Context, waterLeft: Double): String {
        val depletion = 1 - waterLeft
        return c.getString(
            when {
                depletion < Coefficients.BAND_TOO_WET_MAX -> R.string.level_wet
                depletion < Coefficients.BAND_OK_MAX -> R.string.level_moist
                depletion < Coefficients.BAND_DRY_MAX -> R.string.level_getting_dry
                else -> R.string.level_dry
            },
        )
    }

    /** One short sentence per kind of weather alert, over the days it falls on: "Frost Mon-Tue, Thu." */
    fun alertSummary(c: Context, alerts: List<Alert>, today: LocalDate): String =
        alerts.groupBy { summaryLine(it.type) }
            .entries.sortedBy { (_, a) -> a.minOf { it.date } }
            .map { (line, a) ->
                val days = dayRuns(a.map { it.date }).map { (first, last) ->
                    if (first == last) day(c, first, today) else c.getString(R.string.today_day_range, day(c, first, today), day(c, last, today))
                }.reduce { acc, run -> c.getString(R.string.today_day_list, acc, run) }
                if (line == R.string.today_alert_waterlogging) c.getString(line) else c.getString(line, days)
            }
            .reduceOrNull { acc, next -> c.getString(R.string.two_sentences, acc, next) } ?: ""

    @StringRes
    private fun summaryLine(type: AlertType) = when (type) {
        AlertType.ROOT_FREEZE_CAUTION, AlertType.ROOT_FREEZE_STRONG, AlertType.COLD, AlertType.FROST -> coldName(type)
        AlertType.HEAT -> R.string.today_alert_heat
        AlertType.HEAVY_RAIN -> R.string.today_alert_heavy_rain
        AlertType.WIND -> R.string.today_alert_wind
        AlertType.WATERLOGGING -> R.string.today_alert_waterlogging
    }

    /**
     * A cold event's one name, by its severity, on the card, the Today line and the notification: severe frost for
     * roots freezing hard in the pot, frost for a tender plant's frost or the milder root freeze, and cold nights below
     * a plant's own minimum. [title] gives the notification title's form, "Frost Mon–Wed. Bring Boris in."; else "Frost Mon-Wed.".
     */
    @StringRes
    fun coldName(severity: AlertType, title: Boolean = false): Int = when (severity) {
        AlertType.COLD -> if (title) R.string.notif_event_cold else R.string.event_cold_nights
        AlertType.ROOT_FREEZE_STRONG -> if (title) R.string.notif_event_cold_strong_bring else R.string.event_cold_strong
        else -> if (title) R.string.notif_event_frost_bring else R.string.event_cold
    }

    /** An event's days: "Wed" or "Wed-Fri". An event is one run of consecutive days. */
    fun eventDays(c: Context, e: AlertEvent, today: LocalDate, enDash: Boolean = false): String =
        if (e.start == e.end) day(c, e.start, today)
        else c.getString(if (enDash) R.string.today_day_range_title else R.string.today_day_range, day(c, e.start, today), day(c, e.end, today))

    /** Every plant in the event in one phrase: "Boris", "Boris and Fern", "Boris, Fern and Ivy". */
    fun eventPlants(c: Context, e: AlertEvent): String = plantNames(c, e.plants.map { it.name })

    /** Plant names in a sentence: "Fern", "Fern and Aloe", "Fern, Pachira and Aloe"; "" for none. */
    fun plantNames(c: Context, names: List<String>): String {
        if (names.size < 2) return names.firstOrNull() ?: ""
        return c.getString(R.string.event_names_last, names.dropLast(1).reduce { acc, n -> c.getString(R.string.today_day_list, acc, n) }, names.last())
    }

    private val AlertEvent.strong get() = severity == AlertType.ROOT_FREEZE_STRONG

    /** Cold or frost for a plant's own limit, not its pot's: bring it in. */
    private val AlertEvent.tender get() = severity == AlertType.COLD || severity == AlertType.FROST

    /** What to do about the event: "Move Boris and Fern against a wall." [boris] voices it, for the notification only. */
    fun eventAdvice(c: Context, e: AlertEvent, boris: Boolean = false): String = Voice.string(
        c.resources,
        boris,
        when (e.kind) {
            AlertKind.COLD -> when {
                e.tender -> R.string.event_do_tender
                e.strong -> R.string.event_do_cold_strong
                e.plants.any { it.potVolumeL < Coefficients.SMALL_POT_LITRES } -> R.string.event_do_cold_small
                else -> R.string.event_do_cold
            }
            AlertKind.HEAT -> R.string.event_do_heat
            AlertKind.HEAVY_RAIN -> R.string.event_do_heavy_rain
            AlertKind.WIND -> R.string.event_do_wind
            AlertKind.WATERLOGGING -> R.string.event_do_waterlogging
        },
        eventPlants(c, e),
    )

    /** The alert card's text, the event and then what to do: "Cold nights Mon-Wed. Move Boris and Fern against a wall." */
    fun eventCard(c: Context, e: AlertEvent, today: LocalDate): String =
        c.getString(R.string.two_sentences, eventWhat(c, e, today), eventAdvice(c, e))

    /** What the weather does over the event's days, by its severity: "Severe frost Mon-Wed." */
    fun eventWhat(c: Context, e: AlertEvent, today: LocalDate): String {
        val days = eventDays(c, e, today)
        return when (e.kind) {
            AlertKind.COLD -> c.getString(coldName(e.severity), days)
            AlertKind.HEAT -> c.getString(R.string.today_alert_heat, days)
            AlertKind.HEAVY_RAIN -> c.getString(R.string.today_alert_heavy_rain, days)
            AlertKind.WIND -> c.getString(R.string.today_alert_wind, days)
            AlertKind.WATERLOGGING -> c.getString(R.string.today_alert_waterlogging)
        }
    }

    /** A night on the "What to do" page: "Mon 1 Dec". */
    fun night(c: Context, d: LocalDate): String = d.format(dateNames(c).nightFormat)

    /** A temperature as shown, with a true minus sign: "−4.5 °C". */
    fun low(c: Context, minC: Double): String {
        val n = tenths(c, minC)
        return c.getString(R.string.help_low, if (minC < 0 && n != tenths(c, 0.0)) "\u2212$n" else n)
    }

    /** A night as TalkBack reads it, in words a screen reader cannot misread: "Monday 1 December, low minus 4.5 degrees". */
    fun spokenNight(c: Context, d: LocalDate, minC: Double?): String {
        val day = d.format(dateNames(c).spokenNightFormat)
        if (minC == null) return c.getString(R.string.help_night_spoken_none, day)
        val n = tenths(c, minC)
        return c.getString(R.string.help_night_spoken, day, if (minC < 0 && n != tenths(c, 0.0)) c.getString(R.string.help_minus, n) else n)
    }

    /** A day's reading of [kind] on the "What to do" page: "−4.5 °C", "34.0 °C", "24.5 mm", "12.3 m/s". */
    fun reading(c: Context, kind: AlertKind, value: Double): String = when (kind) {
        AlertKind.COLD, AlertKind.HEAT -> low(c, value)
        AlertKind.HEAVY_RAIN, AlertKind.WATERLOGGING -> c.getString(R.string.help_rain, tenths(c, value))
        AlertKind.WIND -> c.getString(R.string.help_wind, tenths(c, value))
    }

    /**
     * A day as TalkBack reads it, units in words: "Tuesday 2 December, high 34.0 degrees". A recent wet day without a
     * reading is just the day: there is no forecast to wait for.
     */
    fun spokenDay(c: Context, kind: AlertKind, d: LocalDate, value: Double?): String {
        if (kind == AlertKind.COLD) return spokenNight(c, d, value)
        val day = d.format(dateNames(c).spokenNightFormat)
        if (value == null) return if (kind == AlertKind.WATERLOGGING) day else c.getString(R.string.help_night_spoken_none, day)
        val spoken = when (kind) {
            AlertKind.HEAT -> R.string.help_heat_spoken
            AlertKind.WIND -> R.string.help_wind_spoken
            else -> R.string.help_rain_spoken
        }
        return c.getString(spoken, day, tenths(c, value))
    }

    /**
     * The size of a temperature to a tenth, without its sign, so -0.04 is "0.0" and never "minus 0.0". The decimal
     * separator is the app's language's: "4.5" in English, "4,5" in German.
     */
    private fun tenths(c: Context, t: Double) = String.format(c.resources.configuration.locales[0], "%.1f", abs(t))

    /** The alert notification's title, starting with the event: "Frost Mon–Wed. Bring Boris in.", the range with an en dash. */
    fun eventTitle(c: Context, e: AlertEvent, today: LocalDate): String {
        val days = eventDays(c, e, today, enDash = true)
        val plants = eventPlants(c, e)
        return when (e.kind) {
            AlertKind.COLD -> c.getString(coldName(e.severity, title = true), days, plants)
            AlertKind.HEAT -> c.getString(R.string.notif_event_heat, days, plants)
            AlertKind.HEAVY_RAIN -> c.getString(R.string.notif_event_heavy_rain, days, plants)
            AlertKind.WIND -> c.getString(R.string.notif_event_wind, days, plants)
            AlertKind.WATERLOGGING -> c.getString(R.string.notif_event_waterlogging, plants)
        }
    }

    /** The evening notification's title before one cold night: "Tonight about −5 °C: Boris". */
    fun nightTitle(c: Context, e: AlertEvent, minC: Double?): String {
        val plants = eventPlants(c, e)
        if (minC == null) return c.getString(R.string.notif_night_cold_unknown, plants)
        val whole = minC.roundToInt()
        return c.getString(R.string.notif_night_cold, c.getString(R.string.help_low, if (whole < 0) "\u2212${-whole}" else "$whole"), plants)
    }

    /** The morning notification's title on a cold-event day above freezing: "Above freezing today: Boris". */
    fun morningTitle(c: Context, e: AlertEvent): String = c.getString(R.string.notif_morning_mild, eventPlants(c, e))

    /** The morning notification's body: the plants can go back out. [boris] voices it. */
    fun morningAdvice(c: Context, e: AlertEvent, boris: Boolean = false): String = Voice.string(c.resources, boris, R.string.event_back_out, eventPlants(c, e))

    /** Runs of consecutive days, so a gap day is never inside a range: Mon, Wed is two runs, not Mon-Wed. */
    internal fun dayRuns(dates: List<LocalDate>): List<Pair<LocalDate, LocalDate>> {
        val runs = mutableListOf<Pair<LocalDate, LocalDate>>()
        for (d in dates.distinct().sorted()) {
            val last = runs.lastOrNull()
            if (last != null && last.second.daysUntil(d) == 1) runs[runs.lastIndex] = last.first to d else runs += d to d
        }
        return runs
    }

    /** Local date and time, e.g. "23 Nov 10:04", or "23 Nov 10:04 AM" when the phone is set to 12-hour time. */
    fun dateTime(c: Context, at: Instant): String {
        val t = at.toLocalDateTime(TimeZone.currentSystemDefault())
        // No-break spaces, so "8:00 AM" and its colon in a weighing line never split across lines.
        val time = DateFormat.getTimeFormat(c).format(Date(at.toEpochMilliseconds())).replace(' ', '\u00A0')
        return c.getString(R.string.date_time, date(c, t.date), time)
    }

    /**
     * A weighing's grams as stored, without a trailing ".0" and with the app locale's decimal comma: "903", "903.5".
     * The edit field starts from this text, so it is never rounded and keeps the digits and marks the field reads back.
     */
    fun grams(c: Context, g: Double): String {
        val plain = BigDecimal.valueOf(g).stripTrailingZeros().toPlainString()
        val comma = DecimalFormatSymbols.getInstance(c.resources.configuration.locales[0]).decimalSeparator == ','
        return if (comma) plain.replace('.', ',') else plain
    }

    /** What to do today. [boris] voices it, for the notification body only. */
    fun action(c: Context, a: Action, boris: Boolean = false): String = when (a) {
        is Action.WaterNow -> Voice.string(c.resources, boris, R.string.action_water_now, roundDose(a.doseMl))
        is Action.CheckSoil -> Voice.string(c.resources, boris, R.string.action_check_soil)
        is Action.Hold -> when (a.reason) {
            HoldReason.FROST -> c.getString(R.string.action_hold_frost)
            HoldReason.TOO_COLD -> c.getString(R.string.action_hold_cold)
            HoldReason.RAIN_EXPECTED -> c.getString(R.string.action_hold_rain)
        }
        Action.RepotOrWaterDaily -> Voice.string(c.resources, boris, R.string.action_repot)
        Action.None -> c.getString(R.string.action_none)
    }

    /** The action in the middle of "Next: ... on Fri"; null for an action that is not a prompt. */
    fun nextAction(c: Context, a: Action): String? = when (a) {
        is Action.WaterNow -> c.getString(R.string.next_water)
        is Action.CheckSoil -> c.getString(R.string.next_check_soil)
        else -> null
    }

    /** A soil check's how-to line, if any, and its answers, each a label and the engine's band it records. */
    class SoilQuestion(val hint: Int?, val answers: List<Pair<Int, Moisture>>)

    /** The plant's water strategy; without care data the generic profile is the finger test (D89), so its words are too. */
    fun strategy(s: PlantStatus): WaterStrategy =
        if (s.careSource == CareSource.GENERIC) WaterStrategy.DRY_TOP_PART else s.engine.profile.waterStrategy

    /**
     * The soil check in words that fit how the plant is watered, so "OK" does not mean different things for
     * different plants. The engine picks the bands so an honest answer exists whenever the check shows
     * (Learning.soilAnswers, D82); these are only their words.
     */
    fun soilQuestion(s: PlantStatus): SoilQuestion = soilQuestion(strategy(s), s.engine.profile)

    fun soilQuestion(strategy: WaterStrategy, profile: CareProfile): SoilQuestion {
        val hint = when (strategy) {
            WaterStrategy.DRY_OUT_FULLY -> R.string.soil_hint_deep
            WaterStrategy.DRY_TOP_PART -> R.string.soil_hint_finger
            WaterStrategy.EVENLY_MOIST, WaterStrategy.WET_FEET -> R.string.soil_hint_surface
            WaterStrategy.EPIPHYTE_SOAK -> R.string.soil_hint_mix
        }
        return SoilQuestion(hint, Learning.soilAnswers(profile).map { soilWords(strategy, it) to it })
    }

    /**
     * The Today card's answers: the soil question's, with the wet band first when the question lacks it, so a
     * person whose soil is still wet can say so; the engine acts on "too wet" at once. A notification keeps the
     * question's three, Android's limit for actions.
     */
    fun todaySoilAnswers(s: PlantStatus): List<Pair<Int, Moisture>> {
        val answers = soilQuestion(s).answers
        return if (answers.any { it.second == Moisture.TOO_WET }) answers else listOf(soilWords(strategy(s), Moisture.TOO_WET) to Moisture.TOO_WET) + answers
    }

    /**
     * What each band feels like for a plant watered this way, read at that strategy's hint: the soil's feel and
     * the pot's weight, in D82's bands, so an answer is a felt fact rather than a judgement (D144).
     * Every band has its own words, as the plant screen offers all four and the history shows any past answer.
     */
    fun soilWords(strategy: WaterStrategy, m: Moisture): Int = when (strategy) {
        WaterStrategy.DRY_OUT_FULLY -> when (m) {
            Moisture.TOO_WET -> R.string.answer_wet_near_top
            Moisture.OK -> R.string.answer_damp_most_of_the_way
            Moisture.DRY -> R.string.answer_damp_deep_or_pot_heavy
            Moisture.BONE_DRY -> R.string.answer_dry_deep_pot_light
            Moisture.DRY_OR_BONE_DRY -> R.string.answer_dry_most_or_all
        }
        WaterStrategy.DRY_TOP_PART -> when (m) {
            Moisture.TOO_WET -> R.string.answer_top_still_damp
            Moisture.OK -> R.string.answer_top_3cm_dry
            Moisture.DRY -> R.string.answer_dry_past_3cm_not_light
            Moisture.BONE_DRY -> R.string.answer_dry_through_pot_light
            Moisture.DRY_OR_BONE_DRY -> R.string.answer_dry_past_3cm
        }
        WaterStrategy.EVENLY_MOIST, WaterStrategy.WET_FEET -> when (m) {
            Moisture.TOO_WET -> R.string.answer_sticks_to_finger
            Moisture.OK -> R.string.answer_not_sticky_damp_below
            Moisture.DRY -> R.string.answer_dry_deeper_not_light
            Moisture.BONE_DRY -> R.string.answer_dry_through_pot_light
            Moisture.DRY_OR_BONE_DRY -> R.string.answer_dry_under_surface
        }
        WaterStrategy.EPIPHYTE_SOAK -> when (m) {
            Moisture.TOO_WET -> R.string.answer_mix_wets_finger
            Moisture.OK -> R.string.answer_mix_still_damp
            Moisture.DRY -> R.string.answer_mix_nearly_dry
            Moisture.BONE_DRY -> R.string.answer_dry_through_pot_light
            Moisture.DRY_OR_BONE_DRY -> R.string.answer_mix_dry
        }
    }

    /** Why, in one line: the prompt's reason, plus the dry spell when there is one. */
    fun reason(c: Context, s: PlantStatus): String? {
        val base = when (val a = s.today) {
            is Action.WaterNow -> reasonFor(c, a.reason)
            // A winter check comes when the pot could be dry, so it claims less than a water prompt.
            is Action.CheckSoil -> if (a.reason == PromptReason.DRY_BY_MODEL) c.getString(R.string.reason_may_be_dry) else reasonFor(c, a.reason)
            else -> null
        } ?: return null
        val spell = s.state.daysSinceRain.takeIf { s.place.outdoor && s.inside == null && it >= 3 }?.let { c.resources.getQuantityString(R.plurals.reason_dry_spell, it, it) }
        return if (spell == null) base else c.getString(R.string.two_sentences, base, spell)
    }

    private fun reasonFor(c: Context, r: PromptReason) = when (r) {
        PromptReason.DRY_BY_MODEL -> c.getString(R.string.reason_dry)
        PromptReason.UNCERTAIN -> c.getString(R.string.reason_uncertain)
        PromptReason.WINTER_FLOOR -> c.getString(R.string.reason_winter_floor)
    }

    fun alert(c: Context, a: Alert): String {
        val d = date(c, a.date)
        return when (a.type) {
            AlertType.ROOT_FREEZE_CAUTION -> c.getString(R.string.alert_root_freeze_caution, d)
            AlertType.ROOT_FREEZE_STRONG -> c.getString(R.string.alert_root_freeze_strong, d)
            AlertType.HEAT -> c.getString(R.string.alert_heat, d)
            AlertType.HEAVY_RAIN -> c.getString(R.string.alert_heavy_rain, d)
            AlertType.WIND -> c.getString(R.string.alert_wind, d)
            AlertType.WATERLOGGING -> c.getString(R.string.alert_waterlogging)
            AlertType.COLD -> c.getString(R.string.alert_cold, d)
            AlertType.FROST -> c.getString(R.string.alert_frost, d)
        }
    }

    fun reminder(c: Context, r: Reminder): String = c.getString(
        when (r) {
            Reminder.FEED -> R.string.reminder_feed
            Reminder.REPOT -> R.string.reminder_repot
        },
    )

    /**
     * A dose to the nearest 50 ml, nobody measures 437 ml; below 100 ml to the nearest 10 ml, so a small pot's 15 ml
     * is not shown as 50. Never under 10 ml.
     */
    fun roundDose(ml: Int): Int = if (ml < 100) ((ml + 5) / 10 * 10).coerceAtLeast(10) else (ml + 25) / 50 * 50
}
