// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.ui

import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.kostavukicevic.plants.LocalBoris
import com.kostavukicevic.plants.R
import com.kostavukicevic.plants.Texts
import com.kostavukicevic.plants.data.AlertEvent
import com.kostavukicevic.plants.data.AlertKind
import com.kostavukicevic.plants.data.PlantStatus
import com.kostavukicevic.plants.engine.Action
import com.kostavukicevic.plants.engine.AlertType
import com.kostavukicevic.plants.engine.PromptReason
import com.kostavukicevic.plants.ui.theme.OvergrownTheme
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.plus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Today's header draws the day's pose (D149), and Boris hops after Watered only while he may move. */
@RunWith(RobolectricTestRunner::class)
class BorisWireTest {

    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(RegisterHostActivity()).around(compose)

    private val fern = fixture("Fern", next = LocalDate(2026, 11, 28))

    // No drainage holes, so Watered stores at once without asking whether water ran out.
    private val pothos = fixture("Pothos", Action.WaterNow(680, PromptReason.DRY_BY_MODEL), depletion = 0.8).let {
        it.copy(plant = it.plant.copy(drainageHoles = false))
    }

    private fun show(list: List<PlantStatus>, events: List<AlertEvent> = emptyList(), back: LocalDate? = null, motion: Boolean = false) =
        compose.setContent {
            CompositionLocalProvider(LocalBoris provides true, LocalBorisMotion provides motion) {
                OvergrownTheme {
                    HomeContent(list, TODAY, events, onPlant = {}, onAdd = {}, onWatered = { _, _ -> }, onAnswer = { _, _ -> }, back = back, weather = {})
                }
            }
        }

    private fun mark() = compose.onNodeWithTag(BORIS_MARK_TAG, useUnmergedTree = true)

    private fun assertPose(id: Int) = mark().assert(SemanticsMatcher.expectValue(BorisPoseKey, id))

    @Test
    fun aFrostAlertShowsTheColdPose() {
        val frost = AlertEvent(AlertKind.COLD, TODAY, TODAY.plus(DatePeriod(days = 1)), AlertType.FROST, listOf(fern.plant))
        show(listOf(fern), events = listOf(frost))
        assertPose(R.drawable.boris_cold)
    }

    @Test
    fun aTripPausingTodayShowsTheAsleepPose() {
        show(listOf(pothos, fern), back = TODAY.plus(DatePeriod(days = 3)))
        assertPose(R.drawable.boris_asleep)
    }

    /** Taps Watered on a paused clock and returns the mark's top before, mid-hop and after the hop. */
    private fun hopTops(motion: Boolean): Triple<Float, Float, Float> {
        Settings.Global.putFloat(compose.activity.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
        compose.mainClock.autoAdvance = false
        show(listOf(pothos, fern), motion = motion)
        compose.mainClock.advanceTimeBy(32)
        fun top() = mark().fetchSemanticsNode().positionInRoot.y
        val before = top()
        compose.onNodeWithText(compose.activity.getString(R.string.plant_watered)).performClick()
        compose.mainClock.advanceTimeBy((HOP_MS / 2).toLong())
        val mid = top()
        compose.mainClock.advanceTimeBy(HOP_MS.toLong())
        return Triple(before, mid, top())
    }

    @Test
    fun withMotionOnWateredMakesBorisHop() {
        val (before, mid, after) = hopTops(motion = true)
        val height = HOP_HEIGHT.value * compose.activity.resources.displayMetrics.density
        assertTrue("no hop: $before -> $mid", before - mid > height / 2)
        assertEquals(before, after, 0.5f)
    }

    @Test
    fun withMotionOffWateredLeavesBorisStill() {
        val (before, mid, after) = hopTops(motion = false)
        assertEquals(before, mid, 0f)
        assertEquals(before, after, 0f)
    }

    private val dryFern = fixture("Fern", Action.CheckSoil(PromptReason.DRY_BY_MODEL), next = LocalDate(2026, 11, 28))

    /** Answers the Check on a paused clock, then shows [after] as the list; returns the mark's top before and mid-hop. */
    private fun answerThenShow(after: PlantStatus): Pair<Float, Float> {
        Settings.Global.putFloat(compose.activity.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
        compose.mainClock.autoAdvance = false
        val list = mutableStateOf(listOf(dryFern))
        compose.setContent {
            CompositionLocalProvider(LocalBoris provides true, LocalBorisMotion provides true) {
                OvergrownTheme {
                    HomeContent(list.value, TODAY, emptyList(), onPlant = {}, onAdd = {}, onWatered = { _, _ -> }, onAnswer = { _, _ -> }, weather = {})
                }
            }
        }
        compose.mainClock.advanceTimeBy(32)
        fun top() = mark().fetchSemanticsNode().positionInRoot.y
        val before = top()
        compose.onNodeWithText(compose.activity.getString(Texts.todaySoilAnswers(dryFern).first().first)).performClick()
        list.value = listOf(after)
        compose.mainClock.advanceTimeBy((HOP_MS / 2).toLong())
        return before to top()
    }

    @Test
    fun aSoilAnswerThatLeavesAWaterAskDueDoesNotHop() {
        val (before, mid) = answerThenShow(dryFern.copy(today = Action.WaterNow(680, PromptReason.DRY_BY_MODEL)))
        assertEquals(before, mid, 3f * compose.activity.resources.displayMetrics.density)
    }

    @Test
    fun aSoilAnswerThatClearsTheLastAskHops() {
        val (before, mid) = answerThenShow(dryFern.copy(today = Action.None))
        assertTrue("no hop: $before -> $mid", before - mid > HOP_HEIGHT.value * compose.activity.resources.displayMetrics.density / 2)
    }

    /** Answers the Check, then shows each of [steps] in turn as the list on that day; returns the mark's top before, after the steps and half a hop later. */
    private fun answerThenSteps(vararg steps: Pair<LocalDate, PlantStatus?>): Triple<Float, Float, Float> {
        Settings.Global.putFloat(compose.activity.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
        compose.mainClock.autoAdvance = false
        val list = mutableStateOf(listOf(dryFern))
        val day = mutableStateOf(TODAY)
        compose.setContent {
            CompositionLocalProvider(LocalBoris provides true, LocalBorisMotion provides true) {
                OvergrownTheme {
                    HomeContent(list.value, day.value, emptyList(), onPlant = {}, onAdd = {}, onWatered = { _, _ -> }, onAnswer = { _, _ -> }, weather = {})
                }
            }
        }
        compose.mainClock.advanceTimeBy(32)
        fun top() = mark().fetchSemanticsNode().positionInRoot.y
        val before = top()
        compose.onNodeWithText(compose.activity.getString(Texts.todaySoilAnswers(dryFern).first().first)).performClick()
        for ((d, s) in steps) {
            day.value = d
            list.value = listOfNotNull(s, fern)
            compose.mainClock.advanceTimeBy(32)
        }
        val settled = top()
        compose.mainClock.advanceTimeBy((HOP_MS / 2).toLong())
        return Triple(before, settled, top())
    }

    @Test
    fun anAnswerFromYesterdayDoesNotMakeBorisHopToday() {
        // Nothing is due on the new day without an answer on it, so the earlier answer must not count.
        // The header turns compact, so compare with the position after the change, not before it.
        val (_, settled, mid) = answerThenSteps(TODAY.plus(DatePeriod(days = 1)) to null)
        assertEquals(settled, mid, 3f * compose.activity.resources.displayMetrics.density)
    }

    @Test
    fun aTwoStepStatusUpdateAfterTheLastAnswerStillHops() {
        val water = dryFern.copy(today = Action.WaterNow(680, PromptReason.DRY_BY_MODEL))
        // The header turns compact as well, so compare with the position just after the change.
        val (_, settled, mid) = answerThenSteps(TODAY to water, TODAY to dryFern.copy(today = Action.None))
        assertTrue("no hop: $settled -> $mid", settled - mid > HOP_HEIGHT.value * compose.activity.resources.displayMetrics.density / 2)
    }
}
