// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.ui

import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import com.kostavukicevic.plants.App
import com.kostavukicevic.plants.Graph
import com.kostavukicevic.plants.R
import com.kostavukicevic.plants.data.AwayPeriod
import com.kostavukicevic.plants.data.EventEntity
import com.kostavukicevic.plants.data.GardenDao
import com.kostavukicevic.plants.data.GardenDb
import com.kostavukicevic.plants.data.PlantEntity
import com.kostavukicevic.plants.engine.Action
import com.kostavukicevic.plants.engine.Moisture
import com.kostavukicevic.plants.ui.theme.OvergrownTheme
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicInteger
import kotlin.time.Duration.Companion.days
import kotlin.time.Instant

/** What each answer hands the app, and the widths the card suggests. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w360dp-h1600dp-xhdpi")
class GrowthCardTest {

    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(RegisterHostActivity()).around(compose)

    private val answers = mutableListOf<Double>()
    private var shown by mutableStateOf(0)

    private fun show(lastCm: Double = 40.0) = compose.setContent {
        // A new key is a card seen for the first time.
        key(shown) {
            OvergrownTheme(dark = false) {
                GrowthCard(fixture("Boris").plant.copy(canopyWidthCm = lastCm), onAnswer = { answers += it }, onNotNow = {})
            }
        }
    }

    private fun answerTo(label: String): Double {
        shown++
        answers.clear()
        compose.onNodeWithText(label).performClick()
        compose.waitForIdle()
        return answers.single()
    }

    @Test
    fun suggestedWidthsAreWiderAndDifferent() {
        assertEquals(listOf(6, 7, 8), widerThan(5.0))
        assertEquals(listOf(9, 10, 12), widerThan(8.0))
        assertEquals(listOf(15, 18, 21), widerThan(14.0))
        assertEquals(listOf(45, 50, 60), widerThan(40.0))
        assertEquals(listOf(100, 110, 140), widerThan(90.0))
        assertEquals(listOf(260, 280, 300), widerThan(250.0))
    }

    /** Every width the form takes, in half centimetres: three rising whole widths it takes too, fewer only where three do not fit. */
    @Test
    fun suggestedWidthsHoldForEveryWidth() {
        for (half in 1..600) {
            val last = half / 2.0
            val wider = widerThan(last)
            assertEquals("$last", minOf(3, 300 - last.toInt()), wider.size)
            assertEquals("$last: $wider", wider.distinct().sorted(), wider)
            assertTrue("$last: $wider", wider.all { it > last && width(it.toString()) != null })
        }
    }

    @Test
    fun eachButtonAnswersWithItsWidth() {
        show()
        assertEquals(40.0, answerTo("Same"), 0.0)
        for (w in listOf(45, 50, 60)) assertEquals(w.toDouble(), answerTo("$w\u00A0cm"), 0.0)
        // I6: a button that shows only a width says what it is.
        compose.onNodeWithContentDescription("Same size, 40\u00A0cm wide").assertExists()
        compose.onNodeWithContentDescription("45\u00A0cm wide").assertExists()
    }

    /** "Same" keeps a stored width as it is, not as it is shown. */
    @Test
    fun sameKeepsTheStoredWidth() {
        show(lastCm = 33.333)
        compose.onNodeWithText("Last width: 33.3\u00A0cm.").assertExists()
        assertEquals(33.333, answerTo("Same"), 0.0)
    }

    /** At the widest the form takes, "Same" and "Other width" are left. */
    @Test
    fun atTheWidestThereIsNothingWiderToPick() {
        show(lastCm = 300.0)
        assertEquals(300.0, answerTo("Same"), 0.0)
        compose.onNodeWithText("Other width").assertExists()
    }

    /** The field takes a narrower width too, and refuses what the edit form refuses. */
    @Test
    fun otherWidthTakesWhatTheEditFormTakes() {
        show()
        compose.onNodeWithText("Other width").performClick()
        for (bad in listOf("0", "301", "x")) {
            compose.onNode(hasSetTextAction()).performTextReplacement(bad)
            compose.onNodeWithText("Save").performClick()
            assertEquals(1, compose.onAllNodes(hasText("Enter a width above 0 and up to 300 cm.")).fetchSemanticsNodes().size)
        }
        assertEquals(emptyList<Double>(), answers)
        compose.onNode(hasSetTextAction()).performTextReplacement("25")
        compose.onNode(hasSetTextAction()).performImeAction()
        assertEquals(listOf(25.0), answers)
    }
}

/** The growth question on the real Today screen (D173), on a day in June. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w360dp-h1600dp-xhdpi")
class GrowthOnTodayTest {

    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(RegisterHostActivity()).around(compose)

    private lateinit var g: Graph
    private lateinit var db: GardenDb
    private var now = Instant.parse("2026-06-10T10:00:00Z")
    private val june = LocalDate(2026, 6, 10)
    private var hall = 0L

    /** Today, or another screen in its place. */
    private var onToday by mutableStateOf(true)
    private var opened: Long? = null

    private fun s(id: Int, vararg args: Any) = compose.activity.getString(id, *args)
    private fun question(name: String) = s(R.string.growth_title, name)
    private val saved50 get() = s(R.string.growth_saved, "50")

    private fun garden() {
        fixedClockGraph({ now }).let { (graph, d) -> g = graph; db = d }
        runBlocking { g.settings.clearAway(); g.settings.forgetEventIds() }
        hall = place(g, "Hall")
    }

    /** A plant 40 cm wide added on [added]; with [watered] it needs nothing on the day it is asked about. */
    private fun plant(name: String, added: LocalDate = LocalDate(2026, 3, 1), watered: LocalDate? = june.minus(DatePeriod(days = 1))): Long = runBlocking {
        val id = db.dao().upsertPlant(PlantEntity(name = name, placeId = hall, canopyWidthCm = 40.0, potVolumeL = 4.0, acquiredOn = "2026-01-01", addedOn = added.toString()))
        watered?.let { log(id, it, "WATERED") }
        id
    }

    private suspend fun log(plantId: Long, day: LocalDate, type: String, moisture: Moisture? = null) {
        db.dao().insertEvent(EventEntity(plantId = plantId, date = day.toString(), type = type, ranOutOfBottom = if (type == "WATERED") true else null, moisture = moisture?.name))
    }

    // Off the main thread, which the screen's own reads may be waiting for.
    private fun <T> read(block: suspend () -> T): T = runBlocking { withContext(Dispatchers.IO) { block() } }
    private fun sized(plantId: Long) = read { g.garden.events(plantId).first() }.filter { it.type == "SIZED" }
    private fun stored(plantId: Long) = read { g.garden.plant(plantId) }!!.canopyWidthCm

    @Composable
    private fun Today() = OvergrownTheme {
        if (onToday) HomeScreen(onPlant = { opened = it }, onAdd = {}, onPlaces = {}, onSettings = {}, onBackHome = { onToday = false }) else Text("Elsewhere")
    }

    private fun show() = compose.setContent { Today() }

    private fun count(text: String) = compose.onAllNodes(hasText(text)).fetchSemanticsNodes().size
    private fun waitFor(text: String, ms: Long = 10_000) = compose.waitUntil(ms) { count(text) > 0 }
    private fun waitGone(text: String) = compose.waitUntil(10_000) { count(text) == 0 }
    private fun tap(text: String) = compose.onNodeWithText(text).performScrollTo().performClick()
    private fun action(text: String) = compose.onNodeWithText(text).fetchSemanticsNode().config[SemanticsActions.OnClick].action!!
    private fun top(text: String) = compose.onAllNodes(hasText(text), useUnmergedTree = true).fetchSemanticsNodes().first().positionInRoot.y

    /** The question comes from a query of its own after the cards, so its absence is watched for a while. */
    private fun assertNeverAsks(name: String) {
        assertThrows(ComposeTimeoutException::class.java) { waitFor(question(name), 2_000) }
    }

    /** Draws Today one frame at a time and runs [check] on each, until [done] holds. */
    private fun eachFrame(done: () -> Boolean, check: () -> Unit) {
        compose.mainClock.autoAdvance = false
        compose.waitUntil(10_000) { compose.mainClock.advanceTimeByFrame(); check(); done() }
        compose.mainClock.autoAdvance = true
    }

    private fun eachFrame(count: Int, check: () -> Unit) {
        var frames = 0
        eachFrame({ ++frames >= count }, check)
    }

    /**
     * As [eachFrame], but the clock moves only when there is something to draw. The reads take real time and the second
     * Today waits for them is on the test's clock, so a slow disk does not use it up.
     */
    private fun eachChange(done: () -> Boolean, check: () -> Unit) = compose.waitUntil(10_000) {
        if (Recomposer.runningRecomposers.value.any { it.hasPendingWork }) compose.mainClock.advanceTimeByFrame()
        // Runs what the reads that ended resume, at the same time on the clock.
        else compose.mainClock.advanceTimeBy(0, ignoreFrameDuration = true)
        check()
        done()
    }

    /** Holds back every read of all plants after the first until [gate] opens: the first is the statuses', the next the growth question's. */
    private fun holdGrowthRead(gate: CompletableDeferred<Unit>): () -> Boolean {
        val reads = AtomicInteger()
        interceptDao(g) { method, args, real ->
            // Suspends and does not block: the screen reads on the main thread.
            val held = object : GardenDao by real {
                override suspend fun allPlants(): List<PlantEntity> {
                    if (reads.incrementAndGet() > 1) gate.await()
                    return real.allPlants()
                }
            }
            callReal(method, args, held)
        }
        return { reads.get() > 1 }
    }

    /** Holds back the store of a width until [gate] opens. Blocks the app scope's thread, never the main one. */
    private fun holdStore(gate: CountDownLatch) = interceptDao(g) { method, args, real ->
        if (method.name == "insertSized") gate.await()
        callReal(method, args, real)
    }

    private fun remakeScreen() {
        onToday = false
        waitFor("Elsewhere")
        onToday = true
    }

    @Test
    fun oneTapStoresTheWidthAndUndoTakesItBack() {
        garden()
        val fern = plant("Fern")
        show()
        waitFor(question("Fern"))
        tap("50\u00A0cm")
        waitFor(saved50)
        assertEquals(listOf(50.0 to june.toString()), sized(fern).map { it.widthCm to it.date })
        assertEquals(50.0, stored(fern), 0.0)
        compose.onNodeWithText(question("Fern")).assertDoesNotExist()

        tap(s(R.string.undo))
        waitFor(question("Fern"))
        waitGone(saved50)
        assertEquals(emptyList<EventEntity>(), sized(fern))
        assertEquals(40.0, stored(fern), 0.0)

        // The question that came back takes an answer like the first one.
        tap(s(R.string.growth_same))
        waitFor(s(R.string.growth_saved, "40"))
        assertEquals(listOf(40.0), sized(fern).map { it.widthCm })
    }

    @Test
    fun aDoubleTapStoresOneWidth() {
        garden()
        val fern = plant("Fern")
        show()
        waitFor(question("Fern"))
        val tap = action("50\u00A0cm")
        compose.runOnUiThread { tap(); tap() }
        waitFor(saved50)
        // Both would be stored by now: the reload that follows a stored width has read the plants again.
        assertNeverAsks("Fern")
        assertEquals(1, sized(fern).size)
    }

    @Test
    fun theQuestionStaysUntilTheSavedLineTakesItsPlace() {
        garden()
        val fern = plant("Fern")
        val gate = CountDownLatch(1)
        holdStore(gate)
        show()
        waitFor(question("Fern"))
        val tile = top("Fern")
        val tap = action("50\u00A0cm")
        try {
            compose.runOnUiThread { tap() }
            fun stays() {
                assertEquals("the question", 1, count(question("Fern")))
                assertEquals("the tile's place", tile, top("Fern"))
            }
            eachFrame(10, ::stays)
            // Nothing else is taken meanwhile, and a reload leaves the question alone.
            val other = action("60\u00A0cm")
            val notNow = action(s(R.string.growth_not_now))
            compose.runOnUiThread { other(); notNow() }
            g.changed()
            eachFrame(30, ::stays)
        } finally {
            gate.countDown()
        }
        eachFrame({ count(saved50) > 0 }) { assertEquals("the question or the saved line", 1, count(question("Fern")) + count(saved50)) }
        assertNeverAsks("Fern")
        assertEquals(listOf(50.0), sized(fern).map { it.widthCm })
        assertEquals(emptyMap<Long, LocalDate>(), read { g.settings.growthNotNow.first() })
    }

    /** Its plant deleted while the width is being stored: the question goes, and the next one takes an answer. */
    @Test
    fun aWidthThatCannotBeStoredLeavesNoDeadCard() {
        garden()
        val fern = plant("Fern")
        val ivy = plant("Ivy", added = LocalDate(2026, 3, 2))
        val gate = CountDownLatch(1)
        holdStore(gate)
        show()
        waitFor(question("Fern"))
        try {
            tap("50\u00A0cm")
            read { g.garden.deletePlant(fern) }
        } finally {
            gate.countDown()
        }
        waitFor(question("Ivy"))
        compose.onNodeWithText(question("Fern")).assertDoesNotExist()
        tap("50\u00A0cm")
        waitFor(saved50)
        assertEquals(listOf(50.0), sized(ivy).map { it.widthCm })
    }

    @Test
    fun theTilesAreNeverDrawnWithoutTheCard() {
        garden()
        plant("Fern")
        val gate = CompletableDeferred<Unit>()
        val held = holdGrowthRead(gate)
        compose.mainClock.autoAdvance = false
        show()
        fun together() = assertTrue("tiles without the card", count("Fern") == 0 || count(question("Fern")) > 0)
        eachChange(held, ::together)
        // Time for the reads beside this one, after which the tiles could be drawn.
        var turns = 0
        eachChange({ ++turns >= 50 }, ::together)
        gate.complete(Unit)
        eachChange({ count("Fern") > 0 }, ::together)
        // Nor does a reload take the page or the card away.
        g.changed()
        eachFrame(30) { assertTrue("page and card", count("Fern") > 0 && count(question("Fern")) > 0) }
    }

    @Test
    fun aSlowGrowthReadDoesNotKeepTodayEmpty() {
        garden()
        plant("Fern")
        val gate = CompletableDeferred<Unit>()
        holdGrowthRead(gate)
        show()
        waitFor("Fern")
        compose.onNodeWithText(question("Fern")).assertDoesNotExist()
        gate.complete(Unit)
        waitFor(question("Fern"))
    }

    @Test
    fun notNowHidesTheCardAndKeepsItHidden() {
        garden()
        val fern = plant("Fern")
        plant("Ivy", added = LocalDate(2026, 3, 2))
        show()
        waitFor(question("Fern"))
        tap(s(R.string.growth_not_now))
        waitGone(question("Fern"))
        compose.waitUntil(10_000) { read { g.settings.growthNotNow.first() } == mapOf(fern to june) }
        remakeScreen()
        waitFor("Fern")
        // Nor is the next plant brought up in its place that day.
        assertNeverAsks("Fern")
        compose.onNodeWithText(question("Ivy")).assertDoesNotExist()
        assertEquals(emptyList<EventEntity>(), sized(fern))
        // The next day it is the next plant's turn.
        now += 1.days
        remakeScreen()
        waitFor(question("Ivy"))
    }

    @Test
    fun noSecondPlantOnTheDayOfAnAnswer() {
        garden()
        plant("Fern")
        plant("Ivy", added = LocalDate(2026, 3, 2))
        show()
        waitFor(question("Fern"))
        compose.onNodeWithText(question("Ivy")).assertDoesNotExist()
        tap("50\u00A0cm")
        waitFor(saved50)
        assertNeverAsks("Ivy")
        remakeScreen()
        waitFor("Ivy")
        assertNeverAsks("Ivy")
        // Left, the saved line is gone too.
        compose.onNodeWithText(saved50).assertDoesNotExist()
        now += 1.days
        remakeScreen()
        waitFor(question("Ivy"))
    }

    @Test
    fun aScreenLeftOpenOverMidnightAsksTheNextPlant() {
        now = Instant.parse("2026-06-10T23:59:58Z")
        garden()
        plant("Fern")
        plant("Ivy", added = LocalDate(2026, 3, 2))
        show()
        waitFor(question("Fern"))
        tap("50\u00A0cm")
        waitFor(saved50)
        now = Instant.parse("2026-06-11T00:00:01Z")
        waitFor(question("Ivy"))
        compose.onNodeWithText(saved50).assertDoesNotExist()
    }

    @Test
    fun outOfSeasonNothingIsAsked() {
        now = Instant.parse("2026-11-10T10:00:00Z")
        garden()
        plant("Fern", watered = LocalDate(2026, 11, 9))
        show()
        waitFor("Fern")
        assertNeverAsks("Fern")
        // The same plant in season.
        now = Instant.parse("2027-04-01T10:00:00Z")
        read { log(db.dao().allPlants().single().id, LocalDate(2027, 3, 31), "WATERED") }
        g.changed()
        waitFor(question("Fern"))
    }

    @Test
    fun duringATripNothingIsAsked() {
        garden()
        plant("Fern")
        runBlocking { g.garden.setAway(AwayPeriod(june, june.plus(DatePeriod(days = 3)))) }
        show()
        waitFor(s(R.string.away_until, "Saturday"))
        assertNeverAsks("Fern")
        read { g.settings.clearAway() }
        g.changed()
        waitFor(question("Fern"))
    }

    @Test
    fun onTheReturnNothingIsAskedBeforeImBack() {
        garden()
        plant("Fern")
        // Waited while away: a return with nothing to do has no "I'm back".
        plant("Ivy", added = LocalDate(2026, 6, 1), watered = null)
        now -= 4.days
        runBlocking { g.garden.setAway(AwayPeriod(june.minus(DatePeriod(days = 3)), june)); g.scheduler.reschedule() }
        now += 4.days
        show()
        waitFor(s(R.string.away_im_back))
        assertNeverAsks("Fern")
        tap(s(R.string.away_im_back))
        waitFor("Elsewhere")
        onToday = true
        waitFor(question("Fern"))
    }

    /** Fern needs a soil check, so Ivy is asked, though Fern waits longer. Its own turn comes once the soil is answered. */
    @Test
    fun aPlantWithASoilCheckIsNotAskedAndTheCardIsUnderTheCheck() {
        garden()
        val fern = plant("Fern", watered = null)
        val ivy = plant("Ivy", added = LocalDate(2026, 3, 2))
        assertTrue(runBlocking { g.garden.status(fern) }!!.today is Action.CheckSoil)
        show()
        waitFor(s(R.string.today_soil_question))
        waitFor(question("Ivy"))
        assertNeverAsks("Fern")
        val soil = top(s(R.string.today_soil_question))
        val card = top(question("Ivy"))
        assertTrue("under the soil check", soil < card)
        assertTrue("above the tiles", card < top("Ivy"))
        read { g.garden.deletePlant(ivy) }
        g.changed()
        waitGone(question("Ivy"))
        assertNeverAsks("Fern")
        read { g.garden.checkIn(fern, Moisture.TOO_WET.name) }
        g.changed()
        waitFor(question("Fern"))
    }

    @Test
    fun aPlantToWaterIsNotAsked() {
        garden()
        val fern = plant("Fern", watered = null)
        // Cycles of dry, watered and OK halfway, the last seventeen days ago: the engine is sure enough to say water.
        runBlocking {
            for (k in 9 downTo 1) {
                val day = 3 + k * 14
                log(fern, june.minus(DatePeriod(days = day)), "CHECK_IN", Moisture.DRY_OR_BONE_DRY)
                log(fern, june.minus(DatePeriod(days = day)), "WATERED")
                if (k > 1) log(fern, june.minus(DatePeriod(days = day - 7)), "CHECK_IN", Moisture.OK)
            }
        }
        assertTrue(runBlocking { g.garden.status(fern) }!!.today is Action.WaterNow)
        assertEquals("due but for the water", fern, runBlocking { g.garden.growthQuestion(emptySet()) }?.id)
        show()
        waitFor(s(R.string.plant_watered))
        assertNeverAsks("Fern")
    }

    @Test
    fun rotationKeepsTheOpenFieldAndTheSavedLine() {
        garden()
        val fern = plant("Fern")
        val tester = StateRestorationTester(compose)
        tester.setContent { Today() }
        waitFor(question("Fern"))
        tap(s(R.string.growth_other_width))
        compose.onNode(hasSetTextAction()).performTextInput("47.5")
        tester.emulateSavedInstanceStateRestore()
        waitFor(question("Fern"))
        compose.onNode(hasSetTextAction() and hasText("47.5")).assertExists()
        tap(s(R.string.save))
        val saved = s(R.string.growth_saved, "47.5")
        waitFor(saved)
        tester.emulateSavedInstanceStateRestore()
        waitFor(saved)
        assertEquals(47.5, stored(fern), 0.0)
        tap(s(R.string.undo))
        waitFor(question("Fern"))
        assertEquals(40.0, stored(fern), 0.0)
    }

    /** Its event or its plant deleted elsewhere while the saved line shows: "Undo" has nothing left to delete. */
    @Test
    fun undoAfterTheEventOrThePlantIsGoneDoesNothingElse() {
        garden()
        val fern = plant("Fern")
        val ivy = plant("Ivy", added = LocalDate(2026, 5, 20))
        show()
        waitFor(question("Fern"))
        tap("50\u00A0cm")
        waitFor(saved50)
        val before = read { g.garden.events(ivy).first() }
        // The button's action, taken before the delete: a reload still under way may bring the question back in its place.
        var undo = action(s(R.string.undo))
        read { g.garden.deleteEvent(sized(fern).single().id) }
        compose.runOnUiThread { undo() }
        waitFor(question("Fern"))
        assertEquals(40.0, stored(fern), 0.0)

        tap("50\u00A0cm")
        waitFor(saved50)
        undo = action(s(R.string.undo))
        read { g.garden.deletePlant(fern) }
        compose.runOnUiThread { undo() }
        waitGone(saved50)
        assertEquals(before, read { g.garden.events(ivy).first() })
        assertEquals(40.0, stored(ivy), 0.0)
    }

    @Test
    fun addAPhotoOpensThePlant() {
        garden()
        val fern = plant("Fern")
        show()
        waitFor(question("Fern"))
        tap("50\u00A0cm")
        waitFor(saved50)
        tap(s(R.string.growth_add_photo))
        compose.waitUntil(10_000) { opened == fern }
    }

    /** The whole app with animations on, in the plain voice, whose mark does not move: the question and Fern's tile come to rest together. */
    private fun assertTheAppRests() {
        Settings.Global.putFloat(compose.activity.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
        compose.setContent { OvergrownTheme { App(null) } }
        waitFor(question("Fern"))
        compose.waitForIdle()
        compose.onNodeWithText("Fern").assertExists()
    }

    @Test
    fun theAppRestsWhileTheQuestionAndTheTileShow() {
        garden()
        plant("Fern")
        assertTheAppRests()
        tap("50\u00A0cm")
        waitFor(saved50)
        tap(s(R.string.growth_add_photo))
        waitFor(s(R.string.edit))
        compose.waitForIdle()
    }

    @Test
    fun theAppRestsWithAPicturedPlantToo() {
        garden()
        val fern = plant("Fern")
        runBlocking { g.garden.setPicture(fern, g.garden.addPhoto(fern, testPhoto())) }
        assertTheAppRests()
        val picture = hasContentDescription(s(R.string.photo_of_plant, "Fern"))
        compose.waitUntil(10_000) { compose.onAllNodes(picture, useUnmergedTree = true).fetchSemanticsNodes().size == 2 }
        compose.waitForIdle()
    }
}
