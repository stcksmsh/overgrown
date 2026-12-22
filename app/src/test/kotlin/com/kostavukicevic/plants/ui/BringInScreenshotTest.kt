// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.ui

import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import com.dropbox.differ.SimpleImageComparator
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.captureRoboImage
import com.kostavukicevic.plants.Graph
import com.kostavukicevic.plants.R
import com.kostavukicevic.plants.data.ColdStay
import com.kostavukicevic.plants.data.PlaceEntity
import com.kostavukicevic.plants.data.PlantEntity
import com.kostavukicevic.plants.data.Warmth
import com.kostavukicevic.plants.engine.AlertType
import com.kostavukicevic.plants.engine.LightClass
import com.kostavukicevic.plants.ui.theme.Overgrown
import com.kostavukicevic.plants.ui.theme.OvergrownTheme
import com.kostavukicevic.plants.ui.theme.Spacing
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.time.Duration.Companion.days
import kotlin.time.Instant

/**
 * The bring-in flow (D115): the cold event's Details page, the card on Today first time and later, the spot chooser
 * with two saved spots, the light asked for a picked one (D136) and a new one, and the take-out card (D110). Light
 * and dark at 1.0x, and light at 2.0x font scale. Any changed pixel fails.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w400dp-h2400dp-xhdpi")
class BringInScreenshotTest(private val dark: Boolean, private val fontScale: Float) {

    private val suffix = "${if (dark) "dark" else "light"}_${fontScale}x"

    private val exact = RoborazziOptions(
        compareOptions = RoborazziOptions.CompareOptions(changeThreshold = 0f, imageComparator = SimpleImageComparator(maxDistance = 0f)),
    )

    private val hall = PlaceEntity(id = 2, name = "Hall", outdoor = false, latitude = 44.8, longitude = 20.5, warmth = Warmth.COOL_SPOT.name, lightClass = LightClass.HIGH.name)
    private val kitchen = PlaceEntity(id = 3, name = "Kitchen", outdoor = false, latitude = 44.8, longitude = 20.5)

    /** Boris's week of root freeze caution, from the "What to do" page's own captures; its coldest night is -5.2 °C. */
    private val caution = sample(AlertType.ROOT_FREEZE_CAUTION, 7)
    private val mins = doubleArrayOf(-3.0, -3.4, -4.1, -4.6, -5.2, -4.4, -3.6)
    private val nights = nightsOf(AlertType.ROOT_FREEZE_CAUTION, *mins.toTypedArray())
    private val boris = BringIn(caution.plants.single(), BALCONY, caution, nights.minBy { it.value!! })

    private fun capture(name: String, padded: Boolean = true, content: @Composable () -> Unit) =
        captureRoboImage("src/test/snapshots/${name}_$suffix.png", roborazziOptions = exact) {
            FontScaled(fontScale) {
                OvergrownTheme(dark = dark) {
                    Box(Modifier.width(400.dp).background(Overgrown.colors.ground).let { if (padded) it.padding(Spacing.screen) else it }) { content() }
                }
            }
        }

    @Test
    fun detailsPage() = capture("alert_help_bring_in", padded = false) {
        AlertHelpContent(caution, nights, TODAY, onBack = {}, onBringIn = {}, onDone = {})
    }

    @Test
    fun cardTheFirstTime() = capture("today_bring_in_card_first") { BringInCard(boris, TODAY, explain = true, onBroughtIn = {}, onDetails = {}) }

    @Test
    fun cardLater() = capture("today_bring_in_card") { BringInCard(boris, TODAY, explain = false, onBroughtIn = {}, onDetails = {}) }

    @Test
    fun chooserWithTwoSavedSpots() = capture("bring_in_chooser") {
        Column(verticalArrangement = Arrangement.spacedBy(Spacing.grid * 2)) {
            BringInChooser("Boris", listOf(hall, kitchen), "Indoors", ownLight = null, onSpot = { _, _, _ -> }, onChange = {}, onNewSpot = { _, _, _, _ -> })
        }
    }

    /** A saved spot just picked: the plant's light there, starting from the light the hall stored. */
    @Test
    fun lightStep() = capture("bring_in_light_step") {
        Column(verticalArrangement = Arrangement.spacedBy(Spacing.grid * 2)) {
            BringInChooser("Boris", listOf(hall, kitchen), "Indoors", ownLight = null, onSpot = { _, _, _ -> }, onChange = {}, onNewSpot = { _, _, _, _ -> }, startSpot = hall.id)
        }
    }

    @Test
    fun newSpot() = capture("bring_in_new_spot") {
        Column(verticalArrangement = Arrangement.spacedBy(Spacing.grid * 2)) {
            BringInChooser("Boris", emptyList(), "Indoors", ownLight = null, onSpot = { _, _, _ -> }, onChange = {}, onNewSpot = { _, _, _, _ -> }, startAdding = true)
        }
    }

    /** The window's direction, asked with the light in the wizard and here, Not sure to start (D141). */
    @Test
    fun windowFacing() = capture("window_facing") {
        Column(verticalArrangement = Arrangement.spacedBy(Spacing.grid * 2)) { WindowFacingChoice(null) {} }
    }

    @Test
    fun takeOutCard() = capture("today_take_out_card") {
        TakeOutCard(ColdStay(boris.plant, BALCONY, hall, 1, Instant.parse("2026-12-01T08:00:00Z"))) {}
    }

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "dark={0} scale={1}")
        fun params() = listOf(arrayOf<Any>(false, 1.0f), arrayOf<Any>(true, 1.0f), arrayOf<Any>(false, 2.0f))
    }
}

/** What a tap on "where did it go" stores: the move, and the plant's light only with a stored move. */
@RunWith(RobolectricTestRunner::class)
class BringInStoreTest {

    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(RegisterHostActivity()).around(compose)

    private fun s(id: Int, vararg args: Any) = compose.activity.getString(id, *args)

    private var now = PLANT_TEST_NOW
    private val g: Graph by lazy { fixedClockGraph({ now }).first }
    private var boris = 0L
    private var hall = 0L

    /** Boris, on the balcony with medium light from the south set two days ago, and the hall picked for him with [light]. */
    private fun pickHall(light: LightClass) {
        runBlocking {
            val balcony = g.garden.savePlace(BALCONY.copy(id = 0))
            hall = g.garden.savePlace(PlaceEntity(name = "Hall", outdoor = false, latitude = 44.8, longitude = 20.5))
            boris = g.garden.savePlant(
                PlantEntity(
                    name = "Boris", placeId = balcony, archetypeId = "hardy-potted-conifer", canopyWidthCm = 20.0, potVolumeL = 0.5, acquiredOn = "2026-01-01",
                    lightClass = LightClass.MEDIUM.name, windowFacing = "SOUTH",
                ),
            )
        }
        now += 2.days
        compose.setContent { OvergrownTheme { BringInScreen(listOf(boris), onBack = {}, onChange = {}) } }
        compose.waitUntil(10_000) { compose.onAllNodes(hasText("Hall")).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Hall").performClick()
        compose.onNodeWithText(s(lightLabel(light))).performScrollTo().performClick()
        compose.onNodeWithText(s(R.string.window_not_sure)).performScrollTo().performClick()
    }

    /** Taps "Put it here" and waits for the refresh that ends it, stored or refused. */
    private fun putHere() {
        val before = g.changes.value
        compose.onNodeWithText(s(R.string.spot_put_here)).performScrollTo().performClick()
        compose.waitUntil(10_000) { g.changes.value > before }
    }

    private fun plant() = runBlocking { g.garden.plant(boris) }

    @Test
    fun aMoveRefusedBecauseThePlantIsInsideLeavesItsLight() {
        pickHall(LightClass.LOW)
        // Stored elsewhere since the screen was drawn, so the screen still asks.
        runBlocking { g.garden.broughtInside(boris, hall) }
        val before = plant()
        putHere()
        assertEquals(before, plant())
        assertEquals("2026-11-24", before!!.lightSetOn)
        assertEquals(listOf("BROUGHT_IN"), moves(g, boris))
    }

    @Test
    fun aMoveRefusedBecauseThePlantsPlaceIsNoLongerOutdoorsLeavesItsLight() {
        pickHall(LightClass.LOW)
        runBlocking { g.garden.savePlace(BALCONY.copy(id = plant()!!.placeId, outdoor = false)) }
        val before = plant()
        putHere()
        assertEquals(before, plant())
        assertEquals(emptyList<String>(), moves(g, boris))
    }

    @Test
    fun aPlantDeletedSinceTheScreenWasDrawnStoresNothing() {
        pickHall(LightClass.LOW)
        runBlocking { g.garden.deletePlant(boris) }
        putHere()
        assertNull(plant())
        assertEquals(emptyList<String>(), moves(g, boris))
    }

    @Test
    fun aStoredMoveSavesTheLightAndTheDay() {
        pickHall(LightClass.LOW)
        val before = plant()!!
        putHere()
        assertEquals(before.copy(lightClass = LightClass.LOW.name, windowFacing = null, lightSetOn = "2026-11-26"), plant())
        assertEquals("Hall", runBlocking { g.garden.status(boris) }!!.inside?.name)
    }

    /** The same light confirmed again counts as set that day (D141). */
    @Test
    fun aStoredMoveWithTheSameLightSetsTheDay() {
        pickHall(LightClass.MEDIUM)
        compose.onNodeWithText(s(R.string.window_south)).performScrollTo().performClick()
        val before = plant()!!
        putHere()
        assertEquals(before.copy(lightSetOn = "2026-11-26"), plant())
    }
}
