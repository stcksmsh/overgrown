// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.data

import com.kostavukicevic.plants.engine.AlertType
import com.kostavukicevic.plants.engine.Coefficients
import com.kostavukicevic.plants.engine.WeatherDay
import com.kostavukicevic.plants.engine.WeatherQuality
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.plus
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/** What an alert card is about. Root freeze, cold and frost are one kind; the event carries the severity. */
enum class AlertKind { COLD, HEAT, HEAVY_RAIN, WIND, WATERLOGGING }

fun AlertType.kind(): AlertKind = when (this) {
    AlertType.ROOT_FREEZE_CAUTION, AlertType.ROOT_FREEZE_STRONG, AlertType.COLD, AlertType.FROST -> AlertKind.COLD
    AlertType.HEAT -> AlertKind.HEAT
    AlertType.HEAVY_RAIN -> AlertKind.HEAVY_RAIN
    AlertType.WIND -> AlertKind.WIND
    AlertType.WATERLOGGING -> AlertKind.WATERLOGGING
}

/** Only cold has two levels: caution (root freeze caution, cold) and strong (root freeze strong, frost). */
private fun AlertType.rank() = if (this == AlertType.ROOT_FREEZE_STRONG || this == AlertType.FROST) 1 else 0

/**
 * Picks the event's severity among its plants' alerts. At the same level, cold and frost win over root freeze:
 * their advice (bring the plant in or cover it) also protects a pot's roots, root-freeze advice does not protect a
 * tender plant. Acks and notifications compare [rank] only.
 */
private fun AlertType.precedence() = rank() * 2 + if (this == AlertType.COLD || this == AlertType.FROST) 1 else 0

/**
 * One weather event: one kind over a run of consecutive days, with every plant it affects.
 * [severity] is the strongest day's alert type.
 */
data class AlertEvent(
    val kind: AlertKind,
    val start: LocalDate,
    val end: LocalDate,
    val severity: AlertType,
    /** Sorted by name. */
    val plants: List<PlantEntity>,
) {
    /**
     * Names this version of the event within one day, for the screen and the scheduled work. It changes with
     * severity and plants, and also as the start moves to today, so "notify once" uses [alreadyPosted] instead.
     */
    val key: String get() = "event-$kind-$start-$severity-${plants.map { it.id }.sorted().joinToString(",")}"
}

/**
 * Groups the per-plant, per-day alerts into events. Days before [today] are ignored. Plants in different
 * places share an event: the card names plants, not places.
 */
fun alertEvents(statuses: List<PlantStatus>, today: LocalDate): List<AlertEvent> {
    class Day(var severity: AlertType, val plants: MutableMap<Long, PlantEntity>)
    val byKind = HashMap<AlertKind, HashMap<LocalDate, Day>>()
    for (s in statuses) for (a in s.alerts) {
        if (a.date < today) continue
        val day = byKind.getOrPut(a.type.kind()) { HashMap() }.getOrPut(a.date) { Day(a.type, LinkedHashMap()) }
        if (a.type.precedence() > day.severity.precedence()) day.severity = a.type
        day.plants[s.plant.id] = s.plant
    }
    val out = ArrayList<AlertEvent>()
    for ((kind, days) in byKind) {
        var run = ArrayList<LocalDate>()
        fun close() {
            if (run.isEmpty()) return
            val plants = run.flatMap { days.getValue(it).plants.values }.associateBy { it.id }.values.sortedWith(compareBy({ it.name }, { it.id }))
            out += AlertEvent(kind, run.first(), run.last(), run.map { days.getValue(it).severity }.maxBy { it.precedence() }, plants)
            run = ArrayList()
        }
        for (date in days.keys.sorted()) {
            if (run.isNotEmpty() && run.last().plus(DatePeriod(days = 1)) != date) close()
            run += date
        }
        close()
    }
    return out.sortedWith(compareBy({ it.start }, { it.kind }))
}

/**
 * The event of [kind] a "What to do" page opened for [start] shows: the one covering that day, or today once that day
 * has passed, as an ongoing event's start moves to today. Null when it has ended, been answered or moved off that day.
 */
fun eventFor(events: List<AlertEvent>, kind: AlertKind, start: LocalDate, today: LocalDate): AlertEvent? {
    val day = maxOf(start, today)
    return events.firstOrNull { it.kind == kind && it.start <= day && day <= it.end }
}

/**
 * One day of an event (for cold, its night) with the reading of the event's kind that day: the forecast minimum for
 * cold, maximum for heat, precipitation for heavy rain and mean wind for wind, the most extreme among the event's
 * places; for waterlogging, a recent wet day's precipitation. [value] is null where none of them has a fetched
 * reading for it (a day filled from climatology is not one). [severity] is the strongest alert of the event's kind any
 * of its plants gets that day.
 */
data class EventNight(val date: LocalDate, val value: Double?, val severity: AlertType?) {
    /** Below the strong level: root freeze strong or frost. */
    val strong: Boolean get() = severity?.rank() == 1
}

/** The reading of [kind] the "What to do" page shows for a day. */
private fun WeatherDay.reading(kind: AlertKind): Double? = when (kind) {
    AlertKind.COLD -> tMinC
    AlertKind.HEAT -> tMaxC
    AlertKind.HEAVY_RAIN, AlertKind.WATERLOGGING -> precipitationMm
    AlertKind.WIND -> meanWindMs
}

/** Whether a lower reading is the more extreme: only for cold. */
val AlertKind.lowestIsPeak: Boolean get() = this == AlertKind.COLD

/**
 * Every day of [e], from the statuses its alerts were read from. A waterlogging alert is for today but comes from the
 * run of wet days just before it, so its days are those, as the engine counts them; with none at hand, just its day.
 */
fun eventNights(e: AlertEvent, statuses: List<PlantStatus>): List<EventNight> {
    val ids = e.plants.map { it.id }.toSet()
    val mine = statuses.filter { it.plant.id in ids }
    fun extreme(values: List<Double>) = if (e.kind.lowestIsPeak) values.minOrNull() else values.maxOrNull()
    fun fetched(days: List<WeatherDay>, d: LocalDate) = days.find { it.date == d && it.quality != WeatherQuality.CLIMATOLOGY_FILL }?.reading(e.kind)
    if (e.kind == AlertKind.WATERLOGGING) {
        val wet = mine.associateWith { s -> s.state.recent.asReversed().takeWhile { it.precipitationMm >= Coefficients.RAIN_MIN_MM } }
        val dates = wet.values.flatten().map { it.date }.distinct().sorted()
        if (dates.isEmpty()) return listOf(EventNight(e.start, null, e.severity))
        return dates.map { d -> EventNight(d, extreme(wet.values.mapNotNull { fetched(it, d) }), e.severity) }
    }
    return generateSequence(e.start) { it.plus(DatePeriod(days = 1)) }.takeWhile { it <= e.end }.map { d ->
        val severity = mine.flatMap { s -> s.alerts.filter { it.date == d && it.type.kind() == e.kind } }.map { it.type }.maxByOrNull { it.precedence() }
        EventNight(d, extreme(mine.mapNotNull { fetched(it.forecast, d) }), severity)
    }.toList()
}

/**
 * The lowest forecast maximum on [date] among [e]'s plants' places, so a day counts as above freezing only where it is
 * for all of them. Null where none has a fetched reading: a day filled from climatology is not a forecast.
 */
fun eventHigh(e: AlertEvent, statuses: List<PlantStatus>, date: LocalDate): Double? {
    val ids = e.plants.map { it.id }.toSet()
    return statuses.filter { it.plant.id in ids }
        .mapNotNull { s -> s.forecast.find { it.date == date && it.quality != WeatherQuality.CLIMATOLOGY_FILL }?.tMaxC }
        .minOrNull()
}

/**
 * A Done or Dismiss the person gave an event, as stored. [dismissedOn] is null for Done.
 * Dates are ISO strings, as everywhere else in storage.
 */
@Serializable
data class AlertAck(
    val kind: AlertKind,
    val start: String,
    val end: String,
    val severity: AlertType,
    val plantIds: Set<Long>,
    val dismissedOn: String? = null,
) {
    fun overlaps(e: AlertEvent) = kind == e.kind && LocalDate.parse(start) <= e.end && e.start <= LocalDate.parse(end)

    companion object {
        fun of(e: AlertEvent, dismissedOn: LocalDate? = null) =
            AlertAck(e.kind, e.start.toString(), e.end.toString(), e.severity, e.plants.map { it.id }.toSet(), dismissedOn?.toString())
    }
}

/**
 * Applies the stored acks to today's events. An ack matches an event of the same kind whose range overlaps
 * its own, so an event keeps its identity when a forecast refresh shifts or extends its range.
 *
 * Done hides the event until it gets more severe or a plant not in it at Done time joins it; a matched Done
 * takes the event's later end, so an extended event stays hidden until its new end. Dismiss hides the event
 * on the day it was given, unless it gets more severe. Returns the visible events and the acks to keep: those whose range has ended and
 * dismissals from earlier days are dropped.
 */
fun applyAcks(events: List<AlertEvent>, acks: List<AlertAck>, today: LocalDate): Pair<List<AlertEvent>, List<AlertAck>> {
    val kept = acks.filter { LocalDate.parse(it.end) >= today && (it.dismissedOn == null || LocalDate.parse(it.dismissedOn) == today) }.toMutableList()
    val visible = events.filter { e ->
        // A frost warning that turned strong after "not now" is the dangerous case: it must not stay hidden.
        val dismissed = kept.any { it.dismissedOn != null && it.overlaps(e) && e.severity.rank() <= it.severity.rank() }
        val i = kept.indexOfFirst { it.dismissedOn == null && it.overlaps(e) && e.severity.rank() <= it.severity.rank() && it.plantIds.containsAll(e.plants.map { p -> p.id }) }
        if (i >= 0 && e.end > LocalDate.parse(kept[i].end)) kept[i] = kept[i].copy(end = e.end.toString())
        !dismissed && i < 0
    }
    return visible to kept
}

/** The acks after Done or Dismiss on [e]: a new ack replaces any earlier one of the same type for the same event. */
fun acked(acks: List<AlertAck>, e: AlertEvent, dismissedOn: LocalDate?): List<AlertAck> =
    acks.filterNot { (it.dismissedOn == null) == (dismissedOn == null) && it.overlaps(e) } + AlertAck.of(e, dismissedOn)

/**
 * Whether the notifications already posted ([posted], stored as acks without a dismissal) told the person
 * about [e]. Matched by overlap, as the acks are, so the event keeps its identity while its start moves to today
 * or a refresh shifts it; it notifies again only once it is more severe or reaches a plant none of them named.
 */
fun alreadyPosted(posted: List<AlertAck>, e: AlertEvent): Boolean {
    val same = posted.filter { it.overlaps(e) }
    return same.isNotEmpty() && same.maxOf { it.severity.rank() } >= e.severity.rank() &&
        same.flatMap { it.plantIds }.containsAll(e.plants.map { it.id })
}

private val ackListSerializer = ListSerializer(AlertAck.serializer())

fun encodeAckList(acks: List<AlertAck>): String = Json.encodeToString(ackListSerializer, acks)

/** An unreadable value reads as none. */
fun decodeAckList(text: String?): List<AlertAck> =
    text?.let { runCatching { Json.decodeFromString(ackListSerializer, it) }.getOrNull() } ?: emptyList()

private val legacyKey = Regex("""^(\d+)-([A-Z_]+)-(\d{4}-\d{2}-\d{2})$""")

/**
 * A per-plant alert posted before alerts were grouped into events ("<plant id>-<type>-<date>"), as a posted
 * record, so the first run after the update does not notify again. Null for any other key.
 */
fun legacyPosted(key: String): AlertAck? {
    val (id, type, date) = legacyKey.matchEntire(key)?.destructured ?: return null
    val t = AlertType.entries.find { it.name == type } ?: return null
    return AlertAck(t.kind(), date, date, t, setOf(id.toLong()))
}
