// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.ui

import android.graphics.Bitmap
import android.graphics.Color
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import com.kostavukicevic.plants.LocalBoris
import com.kostavukicevic.plants.R
import com.kostavukicevic.plants.ui.theme.OvergrownTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode
import kotlin.random.Random

/** Boris's blink and sway: they run only where the app turns them on, follow the system scale, and rest on the still. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class BorisMotionTest {

    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(RegisterHostActivity()).around(compose)

    private fun animatorScale(scale: Float) {
        Settings.Global.putFloat(compose.activity.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, scale)
    }

    /** Shows the moving front pose on a paused clock and returns the state it drives. */
    private fun pausedFront(motion: Boolean): BorisMotionState {
        val state = BorisMotionState(Random(7))
        compose.mainClock.autoAdvance = false
        compose.setContent {
            CompositionLocalProvider(LocalBoris provides true, LocalBorisMotion provides motion) {
                OvergrownTheme { BorisMotionPose(R.drawable.boris_front, Modifier.size(44.dp), state) }
            }
        }
        return state
    }

    private class Seen(val swayMoved: Boolean, val lowestBlink: Float)

    /** Steps the paused clock frame by frame past the longest blink gap plus one blink, noting what Boris did. */
    private fun watch(state: BorisMotionState): Seen {
        var swayMoved = false
        var lowestBlink = state.blink.floatValue
        val frames = ((BLINK_GAP_MAX_MS + 2 * BLINK_MS) / 16f).toInt() + 1
        repeat(frames) {
            compose.mainClock.advanceTimeBy(16)
            if (state.sway.floatValue != 0f) swayMoved = true
            lowestBlink = minOf(lowestBlink, state.blink.floatValue)
        }
        return Seen(swayMoved, lowestBlink)
    }

    @Test
    fun withMotionOnTheBodySwaysAndTheEyesBlinkWithinOneGap() {
        animatorScale(1f)
        val state = pausedFront(motion = true)
        val seen = watch(state)
        assertTrue("the sway never moved", seen.swayMoved)
        assertTrue("the eyes never reached a blink: ${seen.lowestBlink}", seen.lowestBlink <= 0.25f)
    }

    @Test
    fun withAnimationsOffTheArtStaysAtRest() {
        animatorScale(0f)
        val state = pausedFront(motion = true)
        val seen = watch(state)
        assertFalse("the sway moved with animations off", seen.swayMoved)
        assertEquals(1f, seen.lowestBlink, 0f)
    }

    @Test
    fun withoutTheAppTurningMotionOnTheArtStaysAtRest() {
        animatorScale(1f)
        val state = pausedFront(motion = false)
        val seen = watch(state)
        assertFalse("the sway moved without the app root's say-so", seen.swayMoved)
        assertEquals(1f, seen.lowestBlink, 0f)
    }

    @Test
    fun theSwayStaysWithinOneAndAHalfDegreesAndTheBlinkClosesToATenth() {
        val sway = (0..4000 step 10).map { swayDegrees(it.toFloat(), SWAY_PERIOD_MS) }
        assertEquals(SWAY_DEGREES, sway.max(), 0.01f)
        assertEquals(-SWAY_DEGREES, sway.min(), 0.01f)
        assertEquals(0f, swayDegrees(0f, SWAY_PERIOD_MS), 0f)
        assertEquals(1f, blinkScale(0f, BLINK_MS), 0f)
        assertEquals(BLINK_SCALE, blinkScale(BLINK_MS / 2, BLINK_MS), 0.001f)
        assertEquals(1f, blinkScale(BLINK_MS, BLINK_MS), 0f)
    }

    /** Draws the moving art with the given sway and blink beside the plain still, and returns both captures. */
    private fun sideBySide(id: Int, sway: Float, blink: Float): Pair<Bitmap, Bitmap> {
        val pivots = borisPivots(id)!!
        compose.setContent {
            OvergrownTheme {
                Row {
                    Box(Modifier.testTag("moving")) {
                        BorisMotionArt(id, pivots, { sway }, { blink }, Modifier.size(44.dp))
                    }
                    Box(Modifier.testTag("still")) { BorisPose(id, Modifier.size(44.dp)) }
                }
            }
        }
        return compose.onNodeWithTag("moving").captureToImage().asAndroidBitmap() to
            compose.onNodeWithTag("still").captureToImage().asAndroidBitmap()
    }

    @Test
    fun atRestTheMovingFrontPoseIsPixelForPixelTheStill() {
        val (moving, still) = sideBySide(R.drawable.boris_front, 0f, 1f)
        assertTrue(moving.sameAs(still))
    }

    @Test
    fun atRestTheMovingQuestionPoseIsPixelForPixelTheStill() {
        val (moving, still) = sideBySide(R.drawable.boris_question, 0f, 1f)
        assertTrue(moving.sameAs(still))
    }

    @Test
    fun atRestTheMovingExplainingPoseIsPixelForPixelTheStill() {
        val (moving, still) = sideBySide(R.drawable.boris_explaining, 0f, 1f)
        assertTrue(moving.sameAs(still))
    }

    @Test
    fun theExplainingFaceHasLevelEyesAndTheRightBrowRaised() {
        compose.setContent { OvergrownTheme { BorisPose(R.drawable.boris_explaining, Modifier.size(240.dp)) } }
        val bitmap = compose.onRoot().captureToImage().asAndroidBitmap()
        // The art is 720 units drawn at 240 px, so a unit is a third of a pixel.
        fun dark(x: Int, y: Int): Boolean {
            val c = bitmap.getPixel(x / 3, y / 3)
            return Color.red(c) < 70 && Color.green(c) < 70 && Color.blue(c) < 70
        }
        assertTrue("left eye", dark(301, 322))
        assertTrue("right eye level with the left", dark(412, 320))
        assertFalse("no right eye on the old low line", dark(412, 348))
        assertTrue("right brow raised", dark(410, 266))
    }

    @Test
    fun aSwayChangesTheDrawing() {
        val (swayed, still) = sideBySide(R.drawable.boris_front, SWAY_DEGREES, 1f)
        assertFalse("the sway groups are missing", swayed.sameAs(still))
    }

    @Test
    fun aBlinkChangesTheDrawing() {
        val (blinked, still) = sideBySide(R.drawable.boris_front, 0f, BLINK_SCALE)
        assertFalse("the blink group is missing", blinked.sameAs(still))
    }
}
