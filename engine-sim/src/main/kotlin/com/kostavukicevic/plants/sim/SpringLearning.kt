// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.sim

import com.kostavukicevic.plants.engine.Action
import com.kostavukicevic.plants.engine.DroughtAsymmetry
import com.kostavukicevic.plants.engine.Engine
import com.kostavukicevic.plants.engine.EngineState
import com.kostavukicevic.plants.engine.Event
import com.kostavukicevic.plants.engine.KBelief
import com.kostavukicevic.plants.engine.KContext
import com.kostavukicevic.plants.engine.Learning
import com.kostavukicevic.plants.engine.LightClass
import com.kostavukicevic.plants.engine.Moisture
import com.kostavukicevic.plants.engine.Place
import com.kostavukicevic.plants.engine.Plant
import com.kostavukicevic.plants.engine.Recommendation
import com.kostavukicevic.plants.engine.Solar
import com.kostavukicevic.plants.engine.WaterBalance
import com.kostavukicevic.plants.engine.WateringModel
import com.kostavukicevic.plants.engine.WeatherDay
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.daysUntil
import kotlinx.datetime.plus
import java.io.File
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt
import kotlin.random.Random
import com.kostavukicevic.plants.engine.Coefficients as C

/*
 * Experiments for docs/research/spring-learning.md. Sim only: nothing here is used by the app or by the committed
 * reports, and the truth options it switches on (SpringGrowth, WetLoss) are off in every report.
 */

/** What a variant changes against main's engine; the defaults are main. */
data class SpringConfig(
    val label: String,
    /** Process variance of log K a day, all year. */
    val processVariancePerDay: Double = C.PROCESS_VARIANCE_PER_DAY,
    /** Process variance a day on spring days ([isSpringDay]); null keeps [processVariancePerDay]. */
    val springProcessVariancePerDay: Double? = null,
    /** Variance added once, on the first spring day of the year. */
    val springBump: Double = 0.0,
    /** On spring days an answer moves K at once in either direction, without the second answer the slow side waits for. */
    val springBothFast: Boolean = false,
    /** The same, on every day of the year. */
    val bothFastAlways: Boolean = false,
    /** Outdoors on spring days a drier answer moves K at once and a wetter one waits, as for [DroughtAsymmetry.ALWAYS]. */
    val springDrySideFast: Boolean = false,
    /** The same, outdoors on every day of the year. */
    val drySideFastAlways: Boolean = false,
    /** The 7-day mean temperature a spring day needs. */
    val springMeanC: Double = SPRING_MEAN_C,
    /** A use multiplier rising from 1 to this over [SEASONAL_RAMP_DAYS] from the first spring day; 1 = none. */
    val seasonalFactor: Double = 1.0,
    /** Until the first watering, an answer sets the soil's depletion and leaves K alone. */
    val noKBeforeFirstWatering: Boolean = false,
    /** Prior share of answers that say nothing about the soil (a mixture likelihood); 0 = main. */
    val outlierShare: Double = 0.0,
    /** A wet pot's extra loss, the engine's own form of the truth's [WetLoss]. */
    val wetRate: WetLoss? = null,
    /** What happens to the outdoor K when a plant brought in for the winter is taken out. */
    val takeOut: TakeOut = TakeOut.KEEP,
) {
    companion object {
        const val SEASONAL_RAMP_DAYS = 49
    }
}

enum class TakeOut {
    /** Main (D116): the outdoor K comes back as it was parked, with the daily process variance it gained. */
    KEEP,

    /** The outdoor K comes back with [C.VARIANCE_BUMP_CHANGE] added, as a move adds. */
    BUMP,

    /** The outdoor K starts again from the prior. */
    RESET,
}

data class SpringState(
    val engine: EngineState,
    /** A watering has set the pot's depletion since the plant was added. */
    val watered: Boolean = false,
    /** The first spring day of this year, once seen. */
    val springOnset: LocalDate? = null,
)

const val SPRING_MEAN_C = 8.0

/**
 * A spring day for the engine variants: day length at least 12 h and rising (from the spring equinox to midsummer, in
 * either hemisphere, from signed latitude) with a 7-day mean of at least [SPRING_MEAN_C]. Deliberately not the truth's
 * onset rule ([SiteData.onset]), so a variant is not graded against itself.
 */
fun isSpringDay(latitudeDeg: Double, date: LocalDate, recent: List<WeatherDay>, meanC: Double = SPRING_MEAN_C): Boolean {
    val doy = date.dayOfYear
    val length = Solar.dayLengthHours(latitudeDeg, doy)
    val rising = Solar.dayLengthHours(latitudeDeg, doy % 365 + 1) > length
    val warm = recent.isNotEmpty() && recent.sumOf { it.tMeanC } / recent.size >= meanC
    return length >= 12.0 && rising && warm
}

/** Main's engine with one [SpringConfig] applied around it. With the default config it is main's engine exactly. */
class SpringModel(val config: SpringConfig) : WateringModel<SpringState> {
    override val name = config.label

    override fun initial(plant: Plant) = SpringState(Engine.initial(plant))

    override fun k(state: SpringState) = state.engine.belief.k

    override fun predictedDepletion(plant: Plant, state: SpringState, today: LocalDate) = state.engine.depletion

    /** The seasonal factor on [date], from the onset in [state]. */
    private fun seasonal(state: SpringState, date: LocalDate): Double {
        val onset = state.springOnset ?: return 1.0
        if (config.seasonalFactor == 1.0) return 1.0
        val days = onset.daysUntil(date).coerceIn(0, SpringConfig.SEASONAL_RAMP_DAYS)
        return 1 + (config.seasonalFactor - 1) * days / SpringConfig.SEASONAL_RAMP_DAYS
    }

    private fun shift(s: EngineState, by: Double): EngineState =
        if (by == 0.0) s else s.copy(belief = s.belief.copy(logKMean = s.belief.logKMean + by))

    /** The engine state in [plant]'s context, with the take-out rule applied when the plant has just come back out. */
    private fun prepare(plant: Plant, state: SpringState): SpringState {
        val e = state.engine
        if (e.kContext != KContext.INDOOR || plant.place !is Place.Outdoor) return state
        val swapped = Engine.inContext(plant, e)
        val belief = when (config.takeOut) {
            TakeOut.KEEP -> swapped.belief
            TakeOut.BUMP -> Learning.addVariance(swapped.belief, C.VARIANCE_BUMP_CHANGE)
            TakeOut.RESET -> KBelief()
        }
        return state.copy(engine = swapped.copy(belief = belief, kAtDayStart = belief.k))
    }

    /** The variant's extra wet-pot loss over one day from [depletion], as a share of the bucket. */
    private fun wetExtra(depletion: Double): Double {
        val w = config.wetRate ?: return 0.0
        if (depletion >= w.below) return 0.0
        // d' = rate x (1 - d / below), solved over one day.
        return (w.below - depletion) * (1 - exp(-w.ratePerDay / w.below))
    }

    override fun predictedUseMl(plant: Plant, state: SpringState, day: WeatherDay): Double {
        val s = prepare(plant, state)
        val base = Engine.predictedUseMl(plant, shift(s.engine, ln(seasonal(s, day.date))), day)
        return base + wetExtra(s.engine.depletion) * WaterBalance.capacityMl(plant)
    }

    override fun advance(plant: Plant, state: SpringState, day: WeatherDay): SpringState {
        val s = prepare(plant, state)
        val factor = ln(seasonal(s, day.date))
        var e = shift(Engine.advance(plant, shift(s.engine, factor), day), -factor)
        val extra = wetExtra(s.engine.depletion)
        if (extra > 0) e = e.copy(depletion = min(1.0, e.depletion + extra))

        val spring = isSpringDay(plant.place.latitudeDeg, day.date, e.recent, config.springMeanC)
        val q = if (spring) config.springProcessVariancePerDay ?: config.processVariancePerDay else config.processVariancePerDay
        if (q != C.PROCESS_VARIANCE_PER_DAY) e = e.copy(belief = Learning.addVariance(e.belief, q - C.PROCESS_VARIANCE_PER_DAY))

        var onset = s.springOnset
        // A new year's spring: a day under 12 h clears the onset, and the first spring day after it sets it again.
        if (Solar.dayLengthHours(plant.place.latitudeDeg, day.date.dayOfYear) < 12.0) onset = null
        if (spring && onset == null) {
            onset = day.date
            if (config.springBump > 0) e = e.copy(belief = Learning.addVariance(e.belief, config.springBump))
        }
        return s.copy(engine = e, springOnset = onset)
    }

    override fun recommend(plant: Plant, state: SpringState, upcoming: List<WeatherDay>): Recommendation =
        Engine.recommend(plant, prepare(plant, state).engine, upcoming)

    override fun apply(plant: Plant, state: SpringState, event: Event): SpringState {
        val s = prepare(plant, state)
        return when (event) {
            is Event.CheckIn -> s.copy(engine = checkIn(plant, s, event.moisture, event.date))
            is Event.Watered -> {
                val checked = event.moisture?.let { s.copy(engine = checkIn(plant, s, it, event.date)) } ?: s
                checked.copy(engine = Engine.apply(plant, checked.engine, event.copy(moisture = null)), watered = true)
            }
            else -> s.copy(engine = Engine.apply(plant, s.engine, event))
        }
    }

    /** Main's check-in (`Engine.checkIn`) with the variant's rules for which answers move K and how far. */
    private fun checkIn(plant: Plant, s: SpringState, moisture: Moisture, date: LocalDate): EngineState {
        val e = Engine.inContext(plant, s.engine)
        val spring = isSpringDay(plant.place.latitudeDeg, date, e.recent, config.springMeanC)
        val bothFast = config.bothFastAlways || config.springBothFast && spring
        val outdoor = plant.place is Place.Outdoor
        val drySideFast = if (bothFast) {
            // Make the answer's own direction the fast one: an increase when the band starts above the prediction.
            Learning.band(moisture).start > e.depletion
        } else if (outdoor && (config.drySideFastAlways || config.springDrySideFast && spring)) {
            true
        } else {
            when (plant.profile.droughtAsymmetry) {
                DroughtAsymmetry.NONE -> false
                DroughtAsymmetry.ALWAYS -> true
                DroughtAsymmetry.IN_HEAT -> e.recent.lastOrNull()?.let { it.tMaxC >= C.HEAT_ALERT_MAX_C } ?: false
            }
        }
        val fast = moisture == Moisture.TOO_WET && !plant.pot.drainageHoles
        val update = Learning.update(e.belief, e.depletion, moisture, drySideFast, fast, WaterBalance.kMax(plant))
        var belief = update.belief
        var depletion = update.depletion
        if (config.outlierShare > 0) {
            val w = informativeWeight(e.belief, e.depletion, moisture, fast)
            val m0 = e.belief.logKMean
            val m1 = belief.logKMean
            val mean = w * m1 + (1 - w) * m0
            val second = w * (belief.logKVariance + m1 * m1) + (1 - w) * (e.belief.logKVariance + m0 * m0)
            belief = belief.copy(logKMean = mean, logKVariance = (second - mean * mean).coerceIn(1e-6, C.LOGK_INITIAL_SD * C.LOGK_INITIAL_SD))
            depletion = w * depletion + (1 - w) * e.depletion
        }
        // The pot was never anchored at full: the answer says where the soil is, not how fast the plant drinks.
        if (config.noKBeforeFirstWatering && !s.watered) belief = e.belief
        return e.copy(belief = belief, depletion = depletion, lastSoilCheck = date)
    }

    /**
     * Posterior weight of "the answer is informative" in a mixture of the learning model's likelihood and an answer
     * that says nothing (any of [ANSWER_BANDS] bands, equally likely), with prior weight 1 - [SpringConfig.outlierShare].
     */
    private fun informativeWeight(b: KBelief, predicted: Double, moisture: Moisture, fast: Boolean): Double {
        val r = if (fast) C.OBSERVATION_SD_FAST else C.OBSERVATION_SD
        val d = predicted.coerceAtLeast(C.MIN_PREDICTED_DEPLETION)
        val band = Learning.band(moisture)
        val lo = if (band.start <= 0.0) Double.NEGATIVE_INFINITY else ln(band.start / d)
        val hi = if (band.endInclusive >= 1.0) Double.POSITIVE_INFINITY else ln(band.endInclusive / d)
        val p = b.logKVariance
        val sd = sqrt(p)
        val n = 801
        val step = 12 * sd / (n - 1)
        var l1 = 0.0
        for (i in 0 until n) {
            val x = -6 * sd + step * i
            val density = exp(-0.5 * x * x / p) / sqrt(2 * Math.PI * p)
            val upper = if (hi == Double.POSITIVE_INFINITY) 1.0 else phi((hi - x) / r)
            val lower = if (lo == Double.NEGATIVE_INFINITY) 0.0 else phi((lo - x) / r)
            l1 += density * (upper - lower) * step
        }
        val eps = config.outlierShare
        return (1 - eps) * l1 / ((1 - eps) * l1 + eps / ANSWER_BANDS)
    }

    private fun phi(z: Double): Double = 0.5 * (1 + erf(z / sqrt(2.0)))

    /** Abramowitz and Stegun 7.1.26, as in `Learning`. */
    private fun erf(x: Double): Double {
        val sign = if (x < 0) -1.0 else 1.0
        val ax = abs(x)
        val t = 1.0 / (1.0 + 0.3275911 * ax)
        val y = 1.0 - (((((1.061405429 * t - 1.453152027) * t) + 1.421413741) * t - 0.284496736) * t + 0.254829592) * t * exp(-ax * ax)
        return sign * y
    }

    companion object {
        /** The bands the simulated person answers with: too wet, OK, dry, bone dry. */
        const val ANSWER_BANDS = 4
    }
}

/** How the simulated person departs from the sim report's person, for question 3. */
data class PersonQuirk(
    val label: String,
    /** Added to every answer's perceived depletion; negative answers wetter than the soil is. */
    val extraBias: Double = 0.0,
    /** Share of answers picked at random from the four bands. */
    val randomShare: Double = 0.0,
    /** The person answers a soil check on the day the plant is added, before any watering. */
    val answersOnAddDay: Boolean = false,
    /** The truth's depletion on the add day is drawn from 0 to this; 0 = full, as the engine assumes. */
    val unknownStartMax: Double = 0.0,
)

/** Weather-record indices: the first day run, the last, and the first counted in the metrics. */
data class Season(val start: Int, val end: Int, val measureFrom: Int)

data class SpringResult(
    val stressDays: Int,
    val prompts: Int,
    /** Prompts before [Season.measureFrom]: the winter cost of a variant. */
    val promptsBefore: Int,
    val stillWet: Int,
    val dryOutErrorsDays: List<Double>,
    /** Predicted minus true dry-out day; positive = the model is late. */
    val dryOutSignedDays: List<Double>,
    /** Model's predicted use over the truth's over the season's last [LATE_DAYS] days: how far K has followed. */
    val lateUseRatio: Double,
) {
    companion object {
        const val LATE_DAYS = 30
    }
}

/**
 * The sim report's harness loop ([Harness.run]) for one season, with a place schedule ([truthOn] gives the true plant
 * and so the plant the model is told, on each day), a start that need not be full, a person with quirks, and metrics
 * counted from [Season.measureFrom].
 */
class SpringHarness(private val weather: List<ObsDay>) {

    fun <S> run(model: WateringModel<S>, truthOn: (Int) -> TruthPlant, person: Person, quirk: PersonQuirk, season: Season, seed: Int): SpringResult {
        val rng = Random(seed)
        var state = model.initial(truthOn(season.start).plant)
        var truthD = if (quirk.unknownStartMax > 0) rng.uniform(0.0, quirk.unknownStartMax) else 0.0
        var truthS = truthD
        var stress = 0
        var prompts = 0
        var promptsBefore = 0
        var stillWet = 0
        val err = ArrayList<Double>()
        val signed = ArrayList<Double>()
        var predictedUse = 0.0
        var trueUse = 0.0

        fun perceive(): Moisture {
            if (quirk.randomShare > 0 && rng.nextDouble() < quirk.randomShare) {
                return listOf(Moisture.TOO_WET, Moisture.OK, Moisture.DRY, Moisture.BONE_DRY)[rng.nextInt(4)]
            }
            val p = truthD + person.bias + quirk.extraBias + rng.gaussian() * person.noiseSd
            return when {
                p < 0.3 -> Moisture.TOO_WET
                p < 0.7 -> Moisture.OK
                p < 0.95 -> Moisture.DRY
                else -> Moisture.BONE_DRY
            }
        }

        fun water(tp: TruthPlant, doseMl: Double): Boolean {
            val ranOut = tp.plant.pot.drainageHoles && doseMl >= truthD * tp.capacityMl
            truthD = max(0.0, truthD - doseMl / tp.capacityMl)
            truthS = if (tp.surfaceLayerMl > 0) max(truthD, max(0.0, truthS - doseMl / tp.surfaceLayerMl)) else 1.0
            return ranOut
        }

        fun record(i: Int, after: S) {
            if (i < season.measureFrom) return
            val tp = truthOn(i)
            val predicted = predictCrossing(model, tp.plant, after, i) ?: return
            val truth = truthCrossing(tp, truthD, truthS, i) ?: return
            err += abs(predicted - truth).toDouble()
            signed += (predicted - truth).toDouble()
        }

        for (i in season.start..season.end) {
            val tp = truthOn(i)
            val plant = tp.plant
            val obs = weather[i]
            val counted = i >= season.measureFrom
            val upcoming = (i until min(weather.size, i + 7)).map { weather[it].toWeatherDay(true) }
            if (i == season.start && quirk.answersOnAddDay) state = model.apply(plant, state, Event.CheckIn(obs.date, perceive()))
            when (val action = model.recommend(plant, state, upcoming).action) {
                is Action.WaterNow -> {
                    if (counted) prompts++ else promptsBefore++
                    if (rng.nextDouble() < person.compliance) {
                        val answer = if (rng.nextDouble() < person.answersWhenWatering) perceive() else null
                        if (counted && (answer == Moisture.TOO_WET || answer == Moisture.OK)) stillWet++
                        val ranOut = water(tp, action.doseMl.toDouble())
                        state = model.apply(plant, state, Event.Watered(obs.date, ranOut, answer))
                        record(i, state)
                    }
                }
                is Action.CheckSoil -> {
                    if (counted) prompts++ else promptsBefore++
                    if (rng.nextDouble() < person.compliance) {
                        val answer = perceive()
                        state = model.apply(plant, state, Event.CheckIn(obs.date, answer))
                        if (answer == Moisture.TOO_WET || answer == Moisture.OK) {
                            if (counted) stillWet++
                        } else {
                            val ranOut = water(tp, truthD * tp.capacityMl * 1.15)
                            state = model.apply(plant, state, Event.Watered(obs.date, ranOut))
                            record(i, state)
                        }
                    }
                }
                Action.RepotOrWaterDaily -> {
                    if (counted) prompts++ else promptsBefore++
                    val ranOut = water(tp, truthD * tp.capacityMl * 1.15)
                    state = model.apply(plant, state, Event.Watered(obs.date, ranOut))
                }
                is Action.Hold, Action.None -> Unit
            }
            val day = Truth.day(tp, obs, truthD, truthS)
            truthD = day.endDepletion
            truthS = day.endSurface
            if (counted && day.maxDepletion >= min(0.98, WaterBalance.dryFraction(plant.profile) + 0.3)) stress++
            if (i > season.end - SpringResult.LATE_DAYS) {
                predictedUse += model.predictedUseMl(plant, state, obs.toWeatherDay(true))
                trueUse += day.useMl
            }
            state = model.advance(plant, state, obs.toWeatherDay(true))
        }
        return SpringResult(stress, prompts, promptsBefore, stillWet, err, signed, predictedUse / trueUse)
    }

    /** Days from [start] until the model, left alone, believes the plant reaches its dry fraction. */
    private fun <S> predictCrossing(model: WateringModel<S>, plant: Plant, from: S, start: Int): Int? {
        val dry = WaterBalance.dryFraction(plant.profile)
        var s = from
        for (j in start until min(weather.size, start + Harness.HORIZON_DAYS)) {
            if (model.predictedDepletion(plant, s, weather[j].date) >= dry) return j - start
            s = model.advance(plant, s, weather[j].toWeatherDay(true))
        }
        return null
    }

    /** Days from [start] until the true plant, left alone, reaches its dry fraction. */
    private fun truthCrossing(tp: TruthPlant, fromD: Double, fromS: Double, start: Int): Int? {
        val dry = WaterBalance.dryFraction(tp.plant.profile)
        var d = fromD
        var s = fromS
        for (j in start until min(weather.size, start + Harness.HORIZON_DAYS)) {
            if (d >= dry) return j - start
            val day = Truth.day(tp, weather[j], d, s)
            d = day.endDepletion
            s = day.endSurface
        }
        return null
    }
}

// ---- The experiments ------------------------------------------------------------------------------------------------

/** Belgrade and Sydney: the owner's climate and the southern-hemisphere edge. */
val SPRING_SITES = listOf("belgrade", "sydney")

const val SPRING_PLANTS_PER_YEAR = 20

/** Carried over from autumn (a plant added before winter), or added on the first counted spring day. */
enum class Start { CARRIED, ADDED }

class SiteData(val name: String) {
    val lat = REPORT_SITES.getValue(name)
    val weather = loadWeather(name)
    private val index = weather.withIndex().associate { it.value.date to it.index }
    val clearness = weather.map { it.radiationMj / Solar.extraterrestrialRadiation(lat, it.date.dayOfYear) }.average()
    private val annualMean = weather.map { (it.tMaxC + it.tMinC) / 2 }.average()
    private val south = lat < 0
    val years: List<Int> = if (south) (2015..2024).toList() else (2016..2024).toList()

    fun idx(d: LocalDate) = index.getValue(d)

    /** North: from 1 October (carried) or 1 March (added), counted from 1 March to 30 June. South: 1 April or 1 September to 31 December. */
    fun season(year: Int, start: Start): Season {
        val carried = if (south) LocalDate(year, 4, 1) else LocalDate(year - 1, 10, 1)
        val spring = if (south) LocalDate(year, 9, 1) else LocalDate(year, 3, 1)
        val end = if (south) LocalDate(year, 12, 31) else LocalDate(year, 6, 30)
        return Season(idx(if (start == Start.CARRIED) carried else spring), idx(end), idx(spring))
    }

    /** Bring-in and take-out days for question 5: 1 November and 1 April, or 1 May and 1 October in the south. */
    fun stay(year: Int): Pair<Int, Int> =
        if (south) idx(LocalDate(year, 5, 1)) to idx(LocalDate(year, 10, 1)) else idx(LocalDate(year - 1, 11, 1)) to idx(LocalDate(year, 4, 1))

    /**
     * The truth's spring onset: the first day after midwinter whose 10-day mean temperature reaches the site's annual
     * mean less 3 °C. A sim assumption, not a FACT; each plant shifts it by up to 10 days.
     */
    fun onset(year: Int): LocalDate {
        val from = idx(if (south) LocalDate(year, 7, 1) else LocalDate(year, 1, 1))
        for (i in from + 9 until weather.size) {
            if ((i - 9..i).map { (weather[it].tMaxC + weather[it].tMinC) / 2 }.average() >= annualMean - 3) return weather[i].date
        }
        error("no spring in $name $year")
    }
}

/** Which plants a scenario draws. */
enum class Kind { OUTDOOR, INDOOR, SMALL_OUTDOOR }

/** One plant of a scenario: its true plant (and so what the model is told) and its person. */
data class SpringPlant(val truth: TruthPlant, val indoorStay: TruthPlant?, val person: Person)

/**
 * [SPRING_PLANTS_PER_YEAR] plants for [site]'s [year], drawn the same whatever the growth factor, start or wet loss, so
 * every variant of a scenario runs the same plants and people.
 */
fun springPlants(site: SiteData, year: Int, kind: Kind, start: Start, growth: Double, wet: Boolean, stay: Boolean): List<SpringPlant> {
    val base = "${site.name} $year $kind".hashCode()
    val rng = Random(base)
    val population = when (kind) {
        Kind.OUTDOOR -> outdoorPopulation(site.lat, SPRING_PLANTS_PER_YEAR, rng)
        Kind.INDOOR -> indoorPopulation(site.lat, SPRING_PLANTS_PER_YEAR, rng)
        // The private replay's late dry day was a small outdoor pot; the report's outdoor pots start at 3 L.
        Kind.SMALL_OUTDOOR -> outdoorPopulation(site.lat, SPRING_PLANTS_PER_YEAR, rng).map { (label, p) ->
            val pot = p.pot.copy(substrateVolumeL = rng.uniform(0.5, 3.0))
            // Keep the canopy's ratio to the pot's top, as drawn for the larger pot.
            val width = p.canopyWidthCm * sqrt(WaterBalance.potTopAreaM2(pot) / WaterBalance.potTopAreaM2(p.pot))
            label to p.copy(pot = pot, canopyWidthCm = width)
        }
    }
    val startDate = site.weather[site.season(year, start).start].date
    val onset = site.onset(year)
    return population.mapIndexed { i, (_, p) ->
        var tp = TruthPlant.draw(p, Random(base + i))
        val place = p.place
        if (place is Place.Indoor) {
            val told = place.copy(windowFacing = answerFacing(tp.windowAzimuthDeg, Random(base * 31 + i)), lightSetOn = startDate)
            tp = tp.copy(plant = p.copy(place = told), lightSetOn = startDate, siteClearness = site.clearness)
        }
        val g = Random(base * 17 + i)
        val jitter = g.nextInt(-10, 11)
        val ramp = g.nextInt(42, 57)
        if (growth != 1.0) tp = tp.copy(growth = SpringGrowth(onset.plus(DatePeriod(days = jitter)), ramp, growth))
        val w = WetLoss(g.uniform(0.3, 0.8), g.uniform(0.1, 0.35))
        if (wet) tp = tp.copy(wetLoss = w)
        val inside = if (stay) {
            val (bringIn, _) = site.stay(year)
            val day = site.weather[bringIn].date
            val r = Random(base * 13 + i)
            val indoor = Place.Indoor(site.lat, if (r.nextBoolean()) LightClass.HIGH else LightClass.MEDIUM, windowFacing = null, lightSetOn = day)
            val drawn = TruthPlant.draw(p.copy(place = indoor), Random(base * 7 + i))
            val told = indoor.copy(windowFacing = answerFacing(drawn.windowAzimuthDeg, r))
            // The same pot and soil indoors, with indoor light, use and rewetting; depletion carries over as a share, as in the engine.
            tp.copy(
                plant = p.copy(place = told), trueLux = drawn.trueLux, lightExponent = drawn.lightExponent,
                indoorUseMultiplier = drawn.indoorUseMultiplier, indoorDryUseShare = drawn.indoorDryUseShare, rewettingShare = drawn.rewettingShare,
                surfaceIndoorMm = drawn.surfaceIndoorMm, windowAzimuthDeg = drawn.windowAzimuthDeg,
                windowWeight = drawn.windowWeight, lightSetOn = day, siteClearness = site.clearness,
            )
        } else {
            null
        }
        SpringPlant(tp, inside, Person.draw(Random(base - i)))
    }
}

data class Summary(val stress: Double, val prompts: Double, val stillWet: Double, val error: Double, val signed: Double, val useRatio: Double, val before: Double)

fun summarise(results: List<SpringResult>): Summary {
    val prompts = results.sumOf { it.prompts }
    return Summary(
        stress = results.map { it.stressDays.toDouble() }.average(),
        prompts = results.map { it.prompts.toDouble() }.average(),
        stillWet = if (prompts == 0) 0.0 else results.sumOf { it.stillWet }.toDouble() / prompts,
        error = results.map { it.dryOutErrorsDays }.filter { it.isNotEmpty() }.map { it.average() }.average(),
        signed = results.map { it.dryOutSignedDays }.filter { it.isNotEmpty() }.map { it.average() }.average(),
        useRatio = results.map { it.lateUseRatio }.median(),
        before = results.map { it.promptsBefore.toDouble() }.average(),
    )
}

/** Every plant of [kind] at [site] over every year, under [config]. */
fun runSpring(
    site: SiteData,
    kind: Kind,
    start: Start,
    growth: Double,
    config: SpringConfig,
    quirk: PersonQuirk = PersonQuirk("honest"),
    wet: Boolean = false,
    stay: Boolean = false,
): Summary {
    val harness = SpringHarness(site.weather)
    val results = site.years.flatMap { year ->
        val season = if (stay) site.season(year, Start.CARRIED).copy(measureFrom = site.stay(year).second) else site.season(year, start)
        val (bringIn, takeOut) = site.stay(year)
        springPlants(site, year, kind, start, growth, wet, stay).mapIndexed { i, sp ->
            val truthOn: (Int) -> TruthPlant = { d -> if (sp.indoorStay != null && d in bringIn until takeOut) sp.indoorStay else sp.truth }
            harness.run(SpringModel(config), truthOn, sp.person, quirk, season, seed = year * 100 + i)
        }
    }
    return summarise(results)
}

val MAIN = SpringConfig("main")

val Q2_CONFIGS = listOf(
    MAIN,
    SpringConfig("q 0.001 all year", processVariancePerDay = 0.001),
    SpringConfig("q 0.003 all year", processVariancePerDay = 0.003),
    SpringConfig("spring q 0.003", springProcessVariancePerDay = 0.003),
    SpringConfig("spring bump 0.10", springBump = 0.10),
    SpringConfig("spring both-fast", springBothFast = true),
    SpringConfig("spring both-fast, 5 °C", springBothFast = true, springMeanC = 5.0),
    SpringConfig("spring both-fast, 10 °C", springBothFast = true, springMeanC = 10.0),
    SpringConfig("both-fast all year", bothFastAlways = true),
    SpringConfig("spring dry-side fast, outdoor", springDrySideFast = true),
    SpringConfig("dry-side fast all year, outdoor", drySideFastAlways = true),
    SpringConfig("spring q 0.003 + both-fast", springProcessVariancePerDay = 0.003, springBothFast = true),
    SpringConfig("seasonal x1.3", seasonalFactor = 1.3),
    SpringConfig("seasonal x1.5", seasonalFactor = 1.5),
    SpringConfig("seasonal x1.5 + both-fast", seasonalFactor = 1.5, springBothFast = true),
)

val Q3_CONFIGS = listOf(
    MAIN,
    SpringConfig("no K before first watering", noKBeforeFirstWatering = true),
    SpringConfig("mixture 0.1", outlierShare = 0.1),
    SpringConfig("no K before watering + mixture 0.1", noKBeforeFirstWatering = true, outlierShare = 0.1),
    SpringConfig("spring dry-side fast, outdoor", springDrySideFast = true),
)

val Q3_QUIRKS = listOf(
    PersonQuirk("honest"),
    PersonQuirk("answers on add day, pot at unknown depletion", answersOnAddDay = true, unknownStartMax = 1.0),
    PersonQuirk("10 % random answers", randomShare = 0.1),
    PersonQuirk("answers 0.2 wetter than the soil", extraBias = -0.2),
)

val Q4_CONFIGS = listOf(
    MAIN,
    SpringConfig("wet rate 0.5 below 0.2", wetRate = WetLoss(0.5, 0.2)),
    SpringConfig("wet rate 0.3 below 0.15", wetRate = WetLoss(0.3, 0.15)),
)

val Q5_CONFIGS = listOf(
    MAIN,
    SpringConfig("take-out bump 0.10", takeOut = TakeOut.BUMP),
    SpringConfig("take-out reset", takeOut = TakeOut.RESET),
    SpringConfig("spring q 0.003", springProcessVariancePerDay = 0.003),
    SpringConfig("spring dry-side fast, outdoor", springDrySideFast = true),
    SpringConfig("take-out bump 0.10 + spring q 0.003", takeOut = TakeOut.BUMP, springProcessVariancePerDay = 0.003),
)

private fun f2(x: Double) = if (x.isNaN()) "n/a" else "%.2f".format(java.util.Locale.ROOT, x)

private fun StringBuilder.table(title: String, rows: List<Pair<String, Summary>>) {
    appendLine("### $title")
    appendLine()
    appendLine("| Variant | Stress days | Prompts | Still wet | Dry-out error, d | Signed error, d | Late use ratio | Prompts before spring |")
    appendLine("|---|---:|---:|---:|---:|---:|---:|---:|")
    for ((label, s) in rows) {
        appendLine("| $label | ${f1(s.stress)} | ${f1(s.prompts)} | ${pct(s.stillWet)} | ${f1(s.error)} | ${f1(s.signed)} | ${f2(s.useRatio)} | ${f1(s.before)} |")
    }
    appendLine()
}

fun springReport(): String = buildString {
    val sites = SPRING_SITES.map { SiteData(it) }
    appendLine("# Spring-learning experiments")
    appendLine()
    appendLine("Generated by `./gradlew -I engine-sim/tools/spring-learning.init.gradle.kts :engine-sim:springLearning` " +
        "(`engine-sim/src/main/kotlin/com/kostavukicevic/plants/sim/SpringLearning.kt`). Deterministic. Read with " +
        "[spring-learning.md](../spring-learning.md), which explains the truth, the variants and the metrics.")
    appendLine()
    appendLine("Per plant per season, mean over plants: **stress days** and **prompts** counted in the measured spring " +
        "(1 March-30 June, Sydney 1 September-31 December; from the take-out day in question 5); **still wet**: share of " +
        "those prompts answered too wet or OK; **dry-out error**: mean over plants of each plant's mean absolute error " +
        "in the predicted dry day after a refill in the measured spring; **signed error**: the same with sign, positive = " +
        "late; **late use ratio**: median over plants of the model's predicted use over the truth's use in the run's last " +
        "${SpringResult.LATE_DAYS} days (1 = K has followed the plant; below 1 = the model thinks it drinks less); " +
        "**prompts before spring**: prompts from the start of the run to the measured spring (the winter cost). " +
        "${SPRING_PLANTS_PER_YEAR} plants per site-year, Belgrade 2016-2024 (9 springs), Sydney 2015-2024 (10).")
    appendLine()
    for (site in sites) {
        appendLine("## ${site.name}: questions 1 and 2, growth through spring")
        appendLine()
        appendLine("Truth onsets: ${site.years.joinToString { site.onset(it).toString() }}.")
        appendLine()
        for (kind in listOf(Kind.OUTDOOR, Kind.INDOOR)) for (start in Start.entries) for (growth in listOf(1.0, 1.5, 2.0)) {
            table("${site.name}, $kind, $start, truth use x$growth by late spring", Q2_CONFIGS.map { it.label to runSpring(site, kind, start, growth, it) })
        }
        appendLine("## ${site.name}: question 3, answers")
        appendLine()
        for (kind in listOf(Kind.OUTDOOR, Kind.INDOOR)) for (quirk in Q3_QUIRKS) for (growth in listOf(1.0, 2.0)) {
            val start = if (quirk.answersOnAddDay) Start.ADDED else Start.CARRIED
            table("${site.name}, $kind, $start, ${quirk.label}, truth x$growth", Q3_CONFIGS.map { it.label to runSpring(site, kind, start, growth, it, quirk) })
        }
        appendLine("## ${site.name}: question 4, wet-pot loss")
        appendLine()
        for (kind in listOf(Kind.SMALL_OUTDOOR, Kind.OUTDOOR)) for (wet in listOf(false, true)) {
            val pots = if (kind == Kind.SMALL_OUTDOOR) "outdoor pots of 0.5-3 L" else "outdoor pots of 3-20 L"
            table("${site.name}, $pots, CARRIED, truth wet loss ${if (wet) "on" else "off"}", Q4_CONFIGS.map { it.label to runSpring(site, kind, Start.CARRIED, 1.0, it, wet = wet) })
        }
        appendLine("## ${site.name}: question 5, brought in for the winter and taken out in spring")
        appendLine()
        for (growth in listOf(1.0, 2.0)) {
            table("${site.name}, outdoor plants inside for the winter, truth x$growth", Q5_CONFIGS.map { it.label to runSpring(site, Kind.OUTDOOR, Start.CARRIED, growth, it, stay = true) })
        }
    }
}

fun main(args: Array<String>) {
    val out = File(args.firstOrNull() ?: "build/reports/spring-learning.md")
    out.parentFile?.mkdirs()
    out.writeText(springReport())
    println("wrote ${out.absolutePath}")
}
