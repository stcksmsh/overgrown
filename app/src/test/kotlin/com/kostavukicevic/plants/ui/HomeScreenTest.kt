// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.ui

import androidx.activity.ComponentActivity
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.platform.testTag
import com.kostavukicevic.plants.LocalBoris
import com.kostavukicevic.plants.R
import com.kostavukicevic.plants.Texts
import com.kostavukicevic.plants.data.AlertEvent
import com.kostavukicevic.plants.data.AlertKind
import com.kostavukicevic.plants.data.PlantStatus
import com.kostavukicevic.plants.data.Reminder
import com.kostavukicevic.plants.engine.Action
import com.kostavukicevic.plants.engine.AlertType
import com.kostavukicevic.plants.engine.PromptReason
import com.kostavukicevic.plants.ui.theme.OvergrownTheme
import kotlinx.datetime.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** The home screen's Boris: compact when idle, big while an ask is due, and where his tap goes. */
@RunWith(RobolectricTestRunner::class)
class HomeScreenTest {
    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(RegisterHostActivity()).around(compose)

    private fun s(id: Int, vararg args: Any) = compose.activity.getString(id, *args)

    private val water = Action.WaterNow(680, PromptReason.DRY_BY_MODEL)
    private val pothos = fixture("Pothos", water, depletion = 0.8)
    private val frost = AlertEvent(AlertKind.COLD, LocalDate(2026, 11, 25), LocalDate(2026, 11, 26), AlertType.FROST, listOf(fixture("Boris").plant))
    private val bigBorisRow = SemanticsMatcher("opens what Boris needs") {
        it.config.getOrNull(SemanticsActions.OnClick)?.label in setOf(s(R.string.home_ask_open), s(R.string.home_ask_open_boris))
    }

    private fun show(
        list: () -> List<PlantStatus>,
        events: List<AlertEvent> = emptyList(),
        boris: Boolean = true,
        onPlant: (Long) -> Unit = {},
        onOpen: (AlertEvent) -> Unit = {},
        back: LocalDate? = null,
        beforeYouGo: () -> Set<Long> = { emptySet() },
    ) = compose.setContent {
        CompositionLocalProvider(LocalBoris provides boris) {
            OvergrownTheme {
                HomeContent(
                    list(), TODAY, events,
                    onPlant = onPlant, onAdd = {}, onWatered = { _, _ -> }, onAnswer = { _, _ -> },
                    onOpen = onOpen, back = back, beforeYouGo = beforeYouGo(), weather = {},
                )
            }
        }
    }

    private val soil = fixture("Snake plant", Action.CheckSoil(PromptReason.UNCERTAIN), depletion = 0.6)
    private fun waiting(n: Int, names: String) = compose.activity.resources.getQuantityString(R.plurals.away_due, n, names)

    /** A trip pausing today until [back]: the header names the return day for the two waiting plants. */
    private fun headerWhilePaused(boris: Boolean, back: LocalDate) {
        show({ listOf(pothos, soil, fixture("Fern")) }, boris = boris, back = back)
        compose.onAllNodesWithTag(HOME_BORIS_BLOCK_TAG).assertCountEquals(0)
        val next = if (boris) R.string.week_summary_next_boris else R.string.week_summary_next
        compose.onNodeWithText(s(next, Texts.day(compose.activity, back, TODAY))).assertExists()
        val today = if (boris) R.plurals.week_summary_today_boris else R.plurals.week_summary_today
        compose.onAllNodesWithText(compose.activity.resources.getQuantityString(today, 2, 2)).assertCountEquals(0)
        compose.onAllNodesWithText(s(if (boris) R.string.week_summary_none_boris else R.string.week_summary_none)).assertCountEquals(0)
        compose.onAllNodesWithText(s(R.string.tile_waits), substring = true).assertCountEquals(2)
    }

    private val monday = LocalDate(2026, 11, 30)

    @Test
    fun whilePausedThePlainHeaderDoesNotCountWaitingPlantsAsTodays() = headerWhilePaused(boris = false, back = monday)

    @Test
    fun whilePausedBorisDoesNotCountWaitingPlantsAsTodays() = headerWhilePaused(boris = true, back = monday)

    @Test
    fun aTripPastTheWeekStillNamesTheReturnDay() = headerWhilePaused(boris = false, back = LocalDate(2026, 12, 14))

    @Test
    fun theWeekListsWaitingPlantsOnTheReturnDay() {
        val back = LocalDate(2026, 12, 14)
        val items = weekItems(listOf(pothos, soil, fixture("Fern")), TODAY, setOf(pothos.plant.id, soil.plant.id), back)
        assertEquals(listOf(back, back), items.map { it.date })
    }

    @Test
    fun aWaitingTileSaysItWaitsOverAFeedReminder() {
        show({ listOf(pothos.copy(reminders = listOf(Reminder.FEED))) }, back = monday)
        compose.onAllNodesWithText(s(R.string.tile_waits), substring = true).assertCountEquals(1)
        compose.onAllNodesWithText(s(R.string.reminder_feed), substring = true).assertCountEquals(0)
    }

    @Test
    fun whilePausedWithAnAlertADuePlantStillOpensFromItsTile() {
        var opened: Long? = null
        show({ listOf(pothos, fixture("Fern")) }, events = listOf(frost), onPlant = { opened = it }, back = monday)
        compose.onAllNodesWithTag(HOME_BORIS_BLOCK_TAG).assertCountEquals(1)
        compose.onNodeWithText(waiting(1, "Pothos")).assertExists()
        compose.onNodeWithText("Pothos").performClick()
        assertEquals(pothos.plant.id, opened)
    }

    @Test
    fun theWaitingLineLeavesOutWhatBeforeYouGoLists() {
        var listed by mutableStateOf(setOf(pothos.plant.id))
        show({ listOf(pothos, soil) }, back = monday, beforeYouGo = { listed })
        compose.onNodeWithText(waiting(1, "Snake plant")).assertExists()
        listed = setOf(pothos.plant.id, soil.plant.id)
        compose.waitForIdle()
        compose.onAllNodesWithTag(AWAY_WAITING_TAG).assertCountEquals(0)
    }

    @Test
    fun borisIsCompactWithNothingToAsk() {
        val asks = homeAsks(listOf(fixture("Fern"), fixture("Moth orchid")), emptyList())
        assertTrue(asks.isEmpty())
        assertEquals(BorisSize.Compact, borisSize(asks))
    }

    @Test
    fun borisGrowsForEveryKindOfAsk() {
        assertEquals(BorisSize.Big, borisSize(homeAsks(listOf(pothos), emptyList())))
        assertEquals(BorisSize.Big, borisSize(homeAsks(listOf(fixture("Snake plant", Action.CheckSoil(PromptReason.UNCERTAIN))), emptyList())))
        assertEquals(BorisSize.Big, borisSize(homeAsks(listOf(fixture("Fern")), listOf(frost))))
    }

    @Test
    fun borisShrinksOnceTheAskIsDone() {
        assertEquals(BorisSize.Big, borisSize(homeAsks(listOf(pothos), emptyList())))
        assertEquals(BorisSize.Compact, borisSize(homeAsks(listOf(fixture("Pothos")), emptyList())))
    }

    @Test
    fun theAlertIsTheMostUrgentAsk() {
        val asks = homeAsks(fullToday(), listOf(frost))
        assertEquals(HomeAsk.Alert(frost), asks.first())
        assertEquals(HomeTap.Event(frost), homeTap(asks.first()))
        assertEquals(HomeTap.Plant(pothos.plant.id), homeTap(homeAsks(listOf(pothos), emptyList()).first()))
    }

    @Test
    fun theBigBlockGoesAwayWhenTheAskIsDone() {
        var list by mutableStateOf(listOf(pothos, fixture("Fern")))
        show({ list })
        compose.onAllNodesWithTag(HOME_BORIS_BLOCK_TAG).assertCountEquals(1)
        list = listOf(fixture("Pothos"), fixture("Fern"))
        compose.waitForIdle()
        compose.onAllNodesWithTag(HOME_BORIS_BLOCK_TAG).assertCountEquals(0)
    }

    @Test
    fun tappingBigBorisOpensThePlant() {
        var opened: Long? = null
        show({ listOf(pothos, fixture("Fern")) }, onPlant = { opened = it })
        compose.onNode(bigBorisRow).performClick()
        assertEquals(pothos.plant.id, opened)
    }

    @Test
    fun tappingBigBorisOpensTheAlert() {
        var opened: AlertEvent? = null
        show({ listOf(fixture("Fern")) }, events = listOf(frost), onOpen = { opened = it })
        compose.onNode(bigBorisRow).performClick()
        assertEquals(frost, opened)
    }

    @Test
    fun plainVoiceKeepsTheBlockWithoutBoris() {
        show({ listOf(pothos, fixture("Fern")) }, boris = false)
        compose.onAllNodesWithTag(HOME_BORIS_BLOCK_TAG).assertCountEquals(1)
        compose.onAllNodesWithTag(BORIS_MARK_TAG, useUnmergedTree = true).assertCountEquals(0)
        assertTrue(compose.onAllNodesWithTag(APP_MARK_TAG, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty())
        // The block's line is the plain ask and the card under it keeps the plain dose (brief item 4, D52), so the
        // block shows the plain words and none of Boris's.
        val line = s(R.string.home_ask_water)
        assertTrue(compose.onAllNodesWithText(line, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty())
        val dose = s(R.string.today_water_dose, Texts.roundDose(water.doseMl))
        assertTrue(compose.onAllNodesWithText(dose, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty())
        compose.onAllNodesWithText(s(R.string.home_ask_water_boris), useUnmergedTree = true).assertCountEquals(0)
    }

    @Test
    fun borisVoiceDrawsBigBoris() {
        show({ listOf(pothos, fixture("Fern")) })
        assertTrue(compose.onAllNodesWithTag(BORIS_MARK_TAG, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty())
    }

    @Test
    fun searchShowsOnlyForALongList() {
        val few = (1..HOME_SEARCH_THRESHOLD).map { fixture("Plant $it") }
        assertEquals(HOME_SEARCH_THRESHOLD, few.size)
        var list by mutableStateOf(few)
        show({ list })
        compose.onAllNodesWithText(s(R.string.home_search), useUnmergedTree = true).assertCountEquals(0)
        list = few + fixture("Plant 9")
        compose.waitForIdle()
        assertTrue(compose.onAllNodesWithText(s(R.string.home_search), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty())
    }

    @Test
    fun homeSectionsRunBorisNoticesAlertsPromptsThenWaterCards() {
        // The first alert is the ask Boris's block shows, so a second one is the alert card below the notices.
        val basilFrost = AlertEvent(AlertKind.COLD, LocalDate(2026, 11, 25), LocalDate(2026, 11, 26), AlertType.FROST, listOf(fixture("Basil").plant))
        compose.setContent {
            CompositionLocalProvider(LocalBoris provides true) {
                OvergrownTheme {
                    HomeContent(
                        listOf(pothos, fixture("Fern")), TODAY, listOf(frost, basilFrost),
                        onPlant = {}, onAdd = {}, onWatered = { _, _ -> }, onAnswer = { _, _ -> },
                        notices = { Text("A notice", Modifier.testTag("notice")) },
                        prompts = { Text("A prompt", Modifier.testTag("prompt")) },
                        weather = {},
                    )
                }
            }
        }
        fun top(m: SemanticsMatcher) = compose.onAllNodes(m, useUnmergedTree = true).onFirst().getUnclippedBoundsInRoot().top
        val tops = listOf(
            "Boris" to top(hasTestTag(HOME_BORIS_BLOCK_TAG)),
            "notice" to top(hasTestTag("notice")),
            "alert" to top(hasText("Basil", substring = true)),
            "prompt" to top(hasTestTag("prompt")),
            "water" to top(hasText("Pothos", substring = true)),
        )
        for ((a, b) in tops.zipWithNext()) assertTrue("${b.first} (${b.second}) is not below ${a.first} (${a.second})", b.second > a.second)
    }
}
