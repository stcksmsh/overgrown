// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.data

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import com.kostavukicevic.plants.caredb.Archetype
import com.kostavukicevic.plants.caredb.CareDb
import com.kostavukicevic.plants.caredb.CareGroups
import com.kostavukicevic.plants.caredb.Temperature
import com.kostavukicevic.plants.engine.AlertType
import com.kostavukicevic.plants.engine.KContext
import com.kostavukicevic.plants.engine.LightClass
import com.kostavukicevic.plants.engine.Place
import com.kostavukicevic.plants.engine.WaterBalance
import com.kostavukicevic.plants.weather.HttpResponse
import com.kostavukicevic.plants.weather.HttpTransport
import com.kostavukicevic.plants.weather.InMemoryResponseStore
import com.kostavukicevic.plants.weather.MetNorway
import com.kostavukicevic.plants.weather.OpenMeteo
import com.kostavukicevic.plants.weather.WeatherService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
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
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Instant

/** An outdoor plant brought inside for a while: how it dries, its alerts, and how the move is stored and exported. */
class InsideTest {

    private val day0 = LocalDate(2026, 11, 20)
    private fun day(n: Int) = day0.plus(DatePeriod(days = n))

    private val balcony = PlaceEntity(id = 1, name = "Balcony", outdoor = true, latitude = 44.8167, longitude = 20.4589)
    private val livingRoom = PlaceEntity(id = 2, name = "Living room", outdoor = false, latitude = 44.8167, longitude = 20.4589, lightClass = "HIGH")
    private val places = listOf(balcony, livingRoom)

    private fun plant(id: Long, placeId: Long = 1, light: String? = null) =
        PlantEntity(id = id, name = "Plant $id", placeId = placeId, canopyWidthCm = 35.0, potVolumeL = 5.0, acquiredOn = day0.toString(), lightClass = light)

    /** Cold days and nights on the balcony, with rain on day 4. */
    private val weather = (0 until 30).map { n ->
        WeatherDayEntity(1, day(n).toString(), tMinC = -2.0, tMaxC = 4.0, precipitationMm = if (n == 4) 10.0 else 0.0, provider = "test", fetchedAtEpochMs = 0)
    }

    private fun ev(id: Long, plantId: Long, n: Int, type: String, placeId: Long? = null) =
        EventEntity(id = id, plantId = plantId, date = day(n).toString(), type = type, ranOutOfBottom = if (type == "WATERED") true else null, placeId = placeId)

    private fun status(p: PlantEntity, events: List<EventEntity>, today: Int, ps: List<PlaceEntity> = places, w: List<WeatherDayEntity> = weather) =
        Planner.status(p, ps.first { it.id == p.placeId }, events, w, emptyList(), null, day(today), ps)

    @Test
    fun insideItDriesAsAnIndoorPlantThereAndOutsideAsBeforeWithItsLearningUntouched() {
        // Watered fully on the day it comes in and on the day it goes out, so each stretch starts from a full pot.
        val moved = listOf(
            ev(1, 1, 0, "WATERED"), ev(2, 1, 3, "BROUGHT_IN", placeId = 2), ev(3, 1, 3, "WATERED"),
            ev(4, 1, 7, "TAKEN_OUT"), ev(5, 1, 7, "WATERED"),
        )
        val stayed = listOf(ev(1, 1, 0, "WATERED"), ev(3, 1, 3, "WATERED"), ev(5, 1, 7, "WATERED"))
        val indoor = plant(9, placeId = 2, light = "HIGH")
        val indoorEvents = listOf(ev(10, 9, 3, "WATERED"))

        // Before: the same as a plant that never moved.
        assertEquals(status(plant(1), stayed, 3).state.depletion, status(plant(1), moved, 3).state.depletion)

        // Inside, days 3 to 6: the same as an indoor plant in the living room, rain on day 4 or not.
        val inside = status(plant(1), moved, 7 - 1)
        assertEquals("Living room", inside.inside?.name)
        assertEquals(Place.Indoor(44.8167, LightClass.HIGH, roomTempC = 21.0), inside.engine.place)
        val k = inside.state.belief.k
        val today = inside.forecast.first()
        assertEquals(WaterBalance.dailyUseMl(status(indoor, indoorEvents, 6).engine, today, k), WaterBalance.dailyUseMl(inside.engine, today, k))
        val atSeven = status(plant(1), moved.filter { it.date < day(7).toString() }, 7)
        assertEquals(status(indoor, indoorEvents, 7).state.depletion, atSeven.state.depletion, 1e-12)
        assertNotEquals(status(plant(1), stayed, 7).state.depletion, atSeven.state.depletion)

        // After: outdoors again, the same as a plant that never moved.
        val after = status(plant(1), moved, 10)
        val never = status(plant(1), stayed, 10)
        assertNull(after.inside)
        assertEquals(never.engine, after.engine)
        assertEquals(never.state.depletion, after.state.depletion, 1e-12)
        // Neither the move nor the days inside changed what was learned.
        assertEquals(never.state.belief, after.state.belief)
    }

    @Test
    fun anAnswerInsideTeachesTheInsideKAndTheOutdoorKComesBackAsItWas() {
        // Two "dry" answers inside, a full watering between them: a plant that is not a fern needs two to use more water.
        val answers = listOf(
            EventEntity(id = 3, plantId = 1, date = day(2).toString(), type = "CHECK_IN", moisture = "DRY"),
            EventEntity(id = 6, plantId = 1, date = day(3).toString(), type = "CHECK_IN", moisture = "DRY"),
        )
        val outsideAnswer = EventEntity(id = 7, plantId = 1, date = day(6).toString(), type = "CHECK_IN", moisture = "OK")
        val stay = listOf(
            ev(1, 1, 0, "WATERED"), ev(2, 1, 1, "BROUGHT_IN", placeId = 2), answers[0], ev(8, 1, 2, "WATERED"), answers[1],
            ev(4, 1, 5, "TAKEN_OUT"),
        )
        val quiet = stay - answers.toSet()

        // Inside, the answers taught a K of its own, and only they count as what it learned from.
        val inside = status(plant(1), stay, 4)
        assertEquals(KContext.INDOOR, inside.state.kContext)
        assertTrue(inside.state.belief.k > 1.0, "inside K ${inside.state.belief.k}")
        assertEquals(setOf(3L, 6L), inside.answersHere)

        // Back outside, the outdoor K is the one it would have had without the answers, and the inside one waits.
        val after = status(plant(1), stay, 7)
        assertEquals(KContext.OUTDOOR, after.state.kContext)
        assertEquals(status(plant(1), quiet, 7).state.belief, after.state.belief)
        assertTrue(after.answersHere.isEmpty())
        assertEquals(setOf(7L), status(plant(1), stay + outsideAnswer, 7).answersHere)

        // Brought in again, it resumes the inside K.
        val again = status(plant(1), stay + ev(5, 1, 7, "BROUGHT_IN", placeId = 2), 7)
        assertEquals(after.state.parked, again.state.belief)
        assertEquals(after.state.belief, again.state.parked)
    }

    @Test
    fun takenOutOnTheDayItCameInLeavesThatDayOutside() {
        val sameDay = listOf(ev(1, 1, 0, "WATERED"), ev(2, 1, 2, "BROUGHT_IN", placeId = 2), ev(3, 1, 2, "TAKEN_OUT"))
        val stayed = listOf(ev(1, 1, 0, "WATERED"))
        assertEquals(status(plant(1), stayed, 5).state, status(plant(1), sameDay, 5).state)
        assertNull(status(plant(1), sameDay, 2).inside)
    }

    @Test
    fun broughtInsideTwiceTheLaterPlaceCounts() {
        val kitchen = PlaceEntity(id = 3, name = "Kitchen", outdoor = false, latitude = 44.8167, longitude = 20.4589)
        val events = listOf(ev(1, 1, 1, "BROUGHT_IN", placeId = 2), ev(2, 1, 2, "BROUGHT_IN", placeId = 3))
        assertEquals("Kitchen", status(plant(1), events, 3, places + kitchen).inside?.name)
    }

    @Test
    fun broughtInItPlansWithItsOwnLightOverTheLightItsSpotStored() {
        val dim = livingRoom.copy(lightClass = LightClass.LOW.name)
        val events = listOf(ev(1, 1, 0, "WATERED"), ev(2, 1, 1, "BROUGHT_IN", placeId = 2))
        val own = status(plant(1, light = LightClass.HIGH.name), events, 3, listOf(balcony, dim))
        assertEquals(LightClass.HIGH, (own.engine.place as Place.Indoor).lightClass)
        // A plant brought in before it had a light of its own keeps the light the spot stored then.
        val older = status(plant(1), events, 3, listOf(balcony, dim))
        assertEquals(LightClass.LOW, (older.engine.place as Place.Indoor).lightClass)
        assertNotEquals(older.state.depletion, own.state.depletion)
    }

    @Test
    fun aDeletedPlaceLeavesThePlantOutside() {
        val events = listOf(ev(1, 1, 0, "WATERED"), ev(2, 1, 2, "BROUGHT_IN", placeId = 2))
        val gone = status(plant(1), events, 5, listOf(balcony))
        assertNull(gone.inside)
        assertEquals(status(plant(1), events.take(1), 5).state, gone.state)
    }

    @Test
    fun anIndoorPlantIsNeverInside() {
        val events = listOf(ev(1, 9, 1, "BROUGHT_IN", placeId = 2))
        assertNull(status(plant(9, placeId = 2), events, 3).inside)
    }

    @Test
    fun aColdNightInsideRaisesNoAlertForItButStillForTheOtherPlantUntilItIsTakenOut() {
        // A plant that takes no less than 5 degC, and one cold night on day 6.
        val care = CareDb(
            schemaVersion = CareDb.SUPPORTED_SCHEMA, dataVersion = 1, sourceCommit = "test",
            archetypes = mapOf("tender" to Archetype("Tender", CareGroups(temperature = Temperature(minTempC = 5.0)))),
        )
        val w = weather.map { it.copy(tMinC = if (it.date == day(6).toString()) 0.0 else 8.0, tMaxC = 14.0) }
        fun status(id: Long, events: List<EventEntity>) =
            Planner.status(plant(id).copy(archetypeId = "tender"), balcony, events, w, emptyList(), care, day(5), places)

        val inside = listOf(ev(1, 1, 4, "BROUGHT_IN", placeId = 2))
        val a = status(1, inside)
        val b = status(2, emptyList())
        assertTrue(a.alerts.isEmpty())
        assertEquals(listOf(AlertType.COLD to day(6)), b.alerts.map { it.type to it.date })
        assertEquals(listOf(listOf(2L)), alertEvents(listOf(a, b), day(5)).map { e -> e.plants.map { it.id } })

        // Taken out on day 5: its alerts are raised again from that day.
        val out = status(1, inside + ev(2, 1, 5, "TAKEN_OUT"))
        assertEquals(listOf(AlertType.COLD to day(6)), out.alerts.map { it.type to it.date })
        assertEquals(listOf(listOf(1L, 2L)), alertEvents(listOf(out, b), day(5)).map { e -> e.plants.map { it.id }.sorted() })
    }

    // Garden: storing the move, and the export.

    private val dir = Files.createTempDirectory("inside-test")
    private val dbs = ArrayList<GardenDb>()
    private val prefs = ArrayList<Settings>()
    private val clock = Instant.parse("2026-11-23T08:00:00Z")

    @AfterTest fun close() { dbs.forEach { it.close() } }

    private fun garden(name: String, care: CareDb? = null, onCareRead: () -> Unit = {}): Garden {
        val db = Room.inMemoryDatabaseBuilder<GardenDb>()
            .setDriver(BundledSQLiteDriver())
            .setQueryCoroutineContext(Dispatchers.Default)
            .build().also { dbs += it }
        val settings = Settings(PreferenceDataStoreFactory.createWithPath { dir.resolve("$name.preferences_pb").toOkioPath() })
        prefs += settings
        val http = HttpTransport { _, _ -> HttpResponse(503, emptyMap(), "") }
        val om = OpenMeteo(http, InMemoryResponseStore(), { clock })
        val met = MetNorway(http, InMemoryResponseStore(), { clock }, "test", TimeZone.UTC)
        return Garden(db, settings, WeatherService(om, met, settings), om, { onCareRead(); care }, { clock }, { TimeZone.UTC }, dir.resolve("$name-photos").toFile())
    }

    /** An outdoor plant, and the indoor place's id. */
    private suspend fun Garden.seed(): Pair<Long, Long> {
        val out = savePlace(balcony.copy(id = 0))
        val inPlace = savePlace(livingRoom.copy(id = 0))
        return savePlant(plant(0, placeId = out)) to inPlace
    }

    @Test
    fun bringingInsideIsStoredAndTakingOutEndsIt() = runTest {
        val g = garden("store")
        val (plantId, inPlace) = g.seed()
        g.broughtInside(plantId, inPlace)
        assertEquals("Living room", g.status(plantId)?.inside?.name)
        g.takenOut(plantId)
        assertNull(g.status(plantId)?.inside)
        assertEquals(listOf("BROUGHT_IN" to inPlace, "TAKEN_OUT" to null), dbs.last().dao().events(plantId).map { it.type to it.placeId })
    }

    @Test
    fun onlyAnOutdoorPlantGoesInsideAndOnlyToAnIndoorPlace() = runTest {
        val g = garden("refuse")
        val (plantId, inPlace) = g.seed()
        val outPlace = g.plant(plantId)!!.placeId
        assertFailsWith<IllegalArgumentException> { g.broughtInside(plantId, outPlace) }
        val indoorPlant = g.savePlant(plant(0, placeId = inPlace))
        assertFailsWith<IllegalArgumentException> { g.broughtInside(indoorPlant, inPlace) }
        assertTrue(dbs.last().dao().allEvents().isEmpty())
    }

    @Test
    fun anExportRoundTripsAPlantThatIsInside() = runTest {
        val a = garden("v4-a")
        val (plantId, inPlace) = a.seed()
        a.broughtInside(plantId, inPlace)
        val exported = a.exportJson("0.1.0")
        assertTrue("\"version\": 6" in exported)

        val b = garden("v4-b")
        b.importJson(exported)
        assertEquals(exported, b.exportJson("0.1.0"))
        assertEquals("Living room", b.status(plantId)?.inside?.name)
    }

    @Test
    fun aVersionThreeExportStillImportsWithNoPlantInside() = runTest {
        val a = garden("v3-a")
        val (plantId, _) = a.seed()
        a.watered(plantId, ranOutOfBottom = true)
        val v3 = a.exportJson("0.1.0").replace("\"version\": 6", "\"version\": 3")

        val b = garden("v3-b")
        b.importJson(v3)
        assertEquals(listOf("WATERED"), dbs.last().dao().events(plantId).map { it.type })
        assertNull(b.status(plantId)?.inside)
    }

    @Test
    fun aVersionThreeExportCannotBringAPlantInside() = runTest {
        val a = garden("v3-bad-a")
        val (plantId, inPlace) = a.seed()
        a.broughtInside(plantId, inPlace)
        val v3 = a.exportJson("0.1.0").replace("\"version\": 6", "\"version\": 3")
        assertFailsWith<IllegalArgumentException> { garden("v3-bad-b").importJson(v3) }
    }

    @Test
    fun givenAnotherPlaceItIsTakenOutAndStaysOut() = runTest {
        val g = garden("replaced")
        val (plantId, inPlace) = g.seed()
        val balconyId = g.plant(plantId)!!.placeId
        g.broughtInside(plantId, inPlace)
        val terrace = g.savePlace(balcony.copy(id = 0, name = "Terrace"))
        g.savePlant(g.plant(plantId)!!.copy(placeId = terrace))
        assertNull(g.status(plantId)?.inside)
        // Back to the balcony: still outside.
        g.savePlant(g.plant(plantId)!!.copy(placeId = balconyId))
        assertNull(g.status(plantId)?.inside)
        assertEquals(listOf("BROUGHT_IN", "TAKEN_OUT"), dbs.last().dao().events(plantId).map { it.type })
        // An edit that keeps the place stores nothing.
        g.broughtInside(plantId, inPlace)
        g.savePlant(g.plant(plantId)!!.copy(name = "Renamed"))
        assertEquals("Living room", g.status(plantId)?.inside?.name)
    }

    /** An export of one outdoor plant brought into the indoor place, with [edit] applied to its JSON. */
    private suspend fun insideExport(name: String, edit: (String) -> String): Pair<Long, String> {
        val a = garden(name)
        val (plantId, inPlace) = a.seed()
        a.broughtInside(plantId, inPlace)
        return plantId to edit(a.exportJson("0.1.0"))
    }

    @Test
    fun anImportedMoveIntoAnOutdoorPlaceCountsAsOutside() = runTest {
        // The living room marked outdoor in the file.
        val (plantId, json) = insideExport("into-outdoor") { it.replace("\"name\": \"Living room\",\n            \"outdoor\": false", "\"name\": \"Living room\",\n            \"outdoor\": true") }
        assertTrue("\"name\": \"Living room\",\n            \"outdoor\": true" in json)
        val b = garden("into-outdoor-b")
        b.importJson(json)
        assertEquals(listOf("BROUGHT_IN" to null), dbs.last().dao().events(plantId).map { it.type to it.placeId })
        assertNull(b.status(plantId)?.inside)
    }

    @Test
    fun anImportedMoveOfAnIndoorPlantCountsAsOutside() = runTest {
        // The balcony marked indoor in the file, so the plant is an indoor one.
        val (plantId, json) = insideExport("indoor-plant") { it.replace("\"name\": \"Balcony\",\n            \"outdoor\": true", "\"name\": \"Balcony\",\n            \"outdoor\": false") }
        assertTrue("\"name\": \"Balcony\",\n            \"outdoor\": false" in json)
        val b = garden("indoor-plant-b")
        b.importJson(json)
        assertEquals(listOf("BROUGHT_IN" to null), dbs.last().dao().events(plantId).map { it.type to it.placeId })
        assertNull(b.status(plantId)?.inside)
    }

    @Test
    fun anImportedPlaceOnAnotherEventIsRefused() = runTest {
        val (_, json) = insideExport("taken-out-place") { it.replace("\"type\": \"BROUGHT_IN\"", "\"type\": \"TAKEN_OUT\"") }
        assertTrue("\"type\": \"TAKEN_OUT\"" in json)
        assertFailsWith<IllegalArgumentException> { garden("taken-out-place-b").importJson(json) }
    }

    @Test
    fun anImportedMoveIntoAPlaceNotInTheFileCountsAsOutside() = runTest {
        val a = garden("gone-a")
        val (plantId, inPlace) = a.seed()
        a.broughtInside(plantId, inPlace)
        // The indoor place was deleted after the plant went in, as older versions allowed.
        dbs.last().dao().deletePlaceFully(inPlace)
        assertNull(a.status(plantId)?.inside)

        val b = garden("gone-b")
        b.importJson(a.exportJson("0.1.0"))
        assertEquals(listOf("BROUGHT_IN" to null), dbs.last().dao().events(plantId).map { it.type to it.placeId })
        assertNull(b.status(plantId)?.inside)
    }

    @Test
    fun aSpotWithAPlantInsideForTheWinterIsInUseUntilThePlantIsOutMovedOrDeleted() = runTest {
        val g = garden("in-use")
        val (plantId, inPlace) = g.seed()
        val kitchen = g.savePlace(livingRoom.copy(id = 0, name = "Kitchen"))
        g.broughtInside(plantId, inPlace)
        assertFalse(g.deletePlace(inPlace))
        assertEquals("Living room", g.status(plantId)?.inside?.name)
        // A plant of its own and the one inside are both named.
        val own = g.savePlant(plant(0, placeId = inPlace).copy(name = "Aloe"))
        assertEquals(listOf("Aloe", "Plant 0"), g.placeUsers()[inPlace]?.map { it.name })
        g.deletePlant(own)

        // Moved to another spot: only the later one is in use.
        g.broughtInside(plantId, kitchen)
        assertTrue(g.deletePlace(inPlace))
        assertFalse(g.deletePlace(kitchen))

        // Out again, though it was inside once.
        g.takenOut(plantId)
        assertTrue(g.deletePlace(kitchen))

        val hall = g.savePlace(livingRoom.copy(id = 0, name = "Hall"))
        g.broughtInside(plantId, hall)
        assertFalse(g.deletePlace(hall))
        g.deletePlant(plantId)
        assertTrue(g.deletePlace(hall))
    }

    @Test
    fun aSpotOrPlantDeletedWhileThePlantIsBroughtInGetsNoMove() = runTest {
        for (deletePlant in listOf(false, true)) {
            var meanwhile: (suspend () -> Unit)? = null
            // The care data is read by the cold-night replay, part way through broughtInside: the delete lands there.
            val g = garden("meanwhile-$deletePlant", tender) {
                val delete = meanwhile ?: return@garden
                meanwhile = null
                runBlocking { delete() }
            }
            val (plantId, inPlace) = g.coldSeed(6)
            var deleted = false
            meanwhile = {
                if (deletePlant) g.deletePlant(plantId) else assertTrue(g.deletePlace(inPlace))
                deleted = true
            }
            assertFailsWith<IllegalArgumentException> { g.broughtInside(plantId, inPlace) }
            assertTrue(deleted)
            assertTrue(dbs.last().dao().events(plantId).none { it.type == "BROUGHT_IN" })
            assertEquals(emptySet(), prefs.last().coldStays.first())
        }
    }

    // Cold stays: a plant brought in while a cold event names it, and when it may go back out (D110).

    /** A plant that takes no less than 5 degC, as in the alert test above. */
    private val tender = CareDb(
        schemaVersion = CareDb.SUPPORTED_SCHEMA, dataVersion = 1, sourceCommit = "test",
        archetypes = mapOf("tender" to Archetype("Tender", CareGroups(temperature = Temperature(minTempC = 5.0)))),
    )

    /** The garden's own morning: 09:00 UTC on the day. */
    private val morning: (PlaceEntity, LocalDate) -> Instant = { _, d -> Instant.parse("${d}T09:00:00Z") }

    /** A tender plant on the balcony with cold nights ending on [cold] (days from day0), and the indoor place's id. */
    private suspend fun Garden.coldSeed(vararg cold: Int): Pair<Long, Long> {
        val out = savePlace(balcony.copy(id = 0))
        val inPlace = savePlace(livingRoom.copy(id = 0))
        dbs.last().dao().upsertWeather(weather.mapIndexed { n, w -> w.copy(placeId = out, tMinC = if (n in cold) 0.0 else 8.0, tMaxC = 14.0) })
        return savePlant(plant(0, placeId = out).copy(archetypeId = "tender")) to inPlace
    }

    private suspend fun Garden.stays() = coldStays(statuses(), morning)

    @Test
    fun broughtInForAColdNightItMayGoOutTheMorningAfterIt() = runTest {
        // Today is day 3; the cold nights end on days 4 and 5.
        val g = garden("stay", tender)
        val (plantId, inPlace) = g.coldSeed(4, 5)
        val event = g.broughtInside(plantId, inPlace)
        assertEquals(listOf(plantId to Instant.parse("${day(5)}T09:00:00Z")), g.stays().map { it.plant.id to it.outAt })
        assertEquals(event, g.stays().single().event)
        assertEquals("Living room", g.stays().single().inside.name)
        assertEquals("Balcony", g.stays().single().place.name)
        assertTrue(g.takeOuts(g.statuses(), morning).isEmpty())

        // Taken out: the stay is over and forgotten.
        g.takenOut(plantId)
        assertTrue(g.stays().isEmpty())
        g.broughtInside(plantId, inPlace).also { g.takenOut(plantId) }
        assertTrue(g.stays().isEmpty())
    }

    @Test
    fun withTheLastColdNightEndingThisMorningItMayGoOutFromThisMorning() = runTest {
        val g = garden("stay-today", tender)
        val (plantId, inPlace) = g.coldSeed(3)
        g.broughtInside(plantId, inPlace)
        // 08:00 is before the 09:00 morning: not yet.
        assertEquals(Instant.parse("${day(3)}T09:00:00Z"), g.stays().single().outAt)
        assertTrue(g.takeOuts(g.statuses(), morning).isEmpty())
        val early: (PlaceEntity, LocalDate) -> Instant = { _, d -> Instant.parse("${d}T07:00:00Z") }
        assertEquals(listOf(plantId), g.takeOuts(g.statuses(), early).map { it.plant.id })
    }

    @Test
    fun withNoForecastForTheComingNightThereIsNoTakeOutUntilOneShowsTheColdHasPassed() = runTest {
        val g = garden("no-forecast", tender)
        val (plantId, inPlace) = g.coldSeed(3)
        g.broughtInside(plantId, inPlace)
        val out = g.status(plantId)!!.place.id
        // The forecast is gone (a failed fetch, a cleared cache): nothing says the cold has passed.
        dbs.last().dao().deleteWeatherAt(out)
        assertTrue(g.stays().isEmpty())
        assertTrue(g.takeOuts(g.statuses(), morning).isEmpty())
        // A new forecast with no cold night ahead: the stay was kept and may end this morning.
        dbs.last().dao().upsertWeather(weather.map { it.copy(placeId = out, tMinC = 8.0, tMaxC = 14.0) })
        assertEquals(listOf(plantId to Instant.parse("${day(3)}T09:00:00Z")), g.stays().map { it.plant.id to it.outAt })
    }

    @Test
    fun broughtInWithNoColdEventAheadItGetsNoTakeOutPrompt() = runTest {
        val g = garden("no-cold", tender)
        val (plantId, inPlace) = g.coldSeed()
        g.broughtInside(plantId, inPlace)
        assertEquals("Living room", g.status(plantId)?.inside?.name)
        assertTrue(g.stays().isEmpty())
    }

    @Test
    fun oneTapGoesToTheLastIndoorPlaceOrTheOnlyOne() = runTest {
        val g = garden("last-place")
        val (plantId, inPlace) = g.seed()
        // One indoor place: that one.
        assertEquals(inPlace, g.lastIndoorPlace(plantId)?.id)
        // Two, and the plant never went in: unknown.
        val kitchen = g.savePlace(livingRoom.copy(id = 0, name = "Kitchen"))
        assertNull(g.lastIndoorPlace(plantId))
        // The one it went to last.
        g.broughtInside(plantId, kitchen)
        g.takenOut(plantId)
        assertEquals(kitchen, g.lastIndoorPlace(plantId)?.id)
        // That place deleted: the only one left.
        assertTrue(g.deletePlace(kitchen))
        assertEquals(inPlace, g.lastIndoorPlace(plantId)?.id)
    }
}
