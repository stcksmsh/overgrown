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

    /**
     * A big pot, so its own depletion stays below water stress: the extra loss of the first days is the
     * top layer alone, and once the top has dried the day's loss is transpiration.
     */
    @Test
    fun aWateredPotLosesMoreOnItsFirstDaysThanOnceTheTopHasDried() {
        val plant = indoor().copy(pot = Pot(20.0, heightCm = 30.0))
        assertEquals(1.0, WaterBalance.canopyCover(plant), 1e-12)
        val capacity = WaterBalance.capacityMl(plant)
        var s = watered(plant)
        val days = (0 until 20).map { indoorDay.copy(date = dec1.plus(DatePeriod(days = it))) }
        val use = days.map { day ->
            val before = s.depletion
            s = Engine.advance(plant, s, day)
            (s.depletion - before) * capacity
        }
        val transpiration = days.map { WaterBalance.dailyUseMl(plant, it, 1.0) }
        assertEquals(transpiration.first() + WaterBalance.surfaceStageOneMl(plant, days.first()), use.first(), 1e-6)
        assertTrue(s.depletion < WaterBalance.dryFraction(plant.profile), "pot ${s.depletion}")
        assertTrue(s.surface > 0.99, "top ${s.surface}")
        for (d in 15 until 20) assertEquals(transpiration[d], use[d], 0.05 * transpiration[d], "day $d")
        assertTrue(use.first() > 1.5 * use.takeLast(5).average(), "first day ${use.first()}, late ${use.takeLast(5)}")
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

    /** A check-in adds no water: the top keeps its state, read no wetter than the pot. */
    @Test
    fun aCheckInLeavesTheTopAsItWas() {
        val plant = indoor()
        val dryTop = EngineState(depletion = 0.5, surfaceDepletion = 1.0)
        val wet = Engine.apply(plant, dryTop, Event.CheckIn(dec1, Moisture.TOO_WET))
        assertTrue(wet.depletion < 0.5, "pot ${wet.depletion}")
        assertEquals(1.0, wet.surface, 1e-12)
        val wetTop = EngineState(depletion = 0.2, surfaceDepletion = 0.0)
        val dry = Engine.apply(plant, wetTop, Event.CheckIn(dec1, Moisture.BONE_DRY))
        assertEquals(0.0, dry.surfaceDepletion, 1e-12)
        assertEquals(dry.depletion, dry.surface, 1e-12)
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
    fun aPorousPotGivesTheSameOutputAsUnglazedTerracotta() {
        assertEquals(WaterBalance.materialFactor(PotMaterial.UNGLAZED_TERRACOTTA), WaterBalance.materialFactor(PotMaterial.POROUS), 0.0)
        for ((plant, day) in listOf(indoor() to indoorDay, outdoor(5.0) to summerDay)) {
            val terracotta = plant.copy(pot = pot.copy(material = PotMaterial.UNGLAZED_TERRACOTTA))
            val porous = plant.copy(pot = pot.copy(material = PotMaterial.POROUS))
            assertEquals(WaterBalance.dailyUseMl(terracotta, day, 1.0), WaterBalance.dailyUseMl(porous, day, 1.0), 0.0)
            assertEquals(WaterBalance.surfaceStageOneMl(terracotta, day), WaterBalance.surfaceStageOneMl(porous, day), 0.0)
        }
    }

    @Test
    fun evaporationIsNotScaledByThePotMaterialOrTheWaterUseFactor() {
        val plant = indoor()
        val e = WaterBalance.surfaceStageOneMl(plant, indoorDay)
        assertEquals(e, WaterBalance.surfaceStageOneMl(plant.copy(pot = pot.copy(material = PotMaterial.UNGLAZED_TERRACOTTA)), indoorDay), 1e-12)
        assertEquals(e, WaterBalance.surfaceStageOneMl(plant.copy(profile = plant.profile.copy(waterUseFactor = 2.0)), indoorDay), 1e-12)
        val o = outdoor(5.0)
        val eo = WaterBalance.surfaceStageOneMl(o, summerDay)
        assertTrue(eo > 0.0)
        assertEquals(eo, WaterBalance.surfaceStageOneMl(o.copy(pot = pot.copy(material = PotMaterial.UNGLAZED_TERRACOTTA)), summerDay), 1e-12)
        assertEquals(eo, WaterBalance.surfaceStageOneMl(o.copy(profile = o.profile.copy(waterUseFactor = 0.5)), summerDay), 1e-12)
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
    fun aLittleRainWetsOnlyPartOfTheTop() {
        val plant = outdoor(5.0)
        val dryTop = EngineState(depletion = 0.5, surfaceDepletion = 1.0)
        val drizzle = summerDay.copy(precipitationMm = Coefficients.RAIN_MIN_MM)
        val rain = WaterBalance.rainRefillMl(plant, drizzle)
        assertTrue(rain > 0.0 && rain < WaterBalance.surfaceLayerMl(plant), "rain $rain, layer ${WaterBalance.surfaceLayerMl(plant)}")
        val after = Engine.advance(plant, dryTop, drizzle)
        assertEquals(1 - rain / WaterBalance.surfaceLayerMl(plant), after.surface, 1e-9)
        assertTrue(after.surface > after.depletion, "top ${after.surface}, pot ${after.depletion}")
    }

    /** D120: a dry-out-fully plant's gritty mix holds less water in its top layer, so less evaporates from it. */
    @Test
    fun anIndoorSucculentPotEvaporatesLessFromItsTopThanAMoistureLovingOne() {
        val succulent = indoor(WaterStrategy.DRY_OUT_FULLY)
        val moist = indoor(WaterStrategy.EVENLY_MOIST)
        fun evaporated(plant: Plant): Double {
            var s = Engine.initial(plant)
            var total = 0.0
            for (i in 0 until 7) {
                val day = indoorDay.copy(date = dec1.plus(DatePeriod(days = i)))
                total += WaterBalance.surfaceEvaporationMl(plant, day, s.surface)
                s = Engine.advance(plant, s, day)
            }
            return total
        }
        val dry = evaporated(succulent)
        val wet = evaporated(moist)
        assertTrue(dry < 0.8 * wet, "succulent $dry ml, moisture-loving $wet ml")
    }

    @Test
    fun theLayerIsNeverMoreThanTheBucket() {
        for (litres in listOf(0.05, 0.2, 1.0, 10.0)) for (h in listOf(1.0, 2.0, 5.0, 30.0)) {
            val plant = indoor(WaterStrategy.DRY_OUT_FULLY).copy(pot = Pot(litres, heightCm = h))
            assertTrue(WaterBalance.surfaceLayerMl(plant) <= WaterBalance.capacityMl(plant) + 1e-9)
        }
    }
}
