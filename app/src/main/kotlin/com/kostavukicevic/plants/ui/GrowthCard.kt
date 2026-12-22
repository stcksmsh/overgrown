// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.kostavukicevic.plants.R
import com.kostavukicevic.plants.data.PlantEntity
import com.kostavukicevic.plants.ui.theme.Overgrown
import com.kostavukicevic.plants.ui.theme.Radius
import com.kostavukicevic.plants.ui.theme.Spacing
import com.kostavukicevic.plants.ui.theme.StateBlock
import com.kostavukicevic.plants.ui.theme.Type
import kotlin.math.roundToInt

/** The ways to ask, until the owner picks one from captures. */
internal enum class GrowthVariant { TwoSteps, Widths, Words }

/** Within this of the widest plant the form takes, the suggestions go in single centimetres, so that three still fit. */
private const val NEAR_MAX_CM = 30

/**
 * Three widths a plant last [lastCm] wide may have grown to: about 10, 25 and 50 % more, less near [MAX_WIDTH_CM].
 * Rounded as a person says a width, to 1, 5 or 10 cm by its size, and each larger than the one before. Fewer than
 * three only where that many whole widths do not fit under [MAX_WIDTH_CM].
 */
internal fun widerThan(lastCm: Double): List<Int> {
    val most = minOf(lastCm / 2, MAX_WIDTH_CM - lastCm)
    var previous = lastCm
    return listOf(0.2, 0.5, 1.0).map { share ->
        val width = lastCm + most * share
        val step = if (width < 30 || MAX_WIDTH_CM - lastCm < NEAR_MAX_CM) 1 else if (width < 100) 5 else 10
        var rounded = (width / step).roundToInt() * step
        while (rounded <= previous) rounded += step
        previous = rounded.toDouble()
        rounded
    }.filter { it <= MAX_WIDTH_CM }
}

/**
 * Asks whether [plant] has grown, as [variant] asks it. [onAnswer] gets its width now in cm, the last one unchanged for
 * "Same size". Once the app has stored that, [saved] is the width and the card says so, with Undo and a photo to add.
 */
@Composable
internal fun GrowthCard(
    variant: GrowthVariant,
    plant: PlantEntity,
    saved: Double?,
    onAnswer: (Double) -> Unit,
    onNotNow: () -> Unit,
    onUndo: () -> Unit,
    onPhoto: () -> Unit,
) {
    val ink = Overgrown.colors.ink
    Column(
        Modifier.fillMaxWidth().background(Overgrown.colors.surface, RoundedCornerShape(Radius.card))
            // The text actions that close the card have their touch target's slack under the words already.
            .padding(start = Spacing.cardPadding, top = Spacing.cardPadding, end = Spacing.cardPadding, bottom = Spacing.grid),
        verticalArrangement = Arrangement.spacedBy(Spacing.grid * 2),
    ) {
        if (saved != null) {
            Text(stringResource(R.string.growth_saved, cm(saved)), style = Type.body, color = ink)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.grid * 3)) {
                TextAction(stringResource(R.string.undo), onUndo, color = ink)
                TextAction(stringResource(R.string.growth_add_photo), onPhoto, color = ink)
            }
            return@Column
        }
        BesideOrUnder(Modifier.padding(bottom = Spacing.grid), under = Spacing.grid * 2, main = {
            Column(Modifier.padding(end = Spacing.grid * 3), verticalArrangement = Arrangement.spacedBy(Spacing.grid / 2)) {
                Text(
                    stringResource(R.string.growth_title, plant.name),
                    Modifier.semantics { heading() },
                    style = Type.cardTitle,
                    color = ink,
                    autoSize = WholeWords(Type.cardTitle.fontSize),
                )
                Text(stringResource(R.string.growth_last_width, cm(plant.canopyWidthCm)), style = Type.body, color = ink)
            }
        }) {
            PlantIcon(plant, StateBlock.Moss.text, Spacing.grid * 12, glyphSize = Spacing.grid * 8, chip = StateBlock.Moss.fill)
        }
        when (variant) {
            GrowthVariant.TwoSteps -> GrowthTwoSteps(plant, onAnswer, onNotNow)
            GrowthVariant.Widths -> GrowthWidths(plant, onAnswer, onNotNow)
            GrowthVariant.Words -> GrowthWords(plant, onAnswer, onNotNow)
        }
    }
}

/** Variant A: first whether it has grown, then how wide it is now. */
@Composable
private fun GrowthTwoSteps(plant: PlantEntity, onAnswer: (Double) -> Unit, onNotNow: () -> Unit) {
    var grown by rememberSaveable(plant.id) { mutableStateOf(false) }
    AnswerRows {
        if (grown) {
            for (w in widerThan(plant.canopyWidthCm)) WidthButton(w, onAnswer)
        } else {
            AnswerButton(stringResource(R.string.growth_same_size), { onAnswer(plant.canopyWidthCm) })
            AnswerButton(stringResource(R.string.growth_has_grown), { grown = true })
        }
    }
    GrowthActions(plant, otherWidth = grown, onAnswer, onNotNow)
}

/** Variant B: the last width and the wider ones at once. */
@Composable
private fun GrowthWidths(plant: PlantEntity, onAnswer: (Double) -> Unit, onNotNow: () -> Unit) {
    val last = cm(plant.canopyWidthCm)
    // In pairs, so that four too wide for one row go two and two, not three and one.
    EvenRows(2) {
        for (pair in (listOf(null) + widerThan(plant.canopyWidthCm)).chunked(2)) {
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.grid * 2)) {
                for (w in pair) {
                    val share = Modifier.weight(1f).fillMaxHeight()
                    if (w != null) {
                        WidthButton(w, onAnswer, share)
                    } else {
                        AnswerButton(
                            stringResource(R.string.growth_same), { onAnswer(plant.canopyWidthCm) }, share,
                            width = stringResource(R.string.growth_width, last), spoken = stringResource(R.string.growth_same_spoken, last),
                        )
                    }
                }
            }
        }
    }
    GrowthActions(plant, otherWidth = true, onAnswer, onNotNow)
}

/** Variant C: words, each with the width it stands for. */
@Composable
private fun GrowthWords(plant: PlantEntity, onAnswer: (Double) -> Unit, onNotNow: () -> Unit) {
    val wider = widerThan(plant.canopyWidthCm)
    AnswerRows {
        AnswerButton(stringResource(R.string.growth_same_size), { onAnswer(plant.canopyWidthCm) }, width = stringResource(R.string.growth_width, cm(plant.canopyWidthCm)))
        // One width left under the largest the form takes is "a little": two buttons for it would say the same.
        for ((label, w) in listOf(R.string.growth_little_wider to wider.firstOrNull(), R.string.growth_lot_wider to wider.drop(1).lastOrNull())) {
            if (w != null) AnswerButton(stringResource(label), { onAnswer(w.toDouble()) }, width = stringResource(R.string.growth_width, w.toString()))
        }
    }
    GrowthActions(plant, otherWidth = false, onAnswer, onNotNow)
}

/** The card's last row: "Not now" and, with [otherWidth], "Other width", which opens a number field over the row. */
@Composable
private fun GrowthActions(plant: PlantEntity, otherWidth: Boolean, onAnswer: (Double) -> Unit, onNotNow: () -> Unit) {
    var typing by rememberSaveable(plant.id) { mutableStateOf(false) }
    var typed by rememberSaveable(plant.id) { mutableStateOf("") }
    var refused by rememberSaveable(plant.id) { mutableStateOf(false) }
    val save = {
        val w = width(typed)
        refused = w == null
        if (w != null) onAnswer(w)
    }
    if (typing) {
        val focus = remember { FocusRequester() }
        LaunchedEffect(Unit) { focus.requestFocus() }
        OutlinedTextField(
            typed, { typed = it; refused = false },
            Modifier.fillMaxWidth().focusRequester(focus),
            label = { Text(stringResource(R.string.growth_width_now)) },
            isError = refused,
            supportingText = if (refused) { { Text(stringResource(R.string.wizard_width_invalid)) } } else null,
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { save() }),
        )
    }
    FlowRow(
        // "Save" has an outline, so it keeps the card's padding under it.
        if (typing) Modifier.padding(bottom = Spacing.cardPadding - Spacing.grid) else Modifier,
        horizontalArrangement = Arrangement.spacedBy(Spacing.grid * 3), itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        if (typing) {
            AnswerButton(stringResource(R.string.save), save)
        } else if (otherWidth) {
            TextAction(stringResource(R.string.growth_other_width), { typing = true }, color = Overgrown.colors.ink)
        }
        TextAction(stringResource(R.string.growth_not_now), onNotNow, color = Overgrown.colors.ink)
    }
}

/** An answer that is only a width. */
@Composable
private fun WidthButton(widthCm: Int, onAnswer: (Double) -> Unit, modifier: Modifier = Modifier) = AnswerButton(
    stringResource(R.string.growth_width, widthCm.toString()), { onAnswer(widthCm.toDouble()) }, modifier,
    spoken = stringResource(R.string.growth_width_spoken, widthCm.toString()),
)

/** A secondary button on surface, with the [width] the answer stands for under its [label]. TalkBack reads [spoken] in their place. */
@Composable
private fun AnswerButton(label: String, onClick: () -> Unit, modifier: Modifier = Modifier, width: String? = null, spoken: String? = null) = OutlinedButton(
    onClick = onClick,
    modifier = modifier.heightIn(min = Spacing.buttonHeight).semantics { spoken?.let { contentDescription = it } },
    shape = RoundedCornerShape(Radius.button),
    border = BorderStroke(1.dp, Overgrown.colors.outline),
    colors = ButtonDefaults.outlinedButtonColors(containerColor = Overgrown.colors.surface, contentColor = Overgrown.colors.ink),
    contentPadding = PaddingValues(horizontal = Spacing.grid * 2, vertical = Spacing.grid * 2),
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(label, style = Type.label, textAlign = TextAlign.Center)
        width?.let { Text(it, style = Type.secondary, textAlign = TextAlign.Center) }
    }
}

/** A width as the app's locale writes it. */
@Composable
private fun cm(x: Double): String = oneDecimal(x, LocalConfiguration.current.locales[0])
