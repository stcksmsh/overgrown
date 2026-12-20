// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.ui

import androidx.annotation.DrawableRes
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsPropertyKey
import androidx.compose.ui.semantics.SemanticsPropertyReceiver
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.kostavukicevic.plants.R
import com.kostavukicevic.plants.data.AlertKind
import com.kostavukicevic.plants.ui.theme.Overgrown
import com.kostavukicevic.plants.ui.theme.Radius
import com.kostavukicevic.plants.ui.theme.Tints
import kotlinx.coroutines.flow.first

/** How long one pose takes to fade into the next. */
internal const val POSE_FADE_MS = 250f

/** The hop after an answer: up this far and back, over [HOP_MS]. */
internal val HOP_HEIGHT = 6.dp
internal const val HOP_MS = 300f

/** What was answered today across the plants: Watered, any answer (Watered or a soil check), and "Brought in". */
internal data class TodayAnswers(val watered: Boolean = false, val any: Boolean = false, val broughtIn: Boolean = false)

/**
 * Boris's pose in the Today header (D149), first match wins: a cold alert, then a bring-in answered today; heat,
 * wind, then heavy rain or waterlogging; a trip pausing today; anything due today; nothing left after a watering;
 * nothing left after any other answer; otherwise fine. [alerts] are the kinds of the alerts shown, [due] the plants
 * to water or check today. The app knows no winter rest, so the brief's dormancy rule is left out.
 */
@DrawableRes
internal fun borisPose(alerts: Collection<AlertKind>, paused: Boolean, due: Int, answers: TodayAnswers): Int = when {
    AlertKind.COLD in alerts -> R.drawable.boris_cold
    answers.broughtIn -> R.drawable.boris_brought_in
    AlertKind.HEAT in alerts -> R.drawable.boris_hot
    AlertKind.WIND in alerts -> R.drawable.boris_windy
    AlertKind.HEAVY_RAIN in alerts || AlertKind.WATERLOGGING in alerts -> R.drawable.boris_too_wet
    paused -> R.drawable.boris_asleep
    due > 0 -> R.drawable.boris_thirsty
    answers.watered -> R.drawable.boris_just_watered
    answers.any -> R.drawable.boris_all_done
    else -> R.drawable.boris_fine
}

/** [id] if it can move, else the front pose: a pose without pivots never reaches the motion code. */
@DrawableRes
internal fun drawablePose(@DrawableRes id: Int): Int = if (borisPivots(id) != null) id else R.drawable.boris_front

/** The pose the header draws, read by tests; not read by accessibility services, as Boris is decorative. */
internal val BorisPoseKey = SemanticsPropertyKey<Int>("BorisPose")
internal var SemanticsPropertyReceiver.borisPose by BorisPoseKey

/** Plays the hop on [hop], in dp: up and back, each half over half of [HOP_MS] times the animation [scale]. */
internal suspend fun hop(hop: Animatable<Float, *>, scale: Float) {
    val half = (HOP_MS / 2 * scale).toInt()
    hop.animateTo(-HOP_HEIGHT.value, tween(half))
    hop.animateTo(0f, tween(half))
}

/**
 * The pose [pose] to draw while [hopping] says whether a hop runs: a new pose waits for the hop to land, so an answer
 * reads as the hop, then the new pose. Without motion the pose is drawn as it is.
 */
@Composable
internal fun shownPose(@DrawableRes pose: Int, moves: Boolean, hopping: () -> Boolean): Int {
    var shown by remember { mutableIntStateOf(pose) }
    LaunchedEffect(pose, moves) {
        if (moves) snapshotFlow(hopping).first { !it }
        shown = pose
    }
    return if (moves) shown else pose
}

/**
 * Boris in the Today header: [pose], lifted by [lift] dp, fading into the next pose while he moves. On the dark
 * theme he sits on a moss-tint card, as his dark pot and ink marks vanish on the dark ground (D148.6); a card, not a
 * disc, so the props near the drawable's corners stay on it.
 */
@Composable
internal fun BorisDayMark(@DrawableRes pose: Int, moves: Boolean, scale: Float, lift: () -> Float = { 0f }) {
    val id = drawablePose(pose)
    val dark = Overgrown.colors.ground.luminance() < 0.5f
    Box(
        Modifier.fillMaxSize()
            .offset { IntOffset(0, lift().dp.roundToPx()) }
            .testTag(BORIS_MARK_TAG)
            .semantics { borisPose = id }
            .then(if (dark) Modifier.background(Tints.moss, RoundedCornerShape(Radius.card)) else Modifier),
    ) {
        if (moves) {
            Crossfade(id, animationSpec = tween((POSE_FADE_MS * scale).toInt()), label = "boris pose") {
                BorisMotionPose(it, Modifier.fillMaxSize())
            }
        } else {
            BorisMotionPose(id, Modifier.fillMaxSize())
        }
    }
}
