// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.data

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import com.kostavukicevic.plants.caredb.Archetype
import com.kostavukicevic.plants.caredb.CareDb
import com.kostavukicevic.plants.caredb.CareGroups
import com.kostavukicevic.plants.caredb.Season
import com.kostavukicevic.plants.caredb.Species
import com.kostavukicevic.plants.caredb.Taxon
import com.kostavukicevic.plants.caredb.Toxicity
import com.kostavukicevic.plants.caredb.Water
import com.kostavukicevic.plants.engine.Action
import com.kostavukicevic.plants.engine.LightClass
import com.kostavukicevic.plants.engine.Place
import com.kostavukicevic.plants.engine.WaterStrategy
import com.kostavukicevic.plants.weather.HttpResponse
import com.kostavukicevic.plants.weather.HttpTransport
import com.kostavukicevic.plants.weather.InMemoryResponseStore
import com.kostavukicevic.plants.weather.MetNorway
import com.kostavukicevic.plants.weather.OpenMeteo
import com.kostavukicevic.plants.weather.WeatherService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.plus
import okio.Path.Companion.toOkioPath
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Instant

class GardenTest {

    private val dir = Files.createTempDirectory("garden-test")
    private val dbs = ArrayList<GardenDb>()
    private var clock = Instant.parse("2026-11-23T08:00:00Z")
    private val today = LocalDate(2026, 11, 23)

    @AfterTest fun close() { dbs.forEach { it.close() } }

    private fun photoDir(name: String): File = dir.resolve("$name-photos").toFile()

    private val noNetwork = HttpTransport { _, _ -> HttpResponse(503, emptyMap(), "") }

    private fun garden(name: String, careDb: CareDb? = null, http: HttpTransport = noNetwork): Garden {
        val db = Room.inMemoryDatabaseBuilder<GardenDb>()
            .setDriver(BundledSQLiteDriver())
            .setQueryCoroutineContext(Dispatchers.Default)
            .build().also { dbs += it }
        val settings = Settings(PreferenceDataStoreFactory.createWithPath { dir.resolve("$name.preferences_pb").toOkioPath() })
        val om = OpenMeteo(http, InMemoryResponseStore(), { clock })
        val met = MetNorway(http, InMemoryResponseStore(), { clock }, "test", TimeZone.UTC)
        return Garden(db, settings, WeatherService(om, met, settings), om, { careDb }, { clock }, { TimeZone.UTC }, photoDir(name))
    }

    private suspend fun Garden.seed(): Long {
        val placeId = savePlace(PlaceEntity(name = "Balcony", outdoor = true, latitude = 44.8167, longitude = 20.4589, rainExposure = "PARTIAL"))
        val plantId = savePlant(
            PlantEntity(
                name = "Cypress", placeId = placeId, archetypeId = "hardy-potted-conifer", canopyWidthCm = 35.0,
                potVolumeL = 3.0, potMaterial = "PLASTIC", inNurseryPot = true, acquiredOn = today.plus(DatePeriod(days = -10)).toString(),
            ),
        )
        return plantId
    }

    @Test
    fun exportAndImportRoundTrip() = runTest {
        val a = garden("a")
        val plantId = a.seed()
        a.watered(plantId, ranOutOfBottom = true)
        a.checkIn(plantId, "OK")
        a.logMass(plantId, 2310.5, note = "after watering, drained an hour")
        val exported = a.exportJson("0.1.0")

        val b = garden("b")
        b.importJson(exported)
        assertEquals(exported, b.exportJson("0.1.0"))
        assertEquals("Cypress", b.plant(plantId)?.name)
    }

    private fun indoor(dryAir: Boolean = false) =
        PlaceEntity(id = 1, name = "Living room", outdoor = false, latitude = 44.8167, longitude = 20.4589, dryAir = dryAir)

    private val fern = PlantEntity(
        id = 1, name = "Fern", placeId = 1, canopyWidthCm = 30.0, potVolumeL = 10.0, lightClass = "MEDIUM",
        acquiredOn = today.plus(DatePeriod(days = -3)).toString(),
    )

    private fun depletion(place: PlaceEntity, light: String = "MEDIUM") =
        Planner.status(fern.copy(lightClass = light), place, emptyList(), emptyList(), emptyList(), null, today).state.depletion

    @Test
    fun aQuickDryLeadsToTheSameActionAsDry() {
        fun after(answer: String) = Planner.status(
            fern, indoor(),
            listOf(EventEntity(id = 1, plantId = 1, date = today.plus(DatePeriod(days = -1)).toString(), type = "CHECK_IN", moisture = answer)),
            emptyList(), emptyList(), null, today,
        ).today
        val dry = after("DRY")
        assertTrue(dry is Action.WaterNow || dry is Action.CheckSoil, "after Dry: $dry")
        assertEquals(dry::class, after("DRY_OR_BONE_DRY")::class)
        assertEquals(Action.None::class, after("OK")::class)
    }

    @Test
    fun indoorUseFollowsLightAndDryAirWithoutWeather() {
        val s = Planner.status(fern, indoor(), emptyList(), emptyList(), emptyList(), null, today)
        assertIs<Place.Indoor>(s.engine.place)
        // Without weather an outdoor plant would not advance at all; indoors it uses water every day.
        assertTrue(s.state.depletion > 0.0, "depletion ${s.state.depletion}")
        assertEquals(0.0, depletion(indoor().copy(outdoor = true)))

        val low = depletion(indoor(), "LOW")
        val high = depletion(indoor(), "HIGH")
        assertTrue(high > low && high < 1.0, "low $low, high $high")
        assertTrue(depletion(indoor(dryAir = true)) > depletion(indoor()))
    }

    @Test
    fun anIndoorPlaceUsesTheSpeciesIndoorCare() {
        // Test fixture, not care data: only the per-context blocks differ.
        val db = CareDb(
            schemaVersion = CareDb.SUPPORTED_SCHEMA, dataVersion = 1, sourceCommit = "test",
            species = mapOf(
                "test-species" to Species(
                    archetype = "test", taxon = Taxon(acceptedName = "Testus testus", rank = "species"),
                    outdoorContainer = CareGroups(water = Water(waterStrategy = "evenly_moist")),
                    indoor = CareGroups(water = Water(waterStrategy = "dry_out_fully")),
                    toxicity = Toxicity(),
                ),
            ),
        )
        val plant = fern.copy(speciesSlug = "test-species")
        val inside = Planner.status(plant, indoor(), emptyList(), emptyList(), emptyList(), db, today)
        assertEquals(CareSource.SPECIES, inside.careSource)
        assertEquals(WaterStrategy.DRY_OUT_FULLY, inside.engine.profile.waterStrategy)
        val outside = Planner.status(plant, indoor().copy(outdoor = true), emptyList(), emptyList(), emptyList(), db, today)
        assertEquals(WaterStrategy.EVENLY_MOIST, outside.engine.profile.waterStrategy)
    }

    @Test
    fun exportAndImportKeepAnIndoorPlaceAndItsPlantsLight() = runTest {
        val a = garden("indoor-a")
        val placeId = a.savePlace(indoor(dryAir = true).copy(id = 0))
        val plantId = a.savePlant(fern.copy(id = 0, placeId = placeId, lightClass = "HIGH", lux = 6200.0))
        val b = garden("indoor-b")
        b.importJson(a.exportJson("x"))
        val p = b.place(placeId)!!
        assertEquals(false, p.outdoor)
        assertEquals(true, p.dryAir)
        val plant = b.plant(plantId)!!
        assertEquals("HIGH", plant.lightClass)
        assertEquals(6200.0, plant.lux)
    }

    @Test
    fun exportAndImportKeepTheWindowAndTheDayTheLightWasSet() = runTest {
        val a = garden("window-a")
        val placeId = a.savePlace(indoor().copy(id = 0))
        val plantId = a.savePlant(fern.copy(id = 0, placeId = placeId, windowFacing = "SOUTH"))
        clock = Instant.parse("2027-02-01T08:00:00Z")
        val b = garden("window-b")
        b.importJson(a.exportJson("x"))
        val plant = b.plant(plantId)!!
        assertEquals("SOUTH", plant.windowFacing)
        assertEquals(today.toString(), plant.lightSetOn)
    }

    @Test
    fun anExportBeforeVersionFiveSetsEveryLightOnTheImportDay() = runTest {
        // Like the database migration (D141): on the import day each plant's light is the day-length one it had before.
        val old = """{"format":"overgrown-export","version":4,"appVersion":"x","exportedAt":"x",
            "places":[{"id":1,"name":"Room","outdoor":false,"latitude":44.8,"longitude":20.5}],
            "plants":[{"id":1,"name":"Fern","placeId":1,"canopyWidthCm":30.0,"potVolumeL":10.0,"acquiredOn":"2026-01-01","lightClass":"HIGH"}],
            "events":[],"weather":[],"calibration":[]}"""
        val g = garden("v4-import")
        g.importJson(old)
        val plant = g.plant(1)!!
        assertEquals(today.toString(), plant.lightSetOn)
        assertNull(plant.windowFacing)
    }

    @Test
    fun anImportRefusesABadWindowDirection() = runTest {
        val bad = """{"format":"overgrown-export","version":5,"appVersion":"x","exportedAt":"x",
            "places":[{"id":1,"name":"Room","outdoor":false,"latitude":44.8,"longitude":20.5}],
            "plants":[{"id":1,"name":"Fern","placeId":1,"canopyWidthCm":30.0,"potVolumeL":10.0,"acquiredOn":"2026-11-01","windowFacing":"UP"}],
            "events":[],"weather":[],"calibration":[]}"""
        assertIs<IllegalArgumentException>(runCatching { garden("bad-window").importJson(bad) }.exceptionOrNull())
        assertIs<IllegalArgumentException>(runCatching { garden("bad-set-day").importJson(bad.replace("\"windowFacing\":\"UP\"", "\"lightSetOn\":\"soon\"")) }.exceptionOrNull())
    }

    @Test
    fun theLightCountsAsSetWhenItIsGivenChangedOrConfirmed() = runTest {
        val g = garden("light-set")
        val placeId = g.savePlace(indoor().copy(id = 0))
        val id = g.savePlant(fern.copy(id = 0, placeId = placeId))
        assertEquals(today.toString(), g.plant(id)!!.lightSetOn)
        clock = Instant.parse("2027-01-10T08:00:00Z")
        g.savePlant(g.plant(id)!!.copy(name = "Fern 2"))
        assertEquals(today.toString(), g.plant(id)!!.lightSetOn, "an edit that leaves the light keeps its day")
        g.savePlant(g.plant(id)!!.copy(windowFacing = "NORTH"))
        assertEquals("2027-01-10", g.plant(id)!!.lightSetOn)
        clock = Instant.parse("2027-03-05T08:00:00Z")
        g.savePlant(g.plant(id)!!.copy(lightClass = "HIGH"))
        assertEquals("2027-03-05", g.plant(id)!!.lightSetOn)
        clock = Instant.parse("2027-04-01T08:00:00Z")
        g.savePlant(g.plant(id)!!, confirmedLight = true)
        assertEquals("2027-04-01", g.plant(id)!!.lightSetOn)
    }

    @Test
    fun aVersionTwoExportGivesEachPlantItsPlacesLight() = runTest {
        // Before export version 3 the light was on the place and plants had no light fields.
        val old = """{"format":"overgrown-export","version":2,"appVersion":"x","exportedAt":"x",
            "places":[{"id":1,"name":"Room","outdoor":false,"latitude":44.8,"longitude":20.5,"lightClass":"HIGH","lux":6200.0},
                      {"id":2,"name":"Hall","outdoor":false,"latitude":44.8,"longitude":20.5}],
            "plants":[{"id":1,"name":"Fern","placeId":1,"canopyWidthCm":30.0,"potVolumeL":10.0,"acquiredOn":"2026-11-01"},
                      {"id":2,"name":"Ivy","placeId":1,"canopyWidthCm":20.0,"potVolumeL":2.0,"acquiredOn":"2026-11-01"},
                      {"id":3,"name":"Palm","placeId":2,"canopyWidthCm":40.0,"potVolumeL":8.0,"acquiredOn":"2026-11-01"}],
            "events":[],"weather":[],"calibration":[]}"""
        val g = garden("v2-import")
        repeat(2) {
            g.importJson(old)
            assertEquals(listOf("HIGH" to 6200.0, "HIGH" to 6200.0, null to null), (1L..3L).map { g.plant(it)!!.let { p -> p.lightClass to p.lux } })
        }
    }

    @Test
    fun anImportRefusesABadPlantLightClass() = runTest {
        val bad = """{"format":"overgrown-export","version":3,"appVersion":"x","exportedAt":"x",
            "places":[{"id":1,"name":"Room","outdoor":false,"latitude":44.8,"longitude":20.5}],
            "plants":[{"id":1,"name":"Fern","placeId":1,"canopyWidthCm":30.0,"potVolumeL":10.0,"acquiredOn":"2026-11-01","lightClass":"BRIGHT"}],
            "events":[],"weather":[],"calibration":[]}"""
        assertIs<IllegalArgumentException>(runCatching { garden("bad-light").importJson(bad) }.exceptionOrNull())
    }

    @Test
    fun anImportRefusesANegativePlantLux() = runTest {
        val bad = """{"format":"overgrown-export","version":3,"appVersion":"x","exportedAt":"x",
            "places":[{"id":1,"name":"Room","outdoor":false,"latitude":44.8,"longitude":20.5}],
            "plants":[{"id":1,"name":"Fern","placeId":1,"canopyWidthCm":30.0,"potVolumeL":10.0,"acquiredOn":"2026-11-01","lightClass":"HIGH","lux":-5.0}],
            "events":[],"weather":[],"calibration":[]}"""
        val error = runCatching { garden("bad-lux").importJson(bad) }.exceptionOrNull()
        assertIs<IllegalArgumentException>(error)
        assertEquals("bad lux for plant 1", error.message)
    }

    @Test
    fun anImportStillRefusesABadPlaceLightClass() = runTest {
        val bad = """{"format":"overgrown-export","version":3,"appVersion":"x","exportedAt":"x",
            "places":[{"id":1,"name":"Room","outdoor":false,"latitude":44.8,"longitude":20.5,"lightClass":"BRIGHT"}],
            "plants":[{"id":1,"name":"Fern","placeId":1,"canopyWidthCm":30.0,"potVolumeL":10.0,"acquiredOn":"2026-11-01","lightClass":"HIGH"}],
            "events":[],"weather":[],"calibration":[]}"""
        val error = runCatching { garden("bad-place-light").importJson(bad) }.exceptionOrNull()
        assertIs<IllegalArgumentException>(error)
        assertEquals("bad light class for place 1", error.message)
    }

    @Test
    fun twoPlantsInOnePlaceFollowTheirOwnLight() {
        val place = indoor()
        fun plan(light: String) = Planner.status(fern.copy(lightClass = light), place, emptyList(), emptyList(), emptyList(), null, today)
        val dark = plan("LOW")
        val sunny = plan("DIRECT")
        assertEquals(LightClass.LOW, (dark.engine.place as Place.Indoor).lightClass)
        assertEquals(LightClass.DIRECT, (sunny.engine.place as Place.Indoor).lightClass)
        assertTrue(sunny.state.depletion > dark.state.depletion, "dark ${dark.state.depletion}, sunny ${sunny.state.depletion}")
        // The place's own old light is not read.
        assertEquals(dark.state.depletion, Planner.status(fern.copy(lightClass = "LOW"), place.copy(lightClass = "DIRECT", lux = 50000.0), emptyList(), emptyList(), emptyList(), null, today).state.depletion)
    }

    @Test
    fun indoorOnlyGardenFetchesNoWeather() = runTest {
        var requests = 0
        val counting = HttpTransport { _, _ -> requests++; HttpResponse(503, emptyMap(), "") }
        val g = garden("indoor-only", http = counting)
        g.savePlace(indoor().copy(id = 0))
        assertTrue(g.refreshWeather(foreground = false).isEmpty())
        assertTrue(g.refreshWeather(foreground = true).isEmpty())
        assertEquals(0, requests)

        // The same garden with an outdoor place does ask, so the count above means something.
        g.savePlace(PlaceEntity(name = "Balcony", outdoor = true, latitude = 44.8167, longitude = 20.4589))
        g.refreshWeather(foreground = true)
        assertTrue(requests > 0)
    }

    @Test
    fun importRefusesSomethingElse() = runTest {
        val e = runCatching { garden("c").importJson("""{"format":"other","version":1,"appVersion":"x","exportedAt":"x","places":[],"plants":[],"events":[],"weather":[],"calibration":[]}""") }
        assertIs<IllegalArgumentException>(e.exceptionOrNull())
    }

    @Test
    fun theEngineReplaysStoredWeatherAndEvents() = runTest {
        val g = garden("d")
        val plantId = g.seed()
        // No weather stored: nothing to recommend, nothing invented.
        assertEquals(Action.None, g.status(plantId)!!.today)

        // A warm dry fortnight of stored days and forecast.
        val placeId = g.plant(plantId)!!.placeId
        val dao = dbs.last().dao()
        val days = (-10..9).map { offset ->
            WeatherDayEntity(placeId, today.plus(DatePeriod(days = offset)).toString(), 14.0, 28.0, 0.0, 2.0, 50.0, 4.5, "OPEN_METEO", clock.toEpochMilliseconds())
        }
        dao.upsertWeather(days)
        val dry = g.status(plantId)!!
        assertTrue(dry.state.depletion > 0.5, "depletion ${dry.state.depletion}")
        assertTrue(dry.today is Action.CheckSoil || dry.today is Action.WaterNow || dry.today == Action.RepotOrWaterDaily, "${dry.today}")

        g.watered(plantId, ranOutOfBottom = true)
        assertEquals(0.0, g.status(plantId)!!.state.depletion)
    }

    @Test
    fun eachPlaceCreditsItsOwnProviders() = runTest {
        val g = garden("credit")
        val a = g.savePlace(PlaceEntity(name = "A", outdoor = true, latitude = 44.8, longitude = 20.5))
        val b = g.savePlace(PlaceEntity(name = "B", outdoor = true, latitude = 59.9, longitude = 10.7))
        fun day(place: Long, offset: Int, provider: String, at: Long) =
            WeatherDayEntity(place, today.plus(DatePeriod(days = offset)).toString(), 4.0, 11.0, 0.0, provider = provider, fetchedAtEpochMs = at)
        val dao = dbs.last().dao()
        dao.upsertWeather(listOf(day(a, 0, "OPEN_METEO", 1_000)))
        // B fell back to MET Norway later: the newest row anywhere is not A's provider.
        dao.upsertWeather(listOf(day(b, 0, "MET_NORWAY", 2_000)))

        assertEquals(listOf("OPEN_METEO"), g.providers(listOf(a)))
        assertEquals(listOf("MET_NORWAY", "OPEN_METEO"), g.providers(listOf(a, b)))
        // A place whose range fell back part way has days from both.
        dao.upsertWeather(listOf(day(a, 1, "MET_NORWAY", 3_000)))
        assertEquals(listOf("MET_NORWAY", "OPEN_METEO"), g.providers(listOf(a)))
        assertEquals(emptyList(), g.providers(listOf(g.savePlace(PlaceEntity(name = "C", outdoor = true, latitude = 0.0, longitude = 0.0)))))
    }

    @Test
    fun snoozeHidesTodaysPrompt() = runTest {
        val g = garden("e")
        val plantId = g.seed()
        val placeId = g.plant(plantId)!!.placeId
        dbs.last().dao().upsertWeather((-10..9).map { offset ->
            WeatherDayEntity(placeId, today.plus(DatePeriod(days = offset)).toString(), 14.0, 28.0, 0.0, 2.0, 50.0, 4.5, "OPEN_METEO", 0)
        })
        g.snooze(plantId)
        val s = g.status(plantId)!!
        assertEquals(Action.None, s.today)
        assertEquals(today.plus(DatePeriod(days = 1)), s.snoozedUntil)
        assertEquals(today.plus(DatePeriod(days = 1)), s.nextPrompt?.first)

        // The next day the prompt is back: a snooze lasts one day.
        clock += kotlin.time.Duration.parse("24h")
        val next = g.status(plantId)!!
        assertNull(next.snoozedUntil)
        assertTrue(next.today != Action.None)
    }

    @Test
    fun wateringEndsASnooze() = runTest {
        val g = garden("w")
        val plantId = g.seed()
        g.snooze(plantId)
        g.watered(plantId, ranOutOfBottom = true)
        assertNull(g.status(plantId)!!.snoozedUntil)
    }

    @Test
    fun aSoilAnswerEndsASnooze() = runTest {
        val g = garden("snooze-answer")
        val plantId = g.seed()
        g.snooze(plantId)
        assertNotNull(g.status(plantId)!!.snoozedUntil)
        g.checkIn(plantId, "TOO_WET")
        assertNull(g.status(plantId)!!.snoozedUntil)
    }

    @Test
    fun aTripSavedForALaterLeaveDayPausesNothingBeforeIt() = runTest {
        val g = garden("away-later")
        g.seed()
        val trip = AwayPeriod(today.plus(DatePeriod(days = 5)), today.plus(DatePeriod(days = 12)))
        g.setAway(trip)
        assertEquals(trip, g.away())
        assertFalse(trip.pauses(today))
        assertFalse(trip.pauses(today.plus(DatePeriod(days = 4))))
        assertTrue(trip.pauses(today.plus(DatePeriod(days = 5))))
        assertTrue(trip.pauses(today.plus(DatePeriod(days = 11))))
        assertFalse(trip.pauses(today.plus(DatePeriod(days = 12))))
    }

    @Test
    fun aTripPastTheForecastPlansWateringToTheReturnOnTypicalWeather() = runTest {
        val g = garden("away-long")
        val room = g.savePlace(PlaceEntity(name = "Hall", outdoor = false, latitude = 44.8, longitude = 20.5))
        // A big pot for a small plant, watered yesterday: its next watering is past the ten days of the forecast.
        val id = g.savePlant(
            PlantEntity(name = "Pachira", placeId = room, canopyWidthCm = 20.0, potVolumeL = 8.0, acquiredOn = today.toString()),
        )
        g.watered(id, ranOutOfBottom = true)
        clock = Instant.parse("2026-11-24T08:00:00Z")
        val now = today.plus(DatePeriod(days = 1))
        assertNull(g.status(id)!!.nextPrompt)
        val due = assertNotNull(g.status(id, days = 43)!!.nextPrompt).first
        assertTrue(due > now.plus(DatePeriod(days = Planner.FORECAST_DAYS - 1)), "due $due")
        g.setAway(AwayPeriod(now, due.plus(DatePeriod(days = 1))))
        val plan = g.beforeYouGo(g.statuses(), emptyList())!!
        assertEquals(listOf(id), plan.water.map { it.status.plant.id })
        assertNotNull(plan.forecastEnd)
        // Back on the day it is due: it waits for the return.
        g.setAway(AwayPeriod(now, due))
        assertEquals(listOf(id), g.beforeYouGo(g.statuses(), emptyList())!!.fine.map { it.id })
    }

    @Test
    fun importForgetsTicksAndColdStays() = runTest {
        val g = garden("import-ids")
        val plantId = g.seed()
        val settings = Garden::class.java.getDeclaredField("settings").apply { isAccessible = true }.get(g) as Settings
        g.tickBefore(waterTick(plantId), g.watered(plantId, ranOutOfBottom = false))
        settings.addColdStay(41)
        assertTrue(settings.awayTicks.first().isNotEmpty())
        // A file with no events still clears both: the ids named the events the import replaced.
        g.importJson(garden("import-ids-empty").exportJson("x"))
        assertEquals(emptySet(), settings.awayTicks.first())
        assertEquals(emptySet(), settings.coldStays.first())
    }

    @Test
    fun aBadImportChangesNothing() = runTest {
        val g = garden("h")
        val plantId = g.seed()
        val before = g.exportJson("x")
        val broken = before.replace("\"acquiredOn\": \"", "\"acquiredOn\": \"not-a-date")
        assertIs<IllegalArgumentException>(runCatching { g.importJson(broken) }.exceptionOrNull())
        assertEquals(before, g.exportJson("x"))
        assertEquals("Cypress", g.plant(plantId)?.name)
    }

    @Test
    fun anImportWithANonPositivePotWidthIsRefused() = runTest {
        val g = garden("pw")
        val plantId = g.seed()
        g.savePlant(g.plant(plantId)!!.copy(potWidthCm = 0.0))
        val exported = g.exportJson("x")
        assertIs<IllegalArgumentException>(runCatching { garden("pw2").importJson(exported) }.exceptionOrNull())
    }

    @Test
    fun exportAndImportKeepThePotWidth() = runTest {
        val a = garden("pw-round")
        val plantId = a.seed()
        a.savePlant(a.plant(plantId)!!.copy(potWidthCm = 18.5))
        val b = garden("pw-round2")
        b.importJson(a.exportJson("x"))
        assertEquals(18.5, b.plant(plantId)?.potWidthCm)
    }

    @Test
    fun aPotWidthAndAMissingOneBothSurviveJsonAndZip() = runTest {
        val a = garden("pw-two-a")
        val widePlant = a.seed()
        a.savePlant(a.plant(widePlant)!!.copy(potWidthCm = 14.0))
        val barePlant = a.savePlant(a.plant(widePlant)!!.copy(id = 0, name = "Bare", potWidthCm = null))

        val viaJson = garden("pw-two-b")
        viaJson.importJson(a.exportJson("x"))
        assertEquals(14.0, viaJson.plant(widePlant)?.potWidthCm)
        assertNull(viaJson.plant(barePlant)?.potWidthCm)
        assertEquals("Bare", viaJson.plant(barePlant)?.name)

        val viaZip = garden("pw-two-c")
        assertEquals(0, viaZip.import(ByteArrayInputStream(a.zip())))
        assertEquals(14.0, viaZip.plant(widePlant)?.potWidthCm)
        assertNull(viaZip.plant(barePlant)?.potWidthCm)
    }

    @Test
    fun exportAndImportKeepTheWidthsAndThePotWidth() = runTest {
        val a = garden("growth-a")
        val plantId = a.seed()
        a.savePlant(a.plant(plantId)!!.copy(potWidthCm = 18.5))
        a.sized(plantId, 38.0)
        clock = Instant.parse("2027-05-10T08:00:00Z")
        a.sized(plantId, 42.5)
        val exported = a.exportJson("x")

        for (kind in listOf("json", "zip")) {
            val b = garden("growth-$kind")
            if (kind == "json") b.importJson(exported) else b.import(ByteArrayInputStream(a.zip()))
            assertEquals(exported, b.exportJson("x"))
            val p = b.plant(plantId)!!
            assertEquals(listOf<Double?>(35.0, 42.5, 18.5), listOf(p.startWidthCm, p.canopyWidthCm, p.potWidthCm))
            assertEquals(listOf<Pair<String, Double?>>("2026-11-23" to 38.0, "2027-05-10" to 42.5), b.events(plantId).first().reversed().map { it.date to it.widthCm })
        }
    }

    /** A plant that grew from 20 to 30 cm, as version 6 exports it. */
    private val grownExport = """{"format":"overgrown-export","version":6,"appVersion":"x","exportedAt":"x",
        "places":[{"id":1,"name":"Room","outdoor":false,"latitude":44.8,"longitude":20.5}],
        "plants":[{"id":1,"name":"Fern","placeId":1,"canopyWidthCm":30.0,"startWidthCm":20.0,"potVolumeL":10.0,"acquiredOn":"2026-11-01"}],
        "events":[{"id":1,"plantId":1,"date":"2026-11-10","type":"SIZED","widthCm":30.0}],"weather":[],"calibration":[]}"""

    @Test
    fun anImportRefusesABadWidthHistory() = runTest {
        val g = garden("growth-bad")
        g.importJson(grownExport)
        val before = g.exportJson("x")
        val event = "\"type\":\"SIZED\",\"widthCm\":30.0"
        val start = "\"startWidthCm\":20.0,"
        for ((from, to, message) in listOf(
            Triple(event, "\"type\":\"SIZED\"", "event 1 has no width"),
            Triple(event, "\"type\":\"SIZED\",\"widthCm\":0.0", "bad width in event 1"),
            Triple(event, "\"type\":\"SIZED\",\"widthCm\":-3.0", "bad width in event 1"),
            Triple(event, "\"type\":\"FED\",\"widthCm\":30.0", "event 1 names a width"),
            Triple(start, "", "plant 1 has a width in event 1 but no start width"),
            Triple(start, "\"startWidthCm\":0.0,", "bad start width for plant 1"),
            Triple(start, "\"startWidthCm\":-1.0,", "bad start width for plant 1"),
            Triple("\"version\":6", "\"version\":5", "unknown event type SIZED"),
        )) {
            assertTrue(from in grownExport, from)
            val error = runCatching { g.importJson(grownExport.replace(from, to)) }.exceptionOrNull()
            assertIs<IllegalArgumentException>(error, to)
            assertEquals(message, error.message)
        }
        // A number too large to be finite is refused as the file is read.
        for (field in listOf("\"widthCm\":30.0", "\"startWidthCm\":20.0")) {
            assertTrue(field in grownExport, field)
            val huge = grownExport.replace(field, field.substringBefore(':') + ":1e999")
            assertIs<IllegalArgumentException>(runCatching { g.importJson(huge) }.exceptionOrNull(), field)
        }
        assertEquals(before, g.exportJson("x"))
    }

    @Test
    fun anImportedCurrentWidthFollowsItsHistory() = runTest {
        val g = garden("growth-differs")
        g.importJson(grownExport.replace("\"canopyWidthCm\":30.0", "\"canopyWidthCm\":55.0"))
        assertEquals(30.0, g.plant(1)!!.canopyWidthCm)
        g.importJson(grownExport.replace("\"type\":\"SIZED\",\"widthCm\":30.0", "\"type\":\"FED\""))
        assertEquals(20.0 to null, g.plant(1)!!.let { it.canopyWidthCm to it.startWidthCm })
    }

    /** [grownExport] with [events] in place of its own. */
    private fun grownWith(vararg events: String): String {
        val own = """{"id":1,"plantId":1,"date":"2026-11-10","type":"SIZED","widthCm":30.0}"""
        assertTrue(own in grownExport)
        return grownExport.replace(own, events.joinToString(","))
    }

    private suspend fun Garden.widths(id: Long) = plant(id)!!.let { it.startWidthCm to it.canopyWidthCm }

    @Test
    fun ofImportedWidthsThatShareAnIdOnlyTheStoredOneCounts() = runTest {
        val g = garden("growth-same-id")
        // The later entry of an id replaces the one before it, whatever its date.
        g.importJson(grownWith(
            """{"id":1,"plantId":1,"date":"2026-11-20","type":"SIZED","widthCm":50.0}""",
            """{"id":1,"plantId":1,"date":"2026-11-10","type":"SIZED","widthCm":30.0}""",
        ))
        assertEquals(listOf<Double?>(30.0), g.events(1).first().map { it.widthCm })
        assertEquals(20.0 to 30.0, g.widths(1))

        // Another type of entry replaced it: no width is left, so the start width is the plant's.
        g.importJson(grownWith(
            """{"id":1,"plantId":1,"date":"2026-11-10","type":"SIZED","widthCm":30.0}""",
            """{"id":1,"plantId":1,"date":"2026-11-12","type":"FED"}""",
        ))
        assertEquals(null to 20.0, g.widths(1))
    }

    @Test
    fun anImportedWidthWithoutAnIdCountsAsItIsStored() = runTest {
        val g = garden("growth-no-id")
        // Stored after entry 5, so it is the later one of its day.
        g.importJson(grownWith(
            """{"id":5,"plantId":1,"date":"2026-11-10","type":"SIZED","widthCm":40.0}""",
            """{"plantId":1,"date":"2026-11-10","type":"SIZED","widthCm":30.0}""",
        ))
        assertEquals(listOf<Double?>(30.0, 40.0), g.events(1).first().map { it.widthCm })
        assertEquals(20.0 to 30.0, g.widths(1))
    }

    @Test
    fun aStartWidthInAnOlderFileIsIgnored() = runTest {
        val g = garden("growth-stray-start")
        val old = grownWith().replace("\"version\":6", "\"version\":5")
        g.importJson(old)
        assertEquals(null to 30.0, g.widths(1))
        g.importJson(old.replace("\"startWidthCm\":20.0", "\"startWidthCm\":-1.0"))
        assertEquals(null to 30.0, g.widths(1))
    }

    @Test
    fun aPlaceForecastIsReadWithoutPlantsThere() = runTest {
        val g = garden("forecast")
        val dao = dbs.last().dao()
        val empty = g.savePlace(PlaceEntity(name = "Roof", outdoor = true, latitude = 44.8, longitude = 20.5))
        fun day(place: Long, offset: Int, tMin: Double) =
            WeatherDayEntity(place, today.plus(DatePeriod(days = offset)).toString(), tMin, 11.0, 0.0, provider = "OPEN_METEO", fetchedAtEpochMs = 0)
        // A past day and a colder climatology month are not the coming forecast.
        dao.upsertWeather(listOf(day(empty, -1, -9.0), day(empty, 0, 4.0), day(empty, 2, 1.5)))
        dao.upsertClimatology((1..12).map { ClimatologyEntity(empty, it, -20.0, 0.0, 0.0) })
        assertEquals(1.5, g.forecast(empty).minOfOrNull { it.tMinC })

        val plantId = g.seed()
        val balcony = g.plant(plantId)!!.placeId
        dao.upsertWeather(listOf(day(balcony, 0, 6.0), day(balcony, 3, -2.5)))
        assertEquals(-2.5, g.forecast(balcony).minOfOrNull { it.tMinC })

        assertNull(g.forecast(g.savePlace(PlaceEntity(name = "Unfetched", outdoor = true, latitude = 0.0, longitude = 0.0))).minOfOrNull { it.tMinC })
        val inside = g.savePlace(PlaceEntity(name = "Hall", outdoor = false, latitude = 44.8, longitude = 20.5))
        dao.upsertWeather(listOf(day(inside, 0, -5.0)))
        assertEquals(emptyList(), g.forecast(inside))
    }

    /** The cypress's 3 L pot is small, so its root-freeze limits are 2 °C stricter: caution at -3 °C, strong at -8 °C. */
    @Test
    fun theOutlookMarksOnlySevereFrostAsStrong() = runTest {
        // Test fixture, not care data: an archetype that says nothing of cold still gets the root-freeze limits.
        val db = CareDb(
            schemaVersion = CareDb.SUPPORTED_SCHEMA, dataVersion = 1, sourceCommit = "test",
            archetypes = mapOf("hardy-potted-conifer" to Archetype(name = "Test", defaults = CareGroups(water = Water(waterStrategy = "dry_top_part")))),
        )
        val g = garden("outlook", db)
        val plantId = g.seed()
        val balcony = g.plant(plantId)!!.placeId
        dbs.last().dao().upsertWeather(listOf(4.0, -7.0, -9.0).mapIndexed { n, t ->
            WeatherDayEntity(balcony, today.plus(DatePeriod(days = n)).toString(), t, 11.0, 0.0, provider = "OPEN_METEO", fetchedAtEpochMs = 0)
        })
        val days = g.outlook(g.status(plantId)!!).take(3)
        assertEquals(listOf(false, true, true), days.map { it.frost })
        assertEquals(listOf(false, false, true), days.map { it.strong })
    }

    @Test
    fun importClearsClimatologyAndDeletesCascade() = runTest {
        val g = garden("i")
        val plantId = g.seed()
        val placeId = g.plant(plantId)!!.placeId
        val dao = dbs.last().dao()
        dao.upsertClimatology(listOf(ClimatologyEntity(placeId, 1, 0.0, 5.0, 1.0)))
        g.checkIn(plantId, "OK")
        g.importJson(g.exportJson("x"))
        assertTrue(dao.climatology(placeId).isEmpty())

        g.deletePlant(plantId)
        assertTrue(g.deletePlace(placeId))
        assertNull(g.place(placeId))
        assertTrue(dao.events(plantId).isEmpty())
    }

    @Test
    fun calibrationCsvQuotesNotes() = runTest {
        val g = garden("f")
        val plantId = g.seed()
        g.logMass(plantId, 2000.0, note = "rain, then \"windy\"")
        val lines = g.calibrationCsv().lines()
        assertEquals("plant_id,plant_name,timestamp_utc,grams,note", lines[0])
        assertEquals("$plantId,Cypress,2026-11-23T08:00:00Z,2000.0,\"rain, then \"\"windy\"\"\"", lines[1])
    }

    @Test
    fun exportHasEditedWeighingAndNotDeletedOne() = runTest {
        val g = garden("w")
        val plantId = g.seed()
        g.logMass(plantId, 2000.0, note = "~100 ml")
        g.logMass(plantId, 1900.0, note = "oops")
        val (kept, gone) = dbs.last().dao().allCalibration()
        g.updateMass(kept.id, 2050.5, "150 ml")
        g.deleteMass(gone.id)
        val exported = g.exportJson("0.1.0")
        assertTrue("\"grams\": 2050.5" in exported && "\"note\": \"150 ml\"" in exported, exported)
        assertTrue("\"grams\": 2000.0" !in exported && "oops" !in exported && "\"grams\": 1900.0" !in exported, exported)
        val left = dbs.last().dao().allCalibration().single()
        assertEquals(kept.copy(grams = 2050.5, note = "150 ml"), left)
    }

    @Test
    fun updateMassRefusesBadGrams() = runTest {
        val g = garden("w2")
        val plantId = g.seed()
        g.logMass(plantId, 2000.0)
        val id = dbs.last().dao().allCalibration().single().id
        for (bad in listOf(0.0, -5.0, Double.NaN, MAX_GRAMS + 1)) {
            assertTrue(runCatching { g.updateMass(id, bad, "") }.isFailure, "$bad")
        }
        assertEquals(2000.0, dbs.last().dao().allCalibration().single().grams)
    }

    @Test
    fun weatherCacheRoundTrips() = runTest {
        val g = garden("g")
        val store = DbResponseStore(dbs.last().dao())
        assertNull(store.load("k"))
        val v = com.kostavukicevic.plants.weather.CachedResponse("body", clock, expires = clock, lastModified = "Mon, 23 Nov 2026 07:00:00 GMT", consecutiveFailures = 2)
        store.save("k", v)
        assertEquals(v, store.load("k"))
        assertTrue(g.statuses().isEmpty())
    }

    // ---- Feeding and repotting reminders ------------------------------------------------
    // Test fixtures, not care data.

    private val feeding = Season(feedingMonthsNorthernHemisphere = listOf(4, 5, 6, 7, 8, 9), feedingIntervalWeeks = 2)
    private val june = LocalDate(2026, 6, 15)
    private val southern = indoor().copy(latitude = -33.9)

    private fun fed(on: LocalDate, id: Long = 1) = EventEntity(id = id, plantId = 1, date = on.toString(), type = "FED")

    private fun remindersOn(day: LocalDate, events: List<EventEntity> = emptyList(), season: Season? = feeding, place: PlaceEntity = indoor()) =
        Planner.reminders(fern, place, events, season, day)

    @Test
    fun feedingIsDueInAFeedingMonthWithoutAFeed() {
        assertEquals(listOf(Reminder.FEED), remindersOn(june))
    }

    @Test
    fun feedingClearsAfterAFeedUntilTheIntervalPasses() {
        assertEquals(emptyList(), remindersOn(june, listOf(fed(june))))
        assertEquals(emptyList(), remindersOn(june.plus(DatePeriod(days = 13)), listOf(fed(june))))
        assertEquals(listOf(Reminder.FEED), remindersOn(june.plus(DatePeriod(days = 14)), listOf(fed(june))))
        // The latest feed counts, not the first.
        assertEquals(emptyList(), remindersOn(june, listOf(fed(LocalDate(2026, 4, 1)), fed(june, id = 2))))
    }

    @Test
    fun feedingIsNotDueOutsideTheFeedingMonths() {
        assertEquals(emptyList(), remindersOn(LocalDate(2026, 12, 15)))
        assertEquals(emptyList(), remindersOn(LocalDate(2026, 3, 31)))
        assertEquals(listOf(Reminder.FEED), remindersOn(LocalDate(2026, 4, 1)))
    }

    @Test
    fun feedingMonthsShiftSixMonthsSouthOfTheEquator() {
        // April-September in the north is October-March in the south.
        assertEquals(emptyList(), remindersOn(june, place = southern))
        assertEquals(listOf(Reminder.FEED), remindersOn(LocalDate(2026, 12, 15), place = southern))
        assertEquals(listOf(Reminder.FEED), remindersOn(LocalDate(2026, 3, 15), place = southern))
        assertEquals(emptyList(), remindersOn(LocalDate(2026, 4, 15), place = southern))
        // The equator itself counts as north.
        assertEquals(listOf(Reminder.FEED), remindersOn(june, place = southern.copy(latitude = 0.0)))
    }

    @Test
    fun noReminderWhenTheFieldsAreMissing() {
        assertEquals(emptyList(), remindersOn(june, season = null))
        assertEquals(emptyList(), remindersOn(june, season = feeding.copy(feedingMonthsNorthernHemisphere = null)))
        assertEquals(emptyList(), remindersOn(june, season = feeding.copy(feedingIntervalWeeks = null)))
        assertEquals(emptyList(), remindersOn(june, season = Season(repotIntervalMonths = null)))
    }

    @Test
    fun repottingIsDueFromTheLastRepotElseTheAcquiredDate() {
        val season = Season(repotIntervalMonths = 24)
        val plant = fern.copy(acquiredOn = "2023-01-10", lastRepotOn = "2024-06-15")
        fun on(day: LocalDate, p: PlantEntity = plant) = Planner.reminders(p, indoor(), emptyList(), season, day)
        assertEquals(emptyList(), on(LocalDate(2026, 6, 14)))
        assertEquals(listOf(Reminder.REPOT), on(LocalDate(2026, 6, 15)))
        // No repot recorded: counted from the day the plant was acquired.
        val never = plant.copy(lastRepotOn = null)
        assertEquals(emptyList(), on(LocalDate(2025, 1, 9), never))
        assertEquals(listOf(Reminder.REPOT), on(LocalDate(2025, 1, 10), never))
    }

    private fun seasonDb(season: Season) = CareDb(
        schemaVersion = CareDb.SUPPORTED_SCHEMA, dataVersion = 1, sourceCommit = "test",
        species = mapOf(
            "test-species" to Species(
                archetype = "test", taxon = Taxon(acceptedName = "Testus testus", rank = "species"),
                indoor = CareGroups(season = season),
                toxicity = Toxicity(),
            ),
        ),
    )

    private suspend fun Garden.indoorPlant(acquiredOn: LocalDate): Long {
        val placeId = savePlace(indoor().copy(id = 0))
        return savePlant(fern.copy(id = 0, placeId = placeId, speciesSlug = "test-species", acquiredOn = acquiredOn.toString()))
    }

    @Test
    fun repottedClearsARepotReminder() = runTest {
        val g = garden("repot", careDb = seasonDb(Season(repotIntervalMonths = 12)))
        val plantId = g.indoorPlant(today.plus(DatePeriod(years = -2)))
        assertEquals(listOf(Reminder.REPOT), g.status(plantId)!!.reminders)
        g.repotted(plantId)
        assertEquals(emptyList(), g.status(plantId)!!.reminders)
    }

    @Test
    fun aFeedIsLoggedAndClearsTheReminder() = runTest {
        // Feeding every month, so the fixed test date is always in season.
        val g = garden("feed", careDb = seasonDb(Season(feedingMonthsNorthernHemisphere = (1..12).toList(), feedingIntervalWeeks = 4)))
        val plantId = g.indoorPlant(today.plus(DatePeriod(days = -3)))
        assertEquals(listOf(Reminder.FEED), g.status(plantId)!!.reminders)
        g.fed(plantId)
        assertEquals(listOf("FED"), dbs.last().dao().events(plantId).map { it.type })
        assertEquals(emptyList(), g.status(plantId)!!.reminders)
    }

    @Test
    fun exportAndImportKeepAFeed() = runTest {
        val a = garden("fed-a")
        val plantId = a.seed()
        a.fed(plantId)
        val exported = a.exportJson("x")
        val b = garden("fed-b")
        b.importJson(exported)
        assertEquals(listOf("FED"), dbs.last().dao().events(plantId).map { it.type })
        assertEquals(exported, b.exportJson("x"))
    }

    @Test
    fun theArchetypeGivesTheSeasonWhenThereIsNoSpecies() {
        val db = CareDb(
            schemaVersion = CareDb.SUPPORTED_SCHEMA, dataVersion = 1, sourceCommit = "test",
            archetypes = mapOf("test-archetype" to Archetype(name = "Test", defaults = CareGroups(season = feeding))),
        )
        val plant = fern.copy(archetypeId = "test-archetype")
        assertEquals(feeding, Planner.season(plant, indoor(), db))
        assertEquals(listOf(Reminder.FEED), Planner.status(plant, indoor(), emptyList(), emptyList(), emptyList(), db, june).reminders)
    }

    @Test
    fun theNextReminderDateIsKnownAhead() {
        val season = feeding.copy(repotIntervalMonths = 24)
        val plant = fern.copy(acquiredOn = "2025-01-10")
        fun next(from: LocalDate, events: List<EventEntity> = emptyList(), place: PlaceEntity = indoor()) =
            Planner.reminderDates(plant, place, events, season, from)
        // Fed on 15 June: next feed two weeks later; repot two years after acquiring.
        assertEquals(mapOf(Reminder.FEED to LocalDate(2026, 6, 29), Reminder.REPOT to LocalDate(2027, 1, 10)), next(june, listOf(fed(june))))
        // Outside the feeding months the next feed is the first day of the next feeding month.
        assertEquals(LocalDate(2027, 4, 1), next(LocalDate(2026, 10, 3))[Reminder.FEED])
        assertEquals(LocalDate(2026, 10, 1), next(june, place = southern)[Reminder.FEED])
        // Already due: the day asked about.
        assertEquals(june, next(june)[Reminder.FEED])
        // An interval that ends after the last feeding month waits for the next season.
        assertEquals(LocalDate(2027, 4, 1), next(LocalDate(2026, 9, 20), listOf(fed(LocalDate(2026, 9, 20))))[Reminder.FEED])
    }

    @Test
    fun theStatusNamesTheNextReminderAfterToday() {
        val db = CareDb(
            schemaVersion = CareDb.SUPPORTED_SCHEMA, dataVersion = 1, sourceCommit = "test",
            archetypes = mapOf("test-archetype" to Archetype(name = "Test", defaults = CareGroups(season = feeding))),
        )
        val plant = fern.copy(archetypeId = "test-archetype", acquiredOn = june.plus(DatePeriod(days = -3)).toString())
        fun status(events: List<EventEntity>) = Planner.status(plant, indoor(), events, emptyList(), emptyList(), db, june)
        // Due today and, unless fed, again tomorrow.
        assertEquals(june.plus(DatePeriod(days = 1)), status(emptyList()).nextReminder)
        assertEquals(june.plus(DatePeriod(days = 14)), status(listOf(fed(june))).nextReminder)
        assertNull(Planner.status(plant, indoor(), emptyList(), emptyList(), emptyList(), null, june).nextReminder)
    }

    // ---- Photos -------------------------------------------------------------------------

    private val jpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 1, 2, 3, 4, 5, 0xFF.toByte(), 0xD9.toByte())

    private suspend fun Garden.zip(): ByteArray = ByteArrayOutputStream().also { exportZip("x", it) }.toByteArray()

    private fun zipOf(vararg entries: Pair<String, ByteArray>): ByteArray = ByteArrayOutputStream().also { out ->
        ZipOutputStream(out).use { z -> for ((name, bytes) in entries) { z.putNextEntry(ZipEntry(name)); z.write(bytes); z.closeEntry() } }
    }.toByteArray()

    private fun entries(zip: ByteArray): Map<String, ByteArray> = buildMap {
        ZipInputStream(ByteArrayInputStream(zip)).use { z -> while (true) { val e = z.nextEntry ?: break; put(e.name, z.readBytes()) } }
    }

    @Test
    fun aPhotoIsStoredAndListedWithItsDate() = runTest {
        val g = garden("photo")
        val plantId = g.seed()
        val day = today.plus(DatePeriod(days = -4))
        val id = g.addPhoto(plantId, jpeg, day)
        val photo = dbs.last().dao().photo(id)!!
        assertEquals(day.toString(), photo.date)
        assertEquals(plantId, photo.plantId)
        assertTrue(photo.file.endsWith(".jpg"))
        assertContentEquals(jpeg, g.photoFile(photo).readBytes())
        assertEquals(listOf(id), g.photos(plantId).first().map { it.id })
    }

    @Test
    fun exportZipAndImportRoundTripAPhoto() = runTest {
        val a = garden("zip-a")
        val plantId = a.seed()
        a.watered(plantId, ranOutOfBottom = true)
        a.addPhoto(plantId, jpeg)
        val zip = a.zip()
        val inZip = entries(zip)
        assertEquals(setOf(Export.ZIP_JSON, Export.ZIP_PHOTOS + a.photos(plantId).first().single().file), inZip.keys)

        val b = garden("zip-b")
        assertEquals(0, b.import(ByteArrayInputStream(zip)))
        val photo = b.photos(plantId).first().single()
        assertContentEquals(jpeg, b.photoFile(photo).readBytes())
        assertTrue(b.photoFile(photo).startsWith(photoDir("zip-b")))
        assertEquals(a.exportJson("x"), b.exportJson("x"))
    }

    @Test
    fun importAcceptsAPlainVersionOneJson() = runTest {
        val a = garden("v1-a")
        val plantId = a.seed()
        a.watered(plantId, ranOutOfBottom = false)
        // A version 1 export has no photos field.
        val v1 = a.exportJson("0.1.0").replace("\"version\": 2", "\"version\": 1").replace(Regex(",\\s*\"photos\": \\[\\s*]"), "")
        assertTrue("photos" !in v1)
        val b = garden("v1-b")
        b.addPhoto(b.seed(), jpeg)
        val old = b.photoFile(dbs.last().dao().allPhotos().single())
        assertEquals(0, b.import(ByteArrayInputStream(v1.encodeToByteArray())))
        assertEquals("Cypress", b.plant(plantId)?.name)
        assertEquals(listOf("WATERED"), dbs.last().dao().events(plantId).map { it.type })
        // Everything was replaced, the old photo with it.
        assertTrue(dbs.last().dao().allPhotos().isEmpty())
        assertFalse(old.exists())
    }

    @Test
    fun aPhotoMissingFromTheZipIsSkippedAndCounted() = runTest {
        val a = garden("missing-a")
        val plantId = a.seed()
        a.addPhoto(plantId, jpeg)
        a.addPhoto(plantId, jpeg + byteArrayOf(1))
        val full = entries(a.zip())
        val dropped = full.keys.first { it.startsWith(Export.ZIP_PHOTOS) }
        val zip = zipOf(*full.filterKeys { it != dropped }.toList().toTypedArray())

        val b = garden("missing-b")
        assertEquals(1, b.import(ByteArrayInputStream(zip)))
        assertEquals("Cypress", b.plant(plantId)?.name)
        val kept = b.photos(plantId).first().single()
        assertTrue(kept.file != dropped.removePrefix(Export.ZIP_PHOTOS))
        assertTrue(b.photoFile(kept).isFile)
    }

    @Test
    fun aZipEntryWithDotDotIsRejectedAndChangesNothing() = runTest {
        val g = garden("slip")
        val plantId = g.seed()
        g.addPhoto(plantId, jpeg)
        val before = g.exportJson("x")
        val json = entries(g.zip()).getValue(Export.ZIP_JSON)
        for (bad in listOf("photos/../../escaped.jpg", "../garden.json", "/etc/escaped", "photos\\..\\escaped.jpg")) {
            val zip = zipOf(bad to jpeg, Export.ZIP_JSON to json)
            assertIs<IllegalArgumentException>(runCatching { g.import(ByteArrayInputStream(zip)) }.exceptionOrNull(), bad)
            assertEquals(before, g.exportJson("x"))
            assertTrue(g.photoFile(g.photos(plantId).first().single()).isFile)
        }
        assertFalse(dir.resolve("escaped.jpg").toFile().exists())
        assertFalse(File(photoDir("slip").parentFile.parentFile, "escaped.jpg").exists())
    }

    @Test
    fun aPhotoFileNameThatIsAPathIsRejected() = runTest {
        val g = garden("path-name")
        val plantId = g.seed()
        g.addPhoto(plantId, jpeg)
        val before = g.exportJson("x")
        val file = g.photos(plantId).first().single().file
        val zip = zipOf(Export.ZIP_JSON to before.replace(file, "../$file").encodeToByteArray(), Export.ZIP_PHOTOS + file to jpeg)
        assertIs<IllegalArgumentException>(runCatching { g.import(ByteArrayInputStream(zip)) }.exceptionOrNull())
        assertEquals(before, g.exportJson("x"))
    }

    @Test
    fun deletingAPhotoOrAPlantRemovesTheFiles() = runTest {
        val g = garden("delete-photos")
        val plantId = g.seed()
        val first = g.addPhoto(plantId, jpeg)
        g.addPhoto(plantId, jpeg)
        val files = g.photos(plantId).first().associate { it.id to g.photoFile(it) }
        assertTrue(files.values.all { it.isFile })

        g.deletePhoto(first)
        assertFalse(files.getValue(first).exists())
        assertEquals(1, g.photos(plantId).first().size)

        g.deletePlant(plantId)
        assertTrue(files.values.none { it.exists() })
        assertTrue(dbs.last().dao().allPhotos().isEmpty())
    }

    @Test
    fun aPictureIsChosenAndGivenBack() = runTest {
        val g = garden("picture")
        val plantId = g.seed()
        val photoId = g.addPhoto(plantId, jpeg)
        g.setPicture(plantId, photoId)
        val plant = assertNotNull(g.plant(plantId))
        assertEquals(photoId, plant.pictureId)
        assertEquals(g.photoFile(dbs.last().dao().photo(photoId)!!), g.pictureFile(plant))

        g.setPicture(plantId, null)
        assertNull(g.plant(plantId)?.pictureId)
        assertNull(g.pictureFile(assertNotNull(g.plant(plantId))))
    }

    @Test
    fun anotherPlantsPhotoIsRefusedAsAPicture() = runTest {
        val g = garden("picture-other")
        val plantId = g.seed()
        val otherId = g.savePlant(assertNotNull(g.plant(plantId)).copy(id = 0, name = "Ivy"))
        val photoId = g.addPhoto(otherId, jpeg)
        assertIs<IllegalArgumentException>(runCatching { g.setPicture(plantId, photoId) }.exceptionOrNull())
        assertNull(g.plant(plantId)?.pictureId)
    }

    @Test
    fun deletingThePicturesPhotoGivesTheGlyphBack() = runTest {
        val g = garden("picture-delete")
        val plantId = g.seed()
        val photoId = g.addPhoto(plantId, jpeg)
        g.setPicture(plantId, photoId)
        g.deletePhoto(photoId)
        val plant = assertNotNull(g.plant(plantId))
        assertNull(plant.pictureId)
        assertNull(g.pictureFile(plant))
    }

    @Test
    fun exportZipAndImportKeepThePicture() = runTest {
        val a = garden("picture-zip-a")
        val plantId = a.seed()
        a.addPhoto(plantId, jpeg)
        val photoId = a.addPhoto(plantId, jpeg + byteArrayOf(1))
        a.setPicture(plantId, photoId)
        val zip = a.zip()

        val b = garden("picture-zip-b")
        assertEquals(0, b.import(ByteArrayInputStream(zip)))
        val plant = assertNotNull(b.plant(plantId))
        assertEquals(photoId, plant.pictureId)
        assertContentEquals(jpeg + byteArrayOf(1), assertNotNull(b.pictureFile(plant)).readBytes())
    }

    @Test
    fun anExportWithoutThePictureImportsWithTheGlyph() = runTest {
        val a = garden("no-picture-a")
        val plantId = a.seed()
        a.setPicture(plantId, a.addPhoto(plantId, jpeg))
        val full = entries(a.zip())
        // An export from before pictures were kept has no such field.
        val old = full.getValue(Export.ZIP_JSON).decodeToString().replace(Regex(",\\s*\"pictureId\": [^,\\n]*"), "")
        assertFalse("pictureId" in old)
        val zip = zipOf(*(full + (Export.ZIP_JSON to old.encodeToByteArray())).toList().toTypedArray())

        val b = garden("no-picture-b")
        assertEquals(0, b.import(ByteArrayInputStream(zip)))
        assertEquals(1, b.photos(plantId).first().size)
        assertNull(b.plant(plantId)?.pictureId)
    }

    @Test
    fun aPictureWhosePhotoIsLeftOutOfTheImportGivesTheGlyph() = runTest {
        val a = garden("picture-dropped-a")
        val plantId = a.seed()
        a.setPicture(plantId, a.addPhoto(plantId, jpeg))
        val full = entries(a.zip())
        val zip = zipOf(*full.filterKeys { !it.startsWith(Export.ZIP_PHOTOS) }.toList().toTypedArray())

        val b = garden("picture-dropped-b")
        assertEquals(1, b.import(ByteArrayInputStream(zip)))
        assertNull(b.plant(plantId)?.pictureId)
    }

    @Test
    fun aPlaceWithAPlantIsNotDeletedAndAnEmptyOneIs() = runTest {
        val g = garden("delete-place")
        val plantId = g.seed()
        g.addPhoto(plantId, jpeg)
        val file = g.photoFile(g.photos(plantId).first().single())
        val placeId = g.plant(plantId)!!.placeId
        assertFalse(g.deletePlace(placeId))
        assertNotNull(g.place(placeId))
        assertNotNull(g.plant(plantId))
        assertTrue(file.exists())
        g.deletePlant(plantId)
        assertFalse(file.exists())
        assertTrue(g.deletePlace(placeId))
        assertNull(g.place(placeId))
    }

    @Test
    fun anEmptyPhotoIsRefusedAndLeavesNothing() = runTest {
        val g = garden("empty-photo")
        val plantId = g.seed()
        assertIs<IllegalArgumentException>(runCatching { g.addPhoto(plantId, ByteArray(0)) }.exceptionOrNull())
        assertTrue(g.photos(plantId).first().isEmpty())
        assertTrue(photoDir("empty-photo").listFiles().orEmpty().isEmpty())
    }

    @Test
    fun aFailedPhotoCopyRollsBackAndKeepsTheLivePhoto() = runTest {
        val a = garden("copy-fail-a")
        val plantId = a.seed()
        a.addPhoto(plantId, jpeg)
        a.addPhoto(plantId, jpeg + byteArrayOf(1))
        a.addPhoto(plantId, jpeg + byteArrayOf(2))
        val zip = a.zip()
        // In id order, the order import copies them in.
        val names = a.photos(plantId).first().sortedBy { it.id }.map { it.file }

        // The destination already has a live photo under the first name, and a directory where the third must go:
        // the second is copied, the third fails, and the second must be removed again.
        val b = garden("copy-fail-b")
        val bPlant = b.seed()
        b.addPhoto(bPlant, jpeg + byteArrayOf(7))
        val live = b.photos(bPlant).first().single()
        val liveBytes = b.photoFile(live).readBytes()
        val forged = entries(zip).mapValues { (k, v) -> if (k == Export.ZIP_JSON) v.decodeToString().replace(names[0], live.file).encodeToByteArray() else v }
            .mapKeys { (k, _) -> if (k == Export.ZIP_PHOTOS + names[0]) Export.ZIP_PHOTOS + live.file else k }
        File(photoDir("copy-fail-b"), names[2]).resolve("blocker").apply { parentFile.mkdirs(); writeText("x") }
        val before = b.exportJson("x")

        assertIs<java.io.IOException>(runCatching { b.import(ByteArrayInputStream(zipOf(*forged.toList().toTypedArray()))) }.exceptionOrNull())
        assertEquals(before, b.exportJson("x"))
        assertContentEquals(liveBytes, b.photoFile(live).readBytes())
        assertEquals(setOf(live.file, names[2]), photoDir("copy-fail-b").list()!!.toSet())
    }

    @Test
    fun anOversizedZipEntryIsRefusedAndChangesNothing() = runTest {
        val g = garden("oversized")
        val plantId = g.seed()
        g.addPhoto(plantId, jpeg)
        val before = g.exportJson("x")
        val json = entries(g.zip()).getValue(Export.ZIP_JSON)
        // Zeros compress to almost nothing, as in a zip bomb; only the inflated size counts.
        val bigPhoto = zipOf(Export.ZIP_JSON to json, Export.ZIP_PHOTOS + "big.jpg" to ByteArray((MAX_PHOTO_BYTES + 1).toInt()))
        val bigJson = zipOf(Export.ZIP_JSON to ByteArray((MAX_JSON_BYTES + 1).toInt()) { ' '.code.toByte() })
        val tooMany = zipOf(*Array(MAX_ZIP_ENTRIES + 1) { "photos/d$it/" to ByteArray(0) })
        for (zip in listOf(bigPhoto, bigJson, tooMany)) {
            assertIs<IllegalArgumentException>(runCatching { g.import(ByteArrayInputStream(zip)) }.exceptionOrNull())
            assertEquals(before, g.exportJson("x"))
            assertTrue(g.photoFile(g.photos(plantId).first().single()).isFile)
        }
        assertFalse(File(photoDir("oversized").path + ".import").exists())
    }

    // ---- Repot advice: re-armed on a pot edit, never given before the plant was added (D65) ----

    private val room = PlaceEntity(name = "Room", outdoor = false, latitude = 44.8167, longitude = 20.4589)

    /** A wide canopy in a half-litre pot: indoors it uses more than the pot holds, and more than 0.8 l too. */
    private val outgrown = PlantEntity(
        name = "Ficus", placeId = 0, canopyWidthCm = 150.0, potVolumeL = 0.5, lightClass = "HIGH", acquiredOn = today.plus(DatePeriod(days = -20)).toString(),
    )

    private suspend fun Garden.addOutgrown(acquiredOn: LocalDate = today): Long =
        savePlant(outgrown.copy(placeId = savePlace(room), acquiredOn = acquiredOn.toString()))

    private fun at(day: LocalDate) { clock = Instant.parse("${day}T08:00:00Z") }

    @Test
    fun editingThePotWithoutARepottedEventReArmsTheRepotAdvice() = runTest {
        val g = garden("pot-edit")
        val added = today.plus(DatePeriod(days = -20))
        at(added)
        val id = g.addOutgrown(acquiredOn = added)
        assertEquals(Action.RepotOrWaterDaily, g.status(id)?.today)
        at(today)
        // Given once, on the day the plant was added.
        assertNotEquals(Action.RepotOrWaterDaily, g.status(id)?.today)

        g.savePlant(assertNotNull(g.plant(id)).copy(potVolumeL = 0.8))
        assertEquals(today.toString(), g.plant(id)?.potChangedOn)
        assertTrue(dbs.last().dao().events(id).isEmpty())
        assertEquals(Action.RepotOrWaterDaily, g.status(id)?.today)

        // Shown today for the new pot, so not repeated tomorrow.
        at(today.plus(DatePeriod(days = 1)))
        assertNotEquals(Action.RepotOrWaterDaily, g.status(id)?.today)
    }

    @Test
    fun changingTheNurseryPotOrRootBoundAnswerReArmsTheRepotAdvice() = runTest {
        val edits = listOf<(PlantEntity) -> PlantEntity>({ it.copy(inNurseryPot = true) }, { it.copy(rootBound = true) })
        edits.forEachIndexed { i, edit ->
            val g = garden("pot-answer-$i")
            val added = today.plus(DatePeriod(days = -20))
            at(added)
            val id = g.addOutgrown(acquiredOn = added)
            at(today)
            assertNotEquals(Action.RepotOrWaterDaily, g.status(id)?.today)

            g.savePlant(edit(assertNotNull(g.plant(id))))
            assertEquals(today.toString(), g.plant(id)?.potChangedOn)
            assertEquals(Action.RepotOrWaterDaily, g.status(id)?.today)
        }
    }

    @Test
    fun aRepottedEventAndAPotEditOnTheSameDayReArmTheAdviceOnce() = runTest {
        val g = garden("pot-edit-repotted")
        val added = today.plus(DatePeriod(days = -20))
        at(added)
        val id = g.addOutgrown(acquiredOn = added)
        at(today)
        g.repotted(id)
        g.savePlant(assertNotNull(g.plant(id)).copy(potVolumeL = 0.8))
        assertEquals(Action.RepotOrWaterDaily, g.status(id)?.today)
        at(today.plus(DatePeriod(days = 1)))
        assertNotEquals(Action.RepotOrWaterDaily, g.status(id)?.today)
    }

    @Test
    fun aBackdatedAcquisitionDoesNotMarkTheRepotAdviceGivenBeforeThePlantWasAdded() = runTest {
        val g = garden("backdated")
        val id = g.addOutgrown(acquiredOn = today.plus(DatePeriod(days = -20)))
        assertEquals(today.toString(), g.plant(id)?.addedOn)
        // The replay starts 20 days back, but the person sees the advice for the first time today.
        assertEquals(Action.RepotOrWaterDaily, g.status(id)?.today)
        at(today.plus(DatePeriod(days = 1)))
        assertNotEquals(Action.RepotOrWaterDaily, g.status(id)?.today)
    }

    @Test
    fun aPlantWithoutTheTwoDatesReplaysAsBefore() {
        val place = room.copy(id = 1)
        val plant = outgrown.copy(id = 1, placeId = 1)
        assertNull(plant.addedOn)
        assertNull(plant.potChangedOn)
        val s = Planner.status(plant, place, emptyList(), emptyList(), emptyList(), null, today)
        // Marked given on the first replayed day, as before the two dates were kept.
        assertEquals(Planner.pot(plant), s.state.repotAdvisedFor)
        assertNotEquals(Action.RepotOrWaterDaily, s.today)
        // Re-arming on the first replayed day, before anything ran, changes nothing.
        val sameStart = plant.copy(addedOn = plant.acquiredOn)
        assertEquals(s, Planner.status(sameStart, place, emptyList(), emptyList(), emptyList(), null, today).copy(plant = plant))
    }

    @Test
    fun anEditThatKeepsThePotRecordsNoPotChange() = runTest {
        val g = garden("same-pot")
        val id = g.addOutgrown()
        at(today.plus(DatePeriod(days = 3)))
        g.savePlant(assertNotNull(g.plant(id)).copy(name = "Renamed", canopyWidthCm = 160.0, potVolumeL = 0.5))
        assertEquals("Renamed", g.plant(id)?.name)
        assertNull(g.plant(id)?.potChangedOn)
        assertEquals(today.toString(), g.plant(id)?.addedOn)
    }

    @Test
    fun anExportWithTheTwoDatesRoundTrips() = runTest {
        val a = garden("dates-a")
        val id = a.addOutgrown()
        at(today.plus(DatePeriod(days = 2)))
        a.savePlant(assertNotNull(a.plant(id)).copy(potVolumeL = 0.8))
        val exported = a.exportJson("x")
        val b = garden("dates-b")
        b.importJson(exported)
        assertEquals(today.toString(), b.plant(id)?.addedOn)
        assertEquals(today.plus(DatePeriod(days = 2)).toString(), b.plant(id)?.potChangedOn)
        assertEquals(exported, b.exportJson("x"))
    }

    @Test
    fun anExportWithoutTheTwoDatesImportsWithThemNull() = runTest {
        val a = garden("no-dates-a")
        val id = a.addOutgrown()
        a.savePlant(assertNotNull(a.plant(id)).copy(potVolumeL = 0.8))
        // An export from before the two dates were kept has neither field.
        val old = a.exportJson("x").replace(Regex(",\\s*\"(addedOn|potChangedOn)\": [^,\\n]*"), "")
        assertFalse("addedOn" in old || "potChangedOn" in old)
        val b = garden("no-dates-b")
        b.importJson(old)
        assertEquals("Ficus", b.plant(id)?.name)
        assertNull(b.plant(id)?.addedOn)
        assertNull(b.plant(id)?.potChangedOn)
    }

    @Test
    fun anImportWithABadAddedOrPotChangeDateIsRefused() = runTest {
        val a = garden("bad-dates")
        a.addOutgrown()
        val exported = a.exportJson("x")
        for (bad in listOf(exported.replace("\"addedOn\": \"$today\"", "\"addedOn\": \"soon\""), exported.replace("\"potChangedOn\": null", "\"potChangedOn\": \"x\""))) {
            assertNotEquals(exported, bad)
            assertIs<IllegalArgumentException>(runCatching { garden("bad-dates-${bad.hashCode()}").importJson(bad) }.exceptionOrNull())
        }
    }

    // ---- "Before you go": ticking a line again on a later day, then unticking ----

    @Test
    fun untickingALineTickedAgainLaterDeletesOnlyTheLaterWatering() = runTest {
        val g = garden("retick-watered")
        val plantId = g.seed()
        val tick = waterTick(plantId)
        val first = g.watered(plantId, ranOutOfBottom = false)
        g.tickBefore(tick, first)
        at(today.plus(DatePeriod(days = 1)))
        g.tickBefore(tick, g.watered(plantId, ranOutOfBottom = false))
        g.untickBefore(tick)
        assertEquals(listOf(first), dbs.last().dao().events(plantId).map { it.id })
    }

    @Test
    fun untickingAStillMoistLineCheckedAgainLaterKeepsTheEarlierCheckIn() = runTest {
        val g = garden("retick-moist")
        val plantId = g.seed()
        val tick = waterTick(plantId)
        val first = g.checkIn(plantId, "OK")
        g.tickBefore(tick, first, checked = true)
        at(today.plus(DatePeriod(days = 1)))
        g.tickBefore(tick, g.checkIn(plantId, "OK"), checked = true)
        g.untickBefore(tick)
        assertEquals(listOf(first), dbs.last().dao().events(plantId).map { it.id })
    }
}
