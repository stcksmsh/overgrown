// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.ui

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import com.kostavukicevic.plants.Graph
import com.kostavukicevic.plants.R
import com.kostavukicevic.plants.caredb.Archetype
import com.kostavukicevic.plants.caredb.CareDb
import com.kostavukicevic.plants.caredb.CommonName
import com.kostavukicevic.plants.caredb.NameRow
import com.kostavukicevic.plants.caredb.Species
import com.kostavukicevic.plants.caredb.Taxon
import com.kostavukicevic.plants.caredb.Toxicity
import com.kostavukicevic.plants.data.Garden
import com.kostavukicevic.plants.data.GardenDb
import com.kostavukicevic.plants.data.PlaceEntity
import com.kostavukicevic.plants.data.PlantEntity
import com.kostavukicevic.plants.ui.theme.OvergrownTheme
import com.kostavukicevic.plants.weather.HttpResponse
import com.kostavukicevic.plants.weather.HttpTransport
import com.kostavukicevic.plants.weather.InMemoryResponseStore
import com.kostavukicevic.plants.weather.MetNorway
import com.kostavukicevic.plants.weather.OpenMeteo
import com.kostavukicevic.plants.weather.WeatherService
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import kotlin.time.Clock

/** Walking the add-plant wizard from start to save. */
@RunWith(RobolectricTestRunner::class)
class WizardTest : WizardTestSupport() {

    @Test
    fun theOutdoorLooksShowOnOutdoorsAndAPickedOneSavesItsArchetype() {
        val balcony = runBlocking { g.garden.savePlace(PlaceEntity(name = "Balcony", outdoor = true, latitude = 44.8, longitude = 20.5)) }
        start()
        field(R.string.wizard_name).performTextInput("Zzflower")
        // Indoors first: houseplant looks, and leafy herb in both groups.
        compose.onNodeWithText(s(R.string.wizard_looks_indoor)).assertIsSelected()
        compose.onNodeWithText(s(R.string.look_fern)).assertExists()
        compose.onNodeWithText(s(R.string.look_flowers)).assertDoesNotExist()
        compose.onNodeWithText(s(R.string.look_herb)).assertExists()
        tap(R.string.wizard_looks_outdoor)
        compose.onNodeWithText(s(R.string.look_fern)).assertDoesNotExist()
        compose.onNodeWithText(s(R.string.look_herb)).assertExists()
        tap(R.string.look_flowers)
        compose.onNodeWithText(s(R.string.wizard_general_rules)).assertDoesNotExist()
        press(R.string.wizard_next_where)
        tap(R.string.place_outdoor)
        tap("Balcony")
        // Back on step 1 the outdoor group and the pick are still shown.
        compose.onNodeWithText(s(R.string.back)).performClick()
        compose.onNodeWithText(s(R.string.look_flowers)).performScrollTo().assertIsSelected()
        press(R.string.wizard_next_where)
        press(R.string.wizard_next_pot)
        field(R.string.wizard_pot_width).performTextInput("20")
        field(R.string.wizard_plant_width).performTextInput("20")
        press(R.string.wizard_next_weather)
        saveAndWait()

        val p = plants().single()
        assertNull(p.speciesSlug)
        assertEquals("outdoor-annual-bedding", p.archetypeId)
        assertEquals(balcony, p.placeId)
    }

    @Test
    fun indoorsTheChoicesAreSpotsAndOutdoorsPlaces() {
        runBlocking {
            g.garden.savePlace(PlaceEntity(name = "Balcony", outdoor = true, latitude = 44.8, longitude = 20.5))
            g.garden.savePlace(PlaceEntity(name = "Kitchen", outdoor = false, latitude = 44.8, longitude = 20.5))
        }
        start()
        field(R.string.wizard_name).performTextInput("Zzplant")
        press(R.string.wizard_next_where)
        tap(R.string.place_indoor)
        compose.onNodeWithText(s(R.string.wizard_which_spot)).assertExists()
        compose.onNodeWithText(s(R.string.wizard_which_place)).assertDoesNotExist()
        tap(R.string.wizard_new_spot)
        field(R.string.wizard_spot_name).assertExists()
        tap(R.string.place_outdoor)
        compose.onNodeWithText(s(R.string.wizard_which_place)).assertExists()
        compose.onNodeWithText(s(R.string.wizard_which_spot)).assertDoesNotExist()
        tap(R.string.wizard_new_place)
        field(R.string.wizard_place_name).assertExists()
    }

    @Test
    fun addingIndoorsWithATypedNameAndANewPlaceSavesEveryAnswer() {
        start()
        field(R.string.wizard_name).performTextInput("Mystery fern")
        compose.onNodeWithText(s(R.string.wizard_no_match)).assertExists()
        tap(R.string.look_fern)
        press(R.string.wizard_next_where)

        assertStep(2)
        tap(R.string.place_indoor)
        // No indoor place yet: the new-place form is there without asking.
        field(R.string.wizard_spot_name).performTextInput("Kitchen")
        tap(R.string.wizard_advanced)
        field(R.string.field_latitude).performTextInput("44.8")
        field(R.string.field_longitude).performTextInput("20.5")
        press(R.string.wizard_next_pot)

        assertStep(3)
        field(R.string.wizard_pot_width).performTextInput("20")
        tap(R.string.shape_tall)
        field(R.string.wizard_plant_width).performTextInput("30")
        press(R.string.wizard_next_light)

        assertStep(4)
        tap(R.string.wizard_light_high)
        saveAndWait()

        val p = plants().single()
        val place = places().single()
        assertEquals("Mystery fern", p.name)
        assertNull(p.speciesSlug)
        assertEquals("indoor-moisture-loving", p.archetypeId)
        assertEquals(place.id, p.placeId)
        assertEquals("TALL", p.potShape)
        assertEquals(potVolumeL(20.0, "TALL"), p.potVolumeL, 1e-9)
        assertEquals(30.0, p.potHeightCm!!, 1e-9)
        assertEquals(30.0, p.canopyWidthCm, 1e-9)
        assertEquals(g.garden.today().toString(), p.acquiredOn)
        assertEquals("Kitchen", place.name)
        assertFalse(place.outdoor)
        assertEquals(44.8, place.latitude, 1e-9)
        // The light is the plant's; the place gets none.
        assertEquals("HIGH", p.lightClass)
        assertNull(p.lux)
        assertNull(place.lightClass)
    }

    @Test
    fun aNewOutdoorPlaceGetsItsForecastEvenIfTheWizardIsLeftDuringTheSave() {
        // Every weather request is recorded and refused; one for the new place's coordinates is the forecast fetch.
        val requests = java.util.Collections.synchronizedList(mutableListOf<String>())
        val db = Garden::class.java.getDeclaredField("db").apply { isAccessible = true }.get(g.garden) as GardenDb
        val now = { Clock.System.now() }
        val http = HttpTransport { url, _ -> requests += url; HttpResponse(503, emptyMap(), "") }
        val om = OpenMeteo(http, InMemoryResponseStore(), now)
        val met = MetNorway(http, InMemoryResponseStore(), now, "test", TimeZone.UTC)
        val garden = Garden(db, g.settings, WeatherService(om, met, g.settings), om, { null }, now, { TimeZone.currentSystemDefault() }, File(compose.activity.filesDir, "photos"))
        Graph::class.java.getDeclaredField("garden").apply { isAccessible = true }.set(g, garden)
        // The plant's write is held until the wizard is gone.
        val reached = java.util.concurrent.CountDownLatch(1)
        val release = java.util.concurrent.CountDownLatch(1)
        interceptDao(g) { method, args, real ->
            if (method.name == "upsertPlant") { reached.countDown(); release.await() }
            callReal(method, args, real)
        }
        val open = mutableStateOf(true)
        compose.setContent { OvergrownTheme { if (open.value) AddPlantWizard(null, onDone = { done = true }, careDb = FIXTURE_DB) } }

        field(R.string.wizard_name).performTextInput("Zzplant")
        press(R.string.wizard_next_where)
        tap(R.string.place_outdoor)
        field(R.string.wizard_place_name).performTextInput("Terrace")
        tap(R.string.wizard_advanced)
        field(R.string.field_latitude).performTextInput("44.8")
        field(R.string.field_longitude).performTextInput("20.5")
        press(R.string.wizard_next_pot)
        field(R.string.wizard_pot_width).performTextInput("20")
        field(R.string.wizard_plant_width).performTextInput("20")
        press(R.string.wizard_next_weather)
        press(R.string.save)
        assertTrue(reached.await(5, java.util.concurrent.TimeUnit.SECONDS))

        compose.runOnUiThread { open.value = false }
        compose.waitForIdle()
        release.countDown()

        compose.waitUntil(10_000) { synchronized(requests) { requests.any { "api.open-meteo.com/v1/forecast?latitude=44.8" in it } } }
        assertEquals("Terrace", places().single().name)
        assertFalse(done)
    }

    @Test
    fun editingOpensTheStepsFilledInAndSavesFromAnyStep() {
        val room = runBlocking { g.garden.savePlace(PlaceEntity(name = "Room", outdoor = false, latitude = 44.8, longitude = 20.5)) }
        val id = runBlocking {
            g.garden.savePlant(
                PlantEntity(
                    name = "Fixture plant", placeId = room, archetypeId = "indoor-tropical-foliage", canopyWidthCm = 25.0,
                    potVolumeL = potVolumeL(20.0, "STANDARD"), potHeightCm = 18.0, potMaterial = "UNGLAZED_TERRACOTTA",
                    rootBound = true, acquiredOn = "2026-01-01", lightClass = "MEDIUM",
                ),
            )
        }
        start(id)
        compose.waitUntil(5_000) { compose.onAllNodes(hasSetTextAction() and hasText("Fixture plant")).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText(s(R.string.look_leafy)).assertIsSelected()
        field(R.string.wizard_name).performTextReplacement("Renamed")
        press(R.string.wizard_next_where)

        compose.onNodeWithText(s(R.string.place_indoor)).assertIsSelected()
        compose.onNodeWithText("Room").assertIsSelected()
        press(R.string.wizard_next_pot)

        compose.onNode(hasSetTextAction() and hasText(s(R.string.wizard_pot_width))).assert(hasText("20"))
        compose.onNode(hasSetTextAction() and hasText(s(R.string.wizard_plant_width))).assert(hasText("25"))
        compose.onNodeWithText(s(R.string.shape_standard)).assertIsSelected()
        // A volume that matches the width and shape is not shown as an override.
        compose.onNode(hasSetTextAction() and hasText(s(R.string.field_pot_volume))).assertDoesNotExist()
        field(R.string.wizard_pot_width).performTextReplacement("24")
        // Save is on every step while editing.
        compose.onAllNodesWithText(s(R.string.save))[0].performClick()
        compose.waitUntil(5_000) { done }

        val p = plants().single()
        assertEquals("Renamed", p.name)
        assertEquals("indoor-tropical-foliage", p.archetypeId)
        assertEquals(potVolumeL(24.0, "STANDARD"), p.potVolumeL, 1e-9)
        assertEquals("UNGLAZED_TERRACOTTA", p.potMaterial)
        assertEquals("2026-01-01", p.acquiredOn)
        assertTrue(p.rootBound)
        assertEquals("MEDIUM", p.lightClass)
    }

    @Test
    fun aWidthOfZeroOrAbove300IsRefused() {
        start()
        field(R.string.wizard_name).performTextInput("Zzplant")
        press(R.string.wizard_next_where)
        tap(R.string.place_indoor)
        field(R.string.wizard_spot_name).performTextInput("Kitchen")
        tap(R.string.wizard_advanced)
        field(R.string.field_latitude).performTextInput("44.8")
        field(R.string.field_longitude).performTextInput("20.5")
        press(R.string.wizard_next_pot)
        field(R.string.wizard_plant_width).performTextInput("20")
        for (bad in listOf("301", "0", "")) {
            field(R.string.wizard_pot_width).performTextReplacement(bad)
            press(R.string.wizard_next_light)
            assertStep(3)
            compose.onAllNodesWithText(s(R.string.wizard_width_invalid)).fetchSemanticsNodes().also { assertTrue(it.isNotEmpty()) }
        }
        field(R.string.wizard_pot_width).performTextReplacement("300")
        press(R.string.wizard_next_light)
        assertStep(4)
    }

    @Test
    fun rotationKeepsTheStepAndTheAnswers() {
        val tester = StateRestorationTester(compose)
        tester.setContent { OvergrownTheme { AddPlantWizard(null, onDone = { done = true }, careDb = FIXTURE_DB) } }
        field(R.string.wizard_name).performTextInput("Test")
        tap("Test cactus")
        press(R.string.wizard_next_where)
        tap(R.string.place_indoor)
        field(R.string.wizard_spot_name).performTextInput("Kitchen")

        tester.emulateSavedInstanceStateRestore()

        assertStep(2)
        compose.onNodeWithText(s(R.string.place_indoor)).assertIsSelected()
        compose.onNode(hasSetTextAction() and hasText(s(R.string.wizard_spot_name))).assert(hasText("Kitchen"))
        compose.onNodeWithText(s(R.string.back)).performClick()
        assertStep(1)
        compose.onNodeWithContentDescription(s(R.string.wizard_change_named, "Test cactus")).assertExists()
    }

    @Test
    fun systemBackGoesToTheStepBeforeAndBackOnTheFirstStepLeavesWithoutSaving() {
        start()
        field(R.string.wizard_name).performTextInput("Zzplant")
        press(R.string.wizard_next_where)
        assertStep(2)
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        assertStep(1)
        assertFalse(done)
        compose.onNode(hasContentDescription(s(R.string.wizard_progress_description, 1, 4))).assertExists()
        compose.onNodeWithText(s(R.string.back)).performClick()
        compose.waitForIdle()
        assertTrue(done)
        assertTrue(plants().isEmpty())
    }

    @Test
    fun editingANameOnlyPlantReopensWithNoLookSelected() {
        val id = stored(PlantEntity(name = "Named plant", placeId = 0, canopyWidthCm = 20.0, potVolumeL = 1.0, acquiredOn = "2026-01-01"))
        startEditing(id, "Named plant")
        compose.waitForIdle()
        // Other has no archetype either, so it is not selected for a plant that never picked a look.
        Look.entries.filter { it.indoor }.forEach { compose.onNodeWithText(s(it.label)).performScrollTo().assertIsNotSelected() }
    }

    @Test
    fun savingAgainAfterRotationUpdatesInsteadOfAddingAnotherPlantAndPlace() {
        val tester = StateRestorationTester(compose)
        tester.setContent { OvergrownTheme { AddPlantWizard(null, onDone = { done = true }, careDb = FIXTURE_DB) } }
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
        saveAndWait()

        tester.emulateSavedInstanceStateRestore()
        done = false
        assertStep(4)
        saveAndWait()

        assertEquals(1, plants().size)
        assertEquals(1, places().size)
        assertEquals(places().single().id, plants().single().placeId)
    }

    companion object {
        /** Clearly made-up entries: tests never use real care data. */
        internal val FIXTURE_DB = CareDb(
            schemaVersion = CareDb.SUPPORTED_SCHEMA,
            dataVersion = 1,
            sourceCommit = "test",
            archetypes = mapOf("indoor-succulent" to Archetype("Fixture spiny group")),
            species = mapOf(
                "testus-plantus" to Species(
                    archetype = "indoor-succulent",
                    taxon = Taxon(acceptedName = "Testus plantus", rank = "species"),
                    commonNames = mapOf("en" to listOf(CommonName("Test cactus", "test"))),
                    toxicity = Toxicity(),
                ),
            ),
        )

        /** [FIXTURE_DB] with name-table rows, and an archetype a name row maps to. Made up like the rest. */
        internal val NAMES_DB = FIXTURE_DB.copy(
            archetypes = FIXTURE_DB.archetypes + ("outdoor-leafy-herb" to Archetype("Test leafy group")),
            names = mapOf(
                "testus-namus" to NameRow(
                    archetype = "outdoor-leafy-herb",
                    taxon = Taxon(acceptedName = "Testus namus", rank = "species"),
                    commonNames = mapOf(
                        "en" to listOf(CommonName("Test mint", "test"), CommonName("Garden test mint", "test")),
                        "sr" to listOf(CommonName("Тест мушкатла", "test")),
                    ),
                ),
                // The same taxon as the testus-plantus species.
                "testus-plantus" to NameRow(
                    archetype = "indoor-succulent",
                    taxon = Taxon(acceptedName = "Testus plantus", rank = "species"),
                    commonNames = mapOf("en" to listOf(CommonName("Test spike", "test"))),
                ),
            ),
        )
    }
}
