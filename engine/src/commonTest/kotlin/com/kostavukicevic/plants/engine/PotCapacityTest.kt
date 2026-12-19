// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.engine

import kotlinx.datetime.LocalDate
import kotlinx.datetime.Month
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * D142: the bucket of small pots against the PRIORs in [Coefficients], and what a watering that did not run out of
 * the bottom refills.
 */
class PotCapacityTest {

    private val dec1 = LocalDate(2026, Month.DECEMBER, 1)
    private val indoor = Place.Indoor(44.8, LightClass.MEDIUM)
    private val outdoor = Place.Outdoor(44.8, RainExposure.COVERED)

    private fun plant(pot: Pot, strategy: WaterStrategy, place: Place) = Plant(CareProfile(strategy), 15.0, pot, place)

    @Test
    fun nineCentimetreHalfLitrePot() {
        val pot = Pot(0.5, heightCm = 9.0)
        // 0.30 + 0.01 x 6 cm = 0.36, held at the 0.35 cap.
        assertEquals(0.35, WaterBalance.availableWaterFraction(pot), 1e-12)
        assertEquals(175.0, WaterBalance.capacityMl(plant(pot, WaterStrategy.DRY_TOP_PART, outdoor)), 1e-9)
        assertEquals(175.0 * Coefficients.INDOOR_DRYING_SHARE, WaterBalance.capacityMl(plant(pot, WaterStrategy.DRY_TOP_PART, indoor)), 1e-9)
        assertEquals(175.0, WaterBalance.capacityMl(plant(pot, WaterStrategy.EVENLY_MOIST, indoor)), 1e-9)
    }

    @Test
    fun nurseryPotOfAPlantLeftToDryFully() {
        val pot = Pot(0.94, heightCm = 10.8, inNurseryPot = true)
        val awf = 0.30 + 0.01 * (15.0 - 10.8)
        assertEquals(awf, WaterBalance.availableWaterFraction(pot), 1e-12)
        val bucket = WaterBalance.capacityMl(plant(pot, WaterStrategy.DRY_OUT_FULLY, indoor))
        assertEquals(940 * awf * Coefficients.INDOOR_DRY_OUT_FULLY_SHARE, bucket, 1e-9)
        assertEquals(141.4, bucket, 0.1)
        // Smaller than the same pot of a plant that dries its top part only.
        assertTrue(bucket < WaterBalance.capacityMl(plant(pot, WaterStrategy.DRY_TOP_PART, indoor)))
    }

    @Test
    fun potsFifteenCentimetresOrTallerHoldTheReferenceShare() {
        for (pot in listOf(Pot(2.0, heightCm = 15.0), Pot(2.0, heightCm = 30.0), Pot(2.0, shape = PotShape.TALL), Pot(2.0))) {
            assertEquals(Coefficients.AVAILABLE_WATER_FRACTION, WaterBalance.availableWaterFraction(pot), 1e-12, "$pot")
            assertEquals(600.0, WaterBalance.capacityMl(plant(pot, WaterStrategy.EVENLY_MOIST, outdoor)), 1e-9, "$pot")
        }
        // A pot without holes holds the same.
        assertEquals(600.0, WaterBalance.capacityMl(Pot(2.0, heightCm = 20.0, drainageHoles = false)), 1e-9)
    }

    @Test
    fun aWateringThatDidNotRunOutRefillsPartOfTheDeficit() {
        val drained = plant(Pot(1.0), WaterStrategy.DRY_TOP_PART, outdoor)
        val undrained = plant(Pot(1.0, drainageHoles = false), WaterStrategy.DRY_TOP_PART, outdoor)
        for (d in listOf(0.1, 0.6, 1.0)) {
            val state = EngineState(depletion = d)
            assertEquals(0.0, Engine.apply(drained, state, Event.Watered(dec1, ranOutOfBottom = true)).depletion)
            val partial = Engine.apply(drained, state, Event.Watered(dec1, ranOutOfBottom = false)).depletion
            assertEquals(d * (1 - Coefficients.PARTIAL_WATERING_REFILL_SHARE), partial, 1e-12)
            assertTrue(partial > 0.0 && partial < d, "drained, from $d")
            // A pot without holes is refilled by the app's dose for it.
            val noHoles = Engine.apply(undrained, state, Event.Watered(dec1, ranOutOfBottom = false)).depletion
            assertEquals(d - WaterBalance.doseMl(d, undrained) / WaterBalance.capacityMl(undrained), noHoles, 1e-12)
            assertTrue(noHoles > 0.0 && noHoles < d, "no holes, from $d")
        }
    }

    @Test
    fun aPartialWateringOnAFullPotLeavesItFull() {
        val p = plant(Pot(1.0), WaterStrategy.EVENLY_MOIST, indoor)
        assertEquals(0.0, Engine.apply(p, EngineState(depletion = 0.0), Event.Watered(dec1, ranOutOfBottom = false)).depletion)
    }
}
