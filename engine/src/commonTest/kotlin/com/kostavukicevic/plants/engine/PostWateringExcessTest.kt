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
    private val full = WaterBalance.capacityMl(indoor) * Coefficients.EXCESS_WATER_SHARE

    private fun days(n: Int) = (0 until n).map { indoorDay.copy(date = dec1.plus(DatePeriod(days = it))) }

    /** The excess leaves on its own: half of it a day, most of it within two days and none past the fourth. */
    @Test
    fun aDrainedWateringLeavesAnExcessThatIsGoneByTheFourthDay() {
        var s = Engine.apply(indoor, moist, Event.Watered(dec1, ranOutOfBottom = true))
        assertEquals(full, s.excessMl, 1e-9)
        assertEquals(0.0, s.depletion, 1e-12)
        val excess = mutableListOf<Double>()
        for (day in days(4)) {
            s = Engine.advance(indoor, s, day)
            excess += s.excessMl
        }
        assertEquals(full * (1 - Coefficients.EXCESS_DRAIN_PER_DAY), excess[0], 1e-9)
        assertTrue(excess[1] <= full * 0.3, "excess by day $excess")
        assertTrue(excess[2] > 0.0, "excess by day $excess")
        assertEquals(0.0, excess[3], "excess by day $excess")
    }

    @Test
    fun noExcessWithoutAFullDrainedWatering() {
        // A partial watering runs nothing out.
        assertEquals(0.0, Engine.apply(indoor, moist, Event.Watered(dec1, ranOutOfBottom = false)).excessMl)
        // Without holes nothing drains, so nothing sits above the settled weight.
        val noHoles = indoor.copy(pot = pot.copy(drainageHoles = false))
        assertEquals(0.0, Engine.apply(noHoles, moist, Event.Watered(dec1, ranOutOfBottom = true)).excessMl)
    }

    /**
     * The excess is held in the part of the pot a watering wets: one share of the bucket for every place and strategy,
     * so an indoor pot left to dry, whose watering re-wets only part of it, holds less than the same pot outdoors.
     */
    @Test
    fun theExcessIsTheSameShareOfTheBucketAnywhere() {
        for (depletion in listOf(0.0, 0.3, 0.7, 1.0)) {
            val state = EngineState(depletion = depletion, surfaceDepletion = 1.0)
            for (strategy in WaterStrategy.entries) for (base in listOf(indoor, outdoor)) {
                val plant = base.copy(profile = CareProfile(strategy))
                val excess = Engine.apply(plant, state, Event.Watered(dec1, ranOutOfBottom = true)).excessMl
                assertEquals(WaterBalance.capacityMl(plant) * Coefficients.EXCESS_WATER_SHARE, excess, 1e-9, "$strategy at $depletion")
            }
        }
        val dryTop = CareProfile(WaterStrategy.DRY_TOP_PART)
        val inside = Engine.apply(indoor.copy(profile = dryTop), moist, Event.Watered(dec1, ranOutOfBottom = true)).excessMl
        val outside = Engine.apply(outdoor.copy(profile = dryTop), moist, Event.Watered(dec1, ranOutOfBottom = true)).excessMl
        assertTrue(inside < outside, "indoor $inside, outdoor $outside")
    }

    /**
     * A pot at the end of its bucket is still wetter than the 27 % by volume below which peat takes up less of a pour
     * (Schulker et al. 2020), so the excess is the same from any depletion, for a plant that dries fully too.
     */
    @Test
    fun aPotAtTheEndOfItsBucketStillTakesUpTheFullExcess() {
        val succulent = indoor.copy(profile = CareProfile(WaterStrategy.DRY_OUT_FULLY))
        for (plant in listOf(indoor, succulent)) for (depletion in listOf(0.0, 0.5, 1.0)) {
            val watered = Engine.apply(plant, EngineState(depletion = depletion, surfaceDepletion = 1.0), Event.Watered(dec1, ranOutOfBottom = true))
            val expected = WaterBalance.capacityMl(plant) * Coefficients.EXCESS_WATER_SHARE
            assertEquals(expected, watered.excessMl, 1e-9, "${plant.profile.waterStrategy} at depletion $depletion")
        }
    }

    /**
     * The plant draws on the bucket as it would with no excess, so learning reads the bucket alone, and the excess
     * leaves at the same pace on a cool day and a hot one.
     */
    @Test
    fun theExcessLeavesTheBucketsDrawAsItWas() {
        val hot = WeatherDay(LocalDate(2026, Month.JULY, 1), 22.0, 34.0, 0.0, et0Mm = 7.0)
        for ((plant, day) in listOf(indoor to indoorDay, outdoor to hot, outdoor to indoorDay)) {
            val watered = Engine.apply(plant, moist, Event.Watered(day.date, ranOutOfBottom = true))
            val with = Engine.advance(plant, watered, day)
            val without = Engine.advance(plant, watered.copy(excessMl = 0.0), day)
            assertEquals(without.depletion, with.depletion, 1e-12, "${plant.place} on ${day.date}")
            assertEquals(WaterBalance.excessMl(plant) * (1 - Coefficients.EXCESS_DRAIN_PER_DAY), with.excessMl, 1e-9, "${plant.place} on ${day.date}")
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
        assertEquals(full, Engine.apply(indoor, watered, Event.CheckIn(next, Moisture.TOO_WET)).excessMl, 1e-9)
    }

    @Test
    fun theExcessCarriesOverWhenThePlantIsBroughtInside() {
        val watered = Engine.apply(outdoor, moist, Event.Watered(dec1, ranOutOfBottom = true))
        val inside = Engine.advance(indoor, watered, indoorDay)
        assertEquals(KContext.INDOOR, inside.kContext)
        assertTrue(inside.excessMl > 0.0, "excess ${inside.excessMl}")
        assertEquals(Engine.advance(indoor, watered.copy(excessMl = 0.0), indoorDay).depletion, inside.depletion, 1e-12)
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
