// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.sim

import com.kostavukicevic.plants.engine.Action
import com.kostavukicevic.plants.engine.CareProfile
import com.kostavukicevic.plants.engine.Coefficients
import com.kostavukicevic.plants.engine.Engine
import com.kostavukicevic.plants.engine.EngineState
import com.kostavukicevic.plants.engine.Event
import com.kostavukicevic.plants.engine.KBelief
import com.kostavukicevic.plants.engine.LightClass
import com.kostavukicevic.plants.engine.Learning
import com.kostavukicevic.plants.engine.Moisture
import com.kostavukicevic.plants.engine.Place
import com.kostavukicevic.plants.engine.Plant
import com.kostavukicevic.plants.engine.Pot
import com.kostavukicevic.plants.engine.PotMaterial
import com.kostavukicevic.plants.engine.RainExposure
import com.kostavukicevic.plants.engine.WaterBalance
import com.kostavukicevic.plants.engine.WaterStrategy
import com.kostavukicevic.plants.engine.WeatherDay
import io.kotest.property.Arb
import io.kotest.property.arbitrary.bind
import io.kotest.property.arbitrary.boolean
import io.kotest.property.arbitrary.double
import io.kotest.property.arbitrary.element
import io.kotest.property.arbitrary.enum
import io.kotest.property.arbitrary.int
import io.kotest.property.arbitrary.filter
import io.kotest.property.arbitrary.list
import io.kotest.property.arbitrary.map
import io.kotest.property.checkAll
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.Month
import kotlinx.datetime.plus
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PropertyTest {

    private companion object {
        /**
         * Measured over 1000 random plants: harmful answers stopped by answer 9 at worst (90th
         * percentile 0). Final error in K: median 7 %, 90th percentile a factor of 1.6.
         */
        const val HARMLESS_AFTER = 15
    }

    private fun dbl(lo: Double, hi: Double) = Arb.double(lo, hi, includeNaNs = false)

    private val start = LocalDate(2026, Month.JANUARY, 1)

    private val arbPlant: Arb<Plant> = Arb.bind(
        Arb.enum<WaterStrategy>(),
        dbl(10.0, 80.0),
        dbl(0.5, 30.0),
        Arb.enum<PotMaterial>(),
        Arb.boolean(),
        Arb.boolean(),
        Arb.enum<RainExposure>(),
        Arb.enum<LightClass>(),
    ) { strategy, canopy, litres, material, holes, outdoor, exposure, light ->
        Plant(
            CareProfile(strategy, winterRules = outdoor, rootFreezeAlerts = outdoor),
            canopyWidthCm = canopy,
            pot = Pot(litres, material = material, drainageHoles = holes),
            place = if (outdoor) Place.Outdoor(44.82, exposure) else Place.Indoor(44.82, light),
        )
    }

    private val arbDay: Arb<WeatherDay> = Arb.bind(
        Arb.int(0, 364), dbl(-15.0, 25.0), dbl(0.0, 18.0), dbl(0.0, 40.0), dbl(0.0, 15.0),
    ) { offset, tMin, range, rain, wind ->
        WeatherDay(start.plus(DatePeriod(days = offset)), tMin, tMin + range, rain, meanWindMs = wind)
    }

    @Test
    fun waterIsConservedInTheBucket() { runBlocking {
        checkAll(dbl(0.0, 1.0), dbl(0.0, 2000.0), dbl(0.0, 2000.0), dbl(100.0, 6000.0)) { d, use, refill, capacity ->
            // A threshold of 1 never stresses, so this checks the bucket alone; the stress term has its own tests.
            val after = WaterBalance.stepDepletion(d, use, refill, capacity, 1.0)
            // Water in the pot after = before - use (limited to what was there) + refill (limited to the room left).
            val usedMl = min(use, (1 - d) * capacity)
            val afterUse = d * capacity + usedMl
            val refilledMl = min(refill, afterUse)
            assertEquals(afterUse - refilledMl, after * capacity, 1e-6)
            assertTrue(after in 0.0..1.0)
        }
    } }

    @Test
    fun engineDayMatchesTheBucketEquation() { runBlocking {
        checkAll(arbPlant, arbDay, dbl(0.0, 1.0)) { plant, day, d ->
            val state = EngineState(depletion = d)
            val next = Engine.advance(plant, state, day)
            val expected = WaterBalance.stepDepletion(
                d, WaterBalance.dailyUseMl(plant, day, 1.0), WaterBalance.rainRefillMl(plant, day), WaterBalance.capacityMl(plant),
                WaterBalance.dryFraction(plant.profile), WaterBalance.surfaceEvaporationMl(plant, day, d),
            )
            assertEquals(expected, next.depletion, 1e-12)
        }
    } }

    /** D117: the top layer stays a share in 0..1, never reads wetter than the pot, and never gives more water than it holds. */
    @Test
    fun theTopLayerStaysInsideItsBounds() { runBlocking {
        val step = Arb.bind(arbDay, Arb.int(0, 9), Arb.element(*Moisture.entries.toTypedArray())) { day, kind, moisture -> Triple(day, kind, moisture) }
        checkAll(arbPlant, Arb.list(step, 1..60)) { plant, steps ->
            var s = Engine.initial(plant)
            val layer = WaterBalance.surfaceLayerMl(plant)
            for ((day, kind, moisture) in steps) {
                s = when (kind) {
                    0 -> Engine.apply(plant, s, Event.Watered(day.date, ranOutOfBottom = true))
                    1 -> Engine.apply(plant, s, Event.Watered(day.date, ranOutOfBottom = false, moisture = moisture))
                    2 -> Engine.apply(plant, s, Event.CheckIn(day.date, moisture))
                    else -> {
                        val evaporation = WaterBalance.surfaceEvaporationMl(plant, day, s.surface)
                        assertTrue(evaporation >= 0.0 && evaporation <= (1 - s.surface) * layer + 1e-9, "evaporation $evaporation from top ${s.surface}")
                        Engine.advance(plant, s, day).also { assertTrue(it.surfaceDepletion >= it.depletion - 1e-12, "top ${it.surfaceDepletion}, pot ${it.depletion}") }
                    }
                }
                assertTrue(s.surfaceDepletion in 0.0..1.0 && s.depletion in 0.0..1.0, "top ${s.surfaceDepletion}, pot ${s.depletion}")
                assertTrue(s.surface >= s.depletion)
            }
        }
    } }

    /** Days from full until the engine, confident and with K = 1, asks for water under constant weather. */
    private fun interval(plant: Plant, day: WeatherDay): Int {
        var s = EngineState(belief = KBelief(logKVariance = 0.0))
        for (i in 0 until 400) {
            val d = day.copy(date = day.date.plus(DatePeriod(days = i)))
            if (Engine.recommend(plant, s, listOf(d, d)).action !is Action.None) return i
            s = Engine.advance(plant, s, d)
        }
        return 400
    }

    @Test
    fun moreLightNeverLengthensTheInterval() { runBlocking {
        checkAll(arbPlant, dbl(50.0, 30_000.0), dbl(1.0, 3.0)) { base, lux, factor ->
            val place = Place.Indoor(44.82, LightClass.MEDIUM, lux = lux)
            val plant = base.copy(place = place)
            val day = WeatherDay(LocalDate(2026, Month.APRIL, 1), 10.0, 20.0, 0.0)
            val brighter = plant.copy(place = place.copy(lux = lux * factor))
            assertTrue(interval(brighter, day) <= interval(plant, day))
        }
    } }

    @Test
    fun moreHeatNeverLengthensTheInterval() { runBlocking {
        checkAll(arbPlant, dbl(5.0, 20.0), dbl(2.0, 15.0), dbl(0.0, 10.0)) { base, tMin, range, warmer ->
            // Summer dates and no rain, so neither winter rules nor rain interfere.
            val plant = base.copy(place = Place.Outdoor(44.82, RainExposure.COVERED))
            val day = WeatherDay(LocalDate(2026, Month.JUNE, 1), tMin, tMin + range, 0.0)
            val hotter = day.copy(tMinC = tMin + warmer, tMaxC = tMin + range + warmer)
            val hotterDays = day.copy(tMaxC = tMin + range + warmer)
            assertTrue(interval(plant, hotter) <= interval(plant, day))
            assertTrue(interval(plant, hotterDays) <= interval(plant, day))
        }
    } }

    @Test
    fun noWaterNowOnAFrostHoldDay() { runBlocking {
        checkAll(arbPlant, arbDay, arbDay, dbl(0.0, 1.0), dbl(0.0, 0.25), dbl(-20.0, 1.0)) { base, today, tomorrow, d, variance, frost ->
            val plant = base.copy(place = Place.Outdoor(44.82, RainExposure.OPEN))
            val state = EngineState(depletion = d, belief = KBelief(logKVariance = variance))
            val action = Engine.recommend(plant, state, listOf(today, tomorrow.copy(tMinC = frost, tMaxC = max(frost, tomorrow.tMaxC)))).action
            assertTrue(action !is Action.WaterNow, "got $action")
        }
    } }

    @Test
    fun kStaysInsideItsClampsUnderHostileFeedback() { runBlocking {
        val answers = Arb.list(Arb.bind(Arb.element(Moisture.entries), dbl(0.0, 1.0)) { m, p -> m to p }, 1..200)
        checkAll(answers, Arb.boolean()) { sequence, drySideFast ->
            var b = KBelief()
            for ((m, predicted) in sequence) {
                b = Learning.update(b, predicted, m, drySideFast).belief
                assertTrue(b.k in Coefficients.K_MIN - 1e-9..Coefficients.K_MAX + 1e-9, "k = ${b.k}")
                assertTrue(b.logKVariance in 0.0..Coefficients.LOGK_INITIAL_SD * Coefficients.LOGK_INITIAL_SD + 1e-12)
            }
        }
    } }

    @Test
    fun wateredWithoutAnAnswerNeverChangesK() { runBlocking {
        checkAll(arbPlant, dbl(-1.0, 1.0), dbl(0.0, 0.25), dbl(0.0, 1.0), Arb.boolean()) { plant, mean, variance, d, ranOut ->
            val belief = KBelief(logKMean = mean, logKVariance = variance)
            val after = Engine.apply(plant, EngineState(depletion = d, belief = belief), Event.Watered(start, ranOut))
            assertEquals(belief, after.belief)
        }
    } }

    /**
     * A plant that really uses twice (or half) what the engine predicts. The person answers the
     * true band at every prompt, or, with the quick Wet / OK / Dry question, the quick "Dry" for
     * either dry band.
     *
     * What the brief's learning rule guarantees, and this checks:
     * - harmless: after [HARMLESS_AFTER] answers the person never reports soil two bands drier
     *   than the band the plant's dry fraction lies in (one band drier is expected: a daily
     *   prompt overshoots the dry fraction by up to a day's use), nor "too wet" when told to
     *   water now (except wet-feet plants, which are prompted at the edge of "too wet");
     * - K moves toward the truth, never past it by more than it started off, and never the
     *   wrong way.
     *
     * What it does not guarantee: K reaching the truth. An answer that agrees with the prediction
     * does not move K, so where the truth and the prediction share a band at the prompt, K can
     * stay up to about a factor of two off. See docs/DECISIONS.md D18.
     */
    @Test
    fun misSpecifiedByFactorTwoConverges() { runBlocking {
        val day = WeatherDay(LocalDate(2026, Month.APRIL, 1), 10.0, 20.0, 0.0)
        val indoorPlants = arbPlant
            .map { it.copy(place = Place.Indoor(44.82, LightClass.MEDIUM), profile = it.profile.copy(winterRules = false)) }
            // A daily prompt cannot protect a pot that loses more than 15 % of its water a day.
            .filter { (WaterBalance.dailyUseMl(it, day, 2.0) + WaterBalance.surfaceStageOneMl(it, day)) / WaterBalance.capacityMl(it) <= 0.15 }
        checkAll(indoorPlants, Arb.element(2.0, 0.5), Arb.boolean()) { plant, trueK, quick ->
            val capacity = WaterBalance.capacityMl(plant)
            val layer = WaterBalance.surfaceLayerMl(plant)
            val intended = bandOf(WaterBalance.dryFraction(plant.profile))
            var s = Engine.initial(plant)
            // The truth: a bucket drawn at the true K with no stress, and a top layer that evaporates as the
            // engine's does (D117) and is never wetter than the pot.
            var truth = 0.0
            var truthTop = 0.0
            var answers = 0
            var lastHarm = 0
            for (i in 0 until 20_000) {
                if (answers >= HARMLESS_AFTER + 30) break
                val action = Engine.recommend(plant, s, listOf(day, day)).action
                if (action is Action.CheckSoil || action is Action.WaterNow) {
                    val trueBand = bandOf(truth)
                    val answer = if (quick && trueBand.ordinal >= Moisture.DRY.ordinal) Moisture.DRY_OR_BONE_DRY else trueBand
                    answers++
                    val tooDry = trueBand.ordinal >= intended.ordinal + 2
                    // Told to water while clearly wet. A plant prompted at the "too wet" edge (wet feet) is meant to be wet.
                    val wateredWet = answer == Moisture.TOO_WET && action is Action.WaterNow &&
                        WaterBalance.dryFraction(plant.profile) > Coefficients.BAND_TOO_WET_MAX + 0.05
                    if (tooDry || wateredWet) lastHarm = answers
                    if (trueBand.ordinal >= Moisture.DRY.ordinal || action is Action.WaterNow) {
                        s = Engine.apply(plant, s, Event.Watered(day.date, ranOutOfBottom = true, moisture = answer))
                        truth = 0.0
                        truthTop = 0.0
                    } else {
                        s = Engine.apply(plant, s, Event.CheckIn(day.date, answer))
                    }
                    val k = s.belief.k
                    assertTrue(abs(ln(k / trueK)) <= ln(2.0) + 1e-9, "true K $trueK: K $k is further off than at the start")
                }
                val evaporation = WaterBalance.surfaceEvaporationMl(plant, day, truthTop)
                truth = min(1.0, truth + (WaterBalance.dailyUseMl(plant, day, trueK) + evaporation) / capacity)
                truthTop = if (layer > 0) max(min(1.0, truthTop + evaporation / layer), truth) else 1.0
                s = Engine.advance(plant, s, day)
            }
            val k = s.belief.k
            assertTrue(lastHarm <= HARMLESS_AFTER, "true K $trueK: harmful answer at $lastHarm, K $k")
            assertTrue(if (trueK > 1) k >= 1 else k <= 1, "true K $trueK: K moved the wrong way to $k")
        }
    } }

    private fun bandOf(depletion: Double) = when {
        depletion < Coefficients.BAND_TOO_WET_MAX -> Moisture.TOO_WET
        depletion < Coefficients.BAND_OK_MAX -> Moisture.OK
        depletion < Coefficients.BAND_DRY_MAX -> Moisture.DRY
        else -> Moisture.BONE_DRY
    }

    @Test
    fun theEngineIsDeterministic() { runBlocking {
        checkAll(arbPlant, Arb.list(arbDay, 1..60), Arb.list(Arb.element(Moisture.entries), 0..10)) { plant, days, answers ->
            fun run(): Pair<EngineState, List<Action>> {
                var s = Engine.initial(plant)
                val actions = ArrayList<Action>()
                days.forEachIndexed { i, day ->
                    actions += Engine.recommend(plant, s, days.drop(i)).action
                    answers.getOrNull(i)?.let { s = Engine.apply(plant, s, Event.CheckIn(day.date, it)) }
                    s = Engine.advance(plant, s, day)
                }
                return s to actions
            }
            assertEquals(run(), run())
        }
    } }
}
