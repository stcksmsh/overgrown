// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.sim

import com.kostavukicevic.plants.engine.CareProfile
import com.kostavukicevic.plants.engine.LightClass
import com.kostavukicevic.plants.engine.Place
import com.kostavukicevic.plants.engine.Plant
import com.kostavukicevic.plants.engine.Pot
import com.kostavukicevic.plants.engine.PotMaterial
import com.kostavukicevic.plants.engine.WaterStrategy
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertTrue

class PorousTruthTest {
    @Test
    fun aPorousPotDrawsTheTerracottaMaterialFactor() {
        val plant = Plant(CareProfile(WaterStrategy.DRY_TOP_PART), canopyWidthCm = 30.0, pot = Pot(2.0, material = PotMaterial.POROUS), place = Place.Indoor(44.8, LightClass.MEDIUM))
        repeat(200) {
            val factor = TruthPlant.draw(plant, Random(it)).materialFactor
            assertTrue(factor in 1.05..1.45, "materialFactor $factor")
        }
    }
}
