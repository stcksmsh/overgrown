// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.engine

import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.Month
import kotlinx.datetime.daysUntil
import kotlinx.datetime.plus
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class KMinTest {

    private val nov30 = LocalDate(2026, Month.NOVEMBER, 30)

    private fun days(from: LocalDate, n: Int) = (0 until n).map {
        val d = from.plus(DatePeriod(days = it))
        WeatherDay(d, Coefficients.INDOOR_TEMP_REFERENCE_C, Coefficients.INDOOR_TEMP_REFERENCE_C, 0.0)
    }

    private val pachira = Plant(
        CareProfile(WaterStrategy.DRY_TOP_PART),
        canopyWidthCm = 37.0,
        pot = Pot(1.5),
        place = Place.Indoor(44.8, LightClass.HIGH),
    )

    /**
     * The pot uses about 0.03 of itself a day; answers given from that keep pulling K down, past the old floor of 0.3.
     * The first days' answers agree with the engine while the watering's excess keeps its pot full (D120), so the run
     * spans twelve days to give K nine answers that disagree.
     */
    @Test
    fun repeatedAnswersOnASlowPotKeepLoweringK() {
        val timeline = days(nov30, 12)
        var state = Engine.apply(pachira, Engine.initial(pachira), Event.Watered(nov30, ranOutOfBottom = true))
        state = Engine.advance(pachira, state, timeline[0])
        val ks = mutableListOf(state.belief.k)
        for (day in timeline.drop(1)) {
            val trueDepletion = 0.03 * nov30.daysUntil(day.date)
            val answer = listOf(Moisture.TOO_WET, Moisture.OK).first { trueDepletion in Learning.band(it) }
            state = Engine.apply(pachira, state, Event.CheckIn(day.date, answer))
            ks += state.belief.k
            state = Engine.advance(pachira, state, day)
        }
        for ((a, b) in ks.zipWithNext()) assertTrue(b <= a, "K rose: $ks")
        assertTrue(ks.last() < 0.3, "K $ks")
    }

    @Test
    fun repeatedTooWetAnswersTakeKBelowPointThree() {
        var b = KBelief()
        repeat(10) { b = Learning.update(b, 0.6, Moisture.TOO_WET, drySideFast = false).belief }
        assertTrue(b.k < 0.3, "K ${b.k}")
    }

    @Test
    fun kStopsAtTheFloorAndUseStaysFiniteAndPositive() {
        var b = KBelief()
        repeat(200) { b = Learning.update(b, 0.9, Moisture.TOO_WET, drySideFast = false).belief }
        assertEquals(Coefficients.K_MIN, b.k, 1e-9)
        val state = EngineState(depletion = 0.2, belief = b)
        val after = Engine.advance(pachira, state, days(nov30, 1)[0])
        val used = after.depletion - state.depletion
        assertTrue(used.isFinite() && used > 0.0, "use $used")
    }
}
