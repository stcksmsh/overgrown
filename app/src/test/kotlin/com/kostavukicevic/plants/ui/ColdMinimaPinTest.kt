// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.ui

import com.kostavukicevic.plants.caredb.CareDb
import com.kostavukicevic.plants.caredb.toProfile
import com.kostavukicevic.plants.engine.Alerts
import com.kostavukicevic.plants.engine.AlertType
import com.kostavukicevic.plants.engine.Plant
import com.kostavukicevic.plants.engine.Place
import com.kostavukicevic.plants.engine.Pot
import com.kostavukicevic.plants.engine.RainExposure
import com.kostavukicevic.plants.engine.WeatherDay
import kotlinx.datetime.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

/** The compiled asset of the pinned overgrown-data carries the cold minima that let COLD alerts fire. */
class ColdMinimaPinTest {

    private val db = CareDb.parse(File("build/generated/caredb/caredb.json").readText())

    private fun archetypeMin(id: String) = db.archetypes.getValue(id).defaults.toProfile().minTempC

    @Test
    fun threeArchetypesShipAColdMinimum() {
        assertEquals(12.8, archetypeMin("outdoor-annual-bedding"))
        assertEquals(16.2, archetypeMin("indoor-moisture-loving"))
        assertEquals(10.0, archetypeMin("outdoor-tender-evergreen"))
    }

    @Test
    fun lemonShipsTenDegrees() {
        assertEquals(10.0, db.species("citrus-limon")!!.temperature?.minTempC)
    }

    @Test
    fun rosemaryAndLeafyHerbGetColdAlertsBelowTheirNewMinima() {
        assertEquals(-3.8, archetypeMin("outdoor-mediterranean-shrub"))
        assertEquals(-1.1, archetypeMin("outdoor-leafy-herb"))
        assertEquals(listOf(AlertType.COLD), cold("outdoor-mediterranean-shrub", -4.0))
        assertEquals(emptyList<AlertType>(), cold("outdoor-mediterranean-shrub", -3.0))
        assertEquals(listOf(AlertType.COLD), cold("outdoor-leafy-herb", -1.5))
        assertEquals(emptyList<AlertType>(), cold("outdoor-leafy-herb", -0.5))
    }

    @Test
    fun hydrangeaGroupStillHasNoColdMinimum() {
        assertEquals(null, archetypeMin("outdoor-hardy-flowering-shrub"))
    }

    private fun cold(archetype: String, tMinC: Double): List<AlertType> {
        val plant = Plant(
            db.archetypes.getValue(archetype).defaults.toProfile(),
            canopyWidthCm = 40.0,
            pot = Pot(substrateVolumeL = 20.0),
            place = Place.Outdoor(latitudeDeg = 45.0, rainExposure = RainExposure.OPEN),
        )
        val day = WeatherDay(LocalDate(2026, 12, 1), tMinC = tMinC, tMaxC = tMinC + 5, precipitationMm = 0.0)
        return Alerts.forecastAlerts(plant, listOf(day)).map { it.type }
    }
}
