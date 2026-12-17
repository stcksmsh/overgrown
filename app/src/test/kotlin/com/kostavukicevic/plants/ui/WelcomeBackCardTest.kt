// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.ui

import androidx.activity.ComponentActivity
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.kostavukicevic.plants.Graph
import com.kostavukicevic.plants.R
import com.kostavukicevic.plants.Texts
import com.kostavukicevic.plants.data.AlertEvent
import com.kostavukicevic.plants.data.AlertKind
import com.kostavukicevic.plants.data.AwayPeriod
import com.kostavukicevic.plants.data.ClimatologyEntity
import com.kostavukicevic.plants.data.GardenDb
import com.kostavukicevic.plants.data.PlantEntity
import com.kostavukicevic.plants.data.WeatherDayEntity
import com.kostavukicevic.plants.notify.Homecoming
import com.kostavukicevic.plants.notify.WelcomeBack
import com.kostavukicevic.plants.ui.theme.OvergrownTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.daysUntil
import kotlinx.datetime.plus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

/** "Welcome back" on the real Today screen, on the return day of a trip and after it. */
@RunWith(RobolectricTestRunner::class)
class WelcomeBackCardTest {

    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(RegisterHostActivity()).around(compose)

    private lateinit var g: Graph
    private lateinit var db: GardenDb
    private var now: Instant = PLANT_TEST_NOW

    /** Today, or another screen in its place while [shown] is false. */
    private var shown by mutableStateOf(true)
    private var opened: Long? = null

    private fun s(id: Int, vararg args: Any) = compose.activity.getString(id, *args)
    private fun title(nights: Int) = compose.activity.resources.getQuantityString(R.plurals.back_title, nights, nights)
    private fun day(n: Int) = TODAY.plus(DatePeriod(days = n))

    /** A garden on Tuesday 24 November 2026, with no trip stored. */
    private fun garden() {
        fixedClockGraph({ now }).let { (graph, d) -> g = graph; db = d }
        runBlocking { g.settings.clearAway() }
    }

    /** A plant in [placeId] added to the app on [added], never watered since it was acquired in January. */
    private fun plant(name: String, placeId: Long, added: LocalDate, archetype: String? = null) = runBlocking {
        db.dao().upsertPlant(
            PlantEntity(name = name, placeId = placeId, archetypeId = archetype, canopyWidthCm = 20.0, potVolumeL = 2.0, acquiredOn = "2026-01-01", addedOn = added.toString()),
        )
    }

    /** Saves a trip as on the day before [leave], as it would be, and returns to today. */
    private fun trip(leave: LocalDate, back: LocalDate) = runBlocking {
        now = PLANT_TEST_NOW + TODAY.daysUntil(leave).days - 1.days
        g.garden.setAway(AwayPeriod(leave, back))
        g.scheduler.reschedule()
        now = PLANT_TEST_NOW
    }

    /** The card as Today reads it; off the main thread, which the screen's own DataStore reads may be waiting for. */
    private fun welcome(): WelcomeBack? = runBlocking { withContext(Dispatchers.IO) { g.homecoming.welcome() } }

    private fun showToday() = compose.setContent {
        OvergrownTheme { if (shown) HomeScreen(onPlant = { opened = it }, onAdd = {}, onPlaces = {}, onSettings = {}) else Text("Elsewhere") }
    }

    private fun waitFor(text: String) = compose.waitUntil(10_000) { compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty() }
    private fun waitGone(text: String) = compose.waitUntil(10_000) { compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isEmpty() }
    private fun top(text: String) = compose.onNodeWithText(text).fetchSemanticsNode().boundsInRoot.top

    /** Back today from three nights away, Saturday to Tuesday: the fern waited from Saturday, the ivy, added Monday, from then. */
    private fun backFromThreeNights(): Pair<Long, Long> {
        garden()
        val hall = place(g, "Hall")
        val ivy = plant("Ivy", hall, day(-1))
        val fern = plant("Fern", hall, LocalDate(2026, 11, 1))
        trip(day(-3), TODAY)
        return fern to ivy
    }

    @Test
    fun threeNightsAwayListsEachPlantThatWaitedLongestFirst() {
        backFromThreeNights()
        val w = welcome()!!
        assertEquals(3, w.nights)
        assertEquals(listOf("Fern" to day(-3), "Ivy" to day(-1)), w.waited.map { it.plant.name to it.since })
        showToday()
        waitFor(title(3))
        assertEquals("Back from 3 nights away", title(3))
        val fern = s(R.string.back_due_since, "Fern", "Sat")
        val ivy = s(R.string.back_due_since, "Ivy", "Mon")
        assertEquals("Fern: due since Sat", fern)
        waitFor(fern)
        waitFor(ivy)
        // The card sits under Boris's ask, below the fold of a small screen, where a node has no bounds. Fern last,
        // so the two adjacent lines both end up in view.
        compose.onNodeWithText(ivy).performScrollTo()
        compose.onNodeWithText(fern).performScrollTo()
        assertTrue(top(fern) < top(ivy))
    }

    @Test
    fun tappingAPlantLineOpensThatPlant() {
        val (_, ivy) = backFromThreeNights()
        showToday()
        val line = s(R.string.back_due_since, "Ivy", "Mon")
        waitFor(line)
        compose.onNodeWithText(line).performScrollTo().performClick()
        compose.waitUntil(10_000) { opened == ivy }
    }

    @Test
    fun closingHidesTheCardForTheRestOfTheDay() {
        backFromThreeNights()
        showToday()
        waitFor(title(3))
        compose.onNodeWithContentDescription(s(R.string.close)).performScrollTo().performClick()
        waitGone(title(3))
        // Still closed after leaving Today and coming back, and to a fresh read.
        shown = false
        waitFor("Elsewhere")
        shown = true
        waitFor(s(R.string.away_going))
        compose.onNodeWithText(title(3)).assertDoesNotExist()
        assertNull(welcome())
    }

    @Test
    fun theDayAfterTheReturnTheCardIsGone() {
        backFromThreeNights()
        assertTrue(welcome() != null)
        now = PLANT_TEST_NOW + 1.days
        assertNull(welcome())
        showToday()
        waitFor(s(R.string.away_going))
        compose.onNodeWithText(title(3)).assertDoesNotExist()
    }

    @Test
    fun imBackOnDayTwoOfFourNightsCountsTwoNights() {
        garden()
        plant("Fern", place(g, "Hall"), LocalDate(2026, 11, 1))
        trip(day(-2), day(2))
        showToday()
        val imBack = s(R.string.away_im_back)
        compose.waitUntil(10_000) { compose.onAllNodes(hasText(imBack), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText(imBack, useUnmergedTree = true).performScrollTo().performClick()
        waitFor(title(2))
        assertEquals(AwayPeriod(day(-2), TODAY), welcome()!!.trip)
    }

    @Test
    fun aColdNightAwayAsksToLookOverThePlant() {
        garden()
        val balcony = runBlocking { g.garden.savePlace(BALCONY.copy(id = 0)) }
        // A -8 °C night ending on Monday, the last of the trip.
        runBlocking {
            db.dao().upsertWeather((-5..5).map { n ->
                WeatherDayEntity(balcony, day(n).toString(), if (n == -1) -8.0 else 5.0, 12.0, 0.0, provider = "OPEN_METEO", fetchedAtEpochMs = PLANT_TEST_NOW.toEpochMilliseconds())
            })
        }
        val boris = plant("Boris", balcony, LocalDate(2026, 11, 1), archetype = "hardy-potted-conifer")
        trip(day(-3), TODAY)
        val e = welcome()!!.weather.single()
        assertEquals(AlertKind.COLD, e.kind)
        assertEquals(day(-1), e.start)
        assertEquals(listOf(boris), e.plants.map { it.id })
        val line = s(R.string.back_weather, Texts.eventWhat(compose.activity, e, day(-3)), "Boris")
        assertTrue(line, line.endsWith("Look over Boris."))
        showToday()
        waitFor(line)
        compose.onNodeWithText(line).performScrollTo().performClick()
        compose.waitUntil(10_000) { opened == boris }
    }

    @Test
    fun aColdNightBeyondTheFirstForecastOfALongTripStillGetsALine() {
        garden()
        val balcony = runBlocking { g.garden.savePlace(BALCONY.copy(id = 0)) }
        // Fourteen nights away, the longest trip the sheet offers, with a -8 °C twelfth night: past the ten days
        // the planner reads alerts for from the leave day.
        runBlocking {
            db.dao().upsertWeather((-20..5).map { n ->
                WeatherDayEntity(balcony, day(n).toString(), if (n == -2) -8.0 else 5.0, 12.0, 0.0, provider = "OPEN_METEO", fetchedAtEpochMs = PLANT_TEST_NOW.toEpochMilliseconds())
            })
        }
        val boris = plant("Boris", balcony, LocalDate(2026, 11, 1), archetype = "hardy-potted-conifer")
        trip(day(-14), TODAY)
        val e = welcome()!!.weather.single()
        assertEquals(AlertKind.COLD, e.kind)
        assertEquals(day(-2), e.start)
        assertEquals(listOf(boris), e.plants.map { it.id })
    }

    @Test
    fun withNothingWaitingTheCardSaysSo() {
        garden()
        trip(day(-3), TODAY)
        showToday()
        waitFor(title(3))
        waitFor(s(R.string.back_nothing))
    }

    @Test
    fun aPlantDeletedDuringTheTripGetsNoLine() {
        val (fern, _) = backFromThreeNights()
        runBlocking { g.garden.deletePlant(fern) }
        assertEquals(listOf("Ivy"), welcome()!!.waited.map { it.plant.name })
    }

    @Test
    fun aPlantDeletedAfterTheCardWasReadIsGoneFromTheNextRead() {
        val (fern, _) = backFromThreeNights()
        assertEquals(listOf("Fern", "Ivy"), welcome()!!.waited.map { it.plant.name })
        runBlocking { g.garden.deletePlant(fern) }
        assertEquals(listOf("Ivy"), welcome()!!.waited.map { it.plant.name })
    }

    @Test
    fun theDayRollingOverToTheNextReturnReplaysThatTrip() {
        val (fern, _) = backFromThreeNights()
        assertTrue(runBlocking { g.homecoming.waitedThrough(fern) })
        // Away again from today for one night: tomorrow the fern has waited since today, not since Saturday.
        trip(TODAY, day(1))
        now = PLANT_TEST_NOW + 1.days
        val w = welcome()!!
        assertEquals(AwayPeriod(TODAY, day(1)), w.trip)
        assertEquals(listOf("Fern" to TODAY, "Ivy" to TODAY), w.waited.map { it.plant.name to it.since })
    }

    @Test
    fun theSameTripReadJustAfterMidnightIsNotReplayedAgain() {
        backFromThreeNights()
        val trip = AwayPeriod(day(-3), TODAY)
        now = PLANT_TEST_NOW + 13.hours + 59.minutes
        val before = runBlocking { g.homecoming.waiting(trip) }
        assertEquals(listOf("Fern", "Ivy"), before.map { it.name }.sorted())
        // Nothing stored changed and the replay reads only the trip's own days, so the next day it is the same
        // replay: the very plants it was made from.
        now = PLANT_TEST_NOW + 14.hours + 1.minutes
        val after = runBlocking { g.homecoming.waiting(trip) }
        assertEquals(before, after)
        before.zip(after).forEach { (b, a) -> assertSame(b, a) }
    }

    /** What [h]'s last replay came to, by value: each plant that waited, with the day it waited from, and the weather. */
    private fun lastReplay(h: Homecoming): Pair<Map<*, *>, List<*>> {
        val r = (Homecoming::class.java.getDeclaredField("cached").apply { isAccessible = true }.get(h) as Pair<*, *>).second!!
        fun field(name: String) = r.javaClass.getDeclaredField(name).apply { isAccessible = true }.get(r)
        return field("waited") as Map<*, *> to field("weather") as List<*>
    }

    @Test
    fun aFreshReplayJustAfterMidnightComesToTheSameAsTheOneBefore() {
        val (fern, _) = backFromThreeNights()
        // Watered on the return day: still a plant that waited through the trip, read on any later day.
        runBlocking { g.garden.watered(fern, ranOutOfBottom = true) }
        val balcony = runBlocking { g.garden.savePlace(BALCONY.copy(id = 0)) }
        runBlocking {
            db.dao().upsertWeather((-20..5).map { n ->
                WeatherDayEntity(balcony, day(n).toString(), if (n == -2) -8.0 else 5.0, 12.0, 0.0, provider = "OPEN_METEO", fetchedAtEpochMs = PLANT_TEST_NOW.toEpochMilliseconds())
            })
        }
        plant("Boris", balcony, LocalDate(2026, 11, 1), archetype = "hardy-potted-conifer")
        val trip = AwayPeriod(day(-3), TODAY)
        now = PLANT_TEST_NOW + 13.hours + 59.minutes
        runBlocking { g.homecoming.waiting(trip) }
        val before = lastReplay(g.homecoming)
        assertEquals(mapOf("Fern" to day(-3), "Ivy" to day(-1)), before.first.entries.associate { (p, d) -> (p as PlantEntity).name to d }.filterKeys { it != "Boris" })
        assertEquals(listOf(AlertKind.COLD), before.second.map { (it as AlertEvent).kind })
        // Replayed again from nothing cached the next day, it comes to the same plants, days and weather.
        now = PLANT_TEST_NOW + 14.hours + 1.minutes
        val fresh = Homecoming(compose.activity, g)
        runBlocking { fresh.waiting(trip) }
        assertEquals(before, lastReplay(fresh))
    }

    @Test
    fun climatologyFilledAfterTheCardWasReadIsReplayed() {
        garden()
        val balcony = runBlocking { g.garden.savePlace(BALCONY.copy(id = 0)) }
        plant("Boris", balcony, LocalDate(2026, 11, 1), archetype = "hardy-potted-conifer")
        trip(day(-3), TODAY)
        // No weather stored and no climatology yet: nothing to replay the nights from.
        assertEquals(emptyList<Any>(), welcome()!!.weather)
        // The climatology arrives, with -8 °C nights.
        runBlocking { db.dao().upsertClimatology((1..12).map { ClimatologyEntity(balcony, it, -8.0, 4.0, 0.0) }) }
        val e = welcome()!!.weather.single()
        assertEquals(AlertKind.COLD, e.kind)
        assertEquals(day(-2) to TODAY, e.start to e.end)
    }

    @Test
    fun waterloggingOnADayAwayBetweenForecastsGetsALine() {
        garden()
        val balcony = runBlocking { g.garden.savePlace(BALCONY.copy(id = 0)) }
        // Fourteen nights away with four wet days, the 13th to the 16th: the open, undrained basil is waterlogged on
        // the 16th and 17th, neither of them the leave day or ten days on, and the second basil, added on the 17th,
        // on the 17th. Mild and calm otherwise.
        runBlocking {
            db.dao().upsertWeather((-20..5).map { n ->
                WeatherDayEntity(balcony, day(n).toString(), 15.0, 22.0, if (n in -11..-8) 6.0 else 0.0, provider = "OPEN_METEO", fetchedAtEpochMs = PLANT_TEST_NOW.toEpochMilliseconds())
            })
        }
        fun basil(name: String, added: LocalDate) = runBlocking {
            db.dao().upsertPlant(
                PlantEntity(
                    name = name, placeId = balcony, speciesSlug = "ocimum-basilicum", archetypeId = "outdoor-leafy-herb", drainageHoles = false,
                    canopyWidthCm = 20.0, potVolumeL = 2.0, acquiredOn = "2026-01-01", addedOn = added.toString(),
                ),
            )
        }
        val basil = basil("Basil", LocalDate(2026, 11, 1))
        val sweet = basil("Sweet basil", day(-7))
        trip(day(-14), TODAY)
        val e = welcome()!!.weather.single()
        assertEquals(AlertKind.WATERLOGGING, e.kind)
        assertEquals(day(-8) to day(-7), e.start to e.end)
        assertEquals(listOf(basil, sweet), e.plants.map { it.id })
    }

    @Test
    fun aTripEndedOnItsLeaveDayOrReplacedBeforeItsReturnGetsNoCard() {
        garden()
        plant("Fern", place(g, "Hall"), LocalDate(2026, 11, 1))
        trip(TODAY, day(3))
        runBlocking { g.homecoming.imBack(); g.scheduler.reschedule() }
        assertNull(welcome())

        // Replaced by a later trip: the first one's return day is not a return.
        trip(day(-3), TODAY)
        trip(day(-3), day(2))
        assertNull(welcome())
    }
}
