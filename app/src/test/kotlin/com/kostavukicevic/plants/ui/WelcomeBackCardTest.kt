// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.ui

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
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
import com.kostavukicevic.plants.engine.Action
import com.kostavukicevic.plants.engine.Moisture
import com.kostavukicevic.plants.notify.Homecoming
import com.kostavukicevic.plants.notify.WelcomeBack
import com.kostavukicevic.plants.ui.theme.OvergrownTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.daysUntil
import kotlinx.datetime.plus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

/** "Welcome back" (D164) on the real Today and Back home screens, on the return day of a trip and after it. */
@RunWith(RobolectricTestRunner::class)
class WelcomeBackCardTest {

    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(RegisterHostActivity()).around(compose)

    private lateinit var g: Graph
    private lateinit var db: GardenDb
    private var now: Instant = PLANT_TEST_NOW

    /** Today, Back home, or another screen in Today's place. */
    private var page by mutableStateOf(Page.TODAY)
    private enum class Page { TODAY, BACK_HOME, ELSEWHERE }
    private var opened: Long? = null

    private fun s(id: Int, vararg args: Any) = compose.activity.getString(id, *args)
    private fun title(nights: Int) = compose.activity.resources.getQuantityString(R.plurals.back_title, nights, nights)
    private fun need(n: Int) = compose.activity.resources.getQuantityString(R.plurals.back_need, n, n)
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

    /** What happened away, as Back home reads it; off the main thread, which the screen's own DataStore reads may be waiting for. */
    private fun welcome(h: Homecoming = g.homecoming): WelcomeBack? = runBlocking { withContext(Dispatchers.IO) { h.welcome() } }

    /** The return still waiting for "I'm back", as Today reads it. */
    private fun returning(h: Homecoming = g.homecoming): WelcomeBack? = runBlocking { withContext(Dispatchers.IO) { h.returning() } }

    /**
     * A second reader for reads while a screen is shown: the screen's own reader holds its lock across a read that
     * resumes on the main thread, which this test holds while it waits.
     */
    private fun aside() = Homecoming(compose.activity, g)

    private fun stored(): AwayPeriod? = runBlocking { withContext(Dispatchers.IO) { g.settings.away.first() } }

    private fun showToday() = compose.setContent {
        OvergrownTheme {
            when (page) {
                Page.TODAY -> HomeScreen(onPlant = { opened = it }, onAdd = {}, onPlaces = {}, onSettings = {}, onBackHome = { page = Page.BACK_HOME })
                Page.BACK_HOME -> BackHomeScreen(onBack = { page = Page.TODAY }, onPlant = { opened = it })
                Page.ELSEWHERE -> Text("Elsewhere")
            }
        }
    }

    private fun waitFor(text: String) = compose.waitUntil(10_000) { compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty() }
    private fun waitGone(text: String) = compose.waitUntil(10_000) { compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isEmpty() }
    private fun count(text: String) = compose.onAllNodes(hasText(text)).fetchSemanticsNodes().size
    // Unclipped, so a line scrolled out of view still has its place.
    private fun top(text: String) = compose.onNodeWithText(text, useUnmergedTree = true).fetchSemanticsNode().positionInRoot.y
    private fun tap(text: String) = compose.onNodeWithText(text).performScrollTo().performClick()

    /** No check or water card on the screen: its question and its Watered button are on no other card. */
    private fun assertNoPlantCard() {
        compose.onNodeWithText(s(R.string.today_soil_question)).assertDoesNotExist()
        compose.onNodeWithText(s(R.string.plant_watered)).assertDoesNotExist()
    }

    /** Back today from three nights away, Saturday to Tuesday: the fern waited from Saturday, the ivy, added Monday, from then. */
    private fun backFromThreeNights(): Pair<Long, Long> {
        garden()
        val hall = place(g, "Hall")
        val ivy = plant("Ivy", hall, day(-1))
        val fern = plant("Fern", hall, LocalDate(2026, 11, 1))
        trip(day(-3), TODAY)
        return fern to ivy
    }

    /** Today on the return day, "I'm back" tapped: Back home is shown. */
    private fun imBack() {
        showToday()
        waitFor(title(3))
        tap(s(R.string.away_im_back))
        compose.waitUntil(10_000) { page == Page.BACK_HOME }
        waitFor(s(R.string.back_done))
    }

    /** Answers [plant]'s card on the screen so it is no longer due: soil too wet, or watered. */
    private fun answer(plant: Long) {
        val st = runBlocking { withContext(Dispatchers.IO) { g.garden.status(plant)!! } }
        if (st.today is Action.CheckSoil) {
            val wet = Texts.todaySoilAnswers(st).first { it.second == Moisture.TOO_WET }.first
            compose.onAllNodes(hasText(s(wet)))[0].performScrollTo().performClick()
        } else {
            compose.onAllNodes(hasText(s(R.string.plant_watered)))[0].performScrollTo().performClick()
            if (st.plant.drainageHoles) {
                waitFor(s(R.string.plant_watered_question))
                compose.onAllNodes(hasText(s(ranOutAnswers.first().first)))[0].performScrollTo().performClick()
            }
        }
    }

    @Test
    fun theReturnDayHoldsThePlantsThatWaitedUntilImBack() {
        backFromThreeNights()
        val w = welcome()!!
        assertEquals(3, w.nights)
        assertEquals(listOf("Fern" to day(-3), "Ivy" to day(-1)), w.waited.map { it.plant.name to it.since })
        showToday()
        waitFor(title(3))
        assertEquals("Back from 3 nights away", title(3))
        waitFor(need(2))
        assertEquals("2 plants need you.", need(2))
        // Held as while away: no card to answer, and each tile says it waits.
        assertNoPlantCard()
        assertEquals(2, count(s(R.string.tile_waits)))
        // The card is the top of Today, above the tiles.
        compose.onNodeWithText(s(R.string.back_not_yet)).assertExists()
        assertTrue(top(title(3)) < top("Fern"))
    }

    @Test
    fun imBackOpensBackHomeWithThePlantsLongestWaitFirst() {
        backFromThreeNights()
        imBack()
        val fern = s(R.string.back_due_since, "Sat")
        val ivy = s(R.string.back_due_since, "Mon")
        assertEquals("Due since Sat", fern)
        waitFor(fern)
        waitFor(ivy)
        assertTrue("${top(fern)} ${top(ivy)}", top(fern) < top(ivy))
        assertTrue(top("Fern") < top(fern))
        // Each plant once: Back home has no tiles.
        assertEquals(1, count("Fern"))
        assertEquals(1, count("Ivy"))
    }

    @Test
    fun answeringAPlantOnBackHomeRemovesItsCard() {
        val (fern, _) = backFromThreeNights()
        imBack()
        waitFor(s(R.string.back_due_since, "Sat"))
        answer(fern)
        waitGone(s(R.string.back_due_since, "Sat"))
        waitFor(s(R.string.back_due_since, "Mon"))
        assertEquals(Page.BACK_HOME, page)
    }

    @Test
    fun answeringTheLastPlantWithNoWeatherReturnsToToday() {
        val (fern, ivy) = backFromThreeNights()
        imBack()
        waitFor(s(R.string.back_due_since, "Sat"))
        answer(fern)
        waitGone(s(R.string.back_due_since, "Sat"))
        answer(ivy)
        compose.waitUntil(10_000) { page == Page.TODAY }
    }

    @Test
    fun doneReturnsToTodayWhereThePlantsAreDueAsAnyOther() {
        backFromThreeNights()
        imBack()
        tap(s(R.string.back_done))
        compose.waitUntil(10_000) { page == Page.TODAY }
        waitFor(s(R.string.away_going))
        compose.onNodeWithText(title(3)).assertDoesNotExist()
        compose.onNodeWithText(s(R.string.tile_waits)).assertDoesNotExist()
        compose.waitUntil(10_000) { count(s(R.string.today_soil_question)) + count(s(R.string.plant_watered)) > 0 }
    }

    @Test
    fun imBackIsKeptAcrossARestart() {
        backFromThreeNights()
        imBack()
        // Left before answering, then the app is opened again: the plants are due on Today, with no second ask.
        page = Page.ELSEWHERE
        waitFor("Elsewhere")
        page = Page.TODAY
        waitFor(s(R.string.away_going))
        compose.onNodeWithText(title(3)).assertDoesNotExist()
        assertNull(returning(aside()))
        assertTrue(welcome(aside()) != null)
    }

    @Test
    fun tappingAPlantCardOnBackHomeOpensThatPlant() {
        val (_, ivy) = backFromThreeNights()
        imBack()
        val line = s(R.string.back_due_since, "Mon")
        waitFor(line)
        // The line itself, not the card's middle, where its answer buttons are.
        compose.onNodeWithText(line, useUnmergedTree = true).performScrollTo().performClick()
        compose.waitUntil(10_000) { opened == ivy }
    }

    @Test
    fun notYetMovesTheReturnAndKeepsThePlantsHeld() {
        backFromThreeNights()
        showToday()
        waitFor(title(3))
        tap(s(R.string.back_not_yet))
        waitFor(s(R.string.away_back_on))
        // Only the return day is asked: the trip is under way.
        compose.onNodeWithText(s(R.string.away_leaving_today)).assertDoesNotExist()
        compose.onNodeWithText("Fri").performClick()
        // Still away from Saturday, back on Friday.
        compose.waitUntil(10_000) { stored() == AwayPeriod(day(-3), day(3)) }
        waitGone(title(3))
        waitFor(s(R.string.away_until, "Friday"))
        assertNoPlantCard()
        compose.onNodeWithTag(AWAY_WAITING_TAG).assertExists()
        assertNull(returning(aside()))
        // Back on Friday, the return asks again, for the whole trip.
        now = PLANT_TEST_NOW + 3.days
        assertEquals(AwayPeriod(day(-3), day(3)), returning(aside())!!.trip)
    }

    @Test
    fun withNoTapTheHoldEndsAfterTheDayAfterTheReturn() {
        backFromThreeNights()
        assertTrue(returning() != null)
        // The day after: still held.
        now = PLANT_TEST_NOW + 1.days
        assertEquals(AwayPeriod(day(-3), TODAY), returning()!!.trip)
        showToday()
        waitFor(title(3))
        assertNoPlantCard()
        // The day after that, the plants are due on Today as any other, and the trip is forgotten.
        now = PLANT_TEST_NOW + 2.days
        assertNull(returning(aside()))
        assertNull(welcome(aside()))
        page = Page.ELSEWHERE
        waitFor("Elsewhere")
        page = Page.TODAY
        waitFor(s(R.string.away_going))
        compose.onNodeWithText(title(3)).assertDoesNotExist()
        compose.onNodeWithText(s(R.string.tile_waits)).assertDoesNotExist()
        compose.waitUntil(10_000) { count(s(R.string.today_soil_question)) + count(s(R.string.plant_watered)) > 0 }
    }

    @Test
    fun imBackOnDayTwoOfFourNightsCountsTwoNightsAndOpensBackHome() {
        garden()
        plant("Fern", place(g, "Hall"), LocalDate(2026, 11, 1))
        trip(day(-2), day(2))
        showToday()
        val imBack = s(R.string.away_im_back)
        compose.waitUntil(10_000) { compose.onAllNodes(hasText(imBack), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText(imBack, useUnmergedTree = true).performScrollTo().performClick()
        compose.waitUntil(10_000) { page == Page.BACK_HOME }
        val w = welcome(aside())!!
        assertEquals(AwayPeriod(day(-2), TODAY), w.trip)
        assertEquals(2, w.nights)
        // Said already: Today does not ask again.
        assertNull(returning(aside()))
        waitFor(s(R.string.back_due_since, "Sun"))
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
        imBack()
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
    fun withNothingWaitingTheTripEndsWithoutACard() {
        garden()
        // Added and watered today: it did not wait and does not need anyone.
        val fern = plant("Fern", place(g, "Hall"), TODAY)
        trip(day(-3), TODAY)
        runBlocking { g.garden.watered(fern, ranOutOfBottom = true) }
        assertNull(returning())
        showToday()
        waitFor("Fern")
        compose.onNodeWithText(title(3)).assertDoesNotExist()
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
        assertTrue(welcome()!!.waited.any { it.plant.id == fern && it.since < TODAY })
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

    @Test
    fun imBackWithEveryWaitedPlantAlreadyAnsweredEndsTheTripWithoutBackHome() {
        garden()
        val fern = plant("Fern", place(g, "Hall"), LocalDate(2026, 11, 1))
        trip(day(-2), day(2))
        runBlocking { g.garden.watered(fern, ranOutOfBottom = true) }
        assertFalse(runBlocking { g.homecoming.imBack() })
        assertNull(stored())
        assertNull(returning())
    }

    @Test
    fun theDeadClosedKeyIsRemovedWhenTheTripIsRead() {
        garden()
        plant("Fern", place(g, "Hall"), LocalDate(2026, 11, 1))
        trip(day(-3), TODAY)
        val prefs = compose.activity.getSharedPreferences("away_back", Context.MODE_PRIVATE)
        prefs.edit().putBoolean("closed", true).commit()
        welcome()
        assertFalse(prefs.contains("closed"))
    }

    @Test
    fun aPlantFirstDueOnTheReturnDayIsHeldAndListedOnBackHome() {
        backFromThreeNights()
        // Added today, so its prompt never fell on a day away.
        plant("Basil", place(g, "Hall"), TODAY)
        showToday()
        waitFor(need(3))
        assertNoPlantCard()
        assertEquals(3, count(s(R.string.tile_waits)))
        tap(s(R.string.away_im_back))
        compose.waitUntil(10_000) { page == Page.BACK_HOME }
        waitFor(s(R.string.back_done))
        waitFor("Basil")
        assertTrue(top("Ivy") < top("Basil"))
        // It did not wait, so it says nothing of since when.
        assertEquals(1, count(s(R.string.back_due_since, "Sat")))
        assertEquals(1, count(s(R.string.back_due_since, "Mon")))
        assertEquals(2, compose.onAllNodes(hasText(s(R.string.back_due_since, ""), substring = true)).fetchSemanticsNodes().size)
    }

    @Test
    fun aPlantFirstDueTheDayAfterAnUnconfirmedReturnIsHeldToo() {
        backFromThreeNights()
        now += 1.days
        val basil = plant("Basil", place(g, "Hall"), day(1))
        assertTrue(returning()!!.waited.any { it.plant.id == basil })
    }
}
