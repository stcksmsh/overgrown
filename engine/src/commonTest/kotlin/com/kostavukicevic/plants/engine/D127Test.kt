// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.engine

import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.Month
import kotlinx.datetime.plus
import kotlin.math.ln
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The two follow-ups to D117 (D127): the baseline's interval and the indoor dry ceiling on K. */
class D127Test {

    private val jun21 = LocalDate(2026, Month.JUNE, 21)

    private fun indoorDay(date: LocalDate) =
        WeatherDay(date, Coefficients.INDOOR_TEMP_REFERENCE_C, Coefficients.INDOOR_TEMP_REFERENCE_C, 0.0)

    private val pachira = Plant(
        CareProfile(WaterStrategy.DRY_TOP_PART),
        canopyWidthCm = 37.0,
        pot = Pot(1.5),
        place = Place.Indoor(44.8, LightClass.HIGH),
    )

    /**
     * The baseline's interval is the engine's own: stepping the engine from its start state with K = 1
     * reaches the dry fraction on the day the interval ends. The old formula counted only the plant's use
     * and called this pot's interval longer than the engine does.
     */
    @Test
    fun baselineIntervalMatchesTheEngine() {
        val day = indoorDay(jun21)
        val dry = WaterBalance.dryFraction(pachira.profile)
        var state = Engine.initial(pachira)
        var days = 0
        while (state.depletion < dry) {
            state = Engine.advance(pachira, state, day)
            days++
        }
        val interval = Baseline.summerIntervalFromEngine(pachira, day)
        assertTrue(interval > days - 1 && interval <= days.toDouble(), "interval $interval, engine crossed on day $days")

        val useOnly = dry * WaterBalance.capacityMl(pachira) / WaterBalance.dailyUseMl(pachira, day, 1.0)
        assertTrue(interval < useOnly - 0.1, "interval $interval, use alone $useOnly")
    }

    /**
     * The ceiling is raised only where the drying share is below 1. On an indoor dry plant the use the ceiling
     * allows is kMax x the drying use share: 1.5 times the reference with the new ceiling, against
     * 3.0 x 0.35 = 1.05 times with the old one.
     */
    @Test
    fun ceilingIsRaisedOnlyForIndoorDryPlants() {
        assertEquals(Coefficients.K_MAX, WaterBalance.kMax(pachira.copy(profile = CareProfile(WaterStrategy.EVENLY_MOIST))), 1e-9)
        assertEquals(Coefficients.K_MAX, WaterBalance.kMax(pachira.copy(place = Place.Outdoor(44.8, RainExposure.OPEN))), 1e-9)
        val useShare = WaterBalance.dryingUseShare(pachira)
        val ceiling = WaterBalance.kMax(pachira) * useShare
        assertTrue(ceiling >= 1.5 - 1e-9, "use ceiling $ceiling times reference")
        val oldCeiling = Coefficients.K_MAX * useShare
        assertTrue(oldCeiling < 1.5, "old use ceiling $oldCeiling times reference")
    }

    /** Days from a full pot until [plant] reaches its dry fraction at a fixed [k], stepped by the engine itself. */
    private fun gapDays(plant: Plant, k: Double): Int {
        val day = indoorDay(jun21)
        val dry = WaterBalance.dryFraction(plant.profile)
        var state = EngineState(belief = KBelief(ln(k), 0.0))
        var days = 0
        while (state.depletion < dry && days < Coefficients.BASELINE_MAX_INTERVAL_DAYS) {
            state = Engine.advance(plant, state, day)
            days++
        }
        return days
    }

    /**
     * A thirsty pot whose true K is 4.0: inside the new ceiling (4.29 here) and above the old one (3.0). The
     * truth is a second engine state held at that K, and every soil check is answered with the band holding
     * its depletion. With the old ceiling K is pinned at 3.0 and the predicted gap is a day longer than the
     * true one; with the new ceiling K learns past 3.3 and the predicted gap matches the true one. K stops
     * where its spread falls under the confidence line, not at the truth, so it settles below 4.0.
     *
     * The check-in frequency is not what separates the two: K's spread moves only through its variance
     * updates, which the ceiling does not touch, so the spread ends near 0.19 either way.
     */
    @Test
    fun fastIndoorDryPotLearnsPastTheOldCeiling() {
        val plant = Plant(
            CareProfile(WaterStrategy.DRY_TOP_PART),
            canopyWidthCm = 50.0,
            pot = Pot(2.0, heightCm = 20.0),
            place = Place.Indoor(44.8, LightClass.MEDIUM),
        )
        val kTrue = 4.0
        assertTrue(kTrue in Coefficients.K_MAX..WaterBalance.kMax(plant), "true K $kTrue outside the raised band")
        val answers = Learning.soilAnswers(plant.profile)
        var truth = EngineState(belief = KBelief(ln(kTrue), 0.0))
        var state = Engine.initial(plant)
        for (i in 0 until 150) {
            val day = indoorDay(jun21.plus(DatePeriod(days = i)))
            state = Engine.advance(plant, state, day)
            truth = Engine.advance(plant, truth, day)
            var action = Engine.recommend(plant, state, listOf(day)).action
            if (action is Action.CheckSoil) {
                val answer = answers.firstOrNull { truth.depletion in Learning.band(it) } ?: answers.first()
                state = Engine.apply(plant, state, Event.CheckIn(day.date, answer))
                action = Engine.recommend(plant, state, listOf(day)).action
            }
            if (action is Action.WaterNow) {
                state = Engine.apply(plant, state, Event.Watered(day.date, ranOutOfBottom = true))
                truth = Engine.apply(plant, truth, Event.Watered(day.date, ranOutOfBottom = true))
            }
        }
        val learned = state.belief.k
        assertTrue(learned > Coefficients.K_MAX + 0.3, "learned K $learned should pass the old ceiling ${Coefficients.K_MAX}")
        val trueGap = gapDays(plant, kTrue)
        assertEquals(trueGap, gapDays(plant, learned), "gap at learned K $learned against the true gap")
        assertTrue(gapDays(plant, Coefficients.K_MAX) > trueGap, "the old ceiling's gap should be longer than the true $trueGap")
    }
}
