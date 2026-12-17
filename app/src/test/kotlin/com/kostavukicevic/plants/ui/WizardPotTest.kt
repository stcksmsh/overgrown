// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.ui

import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.requestFocus
import com.kostavukicevic.plants.R
import com.kostavukicevic.plants.data.PlaceEntity
import com.kostavukicevic.plants.data.PlantEntity
import com.kostavukicevic.plants.ui.WizardTest.Companion.FIXTURE_DB
import com.kostavukicevic.plants.ui.theme.OvergrownTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.math.PI

/** The wizard's pot step: size, height and shape. */
@RunWith(RobolectricTestRunner::class)
class WizardPotTest : WizardTestSupport() {

    private fun height() = compose.onNode(hasSetTextAction() and hasText(s(R.string.wizard_pot_height)))

    @Test
    fun volumeIsComputedForEachShape() {
        // A frustum with base 0.75 of the top: V = pi h (D^2 + Dd + d^2) / 12, in cm^3.
        fun frustumL(d: Double, h: Double) = PI * h * (d * d + d * 0.75 * d + 0.75 * d * 0.75 * d) / 12 / 1000
        assertEquals(frustumL(20.0, 10.0), potVolumeL(20.0, "SHALLOW"), 1e-9)
        assertEquals(frustumL(20.0, 18.0), potVolumeL(20.0, "STANDARD"), 1e-9)
        assertEquals(frustumL(20.0, 30.0), potVolumeL(20.0, "TALL"), 1e-9)
        for (shape in listOf("SHALLOW", "STANDARD", "TALL")) assertEquals(20.0, potWidthCm(potVolumeL(20.0, shape), shape), 1e-9)
    }

    @Test
    fun aTypedHeightReplacesTheShapeInTheVolume() {
        val st = WizardState("2026-01-01")
        st.potWidth = "14"
        // V = pi * 13 * 14^2 * (1 + 0.75 + 0.5625) / 12, in cm^3.
        st.typeHeight("13")
        assertNull(st.shape)
        assertEquals(1.54, st.computedVolumeL()!!, 0.005)
        // Cleared, nothing sets the height until the field is left.
        st.typeHeight("")
        assertNull(st.shape)
        assertNull(st.computedVolumeL())
        // Left empty, the shape nearest 13 / 14 sets the height again: Standard, 0.9 * 14 = 12.6 cm.
        st.leaveHeight()
        assertEquals("STANDARD", st.shape)
        assertEquals(1.50, st.computedVolumeL()!!, 0.005)
        assertEquals(potVolumeL(14.0, "STANDARD"), st.computedVolumeL()!!, 0.0)
        // The litres field still wins over both.
        st.typeHeight("13")
        st.volumeOverride = "2"
        assertEquals(2.0, st.volumeL()!!, 0.0)
        // Out of range, the height is refused rather than ignored, and no shape stands in for it.
        for (bad in listOf("0", "301", "x")) {
            st.typeHeight(bad)
            assertNull(st.shape)
            assertNull(st.potHeightValue())
            assertFalse(st.valid(3, emptyList()))
        }
    }

    @Test
    fun thePotHeightHintShowsOnlyWhileTheShapeSetsTheHeight() {
        runBlocking { g.garden.savePlace(PlaceEntity(name = "Room", outdoor = false, latitude = 44.8, longitude = 20.5)) }
        start()
        field(R.string.wizard_name).performTextInput("Zzplant")
        press(R.string.wizard_next_where)
        tap(R.string.place_indoor)
        tap("Room")
        press(R.string.wizard_next_pot)
        compose.onNodeWithText(s(R.string.wizard_pot_height_hint)).assertExists()
        // With a width and no typed height the shape still sets the height.
        field(R.string.wizard_pot_width).performTextInput("14")
        compose.onNodeWithText(s(R.string.wizard_pot_height_hint)).assertExists()
        field(R.string.wizard_pot_height).performTextReplacement("12")
        compose.onNodeWithText(s(R.string.wizard_pot_height_hint)).assertDoesNotExist()
    }

    @Test
    fun aHeightTypedInTheWizardSetsTheSavedPot() {
        runBlocking { g.garden.savePlace(PlaceEntity(name = "Room", outdoor = false, latitude = 44.8, longitude = 20.5)) }
        start()
        field(R.string.wizard_name).performTextInput("Zzplant")
        press(R.string.wizard_next_where)
        tap(R.string.place_indoor)
        tap("Room")
        press(R.string.wizard_next_pot)
        field(R.string.wizard_pot_width).performTextInput("14")
        tap(R.string.shape_shallow)
        field(R.string.wizard_pot_height).performTextReplacement("13")
        field(R.string.wizard_plant_width).performTextInput("20")
        tap(R.string.wizard_advanced)
        compose.onNodeWithText(s(R.string.wizard_volume_computed_height, oneDecimal(potVolumeL(14.0, 13.0)))).assertExists()
        press(R.string.wizard_next_light)
        tap(R.string.wizard_light_low)
        saveAndWait()

        val p = plants().single()
        assertEquals(1.54, p.potVolumeL, 0.005)
        assertEquals(potVolumeL(14.0, 13.0), p.potVolumeL, 1e-9)
        assertEquals(13.0, p.potHeightCm!!, 1e-9)
        assertEquals(14.0, p.potWidthCm!!, 1e-9)
        // No shape was selected once the height was typed; the one stored is the nearest, 13 / 14 being near Standard's 0.9.
        assertEquals("STANDARD", p.potShape)
    }

    /** Through the pot step of a new plant with an indoor place, to the empty pot fields. */
    private fun toPotStep() {
        runBlocking { g.garden.savePlace(PlaceEntity(name = "Room", outdoor = false, latitude = 44.8, longitude = 20.5)) }
        start()
        field(R.string.wizard_name).performTextInput("Zzplant")
        press(R.string.wizard_next_where)
        tap(R.string.place_indoor)
        tap("Room")
        press(R.string.wizard_next_pot)
    }

    private fun shapeTile(id: Int) = compose.onNodeWithText(s(id)).performScrollTo()

    @Test
    fun theHeightFollowsTheSelectedShapeAsTheWidthChanges() {
        toPotStep()
        // No width yet: nothing to fit, but a shape can still be picked.
        tap(R.string.shape_tall)
        height().assert(hasText(""))
        field(R.string.wizard_pot_width).performTextInput("20")
        height().assert(hasText("30"))
        field(R.string.wizard_pot_width).performTextReplacement("10")
        height().assert(hasText("15"))
        shapeTile(R.string.shape_tall).assertIsSelected()
    }

    @Test
    fun typingAHeightDeselectsTheShapeUntilOneIsTapped() {
        toPotStep()
        field(R.string.wizard_pot_width).performTextInput("20")
        tap(R.string.shape_tall)
        // The shape's own value, retyped, is still the person's height.
        field(R.string.wizard_pot_height).performTextReplacement("3")
        field(R.string.wizard_pot_height).performTextInput("0")
        height().assert(hasText("30"))
        for (shape in listOf(R.string.shape_shallow, R.string.shape_standard, R.string.shape_tall)) shapeTile(shape).assertIsNotSelected()
        field(R.string.wizard_pot_width).performTextReplacement("10")
        height().assert(hasText("30"))
        tap(R.string.shape_standard)
        shapeTile(R.string.shape_standard).assertIsSelected()
        height().assert(hasText("9"))
        field(R.string.wizard_pot_width).performTextReplacement("20")
        height().assert(hasText("18"))
    }

    private fun assertNoShapeSelected() {
        for (shape in listOf(R.string.shape_shallow, R.string.shape_standard, R.string.shape_tall)) shapeTile(shape).assertIsNotSelected()
    }

    @Test
    fun aClearedHeightStaysEmptyUntilTheFieldIsLeft() {
        toPotStep()
        field(R.string.wizard_pot_width).performTextInput("20")
        field(R.string.wizard_pot_height).performTextReplacement("30")
        field(R.string.wizard_pot_height).performTextClearance()
        compose.waitForIdle()
        height().assertIsFocused()
        height().assert(hasText(""))
        assertNoShapeSelected()
        // 30 / 20 is nearest Tall's 1.5, which then sets the height: 1.5 * 20.
        field(R.string.wizard_plant_width).requestFocus()
        shapeTile(R.string.shape_tall).assertIsSelected()
        height().assert(hasText("30"))
    }

    @Test
    fun aClearedHeightLeftWithDoneAndNoWidthGoesToStandard() {
        toPotStep()
        field(R.string.wizard_pot_height).performTextReplacement("25")
        field(R.string.wizard_pot_height).performTextClearance()
        assertNoShapeSelected()
        height().performImeAction()
        shapeTile(R.string.shape_standard).assertIsSelected()
        height().assert(hasText(""))
    }

    @Test
    fun aHeightTypedAfterClearingIsKeptAndATileTapWinsOverTheNearestShape() {
        toPotStep()
        field(R.string.wizard_pot_width).performTextInput("20")
        tap(R.string.shape_tall)
        field(R.string.wizard_pot_height).performTextClearance()
        field(R.string.wizard_pot_height).performTextInput("25")
        field(R.string.wizard_plant_width).requestFocus()
        height().assert(hasText("25"))
        assertNoShapeSelected()
        // Cleared and a tile tapped before leaving: the tapped shape, not Standard (nearest 25 / 20), sets the height.
        field(R.string.wizard_pot_height).performTextClearance()
        tap(R.string.shape_shallow)
        field(R.string.wizard_plant_width).requestFocus()
        shapeTile(R.string.shape_shallow).assertIsSelected()
        height().assert(hasText("10"))
    }

    @Test
    fun nextOnAClearedHeightAdvancesWithTheNearestShape() {
        toPotStep()
        field(R.string.wizard_pot_width).performTextInput("10")
        field(R.string.wizard_plant_width).performTextInput("20")
        field(R.string.wizard_pot_height).performTextReplacement("6")
        field(R.string.wizard_pot_height).performTextClearance()
        press(R.string.wizard_next_light)
        assertStep(4)
        tap(R.string.wizard_light_low)
        saveAndWait()
        // 6 / 10 is nearest Shallow's 0.5, so the pot is Shallow and 0.5 * 10 high.
        val p = plants().single()
        assertEquals("SHALLOW", p.potShape)
        assertEquals(5.0, p.potHeightCm!!, 1e-9)
    }

    @Test
    fun theNearestShapeGoesByHeightOverWidth() {
        assertEquals("SHALLOW", nearestShape(5.0, 10.0))
        assertEquals("STANDARD", nearestShape(10.0, 10.0))
        assertEquals("TALL", nearestShape(14.0, 10.0))
        assertEquals("STANDARD", nearestShape(14.0, null))
        assertEquals("STANDARD", nearestShape(null, 10.0))
    }

    @Test
    fun aRestoreKeepsWhetherTheHeightIsTypedOrFollowsTheShape() {
        runBlocking { g.garden.savePlace(PlaceEntity(name = "Room", outdoor = false, latitude = 44.8, longitude = 20.5)) }
        val tester = StateRestorationTester(compose)
        tester.setContent { OvergrownTheme { AddPlantWizard(null, onDone = { done = true }, careDb = FIXTURE_DB) } }
        field(R.string.wizard_name).performTextInput("Zzplant")
        press(R.string.wizard_next_where)
        tap(R.string.place_indoor)
        tap("Room")
        press(R.string.wizard_next_pot)
        field(R.string.wizard_pot_width).performTextInput("20")
        field(R.string.wizard_pot_height).performTextReplacement("25")

        tester.emulateSavedInstanceStateRestore()
        height().assert(hasText("25"))
        shapeTile(R.string.shape_standard).assertIsNotSelected()
        // A typed height still does not follow the width.
        field(R.string.wizard_pot_width).performTextReplacement("10")
        height().assert(hasText("25"))

        tap(R.string.shape_tall)
        tester.emulateSavedInstanceStateRestore()
        shapeTile(R.string.shape_tall).assertIsSelected()
        field(R.string.wizard_pot_width).performTextReplacement("20")
        height().assert(hasText("30"))

        // A cleared height comes back as left: the shape nearest the last height.
        field(R.string.wizard_pot_height).performTextReplacement("10")
        field(R.string.wizard_pot_height).performTextClearance()
        tester.emulateSavedInstanceStateRestore()
        shapeTile(R.string.shape_shallow).assertIsSelected()
        height().assert(hasText("10"))
    }

    @Test
    fun editingAPlantWithTheShapesHeightSelectsTheShapeAndShowsTheHeight() {
        val id = stored(
            PlantEntity(
                name = "Shaped plant", placeId = 0, archetypeId = "indoor-tropical-foliage", canopyWidthCm = 25.0,
                potVolumeL = potVolumeL(20.0, "TALL"), potHeightCm = 20.0 * TALL_HEIGHT_TO_WIDTH, potWidthCm = 20.0,
                potShape = "TALL", acquiredOn = "2026-01-01",
            ),
        )
        val before = runBlocking { g.garden.plant(id) }
        startEditing(id, "Shaped plant")
        press(R.string.wizard_next_where)
        press(R.string.wizard_next_pot)
        shapeTile(R.string.shape_tall).assertIsSelected()
        height().assert(hasText("30"))
        saveAndWait()
        assertEquals(before, runBlocking { g.garden.plant(id) })
    }

    @Test
    fun editingAPlantWithATypedHeightShowsItAndKeepsThePot() {
        val id = stored(
            PlantEntity(
                name = "Tall plant", placeId = 0, archetypeId = "indoor-tropical-foliage", canopyWidthCm = 25.0,
                potVolumeL = potVolumeL(14.0, 13.0), potHeightCm = 13.0, potWidthCm = 14.0, acquiredOn = "2026-01-01",
            ),
        )
        val before = runBlocking { g.garden.plant(id) }
        startEditing(id, "Tall plant")
        press(R.string.wizard_next_where)
        press(R.string.wizard_next_pot)
        compose.onNode(hasSetTextAction() and hasText(s(R.string.wizard_pot_width))).assert(hasText("14"))
        compose.onNode(hasSetTextAction() and hasText(s(R.string.wizard_pot_height))).assert(hasText("13"))
        // The height is the person's, so no shape is selected.
        compose.onNodeWithText(s(R.string.shape_standard)).performScrollTo().assertIsNotSelected()
        // A volume that follows from the width and height is not shown as an override.
        compose.onNode(hasSetTextAction() and hasText(s(R.string.field_pot_volume))).assertDoesNotExist()
        saveAndWait()
        assertEquals(before, runBlocking { g.garden.plant(id) })
    }

    @Test
    fun clearingAStoredHeightGoesBackToTheShape() {
        val id = stored(
            PlantEntity(
                name = "Tall plant", placeId = 0, archetypeId = "indoor-tropical-foliage", canopyWidthCm = 25.0,
                potVolumeL = potVolumeL(14.0, 13.0), potHeightCm = 13.0, potWidthCm = 14.0, acquiredOn = "2026-01-01",
            ),
        )
        startEditing(id, "Tall plant")
        press(R.string.wizard_next_where)
        press(R.string.wizard_next_pot)
        field(R.string.wizard_pot_height).performTextClearance()
        saveAndWait()

        val p = plants().single()
        assertEquals(potVolumeL(14.0, "STANDARD"), p.potVolumeL, 1e-9)
        assertEquals(14.0 * STANDARD_HEIGHT_TO_WIDTH, p.potHeightCm!!, 1e-9)
    }

    @Test
    fun litresUnderAdvancedOverrideTheComputedVolume() {
        val room = runBlocking { g.garden.savePlace(PlaceEntity(name = "Room", outdoor = false, latitude = 44.8, longitude = 20.5)) }
        runBlocking {
            g.garden.savePlant(PlantEntity(name = "Older", placeId = room, canopyWidthCm = 20.0, potVolumeL = 1.0, acquiredOn = "2026-01-01", lightClass = "HIGH"))
            g.garden.savePlant(PlantEntity(name = "Newer", placeId = room, canopyWidthCm = 20.0, potVolumeL = 1.0, acquiredOn = "2026-01-01", lightClass = "LOW"))
        }
        start()
        field(R.string.wizard_name).performTextInput("Zzplant")
        press(R.string.wizard_next_where)
        tap(R.string.place_indoor)
        tap("Room")
        press(R.string.wizard_next_pot)
        field(R.string.wizard_pot_width).performTextInput("20")
        tap(R.string.shape_shallow)
        field(R.string.wizard_plant_width).performTextInput("20")
        // Litres are only under Advanced.
        compose.onNode(hasSetTextAction() and hasText(s(R.string.field_pot_volume))).assertDoesNotExist()
        tap(R.string.wizard_advanced)
        compose.onNodeWithText(s(R.string.wizard_volume_computed, oneDecimal(potVolumeL(20.0, "SHALLOW")))).assertExists()
        field(R.string.field_pot_volume).performTextInput("3.5")
        press(R.string.wizard_next_light)
        // A new plant starts with the light of the plant added to the place last.
        compose.onNodeWithText(s(R.string.wizard_light_low)).assertIsSelected()
        saveAndWait()

        val p = plants().single { it.name == "Zzplant" }
        assertEquals("LOW", p.lightClass)
        assertEquals(room, p.placeId)
        assertEquals("SHALLOW", p.potShape)
        assertEquals(3.5, p.potVolumeL, 1e-9)
        assertEquals(10.0, p.potHeightCm!!, 1e-9)
    }
}
