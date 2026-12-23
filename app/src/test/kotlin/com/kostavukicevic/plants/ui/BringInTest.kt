// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.ui

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.isSelected
import androidx.compose.runtime.mutableStateOf
import com.kostavukicevic.plants.data.Warmth
import com.kostavukicevic.plants.engine.LightClass
import com.kostavukicevic.plants.engine.Place
import com.kostavukicevic.plants.engine.WindowFacing
import org.junit.Assert.assertTrue
import com.kostavukicevic.plants.App
import com.kostavukicevic.plants.Graph
import com.kostavukicevic.plants.R
import com.kostavukicevic.plants.Screen
import com.kostavukicevic.plants.Texts
import com.kostavukicevic.plants.data.AlertEvent
import com.kostavukicevic.plants.data.EventEntity
import com.kostavukicevic.plants.data.EventNight
import com.kostavukicevic.plants.engine.AlertType
import kotlinx.datetime.LocalDate
import com.kostavukicevic.plants.data.PlaceEntity
import com.kostavukicevic.plants.data.PlantEntity
import com.kostavukicevic.plants.data.WeatherDayEntity
import com.kostavukicevic.plants.ui.theme.OvergrownTheme
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.plus
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.util.TimeZone
import kotlin.coroutines.Continuation
import kotlin.time.Duration.Companion.days
import kotlin.time.Instant

/** Bringing an outdoor plant in for the cold through the spot chooser (D115), and taking it back out from Today. */
@RunWith(RobolectricTestRunner::class)
class BringInTest {

    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(RegisterHostActivity()).around(compose)

    private fun s(id: Int, vararg args: Any) = compose.activity.getString(id, *args)

    private fun waitFor(text: String, description: Boolean = false) =
        compose.waitUntil(10_000) { compose.onAllNodes(if (description) hasContentDescription(text) else hasText(text)).fetchSemanticsNodes().isNotEmpty() }

    // The title shows once the plant is known; the spots only once the places are too, so wait for both.
    private fun waitForChooser(name: String) {
        waitFor(s(R.string.bring_in_where_named, name))
        waitFor(s(R.string.spot_new))
    }

    private var zone: TimeZone? = null

    // The take-out morning is in the device's zone; pin it to the garden's.
    @Before
    fun pinZone() {
        zone = TimeZone.getDefault()
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
    }

    @After
    fun restoreZone() = TimeZone.setDefault(zone)

    private var at: Instant = PLANT_TEST_NOW

    /**
     * Boris, a potted conifer in a 0.5 L pot on the balcony, with two root-freeze nights (-4 °C) ending on 25 and 26
     * November and mild ones around them, and the indoor places [indoor].
     */
    private fun boris(vararg indoor: String, juniper: Boolean = false): Triple<Graph, Long, AlertEvent> {
        val (g, db) = fixedClockGraph({ at })
        compose.activity.getSharedPreferences("onboarding", android.content.Context.MODE_PRIVATE).edit().clear().commit()
        val placeId = runBlocking { g.garden.savePlace(BALCONY.copy(id = 0)) }
        for (name in indoor) runBlocking { g.garden.savePlace(PlaceEntity(name = name, outdoor = false, latitude = 44.8, longitude = 20.5)) }
        val today = g.garden.today()
        val fetched = PLANT_TEST_NOW.toEpochMilliseconds()
        val days = listOf(5.0, -4.0, -4.0, 5.0, 5.0, 5.0, 5.0).mapIndexed { n, t ->
            WeatherDayEntity(placeId, today.plus(DatePeriod(days = n)).toString(), t, t + 6, 0.0, provider = "OPEN_METEO", fetchedAtEpochMs = fetched)
        }
        runBlocking { db.dao().upsertWeather(days) }
        val id = runBlocking {
            g.garden.savePlant(PlantEntity(name = "Boris", placeId = placeId, archetypeId = "hardy-potted-conifer", canopyWidthCm = 20.0, potVolumeL = 0.5, acquiredOn = "2026-01-01"))
        }
        if (juniper) runBlocking {
            g.garden.savePlant(PlantEntity(name = "Juniper", placeId = placeId, archetypeId = "hardy-potted-conifer", canopyWidthCm = 20.0, potVolumeL = 0.5, acquiredOn = "2026-01-01"))
        }
        return Triple(g, id, runBlocking { g.garden.alertEvents() }.single())
    }

    private fun place(g: Graph, name: String) = runBlocking { g.garden.places.first() }.single { it.name == name }

    private fun backOnToday() = compose.waitUntil(10_000) { compose.onAllNodes(hasText(s(R.string.today_title)) and isHeading()).fetchSemanticsNodes().isNotEmpty() }

    @Test
    fun broughtInOnTheTodayCardAsksWhereEvenWithOneIndoorPlace() {
        val (g, id, _) = boris("Hall")
        compose.setContent { OvergrownTheme { App(null) } }
        waitFor(s(R.string.bring_in_title, "Boris", BALCONY.name))
        compose.onNodeWithText(s(R.string.notif_action_brought_in)).performScrollTo().performClick()
        waitForChooser("Boris")
        // The tap only asks: nothing is stored until a spot is picked.
        assertNull(runBlocking { g.garden.status(id) }!!.inside)
        compose.onNodeWithText("Hall").assertExists()
    }

    @Test
    fun pickingASavedSpotAsksTheLightThenPutsThePlantInsideThereAndGoesBack() {
        val (g, id, _) = boris("Hall", "Kitchen")
        compose.setContent { OvergrownTheme { App(null, openAlert = Screen.BringIn(listOf(id))) } }
        waitForChooser("Boris")
        // Each saved spot with its warmth in words, and no light: light is the plant's (D136).
        compose.onAllNodesWithText(s(R.string.warmth_warm)).assertCountEquals(2)
        compose.onAllNodesWithText(s(R.string.wizard_light_medium)).assertCountEquals(0)
        compose.onAllNodesWithText(s(R.string.spot_change)).assertCountEquals(2)
        compose.onNodeWithText("Kitchen").performScrollTo().performClick()
        // The tap asks the light there, Medium with nothing stored, and stores nothing yet.
        compose.onNode(hasText(s(R.string.wizard_light_medium)) and isSelected()).assertExists()
        assertNull(runBlocking { g.garden.status(id) }!!.inside)
        compose.onNodeWithText(s(R.string.spot_put_here)).performScrollTo().performClick()
        compose.waitUntilRead { g.garden.status(id)?.inside?.name == "Kitchen" && g.garden.plant(id)?.lightClass != null }
        assertEquals(listOf("BROUGHT_IN"), moves(g, id))
        assertEquals(LightClass.MEDIUM.name, runBlocking { g.garden.plant(id) }!!.lightClass)
        backOnToday()
    }

    @Test
    fun theLightPickedIsThePlantsOwnAndStartsFromTheSpotsStoredLight() {
        val (g, id, _) = boris("Hall")
        runBlocking { g.garden.savePlace(place(g, "Hall").copy(lightClass = LightClass.LOW.name)) }
        compose.setContent { OvergrownTheme { App(null, openAlert = Screen.BringIn(listOf(id))) } }
        waitForChooser("Boris")
        compose.onNodeWithText("Hall").performClick()
        // Asked as the plant's light, not the spot's.
        compose.onNodeWithText(s(R.string.bring_in_light, "Boris")).assertExists()
        compose.onNodeWithText(s(R.string.wizard_light)).assertDoesNotExist()
        compose.onNode(hasText(s(R.string.wizard_light_low)) and isSelected()).assertExists()
        compose.onNodeWithText(s(R.string.wizard_light_high)).performScrollTo().performClick()
        compose.onNodeWithText(s(R.string.spot_put_here)).performScrollTo().performClick()
        compose.waitUntilRead { g.garden.status(id)?.inside?.name == "Hall" && g.garden.plant(id)?.lightClass != null }
        assertEquals(LightClass.HIGH.name, runBlocking { g.garden.plant(id) }!!.lightClass)
        assertEquals(LightClass.HIGH, (runBlocking { g.garden.status(id) }!!.engine.place as Place.Indoor).lightClass)
        // The spot's own light is left as it was.
        assertEquals(LightClass.LOW.name, place(g, "Hall").lightClass)
    }

    /** D141: the window is asked with the light, Not sure to start; bringing it in counts as the light set that day. */
    @Test
    fun theWindowIsAskedWithTheLightAndTheLightCountsAsSetThatDay() {
        val (g, id, _) = boris("Hall")
        val added = runBlocking { g.garden.plant(id) }!!.lightSetOn
        at = PLANT_TEST_NOW.plus(2.days)
        compose.setContent { OvergrownTheme { App(null, openAlert = Screen.BringIn(listOf(id))) } }
        waitForChooser("Boris")
        compose.onNodeWithText("Hall").performClick()
        compose.onNode(hasText(s(R.string.window_not_sure)) and isSelected()).performScrollTo().assertExists()
        compose.onNodeWithText(s(R.string.window_south)).performScrollTo().performClick()
        compose.onNodeWithText(s(R.string.spot_put_here)).performScrollTo().performClick()
        compose.waitUntilRead { g.garden.status(id)?.inside?.name == "Hall" && g.garden.plant(id)?.lightClass != null }
        val plant = runBlocking { g.garden.plant(id) }!!
        assertEquals("SOUTH", plant.windowFacing)
        assertEquals(g.garden.today().toString(), plant.lightSetOn)
        assertTrue(plant.lightSetOn != added)
        val place = runBlocking { g.garden.status(id) }!!.engine.place as Place.Indoor
        assertEquals(WindowFacing.SOUTH, place.windowFacing)
    }

    /** D173: a width stored between this screen's read of the plant and its save stays. */
    @Test
    fun aWidthStoredWhileThePlantIsPutInsideIsKept() {
        val (g, id, _) = boris("Hall")
        // The screen's save, one coroutine: what else reads the database meanwhile is not looked at.
        var save: Job? = null
        var moved = false
        var statusRead = false
        var grown = false
        interceptDao(g) { method, args, real ->
            val job = (args.lastOrNull() as? Continuation<*>)?.context?.get(Job)
            // The move's insert runs under its transaction's own job, so the save is known by its replay before that.
            if (method.name == "insertEvent") moved = true
            if (method.name == "climatology" && !moved) save = job
            if (method.name == "plant" && statusRead && job == save && !grown) {
                // The first read of the plant after the move's own look at the alerts, which ends with the climatology.
                // The width is stored before the screen gets what it read, which has a name to know it by.
                grown = true
                runBlocking {
                    real.plant(id)!!.copy(name = "Read before the width")
                        .also { real.insertSized(EventEntity(plantId = id, date = g.garden.today().toString(), type = "SIZED", widthCm = 30.0)) }
                }
            } else {
                if (method.name == "climatology" && moved && job == save) statusRead = true
                callReal(method, args, real)
            }
        }
        // Without the rest of the app: Today, which the tap goes back to, reads the plants during the save.
        compose.setContent { OvergrownTheme { BringInScreen(listOf(id), onBack = {}, onChange = {}) } }
        waitForChooser("Boris")
        compose.onNodeWithText("Hall").performClick()
        compose.onNodeWithText(s(R.string.spot_put_here)).performScrollTo().performClick()
        // Past the interception, so that these reads are not taken for the screen's.
        compose.waitUntilRead { g.dao.plant(id)?.lightClass != null }
        val plant = runBlocking { g.dao.plant(id) }!!
        assertEquals(LightClass.MEDIUM.name, plant.lightClass)
        assertEquals(30.0, plant.canopyWidthCm, 0.0)
        assertEquals(listOf(30.0), runBlocking { g.dao.events(id) }.filter { it.type == "SIZED" }.map { it.widthCm })
        // The width landed between the screen's read and its save: what is stored was made from that read.
        assertEquals("Read before the width", plant.name)
    }

    @Test
    fun broughtInAgainItsOwnLightFromTheFirstTimeIsPreselected() {
        val (g, id, _) = boris("Hall")
        runBlocking {
            g.garden.savePlace(place(g, "Hall").copy(lightClass = LightClass.LOW.name))
            g.garden.savePlant(g.garden.plant(id)!!.copy(lightClass = LightClass.HIGH.name))
        }
        compose.setContent { OvergrownTheme { App(null, openAlert = Screen.BringIn(listOf(id))) } }
        waitForChooser("Boris")
        compose.onNodeWithText("Hall").performClick()
        compose.onNode(hasText(s(R.string.wizard_light_high)) and isSelected()).assertExists()
        // "Another spot" goes back to the list.
        compose.onNodeWithText(s(R.string.spot_other)).performScrollTo().performClick()
        compose.onNodeWithText(s(R.string.spot_new)).assertExists()
    }

    @Test
    fun aNewSpotIsAskedByTapsAndHoldsThePlant() {
        val (g, id, _) = boris()
        compose.setContent { OvergrownTheme { App(null, openAlert = Screen.BringIn(listOf(id))) } }
        waitForChooser("Boris")
        // With no indoor spot, only "New spot".
        compose.onAllNodesWithText(s(R.string.spot_change)).assertCountEquals(0)
        compose.onNodeWithText(s(R.string.spot_new)).performClick()
        // The light is asked of the plant by name, as the saved-spot step does.
        compose.onNodeWithText(s(R.string.bring_in_light, "Boris")).performScrollTo().assertExists()
        compose.onNodeWithText(s(R.string.warmth_cold_room)).performScrollTo().performClick()
        compose.onNodeWithText(s(R.string.wizard_light_low)).performScrollTo().performClick()
        compose.onNodeWithText(s(R.string.spot_put_here)).performScrollTo().performClick()
        compose.waitUntilRead { g.garden.status(id)?.inside != null && g.garden.plant(id)?.lightClass != null }
        val spot = runBlocking { g.garden.status(id) }!!.inside!!
        assertEquals(s(R.string.new_spot_name), spot.name)
        assertEquals(false, spot.outdoor)
        assertEquals(Warmth.COLD_ROOM.name, spot.warmth)
        // The light is the plant's, not the spot's.
        assertNull(spot.lightClass)
        assertEquals(LightClass.LOW.name, runBlocking { g.garden.plant(id) }!!.lightClass)
        assertEquals(listOf("BROUGHT_IN"), moves(g, id))
        backOnToday()
    }

    @Test
    fun aNewSpotSavesWithWarmAndMediumWithoutPickingAnything() {
        val (g, id, _) = boris()
        compose.setContent { OvergrownTheme { App(null, openAlert = Screen.BringIn(listOf(id))) } }
        waitForChooser("Boris")
        compose.onNodeWithText(s(R.string.spot_new)).performClick()
        compose.onNodeWithText(s(R.string.spot_put_here)).performScrollTo().performClick()
        compose.waitUntilRead { g.garden.status(id)?.inside != null && g.garden.plant(id)?.lightClass != null }
        val spot = runBlocking { g.garden.status(id) }!!.inside!!
        assertEquals(Warmth.WARM.name, spot.warmth)
        assertEquals(LightClass.MEDIUM.name, runBlocking { g.garden.plant(id) }!!.lightClass)
    }

    private fun spotNames(g: Graph) = runBlocking { g.garden.places.first() }.map { it.name }.toSet()

    /** The chooser alone, so that only its own move reloads the app once [refuse] has made the tap's move impossible. */
    private fun tapAfter(g: Graph, id: Long, spot: String, refuse: suspend () -> Unit) {
        compose.setContent { OvergrownTheme { BringInScreen(listOf(id), onBack = {}, onChange = {}) } }
        waitForChooser("Boris")
        compose.onNodeWithText(spot).performClick()
        runBlocking { refuse() }
        val before = g.changes.value
        compose.onNodeWithText(s(R.string.spot_put_here)).performScrollTo().performClick()
        compose.waitUntil(10_000) { g.changes.value > before }
    }

    @Test
    fun aNewSpotGoesAgainWhenThePlantWasBroughtInElsewhereMeanwhile() {
        val (g, id, _) = boris("Hall")
        val spots = spotNames(g)
        tapAfter(g, id, s(R.string.spot_new)) { g.scheduler.broughtIn(id, place(g, "Hall").id) }
        assertEquals(spots, spotNames(g))
        assertEquals(listOf("BROUGHT_IN"), moves(g, id))
    }

    @Test
    fun aNewSpotGoesAgainWhenThePlantWasDeletedMeanwhile() {
        val (g, id, _) = boris()
        val spots = spotNames(g)
        tapAfter(g, id, s(R.string.spot_new)) { g.garden.deletePlant(id) }
        assertEquals(spots, spotNames(g))
    }

    @Test
    fun aRefusedMoveIntoASavedSpotLeavesThatSpot() {
        val (g, id, _) = boris("Hall")
        val spots = spotNames(g)
        tapAfter(g, id, "Hall") { g.garden.deletePlant(id) }
        assertEquals(spots, spotNames(g))
    }

    @Test
    fun aNewSpotThatAnotherPlantWentIntoMeanwhileStays() {
        val (g, id, _) = boris("Hall", juniper = true)
        val juniper = runBlocking { g.garden.statuses() }.single { it.plant.name == "Juniper" }.plant.id
        val spot = s(R.string.new_spot_name)
        var made = false
        var taken = false
        interceptDao(g) { method, args, real ->
            if (made && !taken && method.name == "plant") {
                // The move's first read, after the new spot is stored: Boris is in the hall by then, Juniper in the new spot.
                taken = true
                runBlocking {
                    val at = real.allPlaces().associate { it.name to it.id }
                    val day = g.garden.today().toString()
                    real.insertEvent(EventEntity(plantId = id, date = day, type = "BROUGHT_IN", placeId = at.getValue("Hall")))
                    real.insertEvent(EventEntity(plantId = juniper, date = day, type = "BROUGHT_IN", placeId = at.getValue(spot)))
                }
            }
            if (method.name == "upsertPlace") made = true
            callReal(method, args, real)
        }
        tapAfter(g, id, s(R.string.spot_new)) {}
        // Refused, and the spot is Juniper's now.
        assertEquals("Hall", runBlocking { g.garden.status(id) }!!.inside?.name)
        assertEquals(spot, runBlocking { g.garden.status(juniper) }!!.inside?.name)
    }

    @Test
    fun aNewSpotThatTheNextPlantThenPicksStays() {
        val (g, id, e) = boris(juniper = true)
        val juniper = e.plants.single { it.name == "Juniper" }.id
        compose.setContent { OvergrownTheme { App(null, openAlert = Screen.BringIn(e.plants.map { it.id })) } }
        waitForChooser("Boris")
        compose.onNodeWithText(s(R.string.spot_new)).performClick()
        compose.onNodeWithText(s(R.string.spot_put_here)).performScrollTo().performClick()
        waitForChooser("Juniper")
        val spot = s(R.string.new_spot_name)
        // The title changes at the tap, while the new spot may still be being saved.
        waitFor(spot)
        compose.onNodeWithText(spot).performClick()
        compose.onNodeWithText(s(R.string.spot_put_here)).performScrollTo().performClick()
        compose.waitUntilRead { g.garden.status(juniper)?.inside?.name == spot }
        assertEquals(spot, runBlocking { g.garden.status(id) }!!.inside?.name)
    }

    @Test
    fun changeOpensThatSpotsEditor() {
        val (g, id, _) = boris("Hall", "Kitchen")
        runBlocking { g.garden.savePlace(place(g, "Kitchen").copy(warmth = Warmth.COOL_SPOT.name, lightClass = LightClass.HIGH.name)) }
        compose.setContent { OvergrownTheme { App(null, openAlert = Screen.BringIn(listOf(id))) } }
        waitFor(s(R.string.warmth_cool_spot))
        // The spots in stored order: the hall's Change first, the kitchen's second.
        compose.onAllNodesWithText(s(R.string.spot_change))[1].performScrollTo().performClick()
        waitFor(s(R.string.edit_place_title))
        // The editor's title shows before the spot is read into it.
        waitFor("Kitchen")
        compose.onNodeWithText("Kitchen").assertExists()
        compose.onAllNodesWithText("Hall").assertCountEquals(0)
        compose.onNode(hasText(s(R.string.warmth_cool_spot)) and isSelected()).assertExists()
    }

    @Test
    fun severalPlantsAreAskedOneAfterTheOther() {
        val (g, id, e) = boris("Hall", "Kitchen", juniper = true)
        assertEquals(2, e.plants.size)
        val juniper = e.plants.single { it.name == "Juniper" }.id
        compose.setContent { OvergrownTheme { App(null, openAlert = Screen.BringIn(e.plants.map { it.id })) } }
        waitForChooser("Boris")
        compose.onNodeWithText("Hall").performClick()
        compose.onNodeWithText(s(R.string.spot_put_here)).performScrollTo().performClick()
        waitForChooser("Juniper")
        compose.onNodeWithText("Kitchen").performClick()
        compose.onNodeWithText(s(R.string.spot_put_here)).performScrollTo().performClick()
        compose.waitUntilRead { g.garden.status(juniper)?.inside?.name == "Kitchen" }
        assertEquals("Hall", runBlocking { g.garden.status(id) }!!.inside?.name)
        backOnToday()
    }

    @Test
    fun aPlantAlreadyInsideIsNotAskedForAgain() {
        val (g, id, _) = boris("Hall")
        runBlocking { g.scheduler.broughtIn(id, place(g, "Hall").id) }
        compose.setContent { OvergrownTheme { App(null, openAlert = Screen.BringIn(listOf(id))) } }
        backOnToday()
        assertEquals(listOf("BROUGHT_IN"), moves(g, id))
    }

    @Test
    fun theReasonGivesTheLowInWholeDegreesAndNeverMinusZero() {
        val e = sample(AlertType.ROOT_FREEZE_CAUTION, 1)
        val night = LocalDate(2026, 11, 25)
        fun reason(low: Double) = bringInReason(compose.activity, BringIn(e.plants.single(), BALCONY, e, EventNight(night, low, e.severity)), night)
        fun expected(degrees: String) = s(R.string.bring_in_reason, degrees, Texts.night(compose.activity, night))
        assertEquals(expected("\u22125 °C"), reason(-5.2))
        assertEquals(expected("\u22126 °C"), reason(-5.6))
        assertEquals(expected("0 °C"), reason(-0.4))
        assertEquals(expected("2 °C"), reason(1.6))
    }

    @Test
    fun theCardGivesTheColdestNightAndExplainsOnceOnTheFirstCardOnly() {
        val (g, _, _) = boris("Hall", juniper = true)
        var shown by mutableStateOf(true)
        compose.setContent { OvergrownTheme { if (shown) HomeScreen(onPlant = {}, onAdd = {}, onPlaces = {}, onSettings = {}) } }
        waitFor(s(R.string.bring_in_title, "Juniper", BALCONY.name))
        // The first of the two -4 °C nights, tomorrow.
        val coldest = g.garden.today().plus(DatePeriod(days = 1))
        val reason = s(R.string.bring_in_reason, "\u22124 °C", Texts.night(compose.activity, coldest))
        compose.onAllNodesWithText(reason).assertCountEquals(2)
        // Two cards, one explainer, on the first.
        compose.onAllNodesWithText(s(R.string.bring_in_explainer)).assertCountEquals(1)
        val first = compose.onNodeWithText(s(R.string.bring_in_explainer)).fetchSemanticsNode().positionInRoot.y
        val second = compose.onNodeWithText(s(R.string.bring_in_title, "Juniper", BALCONY.name)).fetchSemanticsNode().positionInRoot.y
        assertTrue(first < second)
        // The screen made again, as after leaving it or a restart: the line is not shown again.
        shown = false
        compose.waitForIdle()
        shown = true
        waitFor(s(R.string.bring_in_title, "Boris", BALCONY.name))
        compose.onAllNodesWithText(s(R.string.bring_in_explainer)).assertCountEquals(0)
        assertTrue(Onboarding.bringInExplained(compose.activity))
    }

    @Test
    fun afterTheLastColdNightTodayOffersToTakeThePlantBackOut() {
        val (g, id, _) = boris("Hall")
        val hall = runBlocking { g.garden.places.first() }.single { !it.outdoor }.id
        runBlocking { g.scheduler.broughtIn(id, hall) }
        // Two days after the last cold night, at noon.
        at = Instant.parse("2026-11-28T12:00:00Z")
        compose.setContent { OvergrownTheme { App(null) } }
        val title = s(R.string.take_out_title, "Boris", BALCONY.name)
        waitFor(title)
        // The prompt comes first, above the plant's own card, which has "Taken out" too (D109).
        compose.onAllNodesWithText(s(R.string.inside_taken_out)).assertCountEquals(2)[0].performScrollTo().performClick()
        compose.waitUntilRead { g.garden.status(id)?.inside == null }
        assertEquals(listOf("BROUGHT_IN", "TAKEN_OUT"), moves(g, id))
        compose.waitUntil(10_000) { compose.onAllNodes(hasText(title)).fetchSemanticsNodes().isEmpty() }
    }

    @Test
    fun whileAColdNightIsAheadTodayOffersNoTakeOut() {
        val (g, id, _) = boris("Hall")
        val hall = runBlocking { g.garden.places.first() }.single { !it.outdoor }.id
        runBlocking { g.scheduler.broughtIn(id, hall) }
        // The evening of 25 November: the night ending on the 26th is still ahead.
        at = Instant.parse("2026-11-25T18:00:00Z")
        compose.setContent { OvergrownTheme { App(null) } }
        compose.waitUntil(10_000) { compose.onAllNodes(hasText(s(R.string.today_title)) and isHeading()).fetchSemanticsNodes().isNotEmpty() }
        compose.waitUntil(10_000) { compose.onAllNodes(hasText("Boris", substring = true)).fetchSemanticsNodes().isNotEmpty() }
        compose.onAllNodes(hasText(s(R.string.take_out_title, "Boris", BALCONY.name))).fetchSemanticsNodes().let { assertEquals(0, it.size) }
    }
}

/** [id]'s moves in and out, oldest first. */
internal fun moves(g: Graph, id: Long): List<String> =
    runBlocking { g.garden.events(id).first() }.filter { it.type == "BROUGHT_IN" || it.type == "TAKEN_OUT" }.sortedBy { it.id }.map { it.type }
