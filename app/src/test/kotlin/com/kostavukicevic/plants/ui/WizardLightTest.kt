// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.ui

import android.hardware.Sensor
import android.hardware.SensorManager
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import com.kostavukicevic.plants.R
import com.kostavukicevic.plants.data.PlaceEntity
import com.kostavukicevic.plants.data.PlantEntity
import com.kostavukicevic.plants.engine.WindowFacing
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.SensorEventBuilder
import org.robolectric.shadows.ShadowSensor
import kotlin.math.cos
import kotlin.math.sin

/** Light belongs to the plant (D87): measuring and choosing it in the wizard. */
@RunWith(RobolectricTestRunner::class)
class WizardLightTest : WizardTestSupport() {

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
        compose.onNodeWithText("How much light does the plant get?").assertExists()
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
    /** D141: the window's direction is asked with the light, Not sure to start, and saved with the plant. */
    @Test
    fun theWindowStartsNotSureAndSouthIsSavedAndShownAgain() {
        val id = litPlant(litRoom, "HIGH")
        editToExposure(id)
        compose.onNodeWithText(s(R.string.window_facing)).performScrollTo().assertExists()
        compose.onNode(hasText(s(R.string.window_not_sure)) and isSelected()).assertExists()
        tap(R.string.window_south)
        saveAndWait()
        assertEquals("SOUTH", plants().single().windowFacing)
    }

    @Test
    fun aSavedWindowIsShownWhenEditingAndNotSureClearsIt() {
        val id = litPlant(litRoom, "HIGH")
        runBlocking { g.garden.savePlant(g.garden.plant(id)!!.copy(windowFacing = "SOUTH")) }
        editToExposure(id)
        compose.onNode(hasText(s(R.string.window_south)) and isSelected()).performScrollTo().assertExists()
        tap(R.string.window_not_sure)
        saveAndWait()
        assertNull(plants().single().windowFacing)
    }

    @Test
    fun withoutARotationSensorThereIsNoCompass() {
        val id = litPlant(litRoom, "HIGH")
        editToExposure(id)
        compose.onNodeWithText(s(R.string.window_facing)).performScrollTo().assertExists()
        compose.onNodeWithText(s(R.string.compass_use)).assertDoesNotExist()
    }

    /**
     * Holds the phone with its back (upright) or its top (flat) towards [headingDeg] clockwise from north, taps
     * "Use compass" and saves.
     */
    private fun compassAt(headingDeg: Double, upright: Boolean, expected: Int): String? {
        val sensor = ShadowSensor.newInstance(Sensor.TYPE_ROTATION_VECTOR)
        val manager = shadowOf(compose.activity.getSystemService(SensorManager::class.java))
        manager.addSensor(sensor)
        val id = litPlant(litRoom, "HIGH")
        editToExposure(id)
        val use = compose.onNodeWithText(s(R.string.compass_use)).performScrollTo()
        compose.mainClock.autoAdvance = false
        use.performClick()
        compose.mainClock.advanceTimeBy(300)
        // A turn by -heading about the screen's normal points the phone's top at heading, clockwise from north.
        // Flat with the top north, tilted top-up by 90 degrees about the phone's x axis when upright (the back then faces
        // north), then turned by -heading about the vertical: the quaternion product yaw x tilt.
        val half = Math.toRadians(-headingDeg) / 2
        val tilt = if (upright) Math.PI / 4 else 0.0
        val (sz, cz, s, c) = listOf(sin(half), cos(half), sin(tilt), cos(tilt))
        val vector = floatArrayOf((cz * s).toFloat(), (sz * s).toFloat(), (c * sz).toFloat(), (cz * c).toFloat())
        val reading = SensorEventBuilder.newBuilder().setSensor(sensor).setValues(vector).build()
        compose.runOnUiThread { manager.sendSensorEventToListeners(reading) }
        compose.mainClock.advanceTimeBy(1_500)
        compose.mainClock.autoAdvance = true
        compose.onNode(hasText(s(expected)) and isSelected()).assertExists()
        compose.onNodeWithText(s(R.string.compass_result, s(expected))).assertExists()
        saveAndWait()
        return plants().single().windowFacing
    }

    @Test
    fun theCompassUprightWithItsBackAt170PicksSouth() = assertEquals("SOUTH", compassAt(170.0, upright = true, R.string.window_south))

    /** East and West are mirror images, so a heading of 80 also checks the compass is not turned the wrong way. */
    @Test
    fun theCompassUprightWithItsBackAt80PicksEast() = assertEquals("EAST", compassAt(80.0, upright = true, R.string.window_east))

    /** Held flat, the remapped heading is meaningless, so the top's heading is used. */
    @Test
    fun theCompassFlatWithItsTopAt170PicksSouth() = assertEquals("SOUTH", compassAt(170.0, upright = false, R.string.window_south))

    /** D141: a light check counts as the light set that day, even when it suggests the class already chosen. */
    @Test
    fun aLightCheckSetsTheLightOnThatDay() {
        val sensor = addLightSensor()
        val id = litPlant(litRoom, "HIGH")
        runBlocking { g.garden.savePlant(g.garden.plant(id)!!.copy(lightSetOn = "2020-01-01")) }
        assertEquals("2020-01-01", plants().single().lightSetOn)
        editToExposure(id)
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
        assertEquals(g.garden.today().toString(), plants().single().lightSetOn)
    }

    @Test
    fun aHeadingGoesToTheNearestOfTheFour() {
        assertEquals(WindowFacing.SOUTH, facingOf(170.0))
        assertEquals(WindowFacing.NORTH, facingOf(-30.0))
        assertEquals(WindowFacing.NORTH, facingOf(359.0))
        assertEquals(WindowFacing.WEST, facingOf(250.0))
        // Exactly between two: the next one clockwise.
        assertEquals(WindowFacing.EAST, facingOf(45.0))
        assertEquals(WindowFacing.NORTH, facingOf(315.0))
    }
}
