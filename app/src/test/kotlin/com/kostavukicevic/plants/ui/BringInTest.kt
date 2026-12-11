// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.kostavukicevic.plants.App
import com.kostavukicevic.plants.Graph
import com.kostavukicevic.plants.R
import com.kostavukicevic.plants.Screen
import com.kostavukicevic.plants.data.AlertEvent
import com.kostavukicevic.plants.data.PlaceEntity
import com.kostavukicevic.plants.data.PlantEntity
import com.kostavukicevic.plants.data.Warmth
import com.kostavukicevic.plants.data.WeatherDayEntity
import com.kostavukicevic.plants.ui.theme.OvergrownTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.plus
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.util.TimeZone
import kotlin.time.Instant

/** Bringing an outdoor plant in through the spot chooser (D115), and taking it back out from Today (D110). */
@RunWith(RobolectricTestRunner::class)
class BringInTest {

    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(RegisterHostActivity()).around(compose)

    private fun s(id: Int, vararg args: Any) = compose.activity.getString(id, *args)

    private fun waitFor(text: String, description: Boolean = false) =
        compose.waitUntil(10_000) { compose.onAllNodes(if (description) hasContentDescription(text) else hasText(text)).fetchSemanticsNodes().isNotEmpty() }

    private fun waitForToday() = compose.waitUntil(10_000) { compose.onAllNodes(hasText(s(R.string.today_title))).fetchSemanticsNodes().size == 2 }

    private var zone: TimeZone? = null

    // The take-out morning is in the device's zone; pin it to the garden's.
    @Before
    fun pinZone() {
        zone = TimeZone.getDefault()
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
    }

    @After
    fun restoreZone() = TimeZone.setDefault(zone)

    private var at: Instant = PLANT_TEST_NOW

    /**
     * Boris, a potted conifer in a 0.5 L pot on the balcony, with two root-freeze nights (-4 °C) ending on 25 and 26
     * November and mild ones around them, and the indoor places [indoor].
     */
    private fun boris(vararg indoor: String): Triple<Graph, Long, AlertEvent> {
        val (g, db) = fixedClockGraph({ at })
        val placeId = runBlocking { g.garden.savePlace(BALCONY.copy(id = 0)) }
        for (name in indoor) runBlocking { g.garden.savePlace(PlaceEntity(name = name, outdoor = false, latitude = 44.8, longitude = 20.5)) }
        val today = g.garden.today()
        val fetched = PLANT_TEST_NOW.toEpochMilliseconds()
        val days = listOf(5.0, -4.0, -4.0, 5.0, 5.0, 5.0, 5.0).mapIndexed { n, t ->
            WeatherDayEntity(placeId, today.plus(DatePeriod(days = n)).toString(), t, t + 6, 0.0, provider = "OPEN_METEO", fetchedAtEpochMs = fetched)
        }
        runBlocking { db.dao().upsertWeather(days) }
        val id = runBlocking {
            g.garden.savePlant(PlantEntity(name = "Boris", placeId = placeId, archetypeId = "hardy-potted-conifer", canopyWidthCm = 20.0, potVolumeL = 0.5, acquiredOn = "2026-01-01"))
        }
        return Triple(g, id, runBlocking { g.garden.alertEvents() }.single())
    }

    private fun indoor(g: Graph, name: String) = runBlocking { g.garden.places.first() }.single { !it.outdoor && it.name == name }.id

    @Test
    fun theColdPageReadsWhyThenBringingInThenStayingOutAndItsBroughtInOpensTheChooser() {
        val (g, id, e) = boris("Hall", "Kitchen")
        compose.setContent { OvergrownTheme { App(null, openAlert = Screen.AlertHelp(e.kind, e.start)) } }
        waitFor(s(R.string.help_bring_in))
        // Each sourced step is on the page once, and there are no ticks.
        compose.onAllNodesWithText(s(R.string.help_step_night_in)).assertCountEquals(1)
        compose.onAllNodesWithText(s(R.string.help_step_wall)).assertCountEquals(1)
        compose.onNodeWithText(s(R.string.help_stays_outside)).assertExists()
        fun top(text: String) = compose.onNodeWithText(text).fetchSemanticsNode().boundsInRoot.top
        assertTrue(top(s(R.string.help_why)) < top(s(R.string.help_bring_in)))
        assertTrue(top(s(R.string.help_step_night_in)) < top(s(R.string.help_stays_outside)))
        assertTrue(top(s(R.string.help_stays_outside)) < top(s(R.string.help_step_wall)))

        compose.onNodeWithText(s(R.string.notif_action_brought_in)).performScrollTo().performClick()
        waitFor(s(R.string.bring_in_where_plant, "Boris"))
        // No spot used before and two to choose from: both, and a new one.
        compose.onNodeWithText(s(R.string.bring_in_change)).assertDoesNotExist()
        compose.onNodeWithText(s(R.string.bring_in_new_spot)).assertExists()
        // One tap on a spot stores it; with nothing of the event left outside, the chooser and the page go back to Today.
        compose.onNodeWithText("Kitchen").performClick()
        compose.waitUntil(10_000) { runBlocking { g.garden.status(id) }?.inside?.name == "Kitchen" }
        waitForToday()
        assertEquals(listOf("BROUGHT_IN"), moves(g, id))
    }

    @Test
    fun theChooserOffersTheSpotUsedLastAndChangeShowsEveryOther() {
        val (g, id, e) = boris("Hall", "Kitchen")
        // Brought into the kitchen once before, and back out.
        runBlocking {
            g.garden.broughtInside(id, indoor(g, "Kitchen"))
            g.garden.takenOut(id)
        }
        compose.setContent { OvergrownTheme { App(null, openAlert = Screen.BringIn(e.kind, e.start, null)) } }
        waitFor(s(R.string.bring_in_change))
        compose.onNodeWithText("Kitchen").assertExists()
        compose.onNodeWithText("Hall").assertDoesNotExist()
        compose.onNodeWithText(s(R.string.bring_in_change)).performClick()
        waitFor("Hall")
        compose.onNodeWithText("Hall").performClick()
        compose.waitUntil(10_000) { runBlocking { g.garden.status(id) }?.inside?.name == "Hall" }
        waitForToday()
    }

    @Test
    fun aNewSpotIsMadeByTwoTapsAtThePlantsLocationAndTheWarmthPicked() {
        val (g, id, e) = boris("Hall")
        compose.setContent { OvergrownTheme { App(null, openAlert = Screen.BringIn(e.kind, e.start, id)) } }
        waitFor(s(R.string.bring_in_new_spot))
        compose.onNodeWithText(s(R.string.bring_in_new_spot)).performClick()
        waitFor(s(R.string.bring_in_which_room))
        compose.onNodeWithText(s(R.string.spot_kitchen)).performClick()
        waitFor(s(R.string.warmth_cold_room))
        compose.onNodeWithText(s(R.string.warmth_cold_room)).performScrollTo().performClick()
        compose.waitUntil(10_000) { runBlocking { g.garden.status(id) }?.inside?.name == s(R.string.spot_kitchen) }
        val spot = runBlocking { g.garden.places.first() }.single { it.name == s(R.string.spot_kitchen) }
        assertFalse(spot.outdoor)
        assertEquals(Warmth.COLD_ROOM.name, spot.warmth)
        assertEquals(BALCONY.latitude, spot.latitude, 0.0)
        assertEquals(BALCONY.longitude, spot.longitude, 0.0)
        waitForToday()
    }

    @Test
    fun withNoIndoorSpotOtherNameOpensThePlaceFormAndComesBack() {
        val (_, _, e) = boris()
        compose.setContent { OvergrownTheme { App(null, openAlert = Screen.BringIn(e.kind, e.start, null)) } }
        waitFor(s(R.string.bring_in_new_spot))
        compose.onNodeWithText(s(R.string.bring_in_new_spot)).performClick()
        waitFor(s(R.string.bring_in_other_name))
        compose.onNodeWithText(s(R.string.bring_in_other_name)).performClick()
        waitFor(s(R.string.edit_place_title))
        compose.activity.onBackPressedDispatcher.onBackPressed()
        waitFor(s(R.string.bring_in_where_plant, "Boris"))
    }

    @Test
    fun todaysCardExplainsOnceAndOpensTheChooserAndTheDetails() {
        val (_, _, _) = boris("Hall")
        compose.setContent { OvergrownTheme { App(null) } }
        waitFor(s(R.string.bring_in_title, "Boris", BALCONY.name))
        // The explainer shows above the first card until it is put away, for good.
        compose.onNodeWithText(s(R.string.bring_in_explainer)).assertExists()
        compose.onNodeWithText(s(R.string.bring_in_got_it)).performScrollTo().performClick()
        compose.waitUntil(10_000) { compose.onAllNodes(hasText(s(R.string.bring_in_explainer))).fetchSemanticsNodes().isEmpty() }
        assertTrue(Onboarding.bringInExplained(compose.activity))

        compose.onNodeWithText(s(R.string.notif_action_details)).performScrollTo().performClick()
        waitFor(s(R.string.help_stays_outside))
        compose.activity.onBackPressedDispatcher.onBackPressed()
        waitFor(s(R.string.bring_in_title, "Boris", BALCONY.name))
        compose.onNodeWithText(s(R.string.notif_action_brought_in)).performScrollTo().performClick()
        waitFor(s(R.string.bring_in_where_plant, "Boris"))
    }

    @Test
    fun afterTheLastColdNightTodayOffersToTakeThePlantBackOut() {
        val (g, id, _) = boris("Hall")
        val hall = runBlocking { g.garden.places.first() }.single { !it.outdoor }.id
        runBlocking { g.scheduler.broughtIn(id, hall) }
        // Two days after the last cold night, at noon.
        at = Instant.parse("2026-11-28T12:00:00Z")
        compose.setContent { OvergrownTheme { App(null) } }
        val title = s(R.string.take_out_title, "Boris", BALCONY.name)
        waitFor(title)
        // The prompt comes first, above the plant's own card, which has "Taken out" too (D109).
        compose.onAllNodesWithText(s(R.string.inside_taken_out)).assertCountEquals(2)[0].performScrollTo().performClick()
        compose.waitUntil(10_000) { runBlocking { g.garden.status(id) }?.inside == null }
        assertEquals(listOf("BROUGHT_IN", "TAKEN_OUT"), moves(g, id))
        compose.waitUntil(10_000) { compose.onAllNodes(hasText(title)).fetchSemanticsNodes().isEmpty() }
    }

    @Test
    fun whileAColdNightIsAheadTodayOffersNoTakeOut() {
        val (g, id, _) = boris("Hall")
        val hall = runBlocking { g.garden.places.first() }.single { !it.outdoor }.id
        runBlocking { g.scheduler.broughtIn(id, hall) }
        // The evening of 25 November: the night ending on the 26th is still ahead.
        at = Instant.parse("2026-11-25T18:00:00Z")
        compose.setContent { OvergrownTheme { App(null) } }
        compose.waitUntil(10_000) { compose.onAllNodes(hasText(s(R.string.today_title))).fetchSemanticsNodes().size == 2 }
        compose.waitUntil(10_000) { compose.onAllNodes(hasText("Boris", substring = true)).fetchSemanticsNodes().isNotEmpty() }
        compose.onAllNodes(hasText(s(R.string.take_out_title, "Boris", BALCONY.name))).fetchSemanticsNodes().let { assertEquals(0, it.size) }
    }
}

/** [id]'s moves in and out, oldest first. */
internal fun moves(g: Graph, id: Long): List<String> =
    runBlocking { g.garden.events(id).first() }.filter { it.type == "BROUGHT_IN" || it.type == "TAKEN_OUT" }.sortedBy { it.id }.map { it.type }
