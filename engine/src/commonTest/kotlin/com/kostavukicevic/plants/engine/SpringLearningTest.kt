// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.engine

import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.Month
import kotlinx.datetime.minus
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Outdoors on a spring day a check-in answer moves K at once in its own direction (D143). */
class SpringLearningTest {

    private val belgradeLat = 44.82
    private val sydneyLat = -33.87
    private val outdoor = Plant(CareProfile(WaterStrategy.DRY_TOP_PART), canopyWidthCm = 35.0, pot = Pot(5.0), place = Place.Outdoor(belgradeLat, RainExposure.OPEN))
    private val alwaysDry = outdoor.copy(profile = outdoor.profile.copy(droughtAsymmetry = DroughtAsymmetry.ALWAYS))
    private val indoor = outdoor.copy(place = Place.Indoor(belgradeLat, LightClass.HIGH))

    private val april = LocalDate(2026, Month.APRIL, 20)
    private val january = LocalDate(2026, Month.JANUARY, 20)

    /** [days] mild days (mean 15 degC) ending on [date]: warm enough for spring by temperature in any month. */
    private fun mild(date: LocalDate, days: Int = 7) =
        (days - 1 downTo 0).map { WeatherDay(date.minus(DatePeriod(days = it)), 10.0, 20.0, 0.0) }

    private fun kAfter(plant: Plant, date: LocalDate, depletion: Double, moisture: Moisture): Double {
        val state = EngineState(depletion = depletion, recent = mild(date), kContext = KContext.of(plant.place))
        return Engine.apply(plant, state, Event.CheckIn(date, moisture)).belief.k
    }

    private val k0 = KBelief().k

    @Test
    fun anOutdoorPlantInAprilRaisesKOnTheFirstDryAnswer() {
        assertTrue(kAfter(outdoor, april, 0.3, Moisture.DRY) > k0 * 1.1, "main waits for a second dry answer")
    }

    @Test
    fun anOutdoorPlantInAprilLowersKOnTheFirstTooWetAnswer() {
        // A NONE plant lowers K at once on main as well; spring keeps that.
        assertTrue(kAfter(outdoor, april, 0.8, Moisture.TOO_WET) < k0 / 1.1)
        // A plant whose care data makes the wet side slow waits on main; in spring it does not.
        assertTrue(kAfter(alwaysDry, april, 0.8, Moisture.TOO_WET) < k0 / 1.1, "main waits for a second too-wet answer")
    }

    @Test
    fun theSamePlantInJanuaryFollowsTheCareDataRule() {
        assertEquals(k0, kAfter(outdoor, january, 0.3, Moisture.DRY), 1e-9)
        assertEquals(k0, kAfter(alwaysDry, january, 0.8, Moisture.TOO_WET), 1e-9)
        assertTrue(kAfter(outdoor, january, 0.8, Moisture.TOO_WET) < k0 / 1.1)
    }

    @Test
    fun anIndoorPlantInAprilFollowsTheCareDataRule() {
        assertEquals(k0, kAfter(indoor, april, 0.3, Moisture.DRY), 1e-9)
        assertEquals(k0, kAfter(indoor.copy(profile = alwaysDry.profile), april, 0.8, Moisture.TOO_WET), 1e-9)
    }

    @Test
    fun springAtSydneyIsSeptemberToDecember() {
        val october = LocalDate(2026, Month.OCTOBER, 15)
        val aprilSydney = LocalDate(2026, Month.APRIL, 15)
        assertTrue(Engine.isSpringDay(sydneyLat, october, mild(october)))
        assertFalse(Engine.isSpringDay(sydneyLat, aprilSydney, mild(aprilSydney)))
        assertFalse(Engine.isSpringDay(belgradeLat, october, mild(october)))
        assertTrue(Engine.isSpringDay(belgradeLat, aprilSydney, mild(aprilSydney)))
    }

    @Test
    fun springEndsAtTheSolsticeAndNeedsAWarmWeek() {
        val june19 = LocalDate(2026, Month.JUNE, 19)
        val june24 = LocalDate(2026, Month.JUNE, 24)
        assertTrue(Engine.isSpringDay(belgradeLat, june19, mild(june19)))
        assertFalse(Engine.isSpringDay(belgradeLat, june24, mild(june24)), "the days are getting shorter")
        val cold = mild(april).map { it.copy(tMinC = 0.0, tMaxC = 10.0) }
        assertFalse(Engine.isSpringDay(belgradeLat, april, cold), "a 5 degC week is not spring")
    }

    @Test
    fun aPlantWithFewerThanFourDaysOfWeatherIsNotInSpringYet() {
        assertFalse(Engine.isSpringDay(belgradeLat, april, emptyList()))
        assertFalse(Engine.isSpringDay(belgradeLat, april, mild(april, days = 3)))
        assertTrue(Engine.isSpringDay(belgradeLat, april, mild(april, days = 4)))
        // A plant added today with no weather yet keeps the care data's rule.
        val added = Engine.apply(outdoor, EngineState(depletion = 0.3), Event.CheckIn(april, Moisture.DRY))
        assertEquals(k0, added.belief.k, 1e-9)
    }

    @Test
    fun beyondThePolarCircleSpringStillRunsToTheSolstice() {
        // At 78 degrees the day length reaches 24 h in late April; held at the D141 limit it keeps rising to the solstice.
        val june10 = LocalDate(2026, Month.JUNE, 10)
        assertTrue(Engine.isSpringDay(78.0, june10, mild(june10)))
        assertTrue(Engine.isSpringDay(-78.0, LocalDate(2026, Month.DECEMBER, 10), mild(LocalDate(2026, Month.DECEMBER, 10))))
        assertFalse(Engine.isSpringDay(78.0, LocalDate(2026, Month.JULY, 10), mild(LocalDate(2026, Month.JULY, 10))))
    }
}
