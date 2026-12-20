// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.ui

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.VectorGroup
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import com.kostavukicevic.plants.R
import com.kostavukicevic.plants.ui.theme.OvergrownTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

/** Every Boris pose, in sheet order, with whether its eyes are open (and so blink). */
internal val BORIS_POSES = listOf(
    Triple("fine", R.drawable.boris_fine, true),
    Triple("thirsty", R.drawable.boris_thirsty, false),
    Triple("too_wet", R.drawable.boris_too_wet, true),
    Triple("just_watered", R.drawable.boris_just_watered, true),
    Triple("cold", R.drawable.boris_cold, false),
    Triple("hot", R.drawable.boris_hot, false),
    Triple("windy", R.drawable.boris_windy, false),
    Triple("asleep", R.drawable.boris_asleep, false),
    Triple("brought_in", R.drawable.boris_brought_in, true),
    Triple("question", R.drawable.boris_question, true),
    Triple("explaining", R.drawable.boris_explaining, true),
    Triple("all_done", R.drawable.boris_all_done, false),
)

/** The twelve poses: each draws, rests on its still about its own pivots, and has the groups Boris's motion needs. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class BorisPosesTest {

    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(RegisterHostActivity()).around(compose)

    private fun groupNames(group: VectorGroup): List<String> =
        listOf(group.name) + group.filterIsInstance<VectorGroup>().flatMap { groupNames(it) }

    private fun groupsOf(id: Int): List<String> {
        val activity = compose.activity
        return groupNames(ImageVector.vectorResource(activity.theme, activity.resources, id).root)
    }

    @Test
    fun everyPoseHasPivotsAndDrawsAtRestAsItsStill() {
        assertEquals(12, BORIS_POSES.size)
        val pivots = BORIS_POSES.map { (name, id, _) -> checkNotNull(borisPivots(id)) { "$name has no pivots" } }
        compose.setContent {
            OvergrownTheme {
                Column {
                    // Three pairs to a row, so every pose is on the test screen.
                    for (row in BORIS_POSES.zip(pivots).chunked(3)) {
                        Row {
                            for ((pose, pivot) in row) {
                                val (name, id, _) = pose
                                Box(Modifier.testTag("moving_$name")) { BorisMotionArt(id, pivot, { 0f }, { 1f }, Modifier.size(44.dp)) }
                                Box(Modifier.testTag("still_$name")) { BorisPose(id, Modifier.size(44.dp)) }
                            }
                        }
                    }
                }
            }
        }
        for ((name, _, _) in BORIS_POSES) {
            val moving = compose.onNodeWithTag("moving_$name").captureToImage().asAndroidBitmap()
            val still = compose.onNodeWithTag("still_$name").captureToImage().asAndroidBitmap()
            assertTrue("$name at rest differs from its still", moving.sameAs(still))
            val inked = (0 until still.width).sumOf { x -> (0 until still.height).count { y -> still.getPixel(x, y) ushr 24 != 0 } }
            assertTrue("$name draws almost nothing: $inked px", inked > still.width * still.height / 8)
        }
    }

    @Test
    fun everyPoseSwaysAndOnlyOpenEyesBlink() {
        for ((name, id, eyesOpen) in BORIS_POSES) {
            val groups = groupsOf(id)
            assertTrue("$name has no sway_body_0 group", "sway_body_0" in groups)
            assertTrue("$name has no sway_eyes group", "sway_eyes" in groups)
            assertEquals("$name: a blink group exactly when the eyes are open", eyesOpen, "blink" in groups)
        }
    }
}
