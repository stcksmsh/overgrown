// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.ui

import com.kostavukicevic.plants.caredb.CareDb
import com.kostavukicevic.plants.caredb.toProfile
import com.kostavukicevic.plants.engine.AlertType
import com.kostavukicevic.plants.engine.Alerts
import com.kostavukicevic.plants.engine.Engine
import com.kostavukicevic.plants.engine.Place
import com.kostavukicevic.plants.engine.Plant
import com.kostavukicevic.plants.engine.Pot
import com.kostavukicevic.plants.engine.RainExposure
import com.kostavukicevic.plants.engine.WeatherDay
import kotlinx.datetime.LocalDate
import kotlinx.datetime.plus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** The compiled asset of the pinned overgrown-data ships the hardy perennial archetype and the Serbian names of the new rows. */
class HardyPerennialPinTest {

    private val db = CareDb.parse(File("build/generated/caredb/caredb.json").readText())
    private val id = "outdoor-hardy-herbaceous-perennial"

    @Test
    fun serbianSearchFindsTheNewRows() {
        val expected = mapOf(
            "Bamija" to "okra",
            "Vres" to "heather",
            "рододендрон" to "rhododendron",
            "Mačija trava" to "catnip",
        )
        val taxa = mapOf(
            "Bamija" to "Abelmoschus esculentus",
            "Vres" to "Calluna vulgaris",
            "рододендрон" to "Rhododendron",
            "Mačija trava" to "Nepeta cataria",
        )
        for ((query, what) in expected) {
            val hits = searchCare(db, query)
            assertTrue("$query ($what) should find ${taxa.getValue(query)}, found ${hits.map { it.detail }}", hits.any { it.detail == taxa.getValue(query) })
        }
    }

    @Test
    fun theArchetypeLoadsWithNoTemperatureLimitsAndOnlyThePeonyNameRow() {
        assertEquals(13, db.archetypes.size)
        val p = db.archetypes.getValue(id).defaults.toProfile()
        assertNull(p.minTempC)
        assertNull(db.archetypes.getValue(id).defaults.temperature?.rootKillTempC)
        assertEquals(listOf("Paeonia"), db.names.values.filter { it.archetype == id }.map { it.taxon.acceptedName })
        assertTrue(db.species.values.none { it.archetype == id })
    }

    @Test
    fun theEngineRunsOnItThroughAFreezingWinter() {
        val profile = db.archetypes.getValue(id).defaults.toProfile()
        val plant = Plant(
            profile,
            canopyWidthCm = 40.0,
            pot = Pot(substrateVolumeL = 10.0),
            place = Place.Outdoor(latitudeDeg = 45.0, rainExposure = RainExposure.OPEN),
        )
        var state = Engine.initial(plant)
        var date = LocalDate(2026, 11, 1)
        repeat(120) { i ->
            val tMin = if (i % 10 < 5) -12.0 else 1.0
            val day = WeatherDay(date, tMinC = tMin, tMaxC = tMin + 6, precipitationMm = if (i % 7 == 0) 3.0 else 0.0)
            val upcoming = List(5) { WeatherDay(date.plus(it, kotlinx.datetime.DateTimeUnit.DAY), tMinC = tMin, tMaxC = tMin + 6, precipitationMm = 0.0) }
            assertNotNull(Engine.recommend(plant, state, upcoming))
            state = Engine.advance(plant, state, day)
            date = date.plus(1, kotlinx.datetime.DateTimeUnit.DAY)
        }
        val hard = Alerts.forecastAlerts(plant, listOf(WeatherDay(LocalDate(2026, 12, 1), tMinC = -15.0, tMaxC = -8.0, precipitationMm = 0.0))).map { it.type }
        assertEquals(listOf(AlertType.ROOT_FREEZE_STRONG), hard)
        val mild = Alerts.forecastAlerts(plant, listOf(WeatherDay(LocalDate(2026, 12, 1), tMinC = 3.0, tMaxC = 9.0, precipitationMm = 0.0))).map { it.type }
        assertFalse(mild.any { it == AlertType.FROST || it == AlertType.COLD })
    }
}
