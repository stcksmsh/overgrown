// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.height
import com.dropbox.differ.SimpleImageComparator
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.captureScreenRoboImage
import com.kostavukicevic.plants.Graph
import com.kostavukicevic.plants.R
import com.kostavukicevic.plants.Texts
import com.kostavukicevic.plants.data.CalibrationEntity
import com.kostavukicevic.plants.data.EventEntity
import com.kostavukicevic.plants.data.GardenDb
import com.kostavukicevic.plants.data.PlaceEntity
import com.kostavukicevic.plants.data.PlantEntity
import com.kostavukicevic.plants.engine.WaterStrategy
import com.kostavukicevic.plants.ui.theme.OvergrownTheme
import com.kostavukicevic.plants.ui.theme.Spacing
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.util.TimeZone
import kotlin.time.Instant

/**
 * The plant screen's history and weighing lists scroll inside a capped height instead of growing the page; golden
 * images (light, 1.0x) of each long list scrolled to its top and to its bottom.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class HistoryScrollTest {

    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(RegisterHostActivity()).around(compose)

    private lateinit var g: Graph
    private lateinit var db: GardenDb
    private var plantId = 0L
    private val day = 86_400_000L

    private var zone: TimeZone? = null

    // Weighing times are shown in the device's zone; pin it so the goldens match on every machine.
    @Before
    fun setUp() {
        zone = TimeZone.getDefault()
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
        val (graph, database) = fixedClockGraph()
        g = graph
        db = database
        plantId = runBlocking {
            val placeId = g.garden.savePlace(PlaceEntity(name = "Hall", outdoor = false, latitude = 44.8, longitude = 20.5))
            g.garden.savePlant(PlantEntity(name = "Fern", placeId = placeId, canopyWidthCm = 27.0, potVolumeL = 2.0, acquiredOn = "2026-01-01"))
        }
    }

    @After
    fun restoreZone() = TimeZone.setDefault(zone)

    private fun s(id: Int, vararg args: Any) = compose.activity.getString(id, *args)

    /** [n] daily check-ins ending yesterday, oldest first. */
    private fun checkIns(n: Int): List<EventEntity> = runBlocking {
        val yesterday = LocalDate(2026, 11, 23)
        (n - 1 downTo 0).map { i ->
            val e = EventEntity(plantId = plantId, date = yesterday.minus(DatePeriod(days = i)).toString(), type = "CHECK_IN", moisture = "DRY")
            e.copy(id = db.dao().insertEvent(e))
        }
    }

    /** [n] weighings a day apart ending a day ago, oldest first. */
    private fun weighings(n: Int): List<CalibrationEntity> = runBlocking {
        g.settings.setWeighing(true)
        val t = PLANT_TEST_NOW.toEpochMilliseconds()
        for (i in n downTo 1) db.dao().insertCalibration(CalibrationEntity(plantId = plantId, atEpochMs = t - i * day, grams = 2000.0 + i, note = ""))
        withContext(Dispatchers.IO) { g.garden.calibration(plantId).first() }
    }

    private fun eventLine(e: EventEntity) = historyLine(compose.activity, e, WaterStrategy.DRY_TOP_PART)

    private fun weighingLine(e: CalibrationEntity) =
        s(R.string.calibration_entry, Texts.dateTime(compose.activity, Instant.fromEpochMilliseconds(e.atEpochMs)), Texts.grams(compose.activity, e.grams), e.note)

    private fun start(waitForRow: String) {
        compose.setContent { OvergrownTheme { PlantScreen(plantId, onBack = {}, onEdit = {}) } }
        compose.waitUntil(15_000) { compose.onAllNodes(hasContentDescription(s(R.string.entry_menu_named, waitForRow))).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun height(tag: String): Dp = compose.onNodeWithTag(tag).getUnclippedBoundsInRoot().height

    /**
     * Brings the list onto the page, then scrolls the list itself to the first node matching [m] with its scroll
     * actions, the ones TalkBack's swipe uses. The page's scroll does not reach into the list, so both steps are needed.
     */
    private fun reach(tag: String, m: SemanticsMatcher) {
        compose.onNodeWithTag(tag).performScrollTo()
        compose.onNodeWithTag(tag).performScrollToNode(m)
        compose.onNode(m).assertIsDisplayed()
    }

    @Test
    fun fiftyEventsScrollInsideTheCapAndTheOldestCanBeReached() {
        val events = checkIns(50)
        start(eventLine(events.last()))
        val h = height(HISTORY_LIST_TAG)
        assertTrue("history list is $h, cap ${Spacing.listCap}", h <= Spacing.listCap)
        reach(HISTORY_LIST_TAG, hasText(eventLine(events.first())))
    }

    @Test
    fun aShortHistoryTakesOnlyItsOwnHeight() {
        val events = checkIns(2)
        start(eventLine(events.last()))
        val h = height(HISTORY_LIST_TAG)
        assertTrue("history list is $h, cap ${Spacing.listCap}", h < Spacing.listCap)
    }

    @Test
    fun thirtyWeighingsScrollInsideTheCapAndTheOldestCanBeReached() {
        val entries = weighings(30)
        start(weighingLine(entries.last()))
        val h = height(WEIGHING_LIST_TAG)
        assertTrue("weighing list is $h, cap ${Spacing.listCap}", h <= Spacing.listCap)
        reach(WEIGHING_LIST_TAG, hasText(weighingLine(entries.first())))
    }

    @OptIn(ExperimentalRoborazziApi::class)
    private fun captureTopAndBottom(name: String, tag: String, oldest: String) {
        val exact = RoborazziOptions(
            compareOptions = RoborazziOptions.CompareOptions(changeThreshold = 0f, imageComparator = SimpleImageComparator(maxDistance = 0f)),
        )
        compose.waitForIdle()
        captureScreenRoboImage("src/test/snapshots/history_${name}_top_light_1.0x.png", roborazziOptions = exact)
        reach(tag, hasText(oldest))
        compose.waitForIdle()
        captureScreenRoboImage("src/test/snapshots/history_${name}_bottom_light_1.0x.png", roborazziOptions = exact)
    }

    // Tall enough to show the whole page, as PlantScreenshotTest.
    @Test
    @Config(qualifiers = "w400dp-h1800dp-xhdpi")
    fun longHistoryGoldens() {
        val events = checkIns(50)
        start(eventLine(events.last()))
        captureTopAndBottom("events", HISTORY_LIST_TAG, eventLine(events.first()))
    }

    // Taller than the history capture: the weighing form sits above the list, so 1800 dp ends inside the list.
    @Test
    @Config(qualifiers = "w400dp-h2000dp-xhdpi")
    fun longWeighingGoldens() {
        val entries = weighings(30)
        start(weighingLine(entries.last()))
        captureTopAndBottom("weighings", WEIGHING_LIST_TAG, weighingLine(entries.first()))
    }

    @Test
    fun editOnTheOldestWeighingBringsTheFormIntoViewWithTheGramsFocused() {
        val entries = weighings(30)
        val oldest = entries.first()
        start(weighingLine(entries.last()))
        reach(WEIGHING_LIST_TAG, hasText(weighingLine(oldest)))
        val grams = hasText(s(R.string.calibration_grams)) and hasSetTextAction()
        // The page is short here, so with the oldest row on it the form is scrolled off the top.
        compose.onNode(grams).assertIsNotDisplayed()
        compose.openEntryMenu(weighingLine(oldest))
        compose.onNodeWithContentDescription(s(R.string.edit_named, weighingLine(oldest))).performClick()
        compose.waitUntil(15_000) { compose.onAllNodes(grams and isFocused()).fetchSemanticsNodes().isNotEmpty() }
        compose.waitForIdle()
        compose.onNode(grams).assertIsDisplayed().assertIsFocused()
        compose.onNodeWithText(s(R.string.calibration_editing, Texts.dateTime(compose.activity, Instant.fromEpochMilliseconds(oldest.atEpochMs)))).assertIsDisplayed()

        compose.onNode(grams).performTextReplacement("1500")
        compose.onNode(hasText(s(R.string.save)) and hasClickAction()).performScrollTo().performClick()
        compose.waitUntilRead(15_000) { withContext(Dispatchers.IO) { g.garden.calibration(plantId).first() }.first() == oldest.copy(grams = 1500.0) }
    }
}
