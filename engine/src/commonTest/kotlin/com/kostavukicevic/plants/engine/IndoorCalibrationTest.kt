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
}
