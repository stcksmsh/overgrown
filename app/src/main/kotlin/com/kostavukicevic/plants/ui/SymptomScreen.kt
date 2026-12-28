// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.ui

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.kostavukicevic.plants.R
import com.kostavukicevic.plants.Texts
import com.kostavukicevic.plants.engine.Moisture
import com.kostavukicevic.plants.engine.WaterStrategy
import com.kostavukicevic.plants.ui.theme.Overgrown
import com.kostavukicevic.plants.ui.theme.Radius
import com.kostavukicevic.plants.ui.theme.Spacing
import com.kostavukicevic.plants.ui.theme.StateBlock
import com.kostavukicevic.plants.ui.theme.Type
import kotlinx.datetime.LocalDate

/** What the person sees on the plant. Insects are looked for on the leaves, so their tile asks nothing about the soil. */
internal enum class Symptom(@StringRes val label: Int, val asksSoil: Boolean = true) {
    DROOPING(R.string.symptom_drooping),
    YELLOW(R.string.symptom_yellow),
    BROWN_TIPS(R.string.symptom_tips),
    PESTS(R.string.symptom_pests, asksSoil = false),
    FLIES(R.string.symptom_flies),
}

/** The three arrangements of the same parts the owner picks from: one question per page, one page, or history first. */
internal enum class SymptomVariant { STEPS, ONE_PAGE, ANSWER_FIRST }

internal enum class FactKind(@StringRes val line: Int) {
    DRY(R.string.symptom_history_dry),
    WET(R.string.symptom_history_wet),
    WATERED(R.string.symptom_history_watered),
    MOVED(R.string.symptom_history_moved),
    NEW(R.string.symptom_history_new),
    REPOTTED(R.string.symptom_history_repotted),
}

/** Something the person logged: a soil answer (bone dry, or too wet), a watering, a move, a repot. The caller passes only those recent enough to count. */
internal data class SymptomFact(val kind: FactKind, val date: LocalDate)

internal data class Cause(@StringRes val name: Int, @StringRes val check: Int, @StringRes val step: Int)

/** Everything the answer says, apart from fixed headings. */
internal data class SymptomAnswer(
    val history: List<SymptomFact>,
    /** True when [now] tells the person to water. */
    val dry: Boolean,
    /** The title and lines of what to do now; empty for a symptom that asks nothing about the soil. */
    val now: List<Int>,
    val causes: List<Cause>,
    @StringRes val note: Int?,
)

/**
 * The one place that decides whether to say "water it": only for a soil answer given now that reads as dry. "Dry" is
 * not bone dry, and for a plant that dries out fully or an orchid its words still speak of damp or nearly dry.
 */
internal fun isDry(soil: Moisture?, strategy: WaterStrategy): Boolean = soil == Moisture.BONE_DRY ||
    soil == Moisture.DRY && strategy != WaterStrategy.DRY_OUT_FULLY && strategy != WaterStrategy.EPIPHYTE_SOAK

/** At most two logged facts that bear on [symptom], the latest of each kind. */
internal fun historyFor(symptom: Symptom, strategy: WaterStrategy, facts: List<SymptomFact>): List<SymptomFact> {
    val kinds = when (symptom) {
        Symptom.DROOPING -> listOf(FactKind.WATERED, FactKind.WET, FactKind.DRY, FactKind.REPOTTED)
        Symptom.YELLOW -> listOf(FactKind.DRY, FactKind.WET, FactKind.MOVED, FactKind.NEW, FactKind.REPOTTED)
        Symptom.BROWN_TIPS -> listOf(FactKind.DRY)
        Symptom.PESTS -> emptyList()
        Symptom.FLIES -> listOf(FactKind.WET, FactKind.DRY)
    }.filterNot {
        // Bone dry is how some plants are watered, and wet is normal for others: neither is evidence against them.
        it == FactKind.DRY && strategy == WaterStrategy.DRY_OUT_FULLY && symptom != Symptom.DROOPING ||
            it == FactKind.WET && strategy == WaterStrategy.WET_FEET
    }
    return kinds.mapNotNull { kind -> facts.filter { it.kind == kind }.maxByOrNull { it.date } }.take(2)
}

/** The answer for [symptom]: the soil answer given now decides what to do, the history only orders and adds causes. */
internal fun symptomAnswer(symptom: Symptom, strategy: WaterStrategy, soil: Moisture?, facts: List<SymptomFact>): SymptomAnswer {
    val dry = symptom.asksSoil && isDry(soil, strategy)
    val dries = strategy == WaterStrategy.DRY_OUT_FULLY
    val has = { kind: FactKind -> facts.any { it.kind == kind } }
    val wet = WET.takeIf { !dry && strategy != WaterStrategy.WET_FEET }
    val dried = DRIED.takeIf { !dry && !dries && has(FactKind.DRY) }
    val moved = has(FactKind.MOVED) || has(FactKind.NEW)
    val causes = when (symptom) {
        Symptom.DROOPING -> listOfNotNull(TOO_DRY_LIMP.takeIf { dry }, wet, REPOT.takeIf { has(FactKind.REPOTTED) }, HOT.takeIf { !dry })
        // Causes with something for them in the soil answer or the history come first.
        Symptom.YELLOW -> listOfNotNull(TOO_DRY.takeIf { dry && !dries }, wet, dried, CHANGE, OLD)
            .sortedByDescending { it == TOO_DRY || it == WET || it == DRIED || it == CHANGE && moved }
        Symptom.BROWN_TIPS -> listOfNotNull(TOO_DRY.takeIf { dry && !dries }, dried, AIR, SALT)
        Symptom.PESTS -> listOf(MITES, MEALY, APHIDS)
        Symptom.FLIES -> listOf(if (strategy == WaterStrategy.EVENLY_MOIST || strategy == WaterStrategy.WET_FEET) GNATS_MOIST else GNATS)
    }.take(3)
    val now = when {
        !symptom.asksSoil -> emptyList()
        dry -> listOfNotNull(R.string.symptom_water_it, R.string.symptom_water_how, R.string.symptom_water_dries_fully.takeIf { dries })
        else -> listOfNotNull(R.string.symptom_no_water, R.string.symptom_no_water_limp.takeIf { symptom == Symptom.DROOPING })
    }
    val note = when (symptom) {
        Symptom.DROOPING -> null
        Symptom.YELLOW -> R.string.symptom_note_yellow
        Symptom.BROWN_TIPS -> R.string.symptom_note_tips
        Symptom.PESTS -> R.string.symptom_note_pests
        Symptom.FLIES -> R.string.symptom_note_flies
    }
    return SymptomAnswer(historyFor(symptom, strategy, facts), dry, now, causes, note)
}

private val WET = Cause(R.string.symptom_wet_name, R.string.symptom_wet_check, R.string.symptom_wet_step)
private val TOO_DRY_LIMP = Cause(R.string.symptom_dry_name, R.string.symptom_dry_check, R.string.symptom_dry_step_limp)
private val TOO_DRY = Cause(R.string.symptom_dry_name, R.string.symptom_dry_check, R.string.symptom_dry_step)
private val DRIED = Cause(R.string.symptom_dried_name, R.string.symptom_dried_check, R.string.symptom_dried_step)
private val REPOT = Cause(R.string.symptom_repot_name, R.string.symptom_repot_check, R.string.symptom_repot_step)
private val HOT = Cause(R.string.symptom_heat_name, R.string.symptom_heat_check, R.string.symptom_heat_step)
private val CHANGE = Cause(R.string.symptom_change_name, R.string.symptom_change_check, R.string.symptom_change_step)
private val OLD = Cause(R.string.symptom_old_name, R.string.symptom_old_check, R.string.symptom_old_step)
private val AIR = Cause(R.string.symptom_air_name, R.string.symptom_air_check, R.string.symptom_air_step)
private val SALT = Cause(R.string.symptom_salt_name, R.string.symptom_salt_check, R.string.symptom_salt_step)
private val MITES = Cause(R.string.symptom_mites_name, R.string.symptom_mites_check, R.string.symptom_mites_step)
private val MEALY = Cause(R.string.symptom_mealy_name, R.string.symptom_mealy_check, R.string.symptom_mealy_step)
private val APHIDS = Cause(R.string.symptom_aphids_name, R.string.symptom_aphids_check, R.string.symptom_aphids_step)
private val GNATS = Cause(R.string.symptom_gnats_name, R.string.symptom_gnats_check, R.string.symptom_gnats_step)
private val GNATS_MOIST = Cause(R.string.symptom_gnats_name, R.string.symptom_gnats_check, R.string.symptom_gnats_step_moist)

/**
 * The symptom checker (beta) for one plant. It reads and stores nothing: the plant's facts come in, and the soil
 * answer goes out through [onSoil].
 */
@Composable
internal fun SymptomScreen(
    plantName: String,
    strategy: WaterStrategy,
    facts: List<SymptomFact>,
    variant: SymptomVariant,
    onSoil: (Moisture) -> Unit,
    onBack: () -> Unit,
) {
    var symptom by rememberSaveable { mutableStateOf<Symptom?>(null) }
    var soil by rememberSaveable { mutableStateOf<Moisture?>(null) }
    val picked = symptom
    val answered = picked != null && (!picked.asksSoil || soil != null)
    // The page in front: 0 the symptoms, 1 the soil question, 2 the answer. One page has only the first.
    val page = when {
        variant == SymptomVariant.ONE_PAGE || picked == null -> 0
        variant == SymptomVariant.STEPS && answered -> 2
        else -> 1
    }
    val back = {
        if (page == 2 && picked?.asksSoil == true) {
            soil = null
        } else {
            symptom = null
            soil = null
        }
    }
    BackHandler(enabled = page > 0 && LocalScreenIsTop.current, onBack = back)

    val symptoms = @Composable {
        Text(stringResource(R.string.symptom_beta_note), style = Type.secondary, color = Overgrown.colors.muted)
        TileChoice(
            stringResource(R.string.symptom_question, plantName),
            Symptom.entries.map { Triple<Symptom?, String, String?>(it, stringResource(it.label), null) },
            symptom,
        ) { symptom = it }
    }
    val soilQuestion = @Composable {
        SoilQuestion(strategy, soil) {
            soil = it
            onSoil(it)
        }
    }
    val answer = picked?.takeIf { answered }?.let { symptomAnswer(it, strategy, soil, facts) }

    // A new page starts at its top, not where the one before was scrolled to.
    key(page) {
        Page(
            stringResource(R.string.symptom_title),
            onBack = { if (page == 0) onBack() else back() },
            actions = { BetaTag() },
        ) {
            when (variant) {
                SymptomVariant.STEPS -> when (page) {
                    0 -> symptoms()
                    1 -> soilQuestion()
                    else -> answer?.let { Answer(it, plantName) }
                }
                SymptomVariant.ONE_PAGE -> {
                    symptoms()
                    if (picked?.asksSoil == true) soilQuestion()
                    answer?.let { Answer(it, plantName) }
                }
                SymptomVariant.ANSWER_FIRST -> if (picked == null) {
                    symptoms()
                } else {
                    History(historyFor(picked, strategy, facts), plantName, large = true)
                    if (picked.asksSoil) soilQuestion()
                    answer?.let {
                        Now(it)
                        CauseRows(it)
                    }
                }
            }
        }
    }
}

/** The whole answer with its causes open, as the two variants without rows show it. */
@Composable
private fun Answer(answer: SymptomAnswer, plantName: String) {
    History(answer.history, plantName)
    Now(answer)
    Causes(answer)
}

@Composable
private fun BetaTag() = Text(
    stringResource(R.string.symptom_beta),
    Modifier.padding(end = Spacing.screen)
        .background(Overgrown.colors.surface, RoundedCornerShape(Radius.button))
        .border(BorderStroke(1.dp, Overgrown.colors.outline), RoundedCornerShape(Radius.button))
        .padding(horizontal = Spacing.grid * 2, vertical = Spacing.grid),
    style = Type.label,
    color = Overgrown.colors.ink,
)

@Composable
private fun Heading(text: String) =
    Text(text, Modifier.padding(top = Spacing.grid * 2).semantics { heading() }, style = Type.cardTitle, color = Overgrown.colors.ink)

/** All four soil answers in the plant's own words (D144), as a question asked deep down. */
@Composable
private fun SoilQuestion(strategy: WaterStrategy, selected: Moisture?, onSelect: (Moisture) -> Unit) {
    Heading(stringResource(R.string.symptom_soil_question))
    val hint = when (strategy) {
        WaterStrategy.DRY_OUT_FULLY -> R.string.soil_hint_deep
        WaterStrategy.DRY_TOP_PART -> R.string.soil_hint_finger
        WaterStrategy.EVENLY_MOIST, WaterStrategy.WET_FEET -> R.string.soil_hint_surface
        WaterStrategy.EPIPHYTE_SOAK -> R.string.soil_hint_mix
    }
    TileChoice(
        stringResource(hint),
        listOf(Moisture.TOO_WET, Moisture.OK, Moisture.DRY, Moisture.BONE_DRY)
            .map { Triple<Moisture?, String, String?>(it, stringResource(Texts.soilWords(strategy, it)), null) },
        selected,
    ) { it?.let(onSelect) }
}

/** The plant's own logged facts, each with its date; [large] sets them as the line the page leads with. */
@Composable
private fun History(facts: List<SymptomFact>, plantName: String, large: Boolean = false) {
    val c = LocalContext.current
    val lines = facts.map { stringResource(it.kind.line, Texts.date(c, it.date)) }
        .ifEmpty { listOf(stringResource(R.string.symptom_history_none, plantName)) }
    val content = @Composable {
        for (line in lines) Text(line, style = if (large) Type.cardTitle else Type.body, color = Overgrown.colors.ink)
    }
    if (large) {
        Column(Modifier.fillMaxWidth().padding(vertical = Spacing.grid * 2), verticalArrangement = Arrangement.spacedBy(Spacing.grid * 2)) { content() }
    } else {
        Heading(stringResource(R.string.symptom_history))
        SurfaceCard { content() }
    }
}

/** What to do now, on the sky block of a plant that needs water when the soil answer is dry. */
@Composable
private fun Now(answer: SymptomAnswer) {
    if (answer.now.isEmpty()) return
    val fill = if (answer.dry) StateBlock.Sky.fill else Overgrown.colors.surface
    val ink = if (answer.dry) StateBlock.Sky.text else Overgrown.colors.ink
    Block(fill) {
        answer.now.forEachIndexed { i, line -> Text(stringResource(line), style = if (i == 0) Type.cardTitle else Type.body, color = ink) }
    }
}

@Composable
private fun Block(fill: Color, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) = Column(
    Modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.card)).background(fill).then(modifier).padding(Spacing.cardPadding),
    verticalArrangement = Arrangement.spacedBy(Spacing.grid * 2),
    content = content,
)

/** The causes, each open with its check and first step. */
@Composable
private fun Causes(answer: SymptomAnswer) {
    Heading(stringResource(R.string.symptom_causes))
    for (cause in answer.causes) {
        SurfaceCard {
            Text(stringResource(cause.name), Modifier.semantics { heading() }, style = Type.label, color = Overgrown.colors.ink)
            CheckAndStep(cause)
        }
    }
    Footer(answer.note)
}

/** The causes as short rows; a tap opens one for its check and first step, and closes the one open before. */
@Composable
private fun CauseRows(answer: SymptomAnswer) {
    Heading(stringResource(R.string.symptom_causes))
    var open by rememberSaveable { mutableStateOf<Int?>(null) }
    for (cause in answer.causes) {
        val isOpen = open == cause.name
        val state = stringResource(if (isOpen) R.string.symptom_open else R.string.symptom_closed)
        val toggle = Modifier.clickable(role = Role.Button) { open = if (isOpen) null else cause.name }.semantics { stateDescription = state }
        Block(Overgrown.colors.surface, toggle.heightIn(min = Spacing.minTouchTarget)) {
            BesideOrUnder(main = { Text(stringResource(cause.name), style = Type.label, color = Overgrown.colors.ink) }) {
                // The sign says the row opens; TalkBack says so in words instead.
                Text(if (isOpen) "−" else "+", Modifier.padding(start = Spacing.grid * 3).clearAndSetSemantics {}, style = Type.cardTitle, color = Overgrown.colors.ink)
            }
            if (isOpen) CheckAndStep(cause)
        }
    }
    Footer(answer.note)
}

@Composable
private fun CheckAndStep(cause: Cause) {
    for ((label, text) in listOf(R.string.symptom_check to cause.check, R.string.symptom_step to cause.step)) {
        Column {
            Text(stringResource(label), style = Type.secondary, color = Overgrown.colors.muted)
            Text(stringResource(text), style = Type.body, color = Overgrown.colors.ink)
        }
    }
}

@Composable
private fun Footer(@StringRes note: Int?) {
    note?.let { Text(stringResource(it), style = Type.body, color = Overgrown.colors.ink) }
    Text(stringResource(R.string.symptom_not_diagnosis), style = Type.secondary, color = Overgrown.colors.muted)
}
