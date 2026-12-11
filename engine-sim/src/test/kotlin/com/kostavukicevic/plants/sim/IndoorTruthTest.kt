// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.sim

import com.kostavukicevic.plants.engine.CareProfile
import com.kostavukicevic.plants.engine.Engine
import com.kostavukicevic.plants.engine.Event
import com.kostavukicevic.plants.engine.LightClass
import com.kostavukicevic.plants.engine.Place
import com.kostavukicevic.plants.engine.Plant
import com.kostavukicevic.plants.engine.Pot
import com.kostavukicevic.plants.engine.RainExposure
import com.kostavukicevic.plants.engine.WaterStrategy
import com.kostavukicevic.plants.engine.WeatherDay
import kotlinx.datetime.LocalDate
import kotlinx.datetime.Month
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The indoor truth against the field weighings of D107 and D112: it follows real pots, not the engine. */
class IndoorTruthTest {

    private val date = LocalDate(2026, Month.DECEMBER, 1)
    private val obs = ObsDay(date, 21.0, 21.0, 0.0, 0.0, 50.0, 0.0)

    private fun indoor(strategy: WaterStrategy, litres: Double, heightCm: Double, canopyCm: Double) =
        Plant(CareProfile(strategy), canopyWidthCm = canopyCm, pot = Pot(litres, heightCm = heightCm), place = Place.Indoor(44.8, LightClass.MEDIUM))

    /** Field pot P: dry top part, 1.495 l, 37 cm canopy, MEDIUM light; 31 g/day while wet, surface evaporation included. */
    private val p = indoor(WaterStrategy.DRY_TOP_PART, 1.495, 12.6, 37.0)
    private val pMeasuredWetUse = (1045.0 - 978.0) / 51.5 * 24

    @Test
    fun truthForPStraddlesTheEngineAndCentresOnTheWeighing() {
        val use = List(2000) { Truth.day(TruthPlant.draw(p, Random(it)), obs, 0.0, 0.0).useMl }.sorted()
        // The engine's first day from a full pot, transpiration and surface evaporation, as the truth's day is.
        val watered = Engine.apply(p, Engine.initial(p), Event.Watered(date, ranOutOfBottom = true))
        val engine = Engine.predictedUseMl(p, watered, WeatherDay(date, 21.0, 21.0, 0.0))
        val p10 = use[200]
        val median = use[1000]
        val p90 = use[1800]
        println("P truth p10 $p10 median $median p90 $p90 | engine $engine | measured $pMeasuredWetUse")
        assertTrue(p10 < engine && engine < p90, "engine $engine outside truth p10 $p10 - p90 $p90")
        assertTrue(median in pMeasuredWetUse * 0.85..pMeasuredWetUse * 1.15, "truth median $median against measured $pMeasuredWetUse")
    }

    /** Field pot F, kept evenly moist, used more than predicted, so its truth is not lowered with the plants left to dry. */
    @Test
    fun onlyIndoorPlantsLeftToDryGetTheLowerUse() {
        val f = indoor(WaterStrategy.EVENLY_MOIST, 0.725, 9.9, 20.0)
        val outdoor = p.copy(place = Place.Outdoor(44.8, RainExposure.OPEN))
        assertEquals(1.0, TruthPlant.draw(f, Random(1)).indoorDryUseShare)
        assertEquals(1.0, TruthPlant.draw(outdoor, Random(1)).indoorDryUseShare)
        assertTrue(TruthPlant.draw(p, Random(1)).indoorDryUseShare < 1.0)
    }
}
