// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.ui

import androidx.activity.ComponentActivity
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.kostavukicevic.plants.App
import com.kostavukicevic.plants.Graph
import com.kostavukicevic.plants.R
import com.kostavukicevic.plants.Texts
import com.kostavukicevic.plants.data.AwayPeriod
import com.kostavukicevic.plants.data.BeforeYouGo
import com.kostavukicevic.plants.data.GardenDb
import com.kostavukicevic.plants.data.PlantEntity
import com.kostavukicevic.plants.data.WaterBefore
import com.kostavukicevic.plants.data.WeatherDayEntity
import com.kostavukicevic.plants.engine.Action
import com.kostavukicevic.plants.engine.Moisture
import com.kostavukicevic.plants.ui.theme.OvergrownTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.future.future
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.plus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.util.concurrent.CompletableFuture
import kotlin.time.Instant

/** "Before you go" on the real Today screen, from saving a trip to the end of its leave day. */
@RunWith(RobolectricTestRunner::class)
class BeforeYouGoCardTest {

    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(RegisterHostActivity()).around(compose)

    private lateinit var g: Graph
    private lateinit var db: GardenDb
    private var now = PLANT_TEST_NOW

    /** Today, or another screen in its place while [shown] is false. */
    private var shown by mutableStateOf(true)

    private fun s(id: Int, vararg args: Any) = compose.activity.getString(id, *args)
    private fun day(n: Int) = TODAY.plus(DatePeriod(days = n))

    /** A garden on Tuesday 24 November 2026 with the clock at [at], with no trip stored. */
    private fun garden(at: Instant = PLANT_TEST_NOW) {
        now = at
        fixedClockGraph({ now }).let { (graph, d) -> g = graph; db = d }
        runBlocking { g.settings.clearAway() }
    }

    /** Boris, a potted conifer on the balcony, with nights of -8 °C ending on days 2 to 4 from today. */
    private fun coldBoris(): Long {
        val placeId = runBlocking { g.garden.savePlace(BALCONY.copy(id = 0)) }
        val days = (0..9).map { n ->
            WeatherDayEntity(placeId, day(n).toString(), if (n in 2..4) -8.0 else 5.0, 12.0, 0.0, provider = "OPEN_METEO", fetchedAtEpochMs = now.toEpochMilliseconds())
        }
        return runBlocking {
            db.dao().upsertWeather(days)
            g.garden.savePlant(PlantEntity(name = "Boris", placeId = placeId, archetypeId = "hardy-potted-conifer", canopyWidthCm = 20.0, potVolumeL = 0.5, acquiredOn = "2026-01-01"))
        }
    }

    private fun trip(leave: LocalDate, back: LocalDate) = read { g.garden.setAway(AwayPeriod(leave, back)) }

    /** The plan as Today reads it; off the main thread, which the screen's own DataStore reads may be waiting for. */
    private suspend fun readPlan(): BeforeYouGo? =
        withContext(Dispatchers.IO) { g.garden.statuses().let { g.garden.beforeYouGo(it, g.garden.alertEvents(it)) } }

    /** Reads [block] off the main thread while the rule keeps the main looper running, so a shown screen cannot deadlock it. */
    private fun <T> read(block: suspend () -> T): T {
        val f = CoroutineScope(Dispatchers.IO).future { block() }
        compose.waitUntil(10_000) { f.isDone }
        return f.get()
    }

    private fun plan(): BeforeYouGo? = read { readPlan() }

    private fun showToday() = compose.setContent {
        OvergrownTheme { if (shown) TodayScreen(onPlant = {}, onAdd = {}, onPlaces = {}, onSettings = {}) else Text("Elsewhere") }
    }

    private fun waitFor(text: String) = compose.waitUntil(10_000) { compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty() }
    private fun waitGone(text: String) = compose.waitUntil(10_000) { compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isEmpty() }

    /** Whether the line reading [text] says it is done. */
    private fun ticked(text: String) =
        compose.onAllNodes(hasText(text) and SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, s(R.string.before_done)))
            .fetchSemanticsNodes().isNotEmpty()

    private fun clickLabel(label: String) = SemanticsMatcher("click label $label") { it.config.getOrElseNullable(SemanticsActions.OnClick) { null }?.label == label }

    /** The water line as the card words it: a soil check first where the planner asks for one. */
    private fun line(w: WaterBefore) =
        s(if (w.checkFirst) R.string.before_check else R.string.before_water, w.status.plant.name, Texts.roundDose(w.doseMl))

    private suspend fun readLogged(plantId: Long, type: String) =
        withContext(Dispatchers.IO) { g.garden.events(plantId).first() }.filter { it.type == type }

    private fun logged(plantId: Long, type: String) = read { readLogged(plantId, type) }

    private suspend fun waterings(plantId: Long) = readLogged(plantId, "WATERED").size

    /** Whether [name]'s water line, whatever its dose, says it is done. */
    private fun waterTicked(name: String) =
        compose.onAllNodes(hasText(name, substring = true) and SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, s(R.string.before_done)))
            .fetchSemanticsNodes().isNotEmpty()

    private fun untickWater(name: String) =
        compose.onNode(hasText(name, substring = true) and clickLabel(s(R.string.before_untick))).performScrollTo().performClick()

    /** Watered on Fern's line, then [answer] to whether water ran out: Fern's pot has holes, so the line asks. */
    private fun waterFern(answer: Int = R.string.no) {
        compose.onNodeWithContentDescription(s(R.string.before_watered_label, "Fern")).performScrollTo().performClick()
        waitFor(s(R.string.plant_watered_question))
        compose.onNode(hasText(s(answer)) and hasClickAction()).performScrollTo().performClick()
    }

    @Test
    fun theWaterLineNamesThePlantAndDoseAndWateredLogsAWatering() {
        garden()
        val fern = plant(g, "Fern", place(g, "Hall"))
        trip(TODAY, day(3))
        val w = plan()!!.water.single()
        assertEquals("Fern", w.status.plant.name)
        val line = line(w)
        assertTrue(line.contains("Fern") && line.contains("${Texts.roundDose(w.doseMl)}\u00A0ml"))
        showToday()
        waitFor(s(R.string.before_title))
        waitFor(line)
        waterFern(R.string.ran_out_little)
        compose.waitUntilRead { waterings(fern) == 1 }
        // "A little" still wetted the pot through.
        assertEquals(true, logged(fern, "WATERED").single().ranOutOfBottom)
        // Its only line done, the card is ready.
        waitFor(s(R.string.before_ready))
    }

    @Test
    fun cancellingTheRunOutQuestionLogsNothing() {
        garden()
        val fern = plant(g, "Fern", place(g, "Hall"))
        trip(TODAY, day(3))
        val line = line(plan()!!.water.single())
        showToday()
        waitFor(line)
        compose.onNodeWithContentDescription(s(R.string.before_watered_label, "Fern")).performScrollTo().performClick()
        waitFor(s(R.string.plant_watered_question))
        compose.onNode(hasText(s(R.string.cancel)) and hasClickAction()).performScrollTo().performClick()
        waitGone(s(R.string.plant_watered_question))
        compose.waitForIdle()
        assertEquals(0, read { waterings(fern) })
        assertTrue(!waterTicked("Fern"))
    }

    @Test
    fun coldInTheTripGetsAProtectLineThatOpensItsWhatToDoPage() {
        garden()
        coldBoris()
        // Back on Friday: the nights ending on Thursday and Friday are away, Saturday's is not.
        trip(TODAY, day(3))
        val e = plan()!!.protect.single().event
        assertEquals(day(2) to day(3), e.start to e.end)
        val line = Texts.eventCard(compose.activity, e, TODAY)
        compose.setContent { OvergrownTheme { App(null) } }
        waitFor(line)
        compose.onNodeWithText(line).performScrollTo().performClick()
        waitFor(s(R.string.help_plants, "Boris"))
    }

    @Test
    fun coldAfterTheReturnGetsNoProtectLine() {
        garden()
        coldBoris()
        trip(TODAY, day(1))
        assertTrue(plan()!!.protect.isEmpty())
        showToday()
        waitFor(s(R.string.before_title))
        compose.onNodeWithContentDescription(s(R.string.before_protect_label, "Boris")).assertDoesNotExist()
    }

    @Test
    fun ticksStayAfterLeavingTodayAndAllTickedIsReadyToGo() {
        garden()
        coldBoris()
        plant(g, "Fern", place(g, "Hall"))
        trip(TODAY, day(3))
        val p = plan()!!
        val water = line(p.water.single())
        val protect = Texts.eventCard(compose.activity, p.protect.single().event, TODAY)
        showToday()
        waitFor(protect)
        compose.onNodeWithContentDescription(s(R.string.before_protect_label, "Boris")).performScrollTo().performClick()
        compose.waitUntil(10_000) { ticked(protect) }
        assertTrue(!ticked(water))

        shown = false
        waitFor("Elsewhere")
        shown = true
        waitFor(protect)
        compose.waitUntil(10_000) { ticked(protect) }
        assertTrue(!ticked(water))

        waterFern()
        waitFor(s(R.string.before_ready))
        waitGone(protect)
        shown = false
        waitFor("Elsewhere")
        shown = true
        waitFor(s(R.string.before_ready))
    }

    @Test
    fun aPlantHeldForFrostGetsItsOwnLineAndIsNotReadyUntilTicked() {
        garden()
        // Boris found bone dry on the balcony with frost from tonight: held today, due again while away.
        val placeId = runBlocking { g.garden.savePlace(BALCONY.copy(id = 0)) }
        val days = (0..9).map { n ->
            WeatherDayEntity(placeId, day(n).toString(), if (n >= 1) -2.0 else 5.0, 8.0, 0.0, provider = "OPEN_METEO", fetchedAtEpochMs = now.toEpochMilliseconds())
        }
        runBlocking {
            db.dao().upsertWeather(days)
            val boris = g.garden.savePlant(PlantEntity(name = "Boris", placeId = placeId, archetypeId = "hardy-potted-conifer", canopyWidthCm = 30.0, potVolumeL = 2.0, acquiredOn = "2026-01-01"))
            g.garden.checkIn(boris, "BONE_DRY")
        }
        plant(g, "Fern", place(g, "Hall"))
        trip(TODAY, day(3))
        val p = plan()!!
        val reason = p.held.single().reason
        val held = s(R.string.before_held, "Boris", Texts.action(compose.activity, Action.Hold(reason)))
        // The line is one sentence with one colon and no capital after it.
        assertEquals("Boris. Due, but wait: frost tonight. Check it when you're back", held)
        showToday()
        waitFor(held)

        waterFern()
        compose.waitUntil(10_000) { waterTicked("Fern") }
        assertTrue(compose.onAllNodes(hasText(s(R.string.before_ready))).fetchSemanticsNodes().isEmpty())

        compose.onNodeWithContentDescription(s(R.string.before_protect_label, "Boris")).performScrollTo().performClick()
        waitFor(s(R.string.before_ready))
    }

    @Test
    fun tappingADoneLineMarksItNotDone() {
        garden()
        coldBoris()
        trip(TODAY, day(3))
        val protect = Texts.eventCard(compose.activity, plan()!!.protect.single().event, TODAY)
        showToday()
        waitFor(protect)
        compose.onNodeWithContentDescription(s(R.string.before_protect_label, "Boris")).performScrollTo().performClick()
        // Its only line done, the card is ready; ticked in a second line it would read done and offer to undo.
        waitFor(s(R.string.before_ready))

        // Saved through read: a bare runBlocking here would block the main looper that Today is composed on.
        read { g.garden.savePlant(PlantEntity(name = "Fern", placeId = place(g, "Hall"), canopyWidthCm = 27.0, potVolumeL = 2.0, acquiredOn = "2026-01-01")) }
        g.changed()
        waitFor(protect)
        compose.waitUntil(10_000) { ticked(protect) }
        compose.onNode(hasText(protect) and clickLabel(s(R.string.before_untick))).performScrollTo().performClick()
        compose.waitUntil(10_000) { !ticked(protect) }
        compose.onNodeWithContentDescription(s(R.string.before_protect_label, "Boris")).assertExists()
        assertTrue(plan()!!.protectLeft == 1)
    }

    @Test
    fun aWateringTickedDaysBeforeLeavingStaysTickedAndUntickingDeletesIt() {
        garden()
        coldBoris()
        val fern = plant(g, "Fern", place(g, "Hall"))
        // Leaving in two days: a watering today is older than the day before leaving, yet stays ticked today.
        trip(day(2), day(5))
        assertTrue("Fern" in plan()!!.water.map { it.status.plant.name })
        showToday()
        waitFor(s(R.string.before_title))
        waterFern()
        compose.waitUntilRead { waterings(fern) == 1 }
        assertEquals(false, logged(fern, "WATERED").single().ranOutOfBottom)
        compose.waitUntil(10_000) { waterTicked("Fern") }
        compose.waitUntilRead { readPlan()!!.ticks.isNotEmpty() }
        assertTrue(waterTicked("Fern"))
        compose.onNodeWithText(s(R.string.before_fine, "Fern")).assertDoesNotExist()

        untickWater("Fern")
        compose.waitUntilRead { waterings(fern) == 0 }
        compose.waitUntil(10_000) { !waterTicked("Fern") }
        compose.waitUntilRead { readPlan()!!.ticks.isEmpty() }
        // Back to do, after the reload that follows the delete.
        compose.waitUntil(10_000) { compose.onAllNodes(hasContentDescription(s(R.string.before_watered_label, "Fern"))).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test
    fun untickingKeepsAnEarlierWatering() {
        garden()
        val fern = plant(g, "Fern", place(g, "Hall"))
        trip(TODAY, day(3))
        val earlier = read { g.garden.watered(fern, ranOutOfBottom = false) }
        // Watered today before the card, Fern needs nothing more; a tick of its line logs a second watering.
        assertTrue(plan()!!.water.isEmpty())
        read { g.garden.tickBefore("water-$fern", g.garden.watered(fern, ranOutOfBottom = false)) }
        assertEquals(2, logged(fern, "WATERED").size)
        read { g.garden.untickBefore("water-$fern") }
        assertEquals(listOf(earlier), logged(fern, "WATERED").map { it.id })
    }

    @Test
    fun stillMoistAnswersTheSoilCheckAndUntickingDeletesTheAnswer() {
        garden()
        coldBoris()
        val fern = plant(g, "Fern", place(g, "Hall"))
        trip(TODAY, day(3))
        val w = plan()!!.water.single()
        assertTrue(w.checkFirst)
        // The wettest band, as Today's soil card logs it; the question's own first answer is the OK band here.
        val moist = Moisture.TOO_WET
        assertEquals(Moisture.OK, Texts.soilQuestion(w.status).answers.first().second)
        showToday()
        waitFor(line(w))
        compose.onNodeWithContentDescription(s(R.string.before_moist_label, "Fern")).performScrollTo().performClick()
        compose.waitUntilRead { readLogged(fern, "CHECK_IN").size == 1 }
        assertEquals(moist.name, logged(fern, "CHECK_IN").single().moisture)
        assertEquals(0, logged(fern, "WATERED").size)
        compose.waitUntil(10_000) { waterTicked("Fern") }
        compose.waitUntilRead { readPlan()!!.checked == setOf(w.tick) }

        untickWater("Fern")
        compose.waitUntilRead { readLogged(fern, "CHECK_IN").isEmpty() }
        compose.waitUntil(10_000) { !waterTicked("Fern") }
        compose.waitUntilRead { readPlan()!!.ticks.isEmpty() }
        // Back to do, after the reload that follows the delete.
        compose.waitUntil(10_000) { compose.onAllNodes(hasContentDescription(s(R.string.before_moist_label, "Fern"))).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test
    fun theCardGoesWhenTheLeaveDayEnds() {
        garden(Instant.parse("2026-11-25T23:59:58Z"))
        plant(g, "Fern", place(g, "Hall"))
        trip(day(1), day(4))
        showToday()
        waitFor(s(R.string.before_title))
        now = Instant.parse("2026-11-26T00:00:01Z")
        waitGone(s(R.string.before_title))
        // The trip itself goes on.
        waitFor(s(R.string.away_im_back))
    }

    @Test
    fun imBackOrANewTripClearsTheCardAndItsTicks() {
        garden()
        plant(g, "Fern", place(g, "Hall"))
        trip(TODAY, day(3))
        val line = line(plan()!!.water.single())
        showToday()
        waitFor(line)
        waterFern()
        waitFor(s(R.string.before_ready))
        // The card ticks the line at the tap and stores the tick after it; a new trip saved before that lands gets it.
        compose.waitUntilRead { readPlan()!!.ticks.isNotEmpty() }

        // A new trip starts with nothing ticked: Fern, watered today, needs nothing before it.
        trip(TODAY, day(2))
        g.changed()
        waitGone(s(R.string.before_ready))
        waitFor(s(R.string.before_fine, "Fern"))
        assertTrue(read { g.settings.awayTicks.first() }.isEmpty())

        compose.onNodeWithText(s(R.string.away_im_back)).performScrollTo().performClick()
        waitGone(s(R.string.before_title))
    }
}

/**
 * Waits until [check] holds, reading it off the main thread. Under Robolectric the test thread is the main looper: a
 * blocking read there can wait on work only that looper runs, and then hangs the run instead of timing out.
 */
internal fun ComposeTestRule.waitUntilRead(timeoutMillis: Long = 10_000, check: suspend () -> Boolean) {
    var read: CompletableFuture<Boolean>? = null
    waitUntil(timeoutMillis) {
        val r = read ?: CoroutineScope(Dispatchers.IO).future { check() }.also { read = it }
        when {
            !r.isDone -> false
            r.get() -> true
            else -> { read = null; false }
        }
    }
}
