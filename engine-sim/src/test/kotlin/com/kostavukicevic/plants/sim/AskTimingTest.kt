// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.sim

import com.kostavukicevic.plants.engine.Action
import com.kostavukicevic.plants.engine.PromptReason
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class AskTimingTest {

    private val lat = SITES.getValue("belgrade")
    private val weather = loadWeather("belgrade")

    /** An indoor tropical aroid and an outdoor shrub from the sim report's populations, with their truths and people. */
    private val runs = listOf(
        indoorPopulation(lat, 30, Random("belgrade".hashCode() + 1)).first { it.first == "tropical aroid" }.second,
        outdoorPopulation(lat, 30, Random("belgrade".hashCode())).first { it.first == "hardy shrub, dry top part" }.second,
    ).mapIndexed { i, plant -> Triple(TruthPlant.draw(plant, Random(100 + i)), Person.draw(Random(200 + i)), i) }

    private fun actions(rule: AskRule?, run: Triple<TruthPlant, Person, Int>): List<Action> {
        val model = AskTimingModel(rule, weather.first().date)
        Harness(weather, withEt0 = true).run(model, run.first, run.second, run.third)
        return model.actions
    }

    private fun firstUnsureCheck(actions: List<Action>) = actions.indexOfFirst { it == Action.CheckSoil(PromptReason.UNCERTAIN) }

    @Test
    fun theDefaultMarginChangesNoAction() {
        for (run in runs) {
            val shipped = actions(null, run)
            assertTrue(shipped.any { it is Action.CheckSoil }, "the run must ask, or the comparison shows nothing")
            assertEquals(shipped, actions(AskRule.Margin(1.0), run))
        }
    }

    @Test
    fun expectedInformationAsksNoEarlierThanToday() {
        for (run in runs) {
            val today = firstUnsureCheck(actions(AskRule.Margin(1.0), run))
            val expected = firstUnsureCheck(actions(AskRule.ExpectedInformation, run))
            assertTrue(today >= 0 && expected >= 0, "both rules must ask: today $today, expected information $expected")
            assertTrue(expected >= today, "expected information asked on day $expected, before today's rule on day $today")
        }
    }
}
