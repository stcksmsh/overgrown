// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.ui

import android.text.InputType
import android.view.inputmethod.EditorInfo
import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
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
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.time.Instant
import java.util.TimeZone as JavaTimeZone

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
    private val restore = StateRestorationTester(compose)
    private var zone: JavaTimeZone? = null

    @After
    fun restoreZone() = JavaTimeZone.setDefault(zone)

    @Before
    fun setUp() {
        zone = JavaTimeZone.getDefault()
        JavaTimeZone.setDefault(JavaTimeZone.getTimeZone("UTC"))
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
        restore.setContent { OvergrownTheme { PlantScreen(plantId, onBack = {}, onEdit = {}) } }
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
        s(R.string.calibration_entry, at(e), Texts.grams(compose.activity, e.grams), e.note)

    private fun at(e: CalibrationEntity) = Texts.dateTime(compose.activity, Instant.fromEpochMilliseconds(e.atEpochMs))

    // One field each, whether logging or editing: a second one fails every test here.
    private fun grams() = compose.onNode(hasText(s(R.string.calibration_grams)) and hasSetTextAction())
    private fun note() = compose.onNode(hasText(s(R.string.calibration_note)) and hasSetTextAction())

    private fun button(id: Int) = compose.onNode(hasText(s(id)) and hasClickAction())
    private fun save() = button(R.string.save)
    private fun clickSave() = save().performScrollTo().performClick()

    private fun edit(e: CalibrationEntity) {
        compose.openEntryMenu(line(e))
        compose.onNodeWithContentDescription(s(R.string.edit_named, line(e))).performClick()
    }

    private fun delete(e: CalibrationEntity) {
        compose.openEntryMenu(line(e))
        compose.onNodeWithContentDescription(s(R.string.delete_named, line(e))).performClick()
    }

    private fun typeDraft() {
        grams().performTextReplacement("1234")
        note().performTextReplacement("draft")
    }

    private fun assertDraftIsBack() {
        button(R.string.calibration_log).assertExists()
        save().assertDoesNotExist()
        grams().assertTextContains("1234")
        note().assertTextContains("draft")
    }

    @Test
    fun whileEditingTheCardsOnlyFormIsTheEditForm() {
        val (first, second) = stored()
        edit(first)
        compose.onAllNodes(hasText(s(R.string.calibration_grams)) and hasSetTextAction()).assertCountEquals(1)
        compose.onAllNodes(hasText(s(R.string.calibration_note)) and hasSetTextAction()).assertCountEquals(1)
        button(R.string.calibration_log).assertDoesNotExist()
        save().assertExists()
        button(R.string.cancel).assertExists()
        compose.onNodeWithText(s(R.string.calibration_editing, at(first))).assertExists()
        grams().assertTextContains("2000")
        note().assertTextContains("~100 ml")
        // Both rows stay in the list.
        for (e in listOf(first, second)) compose.onNodeWithContentDescription(s(R.string.entry_menu_named, line(e))).assertExists()
    }

    @Test
    fun theGramsFieldsUseTheDecimalKeyboard() {
        val decimal = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
        grams().performScrollTo().performClick()
        assertEquals(decimal, askedKeyboard())
        edit(stored().first())
        compose.waitForIdle()
        assertEquals(decimal, askedKeyboard())
    }

    /** What the focused field asks the keyboard for. */
    private fun askedKeyboard(): Int = compose.runOnIdle {
        EditorInfo().also { compose.activity.window.decorView.findFocus().onCreateInputConnection(it) }.inputType
    }

    @Test
    fun onlyTheEditedRowIsMarkedAndSaidToBeSelected() {
        val (first, second) = stored()
        compose.onAllNodes(hasTestTag(SELECTED_MARK)).assertCountEquals(0)
        edit(first)
        compose.onNodeWithText(line(first)).assertIsSelected()
        compose.onAllNodes(hasTestTag(SELECTED_MARK)).assertCountEquals(1)
        compose.onAllNodes(hasText(line(second)) and SemanticsMatcher.keyIsDefined(SemanticsProperties.Selected)).assertCountEquals(0)
        button(R.string.cancel).performScrollTo().performClick()
        compose.onAllNodes(hasText(line(first)) and isSelected()).assertCountEquals(0)
        compose.onAllNodes(hasTestTag(SELECTED_MARK)).assertCountEquals(0)
    }

    @Test
    fun theLogDraftComesBackAfterSave() {
        val (first, second) = stored()
        typeDraft()
        edit(first)
        grams().performTextReplacement("2100")
        clickSave()
        assertDraftIsBack()
        compose.waitUntilRead(15_000) { readStored() == listOf(first.copy(grams = 2100.0), second) }
        assertDraftIsBack()
    }

    @Test
    fun theLogDraftComesBackAfterCancelAndNothingIsStored() {
        val before = stored()
        typeDraft()
        edit(before.first())
        grams().performTextReplacement("2100")
        button(R.string.cancel).performScrollTo().performClick()
        assertDraftIsBack()
        assertEquals(before, stored())
    }

    @Test
    fun deletingTheEditedWeighingEndsTheEditAndBringsTheLogDraftBack() {
        val (first, _) = stored()
        typeDraft()
        edit(first)
        delete(first)
        assertDraftIsBack()
        compose.onNodeWithText(s(R.string.undo)).performClick()
        compose.onNodeWithContentDescription(s(R.string.entry_menu_named, line(first))).assertExists()
        assertDraftIsBack()
    }

    @Test
    fun deletingAnotherWeighingKeepsTheEdit() {
        val (first, second) = stored()
        edit(first)
        grams().performTextReplacement("2100")
        delete(second)
        compose.onNodeWithText(s(R.string.calibration_editing, at(first))).assertExists()
        grams().assertTextContains("2100")
    }

    @Test
    fun editOnASecondWeighingSwitchesToItAndDropsTheUnsavedChange() {
        val before = stored()
        val (first, second) = before
        typeDraft()
        edit(first)
        grams().performTextReplacement("2100")
        note().performTextReplacement("unsaved")
        edit(second)
        compose.onNodeWithText(s(R.string.calibration_editing, at(second))).assertExists()
        grams().assertTextContains("1900")
        compose.onAllNodesWithText("unsaved").assertCountEquals(0)
        edit(first)
        grams().assertTextContains("2000")
        note().assertTextContains("~100 ml")
        button(R.string.cancel).performScrollTo().performClick()
        assertDraftIsBack()
        assertEquals(before, stored())
    }

    @Test
    fun theEditAndTheLogDraftSurviveRecreation() {
        val (first, _) = stored()
        typeDraft()
        edit(first)
        grams().performTextReplacement("2100")
        note().performTextReplacement("changed")
        restore.emulateSavedInstanceStateRestore()
        val editing = s(R.string.calibration_editing, at(first))
        compose.waitUntil(15_000) { compose.onAllNodes(hasText(editing)).fetchSemanticsNodes().isNotEmpty() }
        grams().assertTextContains("2100")
        note().assertTextContains("changed")
        button(R.string.cancel).performScrollTo().performClick()
        assertDraftIsBack()
    }

    @Test
    fun wholeGramsShowWithoutADecimalAndARealDecimalStays() {
        val (first, second) = stored()
        runBlocking {
            g.garden.updateMass(first.id, 903.0, "")
            g.garden.updateMass(second.id, 903.5, "")
        }
        for ((e, mass) in listOf(first to "903", second to "903.5")) {
            val row = s(R.string.calibration_entry, at(e), mass, "")
            compose.waitUntil(15_000) { compose.onAllNodes(hasContentDescription(s(R.string.entry_menu_named, row))).fetchSemanticsNodes().isNotEmpty() }
            compose.openEntryMenu(row)
            compose.onNodeWithContentDescription(s(R.string.edit_named, row)).performClick()
            grams().assertTextContains(mass)
        }
    }

    /** The field starts from this text, so a locale's own digits or a rounding would change or block an unchanged Save. */
    @Test
    @Config(qualifiers = "de")
    fun gramsTakeTheLocalesCommaAndReadBackAsStored() {
        val c = compose.activity
        assertEquals("903", Texts.grams(c, 903.0))
        assertEquals("903,5", Texts.grams(c, 903.5))
        assertEquals("100000", Texts.grams(c, 100_000.0))
        for (g in listOf(903.0, 903.5, 903.25, 0.001, 100_000.0)) assertEquals(g, weighingGrams(Texts.grams(c, g))!!, 0.0)
        edit(stored().first())
        save().assertIsEnabled()
    }

    @Test
    fun editingGramsAndNoteUpdatesTheEntryAndTheChangeToTheNext() {
        val (first, second) = stored()
        edit(first)
        grams().performTextReplacement("2100")
        note().performTextReplacement("150 ml")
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
        edit(first)
        for (bad in listOf("0", "-5", "abc", "", "100001")) {
            grams().performTextReplacement(bad)
            save().assertIsNotEnabled()
            compose.onNodeWithText(s(R.string.calibration_invalid), useUnmergedTree = true).assertExists()
        }
        grams().performTextReplacement("100000")
        save().assertIsEnabled()
        grams().performTextReplacement("0")
        save().assertIsNotEnabled()
        assertEquals(first, stored().first())
    }

    @Test
    fun aCommaIsADecimalMark() {
        val (first, _) = stored()
        edit(first)
        grams().performTextReplacement("12,5")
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
