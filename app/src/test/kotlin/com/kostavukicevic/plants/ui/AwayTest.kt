// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.kostavukicevic.plants.Graph
import com.kostavukicevic.plants.R
import com.kostavukicevic.plants.Texts
import com.kostavukicevic.plants.data.AwayPeriod
import com.kostavukicevic.plants.data.PlantEntity
import com.kostavukicevic.plants.ui.theme.OvergrownTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.datetime.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.time.Instant

/** "Going away" on the real Today screen: what the chips store, and the banner while away (D95). */
@RunWith(RobolectricTestRunner::class)
class AwayTest {

    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(RegisterHostActivity()).around(compose)

    private lateinit var g: Graph

    private fun s(id: Int, vararg args: Any) = compose.activity.getString(id, *args)

    /** A garden of one plant on Tuesday 24 November 2026 at [at] UTC, with no trip stored. */
    private fun garden(at: String = "10:00") {
        g = fixedClockGraph({ Instant.parse("2026-11-24T$at:00Z") }).first
        runBlocking { g.settings.clearAway() }
        plant(g, "Fern", place(g, "Hall"))
    }

    private fun showToday() = compose.setContent { OvergrownTheme { HomeScreen(onPlant = {}, onAdd = {}, onPlaces = {}, onSettings = {}) } }

    private fun waitFor(text: String) = compose.waitUntil(10_000) { compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty() }

    private fun waitGone(text: String) = compose.waitUntil(10_000) { compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isEmpty() }

    // Read off the main thread, which the screen's own DataStore reads may be waiting for; null until read.
    private fun stored(): AwayPeriod? = runBlocking { withTimeoutOrNull(1_000) { withContext(Dispatchers.IO) { g.settings.away.first() } } }

    private fun waitStored(expected: AwayPeriod?) = compose.waitUntil(10_000) { stored() == expected }

    private fun chooseMonday() {
        showToday()
        waitFor(s(R.string.away_going))
        compose.onNodeWithText(s(R.string.away_going)).performScrollTo().performClick()
        waitFor(s(R.string.away_back_on))
        compose.onNodeWithText("Mon").performClick()
    }

    @Test
    fun backMondayChosenOnATuesdayMorningIsFromTodayToMonday() {
        garden("10:00")
        chooseMonday()
        waitStored(AwayPeriod(LocalDate(2026, 11, 24), LocalDate(2026, 11, 30)))
        // The sheet closes on the tap, and the banner says when the trip ends.
        waitGone(s(R.string.away_back_on))
        waitFor(s(R.string.away_until, "Monday"))
    }

    @Test
    fun backMondayChosenOnATuesdayEveningLeavesTomorrow() {
        garden("17:00")
        chooseMonday()
        waitStored(AwayPeriod(LocalDate(2026, 11, 25), LocalDate(2026, 11, 30)))
    }

    @Test
    fun aNewTripReplacesTheOneStored() {
        garden("10:00")
        runBlocking { g.settings.setAway(AwayPeriod(LocalDate(2026, 11, 26), LocalDate(2026, 12, 3))) }
        chooseMonday()
        waitStored(AwayPeriod(LocalDate(2026, 11, 24), LocalDate(2026, 11, 30)))
    }

    @Test
    fun whileAwayTodaySaysUntilWhenAndImBackEndsIt() {
        garden("10:00")
        runBlocking { g.settings.setAway(AwayPeriod(LocalDate(2026, 11, 23), LocalDate(2026, 11, 30))) }
        showToday()
        waitFor(s(R.string.away_until, "Monday"))
        compose.onNodeWithText(s(R.string.away_im_back)).performScrollTo().performClick()
        waitGone(s(R.string.away_until, "Monday"))
        waitStored(null)
        compose.onNodeWithText(s(R.string.away_im_back)).assertDoesNotExist()
    }

    @Test
    fun atHomeTodayShowsNoBanner() {
        garden("10:00")
        showToday()
        waitFor(s(R.string.away_going))
        compose.onNodeWithText(s(R.string.away_im_back)).assertDoesNotExist()
    }

    @Test
    fun onTheMorningOfTheReturnDayTheTripHasEnded() {
        garden("10:00")
        runBlocking { g.settings.setAway(AwayPeriod(LocalDate(2026, 11, 20), LocalDate(2026, 11, 24))) }
        // All watered, so no return card stands in for the banner (WelcomeBackCardTest has that).
        runBlocking { g.dao.allPlants().forEach { g.garden.watered(it.id, ranOutOfBottom = true) } }
        showToday()
        waitFor(s(R.string.away_going))
        compose.onNodeWithText(s(R.string.away_im_back)).assertDoesNotExist()
        waitStored(null)
        assertNull(runBlocking { g.garden.away() })
    }

    @Test
    fun todayLeftOpenOverMidnightIntoTheReturnDayDropsTheBanner() {
        var now = Instant.parse("2026-11-29T23:59:58Z")
        g = fixedClockGraph({ now }).first
        runBlocking { g.settings.setAway(AwayPeriod(LocalDate(2026, 11, 27), LocalDate(2026, 11, 30))) }
        plant(g, "Fern", place(g, "Hall"))
        showToday()
        waitFor(s(R.string.away_until, "Monday"))
        now = Instant.parse("2026-11-30T00:00:01Z")
        waitGone(s(R.string.away_until, "Monday"))
        compose.onNodeWithText(s(R.string.away_im_back)).assertDoesNotExist()
    }

    /**
     * Tuesday 24 November 2026 at 10:00 UTC with one plant: an asparagus fern, kept evenly moist, acquired a week before, so the engine is
     * unsure and asks for a soil check today, as in CheckInTest.
     */
    private fun dueFern() {
        g = fixedClockGraph({ Instant.parse("2026-11-24T10:00:00Z") }).first
        runBlocking {
            g.settings.clearAway()
            val acquired = LocalDate.fromEpochDays(g.garden.today().toEpochDays() - 7)
            g.garden.savePlant(
                PlantEntity(name = "Asparagus fern", placeId = place(g, "Hall"), archetypeId = "indoor-moisture-loving", canopyWidthCm = 27.0, potVolumeL = 2.0, acquiredOn = acquired.toString()),
            )
        }
    }

    private val due get() = compose.activity.resources.getQuantityString(R.plurals.away_due, 1, "Asparagus fern")

    private fun answers() = compose.onAllNodes(hasText(s(R.string.answer_sticks_to_finger))).fetchSemanticsNodes()

    @Test
    fun whileATripPausesTodayADuePlantIsAQuietLineWithNoAnswers() {
        dueFern()
        runBlocking { g.settings.setAway(AwayPeriod(LocalDate(2026, 11, 23), LocalDate(2026, 11, 30))) }
        showToday()
        waitFor(due)
        compose.onNodeWithText(s(R.string.today_soil_question)).assertDoesNotExist()
        assertTrue("an answer button while away", answers().isEmpty())
        // The plant keeps its tile, which says it waits, and the header does not count it as today's.
        compose.onNodeWithText(s(R.string.tile_waits)).assertExists()
        compose.onNodeWithText(compose.activity.resources.getQuantityString(R.plurals.week_summary_today, 1, 1)).assertDoesNotExist()
    }

    @Test
    fun onTheLeaveDayALineDoesNotRepeatWhatBeforeYouGoAsks() {
        dueFern()
        runBlocking { g.settings.setAway(AwayPeriod(LocalDate(2026, 11, 24), LocalDate(2026, 11, 30))) }
        showToday()
        waitFor(s(R.string.before_title))
        // Before you go asks for the fern, so neither the line nor its tile says it waits.
        compose.onNodeWithText(s(R.string.tile_waits)).assertDoesNotExist()
        compose.onNodeWithText(due).assertDoesNotExist()
        // Its tile points at that card, and never calls a due plant fine, in either voice.
        compose.onNodeWithText(s(R.string.tile_before_you_go)).assertExists()
        compose.onNodeWithText(s(R.string.tile_fine), substring = true).assertDoesNotExist()
        compose.onNodeWithText(s(R.string.tile_fine_boris), substring = true).assertDoesNotExist()
    }

    @Test
    fun aTripStartingTomorrowLeavesTodaysCard() {
        dueFern()
        runBlocking { g.settings.setAway(AwayPeriod(LocalDate(2026, 11, 25), LocalDate(2026, 11, 30))) }
        showToday()
        waitFor(s(R.string.today_soil_question))
        assertTrue("no answer buttons the day before a trip", answers().isNotEmpty())
        compose.onNodeWithText(due).assertDoesNotExist()
    }

    @Test
    fun imBackBringsTheCardBackAtOnce() {
        dueFern()
        runBlocking { g.settings.setAway(AwayPeriod(LocalDate(2026, 11, 23), LocalDate(2026, 11, 30))) }
        showToday()
        waitFor(due)
        compose.onNodeWithText(s(R.string.away_im_back)).performScrollTo().performClick()
        waitFor(s(R.string.today_soil_question))
        assertTrue("no answer buttons after I'm back", answers().isNotEmpty())
        compose.onNodeWithText(due).assertDoesNotExist()
    }

    private val radio = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton)
    private val typical get() = SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, s(R.string.away_typical_day))

    private fun openSheet() {
        showToday()
        waitFor(s(R.string.away_going))
        compose.onNodeWithText(s(R.string.away_going)).performScrollTo().performClick()
        waitFor(s(R.string.away_back_on))
    }

    private fun tap(matcher: SemanticsMatcher) = compose.onNode(matcher).performScrollTo().performClick()

    @Test
    fun aFourWeekTripIsSavedWithChipsOnly() {
        garden("10:00")
        openSheet()
        tap(hasText(s(R.string.away_longer)))
        // Four weeks from Tuesday 24 November.
        waitFor("Tue 22 Dec")
        tap(hasText("Tue 22 Dec"))
        val trip = AwayPeriod(LocalDate(2026, 11, 24), LocalDate(2026, 12, 22))
        waitStored(trip)
        assertEquals(trip, runBlocking { withTimeoutOrNull(1_000) { withContext(Dispatchers.IO) { g.garden.away() } } })
    }

    @Test
    fun aTripForALaterDayIsUpcomingUntilItStartsAndCanBeCancelled() {
        garden("10:00")
        openSheet()
        tap(hasText(s(R.string.away_leaving_later)))
        // Leaving Sunday, five days on; the leave days now offered include Sun 6 Dec too, so return chips are not radios.
        waitFor("Sun 6 Dec")
        tap(hasText("Sun") and radio)
        tap(hasText("Sun 6 Dec") and !radio)
        waitStored(AwayPeriod(LocalDate(2026, 11, 29), LocalDate(2026, 12, 6)))
        waitFor(s(R.string.away_upcoming, "Sunday", "Sun 6 Dec"))
        compose.onNodeWithText(s(R.string.away_im_back)).assertDoesNotExist()
        compose.onNodeWithText(s(R.string.away_until, "Sun 6 Dec")).assertDoesNotExist()
        tap(hasText(s(R.string.away_cancel)))
        waitStored(null)
        waitGone(s(R.string.away_upcoming, "Sunday", "Sun 6 Dec"))
    }

    @Test
    fun laterStaysSelectedForTheChosenDayAndASecondTapFoldsTheDaysAway() {
        garden("10:00")
        openSheet()
        val later = hasText(s(R.string.away_leaving_later))
        tap(later)
        waitFor("Sun 6 Dec")
        tap(hasText("Sun") and radio)
        compose.onNode(later).assertIsSelected()
        tap(later)
        // The leave days fold away; the chosen leave day is still the one, so Later stays selected.
        compose.waitUntil(10_000) { compose.onAllNodes(radio).fetchSemanticsNodes().size == 3 }
        compose.onNode(later).assertIsSelected()
        compose.onNode(hasText(s(R.string.away_leaving_today))).assertIsNotSelected()
    }

    @Test
    fun anUpcomingTripTurnsToAwayWhenItsLeaveDayStarts() {
        var now = Instant.parse("2026-11-26T23:59:58Z")
        g = fixedClockGraph({ now }).first
        runBlocking { g.settings.setAway(AwayPeriod(LocalDate(2026, 11, 27), LocalDate(2026, 11, 30))) }
        plant(g, "Fern", place(g, "Hall"))
        showToday()
        waitFor(s(R.string.away_upcoming, "Friday", "Monday"))
        now = Instant.parse("2026-11-27T00:00:01Z")
        waitFor(s(R.string.away_until, "Monday"))
        compose.onNodeWithText(s(R.string.away_cancel)).assertDoesNotExist()
    }

    @Test
    fun returnDaysPastTheForecastSayTheyArePlannedOnTypicalWeather() {
        garden("10:00")
        openSheet()
        // The forecast covers Tuesday 24 November and nine days on, to Thursday 3 December.
        waitFor(s(R.string.away_typical, "Thu 3 Dec"))
        tap(hasText(s(R.string.away_longer)))
        waitFor("Mon 14 Dec")
        // A 20-day trip comes back on typical weather; a 7-day one, back next Tuesday, does not.
        compose.onNode(hasText("Mon 14 Dec") and typical).assertExists()
        compose.onNode(hasText("Tue")).assertExists()
        compose.onNode(hasText("Tue") and typical).assertDoesNotExist()
    }

    @Test
    fun returnChipsAreWeekdaysForAWeekThenDated() {
        val tue = LocalDate(2026, 11, 24)
        val names = Texts.dateNames(compose.activity)
        assertEquals("Mon", returnChipLabel(names, LocalDate(2026, 11, 30), tue))
        assertEquals("Tue", returnChipLabel(names, LocalDate(2026, 12, 1), tue))
        assertEquals("Wed 2 Dec", returnChipLabel(names, LocalDate(2026, 12, 2), tue))
        assertEquals("Monday", returnDay(names, LocalDate(2026, 11, 30), tue))
        assertEquals("Tue 1 Dec", returnDay(names, LocalDate(2026, 12, 1), tue))
    }
}
