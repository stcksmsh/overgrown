// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.hasSetTextAction
import com.kostavukicevic.plants.Graph
import com.kostavukicevic.plants.R
import com.kostavukicevic.plants.caredb.CareDb
import com.kostavukicevic.plants.data.Garden
import com.kostavukicevic.plants.data.GardenDao
import com.kostavukicevic.plants.data.PlaceEntity
import com.kostavukicevic.plants.data.PlantEntity
import com.kostavukicevic.plants.data.WeatherDayEntity
import com.kostavukicevic.plants.ui.theme.OvergrownTheme
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.plus
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.time.Clock

/** "What it needs" in the add-plant wizard and on the edit screen: the care data's light and cold, compared with the spot (D88). */
@RunWith(RobolectricTestRunner::class)
class PlantNeedsTest {

    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(RegisterHostActivity()).around(compose)

    private lateinit var g: Graph

    @Before
    fun setUp() {
        g = useTestDatabase()
    }

    private fun s(id: Int, vararg args: Any) = compose.activity.getString(id, *args)

    private fun start(plantId: Long? = null, db: CareDb = g.careDb!!) =
        compose.setContent { OvergrownTheme { AddPlantWizard(plantId, onDone = {}, careDb = db) } }

    private fun tap(text: String) = compose.onNodeWithText(text).performScrollTo().performClick()
    private fun tap(id: Int) = tap(s(id))

    private fun press(id: Int) {
        compose.waitUntil(5_000) { compose.onAllNodes(hasText(s(id)) and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
        compose.onAllNodesWithText(s(id))[0].performClick()
    }

    private fun shows(text: String) = compose.waitUntil(5_000) { compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
    private fun absent(text: String) = compose.onNodeWithText(text).assertDoesNotExist()
    private fun lowest(c: Double) = wholeDegrees(compose.activity, c)

    private fun save(place: PlaceEntity) = runBlocking { g.garden.savePlace(place) }

    private fun save(plant: PlantEntity) = runBlocking { g.garden.savePlant(plant) }

    private fun plant(name: String, placeId: Long, slug: String? = null, archetype: String? = null, light: String? = null) = PlantEntity(
        name = name, placeId = placeId, speciesSlug = slug, archetypeId = archetype, canopyWidthCm = 20.0, potVolumeL = 2.0,
        acquiredOn = g.garden.today().toString(), lightClass = light,
    )

    /** Fetched forecast nights from today at [placeId], each with [tMin]. */
    private fun forecast(placeId: Long, tMin: Double) {
        val dao = Garden::class.java.getDeclaredField("dao").apply { isAccessible = true }.get(g.garden) as GardenDao
        val today = g.garden.today()
        val at = Clock.System.now().toEpochMilliseconds()
        runBlocking {
            dao.upsertWeather((0..2).map { n -> WeatherDayEntity(placeId, today.plus(DatePeriod(days = n)).toString(), tMin, tMin + 8, 0.0, provider = "OPEN_METEO", fetchedAtEpochMs = at) })
        }
    }

    @Test
    fun aSnakePlantInTooLittleLightIsToldItNeedsMoreAndItsOwnClassClearsIt() {
        // The shipped care data puts the snake plant in high light.
        assertEquals("high", g.careDb!!.species("dracaena-trifasciata")!!.light?.lightClass)
        save(PlaceEntity(name = "Kitchen", outdoor = false, latitude = 44.8, longitude = 20.5))
        start()
        compose.onNode(hasSetTextAction() and hasText(s(R.string.wizard_name))).performScrollTo().performTextInput("snake plant")
        tap("Snake Plant")
        press(R.string.wizard_next_where)
        tap(R.string.place_indoor)
        tap("Kitchen")
        press(R.string.wizard_next_pot)
        compose.onNode(hasSetTextAction() and hasText(s(R.string.wizard_pot_width))).performScrollTo().performTextInput("14")
        compose.onNode(hasSetTextAction() and hasText(s(R.string.wizard_plant_width))).performScrollTo().performTextInput("20")
        // The light question has not been shown yet: no warning on the step before it.
        absent(s(R.string.needs_more_light))
        press(R.string.wizard_next_light)

        shows(s(R.string.needs_title))
        shows(s(R.string.needs_light, s(R.string.wizard_light_high)))
        shows(s(R.string.needs_min_temp, lowest(4.4)))
        shows(s(R.string.needs_more_light))
        press(R.string.back)
        absent(s(R.string.needs_more_light))
        press(R.string.wizard_next_light)
        shows(s(R.string.needs_more_light))
        tap(R.string.wizard_light_high)
        absent(s(R.string.needs_more_light))
        tap(R.string.wizard_light_medium)
        shows(s(R.string.needs_more_light))
        tap(R.string.wizard_light_direct)
        absent(s(R.string.needs_more_light))
    }

    @Test
    fun basilOutsideIsWarnedOfNightsBelowItsMinimumAndAPlaceWithoutAForecastSaysSo() {
        val balcony = save(PlaceEntity(name = "Balcony", outdoor = true, latitude = 44.8, longitude = 20.5))
        save(PlaceEntity(name = "Terrace", outdoor = true, latitude = 44.8, longitude = 20.5))
        // The forecast is the one the alerts read: from a plant's status at that place.
        save(plant("Rosemary", balcony, archetype = "outdoor-mediterranean-shrub"))
        forecast(balcony, tMin = 4.0)
        start()
        compose.onNode(hasSetTextAction() and hasText(s(R.string.wizard_name))).performScrollTo().performTextInput("basil")
        tap("Basil")
        press(R.string.wizard_next_where)
        tap(R.string.place_outdoor)
        tap("Balcony")

        // Tender says "about 10 °C" already, so the 10.0 °C minimum is not a second line.
        shows(s(R.string.needs_frost_tender))
        absent(s(R.string.needs_min_temp, lowest(10.0)))
        compose.onNodeWithText("10.0", substring = true).assertDoesNotExist()
        // Outdoors the light need shows without the room wording, and is not compared.
        shows(s(R.string.needs_light, s(R.string.needs_light_outdoor_high)))
        absent(s(R.string.needs_light, s(R.string.wizard_light_high)))
        absent(s(R.string.needs_more_light))
        shows(s(R.string.needs_colder, lowest(4.0)))
        absent(s(R.string.needs_no_forecast))

        tap("Terrace")
        shows(s(R.string.needs_no_forecast))
        absent(s(R.string.needs_colder, lowest(4.0)))
        absent(s(R.string.needs_min_temp, lowest(10.0)))
    }

    @Test
    fun temperaturesShowInWholeDegreesWithATrueMinus() {
        assertEquals("10 °C", lowest(10.0))
        assertEquals("4 °C", lowest(4.4))
        assertEquals("\u22124 °C", lowest(-3.8))
        // Rounding to zero leaves no minus.
        assertEquals("0 °C", lowest(-0.4))
    }

    @Test
    fun theMinimumLineGoesOnlyWhenTheFrostLineSaysTheSameLimit() {
        assertEquals(10, frostLimitC("tender"))
        assertEquals(0, frostLimitC("frost_free"))
        assertEquals(-5, frostLimitC("light_frost"))
        assertEquals(-15, frostLimitC("hardy"))
        assertEquals(null, frostLimitC("very_hardy"))
        assertEquals(null, frostLimitC(null))
    }

    // The fixture species has no light or temperature values.
    @Test
    fun unknownValuesIndoorsSayNoDataAndNeverShowANumber() {
        val kitchen = save(PlaceEntity(name = "Kitchen", outdoor = false, latitude = 44.8, longitude = 20.5))
        val indoors = save(plant("Test cactus", kitchen, slug = "testus-plantus", archetype = "indoor-succulent", light = "LOW"))
        start(indoors, WizardTest.FIXTURE_DB)
        press(R.string.wizard_next_where)
        press(R.string.wizard_next_pot)
        press(R.string.wizard_next_light)
        shows(s(R.string.needs_light_none))
        shows(s(R.string.needs_min_temp_none))
        shows(s(R.string.needs_humidity_none))
        absent(s(R.string.needs_more_light))
        compose.onNodeWithText("°C", substring = true).assertDoesNotExist()
    }

    @Test
    fun unknownValuesOutdoorsSayNoDataAndAreNotComparedWithTheNights() {
        val balcony = save(PlaceEntity(name = "Balcony", outdoor = true, latitude = 44.8, longitude = 20.5))
        val outdoors = save(plant("Test cactus", balcony, slug = "testus-plantus", archetype = "indoor-succulent"))
        forecast(balcony, tMin = -5.0)
        start(outdoors, WizardTest.FIXTURE_DB)
        press(R.string.wizard_next_where)
        shows(s(R.string.needs_light_none))
        shows(s(R.string.needs_humidity_none))
        shows(s(R.string.needs_min_temp_none))
        shows(s(R.string.needs_frost_none))
        // Nothing to compare the nights with.
        compose.onNodeWithText("°C", substring = true).assertDoesNotExist()
        absent(s(R.string.needs_no_forecast))
    }

    @Test
    fun aPlantKnownOnlyByItsTypedNameHasNothingKnownYet() {
        val kitchen = save(PlaceEntity(name = "Kitchen", outdoor = false, latitude = 44.8, longitude = 20.5))
        val unknown = save(plant("Mystery", kitchen))
        start(unknown, WizardTest.FIXTURE_DB)
        press(R.string.wizard_next_where)
        press(R.string.wizard_next_pot)
        press(R.string.wizard_next_light)
        shows(s(R.string.needs_nothing_known))
        absent(s(R.string.needs_light_none))
    }

    @Test
    fun theEditScreenShowsTheSameBlock() {
        val kitchen = save(PlaceEntity(name = "Kitchen", outdoor = false, latitude = 44.8, longitude = 20.5))
        val id = save(plant("Snake plant", kitchen, slug = "dracaena-trifasciata", archetype = "indoor-succulent", light = "LOW"))
        start(id)
        press(R.string.wizard_next_where)
        press(R.string.wizard_next_pot)
        press(R.string.wizard_next_light)
        shows(s(R.string.needs_title))
        shows(s(R.string.needs_light, s(R.string.wizard_light_high)))
        shows(s(R.string.needs_more_light))
        tap(R.string.wizard_light_high)
        absent(s(R.string.needs_more_light))
    }

    @Test
    fun theOutdoorEditScreenShowsTheBlockOnThePlaceStep() {
        val balcony = save(PlaceEntity(name = "Balcony", outdoor = true, latitude = 44.8, longitude = 20.5))
        val id = save(plant("Basil", balcony, slug = "ocimum-basilicum", archetype = "outdoor-leafy-herb"))
        forecast(balcony, tMin = 4.0)
        start(id)
        press(R.string.wizard_next_where)
        shows(s(R.string.needs_title))
        shows(s(R.string.needs_light, s(R.string.needs_light_outdoor_high)))
        absent(s(R.string.needs_min_temp, lowest(10.0)))
        shows(s(R.string.needs_frost_tender))
        shows(s(R.string.needs_colder, lowest(4.0)))
    }

    // The shipped moisture-loving group wants high humidity.
    private fun moistureLoverIn(dryAir: Boolean) {
        assertEquals("high", g.careDb!!.archetypes.getValue("indoor-moisture-loving").defaults.season?.humidityClass)
        val bathroom = save(PlaceEntity(name = "Bathroom", outdoor = false, latitude = 44.8, longitude = 20.5, dryAir = dryAir))
        start(save(plant("Fern", bathroom, archetype = "indoor-moisture-loving", light = "MEDIUM")))
        press(R.string.wizard_next_where)
        press(R.string.wizard_next_pot)
        press(R.string.wizard_next_light)
        shows(s(R.string.needs_humidity_high))
    }

    @Test
    fun aMoistureLoverInADryAirPlaceIsToldSo() {
        moistureLoverIn(dryAir = true)
        shows(s(R.string.needs_humid_dry_air))
    }

    @Test
    fun aMoistureLoverInAPlaceWithoutDryAirIsNotWarned() {
        moistureLoverIn(dryAir = false)
        absent(s(R.string.needs_humid_dry_air))
    }

    @Test
    fun aPlantWantingLowHumidityInADryAirPlaceIsNotWarned() {
        val kitchen = save(PlaceEntity(name = "Kitchen", outdoor = false, latitude = 44.8, longitude = 20.5, dryAir = true))
        start(save(plant("Snake plant", kitchen, slug = "dracaena-trifasciata", archetype = "indoor-succulent", light = "HIGH")))
        press(R.string.wizard_next_where)
        press(R.string.wizard_next_pot)
        press(R.string.wizard_next_light)
        shows(s(R.string.needs_humidity_low))
        absent(s(R.string.needs_humid_dry_air))
    }
}
