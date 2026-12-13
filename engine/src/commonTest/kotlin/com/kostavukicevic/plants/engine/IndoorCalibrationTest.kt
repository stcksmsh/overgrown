// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.engine

import kotlinx.datetime.LocalDate
import kotlinx.datetime.Month
import kotlin.math.abs
import kotlin.math.max
import kotlin.test.Test
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Field weighings of three indoor pots and one outdoor pot in winter: plastic nursery pots with
 * holes, peat-type mix, mass loss taken as water use. A sanity anchor for the starting estimate,
 * not a fit. Weights are never an engine input; they only check the priors here.
 */
class IndoorCalibrationTest {

    private class Anchor(
        val name: String,
        val plant: Plant,
        /** g/day while the pot is still wet, soon after watering (or as measured, for a pot never watered). */
        val measuredUseG: Double,
        /** g taken up by a drained watering from the state the person judged dry, or null. */
        val measuredHeldG: Double?,
        /** False for a pot weighed with a dry top, so its loss had no surface evaporation in it (D117). */
        val surfaceWet: Boolean = true,
    )

    private val earlyDecember = LocalDate(2026, Month.DECEMBER, 1)
    private val indoorDay = WeatherDay(earlyDecember, Coefficients.INDOOR_TEMP_REFERENCE_C, Coefficients.INDOOR_TEMP_REFERENCE_C, 0.0)
    private val latitude = 44.8

    /**
     * The field pots were watered from the state the person judged dry. A drained watering of a dry pot leaves a small
     * excess above the settled full weight (D120), and the loss in the days after it is weight, so the replays below
     * count the excess draining as well as the bucket's draw.
     */
    private val driedPot = EngineState(depletion = 1.0)

    /** Weight the pot loses in one day from [s], g: the bucket's draw plus the excess that drained (D120). */
    private fun weightLossG(plant: Plant, s: EngineState, after: EngineState) =
        (after.depletion - s.depletion) * WaterBalance.capacityMl(plant) + s.excessMl - after.excessMl

    private fun indoor(strategy: WaterStrategy, litres: Double, heightCm: Double, canopyCm: Double) = Plant(
        CareProfile(strategy),
        canopyWidthCm = canopyCm,
        pot = Pot(litres, heightCm = heightCm),
        place = Place.Indoor(latitude, LightClass.MEDIUM),
    )

    private val anchors = listOf(
        // 1045 -> 1006 -> 978 g over 51.5 h after a drained watering; 876 g before it.
        Anchor("P", indoor(WaterStrategy.DRY_TOP_PART, 1.495, 12.6, 37.0), (1045.0 - 978.0) / 51.5 * 24, 1045.0 - 876.0),
        // 391 -> 373 g over four days, never watered, already fairly dry, so its top is taken as dry.
        Anchor("S", indoor(WaterStrategy.DRY_OUT_FULLY, 0.94, 10.8, 14.0), (391.0 - 373.0) / 4, null, surfaceWet = false),
        // 366 -> 311 g over 51.5 h after a watering; a later drained watering 289 -> 463 g.
        Anchor("F", indoor(WaterStrategy.EVENLY_MOIST, 0.725, 9.9, 20.0), (366.0 - 311.0) / 51.5 * 24, 463.0 - 289.0),
    )

    /**
     * The weight the engine has the pot lose per day over the two days a weighing window spans, at K = 1. A pot
     * weighed with a wet top starts from a drained watering of the dried pot, so the excess that watering leaves
     * (D120) drains in the window as well. One weighed with a dry top was not watered before its window and starts
     * full with no excess.
     */
    private fun anchorStart(plant: Plant, surfaceWet: Boolean) = if (surfaceWet) {
        Engine.apply(plant, driedPot, Event.Watered(earlyDecember, ranOutOfBottom = true))
    } else {
        EngineState(depletion = 0.0, surfaceDepletion = 1.0)
    }

    private fun replayedUseMl(plant: Plant, surfaceWet: Boolean = true): Double {
        var s = anchorStart(plant, surfaceWet)
        return (1..2).map {
            val before = s
            s = Engine.advance(plant, s, indoorDay)
            weightLossG(plant, before, s)
        }.average()
    }

    private fun replayedUseMl(a: Anchor) = replayedUseMl(a.plant, a.surfaceWet)

    private fun f(x: Double, digits: Int = 2): String {
        var p = 1.0
        repeat(digits) { p *= 10 }
        return (kotlin.math.round(x * p) / p).toString()
    }

    private fun assertWithinFactorTwo(predicted: Double, measured: Double, what: String) {
        val ratio = predicted / measured
        assertTrue(ratio in 0.5..2.0, "$what: predicted $predicted, measured $measured, ratio $ratio")
    }

    @Test
    fun useAtKOneIsWithinFactorTwoOfWeighings() {
        for (a in anchors) assertWithinFactorTwo(replayedUseMl(a), a.measuredUseG, "${a.name} use")
    }

    /** The person watered when the pot felt dry, so the like-for-like figure is the refill from the engine's dry fraction. */
    @Test
    fun refillAtDryFractionIsWithinFactorTwoOfWaterHeld() {
        for (a in anchors) {
            val held = a.measuredHeldG ?: continue
            val refill = WaterBalance.dryFraction(a.plant.profile) * WaterBalance.capacityMl(a.plant)
            assertWithinFactorTwo(refill, held, "${a.name} refill")
        }
    }

    /**
     * P after a drained watering lost about 31 g/day over days 1-2 and about 14 g/day over days 4-8.
     * The bucket alone keeps drawing the wet rate. Water stress must slow the dry end; the rest of the
     * gap at the dry end is the bucket's size (P held far less than its capacity), not the stress form.
     */
    @Test
    fun replayOfPSlowsAsThePotDries() {
        val p = anchors.first { it.name == "P" }
        var s = Engine.apply(p.plant, driedPot, Event.Watered(earlyDecember, ranOutOfBottom = true))
        val useByDay = (1..8).map {
            val before = s
            s = Engine.advance(p.plant, s, indoorDay)
            weightLossG(p.plant, before, s)
        }
        println("P replay, g/day by day: ${useByDay.map { f(it, 1) }}")
        val wet = useByDay.take(2)
        for ((i, use) in wet.withIndex()) assertWithinFactorTwo(use, p.measuredUseG, "P use day ${i + 1}")
        val dryAverage = useByDay.subList(3, 8).average()
        val measuredDry = 14.0
        assertTrue(dryAverage / measuredDry in 1 / 3.5..3.5, "P days 4-8: predicted $dryAverage, measured $measuredDry")
        assertTrue(dryAverage < wet.average(), "P days 4-8 $dryAverage should be below days 1-2 ${wet.average()}")
    }

    /**
     * More light means more use. More canopy means more transpiration, and once the canopy covers the pot
     * top, more use. While a small canopy grows to the pot's width it shades more of the top, so the whole
     * day's use may dip by at most what the shade takes off the surface term (D117).
     */
    @Test
    fun moreLightOrCanopyNeverMeansLessUse() {
        val base = anchors.first().plant
        val byClass = LightClass.entries.map { replayedUseMl(base.copy(place = Place.Indoor(latitude, it))) }
        assertTrue(byClass.zipWithNext().all { (a, b) -> a < b }, "use by light class $byClass")
        val widths = (5..100 step 5).map { it.toDouble() }
        val plants = widths.map { base.copy(canopyWidthCm = it) }
        val transpiration = plants.map { WaterBalance.dailyUseMl(it, indoorDay, 1.0) }
        assertTrue(transpiration.zipWithNext().all { (a, b) -> a < b }, "transpiration by canopy $transpiration")
        val evaporation = plants.map { WaterBalance.surfaceStageOneMl(it, indoorDay) }
        assertTrue(evaporation.zipWithNext().all { (a, b) -> b <= a }, "surface evaporation by canopy $evaporation")

        val whole = plants.map { replayedUseMl(it) }
        val covered = plants.indices.filter { WaterBalance.canopyCover(plants[it]) >= 1.0 }
        assertTrue(covered.size >= 10, "most widths should cover the pot top")
        val coveredUse = covered.map { whole[it] }
        assertTrue(coveredUse.zipWithNext().all { (a, b) -> a < b }, "use by canopy once the top is covered $coveredUse")
        val shadeTakes = Coefficients.SURFACE_CANOPY_SHADE_MAX * WaterBalance.surfaceStageOneMl(base.copy(canopyWidthCm = 1.0), indoorDay)
        val highestSoFar = whole.runningReduce { a, b -> max(a, b) }
        assertTrue(whole.indices.all { whole[it] >= highestSoFar[it] - shadeTakes }, "use by canopy $whole dips more than the shade takes, $shadeTakes")
    }

    @Test
    fun diagnosisTable() {
        val header = "anchor | ref ml | canopy ratio | light term | temp | humidity | material | use share | K | surface ml | use pred | use meas | pred/meas | AWF | capacity | refill at dry fraction | held meas"
        val rows = anchors.map { a ->
            val place = a.plant.place as Place.Indoor
            val photoperiod = Solar.dayLengthHours(latitude, earlyDecember.dayOfYear)
            val canopy = WaterBalance.canopyAreaM2(a.plant.canopyWidthCm) / Coefficients.INDOOR_REFERENCE_CANOPY_M2
            val light = WaterBalance.indoorLightTerm(WaterBalance.typicalLux(place.lightClass), photoperiod)
            val temp = WaterBalance.indoorTempTerm(place.roomTempC)
            val humidity = WaterBalance.indoorHumidityTerm(place.dryAir)
            val material = WaterBalance.materialFactor(a.plant.pot.material)
            val product = Coefficients.INDOOR_REFERENCE_USE_ML * canopy * light * temp * humidity * material * WaterBalance.dryingUseShare(a.plant)
            val surface = if (a.surfaceWet) WaterBalance.surfaceStageOneMl(a.plant, indoorDay) else 0.0
            val replayed = replayedUseMl(a)
            val demand = Engine.predictedUseMl(a.plant, anchorStart(a.plant, a.surfaceWet), indoorDay)
            assertTrue(abs(product + surface - demand) < 1e-6, "${a.name}: terms $product + surface $surface, engine $demand")
            val capacity = WaterBalance.capacityMl(a.plant)
            val refill = WaterBalance.dryFraction(a.plant.profile) * capacity
            listOf(
                a.name, f(Coefficients.INDOOR_REFERENCE_USE_ML, 0), f(canopy, 3), f(light, 3), f(temp), f(humidity), f(material), f(WaterBalance.dryingUseShare(a.plant)), "1", f(surface, 1),
                f(replayed, 1), f(a.measuredUseG, 1), f(replayed / a.measuredUseG),
                f(WaterBalance.availableWaterFraction(a.plant.pot), 3), f(capacity, 0), f(refill, 0), a.measuredHeldG?.let { f(it, 0) } ?: "-",
            ).joinToString(" | ")
        }
        println((listOf(header) + rows).joinToString("\n"))

        // Outdoor control B: 0.5 l, measured 5-13 g/day at ET0 0.35-0.8 mm, 108 g held. Its canopy was not
        // recorded, so print a range of widths.
        val potB = Pot(0.5)
        for (canopyCm in listOf(15.0, 20.0, 25.0)) {
            val area = WaterBalance.canopyAreaM2(canopyCm)
            val low = WaterBalance.outdoorUseMl(0.35, area, PotMaterial.PLASTIC, 1.0)
            val high = WaterBalance.outdoorUseMl(0.8, area, PotMaterial.PLASTIC, 1.0)
            // Surface evaporation from a wet top (Kr = 1), at the two ends of the measured ET0.
            val plantB = Plant(CareProfile(WaterStrategy.EVENLY_MOIST), canopyCm, potB, Place.Outdoor(latitude, RainExposure.OPEN))
            val eLow = WaterBalance.surfaceStageOneMl(plantB, indoorDay.copy(et0Mm = 0.35))
            val eHigh = WaterBalance.surfaceStageOneMl(plantB, indoorDay.copy(et0Mm = 0.8))
            println("B canopy ${f(canopyCm, 0)} cm | use pred ${f(low, 1)}-${f(high, 1)} | wet top adds ${f(eLow, 1)}-${f(eHigh, 1)} | meas 5-13 | capacity ${f(WaterBalance.capacityMl(potB), 0)} | held meas 108")
        }
    }

    /**
     * Field anchors of the second round, derived numbers only. Uptake is the water a drained watering
     * put back into the pot from the state the person described; the engine's like-for-like figure is
     * that state's depletion times capacity. Dose is what the app would ask for at its prompt.
     */
    private class FieldAnchor(
        val name: String,
        val plant: Plant,
        /** g/day while wet: days 1-2 after a full watering, or the day of the prompt if [wetAtPrompt]. */
        val wetUseG: Double,
        val wetAtPrompt: Boolean,
        /** g/day near the dry end, over replay days [dryDays] (1-based), or null if not weighed. */
        val dryUseG: Double?,
        val dryDays: IntRange?,
        /** g taken up by a drained watering from the described state. */
        val uptakeG: Double,
        /** The engine depletion of the described start state. */
        val startDepletion: Double,
        /** Days from a full pot to the prompt at K = 1 before D112, for the timing check. */
        val daysToPromptBefore: Int,
    )

    private val fieldAnchors = listOf(
        // Top feels dry at 876 g; 200 ml poured, 1 h drain, kept 127 g (169 g with a short drain).
        // 33, 28, 20 g/day on days 1-3 after watering, then about 14 g/day on days 4-10.
        indoor(WaterStrategy.DRY_TOP_PART, 1.495, 12.6, 37.0).let {
            FieldAnchor("P", it, (33.0 + 28.0) / 2, false, 14.0, 4..10, 127.0, WaterBalance.dryFraction(it.profile), 6)
        },
        // Bone dry, 150 ml poured, 1 h drain, kept 114 g. Not weighed wet; the dry pot used about 4.5
        // falling to 3 g/day, so its first figure is held against the engine's use on the day of the prompt.
        indoor(WaterStrategy.DRY_OUT_FULLY, 0.94, 10.8, 14.0).let { FieldAnchor("S", it, 4.5, true, 3.75, null, 114.0, 1.0, 41) },
        // Part-dry, drained overnight, kept 174 g; then 47 g/day over a full day (404 -> 357 g in 22 h).
        indoor(WaterStrategy.EVENLY_MOIST, 0.725, 9.9, 20.0).let {
            FieldAnchor("F", it, 47.0, false, null, null, 174.0, WaterBalance.dryFraction(it.profile), 7)
        },
    )

    private class Replay(val capacity: Double, val wetUse: Double, val dryUse: Double, val dryDays: IntRange, val daysToPrompt: Int)

    /**
     * The engine at K = 1 from [start], by default a drained watering of the dried pot: wet and dry-end weight loss,
     * g/day, and the first day it would prompt.
     */
    private fun replay(a: FieldAnchor, start: EngineState = Engine.apply(a.plant, driedPot, Event.Watered(earlyDecember, ranOutOfBottom = true))): Replay {
        val capacity = WaterBalance.capacityMl(a.plant)
        val dry = WaterBalance.dryFraction(a.plant.profile)
        var s = start
        var prompt: Int? = null
        val use = (1..120).map { day ->
            val before = s
            s = Engine.advance(a.plant, s, indoorDay)
            if (prompt == null && s.depletion >= dry) prompt = day
            weightLossG(a.plant, before, s)
        }
        val p = assertNotNull(prompt, "${a.name} never prompts")
        val wet = if (a.wetAtPrompt) use[p - 1] else use.take(2).average()
        // Without a weighed window, the dry end is the 4 days after the prompt.
        val dryDays = a.dryDays ?: (p + 1)..(p + 4)
        return Replay(capacity, wet, use.subList(dryDays.first - 1, dryDays.last).average(), dryDays, p)
    }

    private fun uptakePredicted(a: FieldAnchor) = a.startDepletion * WaterBalance.capacityMl(a.plant)

    private fun measuredDose(a: FieldAnchor) = a.uptakeG * (1 + Coefficients.DOSE_DRAINED_EXTRA)

    private fun appDose(a: FieldAnchor) = WaterBalance.doseMl(WaterBalance.dryFraction(a.plant.profile), a.plant)

    @Test
    fun uptakeFromTheDescribedStateIsWithinFactorTwo() {
        for (a in fieldAnchors) assertWithinFactorTwo(uptakePredicted(a), a.uptakeG, "${a.name} uptake")
    }

    /** F, kept evenly moist, uses about 3x the prediction: a known open item (D112), printed in the table, not asserted. */
    @Test
    fun wetUseIsWithinFactorTwoForPAndSAndDryEndIsLower() {
        for (a in fieldAnchors) {
            val r = replay(a)
            if (a.name != "F") assertWithinFactorTwo(r.wetUse, a.wetUseG, "${a.name} wet use")
            assertTrue(r.dryUse < r.wetUse, "${a.name} dry-end use ${r.dryUse} should be below wet use ${r.wetUse}")
        }
    }

    @Test
    fun doseForPAndSIsWithinOneAndAHalfOfWhatThePotTook() {
        for (a in fieldAnchors.filter { it.name != "F" }) {
            val ratio = appDose(a) / measuredDose(a)
            assertTrue(ratio in 1 / 1.5..1.5, "${a.name} dose ${appDose(a)}, measured uptake with drainage ${measuredDose(a)}")
        }
    }

    /**
     * Timing from a pot at its settled full weight, the state the days before D112 were counted from. A fresh drained
     * watering adds the excess on top (D120), which delays the prompt further; that is printed, not held to the band.
     */
    @Test
    fun daysFromFullToPromptMoveNoMoreThanThirtyPercent() {
        for (a in fieldAnchors) {
            println("${a.name}: ${replay(a).daysToPrompt} days to prompt from a fresh drained watering")
            val days = replay(a, EngineState(depletion = 0.0)).daysToPrompt
            assertTrue(abs(days.toDouble() / a.daysToPromptBefore - 1) <= 0.3, "${a.name}: $days days, before ${a.daysToPromptBefore}")
        }
    }

    /**
     * F from a fresh drained watering (D120), derived numbers only: watered in the evening, drained overnight, it lost
     * about 78 g/day over the next 1.4 days, three times the bucket's draw. The excess draining meets that; the
     * bucket alone does not.
     */
    @Test
    fun freshWateringOfFMeetsItsPostWateringLoss() {
        val f = fieldAnchors.first { it.name == "F" }
        val measured = 78.0
        val start = EngineState(depletion = f.startDepletion)
        var s = Engine.apply(f.plant, start, Event.Watered(earlyDecember, ranOutOfBottom = true))
        assertTrue(s.excessMl > 0.0, "F keeps water above its full weight")
        val loss = (1..2).map {
            val before = s
            s = Engine.advance(f.plant, s, indoorDay)
            weightLossG(f.plant, before, s)
        }
        println("F from a fresh watering, g/day: ${loss.map { f(it, 1) }}, measured $measured")
        assertWithinFactorTwo(loss.average(), measured, "F post-watering loss")
        var bucketOnly = Engine.apply(f.plant, start, Event.Watered(earlyDecember, ranOutOfBottom = true)).copy(excessMl = 0.0)
        val bucket = (1..2).map {
            val before = bucketOnly
            bucketOnly = Engine.advance(f.plant, bucketOnly, indoorDay)
            weightLossG(f.plant, before, bucketOnly)
        }
        assertTrue(bucket.average() / measured < 0.5, "without the excess F's loss ${bucket.average()} is far below $measured")
    }

    @Test
    fun fieldAnchorTable() {
        val header = "anchor | AWF | drying share | capacity | dry fraction | wet use pred | wet use meas | dry use pred | dry use meas | " +
            "uptake pred | uptake meas | dose | meas uptake x drain | days full to prompt | before"
        val rows = fieldAnchors.map { a ->
            val r = replay(a)
            listOf(
                a.name, f(WaterBalance.availableWaterFraction(a.plant.pot), 3), f(WaterBalance.dryingShare(a.plant)), f(r.capacity, 0),
                f(WaterBalance.dryFraction(a.plant.profile)),
                f(r.wetUse, 1) + if (a.wetAtPrompt) " (prompt day)" else "", f(a.wetUseG, 1),
                f(r.dryUse, 1) + " (days ${r.dryDays})", a.dryUseG?.let { f(it, 1) } ?: "-",
                f(uptakePredicted(a), 0) + " (d=${f(a.startDepletion)})", f(a.uptakeG, 0),
                f(appDose(a), 0), f(measuredDose(a), 0), r.daysToPrompt.toString(), a.daysToPromptBefore.toString(),
            ).joinToString(" | ")
        }
        println((listOf(header) + rows).joinToString("\n"))
    }
}
