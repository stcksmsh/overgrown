// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.ui

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import com.kostavukicevic.plants.R
import com.kostavukicevic.plants.data.PlaceEntity
import com.kostavukicevic.plants.data.PlantEntity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** The wizard's plant questions on step 4. */
@RunWith(RobolectricTestRunner::class)
class WizardAnswersTest : WizardTestSupport() {

    /** Name, a new indoor place called Kitchen, and the pot, up to the light step. */
    private fun indoorToStep4(vararg looks: Int) {
        start()
        field(R.string.wizard_name).performTextInput("Zzplant")
        looks.forEach { tap(it) }
        press(R.string.wizard_next_where)
        tap(R.string.place_indoor)
        field(R.string.wizard_place_name).performTextInput("Kitchen")
        tap(R.string.wizard_advanced)
        field(R.string.field_latitude).performTextInput("44.8")
        field(R.string.field_longitude).performTextInput("20.5")
    }

    private fun potToStep4(outdoor: Boolean = false) {
        press(R.string.wizard_next_pot)
        field(R.string.wizard_pot_width).performTextInput("20")
        field(R.string.wizard_plant_width).performTextInput("20")
        press(if (outdoor) R.string.wizard_next_weather else R.string.wizard_next_light)
    }

    @Test
    fun aDimSpotStoresLowAndTheSunQuestionIsGone() {
        indoorToStep4()
        potToStep4()
        compose.onNodeWithText("Does sun fall on the leaves?").assertDoesNotExist()
        // Medium is the marked default until something else is picked.
        compose.onNodeWithText(s(R.string.wizard_light_medium)).assertIsSelected()
        compose.onNodeWithText(s(R.string.wizard_light_medium_hint)).assertExists()
        for (hint in listOf(R.string.wizard_light_direct_hint, R.string.wizard_light_high_hint, R.string.wizard_light_low_hint)) {
            compose.onNodeWithText(s(hint)).assertExists()
        }
        tap(R.string.wizard_light_low)
        saveAndWait()
        assertEquals("LOW", plants().single().lightClass)
    }

    @Test
    fun leavingTheLightOnItsDefaultStoresMedium() {
        indoorToStep4()
        potToStep4()
        saveAndWait()
        assertEquals("MEDIUM", plants().single().lightClass)
    }

    @Test
    fun normalWindAndPartlyCoveredRainCanBePickedOnPurposeAndAreStored() {
        val balcony = runBlocking {
            g.garden.savePlace(PlaceEntity(name = "Balcony", outdoor = true, latitude = 44.8, longitude = 20.5, rainExposure = "OPEN", windExposure = "EXPOSED"))
        }
        start()
        field(R.string.wizard_name).performTextInput("Zzplant")
        press(R.string.wizard_next_where)
        tap(R.string.place_outdoor)
        tap("Balcony")
        potToStep4(outdoor = true)
        // The place's own answers are shown selected; Normal and Partly covered are choosable.
        compose.onNodeWithText(s(R.string.rain_wizard_open)).assertIsSelected()
        compose.onNodeWithText(s(R.string.wind_exposed)).assertIsSelected()
        tap(R.string.rain_wizard_partial)
        tap(R.string.wind_normal)
        saveAndWait()

        val place = places().single { it.id == balcony }
        assertEquals("PARTIAL", place.rainExposure)
        assertEquals("NORMAL", place.windExposure)
    }

    @Test
    fun aNewOutdoorPlaceStartsOnPartlyCoveredAndNormalShownSelected() {
        start()
        field(R.string.wizard_name).performTextInput("Zzplant")
        press(R.string.wizard_next_where)
        tap(R.string.place_outdoor)
        field(R.string.wizard_place_name).performTextInput("Terrace")
        tap(R.string.wizard_advanced)
        field(R.string.field_latitude).performTextInput("44.8")
        field(R.string.field_longitude).performTextInput("20.5")
        potToStep4(outdoor = true)
        compose.onNodeWithText(s(R.string.rain_wizard_partial)).assertIsSelected()
        compose.onNodeWithText(s(R.string.wind_normal)).assertIsSelected()
        // Rain and wind each have three answers and none of them is "Not sure".
        compose.onNodeWithText("Not sure").assertDoesNotExist()
        compose.onNodeWithText("Yes").assertDoesNotExist()
    }

    @Test
    fun noLightQuestionOffersNotSure() {
        indoorToStep4()
        potToStep4()
        compose.onNodeWithText(s(R.string.wizard_light_medium)).assertExists()
        // The one "Not sure" on the step is the window question's (D141); the light question has none.
        compose.onAllNodesWithText("Not sure").assertCountEquals(1)
        assertEquals("Not sure", s(R.string.window_not_sure))
    }

    @Test
    fun aNewIndoorSpotAsksWarmthAndDryAirAndStoresThem() {
        indoorToStep4()
        // The place editor's defaults: Warm, dry air off.
        compose.onNodeWithText(s(R.string.warmth_warm)).performScrollTo().assertIsSelected()
        for (hint in listOf(R.string.warmth_warm_hint, R.string.warmth_cool_spot_hint, R.string.warmth_cold_room_hint, R.string.warmth_very_cold_hint, R.string.warmth_by_heater_hint)) {
            compose.onNodeWithText(s(hint)).assertExists()
        }
        tap(R.string.warmth_cool_spot)
        compose.onNodeWithContentDescription(s(R.string.field_dry_air)).performScrollTo().performClick()
        potToStep4()
        saveAndWait()

        val place = places().single()
        assertEquals("COOL_SPOT", place.warmth)
        assertTrue(place.dryAir)
    }

    @Test
    fun aNewVeryColdSpotIsStoredAsVeryCold() {
        indoorToStep4()
        compose.onNodeWithText(s(R.string.warmth_very_cold_hint)).performScrollTo().assertExists()
        tap(R.string.warmth_very_cold)
        potToStep4()
        saveAndWait()
        assertEquals("VERY_COLD", places().single().warmth)
    }

    @Test
    fun anExistingIndoorSpotIsNotAskedItsWarmth() {
        runBlocking { g.garden.savePlace(PlaceEntity(name = "Study", outdoor = false, latitude = 44.8, longitude = 20.5, warmth = "COLD_ROOM", dryAir = true)) }
        start()
        field(R.string.wizard_name).performTextInput("Zzplant")
        press(R.string.wizard_next_where)
        tap(R.string.place_indoor)
        tap("Study")
        compose.onNodeWithText(s(R.string.field_warmth)).assertDoesNotExist()
        compose.onNodeWithContentDescription(s(R.string.field_dry_air)).assertDoesNotExist()
        potToStep4()
        saveAndWait()
        val place = places().single()
        assertEquals("COLD_ROOM", place.warmth)
        assertTrue(place.dryAir)
    }

    @Test
    fun anOldPlantsStoredLightShowsSelectedWhenEditing() {
        val kitchen = runBlocking { g.garden.savePlace(PlaceEntity(name = "Kitchen", outdoor = false, latitude = 44.8, longitude = 20.5)) }
        val id = runBlocking {
            g.garden.savePlant(PlantEntity(name = "Old", placeId = kitchen, canopyWidthCm = 20.0, potVolumeL = 2.0, acquiredOn = "2026-01-01", lightClass = "HIGH"))
        }
        startEditing(id, "Old")
        press(R.string.wizard_next_where)
        press(R.string.wizard_next_pot)
        press(R.string.wizard_next_light)
        compose.onNodeWithText(s(R.string.wizard_light_high)).assertIsSelected()
    }

    @Test
    fun porousStoresItsOwnMaterialAndOtherStoresNoArchetype() {
        // A look picked and then swapped for Other leaves no archetype: the general rules a name-only plant gets.
        indoorToStep4(R.string.look_fern, R.string.look_other)
        press(R.string.wizard_next_pot)
        tap(R.string.material_porous)
        field(R.string.wizard_pot_width).performTextInput("20")
        field(R.string.wizard_plant_width).performTextInput("20")
        press(R.string.wizard_next_light)
        saveAndWait()

        val p = plants().single()
        assertNull(p.archetypeId)
        assertNull(p.speciesSlug)
        assertEquals("POROUS", p.potMaterial)
    }

    @Test
    fun aPorousPotReopensAsPorousNotTerracotta() {
        val kitchen = runBlocking { g.garden.savePlace(PlaceEntity(name = "Kitchen", outdoor = false, latitude = 44.8, longitude = 20.5)) }
        val id = runBlocking {
            g.garden.savePlant(PlantEntity(name = "Old", placeId = kitchen, canopyWidthCm = 20.0, potVolumeL = 2.0, acquiredOn = "2026-01-01", potMaterial = "POROUS"))
        }
        startEditing(id, "Old")
        press(R.string.wizard_next_where)
        press(R.string.wizard_next_pot)
        compose.onNodeWithText(s(R.string.material_porous)).performScrollTo().assertIsSelected()
        compose.onNodeWithText(s(R.string.material_terracotta)).performScrollTo().assertIsNotSelected()
    }
}
