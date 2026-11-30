// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.data

import com.kostavukicevic.plants.caredb.Archetype
import com.kostavukicevic.plants.caredb.CareDb
import com.kostavukicevic.plants.caredb.CareGroups
import com.kostavukicevic.plants.caredb.Light
import com.kostavukicevic.plants.caredb.Species
import com.kostavukicevic.plants.caredb.Taxon
import com.kostavukicevic.plants.caredb.Temperature
import com.kostavukicevic.plants.caredb.Toxicity
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.plus
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** The care values and forecast minimum the "What it needs" block reads (D88). */
class PlantNeedsTest {

    private val today = LocalDate(2026, 11, 30)

    /** Made-up values: a species with an indoor block, and an archetype. */
    private val db = CareDb(
        schemaVersion = CareDb.SUPPORTED_SCHEMA, dataVersion = 1, sourceCommit = "test",
        archetypes = mapOf("test-group" to Archetype("Test group", CareGroups(light = Light("medium"), temperature = Temperature(minTempC = 5.0)))),
        species = mapOf(
            "testus" to Species(
                archetype = "test-group",
                taxon = Taxon(acceptedName = "Testus", rank = "species"),
                light = Light("high"),
                temperature = Temperature(minTempC = 12.0),
                indoor = CareGroups(light = Light("direct"), temperature = Temperature(minTempC = 12.0)),
                toxicity = Toxicity(),
            ),
        ),
    )

    @Test
    fun aSpeciesGivesItsValuesForTheContextAndElseTheArchetypeDoes() {
        assertEquals("direct", Planner.careGroups("testus", "test-group", outdoor = false, db = db)?.light?.lightClass)
        assertEquals("high", Planner.careGroups("testus", "test-group", outdoor = true, db = db)?.light?.lightClass)
        assertEquals("medium", Planner.careGroups(null, "test-group", outdoor = true, db = db)?.light?.lightClass)
        // A species this asset lacks falls back to its archetype, as the profile does.
        assertEquals(5.0, Planner.careGroups("gone", "test-group", outdoor = false, db = db)?.temperature?.minTempC)
        assertNull(Planner.careGroups(null, null, outdoor = false, db = db))
        assertNull(Planner.careGroups(null, "unknown-group", outdoor = false, db = db))
        assertNull(Planner.careGroups("testus", "test-group", outdoor = false, db = null))
    }

    private val balcony = PlaceEntity(id = 1, name = "Balcony", outdoor = true, latitude = 44.8, longitude = 20.5)
    private val plant = PlantEntity(id = 1, name = "Rosemary", placeId = 1, canopyWidthCm = 20.0, potVolumeL = 2.0, acquiredOn = today.toString())

    private fun night(n: Int, tMin: Double) =
        WeatherDayEntity(1, today.plus(DatePeriod(days = n)).toString(), tMin, tMin + 8, 0.0, provider = "OPEN_METEO", fetchedAtEpochMs = 0)

    private fun status(place: PlaceEntity, weather: List<WeatherDayEntity>) =
        Planner.status(plant.copy(placeId = place.id), place, emptyList(), weather, emptyList(), null, today)

    @Test
    fun theForecastMinimumIsTheLowestFetchedNightFromTodayAtThatPlace() {
        // Yesterday was colder, but it is not a coming night.
        val s = status(balcony, listOf(night(-1, -8.0), night(0, 6.0), night(1, 3.5), night(2, 7.0)))
        assertEquals(3.5, Planner.forecastMinC(listOf(s), 1))
        assertNull(Planner.forecastMinC(listOf(s), 2))
    }

    @Test
    fun aPlaceWithoutAFetchedForecastHasNoMinimum() {
        // With no stored weather the days are filled from climatology, which is not a forecast.
        assertNull(Planner.forecastMinC(listOf(status(balcony, emptyList())), 1))
        // Indoors there is no forecast.
        val indoor = balcony.copy(outdoor = false)
        assertNull(Planner.forecastMinC(listOf(status(indoor, listOf(night(0, 2.0)))), 1))
    }
}
