// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.ui

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.kostavukicevic.plants.LocalBoris
import com.kostavukicevic.plants.R
import com.kostavukicevic.plants.Texts
import com.kostavukicevic.plants.Voice
import com.kostavukicevic.plants.data.AlertEvent
import com.kostavukicevic.plants.data.AlertKind
import com.kostavukicevic.plants.data.EventNight
import com.kostavukicevic.plants.data.PlantStatus
import com.kostavukicevic.plants.engine.Action
import com.kostavukicevic.plants.engine.AlertType
import com.kostavukicevic.plants.engine.Coefficients
import com.kostavukicevic.plants.engine.HoldReason
import com.kostavukicevic.plants.engine.PromptReason
import com.kostavukicevic.plants.ui.theme.OvergrownTheme
import kotlinx.datetime.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** The quiet header on Today, its "This week" sheet, and the "Why?" sheets on the soil and bring-in cards (D114 item 7). */
@RunWith(RobolectricTestRunner::class)
class BorisHeaderTest {

    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(RegisterHostActivity()).around(compose)

    private fun s(id: Int, vararg args: Any) = compose.activity.getString(id, *args)

    private fun p(id: Int, n: Int) = compose.activity.resources.getQuantityString(id, n, n)

    private fun header(list: List<PlantStatus>, events: List<AlertEvent> = emptyList(), boris: Boolean = false, onPlant: (Long) -> Unit = {}) =
        compose.setContent {
            CompositionLocalProvider(LocalBoris provides boris) {
                OvergrownTheme { Column { BorisHeader(list, events, TODAY, onPlant = onPlant) } }
            }
        }

    private val water = fixture("Pothos", Action.WaterNow(680, PromptReason.DRY_BY_MODEL), depletion = 0.8)
    private val soil = fixture("Snake plant", Action.CheckSoil(PromptReason.UNCERTAIN), depletion = 0.6)
    private val thursday = fixture("Fern", next = LocalDate(2026, 11, 26))
    private val nextWeek = fixture("Moth orchid", next = LocalDate(2026, 12, 1))

    // The owner picked these sizes from captures (D131); the plain voice keeps the small app mark.
    @Test
    fun markSizes() {
        assertEquals(96.dp, HEADER_MARK)
        assertEquals(144.dp, BIG_BORIS_MARK)
        assertEquals(44.dp, APP_MARK)
    }

    @Test
    fun theWeekListsTodaysCardsThenEachPlantsNextPromptWithinSevenDays() {
        val held = fixture("Basil", Action.Hold(HoldReason.RAIN_EXPECTED), next = LocalDate(2026, 11, 27))
        val items = weekItems(listOf(nextWeek, thursday, soil, water, held), TODAY)
        assertEquals(listOf("Pothos", "Snake plant", "Fern", "Basil"), items.map { it.plant.name })
        assertEquals(listOf(TODAY, TODAY, LocalDate(2026, 11, 26), LocalDate(2026, 11, 27)), items.map { it.date })
        // Monday 30 November is the week's last day; Tuesday 1 December is out.
        assertTrue(weekItems(listOf(fixture("Ivy", next = LocalDate(2026, 11, 30))), TODAY).isNotEmpty())
        assertTrue(weekItems(listOf(nextWeek), TODAY).isEmpty())
    }

    @Test
    fun theMarkIsBorisInTheBorisVoiceAndTheAppMarkInThePlainVoice() {
        header(listOf(water), boris = true)
        compose.onNodeWithTag(BORIS_MARK_TAG, useUnmergedTree = true).assertExists()
        compose.onNodeWithTag(APP_MARK_TAG, useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun thePlainVoiceKeepsTheAppMark() {
        header(listOf(water), boris = false)
        compose.onNodeWithTag(APP_MARK_TAG, useUnmergedTree = true).assertExists()
        compose.onNodeWithTag(BORIS_MARK_TAG, useUnmergedTree = true).assertDoesNotExist()
    }

    private fun whySheets(boris: Boolean) {
        val frost = AlertEvent(AlertKind.COLD, LocalDate(2026, 11, 25), LocalDate(2026, 11, 26), AlertType.FROST, listOf(thursday.plant))
        compose.setContent {
            CompositionLocalProvider(LocalBoris provides boris) {
                OvergrownTheme {
                    Column {
                        WhyContent { SoilWhy(PromptReason.UNCERTAIN) }
                        WhyContent { BringInWhy(BringIn(thursday.plant, BALCONY, frost), TODAY) }
                    }
                }
            }
        }
    }

    @Test
    fun theWhySheetsShowAPoseBesideTheHeadingInTheBorisVoice() {
        whySheets(boris = true)
        compose.onAllNodesWithTag(WHY_POSE_TAG, useUnmergedTree = true).assertCountEquals(2)
    }

    @Test
    fun theWhySheetsHaveNoPoseInThePlainVoice() {
        whySheets(boris = false)
        compose.onAllNodesWithTag(WHY_POSE_TAG, useUnmergedTree = true).assertCountEquals(0)
    }

    @Test
    fun theLineCountsTodaysPlants() {
        header(listOf(water, soil, thursday))
        compose.onNodeWithText(p(R.plurals.week_summary_today, 2)).assertExists()
    }

    @Test
    fun withNothingTodayTheLineNamesTheNextDay() {
        header(listOf(thursday, nextWeek))
        compose.onNodeWithText(s(R.string.week_summary_next, Texts.day(compose.activity, LocalDate(2026, 11, 26), TODAY))).assertExists()
    }

    @Test
    fun withNothingThisWeekTheLineSaysSo() {
        header(listOf(nextWeek))
        compose.onNodeWithText(s(R.string.week_summary_none)).assertExists()
    }

    @Test
    fun theLineIsVoicedAndKeepsTheCount() {
        header(listOf(water, soil), boris = true)
        compose.onNodeWithText(compose.activity.resources.getQuantityString(R.plurals.week_summary_today_boris, 2, 2)).assertExists()
    }

    @Test
    fun aTapOpensTheWeekAndAPlantLineOpensThePlant() {
        var opened: Long? = null
        val frost = AlertEvent(AlertKind.COLD, LocalDate(2026, 11, 27), LocalDate(2026, 11, 28), AlertType.FROST, listOf(thursday.plant))
        header(listOf(water, thursday), listOf(frost), onPlant = { opened = it })
        compose.onNodeWithText(s(R.string.week_title)).assertDoesNotExist()

        compose.onNode(hasText(p(R.plurals.week_summary_today, 1))).performClick()
        compose.onNodeWithText(s(R.string.week_title)).assertExists()
        compose.onNodeWithText(s(R.string.week_line_water, "Pothos")).assertExists()
        compose.onNodeWithText(s(R.string.week_line_soil, "Fern")).assertExists()
        // One line per event, with its plants: not the event and then a separate "For Fern." fragment.
        compose.onNodeWithText("Frost Fri–Sat: Fern").assertExists()
        compose.onNodeWithText(s(R.string.help_plants, "Fern")).assertDoesNotExist()
        compose.onNodeWithText(s(R.string.week_forecast_note)).assertExists()

        compose.onNodeWithText(s(R.string.week_line_soil, "Fern")).performClick()
        compose.waitForIdle()
        assertEquals(thursday.plant.id, opened)
    }

    @Test
    fun anEmptyWeekSaysSoInTheSheet() {
        header(listOf(nextWeek))
        compose.onNodeWithText(s(R.string.week_summary_none)).performClick()
        compose.onNodeWithText(s(R.string.week_nothing)).assertExists()
    }

    @Test
    fun theSheetIsPlainInBothVoices() {
        // D52: only the header line and a Why sheet's first soil line have twins.
        for (id in listOf(R.string.week_title, R.string.week_line_water, R.string.week_line_soil, R.string.week_line_repot, R.string.week_forecast_note,
            R.string.why_soil_uncertain_detail, R.string.why_soil_winter_detail, R.string.why_button)) {
            assertFalse(compose.activity.resources.getResourceEntryName(id), id in Voice.strings)
        }
        assertFalse(R.plurals.why_soil_floor_detail in Voice.plurals)
    }

    private fun soilCard(reason: PromptReason, boris: Boolean = false) = compose.setContent {
        CompositionLocalProvider(LocalBoris provides boris) {
            OvergrownTheme { ActionCard(fixture("Snake plant", Action.CheckSoil(reason)), onOpen = {}, onWatered = {}, onAnswer = {}) }
        }
    }

    private fun openWhy(spoken: String) = compose.onNode(hasContentDescription(spoken)).performClick()

    @Test
    fun theSoilCardsWhySaysWhyTheAppAsks() {
        soilCard(PromptReason.UNCERTAIN)
        compose.onNodeWithText(s(R.string.why_soil_uncertain)).assertDoesNotExist()
        openWhy(s(R.string.why_soil_spoken, "Snake plant"))
        compose.onNodeWithText(s(R.string.why_soil_uncertain)).assertExists()
        compose.onNodeWithText(s(R.string.why_soil_uncertain_detail)).assertExists()
    }

    @Test
    fun eachReasonHasItsOwnWhy() {
        soilCard(PromptReason.WINTER_FLOOR)
        openWhy(s(R.string.why_soil_spoken, "Snake plant"))
        compose.onNodeWithText(p(R.plurals.why_soil_floor, Coefficients.WINTER_FLOOR_DAYS)).assertExists()
        compose.onNodeWithText(p(R.plurals.why_soil_floor_detail, Coefficients.WINTER_FLOOR_DAYS)).assertExists()
    }

    @Test
    fun theWinterCheckExplainsItself() {
        soilCard(PromptReason.DRY_BY_MODEL)
        openWhy(s(R.string.why_soil_spoken, "Snake plant"))
        compose.onNodeWithText(s(R.string.why_soil_winter)).assertExists()
        compose.onNodeWithText(s(R.string.why_soil_winter_detail)).assertExists()
    }

    @Test
    fun inBorisVoiceOnlyTheFirstLineChanges() {
        soilCard(PromptReason.UNCERTAIN, boris = true)
        openWhy(s(R.string.why_soil_spoken, "Snake plant"))
        compose.onNodeWithText(s(R.string.why_soil_uncertain_boris)).assertExists()
        compose.onNodeWithText(s(R.string.why_soil_uncertain_detail)).assertExists()
    }

    /** The bring-in Why is the event and its page's sourced Why line, plain in both voices (D52 rule 7). */
    @Test
    fun theBringInWhyIsTheEventAndItsSourcedReasonInBothVoices() {
        val frost = AlertEvent(AlertKind.COLD, LocalDate(2026, 11, 25), LocalDate(2026, 11, 26), AlertType.FROST, listOf(thursday.plant))
        // With its coldest night, as bringIns builds it: the card gives the degrees, so the event line is the sheet's alone.
        val b = BringIn(thursday.plant, BALCONY, frost, EventNight(LocalDate(2026, 11, 25), -2.0, AlertType.FROST))
        compose.setContent {
            CompositionLocalProvider(LocalBoris provides true) {
                OvergrownTheme { BringInCard(b, TODAY, explain = false, onBroughtIn = {}, onDetails = {}) }
            }
        }
        openWhy(s(R.string.why_bring_in_spoken, "Fern"))
        compose.onNodeWithText(Texts.eventWhat(compose.activity, frost, TODAY)).assertExists()
        compose.onNodeWithText(s(R.string.help_why_frost)).assertExists()
        assertFalse(R.string.help_why_frost in Voice.strings)
    }

    /** DESIGN rule 3 holds in the sheets too: no model words. */
    @Test
    fun theSheetsUseNoModelWords() {
        val frost = AlertEvent(AlertKind.COLD, LocalDate(2026, 11, 25), LocalDate(2026, 11, 26), AlertType.FROST, listOf(thursday.plant))
        compose.setContent {
            OvergrownTheme {
                Column {
                    WeekSheetContent(weekItems(listOf(water, thursday), TODAY), listOf(frost), TODAY) {}
                    for (r in PromptReason.entries) WhyContent { SoilWhy(r) }
                    WhyContent { BringInWhy(BringIn(thursday.plant, BALCONY, frost), TODAY) }
                }
            }
        }
        for (word in listOf("estimate", "depletion", "confidence", "water balance", "Soil water used")) {
            compose.onAllNodes(hasText(word, substring = true, ignoreCase = true), useUnmergedTree = true).assertCountEquals(0)
        }
    }

    @Test
    fun severalSoilCardsEachNameTheirWhy() {
        compose.setContent {
            OvergrownTheme {
                Column {
                    ActionCard(soil, onOpen = {}, onWatered = {}, onAnswer = {})
                    ActionCard(fixture("Fern", Action.CheckSoil(PromptReason.UNCERTAIN)), onOpen = {}, onWatered = {}, onAnswer = {})
                }
            }
        }
        compose.onNodeWithContentDescription(s(R.string.why_soil_spoken, "Snake plant")).assertExists()
        compose.onNodeWithContentDescription(s(R.string.why_soil_spoken, "Fern")).assertExists()
    }
}
