// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.data

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import com.kostavukicevic.plants.engine.Place
import com.kostavukicevic.plants.engine.WaterBalance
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
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlin.time.Instant

/** How warm an indoor spot is: what the engine is told, and how the pick survives storage and import. */
class WarmthTest {

    private val day0 = LocalDate(2026, 11, 20)
    private fun day(n: Int) = day0.plus(DatePeriod(days = n))

    private val balcony = PlaceEntity(id = 1, name = "Balcony", outdoor = true, latitude = 44.8167, longitude = 20.4589)
    private fun spot(warmth: Warmth) = PlaceEntity(id = 2, name = "Shelf", outdoor = false, latitude = 44.8167, longitude = 20.4589, warmth = warmth.name)

    private fun plant(placeId: Long) =
        PlantEntity(id = 1, name = "Plant", placeId = placeId, canopyWidthCm = 35.0, potVolumeL = 5.0, acquiredOn = day0.toString(), lightClass = "MEDIUM")

    private val watered = listOf(EventEntity(id = 1, plantId = 1, date = day0.toString(), type = "WATERED", ranOutOfBottom = true))

    private fun status(p: PlantEntity, places: List<PlaceEntity>, events: List<EventEntity> = watered) =
        Planner.status(p, places.first { it.id == p.placeId }, events, emptyList(), emptyList(), null, day(3), places)

    /** The plant's predicted use today, with one shared learned rate so only the place differs. */
    private fun dailyUse(s: PlantStatus, k: Double) = WaterBalance.dailyUseMl(s.engine, s.forecast.first(), k)

    private val expected = mapOf(Warmth.WARM to 21.0, Warmth.COOL_SPOT to 17.0, Warmth.COLD_ROOM to 14.0, Warmth.VERY_COLD to 10.0, Warmth.BY_HEATER to 25.0)

    @Test
    fun anIndoorPlantIsGivenItsSpotsTemperature() {
        for ((w, c) in expected) {
            assertEquals(c, (status(plant(2), listOf(spot(w))).engine.place as Place.Indoor).roomTempC, w.name)
        }
    }

    @Test
    fun aColdRoomPlantUsesLessThanInAWarmSpotAndOneByAHeaterMore() {
        val k = status(plant(2), listOf(spot(Warmth.WARM))).state.belief.k
        val use = Warmth.entries.associateWith { dailyUse(status(plant(2), listOf(spot(it))), k) }
        assertTrue(use.getValue(Warmth.VERY_COLD) < use.getValue(Warmth.COLD_ROOM), "$use")
        assertTrue(use.getValue(Warmth.COLD_ROOM) < use.getValue(Warmth.COOL_SPOT), "$use")
        assertTrue(use.getValue(Warmth.COOL_SPOT) < use.getValue(Warmth.WARM), "$use")
        assertTrue(use.getValue(Warmth.WARM) < use.getValue(Warmth.BY_HEATER), "$use")
    }

    @Test
    fun aPlantBroughtInsideTakesTheWarmthOfTheSpotItIsIn() {
        val inside = watered + EventEntity(id = 2, plantId = 1, date = day(1).toString(), type = "BROUGHT_IN", placeId = 2)
        for ((w, c) in expected) {
            val s = status(plant(1), listOf(balcony, spot(w)), inside)
            assertEquals("Shelf", s.inside?.name)
            assertEquals(c, (s.engine.place as Place.Indoor).roomTempC, w.name)
        }
        val k = status(plant(1), listOf(balcony, spot(Warmth.WARM)), inside).state.belief.k
        val cold = dailyUse(status(plant(1), listOf(balcony, spot(Warmth.COLD_ROOM)), inside), k)
        val warm = dailyUse(status(plant(1), listOf(balcony, spot(Warmth.WARM)), inside), k)
        assertTrue(cold < warm, "cold $cold, warm $warm")
    }

    @Test
    fun anOutdoorPlaceGivesTheEngineNoRoomTemperature() {
        // An outdoor place keeps whatever warmth it had as an indoor one; the engine must not see it.
        val outdoor = Warmth.entries.map { w -> status(plant(1), listOf(balcony.copy(warmth = w.name))).engine.place }
        assertIs<Place.Outdoor>(outdoor.first())
        assertEquals(1, outdoor.toSet().size)
    }

    @Test
    fun anUnknownStoredWarmthReadsAsWarm() {
        assertEquals(Warmth.WARM, Warmth.of("SAUNA"))
        assertEquals(Warmth.WARM, Warmth.of(null))
        assertEquals(21.0, (status(plant(2), listOf(spot(Warmth.WARM).copy(warmth = "SAUNA"))).engine.place as Place.Indoor).roomTempC)
    }

    // Import.

    private val dir = Files.createTempDirectory("warmth-test")
    private val dbs = ArrayList<GardenDb>()
    private val clock = Instant.parse("2026-11-23T08:00:00Z")

    @AfterTest fun close() { dbs.forEach { it.close() } }

    private fun garden(name: String): Garden {
        val db = Room.inMemoryDatabaseBuilder<GardenDb>()
            .setDriver(BundledSQLiteDriver())
            .setQueryCoroutineContext(Dispatchers.Default)
            .build().also { dbs += it }
        val settings = Settings(PreferenceDataStoreFactory.createWithPath { dir.resolve("$name.preferences_pb").toOkioPath() })
        val http = HttpTransport { _, _ -> HttpResponse(503, emptyMap(), "") }
        val om = OpenMeteo(http, InMemoryResponseStore(), { clock })
        val met = MetNorway(http, InMemoryResponseStore(), { clock }, "test", TimeZone.UTC)
        return Garden(db, settings, WeatherService(om, met, settings), om, { null }, { clock }, { TimeZone.UTC }, dir.resolve("$name-photos").toFile())
    }

    /** An export of one indoor spot, by a heater unless said otherwise. */
    private suspend fun export(name: String, warmth: Warmth = Warmth.BY_HEATER): String {
        val g = garden(name)
        g.savePlace(spot(warmth).copy(id = 0))
        return g.exportJson("0.1.0")
    }

    private suspend fun importedWarmth(name: String, json: String): String {
        garden(name).importJson(json)
        return dbs.last().dao().allPlaces().single().warmth
    }

    @Test
    fun anExportKeepsTheWarmth() = runTest {
        assertEquals("BY_HEATER", importedWarmth("keep-b", export("keep-a")))
    }

    @Test
    fun aVeryColdSpotIsStoredAndReloadedByName() = runTest {
        val g = garden("very-cold-a")
        g.savePlace(spot(Warmth.VERY_COLD).copy(id = 0))
        val stored = dbs.last().dao().allPlaces().single().warmth
        assertEquals("VERY_COLD", stored)
        assertEquals(Warmth.VERY_COLD, Warmth.of(stored))
        assertEquals("VERY_COLD", importedWarmth("very-cold-b", export("very-cold-c", Warmth.VERY_COLD)))
    }

    @Test
    fun anExportWithoutTheWarmthImportsAsWarm() = runTest {
        val json = export("old-a")
        val without = Regex(""",\s*"warmth": "BY_HEATER"""").replace(json, "")
        assertTrue(without.length < json.length)
        assertEquals("WARM", importedWarmth("old-b", without))
    }

    @Test
    fun anExportWithAnUnknownWarmthImportsAsWarm() = runTest {
        val json = export("unknown-a")
        val unknown = json.replace("\"BY_HEATER\"", "\"SAUNA\"")
        assertTrue(unknown != json)
        assertEquals("WARM", importedWarmth("unknown-b", unknown))
    }
}
