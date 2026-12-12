// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.engine

import kotlinx.datetime.LocalDate
import kotlinx.datetime.Month
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * D112 and D117: only indoor plants left to dry get the drying shares, half the bucket and a lower share of
 * use; every other plant keeps the pot-only bucket and use.
 */
class DryingShareTest {

    private val day = WeatherDay(LocalDate(2026, Month.DECEMBER, 1), 21.0, 21.0, 0.0)
    private val pot = Pot(1.5, heightCm = 12.0)
    private val canopyCm = 30.0
    private val indoorPlace = Place.Indoor(44.8, LightClass.MEDIUM)
    private val outdoorPlace = Place.Outdoor(44.8, RainExposure.PARTIAL)

    private fun plant(strategy: WaterStrategy, place: Place) = Plant(CareProfile(strategy), canopyCm, pot, place)

    private fun potOnlyUseMl(place: Place): Double {
        val canopy = WaterBalance.canopyAreaM2(canopyCm)
        return when (place) {
            is Place.Indoor -> WaterBalance.indoorUseMl(place, canopy, pot.material, 1.0, Solar.dayLengthHours(place.latitudeDeg, day.date.dayOfYear))
            is Place.Outdoor -> WaterBalance.outdoorUseMl(WaterBalance.et0Mm(day, place.latitudeDeg), canopy, pot.material, 1.0)
        }
    }

    private fun assertShare(bucket: Double, use: Double, plant: Plant) {
        assertEquals(bucket, WaterBalance.dryingShare(plant), 1e-12)
        assertEquals(WaterBalance.capacityMl(pot) * bucket, WaterBalance.capacityMl(plant), 1e-9)
        assertEquals(use, WaterBalance.dryingUseShare(plant), 1e-12)
        assertEquals(potOnlyUseMl(plant.place) * use, WaterBalance.dailyUseMl(plant, day, 1.0), 1e-9)
    }

    @Test
    fun outdoorPlantsKeepThePotOnlyBucketAndUse() {
        WaterStrategy.entries.forEach { assertShare(1.0, 1.0, plant(it, outdoorPlace)) }
    }

    @Test
    fun indoorPlantsKeptMoistKeepThePotOnlyBucketAndUse() {
        listOf(WaterStrategy.EVENLY_MOIST, WaterStrategy.WET_FEET, WaterStrategy.EPIPHYTE_SOAK)
            .forEach { assertShare(1.0, 1.0, plant(it, indoorPlace)) }
    }

    @Test
    fun indoorPlantsLeftToDryGetHalfTheBucketAndTheirUseShare() {
        listOf(WaterStrategy.DRY_OUT_FULLY, WaterStrategy.DRY_TOP_PART)
            .forEach { assertShare(0.5, Coefficients.INDOOR_DRYING_USE_SHARE, plant(it, indoorPlace)) }
    }
}
