// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.data

import com.kostavukicevic.plants.caredb.Archetype
import com.kostavukicevic.plants.caredb.CareDb
import com.kostavukicevic.plants.caredb.CareGroups
import com.kostavukicevic.plants.caredb.Temperature
import com.kostavukicevic.plants.engine.Solar
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The cold-glass line (D150): a tender plant in a cool spot by a window, in the long-night half of the year there. */
class ColdGlassTest {

    private val december = LocalDate(2026, 12, 15)
    private val june = LocalDate(2026, 6, 15)

    private val belgrade = 44.8
    private val sydney = -33.87

    private fun db(minTempC: Double?) = CareDb(
        schemaVersion = CareDb.SUPPORTED_SCHEMA, dataVersion = 1, sourceCommit = "test",
        archetypes = mapOf("test" to Archetype("Test", CareGroups(temperature = Temperature(minTempC = minTempC)))),
    )

    private fun spot(latitude: Double, warmth: Warmth) =
        PlaceEntity(id = 2, name = "Sill", outdoor = false, latitude = latitude, longitude = 20.5, warmth = warmth.name)

    private fun balcony(latitude: Double) = PlaceEntity(id = 1, name = "Balcony", outdoor = true, latitude = latitude, longitude = 20.5)

    private fun plant(placeId: Long, acquiredOn: LocalDate) =
        PlantEntity(id = 1, name = "Plant", placeId = placeId, archetypeId = "test", canopyWidthCm = 30.0, potVolumeL = 3.0, acquiredOn = acquiredOn.toString())

    private fun coldGlass(
        place: PlaceEntity,
        today: LocalDate,
        minTempC: Double? = 12.0,
        places: List<PlaceEntity> = listOf(place),
        events: List<EventEntity> = emptyList(),
    ): Boolean = Planner.status(plant(place.id, today), place, events, emptyList(), emptyList(), db(minTempC), today, places).coldGlass

    @Test
    fun aCoolSpotInTheNorthShowsItInDecemberNotJune() {
        assertTrue(coldGlass(spot(belgrade, Warmth.COOL_SPOT), december))
        assertFalse(coldGlass(spot(belgrade, Warmth.COOL_SPOT), june))
    }

    @Test
    fun aCoolSpotInSydneyShowsItInJuneNotDecember() {
        assertTrue(coldGlass(spot(sydney, Warmth.COOL_SPOT), june))
        assertTrue(coldGlass(spot(sydney, Warmth.COOL_SPOT), LocalDate(2026, 8, 15)))
        assertFalse(coldGlass(spot(sydney, Warmth.COOL_SPOT), december))
    }

    @Test
    fun anyOtherWarmthShowsNothing() {
        for (w in Warmth.entries - Warmth.COOL_SPOT) assertFalse(coldGlass(spot(belgrade, w), december), w.name)
    }

    @Test
    fun anUnknownOrLowMinimumShowsNothing() {
        assertFalse(coldGlass(spot(belgrade, Warmth.COOL_SPOT), december, minTempC = null))
        assertFalse(coldGlass(spot(belgrade, Warmth.COOL_SPOT), december, minTempC = 9.9))
        assertTrue(coldGlass(spot(belgrade, Warmth.COOL_SPOT), december, minTempC = 10.0))
    }

    @Test
    fun anOutdoorPlantShowsItOnlyWhileInsideInACoolSpot() {
        val outside = balcony(belgrade)
        val sill = spot(belgrade, Warmth.COOL_SPOT)
        val places = listOf(outside, sill)
        assertFalse(coldGlass(outside, december, places = places))
        val broughtIn = EventEntity(id = 1, plantId = 1, date = december.toString(), type = "BROUGHT_IN", placeId = sill.id)
        assertTrue(coldGlass(outside, december, places = places, events = listOf(broughtIn)))
        val takenOut = EventEntity(id = 2, plantId = 1, date = december.toString(), type = "TAKEN_OUT")
        assertFalse(coldGlass(outside, december, places = places, events = listOf(broughtIn, takenOut)))
    }

    @Test
    fun longNightsFollowTheLatitudeNotTheMonth() {
        // Day 1, 172 (21 June) and 355 (21 December).
        assertTrue(Solar.longNights(belgrade, 355))
        assertTrue(Solar.longNights(belgrade, 1))
        assertFalse(Solar.longNights(belgrade, 172))
        assertTrue(Solar.longNights(sydney, 172))
        assertFalse(Solar.longNights(sydney, 355))
        assertFalse(Solar.longNights(0.0, 355))
    }
}
