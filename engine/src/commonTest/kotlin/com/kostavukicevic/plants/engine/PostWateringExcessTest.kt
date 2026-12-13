// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.engine

import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.Month
import kotlinx.datetime.plus
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** D120: water a drained watering leaves above the pot's settled full weight. */
class PostWateringExcessTest {

    private val dec1 = LocalDate(2026, Month.DECEMBER, 1)
    private val indoorDay = WeatherDay(dec1, 21.0, 21.0, 0.0)
    private val pot = Pot(1.5, heightCm = 12.0)
    private val indoor = Plant(CareProfile(WaterStrategy.EVENLY_MOIST), 30.0, pot, Place.Indoor(44.8, LightClass.MEDIUM))
    private val outdoor = Plant(CareProfile(WaterStrategy.EVENLY_MOIST), 30.0, pot, Place.Outdoor(44.8, RainExposure.OPEN))
    private val moist = EngineState(depletion = 0.3, surfaceDepletion = 0.5)
    private val full = 1500 * Coefficients.EXCESS_WATER_SHARE

    private fun days(n: Int) = (0 until n).map { indoorDay.copy(date = dec1.plus(DatePeriod(days = it))) }

    /** The excess meets the first days' demand, so the bucket stays full, then it is gone within the window and the bucket draws down. */
    @Test
    fun aDrainedWateringLeavesAnExcessThatIsGoneWithinDays() {
        var s = Engine.apply(indoor, moist, Event.Watered(dec1, ranOutOfBottom = true))
        assertEquals(full, s.excessMl, 1e-9)
        assertEquals(0.0, s.depletion, 1e-12)
        val demand = Engine.predictedUseMl(indoor, s, indoorDay)
        assertTrue(demand < full, "demand $demand, excess $full")

        s = Engine.advance(indoor, s, indoorDay)
        assertEquals(0.0, s.depletion, 1e-12)
        assertEquals((full - demand) * (1 - Coefficients.EXCESS_DRAIN_PER_DAY), s.excessMl, 1e-9)

        val excess = mutableListOf(s.excessMl)
        for (day in days(6).drop(1)) {
            s = Engine.advance(indoor, s, day)
            excess += s.excessMl
        }
        assertTrue(excess.zipWithNext().all { (a, b) -> b < a || b == 0.0 }, "excess by day $excess")
        assertEquals(0.0, excess.last(), "excess by day $excess")
        assertTrue(s.depletion > 0.0, "pot ${s.depletion}")
    }

    @Test
    fun noExcessWithoutAFullDrainedWatering() {
        // A partial watering runs nothing out.
        assertEquals(0.0, Engine.apply(indoor, moist, Event.Watered(dec1, ranOutOfBottom = false)).excessMl)
        // Without holes nothing drains, so nothing sits above the settled weight.
        val noHoles = indoor.copy(pot = pot.copy(drainageHoles = false))
        assertEquals(0.0, Engine.apply(noHoles, moist, Event.Watered(dec1, ranOutOfBottom = true)).excessMl)
        // An indoor plant left to dry keeps none: its dried mix re-wets only in part and the pour runs through (D112).
        val succulent = indoor.copy(profile = CareProfile(WaterStrategy.DRY_OUT_FULLY))
        assertEquals(0.0, Engine.apply(succulent, moist, Event.Watered(dec1, ranOutOfBottom = true)).excessMl)
    }

    /** How dry the pot was before does not matter: a bone-dry pot that drains keeps the excess too. */
    @Test
    fun aDrainedWateringOfADryPotStillLeavesAnExcess() {
        val boneDry = EngineState(depletion = 1.0, surfaceDepletion = 1.0)
        assertEquals(full, Engine.apply(indoor, boneDry, Event.Watered(dec1, ranOutOfBottom = true)).excessMl, 1e-9)
        val answered = Engine.apply(indoor, boneDry, Event.Watered(dec1, ranOutOfBottom = true, moisture = Moisture.BONE_DRY))
        assertEquals(full, answered.excessMl, 1e-9)
    }

    /** A soil answer stays consistent with the excess: a pot that feels dry holds none, a wet one keeps it. */
    @Test
    fun aDryAnswerClearsTheExcessAndAWetOneKeepsIt() {
        val watered = Engine.apply(indoor, moist, Event.Watered(dec1, ranOutOfBottom = true))
        val next = dec1.plus(DatePeriod(days = 1))
        for (dry in listOf(Moisture.DRY, Moisture.BONE_DRY, Moisture.DRY_OR_BONE_DRY)) {
            assertEquals(0.0, Engine.apply(indoor, watered, Event.CheckIn(next, dry)).excessMl, "$dry")
        }
        assertEquals(full, Engine.apply(indoor, watered, Event.CheckIn(next, Moisture.TOO_WET)).excessMl, 1e-9)
    }

    @Test
    fun theExcessCarriesOverWhenThePlantIsBroughtInside() {
        val watered = Engine.apply(outdoor, moist, Event.Watered(dec1, ranOutOfBottom = true))
        val inside = Engine.advance(indoor, watered, indoorDay)
        assertEquals(KContext.INDOOR, inside.kContext)
        assertTrue(inside.excessMl > 0.0, "excess ${inside.excessMl}")
        assertEquals(0.0, inside.depletion, 1e-12)
    }

    @Test
    fun rainThatOverfillsADrainedPotLeavesAnExcess() {
        val nearlyFull = EngineState(depletion = 0.05, surfaceDepletion = 0.5)
        val storm = WeatherDay(LocalDate(2026, Month.JULY, 1), 15.0, 22.0, 40.0, et0Mm = 2.0)
        val after = Engine.advance(outdoor, nearlyFull, storm)
        assertEquals(0.0, after.depletion, 1e-12)
        assertTrue(after.excessMl > 0.0 && after.excessMl <= full, "excess ${after.excessMl}")
        val noHoles = outdoor.copy(pot = pot.copy(drainageHoles = false))
        assertEquals(0.0, Engine.advance(noHoles, nearlyFull, storm).excessMl)
        // Rain that only refills the bucket leaves none.
        val drizzle = storm.copy(precipitationMm = Coefficients.RAIN_MIN_MM)
        assertEquals(0.0, Engine.advance(outdoor, EngineState(depletion = 0.5), drizzle).excessMl)
    }
}
