// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.engine

import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.Month
import kotlinx.datetime.plus
import kotlin.math.min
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

    /** The ceiling is raised only where the drying share is below 1. */
    @Test
    fun ceilingIsRaisedOnlyForIndoorDryPlants() {
        assertEquals(Coefficients.K_MAX, WaterBalance.kMax(pachira.copy(profile = CareProfile(WaterStrategy.EVENLY_MOIST))), 1e-9)
        assertEquals(Coefficients.K_MAX, WaterBalance.kMax(pachira.copy(place = Place.Outdoor(44.8, RainExposure.OPEN))), 1e-9)
        val reference = WaterBalance.kMax(pachira) * WaterBalance.dryingUseShare(pachira) / WaterBalance.dryingShare(pachira)
        assertTrue(reference >= 1.5, "ceiling against reference $reference")
    }

    /**
     * A pot whose top part really dries in about five days. Every soil check is answered from that truth.
     * Before D127 the ceiling held K at 3.0, about 1.05 times the reference use, so the model kept the
     * interval near seven days; with the ceiling at 1.5 times reference, K rises past it toward the truth.
     */
    @Test
    fun fastIndoorDryPotLearnsPastTheOldCeiling() {
        val plant = Plant(
            CareProfile(WaterStrategy.DRY_TOP_PART),
            canopyWidthCm = 30.0,
            pot = Pot(2.0, heightCm = 15.0),
            place = Place.Indoor(44.8, LightClass.LOW),
        )
        val dailyTruth = 0.14
        var trueDepletion = 0.0
        var state = Engine.initial(plant)
        for (i in 0 until 150) {
            val day = indoorDay(jun21.plus(DatePeriod(days = i)))
            state = Engine.advance(plant, state, day)
            trueDepletion = min(1.0, trueDepletion + dailyTruth)
            var action = Engine.recommend(plant, state, listOf(day)).action
            if (action is Action.CheckSoil) {
                val answer = listOf(Moisture.TOO_WET, Moisture.OK, Moisture.DRY, Moisture.BONE_DRY)
                    .first { trueDepletion in Learning.band(it) }
                state = Engine.apply(plant, state, Event.CheckIn(day.date, answer))
                action = Engine.recommend(plant, state, listOf(day)).action
            }
            if (action is Action.WaterNow) {
                state = Engine.apply(plant, state, Event.Watered(day.date, ranOutOfBottom = true))
                trueDepletion = 0.0
            }
        }
        assertTrue(state.belief.k > 3.3, "K ${state.belief.k} stayed at the old ceiling")
    }
}
