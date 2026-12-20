// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.ui

import android.content.Context
import android.provider.Settings
import androidx.annotation.DrawableRes
import androidx.compose.animation.core.withInfiniteAnimationFrameNanos
import androidx.compose.foundation.Image
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.Group
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.Path
import androidx.compose.ui.graphics.vector.VectorComposable
import androidx.compose.ui.graphics.vector.VectorGroup
import androidx.compose.ui.graphics.vector.VectorPath
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.vectorResource
import com.kostavukicevic.plants.R
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.random.Random

/**
 * Whether Boris may move. Off by default, so previews, goldens and existing tests draw the exact
 * still and do not depend on animation timing; only the real app root turns it on, and only while
 * system animations are on.
 */
val LocalBorisMotion = staticCompositionLocalOf { false }

/** Where a pose's eyes sit and where its body meets the pot, in the drawable's 720-unit viewport. */
internal data class BorisPivots(val eyeY: Float, val potTop: Float, val potCx: Float)

internal fun borisPivots(@DrawableRes id: Int): BorisPivots? = when (id) {
    R.drawable.boris_front -> BorisPivots(eyeY = 317f, potTop = 541f, potCx = 366f)
    R.drawable.boris_question -> BorisPivots(eyeY = 306f, potTop = 529f, potCx = 310f)
    R.drawable.boris_explaining -> BorisPivots(eyeY = 321f, potTop = 541f, potCx = 366f)
    // The state poses drawn from the sheet keep the front pose's pot, so they share its pot pivots.
    R.drawable.boris_fine -> BorisPivots(eyeY = 312f, potTop = 541f, potCx = 366f)
    R.drawable.boris_thirsty -> BorisPivots(eyeY = 316f, potTop = 541f, potCx = 366f)
    R.drawable.boris_too_wet -> BorisPivots(eyeY = 314f, potTop = 541f, potCx = 366f)
    R.drawable.boris_just_watered -> BorisPivots(eyeY = 312f, potTop = 541f, potCx = 366f)
    R.drawable.boris_cold -> BorisPivots(eyeY = 310f, potTop = 541f, potCx = 366f)
    R.drawable.boris_hot -> BorisPivots(eyeY = 310f, potTop = 541f, potCx = 366f)
    R.drawable.boris_windy -> BorisPivots(eyeY = 312f, potTop = 541f, potCx = 366f)
    R.drawable.boris_asleep -> BorisPivots(eyeY = 316f, potTop = 541f, potCx = 366f)
    R.drawable.boris_brought_in -> BorisPivots(eyeY = 312f, potTop = 541f, potCx = 366f)
    R.drawable.boris_all_done -> BorisPivots(eyeY = 318f, potTop = 541f, potCx = 366f)
    else -> null
}

internal const val SWAY_DEGREES = 1.5f
internal const val SWAY_PERIOD_MS = 4000f
internal const val BLINK_MS = 150f
internal const val BLINK_SCALE = 0.1f
internal const val BLINK_GAP_MIN_MS = 3000f
internal const val BLINK_GAP_MAX_MS = 6000f

/** Groups in the boris_*.xml drawables that sway with the body; the pot's paths sit outside them. */
private val SWAY_GROUPS = setOf("sway_body_0", "sway_body_1", "sway_eyes")
private const val BLINK_GROUP = "blink"

/** The two moving values: body and eyes rotation in degrees, and the eyes' vertical scale. */
internal class BorisMotionState(val random: Random = Random.Default) {
    val sway = mutableFloatStateOf(0f)
    val blink = mutableFloatStateOf(1f)
}

/** Vertical eye scale [elapsedMs] into a blink of [durationMs]: down to [BLINK_SCALE] and back. */
internal fun blinkScale(elapsedMs: Float, durationMs: Float): Float {
    val p = (elapsedMs / durationMs).coerceIn(0f, 1f)
    val closed = 1f - abs(2f * p - 1f)
    return 1f - (1f - BLINK_SCALE) * closed
}

internal fun swayDegrees(elapsedMs: Float, periodMs: Float): Float =
    SWAY_DEGREES * sin(2.0 * PI * elapsedMs / periodMs).toFloat()

private fun animatorScale(context: Context): Float =
    Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)

/**
 * The system animation scale, which multiplies every Boris duration, while Boris may move; 0 when he may not:
 * without [LocalBorisMotion] or with animations off, he draws the still.
 */
@Composable
internal fun borisMotionScale(): Float = if (LocalBorisMotion.current) animatorScale(LocalContext.current) else 0f

/**
 * A Boris pose that sways and blinks while [LocalBorisMotion] is on and the system animation
 * scale is above zero; otherwise exactly [BorisPose]. The pot never moves. The scale is read at
 * each composition, and multiplies every duration.
 */
@Composable
internal fun BorisMotionPose(
    @DrawableRes id: Int,
    modifier: Modifier = Modifier,
    state: BorisMotionState = remember { BorisMotionState() },
) {
    val scale = borisMotionScale()
    val pivots = borisPivots(id)
    if (scale <= 0f || pivots == null) {
        BorisPose(id, modifier)
        return
    }
    LaunchedEffect(state, scale) { runBorisMotion(state, scale) }
    BorisMotionArt(id, pivots, { state.sway.floatValue }, { state.blink.floatValue }, modifier)
}

/** Drives [state] frame by frame until cancelled, then puts it back at rest. */
private suspend fun runBorisMotion(state: BorisMotionState, scale: Float) {
    val period = SWAY_PERIOD_MS * scale
    val blinkMs = BLINK_MS * scale
    fun gap() = (BLINK_GAP_MIN_MS + state.random.nextFloat() * (BLINK_GAP_MAX_MS - BLINK_GAP_MIN_MS)) * scale
    try {
        var start = -1L
        var blinkAt = gap()
        while (true) {
            withInfiniteAnimationFrameNanos { nanos ->
                if (start < 0) start = nanos
                val t = (nanos - start) / 1_000_000f
                state.sway.floatValue = swayDegrees(t, period)
                if (t >= blinkAt + blinkMs) {
                    state.blink.floatValue = 1f
                    blinkAt = t + gap()
                } else if (t >= blinkAt) {
                    state.blink.floatValue = blinkScale(t - blinkAt, blinkMs)
                }
            }
        }
    } finally {
        state.sway.floatValue = 0f
        state.blink.floatValue = 1f
    }
}

/**
 * The pose's vector with [sway] degrees of rotation about the pot top on its body and eye groups,
 * and [blink] as the eyes' vertical scale about the eye line. At sway 0 and blink 1 it draws the
 * same pixels as [BorisPose].
 */
@Composable
internal fun BorisMotionArt(
    @DrawableRes id: Int,
    pivots: BorisPivots,
    sway: () -> Float,
    blink: () -> Float,
    modifier: Modifier = Modifier,
) {
    val image = ImageVector.vectorResource(id)
    val painter = rememberVectorPainter(
        defaultWidth = image.defaultWidth,
        defaultHeight = image.defaultHeight,
        viewportWidth = image.viewportWidth,
        viewportHeight = image.viewportHeight,
        name = image.name,
        tintColor = image.tintColor,
        tintBlendMode = image.tintBlendMode,
        autoMirror = image.autoMirror,
    ) { _, _ -> MovingGroup(image.root, pivots, sway, blink) }
    Image(painter, contentDescription = null, modifier)
}

/** Re-emits [group] as written in the drawable, adding the motion to the named groups only. */
@Composable
@VectorComposable
private fun MovingGroup(group: VectorGroup, pivots: BorisPivots, sway: () -> Float, blink: () -> Float) {
    val swaying = group.name in SWAY_GROUPS
    val blinking = group.name == BLINK_GROUP
    Group(
        name = group.name,
        rotation = if (swaying) sway() else group.rotation,
        pivotX = if (swaying) pivots.potCx else group.pivotX,
        pivotY = when {
            swaying -> pivots.potTop
            blinking -> pivots.eyeY
            else -> group.pivotY
        },
        scaleX = group.scaleX,
        scaleY = if (blinking) blink() else group.scaleY,
        translationX = group.translationX,
        translationY = group.translationY,
        clipPathData = group.clipPathData,
    ) {
        for (node in group) {
            when (node) {
                is VectorGroup -> MovingGroup(node, pivots, sway, blink)
                is VectorPath -> Path(
                    pathData = node.pathData,
                    pathFillType = node.pathFillType,
                    name = node.name,
                    fill = node.fill,
                    fillAlpha = node.fillAlpha,
                    stroke = node.stroke,
                    strokeAlpha = node.strokeAlpha,
                    strokeLineWidth = node.strokeLineWidth,
                    strokeLineCap = node.strokeLineCap,
                    strokeLineJoin = node.strokeLineJoin,
                    strokeLineMiter = node.strokeLineMiter,
                    trimPathStart = node.trimPathStart,
                    trimPathEnd = node.trimPathEnd,
                    trimPathOffset = node.trimPathOffset,
                )
            }
        }
    }
}
