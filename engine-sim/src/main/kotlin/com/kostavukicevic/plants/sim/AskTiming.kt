// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.sim

import com.kostavukicevic.plants.engine.Action
import com.kostavukicevic.plants.engine.Coefficients
import com.kostavukicevic.plants.engine.Engine
import com.kostavukicevic.plants.engine.EngineState
import com.kostavukicevic.plants.engine.Event
import com.kostavukicevic.plants.engine.Plant
import com.kostavukicevic.plants.engine.Recommendation
import com.kostavukicevic.plants.engine.WaterBalance
import com.kostavukicevic.plants.engine.WateringModel
import com.kostavukicevic.plants.engine.WeatherDay
import kotlinx.datetime.LocalDate
import kotlinx.datetime.daysUntil
import java.io.File
import kotlin.math.ln
import kotlin.random.Random

/** When an unsure plant gets its soil check. */
sealed interface AskRule {
    val label: String

    /** Ask once d x exp(k x sd) reaches the dry fraction; the app uses k = 1. */
    data class Margin(val k: Double) : AskRule {
        override val label = if (k == 1.0) "k = 1.0 (today)" else "k = $k"
    }

    /**
     * Ask on the first day a "dry or drier" answer (depletion of at least [Coefficients.BAND_OK_MAX]) is predicted at
     * least as likely as not. The learning model reads the true depletion as d x exp(delta), delta ~ N(0, sd^2), and the
     * answer adds noise symmetric in log units, so P(dry or drier) = Phi(ln(d / BAND_OK_MAX) / sqrt(sd^2 + r^2)), which
     * reaches 0.5 exactly when d reaches BAND_OK_MAX. That is the engine's ask test with the margin
     * ln(dryFraction / BAND_OK_MAX) / sd, so the variant runs through the same code path as the others.
     */
    data object ExpectedInformation : AskRule {
        override val label = "expected information"

        fun margin(plant: Plant, sd: Double): Double = ln(WaterBalance.dryFraction(plant.profile) / Coefficients.BAND_OK_MAX) / sd
    }
}

/**
 * The engine with its ask rule set, recording what the ask-timing report needs. [rule] null calls the shipped
 * [Engine.recommend], for the test that the default margin changes nothing. One instance per plant run: it keeps the
 * run's log. Only [recommend] and [apply] are recorded, because the harness also calls [advance] to look ahead.
 */
class AskTimingModel(private val rule: AskRule?, private val start: LocalDate) : WateringModel<EngineState> by Engine {
    val actions = ArrayList<Action>()

    /** sd of log K right after each soil-moisture answer. */
    val sdAfterAnswer = ArrayList<Double>()

    /** Days from the start of the run to the first answer after which sd was under [Coefficients.CONFIDENT_SD]. */
    var daysUntilConfident: Int? = null
        private set

    override fun recommend(plant: Plant, state: EngineState, upcoming: List<WeatherDay>): Recommendation {
        val r = when (rule) {
            null -> Engine.recommend(plant, state, upcoming)
            is AskRule.Margin -> Engine.recommend(plant, state, upcoming, rule.k)
            AskRule.ExpectedInformation ->
                Engine.recommend(plant, state, upcoming, AskRule.ExpectedInformation.margin(plant, Engine.inContext(plant, state).belief.sd))
        }
        actions += r.action
        return r
    }

    override fun apply(plant: Plant, state: EngineState, event: Event): EngineState {
        val next = Engine.apply(plant, state, event)
        val answered = event is Event.CheckIn || (event is Event.Watered && event.moisture != null)
        if (answered) {
            sdAfterAnswer += next.belief.sd
            val date = when (event) {
                is Event.CheckIn -> event.date
                is Event.Watered -> event.date
                else -> null
            }
            if (daysUntilConfident == null && next.belief.sd < Coefficients.CONFIDENT_SD && date != null) {
                daysUntilConfident = start.daysUntil(date)
            }
        }
        return next
    }
}

/** One plant run under one rule. */
data class AskRun(val result: PlantResult, val checks: Int, val sdAfterAnswer: List<Double>, val daysUntilConfident: Int?)

val ASK_RULES = listOf(AskRule.Margin(1.0), AskRule.Margin(0.5), AskRule.Margin(0.0), AskRule.ExpectedInformation)

/** Runs [rule] on one plant through the shared [Harness]. */
fun askRun(rule: AskRule?, weather: List<ObsDay>, tp: TruthPlant, person: Person, seed: Int): AskRun {
    val model = AskTimingModel(rule, weather.first().date)
    val result = Harness(weather, withEt0 = true).run(model, tp, person, seed)
    return AskRun(result, model.actions.count { it is Action.CheckSoil }, model.sdAfterAnswer, model.daysUntilConfident)
}

/**
 * Every rule on the same plants, people and seeds as [runAll], so a difference comes from the rule alone and the
 * populations are the sim report's. Provider ET0 only. Keyed by place, then by rule label.
 */
fun runAskTiming(plantsPerScenario: Int = 30): Map<String, Map<String, List<AskRun>>> {
    val out = LinkedHashMap<String, Map<String, List<AskRun>>>()
    val belgrade = SITES.getValue("belgrade")
    val places = listOf(Triple("indoor (Belgrade)", "belgrade", indoorPopulation(belgrade, plantsPerScenario, Random("belgrade".hashCode() + 1)))) +
        SITES.map { (site, lat) -> Triple("$site, outdoor", site, outdoorPopulation(lat, plantsPerScenario, Random(site.hashCode()))) }
    for ((place, site, population) in places) {
        val weather = loadWeather(site)
        // The scenario names runAll seeds with.
        val scenario = if (place.startsWith("indoor")) "$site, indoor" else place
        val truths = population.mapIndexed { i, (_, p) -> TruthPlant.draw(p, Random(scenario.hashCode() + i)) }
        val people = population.indices.map { Person.draw(Random(scenario.hashCode() - it)) }
        out[place] = ASK_RULES.associate { rule -> rule.label to truths.indices.map { askRun(rule, weather, truths[it], people[it], seed = it) } }
    }
    return out
}

private fun sdAfter(runs: List<AskRun>, n: Int): String {
    val reached = runs.filter { it.sdAfterAnswer.size >= n }
    return if (reached.isEmpty()) "n/a (0)" else "${"%.2f".format(java.util.Locale.ROOT, reached.map { it.sdAfterAnswer[n - 1] }.median())} (${reached.size})"
}

/** Median over all plants, a plant never confident counting as later than any other; "never" if that is the median. */
private fun medianDaysUntilConfident(runs: List<AskRun>): String {
    val days = runs.map { it.daysUntilConfident?.toDouble() ?: Double.POSITIVE_INFINITY }.median()
    return if (days.isInfinite()) "never" else f1(days)
}

fun askTimingReport(results: Map<String, Map<String, List<AskRun>>>): String = buildString {
    appendLine("# Ask timing: when a soil check teaches the most")
    appendLine()
    appendLine("Generated by `./gradlew :engine-sim:askTiming`. Deterministic: the same code and data give the same report.")
    appendLine()
    appendLine("**What this shows and does not show.** The harness runs the engine against simulated plants richer than the engine and simulated people whose answers are noisy and biased (see sim-report.md). It shows robustness to plants the engine does not describe exactly. It does not show real-world accuracy.")
    appendLine()
    appendLine("An unsure plant (sd of log K at least ${Coefficients.CONFIDENT_SD}) gets a soil check once d x exp(k x sd) reaches its dry fraction, d being the engine's depletion. The app uses k = 1: the day a plant one sd faster than believed would be dry. Smaller k asks later, k = 0 when the engine believes the plant is at its dry fraction. The expected-information rule asks on the first day a \"dry or drier\" answer (depletion of at least ${Coefficients.BAND_OK_MAX}) is predicted at least as likely as not; under the learning model's symmetric log-normal error that is the day d reaches ${Coefficients.BAND_OK_MAX}, whatever the sd. For plants whose dry fraction is above ${Coefficients.BAND_OK_MAX} (the desert succulent, ${Coefficients.DRY_FRACTION_DRY_OUT_FULLY}) it can therefore ask earlier than k = 1 once sd is under ln(${Coefficients.DRY_FRACTION_DRY_OUT_FULLY} / ${Coefficients.BAND_OK_MAX}); for every other plant here it asks later. Winter-rule checks and the confident gate are the same in every variant.")
    appendLine()
    appendLine("Every variant runs on the same plants, people and seeds as the sim report (30 plants per place, 2015-2024 weather, provider ET0), so differences come from the rule alone.")
    appendLine()
    appendLine("- **Stress days**: days the true soil got drier than the plant's stress threshold, per plant-year, mean over plants.")
    appendLine("- **Checks**: soil checks the engine asked (unsure and winter), per plant-year, mean over plants.")
    appendLine("- **sd after n answers**: sd of log K right after the n-th soil-moisture answer (check-ins plus answers given when watering), median over the plants that gave n answers; their number in brackets. It starts at ${Coefficients.LOGK_INITIAL_SD}.")
    appendLine("- **Days to confident**: days from the start of the run to the first answer that left sd under ${Coefficients.CONFIDENT_SD}, median over all plants, a plant that never got there counting as later than any; the number that never got there is in the last column.")
    for ((place, byRule) in results) {
        appendLine()
        appendLine("## $place")
        appendLine()
        appendLine("| Rule | Stress days | Checks | sd after 3 | sd after 5 | sd after 10 | Days to confident | Never confident |")
        appendLine("|---|---:|---:|---:|---:|---:|---:|---:|")
        for ((label, runs) in byRule) {
            val perYear = { f: (AskRun) -> Int -> runs.map { f(it) / it.result.years }.average() }
            appendLine(
                "| $label | ${f1(perYear { it.result.stressDays })} | ${f1(perYear { it.checks })} | ${sdAfter(runs, 3)} | " +
                    "${sdAfter(runs, 5)} | ${sdAfter(runs, 10)} | ${medianDaysUntilConfident(runs)} | ${runs.count { it.daysUntilConfident == null }} |",
            )
        }
    }
}

fun main(args: Array<String>) {
    val out = File(args.firstOrNull() ?: "build/reports/ask-timing.md")
    out.parentFile?.mkdirs()
    out.writeText(askTimingReport(runAskTiming()))
    println("wrote ${out.absolutePath}")
}
