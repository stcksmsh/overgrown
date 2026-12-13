// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.engine

import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.Month
import kotlinx.datetime.plus
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.pow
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
    private val w = Coefficients.EXCESS_SHARE_WHEN_DRY
    private val fromMoist = full * (w + (1 - w) * (1 - moist.depletion).pow(Coefficients.EXCESS_DRYING_EXPONENT))

    private fun days(n: Int) = (0 until n).map { indoorDay.copy(date = dec1.plus(DatePeriod(days = it))) }

    /** The excess meets the first days' demand, so the bucket stays full, then it is gone within the window and the bucket draws down. */
    @Test
    fun aDrainedWateringLeavesAnExcessThatIsGoneWithinDays() {
        var s = Engine.apply(indoor, moist, Event.Watered(dec1, ranOutOfBottom = true))
        assertEquals(fromMoist, s.excessMl, 1e-9)
        assertEquals(0.0, s.depletion, 1e-12)
        val demand = Engine.predictedUseMl(indoor, s, indoorDay)
        assertTrue(demand < fromMoist, "demand $demand, excess $fromMoist")

        s = Engine.advance(indoor, s, indoorDay)
        assertEquals(0.0, s.depletion, 1e-12)
        assertEquals(WaterBalance.drainExcess(fromMoist, demand).second, s.excessMl, 1e-9)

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
    }

    /** The excess depends on the pot's moisture when watered, not on where it stands or how it is kept. */
    @Test
    fun theSamePotWateredAtTheSameDepletionFormsTheSameExcessAnywhere() {
        for (depletion in listOf(0.0, 0.3, 0.7, 1.0)) {
            val state = EngineState(depletion = depletion, surfaceDepletion = 1.0)
            val excesses = WaterStrategy.entries.flatMap { strategy ->
                listOf(indoor, outdoor).map { plant ->
                    Engine.apply(plant.copy(profile = CareProfile(strategy)), state, Event.Watered(dec1, ranOutOfBottom = true)).excessMl
                }
            }
            assertTrue(excesses.all { abs(it - excesses.first()) < 1e-9 }, "at $depletion: $excesses")
        }
    }

    /**
     * A dried mix takes up less of the water poured through it, so the excess falls as the pot dries: steeply at
     * first and then levelling off, through Schulker et al. (2020)'s three points (0.263, 0.312 and 1 of the moist
     * figure at the driest, middle and wettest level).
     */
    @Test
    fun aDrierPotKeepsLessExcess() {
        fun excessAt(depletion: Double) =
            Engine.apply(indoor, EngineState(depletion = depletion, surfaceDepletion = 1.0), Event.Watered(dec1, ranOutOfBottom = true)).excessMl
        val excess = (0..10).map { excessAt(it / 10.0) }
        assertEquals(full, excess.first(), 1e-9)
        assertEquals(full * 0.263, excess.last(), full * 0.001)
        assertEquals(full * 0.312, excessAt(0.5), full * 0.002)
        assertTrue(excess.zipWithNext().all { (a, b) -> b < a }, "excess by depletion $excess")
        val steps = excess.zipWithNext { a, b -> a - b }
        assertTrue(steps.zipWithNext().all { (a, b) -> b < a }, "steps shrink as the pot dries: $steps")
    }

    /** The excess drains while it meets demand, as the truth's hour-by-hour day does; not before it or after it. */
    @Test
    fun theExcessDrainsWhileItMeetsTheDaysDemand() {
        val hourlyRate = 1 - (1 - Coefficients.EXCESS_DRAIN_PER_DAY).pow(1.0 / 2400)
        for ((excess, demand) in listOf(150.0 to 20.0, 150.0 to 0.0, 30.0 to 60.0, 10.0 to 200.0)) {
            var e = excess
            var met = 0.0
            repeat(2400) {
                val take = min(e, demand / 2400)
                met += take
                e = (e - take) * (1 - hourlyRate)
            }
            val (fromExcess, left) = WaterBalance.drainExcess(excess, demand)
            assertEquals(met, fromExcess, 0.05, "met from $excess against $demand")
            assertEquals(e, left, 0.05, "left from $excess against $demand")
        }
    }

    /** A soil answer stays consistent with the excess: a pot that feels dry holds none, a wet one keeps it. */
    @Test
    fun aDryAnswerClearsTheExcessAndAWetOneKeepsIt() {
        val watered = Engine.apply(indoor, moist, Event.Watered(dec1, ranOutOfBottom = true))
        val next = dec1.plus(DatePeriod(days = 1))
        for (dry in listOf(Moisture.DRY, Moisture.BONE_DRY, Moisture.DRY_OR_BONE_DRY)) {
            assertEquals(0.0, Engine.apply(indoor, watered, Event.CheckIn(next, dry)).excessMl, "$dry")
        }
        assertEquals(fromMoist, Engine.apply(indoor, watered, Event.CheckIn(next, Moisture.TOO_WET)).excessMl, 1e-9)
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
