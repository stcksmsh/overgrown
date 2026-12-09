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
import com.kostavukicevic.plants.data.WeatherDayEntity
import com.kostavukicevic.plants.ui.theme.OvergrownTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.plus
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.util.TimeZone
import kotlin.time.Instant

/** Bringing an outdoor plant in from its cold event's page (look A, D110), and taking it back out from Today. */
@RunWith(RobolectricTestRunner::class)
class BringInTest {

    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(RegisterHostActivity()).around(compose)

    private fun s(id: Int, vararg args: Any) = compose.activity.getString(id, *args)

    private fun waitFor(text: String, description: Boolean = false) =
        compose.waitUntil(10_000) { compose.onAllNodes(if (description) hasContentDescription(text) else hasText(text)).fetchSemanticsNodes().isNotEmpty() }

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
        g.bringInTicks.value = emptyMap()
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

    @Test
    fun theColdPageShowsEachPlantsStepsWithTicksAndAPlaceTapBringsItIn() {
        val (g, id, e) = boris("Hall", "Kitchen")
        compose.setContent { OvergrownTheme { App(null, openAlert = Screen.AlertHelp(e.kind, e.start)) } }
        waitFor(s(R.string.bring_in_title, "Boris", BALCONY.name))
        compose.onNodeWithText(s(R.string.bring_in_where)).assertExists()
        // The sourced step is on the page once: with a tick under Boris, and no longer in the list below.
        compose.onAllNodesWithText(s(R.string.help_step_night_in)).assertCountEquals(1)

        // A tick is kept for the event, and stores nothing.
        compose.onNode(hasContentDescription(s(R.string.bring_in_step_label, 1))).performScrollTo().performClick()
        compose.waitUntil(10_000) { g.bringInTicks.value[id]?.steps == setOf(R.string.help_step_night_in) }
        compose.waitUntil(10_000) { compose.onAllNodes(hasContentDescription(s(R.string.bring_in_step_label, 1))).fetchSemanticsNodes().isEmpty() }
        assertNull(runBlocking { g.garden.status(id) }!!.inside)

        // One tap on a place stores it; with nothing of the event left outside, the page goes back to Today.
        compose.onNodeWithText("Kitchen").performScrollTo().performClick()
        compose.waitUntil(10_000) { runBlocking { g.garden.status(id) }?.inside?.name == "Kitchen" }
        compose.waitUntil(10_000) { compose.onAllNodes(hasText(s(R.string.today_title))).fetchSemanticsNodes().size == 2 }
        assertEquals(listOf("BROUGHT_IN"), moves(g, id))
        assertNull(g.bringInTicks.value[id])
    }

    @Test
    fun withNoIndoorPlaceThePageOffersToAddOneAndComesBack() {
        val (_, _, e) = boris()
        compose.setContent { OvergrownTheme { App(null, openAlert = Screen.AlertHelp(e.kind, e.start)) } }
        waitFor(s(R.string.inside_add_place))
        compose.onNodeWithText(s(R.string.inside_add_place)).performScrollTo().performClick()
        waitFor(s(R.string.edit_place_title))
        compose.activity.onBackPressedDispatcher.onBackPressed()
        waitFor(s(R.string.bring_in_title, "Boris", BALCONY.name))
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
