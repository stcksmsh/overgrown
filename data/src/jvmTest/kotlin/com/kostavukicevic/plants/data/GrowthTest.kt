// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.data

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import com.kostavukicevic.plants.caredb.Season
import com.kostavukicevic.plants.engine.Engine
import com.kostavukicevic.plants.weather.HttpResponse
import com.kostavukicevic.plants.weather.HttpTransport
import com.kostavukicevic.plants.weather.InMemoryResponseStore
import com.kostavukicevic.plants.weather.MetNorway
import com.kostavukicevic.plants.weather.OpenMeteo
import com.kostavukicevic.plants.weather.WeatherService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import okio.Path.Companion.toOkioPath
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

/** A plant's width as dated history (D171): the replay, the stored widths, what an edit of the width means, and when it is asked for. */
class GrowthTest {

    private val dir = Files.createTempDirectory("growth-test")
    private val db = Room.inMemoryDatabaseBuilder<GardenDb>()
        .setDriver(BundledSQLiteDriver())
        .setQueryCoroutineContext(Dispatchers.Default)
        .build()
    private var clock = Instant.parse("2026-06-30T08:00:00Z")
    private val garden = run {
        val http = HttpTransport { _, _ -> HttpResponse(503, emptyMap(), "") }
        val settings = Settings(PreferenceDataStoreFactory.createWithPath { dir.resolve("s.preferences_pb").toOkioPath() })
        val om = OpenMeteo(http, InMemoryResponseStore(), { clock })
        val met = MetNorway(http, InMemoryResponseStore(), { clock }, "test", TimeZone.UTC)
        Garden(db, settings, WeatherService(om, met, settings), om, { null }, { clock }, { TimeZone.UTC }, dir.resolve("photos").toFile())
    }

    @AfterTest fun close() = db.close()

    // ---- The replay -------------------------------------------------------------------------

    private val day0 = LocalDate(2026, 5, 1)
    private fun day(n: Int) = day0.plus(DatePeriod(days = n))

    private val room = PlaceEntity(id = 1, name = "Room", outdoor = false, latitude = 44.8, longitude = 20.5)
    private val balcony = PlaceEntity(id = 2, name = "Balcony", outdoor = true, latitude = 44.8, longitude = 20.5)
    private val weather = (0 until 60).map { n ->
        WeatherDayEntity(2, day(n).toString(), tMinC = 12.0, tMaxC = 24.0, precipitationMm = 0.0, provider = "test", fetchedAtEpochMs = 0)
    }

    /** As stored after growing from 20 to 40 cm on day [GROWN]. */
    private val grown = PlantEntity(
        id = 1, name = "Fern", placeId = 1, canopyWidthCm = 40.0, startWidthCm = 20.0, potVolumeL = 5.0, acquiredOn = day0.toString(), lightClass = "MEDIUM",
    )
    private val never = grown.copy(canopyWidthCm = 20.0, startWidthCm = null)

    /** A soil answer and a full watering every ten days, so K is learned before and after the growth. */
    private val care = (1..5).flatMap { i ->
        listOf(
            EventEntity(id = i * 10L, plantId = 1, date = day(i * 10 - 2).toString(), type = "CHECK_IN", moisture = "DRY"),
            EventEntity(id = i * 10L + 1, plantId = 1, date = day(i * 10 - 2).toString(), type = "WATERED", ranOutOfBottom = true),
        )
    }

    private fun sized(id: Long, n: Int, width: Double) = EventEntity(id = id, plantId = 1, date = day(n).toString(), type = "SIZED", widthCm = width)

    private fun status(p: PlantEntity, events: List<EventEntity>, today: Int) = Planner.status(
        p, if (p.placeId == 1L) room else balcony, events.sortedWith(compareBy({ it.date }, { it.id })), weather, emptyList(), null, day(today), listOf(room, balcony),
    )

    /** The water the plan says the plant uses on its today. */
    private fun PlantStatus.useMl() = Engine.predictedUseMl(engine, state, forecast.first())

    @Test
    fun growthCountsFromItsOwnDayAndLeavesEveryDayBeforeItAsItWas() {
        for (placeId in listOf(1L, 2L)) {
            val before = never.copy(placeId = placeId)
            val after = grown.copy(placeId = placeId)
            val events = care + sized(100, GROWN, 40.0)
            // The plant as stored now, wide, replayed to each earlier day.
            for (n in 1 until GROWN) {
                val was = status(before, care, n)
                val now = status(after, events, n)
                assertEquals(was.useMl(), now.useMl(), "use on day $n in place $placeId")
                assertEquals(was.state, now.state, "state on day $n in place $placeId")
            }
            val was = status(before, care, GROWN)
            val now = status(after, events, GROWN)
            assertNotEquals(1.0, was.state.belief.k, "K was learned before the growth")
            // The days before it teach the same K, so the use rises with the width.
            assertEquals(was.state.belief, now.state.belief)
            assertEquals(was.state.depletion, now.state.depletion)
            for (n in GROWN..GROWN + 5) {
                val wide = status(after, events, n).useMl()
                val narrow = status(before, care, n).useMl()
                assertTrue(wide > narrow, "day $n in place $placeId: grown $wide, not grown $narrow")
            }
        }
    }

    @Test
    fun theLaterOfTwoWidthsOnOneDayCounts() {
        val twice = care + sized(100, GROWN, 60.0) + sized(101, GROWN, 40.0)
        val once = care + sized(101, GROWN, 40.0)
        assertEquals(status(grown, once, GROWN + 5).state, status(grown, twice, GROWN + 5).state)
        assertEquals(40.0, status(grown, twice, GROWN).engine.canopyWidthCm)
    }

    @Test
    fun theWidthAppliesInsideAndOutside() {
        val p = grown.copy(placeId = 2)
        val stay = listOf(EventEntity(id = 1, plantId = 1, date = day(5).toString(), type = "BROUGHT_IN", placeId = 1), sized(2, 7, 40.0))
        assertEquals(20.0, status(p, stay, 6).engine.canopyWidthCm)
        val inside = status(p, stay, 8)
        assertEquals("Room" to 40.0, inside.inside?.name to inside.engine.canopyWidthCm)
        val out = status(p, stay + EventEntity(id = 3, plantId = 1, date = day(9).toString(), type = "TAKEN_OUT"), 10)
        assertEquals(null to 40.0, out.inside to out.engine.canopyWidthCm)
    }

    @Test
    fun aWidthFromBeforeTheAcquiredDayStillCounts() {
        // The edit form can move the acquired day past an entry; the replay then starts after it.
        val p = grown.copy(acquiredOn = day(20).toString())
        assertEquals(40.0, status(p, listOf(sized(1, 10, 40.0)), 25).engine.canopyWidthCm)
    }

    // ---- The stored widths ------------------------------------------------------------------

    private suspend fun stored(): Long {
        val placeId = garden.savePlace(room.copy(id = 0))
        return garden.savePlant(PlantEntity(name = "Fern", placeId = placeId, canopyWidthCm = 20.0, potVolumeL = 5.0, acquiredOn = "2026-05-01"))
    }

    private suspend fun widths(id: Long) = garden.plant(id)!!.let { it.startWidthCm to it.canopyWidthCm }
    private suspend fun sizes(id: Long) = garden.events(id).first().filter { it.type == "SIZED" }.reversed().map { it.date to it.widthCm }
    private suspend fun event(id: Long) = db.dao().event(id)!!

    @Test
    fun aNewWidthIsStoredForTodayWithTheOneBeforeItKept() = runTest {
        val p = stored()
        assertEquals(null to 20.0, widths(p))
        garden.sized(p, 20.0) // Not grown is an answer too.
        assertEquals(20.0 to 20.0, widths(p))
        clock = Instant.parse("2026-08-20T08:00:00Z")
        garden.sized(p, 30.0)
        assertEquals(20.0 to 30.0, widths(p))
        assertEquals(listOf<Pair<String, Double?>>("2026-06-30" to 20.0, "2026-08-20" to 30.0), sizes(p))
        assertEquals(30.0, garden.status(p)!!.engine.canopyWidthCm)
    }

    @Test
    fun deletingAWidthGoesBackToTheOneBeforeAndAtLastToTheStart() = runTest {
        val p = stored()
        val first = garden.sized(p, 30.0)
        clock = Instant.parse("2026-08-20T08:00:00Z")
        val second = garden.sized(p, 40.0)

        garden.deleteEvent(second)
        assertEquals(20.0 to 30.0, widths(p))
        garden.deleteEvent(first)
        assertEquals(null to 20.0, widths(p))
        assertEquals(20.0, garden.status(p)!!.engine.canopyWidthCm)
    }

    @Test
    fun redatingAWidthMakesTheNewestDayCount() = runTest {
        val p = stored()
        val first = garden.sized(p, 30.0)
        clock = Instant.parse("2026-08-20T08:00:00Z")
        val second = garden.sized(p, 40.0)

        garden.updateEvent(event(second).copy(date = "2026-06-01"))
        assertEquals(20.0 to 30.0, widths(p))
        // On one day the later entry counts, here the second.
        garden.updateEvent(event(first).copy(date = "2026-06-01"))
        assertEquals(20.0 to 40.0, widths(p))
        assertEquals(40.0, garden.status(p)!!.engine.canopyWidthCm)
    }

    @Test
    fun twoWidthsOnOneDayKeepTheLater() = runTest {
        val p = stored()
        garden.sized(p, 50.0)
        val later = garden.sized(p, 30.0)
        assertEquals(20.0 to 30.0, widths(p))
        garden.deleteEvent(later)
        assertEquals(20.0 to 50.0, widths(p))
    }

    @Test
    fun anEditBeforeAnyGrowthCorrectsTheWholeHistory() = runTest {
        val p = stored()
        garden.savePlant(garden.plant(p)!!.copy(canopyWidthCm = 25.0))
        assertEquals(null to 25.0, widths(p))
        assertTrue(sizes(p).isEmpty())
        garden.sized(p, 35.0)
        assertEquals(25.0 to 35.0, widths(p))
    }

    @Test
    fun anEditAfterGrowthCorrectsTheNewestWidthFromItsOwnDay() = runTest {
        val p = stored()
        garden.sized(p, 30.0)
        clock = Instant.parse("2026-08-20T08:00:00Z")
        garden.sized(p, 40.0)
        clock = Instant.parse("2026-08-25T08:00:00Z")

        // The start width is the history's: a caller that lost it does not clear it.
        garden.savePlant(garden.plant(p)!!.copy(canopyWidthCm = 36.0, startWidthCm = null))
        assertEquals(20.0 to 36.0, widths(p))
        assertEquals(listOf<Pair<String, Double?>>("2026-06-30" to 30.0, "2026-08-20" to 36.0), sizes(p))

        // An edit of something else leaves the widths alone.
        garden.savePlant(garden.plant(p)!!.copy(name = "Fern 2"))
        assertEquals(20.0 to 36.0, widths(p))
        assertEquals(listOf<Pair<String, Double?>>("2026-06-30" to 30.0, "2026-08-20" to 36.0), sizes(p))
    }

    /**
     * Runs [write] with a growth answer of 30 cm arriving right after [write] has read the plant, the order that lost
     * half of the answer. In one transaction the answer waits for [write]; else it is stored within the timeout.
     */
    private suspend fun withGrowthMeanwhile(plantId: Long, write: suspend () -> Unit) {
        val real = db.dao()
        var answer: Deferred<Long>? = null
        val field = Garden::class.java.getDeclaredField("dao").apply { isAccessible = true }
        field.set(garden, object : GardenDao by real {
            override suspend fun plant(id: Long): PlantEntity? = real.plant(id).also {
                if (answer == null) {
                    // A scope of its own, so the answer does not join the transaction it must stay out of.
                    val growth = CoroutineScope(Dispatchers.Default).async { garden.sized(plantId, 30.0) }
                    answer = growth
                    withContext(Dispatchers.Default) { withTimeoutOrNull(1.seconds) { growth.join() } }
                }
            }
        })
        write()
        answer!!.await()
        field.set(garden, real)
        assertEquals(20.0 to 30.0, widths(plantId))
        assertEquals(listOf<Pair<String, Double?>>("2026-06-30" to 30.0), sizes(plantId))
    }

    @Test
    fun aGrowthAnswerDuringASaveIsKeptWhole() = runTest {
        val p = stored()
        val edited = garden.plant(p)!!.copy(name = "Fern 2")
        withGrowthMeanwhile(p) { garden.savePlant(edited) }
        assertEquals("Fern 2", garden.plant(p)!!.name)
    }

    @Test
    fun aSaveThatKeepsTheWidthDoesNotCorrectAGrowthAnswer() = runTest {
        val p = stored()
        val readBefore = garden.plant(p)!!
        garden.sized(p, 30.0)
        garden.savePlant(readBefore.copy(name = "Fern 2"), keepWidth = true)
        assertEquals("Fern 2", garden.plant(p)!!.name)
        assertEquals(20.0 to 30.0, widths(p))
        assertEquals(listOf<Pair<String, Double?>>("2026-06-30" to 30.0), sizes(p))
    }

    @Test
    fun aGrowthAnswerDuringARepotIsKeptWhole() = runTest {
        val p = stored()
        withGrowthMeanwhile(p) { garden.repotted(p) }
        assertEquals("2026-06-30", garden.plant(p)!!.lastRepotOn)
    }

    @Test
    fun aGrowthAnswerWhileARepotIsDeletedIsKeptWhole() = runTest {
        val p = stored()
        garden.repotted(p)
        val repot = garden.events(p).first().single().id
        withGrowthMeanwhile(p) { garden.deleteEvent(repot) }
        assertEquals(null, garden.plant(p)!!.lastRepotOn)
    }

    @Test
    fun aWidthThatIsNotAPositiveNumberIsRefused() = runTest {
        val p = stored()
        for (bad in listOf(0.0, -5.0, Double.NaN, Double.POSITIVE_INFINITY)) {
            assertFailsWith<IllegalArgumentException> { garden.sized(p, bad) }
            assertFailsWith<IllegalArgumentException> { garden.savePlant(garden.plant(p)!!.copy(canopyWidthCm = bad)) }
        }
        assertFailsWith<IllegalArgumentException> { garden.sized(p + 1, 30.0) }
        assertEquals(null to 20.0, widths(p))
        assertTrue(db.dao().allEvents().isEmpty())
    }

    // ---- When the question is asked (D173) --------------------------------------------------

    private val june = LocalDate(2026, 6, 30)
    private fun LocalDate.before(days: Int) = minus(DatePeriod(days = days))

    /** A plant added [days] days before [on]. */
    private fun waiting(days: Int, on: LocalDate = june, name: String = "Fern", id: Long = 1) =
        GrowthFacts(never.copy(id = id, name = name, acquiredOn = "2025-01-01", addedOn = on.before(days).toString()), room, season = null)

    private fun asks(f: GrowthFacts, on: LocalDate = june) = Planner.growthQuestion(listOf(f), on) != null

    @Test
    fun aPlantIsAskedAboutFromThe56thDayAfterItsLastWidth() {
        assertEquals(false to true, asks(waiting(55)) to asks(waiting(56)))
        // A width since then starts the count again.
        val old = waiting(300)
        assertEquals(false to true, asks(old.copy(lastSized = june.before(55))) to asks(old.copy(lastSized = june.before(56))))
        // Moved before the day the plant was added, a width does not bring the question forward.
        assertEquals(false, asks(waiting(55).copy(lastSized = june.before(100))))
        // A plant from before the added day was kept counts from the day it was acquired.
        fun acquired(days: Int) = waiting(0).let { it.copy(plant = it.plant.copy(addedOn = null, acquiredOn = june.before(days).toString())) }
        assertEquals(false to true, asks(acquired(55)) to asks(acquired(56)))
    }

    /** The months of 2026 the question is asked in, on the 1st and the last day alike. */
    private fun askedMonths(latitude: Double, months: List<Int>?): List<Int> = (1..12).filter { m ->
        val first = LocalDate(2026, m, 1)
        val last = first.plus(DatePeriod(months = 1)).before(1)
        val (a, b) = listOf(first, last).map { on ->
            asks(waiting(200, on).copy(place = room.copy(latitude = latitude), season = Season(feedingMonthsNorthernHemisphere = months)), on)
        }
        assertEquals(a, b, "month $m")
        a
    }

    @Test
    fun aPlantIsAskedAboutInItsFeedingMonthsElseFromAprilToSeptember() {
        assertEquals(listOf(3, 4, 10), askedMonths(44.8, listOf(3, 4, 10)))
        assertEquals((4..9).toList(), askedMonths(44.8, null))
        assertEquals((4..9).toList(), askedMonths(44.8, emptyList()))
        assertEquals(true, asks(waiting(200).copy(season = null)))
        assertEquals(false, asks(waiting(200, day0.before(60)).copy(season = null), day0.before(60)))
    }

    @Test
    fun southOfTheEquatorTheSeasonIsSixMonthsLater() {
        assertEquals(listOf(4, 9, 10), askedMonths(-34.6, listOf(3, 4, 10)))
        assertEquals(listOf(1, 2, 3, 10, 11, 12), askedMonths(-34.6, null))
        assertEquals(listOf(1, 2, 3, 10, 11, 12), askedMonths(-34.6, emptyList()))
    }

    @Test
    fun notNowHoldsTheQuestionFor14Days() {
        val f = waiting(200)
        assertEquals(false to true, asks(f.copy(notNow = june.before(13))) to asks(f.copy(notNow = june.before(14))))
    }

    @Test
    fun aPlantThatNeedsWaterOrACheckTodayIsNotAskedAbout() {
        assertEquals(false, asks(waiting(200).copy(asked = true)))
    }

    @Test
    fun theLongestWaitIsAskedFirstThenByNameAndOnlyOneADay() {
        val fern = waiting(100, name = "Fern", id = 1)
        val aloe = waiting(80, name = "Aloe", id = 2)
        val ivy = waiting(200, name = "Ivy", id = 3).copy(lastSized = june.before(100))
        fun first(vararg f: GrowthFacts) = Planner.growthQuestion(f.toList(), june)?.name
        assertEquals("Fern", first(aloe, ivy, fern))
        assertEquals("Ivy", first(aloe, ivy, fern.copy(notNow = june.before(3))))
        assertEquals("Ivy", first(aloe, ivy, fern.copy(asked = true)))
        // An answer or "Not now" today is the day's one, also for the plants after it.
        assertEquals(null, first(aloe, ivy, fern.copy(lastSized = june)))
        assertEquals(null, first(aloe, ivy, fern.copy(notNow = june)))
        assertEquals("Ivy", first(aloe, ivy, fern.copy(lastSized = june.before(1))))
    }

    @Test
    fun theGardenAsksFromWhatIsStoredAndAnImportForgetsNotNow() = runTest {
        val placeId = garden.savePlace(room.copy(id = 0))
        suspend fun add(name: String) = garden.savePlant(PlantEntity(name = name, placeId = placeId, canopyWidthCm = 20.0, potVolumeL = 5.0, acquiredOn = "2026-01-01"))
        clock = Instant.parse("2026-04-01T08:00:00Z")
        val ivy = add("Ivy")
        val fern = add("Fern")
        fun on(day: String) { clock = Instant.parse("${day}T08:00:00Z") }
        suspend fun asked(needsWater: Set<Long> = emptySet()) = garden.growthQuestion(needsWater)?.name

        on("2026-05-26")
        assertEquals(null, asked())
        on("2026-05-27")
        assertEquals("Fern", asked())
        assertEquals("Ivy", asked(setOf(fern)))
        val answer = garden.sized(fern, 30.0)
        assertEquals(null, asked())
        garden.deleteEvent(answer)
        assertEquals(20.0, garden.growthQuestion(emptySet())!!.canopyWidthCm)

        garden.growthNotNow(fern)
        assertEquals(null, asked())
        on("2026-05-28")
        assertEquals("Ivy", asked())
        garden.sized(ivy, 20.0)
        on("2026-06-09")
        assertEquals(null, asked())
        val export = garden.exportJson("test")
        garden.importJson(export)
        assertEquals("Fern", asked())
        // Put off again after the import, for the full time.
        garden.growthNotNow(fern)
        on("2026-06-22")
        assertEquals(null, asked())
        on("2026-06-23")
        assertEquals("Fern", asked())
    }

    private companion object {
        const val GROWN = 30
    }
}
