// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.data

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import com.kostavukicevic.plants.caredb.Archetype
import com.kostavukicevic.plants.caredb.CareDb
import com.kostavukicevic.plants.caredb.CareGroups
import com.kostavukicevic.plants.caredb.Light
import com.kostavukicevic.plants.caredb.Species
import com.kostavukicevic.plants.caredb.Taxon
import com.kostavukicevic.plants.caredb.Temperature
import com.kostavukicevic.plants.caredb.Toxicity
import com.kostavukicevic.plants.weather.HttpResponse
import com.kostavukicevic.plants.weather.HttpTransport
import com.kostavukicevic.plants.weather.InMemoryResponseStore
import com.kostavukicevic.plants.weather.MetNorway
import com.kostavukicevic.plants.weather.OpenMeteo
import com.kostavukicevic.plants.weather.WeatherService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.plus
import okio.Path.Companion.toOkioPath
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.time.Instant

/** The care values and forecast minimum the "What it needs" block reads (D88). */
class PlantNeedsTest {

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

    private val dir = Files.createTempDirectory("plant-needs-test")
    private val dbs = ArrayList<GardenDb>()
    private val today = LocalDate(2026, 11, 30)

    @AfterTest fun close() { dbs.forEach { it.close() } }

    /** A garden on an in-memory database at [today], with no network: the wizard reads the stored forecast only. */
    private fun garden(name: String): Garden {
        val db = Room.inMemoryDatabaseBuilder<GardenDb>()
            .setDriver(BundledSQLiteDriver())
            .setQueryCoroutineContext(Dispatchers.Default)
            .build().also { dbs += it }
        val clock = Instant.parse("${today}T08:00:00Z")
        val http = HttpTransport { _, _ -> HttpResponse(503, emptyMap(), "") }
        val settings = Settings(PreferenceDataStoreFactory.createWithPath { dir.resolve("$name.preferences_pb").toOkioPath() })
        val om = OpenMeteo(http, InMemoryResponseStore(), { clock })
        val met = MetNorway(http, InMemoryResponseStore(), { clock }, "test", TimeZone.UTC)
        return Garden(db, settings, WeatherService(om, met, settings), om, { null }, { clock }, { TimeZone.UTC }, dir.resolve("$name-photos").toFile())
    }

    private fun day(place: Long, n: Int, tMin: Double) =
        WeatherDayEntity(place, today.plus(DatePeriod(days = n)).toString(), tMin, tMin + 8, 0.0, provider = "OPEN_METEO", fetchedAtEpochMs = 0)

    @Test
    fun theForecastMinimumIsTheLowestFetchedNightFromTodayAtThatPlace() = runTest {
        val g = garden("min")
        val balcony = g.savePlace(PlaceEntity(name = "Balcony", outdoor = true, latitude = 44.8, longitude = 20.5))
        // Yesterday was colder, but it is not a coming night.
        dbs.last().dao().upsertWeather(listOf(day(balcony, -1, -8.0), day(balcony, 0, 6.0), day(balcony, 1, 3.5), day(balcony, 2, 7.0)))
        assertEquals(3.5, g.forecast(balcony).minOfOrNull { it.tMinC })
        assertNull(g.forecast(balcony + 1).minOfOrNull { it.tMinC })
    }

    @Test
    fun aPlaceWithoutAFetchedForecastHasNoMinimum() = runTest {
        val g = garden("none")
        val dao = dbs.last().dao()
        // With no stored weather the days are filled from climatology, which is not a forecast.
        val balcony = g.savePlace(PlaceEntity(name = "Balcony", outdoor = true, latitude = 44.8, longitude = 20.5))
        dao.upsertClimatology((1..12).map { ClimatologyEntity(balcony, it, 2.0, 10.0, 0.0) })
        assertNull(g.forecast(balcony).minOfOrNull { it.tMinC })
        // Indoors there is no forecast.
        val indoor = g.savePlace(PlaceEntity(name = "Hall", outdoor = false, latitude = 44.8, longitude = 20.5))
        dao.upsertWeather(listOf(day(indoor, 0, 2.0)))
        assertNull(g.forecast(indoor).minOfOrNull { it.tMinC })
    }
}
