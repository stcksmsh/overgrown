// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.engine

import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.Month
import kotlinx.datetime.plus
import kotlin.math.abs
import kotlin.math.ln
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Water stress (FAO-56 eq. 84): use slows once depletion passes the plant's dry fraction. */
class WaterStressTest {

    private val start = LocalDate(2026, Month.JULY, 1)
    private val hotDay = WeatherDay(start, 22.0, 34.0, 0.0)
    private val capacity = 500.0

    /** Every strategy's dry fraction, and explicit ones across the range care data uses. */
    private val profiles = WaterStrategy.entries.map { CareProfile(it) } +
        listOf(0.3, 0.4, 0.5, 0.6, 0.8, 0.95).map { CareProfile(WaterStrategy.DRY_TOP_PART, dryFraction = it) }

    private fun places() = listOf(
        Place.Outdoor(44.8, RainExposure.COVERED),
        Place.Indoor(44.8, LightClass.HIGH),
    )

    @Test
    fun belowTheThresholdUseIsUnchanged() {
        for (profile in profiles) {
            val p = WaterBalance.dryFraction(profile)
            for (i in 0..20) {
                val d = p * i / 20
                for (useMl in listOf(0.0, 10.0, 50.0, 200.0)) {
                    if (d + useMl / capacity > p) continue
                    val after = WaterBalance.stepDepletion(d, useMl, 0.0, capacity, p)
                    assertEquals(d + useMl / capacity, after, 1e-12, "p $p, d $d, use $useMl: Ks must be 1")
                }
            }
        }
    }

    @Test
    fun aboveTheThresholdUseFallsAsThePotDries() {
        for (profile in profiles) {
            val p = WaterBalance.dryFraction(profile)
            for (useMl in listOf(5.0, 50.0, 400.0)) {
                val drawn = (1..99).map { p + (1 - p) * it / 100 }
                    .map { d -> (WaterBalance.stepDepletion(d, useMl, 0.0, capacity, p) - d) * capacity }
                assertTrue(drawn.zipWithNext().all { (a, b) -> b < a }, "p $p, use $useMl: day's use by depletion $drawn")
                assertTrue(drawn.first() < useMl, "p $p, use $useMl: stressed use ${drawn.first()} not below unstressed")
            }
        }
    }

    /** A large day's use crossing the threshold is integrated, not drawn at the wet rate all day. */
    @Test
    fun aDayCrossingTheThresholdSlowsPartWay() {
        val p = 0.5
        val after = WaterBalance.stepDepletion(0.4, 300.0, 0.0, capacity, p)
        assertTrue(after > p && after < 0.4 + 300.0 / capacity, "crossing day ended at $after")
    }

    @Test
    fun sixtyDryDaysStayWithinTheBucket() {
        for (profile in profiles) for (place in places()) {
            val plant = Plant(profile, canopyWidthCm = 60.0, pot = Pot(1.0), place = place)
            var s = Engine.initial(plant)
            for (i in 0 until 60) {
                val before = s.depletion
                s = Engine.advance(plant, s, hotDay.copy(date = start.plus(DatePeriod(days = i))))
                assertTrue(s.depletion in 0.0..1.0, "$profile $place day $i: depletion ${s.depletion}")
                assertTrue(s.depletion >= before, "$profile $place day $i: depletion fell without water")
            }
        }
    }

    /**
     * The person waits days past the prompt, so the pot is stressed when they answer, and answers the
     * band the true soil is in. The truth is the same engine at K = 1, run on its own with no answers.
     */
    @Test
    fun accurateAnswersOnAStressedPotDoNotDriftK() {
        for (profile in profiles) for (place in places()) {
            val plant = Plant(profile, canopyWidthCm = 30.0, pot = Pot(2.0), place = place)
            val p = WaterBalance.dryFraction(profile)
            var s = Engine.initial(plant)
            var truth = Engine.initial(plant)
            var day = 0
            repeat(10) { cycle ->
                var overdue = 0
                while (overdue < 4) {
                    val w = hotDay.copy(date = start.plus(DatePeriod(days = day++)))
                    truth = Engine.advance(plant, truth, w)
                    s = Engine.advance(plant, s, w)
                    if (truth.depletion >= p) overdue++
                }
                val answer = Learning.soilAnswers(profile).first { truth.depletion in Learning.band(it) }
                val watered = Event.Watered(start.plus(DatePeriod(days = day)), ranOutOfBottom = true, moisture = answer)
                s = Engine.apply(plant, s, watered)
                truth = Engine.apply(plant, truth, watered.copy(moisture = null))
                val drift = abs(ln(s.belief.k))
                assertTrue(drift <= ln(1.1), "$profile $place cycle $cycle: K ${s.belief.k} after answering $answer")
            }
        }
    }
}
