// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.ui

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnySibling
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.room.Room
import androidx.sqlite.driver.AndroidSQLiteDriver
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.WorkManager
import com.dropbox.differ.SimpleImageComparator
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.captureScreenRoboImage
import com.kostavukicevic.plants.Graph
import com.kostavukicevic.plants.R
import com.kostavukicevic.plants.UrlTransport
import com.kostavukicevic.plants.caredb.CareDb
import com.kostavukicevic.plants.data.DbResponseStore
import com.kostavukicevic.plants.data.Garden
import com.kostavukicevic.plants.data.GardenDao
import com.kostavukicevic.plants.data.GardenDb
import com.kostavukicevic.plants.data.PlaceEntity
import com.kostavukicevic.plants.data.PlantEntity
import com.kostavukicevic.plants.data.WeatherDayEntity
import com.kostavukicevic.plants.graph
import com.kostavukicevic.plants.ui.theme.OvergrownTheme
import com.kostavukicevic.plants.weather.MetNorway
import com.kostavukicevic.plants.weather.WeatherService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import kotlin.time.Instant

/** Golden images of the four add-plant steps, what the plant needs against too little light, enough light, dry air and cold nights, the light step while editing an indoor plant, the pot step with a height, a new outdoor place with "Use my location", and step 1 with search results (one of each kind) and with no match, light and dark, at 1.0x, 1.3x and 2.0x. */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w400dp-h800dp-xhdpi")
class WizardScreenshotTest(private val dark: Boolean, private val fontScale: Float) {

    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(RegisterHostActivity()).around(compose)

    private val suffix = "${if (dark) "dark" else "light"}_${fontScale}x"

    // Any changed pixel fails, as in ThemeScreenshotTest. Built per instance, inside the Robolectric sandbox.
    private val exact = RoborazziOptions(
        compareOptions = RoborazziOptions.CompareOptions(changeThreshold = 0f, imageComparator = SimpleImageComparator(maxDistance = 0f)),
    )

    private lateinit var g: Graph

    @Before
    fun setUp() {
        g = useFixedClockDatabase()
        runBlocking {
            g.garden.savePlace(PlaceEntity(name = "Kitchen", outdoor = false, latitude = 44.8, longitude = 20.5))
            g.garden.savePlace(PlaceEntity(name = "Bedroom", outdoor = false, latitude = 44.8, longitude = 20.5))
            g.garden.savePlace(PlaceEntity(name = "Balcony", outdoor = true, latitude = 44.8, longitude = 20.5))
        }
    }

    private fun s(id: Int, vararg args: Any) = compose.activity.getString(id, *args)

    /** Waits for the places to load, which enables Next, so every image shows the loaded wizard. */
    private fun start(db: CareDb = WizardTest.FIXTURE_DB) {
        compose.setContent {
            FontScaled(fontScale) {
                OvergrownTheme(dark = dark) { AddPlantWizard(null, onDone = {}, careDb = db) }
            }
        }
        compose.waitUntil(5_000) { compose.onAllNodes(hasText(s(R.string.wizard_next_where)) and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
    }

    @OptIn(ExperimentalRoborazziApi::class)
    private fun capture(name: String) {
        compose.waitForIdle()
        captureScreenRoboImage("src/test/snapshots/wizard_${name}_$suffix.png", roborazziOptions = exact)
    }

    private fun type(label: Int, text: String) = compose.onNode(hasSetTextAction() and hasText(s(label))).performScrollTo().performTextInput(text)
    private fun tap(id: Int) = compose.onNodeWithText(s(id)).performScrollTo().performClick()

    private fun next(id: Int) {
        compose.waitUntil(5_000) { compose.onAllNodes(hasText(s(id)) and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText(s(id)).performClick()
    }

    /** Clears focus so no cursor blinks into the image. */
    private fun unfocus() = compose.runOnUiThread { compose.activity.currentFocus?.clearFocus() }

    @Test
    fun step1() {
        start()
        capture("step1")
    }

    @Test
    fun step1Results() {
        start()
        type(R.string.wizard_name, "Test")
        unfocus()
        capture("step1_results")
    }

    /** A species row, a name-table row and an archetype row, in that order. */
    @Test
    fun step1ResultKinds() {
        start(WizardTest.NAMES_DB)
        type(R.string.wizard_name, "Test")
        unfocus()
        capture("step1_result_kinds")
    }

    /** The shipped asset: two plants called "money tree", with the line above them and each one's hint (D84). */
    @Test
    fun step1SharedName() {
        start(g.careDb!!)
        type(R.string.wizard_name, "money tree")
        unfocus()
        capture("step1_shared_name")
    }

    /** The shipped asset: one plant called "asparagus fern", shown as any single match. */
    @Test
    fun step1SingleName() {
        start(g.careDb!!)
        type(R.string.wizard_name, "asparagus fern")
        unfocus()
        capture("step1_single_name")
    }

    /** The outdoor look tiles: Outdoors chosen, one look picked (D118). */
    @Test
    fun step1OutdoorLooks() {
        start()
        type(R.string.wizard_name, "Zzplant")
        tap(R.string.wizard_looks_outdoor)
        tap(R.string.look_vegetable)
        unfocus()
        compose.onNodeWithText(s(R.string.wizard_look_title)).performScrollTo()
        capture("step1_outdoor_looks")
    }

    /** Other / not sure at the end of the outdoor look tiles, picked (D118). */
    @Test
    fun step1OutdoorLooksOther() {
        start()
        type(R.string.wizard_name, "Zzplant")
        tap(R.string.wizard_looks_outdoor)
        tap(R.string.look_other)
        unfocus()
        compose.onNodeWithText(s(R.string.look_other)).performScrollTo()
        capture("step1_outdoor_looks_other")
    }

    /** The one look without a picture has its label at the bottom, level with its neighbour's, and clear of its mark. */
    @Test
    fun otherLookLabelSitsAtTheBottom() {
        start()
        for ((group, neighbour) in listOf(R.string.wizard_looks_indoor to R.string.look_herb, R.string.wizard_looks_outdoor to R.string.look_conifer)) {
            tap(group)
            tap(R.string.look_other)
            fun tile(id: Int) = compose.onNodeWithText(s(id)).getUnclippedBoundsInRoot()
            fun label(id: Int) = compose.onNodeWithText(s(id), useUnmergedTree = true).getUnclippedBoundsInRoot()
            assertEquals(tile(neighbour).bottom - label(neighbour).bottom, tile(R.string.look_other).bottom - label(R.string.look_other).bottom)
            if (fontScale == 1.0f) assertEquals(label(neighbour).bottom, label(R.string.look_other).bottom)
            val mark = compose.onNode(hasTestTag(SELECTED_MARK) and hasAnySibling(hasText(s(R.string.look_other))), useUnmergedTree = true).getUnclippedBoundsInRoot()
            assertTrue("mark ends at ${mark.bottom}, label starts at ${label(R.string.look_other).top}", mark.bottom <= label(R.string.look_other).top)
        }
    }

    @Test
    fun step1NoMatch() {
        start()
        type(R.string.wizard_name, "Zzplant")
        tap(R.string.look_fern)
        unfocus()
        compose.onNodeWithText(s(R.string.wizard_name)).performScrollTo()
        capture("step1_no_match")
    }

    /** A plant the care model cannot predict: the not-supported line under the name (D153). */
    @Test
    fun step1NotSupported() {
        start()
        type(R.string.wizard_name, "lucky bamboo")
        unfocus()
        compose.onNodeWithText(s(R.string.wizard_name)).performScrollTo()
        capture("step1_not_supported")
    }

    @Test
    fun steps2To4() {
        start()
        type(R.string.wizard_name, "Zzplant")
        tap(R.string.look_leafy)
        next(R.string.wizard_next_where)
        tap(R.string.place_indoor)
        compose.onNodeWithText("Kitchen").performClick()
        capture("step2")
        next(R.string.wizard_next_pot)
        type(R.string.wizard_pot_width, "20")
        type(R.string.wizard_plant_width, "30")
        unfocus()
        compose.onNodeWithText(s(R.string.wizard_pot_title)).performScrollTo()
        capture("step3")
        next(R.string.wizard_next_light)
        tap(R.string.wizard_light_high)
        compose.onAllNodesWithText(s(R.string.wizard_exposure_indoor_title))[0].performScrollTo()
        capture("step4")
    }

    /** Editing an indoor plant: the light step shows the plant's own light (D87). */
    @Test
    fun step4Editing() {
        val id = runBlocking {
            val kitchen = g.garden.places.first().single { it.name == "Kitchen" }.id
            g.garden.savePlant(
                PlantEntity(
                    name = "Zzplant", placeId = kitchen, archetypeId = "indoor-tropical-foliage", canopyWidthCm = 30.0,
                    potVolumeL = 4.0, acquiredOn = "2026-11-01", lightClass = "LOW",
                ),
            )
        }
        compose.setContent {
            FontScaled(fontScale) {
                OvergrownTheme(dark = dark) { AddPlantWizard(id, onDone = {}, careDb = WizardTest.FIXTURE_DB) }
            }
        }
        next(R.string.wizard_next_where)
        next(R.string.wizard_next_pot)
        next(R.string.wizard_next_light)
        compose.onAllNodesWithText(s(R.string.wizard_exposure_indoor_title))[0].performScrollTo()
        capture("step4_editing")
    }

    /** The pot step with a height typed in: once at the fields, once at the estimate under Advanced. */
    @Test
    fun step3WithHeight() {
        start()
        type(R.string.wizard_name, "Zzplant")
        tap(R.string.look_leafy)
        next(R.string.wizard_next_where)
        tap(R.string.place_indoor)
        compose.onNodeWithText("Kitchen").performClick()
        next(R.string.wizard_next_pot)
        // The click action rather than a touch, so no ripple is caught mid-fade in the image.
        compose.onNodeWithText(s(R.string.wizard_advanced)).performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
        // The height first, while the field is empty: typed after the width it would add to the shape's fitted height.
        type(R.string.wizard_pot_height, "13")
        type(R.string.wizard_pot_width, "14")
        type(R.string.wizard_plant_width, "30")
        unfocus()
        compose.onNodeWithText(s(R.string.wizard_pot_title)).performScrollTo()
        capture("step3_height")
        compose.onNodeWithText(s(R.string.field_pot_volume)).performScrollTo()
        capture("step3_height_estimate")
    }

    @Test
    fun step2NewOutdoorPlace() {
        start()
        type(R.string.wizard_name, "Zzplant")
        next(R.string.wizard_next_where)
        tap(R.string.place_outdoor)
        tap(R.string.wizard_new_place)
        unfocus()
        compose.onNodeWithText(s(R.string.wizard_use_location)).performScrollTo()
        capture("step2_new_outdoor")
    }

    /** A new indoor spot: warmth and dry air are asked on the place step, as in the place editor. */
    @Test
    fun step2NewIndoorSpot() {
        start()
        type(R.string.wizard_name, "Zzplant")
        tap(R.string.look_leafy)
        next(R.string.wizard_next_where)
        tap(R.string.place_indoor)
        tap(R.string.wizard_new_spot)
        unfocus()
        compose.onNodeWithText(s(R.string.field_dry_air)).performScrollTo()
        capture("step2_new_indoor")
    }

    /** The pot step with the Porous material picked. */
    @Test
    fun step3Porous() {
        start()
        type(R.string.wizard_name, "Zzplant")
        tap(R.string.look_leafy)
        next(R.string.wizard_next_where)
        tap(R.string.place_indoor)
        compose.onNodeWithText("Kitchen").performClick()
        next(R.string.wizard_next_pot)
        tap(R.string.material_porous)
        unfocus()
        compose.onNodeWithText(s(R.string.material_porous)).performScrollTo()
        capture("step3_porous")
    }

    /** An outdoor plant's last step: rain and wind, each answer with its hint and the defaults marked. */
    @Test
    fun step4Outdoor() {
        start()
        type(R.string.wizard_name, "Zzplant")
        tap(R.string.wizard_looks_outdoor)
        tap(R.string.look_vegetable)
        next(R.string.wizard_next_where)
        tap(R.string.place_outdoor)
        compose.onNodeWithText("Balcony").performClick()
        next(R.string.wizard_next_pot)
        type(R.string.wizard_pot_width, "20")
        type(R.string.wizard_plant_width, "30")
        unfocus()
        next(R.string.wizard_next_weather)
        compose.onNodeWithText(s(R.string.wizard_rain)).performScrollTo()
        capture("step4_outdoor")
    }

    /** Snake plant (high light in the shipped care data) in the kitchen, at the light step with [light] chosen. */
    private fun snakePlantWith(light: Int) {
        start(g.careDb!!)
        type(R.string.wizard_name, "snake plant")
        compose.onNodeWithText("Snake Plant").performScrollTo().performClick()
        next(R.string.wizard_next_where)
        tap(R.string.place_indoor)
        compose.onNodeWithText("Kitchen").performClick()
        next(R.string.wizard_next_pot)
        type(R.string.wizard_pot_width, "14")
        type(R.string.wizard_plant_width, "20")
        unfocus()
        next(R.string.wizard_next_light)
        compose.onNodeWithText(s(light)).performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
        compose.onNodeWithText(s(R.string.needs_title)).performScrollTo()
    }

    /** Medium light for a high-light plant: the "needs more light" line (D88). */
    @Test
    fun step4NeedsMoreLight() {
        snakePlantWith(R.string.wizard_light_medium)
        toTheEnd()
        capture("step4_needs_more_light")
    }

    /** Scrolls the step to its end, so a warning at the bottom shows whole above the Save bar. */
    private fun toTheEnd() {
        compose.waitForIdle()
        compose.onNode(hasScrollAction()).performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, 100_000f) }
    }

    /** A fern (high humidity in the shipped moisture-loving group) in a place marked dry air (D88). */
    @Test
    fun step4NeedsHumidAir() {
        runBlocking { g.garden.savePlace(PlaceEntity(name = "Living room", outdoor = false, latitude = 44.8, longitude = 20.5, dryAir = true)) }
        start(g.careDb!!)
        type(R.string.wizard_name, "fern")
        unfocus()
        tap(R.string.look_fern)
        next(R.string.wizard_next_where)
        tap(R.string.place_indoor)
        compose.onNodeWithText("Living room").performScrollTo().performClick()
        next(R.string.wizard_next_pot)
        type(R.string.wizard_pot_width, "14")
        type(R.string.wizard_plant_width, "20")
        unfocus()
        next(R.string.wizard_next_light)
        compose.onNodeWithText(s(R.string.wizard_light_medium)).performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
        compose.waitUntil(5_000) { compose.onAllNodesWithText(s(R.string.needs_humid_dry_air)).fetchSemanticsNodes().isNotEmpty() }
        toTheEnd()
        capture("step4_needs_humid_air")
    }

    /** The light it needs: no warning. */
    @Test
    fun step4NeedsMet() {
        snakePlantWith(R.string.wizard_light_high)
        compose.onNodeWithText(s(R.string.needs_min_temp, wholeDegrees(compose.activity, 4.4))).performScrollTo()
        capture("step4_needs_met")
    }

    /** Basil (10 °C minimum) on a balcony whose coming nights go down to 4 °C. */
    @Test
    fun step2NeedsWarmerNights() {
        val balcony = runBlocking { g.garden.places.first().single { it.name == "Balcony" }.id }
        runBlocking {
            g.garden.savePlant(PlantEntity(name = "Rosemary", placeId = balcony, archetypeId = "outdoor-mediterranean-shrub", canopyWidthCm = 20.0, potVolumeL = 2.0, acquiredOn = "2026-11-01"))
            val dao = Garden::class.java.getDeclaredField("dao").apply { isAccessible = true }.get(g.garden) as GardenDao
            dao.upsertWeather(
                (24..26).map { d -> WeatherDayEntity(balcony, "2026-11-$d", 4.0, 12.0, 0.0, provider = "OPEN_METEO", fetchedAtEpochMs = NOW.toEpochMilliseconds()) },
            )
        }
        start(g.careDb!!)
        type(R.string.wizard_name, "basil")
        compose.onNodeWithText("Basil").performScrollTo().performClick()
        next(R.string.wizard_next_where)
        tap(R.string.place_outdoor)
        compose.onNodeWithText("Balcony").performClick()
        val cold = s(R.string.needs_colder, wholeDegrees(compose.activity, 4.0))
        compose.waitUntil(5_000) { compose.onAllNodesWithText(cold).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText(cold).performScrollTo()
        capture("step2_needs_cold")
    }

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "dark={0}, fontScale={1}")
        fun params() = listOf(1.0f, 1.3f, 2.0f).flatMap { scale -> listOf(arrayOf<Any>(false, scale), arrayOf<Any>(true, scale)) }

        /** Step 3 shows today's date, so the images need a clock that does not move. */
        private val NOW = Instant.parse("2026-11-24T09:00:00Z")

        /** [useTestDatabase] with a fixed clock and time zone. */
        private fun useFixedClockDatabase(): Graph {
            val app = ApplicationProvider.getApplicationContext<Application>()
            if (!WorkManager.isInitialized()) WorkManager.initialize(app, Configuration.Builder().build())
            val g = app.graph
            val db = Room.inMemoryDatabaseBuilder(app, GardenDb::class.java)
                .setDriver(AndroidSQLiteDriver())
                .setQueryCoroutineContext(Dispatchers.IO)
                .build()
            val now = { NOW }
            val metNorway = MetNorway(UrlTransport, DbResponseStore(db.dao()), now, g.versionName, TimeZone.UTC)
            val garden = Garden(
                db, g.settings, WeatherService(g.openMeteo, metNorway, g.settings), g.openMeteo, { null }, now,
                { TimeZone.UTC }, File(app.filesDir, "photos"),
            )
            Graph::class.java.getDeclaredField("garden").apply { isAccessible = true }.set(g, garden)
            return g
        }
    }
}
