// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.engine

import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.Month
import kotlinx.datetime.plus
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** D117: evaporation from the pot top, FAO-56 chapter 7, as a layer on top of the bucket. */
class SurfaceEvaporationTest {

    private val dec1 = LocalDate(2026, Month.DECEMBER, 1)
    private val indoorDay = WeatherDay(dec1, 21.0, 21.0, 0.0)
    private val summerDay = WeatherDay(LocalDate(2026, Month.JULY, 1), 18.0, 30.0, 0.0, et0Mm = 5.0)

    private val pot = Pot(1.5, heightCm = 12.0)
    private fun indoor(strategy: WaterStrategy = WaterStrategy.EVENLY_MOIST, canopyCm: Double = 30.0) =
        Plant(CareProfile(strategy), canopyCm, pot, Place.Indoor(44.8, LightClass.MEDIUM))
    private fun outdoor(canopyCm: Double = 30.0) = Plant(CareProfile(WaterStrategy.EVENLY_MOIST), canopyCm, pot, Place.Outdoor(44.8, RainExposure.OPEN))

    private fun watered(plant: Plant) = Engine.apply(plant, Engine.initial(plant), Event.Watered(dec1, ranOutOfBottom = true))

    @Test
    fun aWetTopEvaporatesAtTheStageOneRateOverTheExposedShare() {
        val plant = indoor()
        val top = WaterBalance.potTopAreaM2(pot)
        // A 30 cm canopy covers the whole top of this pot, so half of it is exposed.
        assertEquals(1.0, WaterBalance.canopyCover(plant), 1e-12)
        assertEquals(Coefficients.SURFACE_EVAP_INDOOR_MM * (1 - Coefficients.SURFACE_CANOPY_SHADE_MAX) * top * 1000, WaterBalance.surfaceStageOneMl(plant, indoorDay), 1e-9)
        assertEquals(WaterBalance.surfaceStageOneMl(plant, indoorDay), WaterBalance.surfaceEvaporationMl(plant, indoorDay, 0.0), 1e-12)
    }

    @Test
    fun evaporationIsFullUpToTheReadilyEvaporableShareThenFallsToNothing() {
        val plant = indoor()
        val stageOne = WaterBalance.surfaceStageOneMl(plant, indoorDay)
        val byDepletion = (0..100).map { WaterBalance.surfaceEvaporationMl(plant, indoorDay, it / 100.0) }
        for ((i, e) in byDepletion.withIndex()) if (i / 100.0 <= Coefficients.SURFACE_REW_SHARE) assertEquals(stageOne, e, 1e-9, "at ${i / 100.0}")
        assertTrue(byDepletion.zipWithNext().all { (a, b) -> b <= a }, "evaporation by surface depletion $byDepletion")
        assertEquals(0.0, byDepletion.last(), 1e-12)
        for ((i, e) in byDepletion.withIndex()) assertTrue(e <= (1 - i / 100.0) * WaterBalance.surfaceLayerMl(plant) + 1e-9)
    }

    @Test
    fun aWateredPotLosesMoreOnItsFirstDaysThanOnceTheTopHasDried() {
        val plant = indoor()
        val capacity = WaterBalance.capacityMl(plant)
        var s = watered(plant)
        val use = (0 until 30).map {
            val before = s.depletion
            s = Engine.advance(plant, s, indoorDay.copy(date = dec1.plus(DatePeriod(days = it))))
            (s.depletion - before) * capacity
        }
        val transpiration = WaterBalance.dailyUseMl(plant, indoorDay, 1.0)
        assertEquals(transpiration + WaterBalance.surfaceStageOneMl(plant, indoorDay), use.first(), 1e-6)
        // Evaporation is front-loaded: by the time the top has dried, the day's loss is near transpiration alone.
        assertTrue(s.surface >= 0.99, "top ${s.surface}")
        val lastWeek = use.takeLast(7)
        assertTrue(lastWeek.all { it <= transpiration + 1e-6 }, "late use $lastWeek, transpiration $transpiration")
    }

    @Test
    fun theTopIsNeverReadWetterThanThePot() {
        val plant = indoor()
        val state = EngineState(depletion = 0.9)
        assertEquals(0.9, state.surface, 1e-12)
        val noTop = WaterBalance.surfaceEvaporationMl(plant, indoorDay, state.surface)
        assertEquals(WaterBalance.surfaceStageOneMl(plant, indoorDay) * (1 - 0.9) / (1 - Coefficients.SURFACE_REW_SHARE), noTop, 1e-9)
        assertEquals(noTop, Engine.predictedUseMl(plant, state, indoorDay) - WaterBalance.dailyUseMl(plant, indoorDay, 1.0), 1e-9)
    }

    @Test
    fun anyWateringWetsTheTop() {
        val plant = indoor()
        val dry = EngineState(depletion = 0.8, surfaceDepletion = 1.0)
        assertEquals(0.0, Engine.apply(plant, dry, Event.Watered(dec1, ranOutOfBottom = true)).surface, 1e-12)
        val partly = Engine.apply(plant, dry, Event.Watered(dec1, ranOutOfBottom = false))
        assertEquals(0.0, partly.surfaceDepletion, 1e-12)
        assertEquals(Coefficients.PARTIAL_WATERING_DEPLETION, partly.surface, 1e-12)
    }

    @Test
    fun evaporationIsNotScaledByKOrTheUseShare() {
        val plant = indoor(WaterStrategy.DRY_TOP_PART)
        val low = EngineState(belief = KBelief(logKMean = kotlin.math.ln(0.2)))
        val high = EngineState(belief = KBelief(logKMean = kotlin.math.ln(2.0)))
        val e = WaterBalance.surfaceStageOneMl(plant, indoorDay)
        assertEquals(e, WaterBalance.surfaceStageOneMl(indoor(WaterStrategy.EVENLY_MOIST), indoorDay), 1e-12)
        assertEquals(e, Engine.predictedUseMl(plant, low, indoorDay) - WaterBalance.dailyUseMl(plant, indoorDay, 0.2), 1e-9)
        assertEquals(e, Engine.predictedUseMl(plant, high, indoorDay) - WaterBalance.dailyUseMl(plant, indoorDay, 2.0), 1e-9)
    }

    @Test
    fun outdoorsKeStaysUnderTheEnergyLimitAndFallsWithCanopy() {
        val top = WaterBalance.potTopAreaM2(pot)
        for (canopyCm in listOf(1.0, 5.0, 10.0, 13.0, 20.0, 40.0)) {
            val plant = outdoor(canopyCm)
            val ke = WaterBalance.surfaceStageOneMl(plant, summerDay) / (5.0 * top * 1000)
            val kcb = Coefficients.OUTDOOR_CANOPY_COEFFICIENT * WaterBalance.canopyCover(plant)
            assertTrue(ke + kcb <= Coefficients.SURFACE_KC_MAX + 1e-9, "canopy $canopyCm: Ke $ke + Kcb $kcb")
            assertTrue(ke <= WaterBalance.exposedShare(plant) * Coefficients.SURFACE_KC_MAX + 1e-9, "canopy $canopyCm: Ke $ke")
        }
        val byCanopy = (2..40 step 2).map { WaterBalance.surfaceStageOneMl(outdoor(it.toDouble()), summerDay) }
        assertTrue(byCanopy.zipWithNext().all { (a, b) -> b <= a }, "outdoor evaporation by canopy $byCanopy")
    }

    @Test
    fun rainWetsTheTopOutdoors() {
        val plant = outdoor()
        val dryTop = EngineState(depletion = 0.5, surfaceDepletion = 1.0)
        val rainy = summerDay.copy(precipitationMm = 10.0)
        val after = Engine.advance(plant, dryTop, rainy)
        assertTrue(after.surface < 1.0 && after.surface >= after.depletion, "top ${after.surface}, pot ${after.depletion}")
        assertEquals(after.depletion, after.surface, 1e-12)
    }

    @Test
    fun theLayerIsNeverMoreThanTheBucket() {
        for (litres in listOf(0.05, 0.2, 1.0, 10.0)) for (h in listOf(1.0, 2.0, 5.0, 30.0)) {
            val plant = indoor(WaterStrategy.DRY_OUT_FULLY).copy(pot = Pot(litres, heightCm = h))
            assertTrue(WaterBalance.surfaceLayerMl(plant) <= WaterBalance.capacityMl(plant) + 1e-9)
        }
    }
}
