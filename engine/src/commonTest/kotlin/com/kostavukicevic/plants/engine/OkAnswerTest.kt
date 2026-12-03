// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.engine

import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.Month
import kotlinx.datetime.daysUntil
import kotlinx.datetime.plus
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class OkAnswerTest {

    private val nov30 = LocalDate(2026, Month.NOVEMBER, 30)

    private fun indoorDay(date: LocalDate) =
        WeatherDay(date, Coefficients.INDOOR_TEMP_REFERENCE_C, Coefficients.INDOOR_TEMP_REFERENCE_C, 0.0)

    private fun days(from: LocalDate, n: Int) = (0 until n).map { indoorDay(from.plus(DatePeriod(days = it))) }

    /** A 1.5 L plastic nursery pot with holes, 37 cm canopy, high light: indoor use far above what such pots show. */
    private val pachira = Plant(
        CareProfile(WaterStrategy.DRY_TOP_PART),
        canopyWidthCm = 37.0,
        pot = Pot(1.5),
        place = Place.Indoor(44.8, LightClass.HIGH),
    )

    @Test
    fun anOkAnswerIsNeverFollowedByWaterNowThatDay() {
        for (strategy in WaterStrategy.entries) {
            val plant = Plant(CareProfile(strategy), 30.0, Pot(2.0), Place.Indoor(44.8, LightClass.MEDIUM))
            val dryFraction = WaterBalance.dryFraction(plant.profile)
            // At, just above and well past the plant's dry point, with an unsure and a confident belief.
            for (d in listOf(dryFraction, dryFraction + 0.05, 0.65, 0.69, 0.75, 0.9, 1.0)) {
                for (belief in listOf(KBelief(), KBelief(logKVariance = 0.01))) {
                    val before = EngineState(depletion = d.coerceAtMost(1.0), belief = belief)
                    val after = Engine.apply(plant, before, Event.CheckIn(nov30, Moisture.OK))
                    val action = Engine.recommend(plant, after, days(nov30, 2)).action
                    assertFalse(action is Action.WaterNow, "$strategy, d=$d, sd=${belief.sd}: $action after OK")
                    assertTrue(after.depletion < dryFraction, "$strategy, d=$d: depletion ${after.depletion} after OK")
                }
            }
        }
    }

    @Test
    fun anOkAnswerPastTheDryPointKeepsKAndMovesTheSoilShortOfIt() {
        val state = EngineState(depletion = 0.65, belief = KBelief(logKMean = -0.37, logKVariance = 0.295 * 0.295))
        val after = Engine.apply(pachira, state, Event.CheckIn(nov30, Moisture.OK))
        assertEquals(state.belief.logKMean, after.belief.logKMean)
        assertEquals(WaterBalance.dryFraction(pachira.profile) * Coefficients.OK_DEPLETION_SHARE_OF_DRY, after.depletion, 1e-12)
    }

    /** Each "OK" here comes when the model says the plant is due: "not yet" says nothing about K being right. */
    @Test
    fun tenDailyOksWithNoWateringNeverMakeThePlantConfident() {
        val plant = Plant(CareProfile(WaterStrategy.DRY_TOP_PART), 20.0, Pot(2.0), Place.Indoor(44.8, LightClass.MEDIUM))
        var state = Engine.initial(plant)
        for (day in days(nov30, 10)) {
            state = Engine.apply(plant, state, Event.CheckIn(day.date, Moisture.OK))
            assertTrue(state.belief.sd >= Coefficients.CONFIDENT_SD, "sd ${state.belief.sd} on ${day.date}")
            state = Engine.advance(plant, state, day)
        }
    }

    @Test
    fun anOkAnswerShortOfTheDryPointIsAgreement() {
        val state = EngineState(depletion = 0.5, belief = KBelief(logKMean = -0.37, logKVariance = 0.295 * 0.295))
        val after = Engine.apply(pachira, state, Event.CheckIn(nov30, Moisture.OK))
        assertTrue(after.belief.logKMean == state.belief.logKMean)
        assertTrue(after.depletion == 0.5)
    }

    /**
     * Soaked on day 0, "Too wet" on day 1, "OK" on day 2, as the planner replays a timeline. On c3509da this said
     * "Water now" on day 2, right after the "OK".
     */
    @Test
    fun aSlowIndoorPotIsNotWateredAfterTooWetThenOk() {
        val timeline = days(nov30, 4)
        var state = Engine.initial(pachira)
        state = Engine.apply(pachira, state, Event.Watered(nov30, ranOutOfBottom = true))
        state = Engine.advance(pachira, state, timeline[0])
        state = Engine.apply(pachira, state, Event.CheckIn(timeline[1].date, Moisture.TOO_WET))
        state = Engine.advance(pachira, state, timeline[1])
        state = Engine.apply(pachira, state, Event.CheckIn(timeline[2].date, Moisture.OK))
        assertFalse(Engine.recommend(pachira, state, timeline.drop(2)).action is Action.WaterNow)
        state = Engine.advance(pachira, state, timeline[2])
        assertFalse(Engine.recommend(pachira, state, timeline.drop(3)).action is Action.WaterNow)
    }

    /** The pot uses about 0.06 of itself a day; answers given from that keep pulling K down, past the old floor. */
    @Test
    fun repeatedAnswersOnASlowPotKeepLoweringK() {
        val timeline = days(nov30, 8)
        var state = Engine.apply(pachira, Engine.initial(pachira), Event.Watered(nov30, ranOutOfBottom = true))
        state = Engine.advance(pachira, state, timeline[0])
        val ks = mutableListOf(state.belief.k)
        for (day in timeline.drop(1)) {
            val trueDepletion = 0.06 * nov30.daysUntil(day.date)
            val answer = listOf(Moisture.TOO_WET, Moisture.OK).first { trueDepletion in Learning.band(it) }
            state = Engine.apply(pachira, state, Event.CheckIn(day.date, answer))
            ks += state.belief.k
            state = Engine.advance(pachira, state, day)
        }
        for ((a, b) in ks.zipWithNext()) assertTrue(b <= a, "K rose: $ks")
        assertTrue(ks.last() < 0.3, "K $ks")
    }

    @Test
    fun kCanGoBelowPointThree() {
        var b = KBelief()
        repeat(10) { b = Learning.update(b, 0.6, Moisture.TOO_WET, drySideFast = false).belief }
        assertTrue(b.k < 0.3, "K ${b.k}")
    }
}
