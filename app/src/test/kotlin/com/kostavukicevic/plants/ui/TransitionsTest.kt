// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.ui

import android.provider.Settings
import androidx.activity.BackEventCompat
import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.Lifecycle
import com.kostavukicevic.plants.App
import com.kostavukicevic.plants.Graph
import com.kostavukicevic.plants.R
import com.kostavukicevic.plants.ui.theme.Motion
import com.kostavukicevic.plants.ui.theme.OvergrownTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Screen transitions (D44, D45): push and pop move, back can be dragged, and nothing pushes twice. */
@RunWith(RobolectricTestRunner::class)
class TransitionsTest {

    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(RegisterHostActivity()).around(compose)

    private lateinit var g: Graph
    private var boris = 0L

    @Before
    fun setUp() {
        g = useTestDatabase()
        boris = plant(g, "Boris", place(g, "Hall"))
    }

    private fun s(id: Int) = compose.activity.getString(id)
    private fun count(text: String) = compose.onAllNodesWithText(text).fetchSemanticsNodes().size

    /** Today is drawn while its title is; the plant screen while its Edit is. */
    private val todayShown get() = count(s(R.string.today_title)) > 0
    private val plantShown get() = count(s(R.string.edit)) > 0

    private fun startOnToday() {
        compose.setContent { OvergrownTheme { App(null) } }
        compose.waitUntil(5_000) { count("Boris") > 0 }
        compose.waitForIdle()
    }

    /**
     * Taps Boris on Today with the clock held, then runs frames until the plant screen has read its plant from the
     * database (a frame or two). Returns the time that took.
     */
    private fun openBoris(): Long {
        // The first "Boris" node is his card under big Boris, which holds answer buttons: a tap at its centre can
        // land on one, so scroll to it and send the card's own click (as AccessibilityTest does). Scrolling needs
        // the clock running, so hold it only after.
        val boris = compose.onAllNodes(hasText("Boris") and hasClickAction()).onFirst().performScrollTo()
        compose.mainClock.autoAdvance = false
        val start = compose.mainClock.currentTime
        boris.performSemanticsAction(SemanticsActions.OnClick)
        compose.waitUntil(5_000) { compose.mainClock.advanceTimeByFrame(); plantShown }
        return compose.mainClock.currentTime - start
    }

    @Test
    fun aPushShowsBothScreensHalfwayAndOnlyThePlantAtTheEnd() {
        startOnToday()
        val loading = openBoris()
        assertTrue("the plant took $loading ms to load", loading < Motion.MEDIUM2 / 2)
        compose.mainClock.advanceTimeBy(Motion.MEDIUM2 / 2L - loading)
        assertTrue("halfway: today=$todayShown plant=$plantShown", todayShown && plantShown)

        // The card, name and glyph start growing once the plant screen has them, so the push ends a full duration
        // after the load, not after the tap. The load takes more frames on a busy machine.
        compose.mainClock.advanceTimeBy(loading + Motion.MEDIUM2.toLong())
        assertTrue("after: today=$todayShown plant=$plantShown", !todayShown && plantShown)
    }

    @Test
    fun aCancelledBackGestureStaysAndACompletedOneReturns() {
        startOnToday()
        openBoris()
        compose.mainClock.advanceTimeBy(Motion.MEDIUM2 * 2L)
        val back = compose.activity.onBackPressedDispatcher

        compose.runOnUiThread {
            back.dispatchOnBackStarted(BackEventCompat(0f, 500f, 0f, BackEventCompat.EDGE_LEFT))
            back.dispatchOnBackProgressed(BackEventCompat(200f, 500f, 0.5f, BackEventCompat.EDGE_LEFT))
        }
        compose.mainClock.advanceTimeByFrame()
        assertTrue("dragged: today=$todayShown plant=$plantShown", todayShown && plantShown)
        compose.runOnUiThread { back.dispatchOnBackCancelled() }
        compose.mainClock.advanceTimeBy(Motion.MEDIUM2 * 2L)
        assertTrue("cancelled: today=$todayShown plant=$plantShown", !todayShown && plantShown)

        compose.runOnUiThread {
            back.dispatchOnBackStarted(BackEventCompat(0f, 500f, 0f, BackEventCompat.EDGE_LEFT))
            back.dispatchOnBackProgressed(BackEventCompat(200f, 500f, 0.5f, BackEventCompat.EDGE_LEFT))
            back.onBackPressed()
        }
        compose.mainClock.advanceTimeBy(Motion.MEDIUM2 * 2L)
        assertTrue("completed: today=$todayShown plant=$plantShown", todayShown && !plantShown)
    }

    @Test
    fun withAnimationsRemovedAPushIsInstant() {
        Settings.Global.putFloat(compose.activity.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        startOnToday()
        val boris = compose.onAllNodes(hasText("Boris") and hasClickAction()).onFirst().performScrollTo()
        compose.mainClock.autoAdvance = false
        boris.performClick()
        // A click on the card itself (not a semantics action, which leaves the state change unapplied until the second
        // frame); nothing recomposes without a frame, and the first one after the tap shows the plant screen alone.
        compose.mainClock.advanceTimeByFrame()
        assertTrue("Today is still drawn", !todayShown)
        compose.waitUntil(5_000) { compose.mainClock.advanceTimeByFrame(); plantShown }
        assertTrue(!todayShown)
    }

    @Test
    fun twoTapsInOneFramePushOnce() {
        startOnToday()
        val boris = compose.onAllNodes(hasText("Boris") and hasClickAction()).onFirst().performScrollTo()
        compose.mainClock.autoAdvance = false
        boris.performSemanticsAction(SemanticsActions.OnClick)
        boris.performSemanticsAction(SemanticsActions.OnClick)
        compose.waitUntil(5_000) { compose.mainClock.advanceTimeByFrame(); plantShown }
        compose.mainClock.advanceTimeBy(Motion.MEDIUM2 * 2L)

        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        // The back handler's coroutine can start a few frames late on a busy machine, so run frames until Today is
        // back or give up; a second plant screen underneath would keep it from coming back at all.
        runCatching { compose.waitUntil(5_000) { compose.mainClock.advanceTimeByFrame(); todayShown && !plantShown } }
        assertEquals("one back reaches Today", true, todayShown && !plantShown)
    }

    @Test
    fun backDuringThePopFromTheWizardLeavesTheScreenBelowToo() {
        startOnToday()
        openBoris()
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        // Deleted elsewhere while his page is open: the wizard opens on "this plant is gone", whose back handler is always on.
        runBlocking { g.garden.deletePlant(boris) }
        compose.onNodeWithText(s(R.string.edit)).performClick()
        val gone = s(R.string.wizard_plant_missing)
        compose.waitUntil(5_000) { count(gone) > 0 }

        compose.mainClock.autoAdvance = false
        compose.onNodeWithText(s(R.string.back)).performClick()
        compose.mainClock.advanceTimeBy(Motion.MEDIUM2 / 2L)
        assertTrue("the wizard is still leaving", count(gone) > 0)
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.mainClock.advanceTimeBy(Motion.MEDIUM2 * 3L)
        assertTrue("back reached Today", todayShown)
    }

    @Test
    fun removingAnimationsWhileAwayIsSeenOnReturn() {
        startOnToday()
        compose.activityRule.scenario.moveToState(Lifecycle.State.STARTED)
        Settings.Global.putFloat(compose.activity.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        compose.waitUntil(5_000) { count("Boris") > 0 }
        compose.waitForIdle()
        val boris = compose.onAllNodes(hasText("Boris") and hasClickAction()).onFirst().performScrollTo()
        compose.mainClock.autoAdvance = false
        boris.performClick()
        compose.mainClock.advanceTimeByFrame()
        assertTrue("Today is still drawn", !todayShown)
    }

    @Test
    fun turningAnimationsOffOrOnWhileAwayKeepsTheTopScreensState() {
        startOnToday()
        // The menu's open state is a plain remember: it survives only if the screen stays in the same tree.
        compose.onNodeWithContentDescription(s(R.string.top_menu)).performClick()
        compose.waitUntil(5_000) { count(s(R.string.settings)) > 0 }
        for (scale in listOf(0f, 1f)) {
            compose.activityRule.scenario.moveToState(Lifecycle.State.STARTED)
            Settings.Global.putFloat(compose.activity.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, scale)
            compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
            compose.waitForIdle()
            assertTrue("the menu is still open with the scale at $scale", count(s(R.string.settings)) > 0)
        }
    }
}
