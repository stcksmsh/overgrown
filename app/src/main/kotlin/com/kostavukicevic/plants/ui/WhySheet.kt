// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import com.kostavukicevic.plants.LocalBoris
import com.kostavukicevic.plants.R
import com.kostavukicevic.plants.Texts
import com.kostavukicevic.plants.engine.Coefficients
import com.kostavukicevic.plants.engine.PromptReason
import com.kostavukicevic.plants.ui.theme.Overgrown
import com.kostavukicevic.plants.ui.theme.Spacing
import com.kostavukicevic.plants.ui.theme.Type
import com.kostavukicevic.plants.voicedPlural
import com.kostavukicevic.plants.voicedResource
import kotlinx.datetime.LocalDate

/**
 * "Why?" on a card, in the card's text colour, and the sheet it opens. [spoken] names the card for TalkBack
 * ("Why check the soil of Basil"), since several cards can show at once. No floating bubble: the sheet opens only
 * from this button (D114). [flushStart] pulls the word back over the button's start padding, so it lines up with
 * the start edge of buttons stacked above it (D119); the touch target keeps its size.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun WhyButton(spoken: String, color: Color, flushStart: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    // Keyed on the card's name: when Today's cards change, an open sheet closes rather than showing on another card.
    var open by rememberSaveable(spoken) { mutableStateOf(false) }
    // The button keeps its own semantics, so it stays a separate TalkBack stop inside a tappable card; only its words
    // are replaced, by the name of what it explains.
    val direction = LocalLayoutDirection.current
    val startPad = ButtonDefaults.TextButtonContentPadding.calculateStartPadding(direction)
    val endPad = ButtonDefaults.TextButtonContentPadding.calculateEndPadding(direction)
    val shift = if (flushStart) Modifier.offset(x = -startPad) else Modifier
    // Filling the button's minimum content width keeps a short word at the padding's start instead of centred in it.
    val fill = if (flushStart) Modifier.widthIn(min = ButtonDefaults.MinWidth - startPad - endPad) else Modifier
    TextButton(onClick = { open = true }, modifier = shift.heightIn(min = Spacing.minTouchTarget)) {
        Text(stringResource(R.string.why_button), fill.clearAndSetSemantics { contentDescription = spoken }, style = Type.label, color = color)
    }
    if (!open) return
    val sheet = rememberBottomSheetState(initialValue = SheetValue.Hidden, enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded))
    ModalBottomSheet(onDismissRequest = { open = false }, sheetState = sheet, containerColor = Overgrown.colors.ground) {
        WhyContent(content)
    }
}

/** Test tag of the pose beside a Why heading. */
internal const val WHY_POSE_TAG = "why-pose"

/** The size of the pose beside a Why heading: fixed in dp, so it does not grow with the font scale and crowd the heading. */
private val WHY_POSE = 40.dp

/** A Why sheet's body: [content], which starts with its [WhyHeading], on the ground colour. */
@Composable
internal fun WhyContent(content: @Composable ColumnScope.() -> Unit) {
    // Scrolls at large text sizes.
    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
            .padding(start = Spacing.screen, end = Spacing.screen, bottom = Spacing.screen),
        verticalArrangement = Arrangement.spacedBy(Spacing.grid * 3),
    ) {
        content()
    }
}

/**
 * The heading of a Why sheet. In the Boris voice the Boris [pose] sits beside it, chosen by the Why that follows;
 * the plain voice has no pose.
 */
@Composable
private fun WhyHeading(@DrawableRes pose: Int) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.grid * 3)) {
        Text(stringResource(R.string.help_why), Modifier.weight(1f).semantics { heading() }, style = Type.cardTitle, color = Overgrown.colors.ink)
        if (LocalBoris.current) BorisMotionPose(pose, Modifier.size(WHY_POSE).testTag(WHY_POSE_TAG))
    }
}

/**
 * Why a soil check was asked for, by the engine's [reason]: a first line in the chosen voice, then what the app
 * does, plain in both voices. The lines describe the engine (Engine.recommend), never the plant: no care advice.
 */
@Composable
internal fun SoilWhy(reason: PromptReason) {
    WhyHeading(R.drawable.boris_question)
    val ink = Overgrown.colors.ink
    val lead = when (reason) {
        PromptReason.UNCERTAIN -> voicedResource(R.string.why_soil_uncertain)
        PromptReason.DRY_BY_MODEL -> voicedResource(R.string.why_soil_winter)
        PromptReason.WINTER_FLOOR -> voicedPlural(R.plurals.why_soil_floor, Coefficients.WINTER_FLOOR_DAYS, Coefficients.WINTER_FLOOR_DAYS)
    }
    val detail = when (reason) {
        PromptReason.UNCERTAIN -> stringResource(R.string.why_soil_uncertain_detail)
        PromptReason.DRY_BY_MODEL -> stringResource(R.string.why_soil_winter_detail)
        PromptReason.WINTER_FLOOR -> pluralStringResource(R.plurals.why_soil_floor_detail, Coefficients.WINTER_FLOOR_DAYS, Coefficients.WINTER_FLOOR_DAYS)
    }
    Text(lead, style = Type.label, color = ink)
    Text(detail, style = Type.body, color = ink)
}

/**
 * Why a plant is asked to come in: the event in one line, then the sourced Why line of its "What to do" page. Plain
 * in both voices: cold damage is safety text (D52 rule 7), and the page already says it the same way.
 */
@Composable
internal fun BringInWhy(b: BringIn, today: LocalDate) {
    WhyHeading(R.drawable.boris_explaining)
    val ink = Overgrown.colors.ink
    Text(Texts.eventWhat(LocalContext.current, b.event, today), style = Type.label, color = ink)
    Text(stringResource(helpWhy(b.event.severity)), style = Type.body, color = ink)
}
