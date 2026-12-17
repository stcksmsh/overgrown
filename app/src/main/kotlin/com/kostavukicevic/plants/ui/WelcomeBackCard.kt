// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.geometry.Offset
import com.kostavukicevic.plants.R
import com.kostavukicevic.plants.Texts
import com.kostavukicevic.plants.notify.WelcomeBack
import com.kostavukicevic.plants.ui.theme.Overgrown
import com.kostavukicevic.plants.ui.theme.Radius
import com.kostavukicevic.plants.ui.theme.Spacing
import com.kostavukicevic.plants.ui.theme.Type

/**
 * "Welcome back" at the top of Today on a trip's return day: the plants whose watering waited, longest first, and
 * the weather the outdoor plants had while away. It tells rather than asks: each line opens its plant (a weather
 * line its first plant), where the usual actions are, and the close button hides the card for the day.
 */
@Composable
internal fun WelcomeBackCard(back: WelcomeBack, onPlant: (Long) -> Unit, onClose: () -> Unit) {
    val c = LocalContext.current
    val ink = Overgrown.colors.ink
    val close = stringResource(R.string.close)
    Column(
        Modifier.fillMaxWidth().background(Overgrown.colors.surface, RoundedCornerShape(Radius.card))
            // The lines' own padding makes up the rest of the card's padding below them.
            .padding(start = Spacing.cardPadding, end = Spacing.grid * 2, bottom = Spacing.grid),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                pluralStringResource(R.plurals.back_title, back.nights, back.nights),
                Modifier.weight(1f).padding(top = Spacing.grid * 2).semantics { heading() },
                style = Type.cardTitle,
                color = ink,
            )
            IconButton(onClick = onClose, modifier = Modifier.semantics { contentDescription = close }) { CloseMark(Overgrown.colors.muted) }
        }
        if (back.waited.isEmpty() && back.weather.isEmpty()) {
            Text(stringResource(R.string.back_nothing), Modifier.padding(top = Spacing.grid, bottom = Spacing.grid * 3), style = Type.body, color = Overgrown.colors.muted)
        }
        // Weekdays counted from the leave day, so each day of the trip's first week reads as its name.
        for (w in back.waited) {
            OpenLine(stringResource(R.string.back_due_since, w.plant.name, Texts.day(c, w.since, back.trip.leave))) { onPlant(w.plant.id) }
        }
        for (e in back.weather) {
            OpenLine(stringResource(R.string.back_weather, Texts.eventWhat(c, e, back.trip.leave), Texts.eventPlants(c, e))) { onPlant(e.plants.first().id) }
        }
    }
}

/**
 * A sentence that opens a page; it wraps at any font size, so it needs no separate large-text layout. Its padding
 * makes one line of body text a full touch target, so the space between lines stays the same at any font size.
 */
@Composable
private fun OpenLine(text: String, onOpen: () -> Unit) = Text(
    text,
    Modifier.fillMaxWidth().heightIn(min = Spacing.minTouchTarget)
        .clickable(onClickLabel = stringResource(R.string.help_open), role = Role.Button, onClick = onOpen)
        .padding(top = Spacing.grid * 3, bottom = Spacing.grid * 3, end = Spacing.grid * 2).wrapContentHeight(),
    style = Type.body,
    color = Overgrown.colors.ink,
)

/** A drawn cross the size of a label, as the check on "Before you go" is drawn: the app ships no icon font. */
@Composable
private fun CloseMark(color: Color) {
    Canvas(Modifier.size(with(LocalDensity.current) { Type.label.fontSize.toDp() })) {
        val w = size.width
        val stroke = w * 0.12f
        drawLine(color, Offset(w * 0.2f, w * 0.2f), Offset(w * 0.8f, w * 0.8f), stroke, StrokeCap.Round)
        drawLine(color, Offset(w * 0.8f, w * 0.2f), Offset(w * 0.2f, w * 0.8f), stroke, StrokeCap.Round)
    }
}
