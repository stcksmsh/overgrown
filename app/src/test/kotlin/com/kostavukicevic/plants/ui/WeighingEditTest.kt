// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import com.kostavukicevic.plants.R
import com.kostavukicevic.plants.Texts
import com.kostavukicevic.plants.data.CalibrationEntity
import com.kostavukicevic.plants.data.GardenDb
import com.kostavukicevic.plants.data.PlaceEntity
import com.kostavukicevic.plants.data.PlantEntity
import com.kostavukicevic.plants.graph
import com.kostavukicevic.plants.ui.theme.OvergrownTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.datetime.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.time.Instant

/** Editing, deleting and undoing a pot weighing on the plant screen's calibration card. */
@RunWith(RobolectricTestRunner::class)
class WeighingEditTest {

    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(RegisterHostActivity()).around(compose)

    private lateinit var g: com.kostavukicevic.plants.Graph
    private lateinit var db: GardenDb
    private var plantId = 0L
    private val day = 86_400_000L

    @Before
    fun setUp() {
        val (graph, database) = fixedClockGraph()
        g = graph
        db = database
        plantId = runBlocking {
            val placeId = g.garden.savePlace(PlaceEntity(name = "Hall", outdoor = false, latitude = 44.8, longitude = 20.5))
            g.garden.savePlant(PlantEntity(name = "Fern", placeId = placeId, canopyWidthCm = 27.0, potVolumeL = 2.0, acquiredOn = "2026-11-01"))
        }
        val t = PLANT_TEST_NOW.toEpochMilliseconds()
        runBlocking {
            g.settings.setWeighing(true)
            db.dao().insertCalibration(CalibrationEntity(plantId = plantId, atEpochMs = t - 2 * day, grams = 2000.0, note = "~100 ml"))
            db.dao().insertCalibration(CalibrationEntity(plantId = plantId, atEpochMs = t - day, grams = 1900.0, note = ""))
        }
        compose.setContent { OvergrownTheme { PlantScreen(plantId, onBack = {}, onEdit = {}) } }
        compose.waitUntil(15_000) { compose.onAllNodes(hasText(s(R.string.calibration_title))).fetchSemanticsNodes().isNotEmpty() }
        // The card's title shows before its rows are loaded; every test starts at a row's menu.
        for (e in stored()) waitForMenu(e)
    }

    private fun waitForMenu(e: CalibrationEntity) =
        compose.waitUntil(15_000) { compose.onAllNodes(hasContentDescription(s(R.string.entry_menu_named, line(e)))).fetchSemanticsNodes().isNotEmpty() }

    private fun s(id: Int, vararg args: Any) = compose.activity.getString(id, *args)

    private suspend fun readStored() = withContext(Dispatchers.IO) { g.garden.calibration(plantId).first() }

    private fun stored() = runBlocking { readStored() }

    private fun line(e: CalibrationEntity) =
        s(R.string.calibration_entry, Texts.dateTime(compose.activity, Instant.fromEpochMilliseconds(e.atEpochMs)), e.grams.toString(), e.note)

    /** The editor's grams and note fields are the last two text fields: the log form is above the list. */
    private fun editorGrams() = compose.onAllNodes(hasText(s(R.string.calibration_grams)) and hasSetTextAction()).let { it[it.fetchSemanticsNodes().size - 1] }
    private fun editorNote() = compose.onAllNodes(hasText(s(R.string.calibration_note)) and hasSetTextAction()).let { it[it.fetchSemanticsNodes().size - 1] }

    private fun save() = compose.onNode(hasText(s(R.string.save)) and hasClickAction())

    /** The page's scroll does not reach into the weighing list, so the list comes onto the page first. */
    private fun clickSave() {
        compose.onNodeWithTag(WEIGHING_LIST_TAG).performScrollTo()
        save().performScrollTo().performClick()
    }

    @Test
    fun editingGramsAndNoteUpdatesTheEntryAndTheChangeToTheNext() {
        val (first, second) = stored()
        compose.openEntryMenu(line(first))
        compose.onNodeWithContentDescription(s(R.string.edit_named, line(first))).performClick()
        editorGrams().performTextReplacement("2100")
        editorNote().performTextReplacement("150 ml")
        clickSave()

        val edited = first.copy(grams = 2100.0, note = "150 ml")
        compose.waitUntilRead(15_000) { readStored() == listOf(edited, second) }
        waitForMenu(edited)
        val change = massChanges(stored(), TimeZone.currentSystemDefault()).getValue(second.id)
        assertEquals(-200.0, change.grams, 0.0)
        compose.onNodeWithText(massChangeText(compose.activity, change)).assertExists()
    }

    @Test
    fun deleteHidesAndUndoRestoresTheSameEntry() {
        val (first, second) = stored()
        compose.openEntryMenu(line(second))
        compose.onNodeWithContentDescription(s(R.string.delete_named, line(second))).performClick()
        compose.onNodeWithContentDescription(s(R.string.entry_menu_named, line(second))).assertDoesNotExist()
        // The one before it has nothing left to be compared with.
        compose.onNodeWithText(massChangeText(compose.activity, massChanges(listOf(first, second), TimeZone.currentSystemDefault()).getValue(second.id))).assertDoesNotExist()
        compose.onNodeWithText(s(R.string.undo)).performClick()
        compose.onNodeWithContentDescription(s(R.string.entry_menu_named, line(second))).assertExists()
        compose.mainClock.advanceTimeBy(SNACKBAR_GONE)
        compose.waitForIdle()
        assertEquals(listOf(first, second), stored())
    }

    @Test
    fun aDeleteWithoutUndoIsFinal() {
        val (first, second) = stored()
        compose.openEntryMenu(line(second))
        compose.onNodeWithContentDescription(s(R.string.delete_named, line(second))).performClick()
        compose.mainClock.advanceTimeBy(SNACKBAR_GONE)
        compose.waitUntilRead(15_000) { readStored() == listOf(first) }
    }

    @Test
    fun badGramsCannotBeSaved() {
        val (first, _) = stored()
        compose.openEntryMenu(line(first))
        compose.onNodeWithContentDescription(s(R.string.edit_named, line(first))).performClick()
        for (bad in listOf("0", "-5", "abc", "", "100001")) {
            editorGrams().performTextReplacement(bad)
            save().assertIsNotEnabled()
        }
        editorGrams().performTextReplacement("100000")
        save().assertIsEnabled()
        editorGrams().performTextReplacement("0")
        save().assertIsNotEnabled()
        assertEquals(first, stored().first())
    }

    @Test
    fun aCommaIsADecimalMark() {
        val (first, _) = stored()
        compose.openEntryMenu(line(first))
        compose.onNodeWithContentDescription(s(R.string.edit_named, line(first))).performClick()
        editorGrams().performTextReplacement("12,5")
        clickSave()
        compose.waitUntilRead(15_000) { readStored().first().grams == 12.5 }
    }

    @Test
    fun deletingTheOnlyWeighingLeavesTheEmptyCard() {
        val (first, second) = stored()
        runBlocking { g.garden.deleteMass(first.id) }
        compose.waitUntilRead(15_000) { readStored() == listOf(second) }
        compose.openEntryMenu(line(second))
        compose.onNodeWithContentDescription(s(R.string.delete_named, line(second))).performClick()
        compose.onAllNodesWithText(line(second)).assertCountEquals(0)
        compose.onNodeWithText(s(R.string.calibration_title)).assertExists()
    }

    companion object {
        const val SNACKBAR_GONE = 15_000L
    }
}
