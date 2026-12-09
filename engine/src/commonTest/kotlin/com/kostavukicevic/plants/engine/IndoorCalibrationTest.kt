// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.engine

import kotlinx.datetime.LocalDate
import kotlinx.datetime.Month
import kotlin.math.abs
import kotlin.test.Test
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
    )

    private val earlyDecember = LocalDate(2026, Month.DECEMBER, 1)
    private val indoorDay = WeatherDay(earlyDecember, Coefficients.INDOOR_TEMP_REFERENCE_C, Coefficients.INDOOR_TEMP_REFERENCE_C, 0.0)
    private val latitude = 44.8

    private fun indoor(strategy: WaterStrategy, litres: Double, heightCm: Double, canopyCm: Double) = Plant(
        CareProfile(strategy),
        canopyWidthCm = canopyCm,
        pot = Pot(litres, heightCm = heightCm),
        place = Place.Indoor(latitude, LightClass.MEDIUM),
    )

    private val anchors = listOf(
        // 1045 -> 1006 -> 978 g over 51.5 h after a drained watering; 876 g before it.
        Anchor("P", indoor(WaterStrategy.DRY_TOP_PART, 1.495, 12.6, 37.0), (1045.0 - 978.0) / 51.5 * 24, 1045.0 - 876.0),
        // 391 -> 373 g over four days, never watered, already fairly dry.
        Anchor("S", indoor(WaterStrategy.DRY_OUT_FULLY, 0.94, 10.8, 14.0), (391.0 - 373.0) / 4, null),
        // 366 -> 311 g over 51.5 h after a watering; a later drained watering 289 -> 463 g.
        Anchor("F", indoor(WaterStrategy.EVENLY_MOIST, 0.725, 9.9, 20.0), (366.0 - 311.0) / 51.5 * 24, 463.0 - 289.0),
    )

    /** One day of the engine from a full pot: the ml it draws, at K = 1. */
    private fun replayedUseMl(plant: Plant): Double {
        val watered = Engine.apply(plant, Engine.initial(plant), Event.Watered(earlyDecember, ranOutOfBottom = true))
        return Engine.advance(plant, watered, indoorDay).depletion * WaterBalance.capacityMl(plant.pot)
    }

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
        for (a in anchors) assertWithinFactorTwo(replayedUseMl(a.plant), a.measuredUseG, "${a.name} use")
    }

    /** The person watered when the pot felt dry, so the like-for-like figure is the refill from the engine's dry fraction. */
    @Test
    fun refillAtDryFractionIsWithinFactorTwoOfWaterHeld() {
        for (a in anchors) {
            val held = a.measuredHeldG ?: continue
            val refill = WaterBalance.dryFraction(a.plant.profile) * WaterBalance.capacityMl(a.plant.pot)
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
        val capacity = WaterBalance.capacityMl(p.plant.pot)
        var s = Engine.apply(p.plant, Engine.initial(p.plant), Event.Watered(earlyDecember, ranOutOfBottom = true))
        val useByDay = (1..8).map {
            val before = s.depletion
            s = Engine.advance(p.plant, s, indoorDay)
            (s.depletion - before) * capacity
        }
        println("P replay, ml/day by day: ${useByDay.map { f(it, 1) }}")
        val wet = useByDay.take(2)
        for ((i, use) in wet.withIndex()) assertWithinFactorTwo(use, p.measuredUseG, "P use day ${i + 1}")
        val dryAverage = useByDay.subList(3, 8).average()
        val measuredDry = 14.0
        assertTrue(dryAverage / measuredDry in 1 / 3.5..3.5, "P days 4-8: predicted $dryAverage, measured $measuredDry")
        assertTrue(dryAverage < wet.average(), "P days 4-8 $dryAverage should be below days 1-2 ${wet.average()}")
    }

    @Test
    fun moreLightOrCanopyNeverMeansLessUse() {
        val base = anchors.first().plant
        val byClass = LightClass.entries.map { replayedUseMl(base.copy(place = Place.Indoor(latitude, it))) }
        assertTrue(byClass.zipWithNext().all { (a, b) -> a < b }, "use by light class $byClass")
        val byCanopy = (5..100 step 5).map { replayedUseMl(base.copy(canopyWidthCm = it.toDouble())) }
        assertTrue(byCanopy.zipWithNext().all { (a, b) -> a < b }, "use by canopy $byCanopy")
    }

    @Test
    fun diagnosisTable() {
        val header = "anchor | ref ml | canopy ratio | light term | temp | humidity | material | K | use pred | use meas | pred/meas | AWF | capacity | refill at dry fraction | held meas"
        val rows = anchors.map { a ->
            val place = a.plant.place as Place.Indoor
            val photoperiod = Solar.dayLengthHours(latitude, earlyDecember.dayOfYear)
            val canopy = WaterBalance.canopyAreaM2(a.plant.canopyWidthCm) / Coefficients.INDOOR_REFERENCE_CANOPY_M2
            val light = WaterBalance.indoorLightTerm(WaterBalance.typicalLux(place.lightClass), photoperiod)
            val temp = WaterBalance.indoorTempTerm(place.roomTempC)
            val humidity = WaterBalance.indoorHumidityTerm(place.dryAir)
            val material = WaterBalance.materialFactor(a.plant.pot.material)
            val product = Coefficients.INDOOR_REFERENCE_USE_ML * canopy * light * temp * humidity * material
            val replayed = replayedUseMl(a.plant)
            assertTrue(abs(product - replayed) < 1e-6, "${a.name}: terms $product, replay $replayed")
            val capacity = WaterBalance.capacityMl(a.plant.pot)
            val refill = WaterBalance.dryFraction(a.plant.profile) * capacity
            listOf(
                a.name, f(Coefficients.INDOOR_REFERENCE_USE_ML, 0), f(canopy, 3), f(light, 3), f(temp), f(humidity), f(material), "1",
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
            println("B canopy ${f(canopyCm, 0)} cm | use pred ${f(low, 1)}-${f(high, 1)} | meas 5-13 | capacity ${f(WaterBalance.capacityMl(potB), 0)} | held meas 108")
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
        /** g/day soon after a full watering, or null if not weighed. */
        val wetUseG: Double?,
        /** g/day near the dry end. */
        val dryUseG: Double,
        /** Replay days (1-based, inclusive) the dry-end figure covers. */
        val dryDays: IntRange,
        /** g taken up by a drained watering from the described state. */
        val uptakeG: Double,
        /** The engine depletion of the described start state. */
        val startDepletion: Double,
    )

    private val fieldAnchors = listOf(
        // Top feels dry at 876 g; 200 ml poured, 1 h drain, kept 127 g (169 g with a short drain).
        // 33, 28, 20 g/day on days 1-3 after watering, then about 14 g/day on days 4-10.
        indoor(WaterStrategy.DRY_TOP_PART, 1.495, 12.6, 37.0).let { FieldAnchor("P", it, (33.0 + 28.0) / 2, 14.0, 4..10, 127.0, WaterBalance.dryFraction(it.profile)) },
        // Bone dry, 150 ml poured, 1 h drain, kept 114 g. Dry pot used about 4.5 falling to 3 g/day.
        indoor(WaterStrategy.DRY_OUT_FULLY, 0.94, 10.8, 14.0).let { FieldAnchor("S", it, null, 3.75, 0..0, 114.0, 1.0) },
        // Part-dry, drained overnight, kept 174 g; then about 51 g/day (404 -> 357 g in 22 h).
        indoor(WaterStrategy.EVENLY_MOIST, 0.725, 9.9, 20.0).let { FieldAnchor("F", it, 51.0, 27.0, 0..0, 174.0, WaterBalance.dryFraction(it.profile)) },
    )

    /** Use by day from a full pot at K = 1, ml, and the first day the engine would prompt. */
    private fun replayFromFull(plant: Plant, days: Int): Pair<List<Double>, Int?> {
        val capacity = WaterBalance.capacityMl(plant.pot)
        val dry = WaterBalance.dryFraction(plant.profile)
        var s = Engine.apply(plant, Engine.initial(plant), Event.Watered(earlyDecember, ranOutOfBottom = true))
        var prompt: Int? = null
        val use = (1..days).map { day ->
            val before = s.depletion
            s = Engine.advance(plant, s, indoorDay)
            if (prompt == null && s.depletion >= dry) prompt = day
            (s.depletion - before) * capacity
        }
        return use to prompt
    }

    @Test
    fun fieldAnchorTable() {
        val header = "anchor | AWF | capacity | dry fraction | wet use pred | wet use meas | dry use pred | dry use meas | " +
            "uptake pred | uptake meas | dose | meas uptake x drain | days full to prompt"
        val rows = fieldAnchors.map { a ->
            val capacity = WaterBalance.capacityMl(a.plant.pot)
            val dry = WaterBalance.dryFraction(a.plant.profile)
            val (use, prompt) = replayFromFull(a.plant, 120)
            // Dry end: the weighed window, or for a pot weighed only when dry, the 4 days after the prompt.
            val dryWindow = if (a.dryDays.first > 0) a.dryDays else (prompt!! + 1)..(prompt + 4)
            val dryPred = use.subList(dryWindow.first - 1, dryWindow.last).average()
            listOf(
                a.name, f(WaterBalance.availableWaterFraction(a.plant.pot), 3), f(capacity, 0), f(dry),
                f(use.take(2).average(), 1), a.wetUseG?.let { f(it, 1) } ?: "-", f(dryPred, 1) + " (days $dryWindow)", f(a.dryUseG, 1),
                f(a.startDepletion * capacity, 0) + " (d=${f(a.startDepletion)})", f(a.uptakeG, 0),
                f(WaterBalance.doseMl(dry, a.plant.pot), 0), f(a.uptakeG * (1 + Coefficients.DOSE_DRAINED_EXTRA), 0),
                prompt.toString(),
            ).joinToString(" | ")
        }
        println((listOf(header) + rows).joinToString("\n"))
    }
}
