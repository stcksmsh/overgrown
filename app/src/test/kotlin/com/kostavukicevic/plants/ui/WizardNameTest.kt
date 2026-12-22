// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.ui

import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import com.kostavukicevic.plants.R
import com.kostavukicevic.plants.caredb.CommonName
import com.kostavukicevic.plants.caredb.Context as CareContext
import com.kostavukicevic.plants.caredb.NameRow
import com.kostavukicevic.plants.caredb.Taxon
import com.kostavukicevic.plants.caredb.TellApart
import com.kostavukicevic.plants.caredb.hintFor
import com.kostavukicevic.plants.caredb.ToxicityLevel
import com.kostavukicevic.plants.caredb.toProfile
import com.kostavukicevic.plants.data.CareSource
import com.kostavukicevic.plants.data.PlaceEntity
import com.kostavukicevic.plants.data.Planner
import com.kostavukicevic.plants.engine.Place
import com.kostavukicevic.plants.engine.WaterStrategy
import com.kostavukicevic.plants.ui.WizardTest.Companion.NAMES_DB
import com.kostavukicevic.plants.ui.theme.OvergrownTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The wizard's name step: name search, shared names and hints. */
@RunWith(RobolectricTestRunner::class)
class WizardNameTest : WizardTestSupport() {

    // Archetype search matches the archetype's own name, not its description, so "tomato" finds nothing.
    @Test
    fun anUnsupportedPlantGetsItsLineAndNoNoMatchLine() {
        compose.setContent { OvergrownTheme { AddPlantWizard(null, onDone = { done = true }, careDb = g.careDb) } }
        field(R.string.wizard_name).performTextInput("venus fly trap")
        compose.onNodeWithText(s(R.string.wizard_unsupported_flytrap)).assertExists()
        compose.onNodeWithText(s(R.string.wizard_no_match)).assertDoesNotExist()
        // The wizard goes on: a look can still be picked.
        compose.onNodeWithText(s(R.string.look_other)).assertExists()
    }

    @Test
    fun theShippedOutdoorFruitingVegetableArchetypeIsFoundByItsName() {
        compose.setContent { OvergrownTheme { AddPlantWizard(null, onDone = { done = true }, careDb = g.careDb) } }
        field(R.string.wizard_name).performTextInput("fruiting")
        tap("Outdoor fruiting vegetable")
        compose.onNodeWithText(s(R.string.wizard_no_match)).assertDoesNotExist()
        compose.onNode(hasSetTextAction() and hasText("Outdoor fruiting vegetable")).assertExists()
    }

    @Test
    fun theShippedOutdoorLeafyHerbArchetypeIsFoundByItsName() {
        compose.setContent { OvergrownTheme { AddPlantWizard(null, onDone = { done = true }, careDb = g.careDb) } }
        field(R.string.wizard_name).performTextInput("herb")
        tap("Outdoor leafy herb")
        compose.onNodeWithText(s(R.string.wizard_no_match)).assertDoesNotExist()
        compose.onNode(hasSetTextAction() and hasText("Outdoor leafy herb")).assertExists()
    }

    @Test
    fun anUnknownNameAddedIndoorsWithNoLookGetsTheGeneralIndoorRulesAndNoArchetype() {
        compose.setContent { OvergrownTheme { AddPlantWizard(null, onDone = { done = true }, careDb = g.careDb) } }
        field(R.string.wizard_name).performTextInput("Qzxv mystery")
        compose.onNodeWithText(s(R.string.wizard_no_match)).assertExists()
        compose.onNodeWithText(s(R.string.wizard_general_rules)).assertExists()
        press(R.string.wizard_next_where)
        tap(R.string.place_indoor)
        field(R.string.wizard_spot_name).performTextInput("Kitchen")
        tap(R.string.wizard_advanced)
        field(R.string.field_latitude).performTextInput("44.8")
        field(R.string.field_longitude).performTextInput("20.5")
        press(R.string.wizard_next_pot)
        field(R.string.wizard_pot_width).performTextInput("20")
        field(R.string.wizard_plant_width).performTextInput("20")
        press(R.string.wizard_next_light)
        tap(R.string.wizard_light_medium)
        saveAndWait()

        val p = plants().single()
        val place = places().single()
        assertFalse(place.outdoor)
        // No archetype is stored, so no outdoor one can be: the plant reads as general rules wherever it goes.
        assertNull(p.speciesSlug)
        assertNull(p.archetypeId)
        val db = g.careDb!!
        val (profile, source) = Planner.profile(p, place, db)
        // GENERIC is what the plant screen shows as "Using general care rules".
        assertEquals(CareSource.GENERIC, source)
        assertTrue(Planner.enginePlace(place, p) is Place.Indoor)
        // The watering is the indoor leafy look's, with none of the outdoor rules and no cold limits it cannot know.
        val leafy = db.archetypes.getValue(Look.Leafy.archetype!!).defaults.toProfile()
        assertEquals(WaterStrategy.DRY_TOP_PART, leafy.waterStrategy)
        assertEquals(leafy.waterStrategy, profile.waterStrategy)
        assertFalse(profile.winterRules)
        assertEquals(false, profile.rootFreezeAlerts)
        assertNull(profile.frostClass)
        assertNull(profile.minTempC)
    }

    @Test
    fun basilIsFoundByItsCommonNameAndThePlantTakesTheSpeciesValues() {
        val balcony = runBlocking { g.garden.savePlace(PlaceEntity(name = "Balcony", outdoor = true, latitude = 44.8, longitude = 20.5)) }
        compose.setContent { OvergrownTheme { AddPlantWizard(null, onDone = { done = true }, careDb = g.careDb) } }
        field(R.string.wizard_name).performTextInput("basil")
        // The species row names the accepted name under the common name that matched.
        compose.onNodeWithText("Ocimum basilicum").assertExists()
        tap("Basil")
        compose.onNode(hasSetTextAction() and hasText("Basil")).assertExists()
        press(R.string.wizard_next_where)
        tap(R.string.place_outdoor)
        tap("Balcony")
        press(R.string.wizard_next_pot)
        field(R.string.wizard_pot_width).performTextInput("20")
        field(R.string.wizard_plant_width).performTextInput("20")
        press(R.string.wizard_next_weather)
        saveAndWait()

        val p = plants().single()
        assertEquals("Basil", p.name)
        assertEquals("ocimum-basilicum", p.speciesSlug)
        assertEquals("outdoor-leafy-herb", p.archetypeId)
        assertEquals(balcony, p.placeId)

        val db = g.careDb!!
        val place = places().single()
        // The species' cold values, not the leafy-herb group's hardy class.
        val temperature = db.species(p.speciesSlug!!)!!.groupsFor(CareContext.OUTDOOR_CONTAINER).temperature!!
        assertEquals("tender", temperature.frostClass)
        assertEquals(10.0, temperature.minTempC!!, 0.0)
        assertEquals("hardy", db.archetypes.getValue("outdoor-leafy-herb").defaults.temperature?.frostClass)
        val (profile, source) = Planner.profile(p, place, db)
        assertEquals(CareSource.SPECIES, source)
        assertTrue(profile.waterloggingSensitive)
        // Basil's winter rules are an explicit null (unknown), so the group's true is not inherited.
        assertFalse(profile.winterRules)
        assertTrue(db.archetypes.getValue("outdoor-leafy-herb").defaults.toProfile().winterRules)
    }

    @Test
    fun theShippedSpeciesAreFoundByTheirCommonNamesAndNoneIsShownAsSafe() {
        val db = g.careDb!!
        for ((query, slug) in listOf("basil" to "ocimum-basilicum", "boxwood" to "buxus-sempervirens", "lemon" to "citrus-limon", "impatiens" to "impatiens-walleriana")) {
            assertEquals(slug, searchCare(db, query).first().slug)
        }
        val unknown = ToxicityLevel.UNKNOWN
        val toxic = ToxicityLevel.TOXIC
        val irritant = ToxicityLevel.MILD_IRRITANT
        for ((slug, s) in db.species) {
            // Only these values are owner-reviewed (cats, dogs, horses, people); everything else stays unknown, never safe.
            val expected = when (slug) {
                "monstera-deliciosa", "spathiphyllum", "nerium-oleander" -> listOf(unknown, unknown, unknown, toxic)
                "aloe-vera", "cyclamen-persicum", "solanum-lycopersicum" -> listOf(unknown, toxic, unknown, unknown)
                "dracaena-trifasciata", "pelargonium" -> listOf(toxic, unknown, unknown, unknown)
                "kalanchoe-blossfeldiana" -> listOf(toxic, toxic, unknown, unknown)
                "euphorbia-pulcherrima" -> listOf(irritant, irritant, unknown, unknown)
                "buxus-sempervirens" -> listOf(unknown, toxic, toxic, unknown)
                else -> listOf(unknown, unknown, unknown, unknown)
            }
            assertEquals(slug, expected, listOf(s.toxicity.forCats, s.toxicity.forDogs, s.toxicity.forHorses, s.toxicity.forHumans))
        }
    }

    @Test
    fun nameRowsComeAfterSpeciesAndBeforeArchetypesWithNoSlug() {
        // "mint" matches only the name row.
        assertEquals(
            listOf(CareMatch(null, "outdoor-leafy-herb", "Test mint", "Testus namus", names = listOf("Test mint", "Garden test mint"))),
            searchCare(NAMES_DB, "mint"),
        )
        // "test" matches a species, a name row and the archetype the name row maps to: in that order.
        val hits = searchCare(NAMES_DB, "test")
        assertEquals(listOf("testus-plantus", null, null), hits.map { it.slug })
        assertEquals(listOf("Test cactus", "Test mint", "Test leafy group"), hits.map { it.label })
        assertEquals("outdoor-leafy-herb", hits[1].archetype)
    }

    @Test
    fun aNameRowIsShownOnceAndNeverBesideItsOwnSpecies() {
        // "Garden test mint" also matches "test", but the row is shown once, with its first matching name.
        assertEquals(1, searchCare(NAMES_DB, "test").count { it.detail == "Testus namus" })
        // The Testus plantus name row stays out while the species matches ...
        assertEquals(listOf("testus-plantus"), searchCare(NAMES_DB, "testus plantus").map { it.slug })
        // ... and shows when only its own name matches.
        assertEquals(listOf(CareMatch(null, "indoor-succulent", "Test spike", "Testus plantus")), searchCare(NAMES_DB, "spike"))
    }

    @Test
    fun aCyrillicQueryFindsTheSerbianNameInEitherCase() {
        for (q in listOf("мушк", "МУШК")) {
            assertEquals(listOf(CareMatch(null, "outdoor-leafy-herb", "Тест мушкатла", "Testus namus")), searchCare(NAMES_DB, q))
        }
        assertEquals(emptyList<CareMatch>(), searchCare(NAMES_DB, "м"))
    }

    private fun sharedLine(count: Int, name: String) =
        compose.activity.resources.getQuantityString(R.plurals.wizard_shared_name, count, count, name)

    private fun shippedHint(id: String) = g.careDb!!.names.getValue(id).tellApart.hintFor("en")!!

    /** Asserts nothing on screen is a shared-name line, whatever the count or name. */
    private fun assertNoSharedLine() {
        val tail = sharedLine(2, "").substringAfter("”")
        compose.onAllNodes(hasText(tail, substring = true)).fetchSemanticsNodes().let { assertTrue(it.isEmpty()) }
    }

    @Test
    fun aNameTwoShippedPlantsShareShowsTheLineAndEachHintInPlaceOfTheAcceptedName() {
        start(db = g.careDb!!)
        field(R.string.wizard_name).performTextInput("money tree")
        compose.waitUntil(5_000) { compose.onAllNodesWithText(shippedHint("pachira-aquatica")).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText(sharedLine(2, "money tree")).assertExists()
        compose.onNodeWithText(shippedHint("crassula-ovata")).assertExists()
        // One line tells each apart (D118): the hint, so the accepted name is not shown as well.
        compose.onNodeWithText("Pachira aquatica").assertDoesNotExist()
        compose.onNodeWithText("Crassula ovata").assertDoesNotExist()
    }

    @Test
    fun aPartOfASharedNameShowsTheLineAndEachHintThoughTheFirstMatchingNamesDiffer() {
        start(db = g.careDb!!)
        // "tree" matches Crassula ovata first by "friendship tree", and other trees besides the two money trees.
        for (query in listOf("tree", "money")) {
            field(R.string.wizard_name).performTextReplacement(query)
            compose.waitUntil(5_000) { compose.onAllNodesWithText(shippedHint("pachira-aquatica")).fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText(sharedLine(2, "money tree")).assertExists()
            compose.onNodeWithText(shippedHint("crassula-ovata")).assertExists()
            // Both grouped rows are labelled by the shared name, Crassula's "friendship tree" included.
            assertEquals(2, compose.onAllNodesWithText("money tree", ignoreCase = true).fetchSemanticsNodes().size)
            compose.onNodeWithText("friendship tree").assertDoesNotExist()
        }
        // Picking fills in the label shown: the shared name in a group, the row's own label outside one.
        for ((detail, shown) in listOf(shippedHint("crassula-ovata") to "money tree", "Olea europaea" to "olive tree")) {
            field(R.string.wizard_name).performTextReplacement("tree")
            compose.waitUntil(5_000) { compose.onAllNodesWithText(detail).fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText(detail).performScrollTo().performClick()
            compose.onNode(hasSetTextAction() and hasText(shown)).assertExists()
            // The picked line says the same; Change clears the pick so the next search shows results.
            compose.onNodeWithContentDescription(s(R.string.wizard_change_named, shown)).performClick()
        }
    }

    @Test
    fun aNameOnlyOneShippedPlantHasShowsNoLineAndNoHint() {
        start(db = g.careDb!!)
        // Crassula ovata alone, though its row has a hint for "money tree".
        field(R.string.wizard_name).performTextInput("Jade Plant")
        compose.waitUntil(5_000) { compose.onAllNodesWithText("Crassula ovata").fetchSemanticsNodes().isNotEmpty() }
        assertNoSharedLine()
        compose.onNodeWithText(shippedHint("crassula-ovata")).assertDoesNotExist()
        field(R.string.wizard_name).performTextReplacement("asparagus fern")
        compose.waitUntil(5_000) { compose.onAllNodesWithText("Asparagus setaceus").fetchSemanticsNodes().isNotEmpty() }
        assertNoSharedLine()
    }

    @Test
    @Config(qualifiers = "sr")
    fun inSerbianAnEnglishOnlyHintIsShown() {
        start(db = g.careDb!!)
        field(R.string.wizard_name).performTextInput("money tree")
        compose.waitUntil(5_000) { compose.onAllNodesWithText(shippedHint("pachira-aquatica")).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText(shippedHint("crassula-ovata")).assertExists()
    }

    @Test
    fun aSharedNameWithoutAHintShowsTheResultBareAndTheLineGivesTheRealCount() {
        val rows = (1..3).associate { i ->
            "testus-$i" to NameRow(
                archetype = "outdoor-leafy-herb",
                taxon = Taxon(acceptedName = "Testus $i", rank = "genus"),
                commonNames = mapOf("en" to listOf(CommonName(if (i == 2) "SHARED TEST" else "shared test", "https://example.org/$i"))),
                tellApart = if (i == 3) emptyMap() else mapOf("en" to TellApart("hint $i", "https://example.org/h$i")),
            )
        }
        start(db = NAMES_DB.copy(names = rows))
        field(R.string.wizard_name).performTextInput("shared test")
        compose.waitUntil(5_000) { compose.onAllNodesWithText("Testus 3").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText(sharedLine(3, "shared test")).assertExists()
        compose.onNodeWithText("hint 1").assertExists()
        compose.onNodeWithText("hint 2").assertExists()
        // A row with a hint shows it in place of its accepted name; the row without one keeps the accepted name.
        compose.onNodeWithText("Testus 1").assertDoesNotExist()
        assertEquals(2, compose.onAllNodes(hasText("hint ", substring = true)).fetchSemanticsNodes().size)
    }

    @Test
    fun pickingANameRowStoresItsArchetypeAndNoSpecies() {
        val balcony = runBlocking { g.garden.savePlace(PlaceEntity(name = "Balcony", outdoor = true, latitude = 44.8, longitude = 20.5)) }
        start(db = NAMES_DB)
        field(R.string.wizard_name).performTextInput("mint")
        compose.onNodeWithText("Testus namus").assertExists()
        tap("Test mint")
        compose.onNode(hasSetTextAction() and hasText("Test mint")).assertExists()
        press(R.string.wizard_next_where)
        tap(R.string.place_outdoor)
        tap("Balcony")
        press(R.string.wizard_next_pot)
        field(R.string.wizard_pot_width).performTextInput("20")
        field(R.string.wizard_plant_width).performTextInput("20")
        press(R.string.wizard_next_weather)
        saveAndWait()

        val p = plants().single()
        assertEquals("Test mint", p.name)
        assertNull(p.speciesSlug)
        assertEquals("outdoor-leafy-herb", p.archetypeId)
        assertEquals(balcony, p.placeId)
    }

    @Test
    fun pickingASearchResultSavesTheSpeciesAndTheExistingPlaceTakesTheRainAndWind() {
        val balcony = runBlocking { g.garden.savePlace(PlaceEntity(name = "Balcony", outdoor = true, latitude = 44.8, longitude = 20.5)) }
        plant(g, "Boris", balcony)
        start()
        field(R.string.wizard_name).performTextInput("Test")
        tap("Test cactus")
        compose.onNodeWithText(s(R.string.wizard_no_match)).assertDoesNotExist()
        compose.onNode(hasSetTextAction() and hasText("Test cactus")).assertExists()
        // The picked result stays the choice while the name is edited.
        field(R.string.wizard_name).performTextReplacement("Spiky")
        compose.onNodeWithText(s(R.string.wizard_no_match)).assertDoesNotExist()
        press(R.string.wizard_next_where)

        tap(R.string.place_outdoor)
        tap("Balcony")
        press(R.string.wizard_next_pot)
        field(R.string.wizard_pot_width).performTextInput("30")
        field(R.string.wizard_plant_width).performTextInput("25")
        press(R.string.wizard_next_weather)

        // The place is shared with Boris, and the screen says so.
        compose.onNodeWithText(s(R.string.wizard_shared_place, "Balcony", "Boris")).assertExists()
        tap(R.string.rain_wizard_covered)
        tap(R.string.wind_exposed)
        saveAndWait()

        val p = plants().single { it.name == "Spiky" }
        assertEquals("testus-plantus", p.speciesSlug)
        assertEquals("indoor-succulent", p.archetypeId)
        assertEquals(balcony, p.placeId)
        assertEquals("STANDARD", p.potShape)
        assertEquals(potVolumeL(30.0, "STANDARD"), p.potVolumeL, 1e-9)
        val place = places().single()
        assertEquals("COVERED", place.rainExposure)
        assertEquals("EXPOSED", place.windExposure)
    }
}
