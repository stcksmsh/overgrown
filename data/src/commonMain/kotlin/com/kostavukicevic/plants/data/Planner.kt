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
import com.kostavukicevic.plants.engine.LightClass
import com.kostavukicevic.plants.engine.Moisture
import com.kostavukicevic.plants.engine.Place
import com.kostavukicevic.plants.engine.Plant
import com.kostavukicevic.plants.engine.Pot
import com.kostavukicevic.plants.engine.PotMaterial
import com.kostavukicevic.plants.engine.PotShape
import com.kostavukicevic.plants.engine.RainExposure
import com.kostavukicevic.plants.engine.WaterStrategy
import com.kostavukicevic.plants.engine.WeatherDay
import com.kostavukicevic.plants.engine.WeatherQuality
import com.kostavukicevic.plants.engine.WindExposure
import com.kostavukicevic.plants.weather.Climatology
import com.kostavukicevic.plants.weather.DailyWeather
import com.kostavukicevic.plants.weather.Series
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.Month
import kotlinx.datetime.number
import kotlinx.datetime.plus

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
)

enum class CareSource { SPECIES, ARCHETYPE, GENERIC }

enum class Reminder { FEED, REPOT }

/**
 * Turns stored facts into the engine's view of a plant. Nothing derived is stored: the engine
 * replays from the plant's first day over the stored weather and events, so a change to the
 * engine or an import gives consistent results. The engine is deterministic, so replay is exact.
 */
object Planner {

    const val FORECAST_DAYS = 10

    /** Indoors the light is the plant's own spot; the place gives latitude, dry air and, outdoors, the exposure. */
    fun enginePlace(p: PlaceEntity, plant: PlantEntity): Place = if (p.outdoor) {
        Place.Outdoor(p.latitude, RainExposure.valueOf(p.rainExposure), WindExposure.valueOf(p.windExposure))
    } else {
        Place.Indoor(p.latitude, plant.lightClass?.let(LightClass::valueOf) ?: LightClass.MEDIUM, plant.lux, p.dryAir)
    }

    /** Species data for the plant's context, else its archetype's defaults, else engine defaults. */
    fun profile(plant: PlantEntity, place: PlaceEntity, db: CareDb?): Pair<CareProfile, CareSource> {
        val context = if (place.outdoor) Context.OUTDOOR_CONTAINER else Context.INDOOR
        plant.speciesSlug?.let { slug -> db?.species(slug)?.let { return it.groupsFor(context).toProfile() to CareSource.SPECIES } }
        plant.archetypeId?.let { id -> db?.archetypes?.get(id)?.let { return it.defaults.toProfile() to CareSource.ARCHETYPE } }
        return CareProfile(WaterStrategy.DRY_TOP_PART) to CareSource.GENERIC
    }

    /** Season fields, resolved like [profile]: species for the plant's context, else its archetype. */
    fun season(plant: PlantEntity, place: PlaceEntity, db: CareDb?): Season? {
        val context = if (place.outdoor) Context.OUTDOOR_CONTAINER else Context.INDOOR
        plant.speciesSlug?.let { slug -> db?.species(slug)?.let { return it.groupsFor(context).season } }
        plant.archetypeId?.let { id -> db?.archetypes?.get(id)?.let { return it.defaults.season } }
        return null
    }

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
     * The lowest fetched forecast minimum from today for [placeId], read from the statuses of the plants there, as the
     * cold alerts read it. Days filled from climatology are not a forecast. Null when the place has none.
     */
    fun forecastMinC(statuses: List<PlantStatus>, placeId: Long): Double? =
        statuses.filter { it.place.id == placeId && it.place.outdoor }
            .flatMap { it.forecast }
            .filter { it.quality != WeatherQuality.CLIMATOLOGY_FILL }
            .minOfOrNull { it.tMinC }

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
            val local = (if (place.latitude < 0) months.map { (it + 5) % 12 + 1 } else months).toSet()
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

    fun pot(plant: PlantEntity) = Pot(
        substrateVolumeL = plant.potVolumeL,
        heightCm = plant.potHeightCm,
        shape = PotShape.valueOf(plant.potShape),
        material = PotMaterial.valueOf(plant.potMaterial),
        drainageHoles = plant.drainageHoles,
        inNurseryPot = plant.inNurseryPot,
        rootBound = plant.rootBound,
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
            else -> null // SNOOZED and FED change no watering state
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
            out += WeatherDay(d, Coefficients.INDOOR_TEMP_REFERENCE_C, Coefficients.INDOOR_TEMP_REFERENCE_C, 0.0)
            d = d.plus(DatePeriod(days = 1))
        }
        return out
    }

    fun status(
        plant: PlantEntity,
        place: PlaceEntity,
        events: List<EventEntity>,
        weather: List<WeatherDayEntity>,
        climatology: List<ClimatologyEntity>,
        db: CareDb?,
        today: LocalDate,
    ): PlantStatus {
        val (profile, source) = profile(plant, place, db)
        val season = season(plant, place, db)
        val enginePlant = enginePlant(plant, place, profile)
        val start = minOf(LocalDate.parse(plant.acquiredOn), today)
        val end = today.plus(DatePeriod(days = FORECAST_DAYS - 1))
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
        var state = Engine.initial(enginePlant)
        var d = start
        while (d < today) {
            if (d in rearmOn) state = state.copy(repotAdvisedFor = null)
            eventsByDate[d]?.forEach { e -> event(e)?.let { state = Engine.apply(enginePlant, state, it) } }
            byDate[d]?.let { state = Engine.advance(enginePlant, state, it) }
            d = d.plus(DatePeriod(days = 1))
        }
        if (today in rearmOn) state = state.copy(repotAdvisedFor = null)
        eventsByDate[today]?.forEach { e -> event(e)?.let { state = Engine.apply(enginePlant, state, it) } }

        val upcoming: List<WeatherDay> = series.filter { it.date >= today }
        // A snooze holds prompts until the day it names (the day they return); a later watering ends it.
        val lastSnooze = events.lastOrNull { it.type == "SNOOZED" }
        val wateredSince = lastSnooze != null && events.any { it.type == "WATERED" && it.id > lastSnooze.id }
        val snoozedUntil = lastSnooze?.takeIf { !wateredSince }?.snoozedUntil?.let(LocalDate::parse)?.takeIf { it > today }
        val rec = if (upcoming.isNotEmpty()) Engine.recommend(enginePlant, state, upcoming) else null
        val todayAction = when {
            rec == null -> Action.None
            snoozedUntil != null && rec.action.isPrompt() -> Action.None
            else -> rec.action
        }

        var next: Pair<LocalDate, Action>? = null
        var s = state
        for (i in upcoming.indices) {
            val day = upcoming[i]
            val a = Engine.recommend(enginePlant, s, upcoming.drop(i)).action
            if (a.isPrompt() && (snoozedUntil == null || day.date >= snoozedUntil)) { next = day.date to a; break }
            s = Engine.advance(enginePlant, s, day)
        }

        return PlantStatus(
            plant = plant, place = place, engine = enginePlant, state = state,
            today = todayAction, alerts = rec?.alerts ?: emptyList(), nextPrompt = next, snoozedUntil = snoozedUntil,
            gapDays = series.count { it.date < today && it.quality == WeatherQuality.CLIMATOLOGY_FILL },
            careSource = source,
            reminders = reminders(plant, place, events, season, today),
            nextReminder = reminderDates(plant, place, events, season, today.plus(DatePeriod(days = 1))).values.minOrNull(),
            forecast = upcoming,
        )
    }
}

fun Action.isPrompt() = this is Action.WaterNow || this is Action.CheckSoil || this == Action.RepotOrWaterDaily
