// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.sim

import com.kostavukicevic.plants.engine.DroughtAsymmetry
import com.kostavukicevic.plants.engine.Engine
import com.kostavukicevic.plants.engine.EngineState
import com.kostavukicevic.plants.engine.Event
import com.kostavukicevic.plants.engine.KContext
import com.kostavukicevic.plants.engine.LightClass
import com.kostavukicevic.plants.engine.Moisture
import com.kostavukicevic.plants.engine.Place
import com.kostavukicevic.plants.engine.Plant
import com.kostavukicevic.plants.engine.WateringModel
import kotlinx.datetime.LocalDate
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SpringLearningTest {

    private val belgrade = SiteData("belgrade")
    private val shrub: Plant = outdoorPopulation(belgrade.lat, 30, Random("belgrade".hashCode()))
        .first { it.first == "hardy shrub, dry top part" }.second
        .let { it.copy(profile = it.profile.copy(droughtAsymmetry = DroughtAsymmetry.NONE)) }

    private fun <S> runs(model: WateringModel<S>, quirk: PersonQuirk, kind: Kind = Kind.OUTDOOR): List<SpringResult> =
        springPlants(belgrade, 2020, kind, Start.ADDED, 2.0, wet = false, stay = false).take(5).mapIndexed { i, sp ->
            SpringHarness(belgrade.weather).run(model, { sp.truth }, sp.person, quirk, belgrade.season(2020, Start.ADDED), seed = i)
        }

    @Test
    fun theDefaultConfigIsMainsEngine() {
        val quirk = PersonQuirk("add day", answersOnAddDay = true, unknownStartMax = 1.0)
        val indoor = runs(Engine, quirk, Kind.INDOOR)
        assertTrue(indoor.any { it.prompts > 0 }, "the runs must prompt, or the comparison shows nothing")
        assertEquals(indoor, runs(SpringModel(MAIN), quirk, Kind.INDOOR))
        // Outdoors the engine learns fast in spring (D143); the default config keeps the rule the research measured.
        assertTrue(runs(Engine, quirk) != runs(SpringModel(MAIN), quirk))
    }

    /** Seven warm May days at Belgrade: a spring day (over 12 h of day and rising, 7-day mean over 8 °C). */
    private val may = (0 until 7).map { belgrade.weather[belgrade.idx(LocalDate(2020, 5, 10)) + it].toWeatherDay(true) }

    private val start = SpringState(EngineState(depletion = 0.3, recent = may, kContext = KContext.OUTDOOR))

    private fun afterBoneDry(config: SpringConfig, plant: Plant = shrub): Double =
        SpringModel(config).apply(plant, start, Event.CheckIn(may.last().date, Moisture.BONE_DRY)).engine.belief.k

    @Test
    fun bothFastMovesKOnTheFirstDrierAnswerInSpring() {
        assertTrue(isSpringDay(belgrade.lat, may.last().date, may))
        val k0 = start.engine.belief.k
        assertEquals(k0, afterBoneDry(MAIN), 1e-9, "main waits for a second answer before raising K")
        assertTrue(afterBoneDry(SpringConfig("both-fast", springBothFast = true)) > k0 * 1.1)
    }

    private fun afterTooWet(config: SpringConfig, plant: Plant = shrub): Double =
        SpringModel(config).apply(plant, start.copy(engine = start.engine.copy(depletion = 0.8)), Event.CheckIn(may.last().date, Moisture.TOO_WET))
            .engine.belief.k

    @Test
    fun springDrySideFastRaisesKAtOnceButMakesATooWetAnswerWait() {
        val config = SpringConfig("dry-side fast", springDrySideFast = true)
        val k0 = start.engine.belief.k
        assertTrue(afterBoneDry(config) > k0 * 1.1)
        assertTrue(afterTooWet(MAIN) < k0 / 1.1, "main lowers K at once on a too-wet answer for this plant")
        assertEquals(k0, afterTooWet(config), 1e-9, "dry-side fast makes that too-wet answer wait for a second")
    }

    @Test
    fun springBothFastOutdoorMovesKAtOnceBothWaysOutdoorsOnly() {
        val config = SpringConfig("both-fast, outdoor", springBothFastOutdoor = true)
        val k0 = start.engine.belief.k
        assertTrue(afterBoneDry(config) > k0 * 1.1)
        assertTrue(afterTooWet(config) < k0 / 1.1)
        val indoor = shrub.copy(place = Place.Indoor(belgrade.lat, LightClass.HIGH))
        val mainIndoor = afterBoneDry(MAIN, indoor)
        assertTrue(afterBoneDry(SpringConfig("both-fast, all plants", springBothFast = true), indoor) > mainIndoor * 1.1)
        assertEquals(mainIndoor, afterBoneDry(config, indoor), 1e-9, "an indoor plant keeps main's rule and waits")
    }

    @Test
    fun noKBeforeFirstWateringLeavesKUntilAWatering() {
        val model = SpringModel(SpringConfig("no K", noKBeforeFirstWatering = true, bothFastAlways = true))
        val date = may.last().date
        val before = model.apply(shrub, start, Event.CheckIn(date, Moisture.BONE_DRY))
        assertEquals(start.engine.belief, before.engine.belief)
        assertTrue(before.engine.depletion > 0.9, "the answer still sets where the soil is")
        val watered = model.apply(shrub, before, Event.Watered(date, ranOutOfBottom = true))
        val after = model.apply(shrub, watered.copy(engine = watered.engine.copy(depletion = 0.3)), Event.CheckIn(date, Moisture.BONE_DRY))
        assertTrue(after.engine.belief.k > start.engine.belief.k * 1.1)
    }

    @Test
    fun springGrowthRampsFromOnset() {
        val g = SpringGrowth(LocalDate(2020, 4, 1), rampDays = 40, factor = 2.0)
        assertEquals(1.0, g.multiplier(LocalDate(2020, 3, 1)))
        assertEquals(1.5, g.multiplier(LocalDate(2020, 4, 21)), 1e-9)
        assertEquals(2.0, g.multiplier(LocalDate(2020, 6, 1)))
    }

    @Test
    fun wetLossAddsUseOnlyWhileTheSoilIsWet() {
        val tp = TruthPlant.draw(shrub, Random(1))
        val obs = belgrade.weather[belgrade.idx(LocalDate(2020, 5, 10))].copy(precipitationMm = 0.0)
        val wet = tp.copy(wetLoss = WetLoss(0.5, 0.2))
        assertTrue(Truth.day(wet, obs, 0.0, 0.0).useMl > Truth.day(tp, obs, 0.0, 0.0).useMl)
        assertEquals(Truth.day(tp, obs, 0.5, 0.5), Truth.day(wet, obs, 0.5, 0.5))
    }
}
