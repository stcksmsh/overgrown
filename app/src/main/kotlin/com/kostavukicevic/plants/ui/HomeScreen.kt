// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.ui

import android.content.Context
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsPropertyKey
import androidx.compose.ui.semantics.SemanticsPropertyReceiver
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.kostavukicevic.plants.LocalBoris
import com.kostavukicevic.plants.R
import com.kostavukicevic.plants.Texts
import com.kostavukicevic.plants.Voice
import com.kostavukicevic.plants.data.AlertEvent
import com.kostavukicevic.plants.data.AwayPeriod
import com.kostavukicevic.plants.data.BeforeYouGo
import com.kostavukicevic.plants.data.ColdStay
import com.kostavukicevic.plants.data.PlantEntity
import com.kostavukicevic.plants.data.PlantStatus
import com.kostavukicevic.plants.data.isPrompt
import com.kostavukicevic.plants.engine.Action
import com.kostavukicevic.plants.engine.Moisture
import com.kostavukicevic.plants.notify.WelcomeBack
import com.kostavukicevic.plants.ui.theme.Overgrown
import com.kostavukicevic.plants.ui.theme.Radius
import com.kostavukicevic.plants.ui.theme.Spacing
import com.kostavukicevic.plants.ui.theme.Type
import com.kostavukicevic.plants.voicedPlural
import com.kostavukicevic.plants.voicedResource
import com.kostavukicevic.plants.weather.MetNorway
import com.kostavukicevic.plants.weather.OpenMeteo
import kotlin.time.Clock
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.plus

/** Boris's mark when he wants something (D131: the owner's pick from captures); his row grows with his line. */
internal val BIG_BORIS_MARK = 144.dp

/** The search field shows only when more plants than this are resting as tiles. */
internal const val HOME_SEARCH_THRESHOLD = 8

internal const val HOME_BORIS_BLOCK_TAG = "home-boris-block"

/** Something Boris wants done now, most urgent first. */
internal sealed interface HomeAsk {
    data class Alert(val event: AlertEvent) : HomeAsk
    data class Water(val status: PlantStatus) : HomeAsk
    data class Check(val status: PlantStatus) : HomeAsk
}

internal enum class BorisSize { Compact, Big }

/** What a tap on Boris does. */
internal sealed interface HomeTap {
    data class Plant(val id: Long) : HomeTap
    data class Event(val event: AlertEvent) : HomeTap
}

/**
 * The asks, most urgent first: weather alerts (a frost can kill tonight), then
 * plants to water, then soil checks. Answered alerts are already filtered out
 * by the caller, the same way Today hides them.
 */
internal fun homeAsks(list: List<PlantStatus>, events: List<AlertEvent>): List<HomeAsk> =
    events.map { HomeAsk.Alert(it) } +
        list.filter { it.today is Action.WaterNow || it.today is Action.RepotOrWaterDaily }.map { HomeAsk.Water(it) } +
        list.filter { it.today is Action.CheckSoil }.map { HomeAsk.Check(it) }

/**
 * The line over the top card when an alert leads: what the weather does, then how many plants all [alerts] name, so it
 * sums the alert cards up instead of repeating the first one's advice. [alerts] in ask order, the most urgent first.
 */
internal fun alertSummary(c: Context, alerts: List<AlertEvent>, today: LocalDate, boris: Boolean): String {
    val plants = alerts.flatMap { e -> e.plants.map { it.id } }.distinct().size
    return Voice.plural(c.resources, boris, R.plurals.home_ask_alert, plants, Texts.eventWhat(c, alerts.first(), today), plants)
}

/** From this font scale the header line goes under the mark: beside it, the line is a word or two wide. */
internal const val STACK_FONT_SCALE = 1.3f

/** Big while anything is asked, compact once it is done or answered. */
internal fun borisSize(asks: List<HomeAsk>): BorisSize = if (asks.isEmpty()) BorisSize.Compact else BorisSize.Big

internal fun homeTap(top: HomeAsk): HomeTap = when (top) {
    is HomeAsk.Alert -> HomeTap.Event(top.event)
    is HomeAsk.Water -> HomeTap.Plant(top.status.plant.id)
    is HomeAsk.Check -> HomeTap.Plant(top.status.plant.id)
}

/**
 * One home screen (D128): Boris on top, the asks under him, every other
 * plant as a tile. [notices] (away, before you go, reminders
 * off) sit under Boris; [prompts] (bring in, take out) sit right under the
 * alerts they answer and above the water and soil asks (D110). While a trip
 * pauses today, until [back], the water and soil asks give way to
 * [WaitingLine] (D147) and the due plants keep their tiles, which say they
 * wait, and sit on [back] in Boris's week; alerts stay. The plants
 * [beforeYouGo] lists are not waiting, as that card already asks for them;
 * their tiles point at it. In Boris's voice his pose follows the day (D149) from the alerts, the trip, what is
 * due and [answers]; while he moves he hops after Watered and after the last answer of the day. On the return from
 * a trip, until "I'm back" ([returning], D164), [ReturnCard] takes Boris's place on top and every plant that needs water
 * is held as while away: no card, their tiles say they wait.
 * [growth], the growth question (D173), is under every ask and is none itself: Boris does not count it. A trip that
 * pauses today and a return before "I'm back" hide it.
 */
@Composable
internal fun HomeContent(
    list: List<PlantStatus>,
    today: LocalDate,
    events: List<AlertEvent>,
    onPlant: (Long) -> Unit,
    onAdd: () -> Unit,
    onWatered: (PlantStatus, ranOutOfBottom: Boolean) -> Unit,
    onAnswer: (PlantStatus, Moisture) -> Unit,
    onTakenOut: (PlantStatus) -> Unit = {},
    onDone: (AlertEvent) -> Unit = {},
    onDismiss: (AlertEvent) -> Unit = {},
    onOpen: (AlertEvent) -> Unit = {},
    notices: @Composable () -> Unit = {},
    prompts: @Composable () -> Unit = {},
    back: LocalDate? = null,
    beforeYouGo: Set<Long> = emptySet(),
    answers: TodayAnswers = TodayAnswers(),
    returning: WelcomeBack? = null,
    onImBack: () -> Unit = {},
    onNotYet: () -> Unit = {},
    growth: @Composable () -> Unit = {},
    weather: @Composable () -> Unit,
) {
    if (list.isEmpty()) {
        // No Boris without plants, so nothing to keep the notices under.
        notices()
        EmptyToday(onAdd)
        return
    }
    val c = LocalContext.current
    val all = homeAsks(list, events)
    val due = all.mapNotNull { (it as? HomeAsk.Water)?.status ?: (it as? HomeAsk.Check)?.status }
    val paused = back != null
    val held = returning?.waited.orEmpty().map { it.plant.id }.toSet()
    val asks = if (paused) all.filterIsInstance<HomeAsk.Alert>() else all.filterNot { a -> homeTap(a).let { it is HomeTap.Plant && it.id in held } }
    val asked = if (paused) emptySet() else due.map { it.plant.id }.toSet() - held
    val resting = list.filter { it.plant.id !in asked }
    val waiting = if (paused) due.map { it.plant.id }.toSet() - beforeYouGo else due.map { it.plant.id }.toSet() intersect held
    val listed = if (paused) due.map { it.plant.id }.toSet() intersect beforeYouGo else emptySet()
    var query by rememberSaveable { mutableStateOf("") }
    val boris = LocalBoris.current
    val scale = if (boris) borisMotionScale() else 0f
    val moves = scale > 0f
    // Held here, not in a header, so a hop and the pose after it carry over when an answer turns the big header compact.
    val lift = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    fun hopNow() {
        if (moves) scope.launch { hop(lift, scale) }
    }
    // The last due plant when a soil answer was given; the hop waits for what is due after it, as the answer may turn a Check into a Water ask.
    // Per day, so an answer from yesterday cannot hop today.
    var lastAsked by remember(today) { mutableStateOf<List<PlantStatus>?>(null) }
    // Before shownPose's effect, so the lift is running when it looks and the new pose waits for the hop.
    LaunchedEffect(due) {
        // Kept through a changed but non-empty due: an answer can update the status in two steps, and the hop is
        // for the step that leaves nothing due.
        if (lastAsked != null && due.isEmpty()) {
            lastAsked = null
            if (moves) hop(lift, scale)
        }
    }
    val pose = if (boris) shownPose(borisPose(events.map { it.kind }, paused, due.size, answers), moves) { lift.isRunning } else 0

    @Composable
    fun Mark() = BorisDayMark(pose, moves, scale) { lift.value }

    fun watered(s: PlantStatus, ran: Boolean) {
        lastAsked = null
        hopNow()
        onWatered(s, ran)
    }

    fun answered(s: PlantStatus, m: Moisture) {
        lastAsked = if (due.size == 1) due else null
        onAnswer(s, m)
    }

    @Composable
    fun AskCard(a: HomeAsk) = when (a) {
        is HomeAsk.Alert -> AlertCard(a.event, today, onDone = { onDone(a.event) }, onDismiss = { onDismiss(a.event) }, onOpen = { onOpen(a.event) })
        is HomeAsk.Water -> ActionCard(a.status, onOpen = { onPlant(a.status.plant.id) }, onWatered = { watered(a.status, it) }, onAnswer = { answered(a.status, it) }, onTakenOut = { onTakenOut(a.status) })
        is HomeAsk.Check -> ActionCard(a.status, onOpen = { onPlant(a.status.plant.id) }, onWatered = { watered(a.status, it) }, onAnswer = { answered(a.status, it) }, onTakenOut = { onTakenOut(a.status) })
    }

    Column(verticalArrangement = Arrangement.spacedBy(Spacing.cardGap)) {
        if (returning != null) {
            ReturnCard(returning, waiting.size, mark = { Box(Modifier.size(if (boris) BIG_BORIS_MARK else APP_MARK)) { if (boris) Mark() else AppMark() } }, onImBack, onNotYet)
        } else when (borisSize(asks)) {
            // Compact means nothing is asked, and an alert is an ask, so there is never a weather note here.
            // The waiting plants are not today's to-dos: the week has them on the return day.
            BorisSize.Compact -> BorisHeader(list, events, today, onPlant, waiting, back ?: today, mark = { if (boris) Mark() else AppMark() })
            BorisSize.Big -> {
                val top = asks.first()
                val line = when (top) {
                    is HomeAsk.Alert -> alertSummary(c, asks.filterIsInstance<HomeAsk.Alert>().map { it.event }, today, boris)
                    // The card under it carries the action and the dose (D52), so this line never repeats them.
                    is HomeAsk.Water -> voicedResource(R.string.home_ask_water)
                    is HomeAsk.Check -> voicedResource(R.string.home_ask_check)
                }
                Column(
                    Modifier.fillMaxWidth()
                        .testTag(HOME_BORIS_BLOCK_TAG)
                        .background(Overgrown.colors.surface, RoundedCornerShape(Radius.card))
                        .padding(Spacing.cardPadding),
                    verticalArrangement = Arrangement.spacedBy(Spacing.cardGap),
                ) {
                    val tap = Modifier.fillMaxWidth()
                        .heightIn(min = Spacing.minTouchTarget)
                        .clickable(onClickLabel = voicedResource(R.string.home_ask_open), role = Role.Button) {
                            when (val t = homeTap(top)) {
                                is HomeTap.Plant -> onPlant(t.id)
                                is HomeTap.Event -> onOpen(t.event)
                            }
                        }
                    // Only the 144 dp Boris stacks: the plain 44 dp mark leaves the line room at any font scale.
                    if (boris && LocalDensity.current.fontScale >= STACK_FONT_SCALE) {
                        Column(tap, verticalArrangement = Arrangement.spacedBy(Spacing.grid * 2)) {
                            Box(Modifier.size(BIG_BORIS_MARK)) { Mark() }
                            Text(line, style = Type.cardTitle, color = Overgrown.colors.ink)
                        }
                    } else {
                        Row(tap, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.grid * 3)) {
                            if (boris) {
                                Box(Modifier.size(BIG_BORIS_MARK)) { Mark() }
                            } else {
                                Box(Modifier.size(APP_MARK)) { AppMark() }
                            }
                            Text(line, Modifier.weight(1f), style = Type.cardTitle, color = Overgrown.colors.ink)
                        }
                    }
                    AskCard(top)
                }
            }
        }
        // One call for both sizes, so the notices keep their state when an answer changes Boris's size.
        notices()
        // Under the return card every ask is a card of its own; under Boris's block, the first is in it.
        val (alerts, plants) = (if (returning != null) asks else asks.drop(1)).partition { it is HomeAsk.Alert }
        for (a in alerts) AskCard(a)
        prompts()
        for (a in plants) AskCard(a)
        // The return card says how many wait, so only a trip under way has this line.
        if (paused) WaitingLine(due.filter { it.plant.id in waiting })
        if (!paused && returning == null) growth()
        val shown = if (resting.size > HOME_SEARCH_THRESHOLD) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                label = { Text(stringResource(R.string.home_search)) },
            )
            resting.filter { query.isBlank() || it.plant.name.contains(query.trim(), ignoreCase = true) }
        } else resting
        // Two tiles to a row; a name whose longest word won't fit half the width, as at 2.0x font scale, takes the
        // whole width instead of breaking.
        EvenRows(2, Modifier.fillMaxWidth(), gap = Spacing.cardGap) {
            for (s in shown) RestingTile(s, today, Modifier.fillMaxHeight(), waiting = s.plant.id in waiting, beforeYouGo = s.plant.id in listed, onOpen = { onPlant(s.plant.id) }, onTakenOut = { onTakenOut(s) })
        }
        weather()
    }
}

/** The home page with its top bar: the title, Add plant, and the menu to Places and Settings; the screenshots draw it too. */
@Composable
internal fun HomePage(onAdd: () -> Unit, onPlaces: () -> Unit, onSettings: () -> Unit, content: @Composable ColumnScope.() -> Unit) =
    Page(
        title = stringResource(R.string.today_title),
        large = true,
        actions = {
            TextAction(stringResource(R.string.add_plant), onAdd, flush = Flush.None)
            TopMenu(onPlaces, onSettings)
        },
        content = content,
    )

/**
 * The home screen and the app's start (D128): Boris and the asks on top,
 * every other plant as a tile, the trip and weather lines under them.
 */
@Composable
internal fun HomeScreen(
    onPlant: (Long) -> Unit,
    onAdd: () -> Unit,
    onPlaces: () -> Unit,
    onSettings: () -> Unit,
    onAlert: (AlertEvent) -> Unit = {},
    /** "Brought in" on a bring-in card: asks where the plants of the list went. */
    onBringIn: (List<Long>) -> Unit = {},
    /** "I'm back", on the return card or while away: what came due while away (D164). */
    onBackHome: () -> Unit = {},
) {
    val g = rememberGraph()
    val c = LocalContext.current
    val tick = changeTick()
    val statuses by produceState<List<PlantStatus>?>(null, tick) { value = g.garden.statuses() }
    // Without the events marked Done or dismissed today, which the notifications also follow. Keyed on the tick too:
    // Done from a notification changes no status, only the stored answers.
    val events by produceState<List<AlertEvent>?>(null, tick, statuses) { value = statuses?.let { g.garden.alertEvents(it) } }
    // Done and Dismiss hide the card at once, until the reload that follows them stores and shows the answer.
    var answered by remember(events) { mutableStateOf(emptySet<String>()) }
    // The plants inside since a cold event whose last cold night is over (D110). The take-out notification's job
    // signals a change when it posts, so a screen left open shows the card then too.
    val takeOuts by produceState(emptyList<ColdStay>(), tick, statuses) {
        val zone = TimeZone.currentSystemDefault()
        value = statuses?.let { s -> g.garden.takeOuts(s) { p, d -> g.scheduler.morningAt(p, d, zone) } } ?: emptyList()
    }
    // "Taken out" hides the card at once, until the reload after storing it.
    var moved by remember(statuses) { mutableStateOf(emptySet<Long>()) }
    // Keyed on the statuses too: a fetch that ends before they first load must still show.
    // Credits every provider of the places shown: fallback is per place, so one place's fetch says nothing of another's.
    val lastFetch by produceState<Pair<Long, List<String>>?>(null, tick, statuses) {
        val ids = statuses?.filter { it.place.outdoor }?.map { it.place.id }?.distinct()
        value = ids?.mapNotNull { g.garden.lastFetchOnce(it) }?.maxOrNull()?.let { it to g.garden.providers(ids) }
    }
    // The trip and the day it was read on, so one saved for later turns from upcoming to away. Ended on the morning
    // of its return day: read again on each change, and when its leave and return days start, for a screen left open
    // over midnight. Null until read and while home.
    val away by produceState<Pair<AwayPeriod, LocalDate>?>(null, tick) {
        while (true) {
            val trip = g.garden.away()
            val on = g.garden.today()
            value = trip?.let { it to on }
            if (trip == null) break
            delay(g.garden.timeUntil(if (trip.leave > on) trip.leave else trip.back))
        }
    }
    // Read again on each change, and once more when the day after leaving starts, for a screen left open over midnight.
    val before by produceState<BeforeYouGo?>(null, tick, statuses, events) {
        val plan = statuses?.let { s -> events?.let { g.garden.beforeYouGo(s, it) } }.also { value = it } ?: return@produceState
        delay(g.garden.timeUntil(plan.trip.leave.plus(DatePeriod(days = 1))))
        value = null
    }
    // The return still waiting for "I'm back" (D164): read again on each change, and gone when the day after the
    // return ends, for a screen left open over midnight.
    val returning by produceState<WelcomeBack?>(null, tick) {
        val back = g.homecoming.returning().also { value = it } ?: return@produceState
        delay(g.garden.timeUntil(back.trip.back.plus(DatePeriod(days = 2))))
        value = null
    }
    // What was answered today, for Boris's pose only (D149), so not read in the plain voice. Keyed on the statuses: an
    // answer reloads them.
    val boris = LocalBoris.current
    val answers by produceState(TodayAnswers(), boris, statuses) {
        if (!boris) return@produceState
        val on = g.garden.today().toString()
        val done = statuses?.flatMap { g.garden.events(it.plant.id).first() }?.filter { it.date == on } ?: return@produceState
        value = TodayAnswers(
            watered = done.any { it.type == "WATERED" },
            any = done.any { it.type == "WATERED" || it.type == "CHECK_IN" },
            broughtIn = done.any { it.type == "BROUGHT_IN" },
        )
    }
    // The width stored from the growth card, shown in the question's place until this screen is left (D173).
    var grown by rememberSaveable(stateSaver = GrowthAnswer.Saver) { mutableStateOf<GrowthAnswer?>(null) }
    // Today is first drawn with the growth card in its place, so the card does not push the tiles down under a finger.
    // A slow read is waited for one second at most. Never false again, so a reload blanks nothing.
    var growthRead by remember { mutableStateOf(false) }
    LaunchedEffect(statuses != null) {
        if (statuses == null) return@LaunchedEffect
        delay(1.seconds)
        growthRead = true
    }
    // Read again on each change and when the next day starts, for a screen left open over midnight. The trip and the
    // return are read here too, so the card does not flash before theirs are.
    val growthOf by produceState<PlantEntity?>(null, tick, statuses) {
        val asked = statuses?.filter { it.today.isPrompt() }?.map { it.plant.id }?.toSet() ?: return@produceState
        while (true) {
            val shown = grown
            val on = g.garden.today()
            val held = g.garden.away()?.pauses(on) == true || g.homecoming.returning() != null
            val next = if (held) null else g.garden.growthQuestion(asked)
            val gone = shown != null && g.garden.events(shown.plantId).first().none { it.id == shown.event }
            value = next
            growthRead = true
            // Undone, or the day after: the question takes the saved line's place in one step. Only the line this read
            // saw is taken away: an answer is stored off the main thread, so one can land during the read.
            if (shown != null && shown == grown && (gone || next != null)) grown = null
            delay(g.garden.timeUntil(on.plus(DatePeriod(days = 1))))
        }
    }
    // The plant whose width is being stored. Its question keeps its place, whatever a reload finds, until the saved
    // line takes it, and takes no other answer meanwhile.
    var storing by remember { mutableStateOf<PlantEntity?>(null) }
    // "Not now" hides the question at once, until the reload after storing it.
    var notNow by remember(growthOf, grown) { mutableStateOf(false) }
    // "I'm back" lets the plants go at once; the stored answer keeps them so after the next read.
    var confirmed by remember(returning) { mutableStateOf(false) }
    // "Not yet": the Back on… sheet, to move the return.
    var moving by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    // A tick or untick shows at once, until the reload after storing it.
    var ticked by remember(before) { mutableStateOf(emptyMap<String, Boolean>()) }
    var unticked by remember(before) { mutableStateOf(emptySet<String>()) }
    // Any fetch, also the one on opening the app, not only this screen's Refresh.
    val refreshing by g.fetching.collectAsState()
    val failed by g.fetchFailed.collectAsState()

    // Read again on each return, so a switch turned on in the system's settings takes the line away, and on each
    // change, which NotificationQuestion signals once it is answered.
    var off by remember(tick) { mutableStateOf(remindersOff(c)) }
    LifecycleResumeEffect(Unit) {
        off = remindersOff(c)
        onPauseOrDispose {}
    }
    // The line waits while NotificationQuestion asks.
    val asking = remember(tick) { Onboarding.askNow(c) }
    var dismissed by remember(tick) { mutableStateOf(Onboarding.dismissed(c)) }

    // Recording reloads this screen in place, as on the plant screen; in the app's scope, so leaving does not cancel it.
    fun act(block: suspend () -> Unit) = g.scope.launch { block(); g.scheduler.reschedule(); g.changed() }

    HomePage(onAdd, onPlaces, onSettings) {
        val list = statuses ?: return@HomePage
        val visible = (events ?: return@HomePage).filterNot { it.key in answered }
        if (!growthRead) return@HomePage
        val today = g.garden.today()
        HomeContent(
            list,
            today,
            onPlant = onPlant,
            onAdd = onAdd,
            onWatered = { s, ran -> act { waterFromToday(g.garden, s.plant, ran) } },
            onAnswer = { s, m -> act { g.garden.checkIn(s.plant.id, m.name) } },
            events = visible,
            onTakenOut = { s -> act { g.garden.takenOut(s.plant.id) } },
            onDone = { e -> answered += e.key; act { g.garden.done(e); g.scheduler.cancelEvent(e) } },
            onDismiss = { e -> answered += e.key; act { g.garden.dismiss(e); g.scheduler.cancelEvent(e) } },
            onOpen = onAlert,
            back = away?.first?.takeIf { it.pauses(today) }?.back,
            answers = answers,
            returning = returning?.takeUnless { confirmed },
            onImBack = {
                returning?.let { w -> confirmed = true; g.homecoming.confirm(w.trip); g.changed() }
                onBackHome()
            },
            onNotYet = { moving = true },
            beforeYouGo = before?.let { plan -> (plan.water.map { it.status } + plan.held.map { it.status }).map { it.plant.id }.toSet() }.orEmpty(),
            notices = {
                // The reschedule moves or restores the prompts and reminders of the days away. Ending one before it
                // starts keeps no trip to welcome back from (Homecoming.trip), so Back home opens only after one.
                away?.let { (a, on) ->
                    AwayBanner(a, on, onEnd = {
                        scope.launch {
                            val back = g.outlive { g.homecoming.imBack().also { g.scheduler.reschedule(); g.changed() } }
                            if (back) onBackHome()
                        }
                    })
                }
                before?.let { plan ->
                    BeforeYouGoCard(
                        plan,
                        today,
                        ticked,
                        unticked,
                        // The tick keeps the event it logged, so unticking deletes that event and the line is to do again.
                        onWatered = { s, t, ran -> ticked += t to false; unticked -= t; act { g.garden.tickBefore(t, waterFromToday(g.garden, s.plant, ran)) } },
                        onMoist = { s, m, t -> ticked += t to true; unticked -= t; act { g.garden.tickBefore(t, g.garden.checkIn(s.plant.id, m.name), checked = true) } },
                        onTick = { t -> ticked += t to false; unticked -= t; act { g.garden.tickBefore(t) } },
                        onUntick = { t -> ticked -= t; unticked += t; act { g.garden.untickBefore(t) } },
                        onOpen = onAlert,
                    )
                }
                if (list.isNotEmpty() && off.isNotEmpty() && !dismissed && !asking) RemindersOffLine(off, onDismiss = { dismissed = true; Onboarding.dismiss(c) })
            },
            prompts = {
                // A plant in two cold events is brought in once, for the first.
                val bringIns = visible.flatMap { bringIns(it, list) }.distinctBy { it.plant.id }
                val explain = rememberBringInExplainer(bringIns.isNotEmpty())
                bringIns.forEachIndexed { i, b ->
                    BringInCard(b, today, explain = explain && i == 0, onBroughtIn = { onBringIn(listOf(b.plant.id)) }, onDetails = { onAlert(b.event) })
                }
                for (t in takeOuts) if (t.plant.id !in moved) TakeOutCard(t) { moved += t.plant.id; act { g.scheduler.takenOut(t.plant.id) } }
            },
            growth = {
                val a = grown
                val p = storing ?: growthOf.takeUnless { notNow }
                fun open() = storing == null && grown == null && !notNow
                if (a != null) {
                    GrowthSavedCard(a.widthCm, onUndo = { act { g.garden.deleteEvent(a.event) } }, onPhoto = { onPlant(a.plantId) })
                } else if (p != null) {
                    GrowthCard(
                        p,
                        onAnswer = { cm ->
                            if (open()) {
                                storing = p
                                act {
                                    try {
                                        grown = GrowthAnswer(p.id, g.garden.sized(p.id, cm), cm)
                                    } catch (e: IllegalArgumentException) {
                                        // The plant was deleted meanwhile; the reload takes its question away.
                                        android.util.Log.w("Overgrown", "width not stored", e)
                                    } finally {
                                        storing = null
                                    }
                                }
                            }
                        },
                        onNotNow = { if (open()) { notNow = true; act { g.garden.growthNotNow(p.id) } } },
                    )
                }
            },
        ) {
            // Indoor places use no weather, so a garden of only indoor plants shows none of this.
            if (list.any { it.place.outdoor }) WeatherStatus(lastFetch, Clock.System.now(), refreshing, failed) {
                g.scope.launch {
                    // A thrown fetch is already marked failed; only keep it from ending the app.
                    try {
                        g.refreshWeather(foreground = true)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        android.util.Log.w("Overgrown", "weather refresh failed", e)
                    }
                    g.scheduler.reschedule()
                    g.changed()
                }
            }
            GoingAway(today, g.garden.defaultLeave(), onSave = { p -> act { g.garden.setAway(p) } })
        }
        // The trip goes on from its own leave day, so its replay still covers every day away.
        returning?.let { w ->
            if (moving) AwaySheet(today, today, leaveDays = false, onClose = { moving = false }, onSave = { p -> act { g.garden.setAway(AwayPeriod(w.trip.leave, p.back)) } })
        }
    }
}

/** A growth answer just stored: the SIZED [event] and its width. */
private data class GrowthAnswer(val plantId: Long, val event: Long, val widthCm: Double) {
    companion object {
        val Saver = listSaver<GrowthAnswer?, Any>(
            save = { a -> if (a == null) emptyList() else listOf(a.plantId, a.event, a.widthCm) },
            restore = { (plantId, event, widthCm) -> GrowthAnswer(plantId as Long, event as Long, widthCm as Double) },
        )
    }
}

/**
 * Forecast age, refresh and the provider's credit, kept quiet below the cards. The credit stays next to the
 * weather it describes (Open-Meteo licence). [fetched] is the last fetch in epoch ms and the providers of the days shown.
 */
@Composable
internal fun WeatherStatus(fetched: Pair<Long, List<String>>?, now: Instant, refreshing: Boolean, failed: Boolean, onRefresh: () -> Unit) {
    val c = LocalContext.current
    val muted = Overgrown.colors.muted
    Column(Modifier.fillMaxWidth().padding(top = Spacing.grid * 2)) {
        when {
            refreshing -> Text(stringResource(R.string.forecast_loading), style = Type.secondary, color = muted)
            failed -> Text(voicedResource(R.string.forecast_failed), style = Type.secondary, color = Overgrown.colors.errorText)
            fetched == null -> Text(stringResource(R.string.forecast_never), style = Type.secondary, color = muted)
        }
        if (fetched != null) {
            val at = Instant.fromEpochMilliseconds(fetched.first)
            val age = now - at
            if (!refreshing) Text(stringResource(R.string.forecast_fetched, Texts.dateTime(c, at)), style = Type.secondary, color = muted)
            if (age > 3.days) {
                val days = age.inWholeDays.toInt()
                Text(voicedPlural(R.plurals.forecast_stale, days, days), style = Type.secondary, color = Overgrown.colors.errorText)
            }
            fetched.second.forEach { WeatherCredit(it) }
        }
        // Faded while refreshing, so a Refresh that cannot be tapped looks it.
        TextAction(stringResource(R.string.refresh), onRefresh, enabled = !refreshing, color = muted, style = Type.secondary)
    }
}

/**
 * The weather provider's credit as a link, under anything drawn from its data (Open-Meteo licence, CC BY 4.0).
 * [provider] is a provider whose data the screen shows. A button to TalkBack, as the links in Settings are.
 */
@Composable
internal fun WeatherCredit(provider: String) {
    val c = LocalContext.current
    val met = provider == "MET_NORWAY"
    Text(
        stringResource(if (met) R.string.weather_credit_met else R.string.weather_credit_open_meteo),
        // Clickable before wrapContentHeight, so the whole 48 dp row is the link, not only the line of text.
        modifier = Modifier.heightIn(min = Spacing.minTouchTarget)
            .clickable(role = Role.Button) { openLink(c, if (met) MetNorway.CREDIT_URL else OpenMeteo.CREDIT_URL) }
            .wrapContentHeight(),
        style = Type.secondary,
        color = Overgrown.colors.muted,
        textDecoration = TextDecoration.Underline,
    )
}

/**
 * The providers a screen credits, set once its lookup has finished and empty for none, so a test can tell "no credit"
 * from "not looked up yet". Not read by accessibility services.
 */
internal val WeatherProviders = SemanticsPropertyKey<List<String>>("WeatherProviders")
internal var SemanticsPropertyReceiver.weatherProviders by WeatherProviders
