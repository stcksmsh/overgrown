// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.data

import com.kostavukicevic.plants.caredb.CareDb
import com.kostavukicevic.plants.caredb.CareGroups
import com.kostavukicevic.plants.caredb.Context
import com.kostavukicevic.plants.caredb.Season
import com.kostavukicevic.plants.caredb.toProfile
import com.kostavukicevic.plants.engine.Action
import com.kostavukicevic.plants.engine.Alert
import com.kostavukicevic.plants.engine.CareProfile
import com.kostavukicevic.plants.engine.Coefficients
import com.kostavukicevic.plants.engine.Engine
import com.kostavukicevic.plants.engine.EngineState
import com.kostavukicevic.plants.engine.Event
import com.kostavukicevic.plants.engine.HoldReason
import com.kostavukicevic.plants.engine.LightClass
import com.kostavukicevic.plants.engine.Moisture
import com.kostavukicevic.plants.engine.Place
import com.kostavukicevic.plants.engine.Plant
import com.kostavukicevic.plants.engine.Pot
import com.kostavukicevic.plants.engine.PotMaterial
import com.kostavukicevic.plants.engine.PotShape
import com.kostavukicevic.plants.engine.RainExposure
import com.kostavukicevic.plants.engine.Solar
import com.kostavukicevic.plants.engine.WaterBalance
import com.kostavukicevic.plants.engine.WaterStrategy
import com.kostavukicevic.plants.engine.WeatherDay
import com.kostavukicevic.plants.engine.WeatherQuality
import com.kostavukicevic.plants.engine.WindExposure
import com.kostavukicevic.plants.engine.WindowFacing
import com.kostavukicevic.plants.weather.Climatology
import com.kostavukicevic.plants.weather.DailyWeather
import com.kostavukicevic.plants.weather.Series
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.Month
import kotlinx.datetime.daysUntil
import kotlinx.datetime.minus
import kotlinx.datetime.number
import kotlinx.datetime.plus
import kotlin.math.roundToInt

/** Everything the app shows about one plant today. */
data class PlantStatus(
    val plant: PlantEntity,
    val place: PlaceEntity,
    val engine: Plant,
    val state: EngineState,
    /** What to do today; [Action.None] while snoozed. */
    val today: Action,
    val alerts: List<Alert>,
    /** The first day, from today, the engine expects to prompt, if within the forecast. */
    val nextPrompt: Pair<LocalDate, Action>?,
    /** Prompts return on this day. */
    val snoozedUntil: LocalDate?,
    /** Days of the replay filled from climatology, for the "data is stale" hint. */
    val gapDays: Int,
    val careSource: CareSource,
    /** Feeding and repotting due today, from the care data's season fields. */
    val reminders: List<Reminder> = emptyList(),
    /** The first day after today a reminder is due, if nothing more is logged. */
    val nextReminder: LocalDate? = null,
    /** The days from today the alerts were read from: the forecast outdoors, filled from climatology past its end. */
    val forecast: List<WeatherDay> = emptyList(),
    /** The last day a watering was logged, if any. */
    val lastWatered: LocalDate? = null,
    /** The indoor place an outdoor plant was brought into and is in today; null when it is at its own place. */
    val inside: PlaceEntity? = null,
    /** The soil answers (by event id) given in the context the plant is in today, inside or at its own place: the ones its K learned from (D116). */
    val answersHere: Set<Long> = emptySet(),
    /** Show the cold-glass line: a tender plant in a cool indoor spot in the long-night half of the year (D150). */
    val coldGlass: Boolean = false,
)

enum class CareSource { SPECIES, ARCHETYPE, GENERIC }

enum class Reminder { FEED, REPOT }

/** What [Planner.growthQuestion] weighs for one plant. */
data class GrowthFacts(
    val plant: PlantEntity,
    val place: PlaceEntity,
    val season: Season?,
    /** The day of the newest SIZED event. */
    val lastSized: LocalDate? = null,
    /** The day "Not now" was last tapped for the plant. */
    val notNow: LocalDate? = null,
    /** The plant needs water or a soil check today. */
    val asked: Boolean = false,
) {
    /** The day the plant's width was last known: its newest SIZED event's, or the day it was added. */
    val since: LocalDate get() = LocalDate.parse(plant.addedOn ?: plant.acquiredOn).let { added -> lastSized?.let { maxOf(added, it) } ?: added }
}

/**
 * How warm an indoor spot is, picked by the person instead of a typed temperature. Each is a typical temperature for
 * such a spot, a PRIOR in [Coefficients] (owner decision D114); WARM is the engine's indoor reference, so it changes nothing.
 */
enum class Warmth(val roomTempC: Double) {
    WARM(Coefficients.INDOOR_TEMP_REFERENCE_C),
    COOL_SPOT(Coefficients.ROOM_TEMP_COOL_SPOT_C),
    COLD_ROOM(Coefficients.ROOM_TEMP_COLD_ROOM_C),
    VERY_COLD(Coefficients.ROOM_TEMP_VERY_COLD_C),
    BY_HEATER(Coefficients.ROOM_TEMP_BY_HEATER_C);

    companion object {
        /** A stored or imported name; anything unknown reads as [WARM]. */
        fun of(name: String?): Warmth = entries.firstOrNull { it.name == name } ?: WARM
    }
}

/**
 * Turns stored facts into the engine's view of a plant. Nothing derived is stored: the engine
 * replays from the plant's first day over the stored weather and events, so a change to the
 * engine or an import gives consistent results. The engine is deterministic, so replay is exact.
 */
object Planner {

    const val FORECAST_DAYS = 10

    /** Indoors the light is the plant's own spot; the place gives latitude, dry air, warmth and, outdoors, the exposure. */
    fun enginePlace(p: PlaceEntity, plant: PlantEntity): Place = if (p.outdoor) {
        Place.Outdoor(p.latitude, RainExposure.valueOf(p.rainExposure), WindExposure.valueOf(p.windExposure))
    } else {
        Place.Indoor(
            p.latitude, plant.lightClass?.let(LightClass::valueOf) ?: LightClass.MEDIUM, plant.lux, p.dryAir, Warmth.of(p.warmth).roomTempC,
            plant.windowFacing?.let(WindowFacing::valueOf), plant.lightSetOn?.let(LocalDate::parse),
        )
    }

    /** Species data for the plant's context, else its archetype's defaults, else engine defaults. */
    fun profile(plant: PlantEntity, place: PlaceEntity, db: CareDb?): Pair<CareProfile, CareSource> {
        careGroups(plant.speciesSlug, null, place.outdoor, db)?.let { return it.toProfile() to CareSource.SPECIES }
        careGroups(null, plant.archetypeId, place.outdoor, db)?.let { return it.toProfile() to CareSource.ARCHETYPE }
        return CareProfile(WaterStrategy.DRY_TOP_PART) to CareSource.GENERIC
    }

    /** Season fields, resolved like [profile]: species for the plant's context, else its archetype. */
    fun season(plant: PlantEntity, place: PlaceEntity, db: CareDb?): Season? =
        careGroups(plant.speciesSlug, plant.archetypeId, place.outdoor, db)?.season

    /**
     * The care values a plant picked as [speciesSlug] or [archetypeId] gets outdoors or indoors, resolved like [profile]:
     * species data for the context, else the archetype's defaults. Null when neither is in [db].
     */
    fun careGroups(speciesSlug: String?, archetypeId: String?, outdoor: Boolean, db: CareDb?): CareGroups? {
        val context = if (outdoor) Context.OUTDOOR_CONTAINER else Context.INDOOR
        speciesSlug?.let { slug -> db?.species(slug)?.let { return it.groupsFor(context) } }
        return archetypeId?.let { db?.archetypes?.get(it)?.defaults }
    }

    /**
     * Feeding is due in a feeding month (shifted six months south of the equator) when there has
     * been no FED event within the feeding interval. Repotting is due once the repot interval has
     * passed since the last repot, else since the plant was acquired. A missing field means no
     * reminder of that kind.
     */
    fun reminders(plant: PlantEntity, place: PlaceEntity, events: List<EventEntity>, season: Season?, today: LocalDate): List<Reminder> =
        reminderDates(plant, place, events, season, today).filterValues { it == today }.keys.toList()

    /** The first day on or after [from] each reminder is due, if nothing more is logged. */
    fun reminderDates(plant: PlantEntity, place: PlaceEntity, events: List<EventEntity>, season: Season?, from: LocalDate): Map<Reminder, LocalDate> {
        val out = LinkedHashMap<Reminder, LocalDate>()
        val months = season?.feedingMonthsNorthernHemisphere
        val weeks = season?.feedingIntervalWeeks
        if (months != null && weeks != null) {
            val local = localMonths(months, place)
            val lastFed = events.filter { it.type == "FED" }.maxOfOrNull { LocalDate.parse(it.date) }
            var d = maxOf(from, lastFed?.plus(DatePeriod(days = weeks * 7)) ?: from)
            // Within a year the date reaches a feeding month, if there is one.
            repeat(12) { if (d.month.number !in local) d = LocalDate(d.year, d.month, 1).plus(DatePeriod(months = 1)) }
            if (d.month.number in local) out[Reminder.FEED] = d
        }
        season?.repotIntervalMonths?.let { interval ->
            val since = LocalDate.parse(plant.lastRepotOn ?: plant.acquiredOn)
            out[Reminder.REPOT] = maxOf(from, since.plus(DatePeriod(months = interval)))
        }
        return out
    }

    /** Northern-hemisphere [months] as they fall at [place]: six months later south of the equator. */
    private fun localMonths(months: Collection<Int>, place: PlaceEntity): Set<Int> =
        (if (place.latitude < 0) months.map { (it + 5) % 12 + 1 } else months).toSet()

    /** PRIOR: days from one width to the next question. In eight weeks of the season a growing plant has widened enough to see. */
    const val GROWTH_QUESTION_DAYS = 56

    /** PRIOR: days "Not now" holds the question. Long enough not to nag, short enough to ask again within the season. */
    const val GROWTH_NOT_NOW_DAYS = 14

    /** PRIOR: April to September. Most plants grow in the longer days, when the care data has no feeding months to say so. */
    val GROWTH_MONTHS_NORTHERN_HEMISPHERE = (4..9).toList()

    /**
     * The plant to ask "Has it grown?" on [today], or null (D173): the one waiting longest since its last width, or
     * since it was added, of those in season, not asked for water or soil today and not put off lately. A width stored
     * or a "Not now" given today is the day's one answer, so nobody is asked after it.
     */
    fun growthQuestion(plants: List<GrowthFacts>, today: LocalDate): PlantEntity? {
        if (plants.any { it.lastSized == today || it.notNow == today }) return null
        return plants.filter { f ->
            val months = f.season?.feedingMonthsNorthernHemisphere?.ifEmpty { null } ?: GROWTH_MONTHS_NORTHERN_HEMISPHERE
            !f.asked && today.month.number in localMonths(months, f.place) &&
                f.since.daysUntil(today) >= GROWTH_QUESTION_DAYS &&
                (f.notNow == null || f.notNow.daysUntil(today) >= GROWTH_NOT_NOW_DAYS)
        }.minWithOrNull(compareBy({ it.since }, { it.plant.name }, { it.plant.id }))?.plant
    }

    fun pot(plant: PlantEntity) = Pot(
        substrateVolumeL = plant.potVolumeL,
        heightCm = plant.potHeightCm,
        shape = PotShape.valueOf(plant.potShape),
        material = PotMaterial.valueOf(plant.potMaterial),
        drainageHoles = plant.drainageHoles,
    )

    fun enginePlant(plant: PlantEntity, place: PlaceEntity, profile: CareProfile) = Plant(
        profile = profile,
        canopyWidthCm = plant.canopyWidthCm,
        pot = pot(plant),
        place = enginePlace(place, plant),
    )

    fun event(e: EventEntity): Event? {
        val date = LocalDate.parse(e.date)
        return when (e.type) {
            "WATERED" -> Event.Watered(date, e.ranOutOfBottom ?: false, e.moisture?.let(Moisture::valueOf))
            "CHECK_IN" -> Event.CheckIn(date, Moisture.valueOf(requireNotNull(e.moisture) { "check-in without an answer" }))
            "MOVED" -> Event.Moved(date)
            "REPOTTED" -> Event.Repotted(date)
            else -> null // SNOOZED, FED and SIZED change no watering state themselves
        }
    }

    fun daily(w: WeatherDayEntity) = DailyWeather(
        LocalDate.parse(w.date), w.tMinC, w.tMaxC, w.precipitationMm, w.meanWindMs, w.meanRelativeHumidityPct, w.et0Mm,
    )

    fun climatology(rows: List<ClimatologyEntity>): Climatology? = rows.takeIf { it.isNotEmpty() }?.let {
        Climatology(it.associate { r ->
            Month(r.month) to DailyWeather(LocalDate(2000, r.month, 1), r.tMinC, r.tMaxC, r.precipitationMm, r.meanWindMs, r.meanRelativeHumidityPct, r.et0Mm)
        })
    }

    /**
     * Indoors the engine reads only each day's date (for day length), so no weather is needed:
     * one day per date at the indoor reference temperature, which keeps the heat and winter
     * rules that read temperature neutral. Stored weather for the place, if any, is ignored.
     */
    fun indoorDays(from: LocalDate, to: LocalDate): List<WeatherDay> {
        val out = ArrayList<WeatherDay>()
        var d = from
        while (d <= to) {
            out += indoorDay(d)
            d = d.plus(DatePeriod(days = 1))
        }
        return out
    }

    private fun indoorDay(d: LocalDate) = WeatherDay(d, Coefficients.INDOOR_TEMP_REFERENCE_C, Coefficients.INDOOR_TEMP_REFERENCE_C, 0.0)

    /**
     * An outdoor plant brought into [inside] for a while: the same plant and care, drying as an indoor plant there.
     * The light is the plant's own [light], asked when it is brought in (D136). A plant brought in before it had one
     * keeps the light its spot stored then, else the engine's indoor default. The warmth is the place's; the window and
     * the day the light was set are the plant's, asked with the light (D141).
     */
    fun insidePlant(outdoor: Plant, plant: PlantEntity, inside: PlaceEntity): Plant = outdoor.copy(
        place = Place.Indoor(
            inside.latitude, (plant.lightClass ?: inside.lightClass)?.let(LightClass::valueOf) ?: LightClass.MEDIUM, null, inside.dryAir,
            Warmth.of(inside.warmth).roomTempC, plant.windowFacing?.let(WindowFacing::valueOf), plant.lightSetOn?.let(LocalDate::parse),
        ),
    )

    fun status(
        plant: PlantEntity,
        place: PlaceEntity,
        events: List<EventEntity>,
        weather: List<WeatherDayEntity>,
        climatology: List<ClimatologyEntity>,
        db: CareDb?,
        today: LocalDate,
        /** Every place, to find where a plant brought inside is; a place that is gone or not indoors counts as outside. */
        places: List<PlaceEntity> = emptyList(),
        /** How many days from today to plan; past the stored forecast an outdoor place's days are typical weather. */
        days: Int = FORECAST_DAYS,
    ): PlantStatus {
        val (profile, source) = profile(plant, place, db)
        val season = season(plant, place, db)
        val enginePlant = enginePlant(plant, place, profile)
        val start = minOf(LocalDate.parse(plant.acquiredOn), today)
        val end = today.plus(DatePeriod(days = days - 1))
        val series = if (place.outdoor) {
            Series.build(
                weather.associate { LocalDate.parse(it.date) to daily(it) },
                from = start, to = end, today = today,
                climatology = climatology(climatology),
            )
        } else {
            indoorDays(start, end)
        }
        val byDate = series.associateBy { it.date }
        val eventsByDate = events.groupBy { LocalDate.parse(it.date) }

        // The replay uses the current pot throughout, so the repot advice counts as given only
        // from days the person could have seen it for that pot: it is re-armed on the day the
        // plant was added (the acquisition date may be earlier) and on the day the pot was last
        // edited, as a Repotted event re-arms it.
        val rearmOn = setOfNotNull(plant.addedOn, plant.potChangedOn).map(LocalDate::parse)
        // Only an outdoor plant is brought inside. A day's events come before its drying, so a move counts from its own
        // day, and "Taken out" on the day it came in leaves that day outside.
        val indoorPlaces = if (place.outdoor) places.filter { !it.outdoor }.associateBy { it.id } else emptyMap()
        var inside: PlaceEntity? = null
        // Each day is replayed with the width it had, or growth would raise the use of every past day and the past answers
        // would then teach a lower K (D171). A width dated before the replay starts is the one it starts with.
        var sized = enginePlant.copy(
            canopyWidthCm = events.lastOrNull { it.type == "SIZED" && LocalDate.parse(it.date) < start }?.widthCm ?: plant.startWidthCm ?: plant.canopyWidthCm,
        )
        fun current() = inside?.let { insidePlant(sized, plant, it) } ?: sized
        var state = Engine.initial(enginePlant)
        val answersInside = HashSet<Long>()
        val answersOutside = HashSet<Long>()
        fun applyEvents(day: LocalDate) = eventsByDate[day]?.forEach { e ->
            when (e.type) {
                "BROUGHT_IN" -> inside = e.placeId?.let(indoorPlaces::get)
                "TAKEN_OUT" -> inside = null
                "SIZED" -> e.widthCm?.let { sized = sized.copy(canopyWidthCm = it) }
            }
            val answersThere = if (inside != null) answersInside else answersOutside
            if (e.moisture != null) answersThere += e.id
            event(e)?.let { state = Engine.apply(current(), state, it) }
        }
        var d = start
        while (d < today) {
            if (d in rearmOn) state = state.copy(repotAdvisedFor = null)
            applyEvents(d)
            (if (inside != null) indoorDay(d) else byDate[d])?.let { state = Engine.advance(current(), state, it) }
            d = d.plus(DatePeriod(days = 1))
        }
        if (today in rearmOn) state = state.copy(repotAdvisedFor = null)
        applyEvents(today)

        // Inside, rain does not reach it and its outdoor alerts are not raised: it is an indoor plant until taken out.
        val todayPlant = current()
        // The engine keeps one K inside and one outside (D116); the status shows the one for where the plant is today.
        state = Engine.inContext(todayPlant, state)
        val upcoming: List<WeatherDay> = if (inside != null) indoorDays(today, end) else series.filter { it.date >= today }
        // A snooze holds prompts until the day it names (the day they return); a later watering or soil answer ends it.
        val lastSnooze = events.lastOrNull { it.type == "SNOOZED" }
        val actedSince = lastSnooze != null && events.any { (it.type == "WATERED" || it.type == "CHECK_IN") && it.id > lastSnooze.id }
        val snoozedUntil = lastSnooze?.takeIf { !actedSince }?.snoozedUntil?.let(LocalDate::parse)?.takeIf { it > today }
        val rec = if (upcoming.isNotEmpty()) Engine.recommend(todayPlant, state, upcoming) else null
        val todayAction = when {
            rec == null -> Action.None
            snoozedUntil != null && rec.action.isPrompt() -> Action.None
            else -> rec.action
        }

        var next: Pair<LocalDate, Action>? = null
        var s = state
        for (i in upcoming.indices) {
            val day = upcoming[i]
            val a = Engine.recommend(todayPlant, s, upcoming.drop(i)).action
            if (a.isPrompt() && (snoozedUntil == null || day.date >= snoozedUntil)) { next = day.date to a; break }
            s = Engine.advance(todayPlant, s, day)
        }

        return PlantStatus(
            plant = plant, place = place, engine = todayPlant, state = state,
            today = todayAction, alerts = rec?.alerts ?: emptyList(), nextPrompt = next, snoozedUntil = snoozedUntil,
            gapDays = series.count { it.date < today && it.quality == WeatherQuality.CLIMATOLOGY_FILL },
            careSource = source,
            reminders = reminders(plant, place, events, season, today),
            nextReminder = reminderDates(plant, place, events, season, today.plus(DatePeriod(days = 1))).values.minOrNull(),
            forecast = upcoming,
            lastWatered = events.filter { it.type == "WATERED" }.maxOfOrNull { LocalDate.parse(it.date) },
            inside = inside,
            answersHere = if (inside != null) answersInside else answersOutside,
            coldGlass = coldGlass(inside ?: place, profile.minTempC, today),
        )
    }

    /**
     * A tender plant (care minimum at or above [Coefficients.TENDER_MIN_TEMP_C]) in the indoor spot it is in today,
     * picked as a cool spot by a window, while nights are longer than days there (D150). An unknown minimum shows nothing.
     */
    fun coldGlass(spot: PlaceEntity, minTempC: Double?, today: LocalDate): Boolean =
        !spot.outdoor && Warmth.of(spot.warmth) == Warmth.COOL_SPOT &&
            minTempC != null && minTempC >= Coefficients.TENDER_MIN_TEMP_C &&
            Solar.longNights(spot.latitude, today.dayOfYear)
}

fun Action.isPrompt() = this is Action.WaterNow || this is Action.CheckSoil || this == Action.RepotOrWaterDaily

/** A watering before a trip: [doseMl] refills the pot today; [checkFirst] when the planner asks for a soil check. */
data class WaterBefore(val status: PlantStatus, val doseMl: Int, val checkFirst: Boolean) {
    val tick: String get() = waterTick(status.plant.id)
}

/** A cold or heat event inside a trip, with only the plants and days it reaches there. */
data class ProtectBefore(val event: AlertEvent) {
    /** Kind and plants, not days: a forecast refresh that moves the event keeps the tick. */
    val tick: String get() = "protect-${event.kind}-${event.plants.map { it.id }.sorted().joinToString(",")}"
}

/**
 * A plant whose watering or soil check falls due while away but is held today ([reason]): it is checked on the
 * return, so the line says why it waits.
 */
data class HeldBefore(val status: PlantStatus, val reason: HoldReason) {
    val tick: String get() = "held-${status.plant.id}"
}

/** The tick of [plantId]'s watering before a trip. */
fun waterTick(plantId: Long) = "water-$plantId"

/**
 * A tick as stored: the line's tick, the day it was ticked on and the event the tick logged, if any, so unticking
 * removes that event and no other. [checked] when the event is a soil check that found the pot still moist.
 */
fun tickedOn(tick: String, day: LocalDate, event: Long? = null, checked: Boolean = false) =
    "$tick@$day" + (event?.let { "#" + (if (checked) "checked" else "watered") + "=" + it } ?: "")

/** The event a stored [tickedOn] value logged, or null. */
fun tickedEvent(stored: String): Long? = stored.substringAfter('#', "").substringAfter('=', "").toLongOrNull()

/**
 * What to do before a trip, from the day it is saved to the end of its leave day, and the lines ticked for it.
 * [forecastEnd] is the forecast's last day when the trip runs past it: the days after it are planned on typical weather.
 */
data class BeforeYouGo(
    val trip: AwayPeriod,
    val water: List<WaterBefore>,
    val protect: List<ProtectBefore>,
    val held: List<HeldBefore>,
    val fine: List<PlantEntity>,
    val forecastEnd: LocalDate?,
    val ticks: Set<String>,
    /** The ticked water lines answered "still moist" by a soil check rather than watered. */
    val checked: Set<String> = emptySet(),
) {
    /** Plants still to water. */
    val waterLeft: Int get() = water.count { it.tick !in ticks }

    /** Plants still to protect, over the lines not yet ticked. */
    val protectLeft: Int get() = protect.filter { it.tick !in ticks }.sumOf { it.event.plants.size }

    /** Held plants whose line is not yet ticked. */
    val heldLeft: Int get() = held.count { it.tick !in ticks }

    /** Every line's tick, in the card's order. */
    val lines: List<String> get() = water.map { it.tick } + protect.map { it.tick } + held.map { it.tick }
}

/**
 * The plan for [trip] seen on [today], or null after its leave day or with no plants. [stored] are [tickedOn] values.
 *
 * A plant is to be watered when the planner's next prompt falls before [AwayPeriod.back], unless it was watered today
 * or today's action holds watering (frost, cold); a ticked one stays listed. A held plant due before the return gets
 * a held line instead, saying why it waits. A watering ticked before the day before leaving has dried out by then and does not count,
 * except on the day it was ticked, so a line does not untick itself as soon as it is ticked. Outdoor cold alerts
 * count for the nights away (a cold day is the night that ends on it, so the days after [AwayPeriod.leave] up to [AwayPeriod.back]), heat alerts for the days from
 * leave to back. Only events with a "What to do" page among [visible] count, since the line opens it.
 */
fun beforeYouGo(statuses: List<PlantStatus>, visible: List<AlertEvent>, trip: AwayPeriod, today: LocalDate, stored: Set<String>): BeforeYouGo? {
    if (statuses.isEmpty() || today > trip.leave) return null
    val freshFrom = trip.leave.minus(DatePeriod(days = 1))
    val valid = stored.filter { raw ->
        val on = LocalDate.Formats.ISO.parseOrNull(raw.substringAfter('@', "").substringBefore('#'))
        !raw.startsWith("water-") || on != null && (on >= freshFrom || on == today)
    }
    val ticks = valid.map { it.substringBefore('@') }.toSet()
    val checked = valid.filter { it.substringAfter('#', "").startsWith("checked=") }.map { it.substringBefore('@') }.toSet()
    val dueBeforeBack = { s: PlantStatus -> s.nextPrompt.let { it != null && it.first < trip.back } }
    val water = statuses.filter { s ->
        s.today !is Action.Hold && (waterTick(s.plant.id) in ticks || s.lastWatered != today && dueBeforeBack(s))
    }.sortedWith(compareBy({ it.plant.name }, { it.plant.id }))
        .map { WaterBefore(it, WaterBalance.doseMl(it.state.depletion, it.engine).roundToInt(), it.nextPrompt?.second is Action.CheckSoil) }
    val away = statuses.filter { it.place.outdoor }.map { s ->
        s.copy(alerts = s.alerts.filter { a ->
            when (a.type.kind()) {
                AlertKind.COLD -> a.date > trip.leave && a.date <= trip.back
                AlertKind.HEAT -> a.date >= trip.leave && a.date <= trip.back
                else -> false
            }
        })
    }
    val protect = alertEvents(away, today).filter { eventFor(visible, it.kind, it.start, today) != null }.map(::ProtectBefore)
    // A plant held today gets no water line; with a check or watering due before the return it gets a held line.
    val held = statuses.filter { it.today is Action.Hold && dueBeforeBack(it) }.sortedWith(compareBy({ it.plant.name }, { it.plant.id }))
        .map { HeldBefore(it, (it.today as Action.Hold).reason) }
    val busy = (water.map { it.status } + held.map { it.status }).map { it.plant.id }.toSet() + protect.flatMap { p -> p.event.plants.map { it.id } }
    val fine = statuses.map { it.plant }.filter { it.id !in busy }.sortedWith(compareBy({ it.name }, { it.id }))
    val end = today.plus(DatePeriod(days = Planner.FORECAST_DAYS - 1))
    return BeforeYouGo(trip, water, protect, held, fine, end.takeIf { trip.back > it.plus(DatePeriod(days = 1)) }, ticks, checked)
}
