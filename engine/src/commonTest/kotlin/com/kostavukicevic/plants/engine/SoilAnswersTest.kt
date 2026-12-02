// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.engine

import kotlinx.datetime.LocalDate
import kotlinx.datetime.Month
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * The answers a soil check offers (D82), held against when the check shows: for every depletion at which the engine
 * asks, an honest answer exists, and with K already right that answer leaves K where it is.
 */
class SoilAnswersTest {

    private val june1 = LocalDate(2026, Month.JUNE, 1)
    private val warm = listOf(WeatherDay(june1, 22.0, 22.0, 0.0))

    private fun indoor(profile: CareProfile) = Plant(profile, 30.0, Pot(2.0), Place.Indoor(44.8, LightClass.MEDIUM))

    private fun outdoor(profile: CareProfile) = Plant(profile, 35.0, Pot(8.0), Place.Outdoor(44.82, RainExposure.PARTIAL))

    /**
     * Every profile the care data gives, by strategy, the outdoor ones that keep the winter rules, and dry fractions
     * the care data may set: 0.45 puts a dry top part or epiphyte soak check at about 0.27, inside the wet band.
     */
    private val plants = WaterStrategy.entries.map { indoor(CareProfile(it)) } + listOf(
        outdoor(CareProfile(WaterStrategy.DRY_TOP_PART, dryFraction = Coefficients.DRY_FRACTION_CONIFER_IN_POT, winterRules = true)),
        outdoor(CareProfile(WaterStrategy.DRY_TOP_PART, winterRules = true)),
        outdoor(CareProfile(WaterStrategy.EVENLY_MOIST, winterRules = true)),
        indoor(CareProfile(WaterStrategy.DRY_TOP_PART, dryFraction = 0.45)),
        indoor(CareProfile(WaterStrategy.EPIPHYTE_SOAK, dryFraction = 0.45)),
        indoor(CareProfile(WaterStrategy.DRY_TOP_PART, dryFraction = Coefficients.DRY_FRACTION_CONIFER_IN_POT)),
    )

    private val grid = (0..1000).map { it / 1000.0 }

    /**
     * The depletions at which the check can show. Above the window it is asked once the plant could be dry; under
     * the winter rules the winter floor asks at any depletion. A new plant's belief is the least certain one.
     */
    private fun asked(plant: Plant): List<Double> =
        if (plant.profile.winterRules) grid
        else grid.filter { Engine.recommend(plant, EngineState(depletion = it), warm).action is Action.CheckSoil }

    private fun dryFraction(plant: Plant) = WaterBalance.dryFraction(plant.profile)

    @Test
    fun atEveryDepletionTheCheckShowsAnHonestAnswerLeavesARightKWhereItIs() {
        for (plant in plants) {
            val offered = Learning.soilAnswers(plant.profile)
            val asked = asked(plant)
            assertTrue(asked.isNotEmpty(), "${plant.profile}")
            for (d in asked) {
                val before = EngineState(depletion = d)
                if (d >= dryFraction(plant) && d < Coefficients.BAND_OK_MAX) {
                    // Past the dry point but short of the dry bands: "Dry" is the honest answer. It reads as a little
                    // drier than predicted, so the plant is watered now and K does not come down.
                    val honest = offered.first { it == Moisture.DRY || it == Moisture.DRY_OR_BONE_DRY }
                    val after = Engine.apply(plant, before, Event.CheckIn(june1, honest))
                    assertTrue(after.belief.logKMean >= before.belief.logKMean, "K came down at $d answering $honest for ${plant.profile}")
                    assertIs<Action.WaterNow>(Engine.recommend(plant, after, warm).action, "at $d answering $honest for ${plant.profile}")
                    continue
                }
                // The answer whose band holds the true depletion; with K right, the model's depletion is the true one.
                val honest = offered.firstOrNull { d in Learning.band(it, dryFraction(plant)) }
                assertTrue(honest != null, "no honest answer at $d for ${plant.profile}: $offered")
                val after = Engine.apply(plant, before, Event.CheckIn(june1, honest))
                assertEquals(before.belief.logKMean, after.belief.logKMean, "K moved at $d answering $honest for ${plant.profile}")
                assertEquals(d, after.depletion, "depletion moved at $d answering $honest for ${plant.profile}")
            }
            // And no answer that could never be honest while the check shows.
            for (m in offered) assertTrue(asked.any { it in Learning.band(m, dryFraction(plant)) }, "$m is never honest for ${plant.profile}")
            // The bands do not overlap but at their edges, so the honest answer is one answer.
            for ((a, b) in offered.zipWithNext()) assertTrue(Learning.band(a, dryFraction(plant)).endInclusive <= Learning.band(b, dryFraction(plant)).start, "$a, $b for ${plant.profile}")
        }
    }

    @Test
    fun aNotificationHasRoomForEveryAnswer() {
        // Android shows at most three actions on a notification.
        for (plant in plants) assertTrue(Learning.soilAnswers(plant.profile).size in 2..3, "${plant.profile}")
    }
}
