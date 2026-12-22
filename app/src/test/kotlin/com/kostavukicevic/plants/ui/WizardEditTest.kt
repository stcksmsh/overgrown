// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.ui

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import com.kostavukicevic.plants.R
import com.kostavukicevic.plants.data.PlantEntity
import com.kostavukicevic.plants.ui.WizardTest.Companion.FIXTURE_DB
import com.kostavukicevic.plants.ui.theme.OvergrownTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Editing a saved plant through the wizard. */
@RunWith(RobolectricTestRunner::class)
class WizardEditTest : WizardTestSupport() {

    /** Made with the single form before the wizard: no height, and litres typed in. */
    private val oldFormPlant = PlantEntity(
        name = "Old form plant", placeId = 0, archetypeId = "indoor-tropical-foliage", canopyWidthCm = 12.35,
        potVolumeL = 0.25, potHeightCm = null, potShape = "STANDARD", acquiredOn = "2026-01-01",
    )

    @Test
    fun savingAnUntouchedOldFormPlantLeavesItsPotAndWidthAsStored() {
        val id = stored(oldFormPlant)
        val before = runBlocking { g.garden.plant(id) }
        startEditing(id, "Old form plant")
        saveAndWait()
        assertEquals(before, runBlocking { g.garden.plant(id) })
    }

    @Test
    fun savingAnUntouchedWizardPlantWithATwoDecimalWidthLeavesItAsStored() {
        val id = stored(
            PlantEntity(
                name = "Wizard plant", placeId = 0, archetypeId = "indoor-tropical-foliage", canopyWidthCm = 25.0,
                potVolumeL = potVolumeL(12.34, "STANDARD"), potHeightCm = 12.34 * STANDARD_HEIGHT_TO_WIDTH, acquiredOn = "2026-01-01",
            ),
        )
        val before = runBlocking { g.garden.plant(id) }
        startEditing(id, "Wizard plant")
        press(R.string.wizard_next_where)
        press(R.string.wizard_next_pot)
        compose.onNode(hasSetTextAction() and hasText(s(R.string.wizard_pot_width))).assert(hasText("12.34"))
        saveAndWait()
        assertEquals(before, runBlocking { g.garden.plant(id) })
    }

    /** The start width, the current one and what the growth answers say, oldest first. */
    private fun widths(id: Long) = runBlocking {
        val p = g.garden.plant(id)!!
        Triple(p.startWidthCm, p.canopyWidthCm, g.garden.events(id).first().reversed().map { it.widthCm })
    }

    @Test
    fun aGrowthAnswerStoredWhileTheFormIsOpenSurvivesAnUntouchedWidth() {
        val id = stored(oldFormPlant)
        startEditing(id, "Old form plant")
        runBlocking { g.garden.sized(id, 50.0) }
        saveAndWait()
        assertEquals(Triple(12.35, 50.0, listOf(50.0)), widths(id))
    }

    @Test
    fun anUntouchedWidthIsStillUntouchedAfterTheFormIsRestored() {
        val id = stored(oldFormPlant)
        val tester = StateRestorationTester(compose)
        tester.setContent { OvergrownTheme { AddPlantWizard(id, onDone = { done = true }, careDb = FIXTURE_DB) } }
        compose.waitUntil(5_000) { compose.onAllNodes(hasSetTextAction() and hasText("Old form plant")).fetchSemanticsNodes().isNotEmpty() }
        runBlocking { g.garden.sized(id, 50.0) }
        tester.emulateSavedInstanceStateRestore()
        saveAndWait()
        assertEquals(Triple(12.35, 50.0, listOf(50.0)), widths(id))
    }

    @Test
    fun aTypedWidthCorrectsAGrowthAnswerStoredWhileTheFormIsOpen() {
        val id = stored(oldFormPlant)
        startEditing(id, "Old form plant")
        press(R.string.wizard_next_where)
        press(R.string.wizard_next_pot)
        field(R.string.wizard_plant_width).performTextReplacement("45")
        runBlocking { g.garden.sized(id, 50.0) }
        saveAndWait()
        assertEquals(Triple(12.35, 45.0, listOf(45.0)), widths(id))
    }

    @Test
    fun changingOnlyTheShapeRecomputesThePot() {
        val id = stored(oldFormPlant)
        startEditing(id, "Old form plant")
        press(R.string.wizard_next_where)
        press(R.string.wizard_next_pot)
        tap(R.string.shape_tall)
        saveAndWait()

        val p = plants().single()
        val w = plain(potWidthCm(0.25, "STANDARD")).toDouble()
        assertEquals("TALL", p.potShape)
        assertEquals(potVolumeL(w, "TALL"), p.potVolumeL, 1e-9)
        assertEquals(w * TALL_HEIGHT_TO_WIDTH, p.potHeightCm!!, 1e-9)
        assertEquals(12.35, p.canopyWidthCm, 0.0)
    }

    @Test
    fun aSaveThatFailsSaysSoAndKeepsTheWizardOpen() {
        val id = stored(oldFormPlant)
        var fail = true
        interceptDao(g) { method, args, real ->
            if (method.name == "upsertPlant" && fail) throw IllegalStateException("disk full") else callReal(method, args, real)
        }
        startEditing(id, "Old form plant")
        press(R.string.save)
        compose.waitUntil(5_000) { compose.onAllNodesWithText(s(R.string.wizard_save_failed)).fetchSemanticsNodes().isNotEmpty() }
        assertFalse(done)

        // The answers are still there, and Save works once the database does.
        fail = false
        saveAndWait()
        compose.onNodeWithText(s(R.string.wizard_save_failed)).assertDoesNotExist()
    }

    @Test
    fun aSaveFailureIsClearedWhenTheStepChanges() {
        val id = stored(oldFormPlant)
        interceptDao(g) { method, args, real ->
            if (method.name == "upsertPlant") throw IllegalStateException("disk full") else callReal(method, args, real)
        }
        startEditing(id, "Old form plant")
        press(R.string.wizard_next_where)
        assertStep(2)
        press(R.string.save)
        compose.waitUntil(5_000) { compose.onAllNodesWithText(s(R.string.wizard_save_failed)).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText(s(R.string.back)).performClick()
        assertStep(1)
        compose.onNodeWithText(s(R.string.wizard_save_failed)).assertDoesNotExist()
    }

    @Test
    fun aSaveThatCreatesAPlaceThenFailsKeepsItsMessageUntilSomethingChanges() {
        interceptDao(g) { method, args, real ->
            if (method.name == "upsertPlant") throw IllegalStateException("disk full") else callReal(method, args, real)
        }
        start()
        field(R.string.wizard_name).performTextInput("Zzplant")
        press(R.string.wizard_next_where)
        tap(R.string.place_indoor)
        field(R.string.wizard_spot_name).performTextInput("Kitchen")
        tap(R.string.wizard_advanced)
        field(R.string.field_latitude).performTextInput("44.8")
        field(R.string.field_longitude).performTextInput("20.5")
        press(R.string.wizard_next_pot)
        field(R.string.wizard_pot_width).performTextInput("20")
        field(R.string.wizard_plant_width).performTextInput("30")
        press(R.string.wizard_next_light)
        tap(R.string.wizard_light_high)
        press(R.string.save)
        compose.waitUntil(5_000) { compose.onAllNodesWithText(s(R.string.wizard_save_failed)).fetchSemanticsNodes().isNotEmpty() }
        // The place was written before the plant failed; that must not count as a change.
        assertEquals(1, places().size)
        compose.waitForIdle()
        compose.onNodeWithText(s(R.string.wizard_save_failed)).assertExists()
        tap(R.string.wizard_light_low)
        compose.waitForIdle()
        compose.onNodeWithText(s(R.string.wizard_save_failed)).assertDoesNotExist()
    }

    @Test
    fun aSaveFailureIsClearedWhenAnAnswerChanges() {
        val id = stored(oldFormPlant)
        interceptDao(g) { method, args, real ->
            if (method.name == "upsertPlant") throw IllegalStateException("disk full") else callReal(method, args, real)
        }
        startEditing(id, "Old form plant")
        press(R.string.save)
        compose.waitUntil(5_000) { compose.onAllNodesWithText(s(R.string.wizard_save_failed)).fetchSemanticsNodes().isNotEmpty() }
        field(R.string.wizard_name).performTextInput("x")
        compose.waitForIdle()
        compose.onNodeWithText(s(R.string.wizard_save_failed)).assertDoesNotExist()
    }

    @Test
    fun twoSaveTapsBeforeTheButtonIsRedrawnSaveOnce() {
        start()
        field(R.string.wizard_name).performTextInput("Zzplant")
        press(R.string.wizard_next_where)
        tap(R.string.place_indoor)
        field(R.string.wizard_spot_name).performTextInput("Kitchen")
        tap(R.string.wizard_advanced)
        field(R.string.field_latitude).performTextInput("44.8")
        field(R.string.field_longitude).performTextInput("20.5")
        press(R.string.wizard_next_pot)
        field(R.string.wizard_pot_width).performTextInput("20")
        field(R.string.wizard_plant_width).performTextInput("30")
        press(R.string.wizard_next_light)
        tap(R.string.wizard_light_high)
        compose.waitUntil(5_000) { compose.onAllNodes(hasText(s(R.string.save)) and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
        val click = compose.onAllNodes(hasText(s(R.string.save)) and isEnabled())[0].fetchSemanticsNode().config[SemanticsActions.OnClick].action!!
        // Both taps in one frame, before the disabled button is drawn.
        compose.runOnUiThread { click(); click() }

        compose.waitUntil(5_000) { done }
        compose.waitUntil(5_000) { compose.onAllNodes(hasText(s(R.string.save)) and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
        assertEquals(1, plants().size)
        assertEquals(1, places().size)
    }

    private fun potPlant(widthCm: Double) = PlantEntity(
        name = "Big tub", placeId = 0, archetypeId = "indoor-tropical-foliage", canopyWidthCm = 80.0,
        potVolumeL = potVolumeL(widthCm, "STANDARD"), potHeightCm = widthCm * STANDARD_HEIGHT_TO_WIDTH, acquiredOn = "2026-01-01",
    )

    @Test
    fun aStoredPotOf300SavesUntouched() = storedPotSavesUntouched(300.0)

    /** Above the 300 cm limit for a typed width, but kept when the edit leaves it alone (D43). */
    @Test
    fun aStoredPotOf301SavesUntouched() = storedPotSavesUntouched(301.0)

    private fun storedPotSavesUntouched(widthCm: Double) {
        val id = stored(potPlant(widthCm))
        val before = runBlocking { g.garden.plant(id) }
        startEditing(id, "Big tub")
        saveAndWait()
        assertEquals(before, runBlocking { g.garden.plant(id) })
    }

    @Test
    fun aStoredPotOver300ChangedToAnotherWidthOver300IsRefused() {
        val id = stored(potPlant(301.0))
        startEditing(id, "Big tub")
        press(R.string.wizard_next_where)
        press(R.string.wizard_next_pot)
        compose.onNode(hasSetTextAction() and hasText(s(R.string.wizard_pot_width))).assert(hasText("301"))
        field(R.string.wizard_pot_width).performTextReplacement("302")
        press(R.string.save)
        assertStep(3)
        compose.onAllNodesWithText(s(R.string.wizard_width_invalid)).fetchSemanticsNodes().also { assertTrue(it.isNotEmpty()) }
        assertFalse(done)

        field(R.string.wizard_pot_width).performTextReplacement("300")
        saveAndWait()
        assertEquals(300.0 * STANDARD_HEIGHT_TO_WIDTH, runBlocking { g.garden.plant(id) }!!.potHeightCm!!, 1e-9)
    }

    @Test
    fun aPlantThatIsGoneSaysSoAndOnlyLeaves() {
        start(9_999)
        compose.waitUntil(5_000) { compose.onAllNodesWithText(s(R.string.wizard_plant_missing)).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText(s(R.string.save)).assertDoesNotExist()
        compose.onNodeWithText(s(R.string.back)).performClick()
        compose.waitForIdle()
        assertTrue(done)
        assertTrue(plants().isEmpty())
    }

    @Test
    fun aSpeciesMissingFromTheDatabaseShowsTheStoredNameWithoutSearching() {
        val id = stored(oldFormPlant.copy(name = "Testus gone", speciesSlug = "testus-gone", archetypeId = "indoor-succulent"))
        startEditing(id, "Testus gone")
        compose.onNodeWithContentDescription(s(R.string.wizard_change_named, "Testus gone")).assertExists()
        compose.onNodeWithText(s(R.string.wizard_no_match)).assertDoesNotExist()
        saveAndWait()
        assertEquals("testus-gone", plants().single().speciesSlug)
    }
}
