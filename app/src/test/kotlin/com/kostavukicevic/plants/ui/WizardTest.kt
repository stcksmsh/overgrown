// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.ui

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorManager
import android.location.Location
import android.location.LocationManager
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.requestFocus
import com.kostavukicevic.plants.Graph
import com.kostavukicevic.plants.R
import com.kostavukicevic.plants.caredb.Archetype
import com.kostavukicevic.plants.caredb.CareDb
import com.kostavukicevic.plants.caredb.CommonName
import com.kostavukicevic.plants.caredb.Context as CareContext
import com.kostavukicevic.plants.caredb.NameRow
import com.kostavukicevic.plants.caredb.Species
import com.kostavukicevic.plants.caredb.Taxon
import com.kostavukicevic.plants.caredb.TellApart
import com.kostavukicevic.plants.caredb.hintFor
import com.kostavukicevic.plants.caredb.Toxicity
import com.kostavukicevic.plants.caredb.ToxicityLevel
import com.kostavukicevic.plants.caredb.toProfile
import com.kostavukicevic.plants.data.CareSource
import com.kostavukicevic.plants.data.Garden
import com.kostavukicevic.plants.data.GardenDb
import com.kostavukicevic.plants.data.PlaceEntity
import com.kostavukicevic.plants.data.PlantEntity
import com.kostavukicevic.plants.data.Planner
import com.kostavukicevic.plants.ui.theme.OvergrownTheme
import com.kostavukicevic.plants.weather.HttpResponse
import com.kostavukicevic.plants.weather.HttpTransport
import com.kostavukicevic.plants.weather.InMemoryResponseStore
import com.kostavukicevic.plants.weather.MetNorway
import com.kostavukicevic.plants.weather.OpenMeteo
import com.kostavukicevic.plants.weather.WeatherService
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.SensorEventBuilder
import org.robolectric.shadows.ShadowSensor
import org.robolectric.annotation.Config
import java.io.File
import kotlin.math.PI
import kotlin.time.Clock

/** The add-plant wizard driven through its real screens, saving to an in-memory database. */
@RunWith(RobolectricTestRunner::class)
class WizardTest {

    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(RegisterHostActivity()).around(compose)

    private lateinit var g: Graph
    private var done = false

    @Before
    fun setUp() {
        g = useTestDatabase()
    }

    private fun s(id: Int, vararg args: Any) = compose.activity.getString(id, *args)

    private fun start(plantId: Long? = null, db: CareDb = FIXTURE_DB) = compose.setContent {
        OvergrownTheme { AddPlantWizard(plantId, onDone = { done = true }, careDb = db) }
    }

    private fun field(label: Int): SemanticsNodeInteraction = compose.onNode(hasSetTextAction() and hasText(s(label))).performScrollTo()

    private fun tap(text: String) = compose.onNodeWithText(text).performScrollTo().performClick()
    private fun tap(id: Int) = tap(s(id))

    /** The bottom buttons wait for the places to load before they are enabled. */
    private fun press(id: Int) {
        compose.waitUntil(5_000) { compose.onAllNodes(hasText(s(id)) and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
        compose.onAllNodesWithText(s(id))[0].performClick()
    }

    private fun assertStep(n: Int) = compose.onNodeWithContentDescription(s(R.string.wizard_progress_description, n, 4)).assertExists()

    private fun saveAndWait() {
        press(R.string.save)
        compose.waitUntil(5_000) { done }
    }

    private fun plants() = runBlocking { g.garden.plants.first() }
    private fun places() = runBlocking { g.garden.places.first() }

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
    fun addingIndoorsWithATypedNameAndANewPlaceSavesEveryAnswer() {
        start()
        field(R.string.wizard_name).performTextInput("Mystery fern")
        compose.onNodeWithText(s(R.string.wizard_no_match)).assertExists()
        tap(R.string.look_fern)
        press(R.string.wizard_next_where)

        assertStep(2)
        tap(R.string.place_indoor)
        // No indoor place yet: the new-place form is there without asking.
        field(R.string.wizard_place_name).performTextInput("Kitchen")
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

    // Archetype search matches the archetype's own name, not its description, so "tomato" finds nothing.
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
        for ((slug, s) in db.species) {
            // Only monstera's human toxicity is reviewed so far; every other category stays unknown, never safe.
            val humans = if (slug == "monstera-deliciosa") ToxicityLevel.TOXIC else ToxicityLevel.UNKNOWN
            assertEquals(listOf(ToxicityLevel.UNKNOWN, ToxicityLevel.UNKNOWN, ToxicityLevel.UNKNOWN, humans), listOf(s.toxicity.forCats, s.toxicity.forDogs, s.toxicity.forHorses, s.toxicity.forHumans))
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
        compose.onNodeWithText("Not sure").assertDoesNotExist()
    }

    @Test
    fun aNewIndoorSpotAsksWarmthAndDryAirAndStoresThem() {
        indoorToStep4()
        // The place editor's defaults: Warm, dry air off.
        compose.onNodeWithText(s(R.string.warmth_warm)).performScrollTo().assertIsSelected()
        for (hint in listOf(R.string.warmth_warm_hint, R.string.warmth_cool_spot_hint, R.string.warmth_cold_room_hint, R.string.warmth_by_heater_hint)) {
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
    fun porousStoresTheTerracottaMaterialAndOtherStoresNoArchetype() {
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
        assertEquals("UNGLAZED_TERRACOTTA", p.potMaterial)
    }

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

    private fun height() = compose.onNode(hasSetTextAction() and hasText(s(R.string.wizard_pot_height)))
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
        field(R.string.wizard_place_name).performTextInput("Kitchen")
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
        field(R.string.wizard_place_name).performTextInput("Kitchen")

        tester.emulateSavedInstanceStateRestore()

        assertStep(2)
        compose.onNodeWithText(s(R.string.place_indoor)).assertIsSelected()
        compose.onNode(hasSetTextAction() and hasText(s(R.string.wizard_place_name))).assert(hasText("Kitchen"))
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

    private fun stored(plant: PlantEntity): Long = runBlocking {
        val room = g.garden.savePlace(PlaceEntity(name = "Room", outdoor = false, latitude = 44.8, longitude = 20.5))
        g.garden.savePlant(plant.copy(placeId = room, lightClass = "MEDIUM"))
    }

    private fun startEditing(id: Long, name: String) {
        start(id)
        compose.waitUntil(5_000) { compose.onAllNodes(hasSetTextAction() and hasText(name)).fetchSemanticsNodes().isNotEmpty() }
    }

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
    fun savingAgainAfterRotationUpdatesInsteadOfAddingAnotherPlantAndPlace() {
        val tester = StateRestorationTester(compose)
        tester.setContent { OvergrownTheme { AddPlantWizard(null, onDone = { done = true }, careDb = FIXTURE_DB) } }
        field(R.string.wizard_name).performTextInput("Zzplant")
        press(R.string.wizard_next_where)
        tap(R.string.place_indoor)
        field(R.string.wizard_place_name).performTextInput("Kitchen")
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
        field(R.string.wizard_place_name).performTextInput("Kitchen")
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
        field(R.string.wizard_place_name).performTextInput("Kitchen")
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

    /** Steps 1 and 2 up to a new outdoor place, where "Use my location" shows. */
    private fun toNewOutdoorPlace() {
        start()
        field(R.string.wizard_name).performTextInput("Zzplant")
        press(R.string.wizard_next_where)
        tap(R.string.place_outdoor)
    }

    private fun typed(label: Int) = field(label).fetchSemanticsNode().config[SemanticsProperties.EditableText].text

    private fun latLonFields(): Pair<String, String> {
        tap(R.string.wizard_advanced)
        return typed(R.string.field_latitude) to typed(R.string.field_longitude)
    }

    @Test
    fun theManifestAsksForApproximateLocationOnly() {
        val app = compose.activity.application
        val asked = app.packageManager.getPackageInfo(app.packageName, PackageManager.GET_PERMISSIONS).requestedPermissions!!.toList()
        assertTrue(Manifest.permission.ACCESS_COARSE_LOCATION in asked)
        assertFalse(Manifest.permission.ACCESS_FINE_LOCATION in asked)
        assertFalse(Manifest.permission.ACCESS_BACKGROUND_LOCATION in asked)
    }

    @Test
    fun aLocationFixIsRoundedBeforeItIsKept() {
        val st = WizardState("")
        st.useLocation(44.81234, 20.46789, listOf(City("Belgrade", "Serbia", 44.82, 20.47)), "%1\$s (%2\$d km)")
        assertEquals("44.81", st.lat)
        assertEquals("20.47", st.lon)
        assertEquals(44.81, st.latitude()!!, 0.0)
        assertEquals(20.47, st.longitude()!!, 0.0)
        assertEquals("Belgrade, Serbia", st.cityPicked)
        assertEquals("Belgrade", st.placeName)
    }

    @Test
    fun aFarCityGivesTheDistanceAndNoPlaceName() {
        val st = WizardState("")
        st.useLocation(30.0, -40.0, listOf(City("Horta", "Portugal", 38.53, -28.64)), "%1\$s (%2\$d km)")
        assertEquals("Horta, Portugal (1408 km)", st.cityPicked)
        assertEquals("", st.placeName)
        assertEquals("30", st.lat)
    }

    @Test
    fun useMyLocationWithPermissionFillsRoundedCoordinatesAndTheCity() {
        val app = compose.activity.application
        shadowOf(app).grantPermissions(Manifest.permission.ACCESS_COARSE_LOCATION)
        val lm = app.getSystemService(LocationManager::class.java)
        val providers = listOf(LocationManager.FUSED_PROVIDER, LocationManager.NETWORK_PROVIDER, LocationManager.GPS_PROVIDER)
        providers.forEach { shadowOf(lm).setProviderEnabled(it, true) }
        toNewOutdoorPlace()
        field(R.string.wizard_place_name).performTextInput("Balcony")
        providers.forEach { p -> shadowOf(lm).setLastKnownLocation(p, Location(p).apply { latitude = 44.81234; longitude = 20.46789 }) }
        tap(R.string.wizard_use_location)

        val near = s(R.string.wizard_city_picked, "Belgrade, Serbia")
        compose.waitUntil(5_000) { compose.onAllNodesWithText(near).fetchSemanticsNodes().isNotEmpty() }
        // The name the person typed stays.
        assertEquals("Balcony", typed(R.string.wizard_place_name))
        assertEquals("44.81" to "20.47", latLonFields())
        compose.onNodeWithText(s(R.string.wizard_location_denied)).assertDoesNotExist()
    }

    @Test
    fun useMyLocationDeniedLeavesTheFieldsAndSaysSo() {
        toNewOutdoorPlace()
        tap(R.string.wizard_use_location)
        val request = shadowOf(compose.activity).lastRequestedPermission!!
        assertEquals(listOf(Manifest.permission.ACCESS_COARSE_LOCATION), request.requestedPermissions.toList())
        compose.runOnUiThread {
            compose.activity.activityResultRegistry.dispatchResult(
                request.requestCode, Activity.RESULT_OK,
                Intent()
                    .putExtra(ActivityResultContracts.RequestMultiplePermissions.EXTRA_PERMISSIONS, request.requestedPermissions)
                    .putExtra(ActivityResultContracts.RequestMultiplePermissions.EXTRA_PERMISSION_GRANT_RESULTS, intArrayOf(PackageManager.PERMISSION_DENIED)),
            )
        }
        compose.onNodeWithText(s(R.string.wizard_location_denied)).performScrollTo().assertExists()
        compose.onNodeWithText(s(R.string.wizard_city_picked, "Belgrade, Serbia")).assertDoesNotExist()
        assertEquals("", typed(R.string.wizard_place_name))
        assertEquals("" to "", latLonFields())
    }

    private fun assertLocationUnavailableAndFieldsUnchanged() {
        compose.onNodeWithText(s(R.string.wizard_location_unavailable)).performScrollTo().assertExists()
        compose.onNodeWithText(s(R.string.wizard_city_picked, "Belgrade, Serbia")).assertDoesNotExist()
        assertEquals("", typed(R.string.wizard_place_name))
        assertEquals("" to "", latLonFields())
    }

    @Test
    fun useMyLocationWithLocationOffSaysSoAndLeavesTheFields() {
        val app = compose.activity.application
        shadowOf(app).grantPermissions(Manifest.permission.ACCESS_COARSE_LOCATION)
        val lm = app.getSystemService(LocationManager::class.java)
        shadowOf(lm).setLocationEnabled(false)
        toNewOutdoorPlace()
        tap(R.string.wizard_use_location)
        compose.waitUntil(5_000) { compose.onAllNodesWithText(s(R.string.wizard_location_unavailable)).fetchSemanticsNodes().isNotEmpty() }
        assertLocationUnavailableAndFieldsUnchanged()
    }

    @Test
    fun useMyLocationWithAProviderOnButNoFixSaysSoAfterTheTimeoutAndLeavesTheFields() {
        val app = compose.activity.application
        shadowOf(app).grantPermissions(Manifest.permission.ACCESS_COARSE_LOCATION)
        val lm = app.getSystemService(LocationManager::class.java)
        listOf(LocationManager.FUSED_PROVIDER, LocationManager.NETWORK_PROVIDER).forEach { shadowOf(lm).setProviderEnabled(it, true) }
        toNewOutdoorPlace()
        tap(R.string.wizard_use_location)
        compose.onNodeWithText(s(R.string.wizard_location_unavailable)).assertDoesNotExist()
        // The 10 s timeout runs on the test clock, so nothing sleeps.
        compose.mainClock.advanceTimeBy(10_500)
        compose.waitUntil(5_000) { compose.onAllNodesWithText(s(R.string.wizard_location_unavailable)).fetchSemanticsNodes().isNotEmpty() }
        assertLocationUnavailableAndFieldsUnchanged()
    }

    @Test
    fun useMyLocationDoesNotAskGpsWhichApproximatePermissionCannotUse() {
        val app = compose.activity.application
        shadowOf(app).grantPermissions(Manifest.permission.ACCESS_COARSE_LOCATION)
        val lm = app.getSystemService(LocationManager::class.java)
        listOf(LocationManager.FUSED_PROVIDER, LocationManager.NETWORK_PROVIDER).forEach { shadowOf(lm).setProviderEnabled(it, false) }
        shadowOf(lm).setProviderEnabled(LocationManager.GPS_PROVIDER, true)
        toNewOutdoorPlace()
        tap(R.string.wizard_use_location)
        val unavailable = s(R.string.wizard_location_unavailable)
        compose.waitUntil(5_000) {
            // A GPS fix is on offer the whole time; taking it would fill the fields.
            shadowOf(lm).simulateLocation(Location(LocationManager.GPS_PROVIDER).apply { latitude = 44.81234; longitude = 20.46789 })
            compose.onAllNodesWithText(unavailable).fetchSemanticsNodes().isNotEmpty()
        }
        assertLocationUnavailableAndFieldsUnchanged()
    }

    // ---- Light belongs to the plant (D87) ----

    /** Robolectric has no sensors unless added; with one, "Check the light" shows wherever the light is asked. */
    private fun addLightSensor(): Sensor {
        val sensor = ShadowSensor.newInstance(Sensor.TYPE_LIGHT)
        shadowOf(compose.activity.getSystemService(SensorManager::class.java)).addSensor(sensor)
        return sensor
    }

    private val litRoom = PlaceEntity(name = "Room", outdoor = false, latitude = 44.8, longitude = 20.5)
    private val litBalcony = PlaceEntity(name = "Balcony", outdoor = true, latitude = 44.8, longitude = 20.5)

    private fun litPlant(place: PlaceEntity, light: String?, lux: Double? = null): Long = runBlocking {
        g.garden.savePlant(
            PlantEntity(
                name = "Lit plant", placeId = g.garden.savePlace(place), archetypeId = "indoor-tropical-foliage", canopyWidthCm = 25.0,
                potVolumeL = potVolumeL(20.0, "STANDARD"), acquiredOn = "2026-01-01", lightClass = light, lux = lux,
            ),
        )
    }

    private fun editToExposure(id: Long, outdoor: Boolean = false) {
        startEditing(id, "Lit plant")
        press(R.string.wizard_next_where)
        press(R.string.wizard_next_pot)
        press(if (outdoor) R.string.wizard_next_weather else R.string.wizard_next_light)
        assertStep(4)
    }

    @Test
    fun theWizardAsksTheLightForAnIndoorPlantAndNotForAnOutdoorOne() {
        addLightSensor()
        runBlocking { g.garden.savePlace(litRoom); g.garden.savePlace(litBalcony) }
        start()
        field(R.string.wizard_name).performTextInput("Zzplant")
        press(R.string.wizard_next_where)
        tap(R.string.place_indoor)
        tap("Room")
        press(R.string.wizard_next_pot)
        field(R.string.wizard_pot_width).performTextInput("20")
        field(R.string.wizard_plant_width).performTextInput("20")
        press(R.string.wizard_next_light)
        compose.onNodeWithText(s(R.string.wizard_light_medium)).assertExists()
        compose.onNodeWithText(s(R.string.light_check)).assertExists()

        compose.onNodeWithText(s(R.string.back)).performClick()
        compose.onNodeWithText(s(R.string.back)).performClick()
        assertStep(2)
        tap(R.string.place_outdoor)
        tap("Balcony")
        press(R.string.wizard_next_pot)
        press(R.string.wizard_next_weather)
        compose.onNodeWithText(s(R.string.wizard_rain)).assertExists()
        compose.onNodeWithText(s(R.string.wizard_light_medium)).assertDoesNotExist()
        compose.onNodeWithText(s(R.string.light_check)).assertDoesNotExist()
    }

    @Test
    fun aNewPlantInAPlaceWithNoPlantsStartsWithThePlacesOldLight() {
        runBlocking { g.garden.savePlace(litRoom.copy(lightClass = "DIRECT", lux = 40_000.0)) }
        start()
        field(R.string.wizard_name).performTextInput("Zzplant")
        press(R.string.wizard_next_where)
        tap(R.string.place_indoor)
        tap("Room")
        press(R.string.wizard_next_pot)
        field(R.string.wizard_pot_width).performTextInput("20")
        field(R.string.wizard_plant_width).performTextInput("20")
        press(R.string.wizard_next_light)
        compose.onNodeWithText(s(R.string.wizard_light_direct)).assertIsSelected()
        saveAndWait()
        val p = plants().single()
        assertEquals("DIRECT", p.lightClass)
        // The place's reading was for the place, not for this spot.
        assertNull(p.lux)
    }

    @Test
    fun movingAPlantBetweenIndoorPlacesKeepsItsLight() {
        val id = litPlant(litRoom, "HIGH", lux = 6_200.0)
        val study = runBlocking {
            val study = g.garden.savePlace(PlaceEntity(name = "Study", outdoor = false, latitude = 44.8, longitude = 20.5, lightClass = "LOW"))
            g.garden.savePlant(PlantEntity(name = "Neighbour", placeId = study, canopyWidthCm = 20.0, potVolumeL = 1.0, acquiredOn = "2026-01-01", lightClass = "LOW"))
            study
        }
        startEditing(id, "Lit plant")
        press(R.string.wizard_next_where)
        tap("Study")
        press(R.string.wizard_next_pot)
        press(R.string.wizard_next_light)
        compose.onNodeWithText(s(R.string.wizard_light_high)).assertIsSelected()
        saveAndWait()
        val p = plants().single { it.id == id }
        assertEquals(study, p.placeId)
        assertEquals("HIGH", p.lightClass)
        assertEquals(6_200.0, p.lux!!, 0.0)
    }

    @Test
    fun editingAnIndoorPlantShowsAndSavesItsOwnLight() {
        addLightSensor()
        val id = litPlant(litRoom, "HIGH")
        editToExposure(id)
        compose.onNodeWithText(s(R.string.wizard_light_high)).assertIsSelected()
        compose.onNodeWithText(s(R.string.light_check)).assertExists()
        tap(R.string.wizard_light_low)
        saveAndWait()
        assertEquals("LOW", plants().single().lightClass)
        assertNull(places().single().lightClass)
    }

    @Test
    fun editingAnOutdoorPlantShowsNoLightChoice() {
        addLightSensor()
        val id = litPlant(litBalcony, null)
        editToExposure(id, outdoor = true)
        compose.onNodeWithText(s(R.string.wizard_rain)).assertExists()
        compose.onNodeWithText(s(R.string.wizard_light_medium)).assertDoesNotExist()
        compose.onNodeWithText(s(R.string.light_check)).assertDoesNotExist()
    }

    /** D28: the check picks a class for the plant; the reading itself is never stored. */
    @Test
    fun checkingTheLightSetsOnlyThePlantsClass() {
        val sensor = addLightSensor()
        val id = litPlant(litRoom, "LOW", lux = 300.0)
        editToExposure(id)
        compose.onNodeWithText(s(R.string.wizard_light_low)).assertIsSelected()
        val check = compose.onNodeWithText(s(R.string.light_check)).performScrollTo()
        compose.mainClock.autoAdvance = false
        check.performClick()
        compose.mainClock.advanceTimeBy(500)
        val reading = SensorEventBuilder.newBuilder().setSensor(sensor).setValues(floatArrayOf(6_000f)).build()
        compose.runOnUiThread { shadowOf(compose.activity.getSystemService(SensorManager::class.java)).sendSensorEventToListeners(reading) }
        compose.mainClock.advanceTimeBy(3_500)
        compose.mainClock.autoAdvance = true
        compose.onNodeWithText(s(R.string.wizard_light_high)).assertIsSelected()
        saveAndWait()
        val p = plants().single()
        assertEquals("HIGH", p.lightClass)
        assertNull(p.lux)
        assertNull(places().single().lightClass)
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
