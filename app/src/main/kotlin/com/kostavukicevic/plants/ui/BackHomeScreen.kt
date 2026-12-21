// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import com.kostavukicevic.plants.R
import com.kostavukicevic.plants.Texts
import com.kostavukicevic.plants.data.PlantStatus
import com.kostavukicevic.plants.engine.Moisture
import com.kostavukicevic.plants.notify.WelcomeBack
import com.kostavukicevic.plants.ui.theme.Overgrown
import com.kostavukicevic.plants.ui.theme.Radius
import com.kostavukicevic.plants.ui.theme.Spacing
import com.kostavukicevic.plants.ui.theme.Type
import kotlinx.coroutines.launch

/**
 * At the top of Today on a trip's return day, and the day after, until "I'm back" (D164): Boris, how long the trip was
 * and how many of the plants that waited still need water, [onImBack] and, quietly, "Not yet" ([onNotYet]), which moves
 * the return. [need] counts those plants; with none, the weather reached some plants. [mark] is Boris, or the plain
 * voice's mark, at its size.
 */
@Composable
internal fun ReturnCard(back: WelcomeBack, need: Int, mark: @Composable () -> Unit, onImBack: () -> Unit, onNotYet: () -> Unit) {
    val ink = Overgrown.colors.ink
    Column(
        Modifier.fillMaxWidth().background(Overgrown.colors.surface, RoundedCornerShape(Radius.card))
            // "Not yet" closes the card with its 48 dp touch target's slack under the word already (as "Why?", D160).
            .padding(start = Spacing.cardPadding, top = Spacing.cardPadding, end = Spacing.cardPadding, bottom = Spacing.cardPadding - Spacing.grid * 3),
        verticalArrangement = Arrangement.spacedBy(Spacing.cardGap),
    ) {
        val texts = @Composable {
            Text(pluralStringResource(R.plurals.back_title, back.nights, back.nights), Modifier.semantics { heading() }, style = Type.cardTitle, color = ink)
            Text(
                if (need > 0) pluralStringResource(R.plurals.back_need, need, need) else stringResource(R.string.back_weather_only),
                style = Type.body,
                color = ink,
            )
        }
        // As over Today's top card: beside Boris at a large font the lines are a word or two wide, so they go under him.
        if (LocalDensity.current.fontScale >= STACK_FONT_SCALE) {
            mark()
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.grid)) { texts() }
        } else {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.grid * 3)) {
                mark()
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Spacing.grid)) { texts() }
            }
        }
        PrimaryButton(stringResource(R.string.away_im_back), onImBack, Modifier.fillMaxWidth())
        TextAction(stringResource(R.string.back_not_yet), onNotYet, color = ink)
    }
}

/**
 * Back home (D164), after "I'm back": each plant that waited and still needs water, longest wait first, as its card on
 * Today with the day it waited from, then the weather the outdoor plants had while away. A card goes once answered, as
 * on Today. [onDone] goes back to Today; so does answering the last card when no weather line is left to read.
 */
@Composable
internal fun BackHomeScreen(onBack: () -> Unit, onPlant: (Long) -> Unit) {
    val g = rememberGraph()
    val tick = changeTick()
    val read by produceState<Pair<WelcomeBack?, List<PlantStatus>>?>(null, tick) { value = g.homecoming.welcome() to g.garden.statuses() }
    // Recording reloads this screen in place, in the app's scope, so leaving does not cancel it.
    fun act(block: suspend () -> Unit) = g.scope.launch { block(); g.scheduler.reschedule(); g.changed() }
    BackHomePage(onBack) {
        val (back, statuses) = read ?: return@BackHomePage
        BackHomeContent(
            back,
            statuses,
            onPlant = onPlant,
            onWatered = { s, ran -> act { waterFromToday(g.garden, s.plant, ran) } },
            onAnswer = { s, m -> act { g.garden.checkIn(s.plant.id, m.name) } },
            onTakenOut = { s -> act { g.garden.takenOut(s.plant.id) } },
            onDone = onBack,
        )
    }
}

/** Back home's page: its title and the top bar's Back; the screenshots draw it too. */
@Composable
internal fun BackHomePage(onBack: () -> Unit, content: @Composable () -> Unit) =
    Page(title = stringResource(R.string.back_home), onBack = onBack) { content() }

/** Back home's cards, weather lines and Done, from [back] and today's [statuses]; [back] is null once the trip is past. */
@Composable
internal fun BackHomeContent(
    back: WelcomeBack?,
    statuses: List<PlantStatus>,
    onPlant: (Long) -> Unit,
    onWatered: (PlantStatus, ranOutOfBottom: Boolean) -> Unit,
    onAnswer: (PlantStatus, Moisture) -> Unit,
    onTakenOut: (PlantStatus) -> Unit,
    onDone: () -> Unit,
) {
    val c = LocalContext.current
    // Those still asked for on Today, the same water and soil asks; any other plant was seen to already.
    val due = homeAsks(statuses, emptyList()).mapNotNull { (it as? HomeAsk.Water)?.status ?: (it as? HomeAsk.Check)?.status }.associateBy { it.plant.id }
    val cards = back?.waited.orEmpty().mapNotNull { w -> due[w.plant.id]?.let { w to it } }
    val weather = back?.weather.orEmpty()
    // Answering the last card leaves for Today when nothing else is here to read.
    var had by remember { mutableStateOf(false) }
    LaunchedEffect(cards.isEmpty()) {
        if (cards.isNotEmpty()) had = true else if (had && weather.isEmpty()) onDone()
    }
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.cardGap)) {
        // Weekdays counted from the leave day, so each day of the trip's first week reads as its name.
        for ((w, s) in cards) ActionCard(
            s,
            onOpen = { onPlant(s.plant.id) },
            onWatered = { onWatered(s, it) },
            onAnswer = { onAnswer(s, it) },
            onTakenOut = { onTakenOut(s) },
            // A plant that came due on the return day or after did not wait: no line.
            dueSince = w.since.takeIf { it < back!!.trip.back }?.let { stringResource(R.string.back_due_since, Texts.day(c, it, back!!.trip.leave)) },
        )
        if (back != null && weather.isNotEmpty()) {
            Column(
                Modifier.fillMaxWidth().background(Overgrown.colors.surface, RoundedCornerShape(Radius.card))
                    // The lines' own padding makes up the card's padding above and below them.
                    .padding(horizontal = Spacing.cardPadding),
            ) {
                // A past event has no "what to do" page, so a line opens its first plant.
                for (e in weather) {
                    OpenLine(stringResource(R.string.back_weather, Texts.eventWhat(c, e, back.trip.leave), Texts.eventPlants(c, e))) { onPlant(e.plants.first().id) }
                }
            }
        }
        Box(Modifier.padding(top = Spacing.grid * 2)) {
            PrimaryButton(stringResource(R.string.back_done), onDone, Modifier.fillMaxWidth())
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
        .padding(vertical = Spacing.grid * 3).wrapContentHeight(),
    style = Type.body,
    color = Overgrown.colors.ink,
)
