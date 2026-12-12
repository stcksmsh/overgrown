// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.engine

import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.Month
import kotlinx.datetime.plus
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** An outdoor plant brought inside for a while learns one K inside and keeps its outdoor K for when it goes back out (D116). */
class PerContextKTest {

    private val outside = Plant(CareProfile(WaterStrategy.DRY_TOP_PART), canopyWidthCm = 35.0, pot = Pot(5.0), place = Place.Outdoor(44.82, RainExposure.OPEN))
    private val inside = outside.copy(place = Place.Indoor(44.82, LightClass.MEDIUM))

    private val day0 = LocalDate(2026, Month.NOVEMBER, 20)
    private fun date(n: Int) = day0.plus(DatePeriod(days = n))
    private fun weather(n: Int) = WeatherDay(date(n), 2.0, 9.0, 0.0)

    /** An outdoor K learned from two "too wet" answers. */
    private fun learnedOutside(): EngineState {
        var s = Engine.advance(outside, Engine.initial(outside), weather(0))
        s = Engine.apply(outside, s.copy(depletion = 0.5), Event.CheckIn(date(1), Moisture.TOO_WET))
        s = Engine.apply(outside, s.copy(depletion = 0.5), Event.CheckIn(date(2), Moisture.TOO_WET))
        assertTrue(s.belief.k < 1.0, "outdoor K ${s.belief.k}")
        return s
    }

    @Test
    fun thePlantsOwnContextIsTakenOnFirstSightAndNothingIsParked() {
        val s = Engine.advance(outside, Engine.initial(outside), weather(0))
        assertEquals(KContext.OUTDOOR, s.kContext)
        assertNull(s.parked)
        assertEquals(KContext.INDOOR, Engine.advance(inside, Engine.initial(inside), weather(0)).kContext)
    }

    @Test
    fun broughtInsideForTheFirstTimeItStartsFromThePriorAndTheOutdoorKWaits() {
        val out = learnedOutside()
        val inSide = Engine.inContext(inside, out)
        assertEquals(KContext.INDOOR, inSide.kContext)
        assertEquals(KBelief(), inSide.belief)
        assertEquals(out.belief, inSide.parked)
        // The pot is the same pot: what it holds carries over.
        assertEquals(out.depletion, inSide.depletion)
    }

    @Test
    fun theTopLayerBelongsToThePotAndCarriesOverWhenThePlantComesInside() {
        val out = learnedOutside().copy(depletion = 0.1, surfaceDepletion = 0.3)
        val inSide = Engine.inContext(inside, out)
        assertEquals(0.3, inSide.surfaceDepletion)
        assertEquals(0.3, Engine.inContext(outside, inSide).surfaceDepletion)
    }

    @Test
    fun answersInsideMoveOnlyTheInsideKAndTheOutdoorKComesBackAsItWas() {
        val out = learnedOutside()
        var s = Engine.apply(inside, out.copy(depletion = 0.2), Event.CheckIn(date(3), Moisture.DRY_OR_BONE_DRY))
        s = Engine.apply(inside, s.copy(depletion = 0.2), Event.CheckIn(date(3), Moisture.DRY_OR_BONE_DRY))
        assertTrue(s.belief.k > 1.0, "inside K ${s.belief.k}")
        assertEquals(out.belief, s.parked)

        val back = Engine.inContext(outside, s)
        assertEquals(KContext.OUTDOOR, back.kContext)
        assertEquals(out.belief, back.belief)
        assertEquals(s.belief, back.parked)
    }

    @Test
    fun aSecondStayInsideResumesTheKLearnedInTheFirst() {
        var s = Engine.apply(inside, learnedOutside().copy(depletion = 0.5), Event.CheckIn(date(3), Moisture.TOO_WET))
        val insideK = s.belief
        s = Engine.inContext(outside, s)
        s = Engine.inContext(inside, s)
        assertEquals(insideK, s.belief)
    }

    @Test
    fun theKAwayDriftsLikeTheKHereButTakesNoWeatherGapBump() {
        val out = learnedOutside()
        var s = Engine.inContext(inside, out)
        var never = out
        repeat(5) { n ->
            s = Engine.advance(inside, s, weather(3 + n))
            never = Engine.advance(outside, never, weather(3 + n))
        }
        assertEquals(never.belief, s.parked)
        // A gap in outdoor weather bumps only the K of the context the plant is in.
        val gap = { n: Int -> weather(n).copy(quality = WeatherQuality.CLIMATOLOGY_FILL) }
        var gapped = Engine.inContext(inside, out)
        repeat(Coefficients.WEATHER_GAP_DAYS) { n -> gapped = Engine.advance(inside, gapped, gap(3 + n)) }
        var outGapped = out
        repeat(Coefficients.WEATHER_GAP_DAYS) { n -> outGapped = Engine.advance(outside, outGapped, gap(3 + n)) }
        assertTrue(outGapped.belief.logKVariance > gapped.parked!!.logKVariance)
    }

    @Test
    fun aRepotWidensTheKInBothContextsAndAMoveOnlyTheOneItIsIn() {
        val s = Engine.inContext(inside, learnedOutside())
        val repotted = Engine.apply(inside, s, Event.Repotted(date(3)))
        assertTrue(repotted.parked!!.logKVariance > s.parked!!.logKVariance)
        // Brought back out after the repot, the outdoor K is the widened one.
        assertEquals(repotted.parked, Engine.inContext(outside, repotted).belief)
        val moved = Engine.apply(inside, s, Event.Moved(date(3)))
        assertEquals(s.parked, moved.parked)
    }

    @Test
    fun recommendAndPredictedUseFollowThePlantPassedIn() {
        val out = learnedOutside()
        val day = WeatherDay(date(3), 21.0, 21.0, 0.0)
        assertEquals(
            WaterBalance.dailyUseMl(inside, day, 1.0) + WaterBalance.surfaceEvaporationMl(inside, day, out.surface),
            Engine.predictedUseMl(inside, out, day),
        )
        assertEquals(
            WaterBalance.dailyUseMl(outside, day, out.belief.k) + WaterBalance.surfaceEvaporationMl(outside, day, out.surface),
            Engine.predictedUseMl(outside, out, day),
        )
        // Unsure of K inside (the prior), the engine asks for a soil check where the confident outdoor K would not.
        val confident = out.copy(depletion = 0.4, belief = out.belief.copy(logKVariance = 0.01))
        assertEquals(Action.None, Engine.recommend(outside, confident, listOf(weather(3))).action)
        assertEquals(Action.CheckSoil(PromptReason.UNCERTAIN), Engine.recommend(inside, confident, listOf(day)).action)
    }
}
