// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.ui

import android.hardware.Sensor
import android.hardware.SensorManager
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import com.dropbox.differ.SimpleImageComparator
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.captureScreenRoboImage
import com.kostavukicevic.plants.Graph
import com.kostavukicevic.plants.R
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
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowSensor
import java.io.File
import kotlin.time.Clock

/** The place editor: no place has a light setting, as light is each plant's own (D136). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w400dp-h800dp-xhdpi")
class PlaceEditorTest {

    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(RegisterHostActivity()).around(compose)

    private lateinit var g: Graph
    private var done = false

    @Before
    fun setUp() {
        g = useTestDatabase()
    }

    private fun s(id: Int) = compose.activity.getString(id)

    @OptIn(ExperimentalRoborazziApi::class)
    @Test
    fun anIndoorPlaceShowsNoLightAndSavingKeepsTheLightItStored() {
        // With a sensor the light check would show if the editor still had it.
        shadowOf(compose.activity.getSystemService(SensorManager::class.java)).addSensor(ShadowSensor.newInstance(Sensor.TYPE_LIGHT))
        val id = runBlocking {
            g.garden.savePlace(PlaceEntity(name = "Living room", outdoor = false, latitude = 44.8, longitude = 20.5, lightClass = "HIGH", lux = 6200.0))
        }
        compose.setContent { OvergrownTheme { EditPlaceScreen(id, onDone = { done = true }) } }
        compose.waitUntil(5_000) { compose.onAllNodes(hasText("Living room")).fetchSemanticsNodes().isNotEmpty() }

        compose.onNodeWithText(s(R.string.light_check)).assertDoesNotExist()
        assertNoLight()
        compose.onNodeWithContentDescription(s(R.string.field_dry_air)).assertExists()
        captureScreenRoboImage(
            "src/test/snapshots/place_editor_indoor_light_1.0x.png",
            roborazziOptions = RoborazziOptions(
                compareOptions = RoborazziOptions.CompareOptions(changeThreshold = 0f, imageComparator = SimpleImageComparator(maxDistance = 0f)),
            ),
        )

        compose.onNodeWithContentDescription(s(R.string.field_dry_air)).performScrollTo().performClick()
        compose.onNodeWithText(s(R.string.save)).performScrollTo().performClick()
        compose.waitUntil(5_000) { done }
        val p = runBlocking { g.garden.place(id) }!!
        assertTrue(p.dryAir)
        assertEquals("HIGH", p.lightClass)
        assertEquals(6200.0, p.lux!!, 0.0)
    }

    @Test
    fun aNewPlaceSavedWithoutTouchingRainStoresPartlyCovered() {
        // Weather requests are refused: saving an outdoor place fetches its forecast.
        val db = Garden::class.java.getDeclaredField("db").apply { isAccessible = true }.get(g.garden) as GardenDb
        val now = { Clock.System.now() }
        val http = HttpTransport { _, _ -> HttpResponse(503, emptyMap(), "") }
        val om = OpenMeteo(http, InMemoryResponseStore(), now)
        val met = MetNorway(http, InMemoryResponseStore(), now, "test", TimeZone.UTC)
        val garden = Garden(db, g.settings, WeatherService(om, met, g.settings), om, { null }, now, { TimeZone.currentSystemDefault() }, File(compose.activity.filesDir, "photos"))
        Graph::class.java.getDeclaredField("garden").apply { isAccessible = true }.set(g, garden)
        compose.setContent { OvergrownTheme { EditPlaceScreen(null, onDone = { done = true }) } }
        val field = { label: Int -> compose.onNode(hasSetTextAction() and hasText(s(label))) }
        field(R.string.field_name).performTextInput("Terrace")
        field(R.string.field_latitude).performScrollTo().performTextInput("44.8")
        field(R.string.field_longitude).performScrollTo().performTextInput("20.5")
        compose.onNodeWithText(s(R.string.save)).performScrollTo().performClick()
        compose.waitUntil(5_000) { done }
        val p = runBlocking { g.garden.places.first() }.single()
        assertTrue(p.outdoor)
        assertEquals("PARTIAL", p.rainExposure)
    }

    /** Neither the light question nor any of its answers is on the editor. */
    private fun assertNoLight() {
        compose.onNodeWithText(s(R.string.wizard_light)).assertDoesNotExist()
        for (l in listOf(R.string.wizard_light_direct, R.string.wizard_light_high, R.string.wizard_light_medium, R.string.wizard_light_low)) {
            compose.onNodeWithText(s(l)).assertDoesNotExist()
        }
    }

    @Test
    fun anIndoorPlaceWithNoLightSavesNone() {
        val id = runBlocking { g.garden.savePlace(PlaceEntity(name = "Shelf", outdoor = false, latitude = 44.8, longitude = 20.5)) }
        compose.setContent { OvergrownTheme { EditPlaceScreen(id, onDone = { done = true }) } }
        compose.waitUntil(5_000) { compose.onAllNodes(hasText("Shelf")).fetchSemanticsNodes().isNotEmpty() }
        assertNoLight()
        compose.onNodeWithText(s(R.string.save)).performScrollTo().performClick()
        compose.waitUntil(5_000) { done }
        assertNull(runBlocking { g.garden.place(id) }!!.lightClass)
    }

    @Test
    fun aNewIndoorPlaceAsksNoLightAndStoresNone() {
        compose.setContent { OvergrownTheme { EditPlaceScreen(null, onDone = { done = true }) } }
        val field = { label: Int -> compose.onNode(hasSetTextAction() and hasText(s(label))) }
        field(R.string.field_name).performTextInput("Hall")
        compose.onNodeWithText(s(R.string.place_indoor)).performClick()
        compose.onNodeWithText(s(R.string.warmth_warm)).performScrollTo().assertExists()
        assertNoLight()
        field(R.string.field_latitude).performScrollTo().performTextInput("44.8")
        field(R.string.field_longitude).performScrollTo().performTextInput("20.5")
        compose.onNodeWithText(s(R.string.save)).performScrollTo().performClick()
        compose.waitUntil(5_000) { done }
        val p = runBlocking { g.garden.places.first() }.single()
        assertFalse(p.outdoor)
        assertNull(p.lightClass)
    }

    @Test
    fun anIndoorSpotKeepsTheWarmthPickedAndAnOutdoorPlaceHasNone() {
        val (indoor, outdoor) = runBlocking {
            g.garden.savePlace(PlaceEntity(name = "Shelf", outdoor = false, latitude = 44.8, longitude = 20.5)) to
                g.garden.savePlace(PlaceEntity(name = "Balcony", outdoor = true, latitude = 44.8, longitude = 20.5))
        }
        // Null between two places, so each opening starts a new editor, as navigation does.
        var open by mutableStateOf<Long?>(indoor)
        compose.setContent { OvergrownTheme { open?.let { id -> EditPlaceScreen(id, onDone = { done = true }) } } }
        compose.waitUntil(5_000) { compose.onAllNodes(hasText("Shelf")).fetchSemanticsNodes().isNotEmpty() }

        val chip = { w: Int -> compose.onNodeWithText(s(w)) }
        chip(R.string.warmth_warm).assertIsSelected()
        for (hint in listOf(R.string.warmth_warm_hint, R.string.warmth_cool_spot_hint, R.string.warmth_cold_room_hint, R.string.warmth_very_cold_hint, R.string.warmth_by_heater_hint)) {
            compose.onNodeWithText(s(hint)).assertExists()
        }
        chip(R.string.warmth_cool_spot).performScrollTo().performClick()
        compose.onNodeWithText(s(R.string.save)).performScrollTo().performClick()
        compose.waitUntil(5_000) { done }
        assertEquals("COOL_SPOT", runBlocking { g.garden.place(indoor) }!!.warmth)

        // Opened again: the saved pick is the one selected.
        compose.runOnIdle { open = null }
        compose.runOnIdle { open = indoor }
        compose.waitUntil(5_000) { compose.onAllNodes(hasText("Shelf")).fetchSemanticsNodes().isNotEmpty() }
        compose.waitUntil(5_000) { runCatching { chip(R.string.warmth_cool_spot).assertIsSelected() }.isSuccess }
        chip(R.string.warmth_cool_spot).assertIsSelected()
        chip(R.string.warmth_warm).assertIsNotSelected()

        compose.runOnIdle { open = null }
        compose.runOnIdle { open = outdoor }
        compose.waitUntil(5_000) { compose.onAllNodes(hasText("Balcony")).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText(s(R.string.field_warmth)).assertDoesNotExist()
        compose.onNodeWithText(s(R.string.field_light)).assertDoesNotExist()
        for (w in listOf(R.string.warmth_warm, R.string.warmth_cool_spot, R.string.warmth_cold_room, R.string.warmth_very_cold, R.string.warmth_by_heater)) {
            compose.onNodeWithText(s(w)).assertDoesNotExist()
        }
    }

    @Test
    fun aVeryColdSpotIsPickedAndSaved() {
        val indoor = runBlocking { g.garden.savePlace(PlaceEntity(name = "Stairwell", outdoor = false, latitude = 44.8, longitude = 20.5)) }
        compose.setContent { OvergrownTheme { EditPlaceScreen(indoor, onDone = { done = true }) } }
        compose.waitUntil(5_000) { compose.onAllNodes(hasText("Stairwell")).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText(s(R.string.warmth_very_cold_hint)).performScrollTo().assertExists()
        compose.onNodeWithText(s(R.string.warmth_very_cold)).performScrollTo().performClick()
        compose.onNodeWithText(s(R.string.save)).performScrollTo().performClick()
        compose.waitUntil(5_000) { done }
        assertEquals("VERY_COLD", runBlocking { g.garden.place(indoor) }!!.warmth)
    }

    @Test
    fun switchingAPlaceWithPlantsToIndoorIsBlockedWithAReasonAndAnEmptyPlaceSwitches() {
        val full = runBlocking { g.garden.savePlace(PlaceEntity(name = "Terrace", outdoor = true, latitude = 44.8, longitude = 20.5)) }
        runBlocking { g.garden.savePlant(PlantEntity(name = "Pot", placeId = full, canopyWidthCm = 20.0, potVolumeL = 2.0, acquiredOn = "2026-01-01")) }
        val empty = runBlocking { g.garden.savePlace(PlaceEntity(name = "Yard", outdoor = true, latitude = 44.8, longitude = 20.5)) }
        var open by mutableStateOf<Long?>(full)
        compose.setContent { OvergrownTheme { open?.let { id -> EditPlaceScreen(id, onDone = { done = true }) } } }
        compose.waitUntil(5_000) { compose.onAllNodes(hasText("Terrace")).fetchSemanticsNodes().isNotEmpty() }

        compose.onNodeWithText(s(R.string.place_indoor_blocked)).assertDoesNotExist()
        compose.onNodeWithText(s(R.string.place_indoor)).performScrollTo().performClick()
        compose.onNodeWithText(s(R.string.place_indoor_blocked)).assertExists()
        compose.onNodeWithText(s(R.string.save)).performScrollTo().performClick()
        compose.waitForIdle()
        assertFalse(done)
        assertTrue(runBlocking { g.garden.place(full) }!!.outdoor)

        // Back to outdoor: nothing blocks it.
        compose.onNodeWithText(s(R.string.place_outdoor)).performScrollTo().performClick()
        compose.onNodeWithText(s(R.string.place_indoor_blocked)).assertDoesNotExist()

        // A place with no plants asks nothing.
        compose.runOnIdle { open = null }
        compose.runOnIdle { open = empty }
        compose.waitUntil(5_000) { compose.onAllNodes(hasText("Yard")).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText(s(R.string.place_indoor)).performScrollTo().performClick()
        compose.onNodeWithText(s(R.string.place_indoor_blocked)).assertDoesNotExist()
        compose.onNodeWithText(s(R.string.save)).performScrollTo().performClick()
        compose.waitUntil(5_000) { done }
        assertFalse(runBlocking { g.garden.place(empty) }!!.outdoor)
    }
}
