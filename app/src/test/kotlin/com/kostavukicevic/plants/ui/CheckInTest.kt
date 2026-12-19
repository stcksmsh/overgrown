// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.ui

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.dropbox.differ.SimpleImageComparator
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.captureRoboImage
import com.kostavukicevic.plants.Graph
import com.kostavukicevic.plants.LocalBoris
import com.kostavukicevic.plants.R
import com.kostavukicevic.plants.Texts
import com.kostavukicevic.plants.data.CareSource
import com.kostavukicevic.plants.data.PlaceEntity
import com.kostavukicevic.plants.data.PlantEntity
import com.kostavukicevic.plants.data.PlantStatus
import com.kostavukicevic.plants.engine.Action
import com.kostavukicevic.plants.engine.CareProfile
import com.kostavukicevic.plants.engine.Moisture
import com.kostavukicevic.plants.engine.PromptReason
import com.kostavukicevic.plants.engine.WaterStrategy
import com.kostavukicevic.plants.ui.theme.OvergrownTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The soil check on Today: answers that fit the plant's water strategy, what they store, and no repeated question. */
@RunWith(RobolectricTestRunner::class)
class CheckInTest {

    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(RegisterHostActivity()).around(compose)

    private val g: Graph by lazy { fixedClockGraph().first }

    private fun s(id: Int) = compose.activity.getString(id)

    /** A plant added today in a hall, acquired [daysAgo] days before, of the bundled [archetype]. */
    private fun plant(name: String, archetype: String?, daysAgo: Int): Long = runBlocking {
        val hall = g.garden.savePlace(PlaceEntity(name = "Hall", outdoor = false, latitude = 44.8, longitude = 20.5))
        val acquired = LocalDate.fromEpochDays(g.garden.today().toEpochDays() - daysAgo)
        g.garden.savePlant(PlantEntity(name = name, placeId = hall, archetypeId = archetype, canopyWidthCm = 27.0, potVolumeL = 2.0, acquiredOn = acquired.toString()))
    }

    private fun status(id: Long) = runBlocking { g.garden.status(id)!! }

    private fun checkIns(id: Long) = runBlocking { g.garden.events(id).first() }.filter { it.type == "CHECK_IN" }.sortedBy { it.id }.map { it.moisture }

    private fun asked() = compose.onAllNodes(hasText(s(R.string.today_soil_question))).fetchSemanticsNodes().isNotEmpty()

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(qualifiers = "w400dp-h1600dp-xhdpi")
    fun aFernAnsweredOkOnTodayIsNotAskedAgainThatDay() {
        // An asparagus fern's archetype, kept evenly moist; acquired a week ago, so the engine is unsure and asks.
        val fern = plant("Asparagus fern", "indoor-moisture-loving", daysAgo = 7)
        assertEquals(CareSource.ARCHETYPE, status(fern).careSource)
        assertEquals(WaterStrategy.EVENLY_MOIST, status(fern).engine.profile.waterStrategy)
        compose.setContent { OvergrownTheme { HomeScreen(onPlant = {}, onAdd = {}, onPlaces = {}, onSettings = {}) } }
        compose.waitUntil(15_000) { asked() }
        compose.onNodeWithText(s(R.string.answer_not_sticky_damp_below)).performScrollTo().performClick()
        compose.waitUntil(10_000) { checkIns(fern).size == 1 }
        assertEquals(listOf("OK"), checkIns(fern))
        compose.waitUntil(10_000) { !asked() }
        assertFalse("still asks for a soil check after the answer", status(fern).today is Action.CheckSoil)
        compose.onNodeWithText("Asparagus fern").assertExists()
        compose.onRoot().captureRoboImage("src/test/snapshots/checkin_fern_after_ok_light.png", roborazziOptions = EXACT)
    }

    @Test
    fun aDryAnswerOnTodaySaysWaterWithItsDoseNotCheckTheSoil() {
        val fern = plant("Asparagus fern", "indoor-moisture-loving", daysAgo = 7)
        compose.setContent { OvergrownTheme { HomeScreen(onPlant = {}, onAdd = {}, onPlaces = {}, onSettings = {}) } }
        compose.waitUntil(15_000) { asked() }
        compose.onNodeWithText(s(R.string.answer_dry_under_surface)).performScrollTo().performClick()
        compose.waitUntil(10_000) { checkIns(fern).size == 1 }
        compose.waitUntil(10_000) { !asked() }
        val water = status(fern).today
        assertTrue("$water", water is Action.WaterNow)
        compose.onNodeWithText(compose.activity.getString(R.string.today_water_dose, Texts.roundDose((water as Action.WaterNow).doseMl))).assertExists()
    }

    @Test
    fun theLaterOfTwoAnswersTheSameDayWinsAndNothingIsAskedAgain() {
        val fern = plant("Asparagus fern", "indoor-moisture-loving", daysAgo = 7)
        runBlocking {
            g.garden.checkIn(fern, Moisture.DRY_OR_BONE_DRY.name)
            g.garden.checkIn(fern, Moisture.TOO_WET.name)
        }
        val after = status(fern)
        assertTrue("${after.state.depletion}", after.state.depletion <= 0.3)
        assertEquals(Action.None, after.today)
    }

    /** A soil-check card for a plant whose care data gives [strategy], or none for [CareSource.GENERIC]. */
    private fun soilCard(name: String, strategy: WaterStrategy?, plant: PlantEntity? = null): PlantStatus {
        val base = if (plant != null) fixture(name, Action.CheckSoil(PromptReason.UNCERTAIN), plant = plant) else fixture(name, Action.CheckSoil(PromptReason.UNCERTAIN))
        return if (strategy == null) base else base.copy(careSource = CareSource.ARCHETYPE, engine = base.engine.copy(profile = CareProfile(strategy)))
    }

    private val expected = mapOf(
        WaterStrategy.DRY_OUT_FULLY to listOf(R.string.answer_damp_most_of_the_way to Moisture.OK, R.string.answer_damp_deep_or_pot_heavy to Moisture.DRY, R.string.answer_dry_deep_pot_light to Moisture.BONE_DRY),
        WaterStrategy.DRY_TOP_PART to listOf(R.string.answer_top_3cm_dry to Moisture.OK, R.string.answer_dry_past_3cm_not_light to Moisture.DRY, R.string.answer_dry_through_pot_light to Moisture.BONE_DRY),
        WaterStrategy.EVENLY_MOIST to listOf(R.string.answer_sticks_to_finger to Moisture.TOO_WET, R.string.answer_not_sticky_damp_below to Moisture.OK, R.string.answer_dry_under_surface to Moisture.DRY_OR_BONE_DRY),
        WaterStrategy.WET_FEET to listOf(R.string.answer_sticks_to_finger to Moisture.TOO_WET, R.string.answer_not_sticky_damp_below to Moisture.OK, R.string.answer_dry_under_surface to Moisture.DRY_OR_BONE_DRY),
        WaterStrategy.EPIPHYTE_SOAK to listOf(R.string.answer_mix_still_damp to Moisture.OK, R.string.answer_mix_nearly_dry to Moisture.DRY, R.string.answer_dry_through_pot_light to Moisture.BONE_DRY),
    )

    private val hints = mapOf(
        WaterStrategy.DRY_OUT_FULLY to R.string.soil_hint_deep,
        WaterStrategy.DRY_TOP_PART to R.string.soil_hint_finger,
        WaterStrategy.EVENLY_MOIST to R.string.soil_hint_surface,
        WaterStrategy.WET_FEET to R.string.soil_hint_surface,
        WaterStrategy.EPIPHYTE_SOAK to R.string.soil_hint_mix,
    )

    private var shown by mutableStateOf<PlantStatus?>(null)
    private var boris by mutableStateOf(false)

    /** Today's card for [shown], in [boris]'s voice; a rule may set content only once per test. */
    private fun showCards() = compose.setContent {
        CompositionLocalProvider(LocalBoris provides boris) {
            OvergrownTheme {
                shown?.let { card -> ActionCard(card, onOpen = {}, onWatered = {}, onAnswer = { m -> runBlocking { g.garden.checkIn(card.plant.id, m.name) } }) }
            }
        }
    }

    /** Each of [labels] tapped in turn on [card]'s Today card; returns what was stored. */
    private fun answerEachOnToday(card: PlantStatus, labels: List<Int>): List<String?> {
        shown = card
        compose.waitForIdle()
        for (label in labels) {
            val before = checkIns(card.plant.id).size
            compose.onNodeWithText(s(label)).performClick()
            compose.waitUntil(10_000) { checkIns(card.plant.id).size == before + 1 }
        }
        return checkIns(card.plant.id)
    }

    @Test
    fun everyStrategyHasItsOwnAnswersOnTodayAndEachStoresItsBand() {
        assertEquals(WaterStrategy.entries.toSet(), expected.keys)
        showCards()
        for (voice in listOf(false, true)) for ((strategy, answers) in expected) {
            boris = voice
            val stored = runBlocking { g.garden.plant(plant("Plant", null, daysAgo = 7))!! }
            val card = soilCard("Plant", strategy, stored)
            assertEquals(answers, Texts.soilQuestion(card).answers)
            assertEquals(answers.map { it.second.name }, answerEachOnToday(card, answers.map { it.first }))
            compose.onNodeWithText(s(hints.getValue(strategy))).assertExists()
            // Only this strategy's answers: none of the finger test's words that differ from them.
            for (generic in Moisture.entries.map { Texts.soilWords(WaterStrategy.DRY_TOP_PART, it) }.toSet() - Texts.todaySoilAnswers(card).map { it.first }.toSet()) {
                assertTrue("${s(generic)} on a $strategy card", compose.onAllNodes(hasText(s(generic))).fetchSemanticsNodes().isEmpty())
            }
        }
    }

    @Test
    fun everyTodaySoilCardCanSayTheSoilIsStillWet() {
        showCards()
        for (strategy in WaterStrategy.entries) {
            val stored = runBlocking { g.garden.plant(plant("Plant", null, daysAgo = 7))!! }
            val card = soilCard("Plant", strategy, stored)
            val wet = Texts.soilWords(strategy, Moisture.TOO_WET) to Moisture.TOO_WET
            assertEquals(listOf(wet) + (expected.getValue(strategy) - wet), Texts.todaySoilAnswers(card))
            assertEquals("$strategy", listOf(Moisture.TOO_WET.name), answerEachOnToday(card, listOf(wet.first)))
            // The question's own answers stay on the card beside it.
            for ((label, _) in expected.getValue(strategy)) compose.onNodeWithText(s(label)).assertExists()
        }
    }

    @Test
    fun underTheWinterRulesADryTopPartPlantCanSayTheTopIsStillMoist() {
        // The winter floor asks at any depletion, so a potted conifer gets the wet band too.
        val card = soilCard("Conifer", WaterStrategy.DRY_TOP_PART).let { it.copy(engine = it.engine.copy(profile = it.engine.profile.copy(winterRules = true))) }
        assertEquals(
            listOf(R.string.answer_top_still_damp to Moisture.TOO_WET, R.string.answer_top_3cm_dry to Moisture.OK, R.string.answer_dry_past_3cm to Moisture.DRY_OR_BONE_DRY),
            Texts.soilQuestion(card).answers,
        )
    }

    @Test
    fun thePlantScreenAndItsHistoryUseTheFernsWords() {
        val fern = plant("Asparagus fern", "indoor-moisture-loving", daysAgo = 7)
        compose.setContent { OvergrownTheme { PlantScreen(fern, onBack = {}, onEdit = {}) } }
        // All four bands, in an evenly moist plant's words; not the finger test's.
        val words = listOf(R.string.answer_sticks_to_finger, R.string.answer_not_sticky_damp_below, R.string.answer_dry_deeper_not_light, R.string.answer_dry_through_pot_light)
        compose.waitUntil(15_000) { compose.onAllNodes(hasText(s(R.string.answer_sticks_to_finger))).fetchSemanticsNodes().isNotEmpty() }
        for (w in words) compose.onNodeWithText(s(w)).assertExists()
        assertTrue(compose.onAllNodes(hasText(s(R.string.answer_top_still_damp))).fetchSemanticsNodes().isEmpty())
        compose.onNodeWithText(s(R.string.answer_sticks_to_finger)).performScrollTo().performClick()
        compose.waitUntil(10_000) { checkIns(fern).size == 1 }
        assertEquals(listOf("TOO_WET"), checkIns(fern))
        val event = runBlocking { g.garden.events(fern).first() }.single { it.type == "CHECK_IN" }
        val line = historyLine(compose.activity, event, WaterStrategy.EVENLY_MOIST)
        assertTrue(line, line.endsWith(s(R.string.answer_sticks_to_finger)))
        compose.waitUntil(10_000) { compose.onAllNodes(hasText(line)).fetchSemanticsNodes().isNotEmpty() }
        // Without care data the same answer is in the finger test's words.
        assertTrue(historyLine(compose.activity, event, WaterStrategy.DRY_TOP_PART).endsWith(s(R.string.answer_top_still_damp)))
    }

    @Test
    fun withoutCareDataTheCardIsTheFingerTest() {
        val stored = runBlocking { g.garden.plant(plant("Plant", null, daysAgo = 7))!! }
        assertEquals(CareSource.GENERIC, status(stored.id).careSource)
        val card = soilCard("Plant", null, stored)
        val generic = listOf(R.string.answer_top_3cm_dry to Moisture.OK, R.string.answer_dry_past_3cm_not_light to Moisture.DRY, R.string.answer_dry_through_pot_light to Moisture.BONE_DRY)
        assertEquals(generic, Texts.soilQuestion(card).answers)
        assertEquals(R.string.soil_hint_finger, Texts.soilQuestion(card).hint)
        showCards()
        // "Dry past 3 cm, pot not light" is the Dry band, not the open band to the bottom of the scale.
        assertEquals(generic.map { it.second.name }, answerEachOnToday(card, generic.map { it.first }))
        compose.onNodeWithText(s(R.string.soil_hint_finger)).assertExists()
    }

    private companion object {
        val EXACT = RoborazziOptions(
            compareOptions = RoborazziOptions.CompareOptions(changeThreshold = 0f, imageComparator = SimpleImageComparator(maxDistance = 0f)),
        )
    }
}
