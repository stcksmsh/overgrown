// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.engine

import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.Month
import kotlinx.datetime.plus
import kotlin.math.abs
import kotlin.math.ln
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** D141: an indoor plant's light follows its window's seasonal curve, model G-NS of docs/research/seasonal-light.md. */
class SeasonalLightTest {

    private val belgrade = 44.8
    private val sydney = -33.9
    private val facings: List<WindowFacing?> = WindowFacing.entries + null

    private fun daysOf(month: Month): List<LocalDate> {
        val first = LocalDate(2025, month, 1)
        return generateSequence(first) { it.plus(DatePeriod(days = 1)) }.takeWhile { it.month == month }.toList()
    }

    private fun monthMean(lat: Double, facing: WindowFacing?, month: Month) =
        daysOf(month).map { Solar.windowLight(lat, it.dayOfYear, facing) }.average()

    private fun swing(lat: Double, facing: WindowFacing?) = monthMean(lat, facing, Month.JUNE) / monthMean(lat, facing, Month.DECEMBER)

    @Test
    fun verticalBeamMatchesTheResearchScriptsSum() {
        // ra_vertical of docs/research/seasonal-light/compute.py with steps = 144000 (the script's default 1440 is off by up
        // to 0.4 % where the sun sets in front of the plane), printed to 4 decimals.
        val cases = listOf(
            Triple(44.8, 172, 0.0) to 9.6688,
            Triple(44.8, 172, 180.0) to 9.1332,
            Triple(44.8, 172, -90.0) to 23.8642,
            Triple(55.95, 355, 0.0) to 30.1916,
            Triple(-33.9, 100, 37.0) to 3.3614,
        )
        for ((args, expected) in cases) {
            val (lat, day, azimuth) = args
            assertEquals(expected, Solar.verticalBeam(lat, day, azimuth), expected * 0.0002, "Rv at $lat, day $day, azimuth $azimuth")
        }
    }

    @Test
    fun aNorthWindowGetsNoBeamInDecemberAndSomeInJuneAt45N() {
        assertEquals(0.0, Solar.verticalBeam(45.0, 355, Coefficients.WINDOW_AZIMUTH_NORTH_DEG))
        assertTrue(Solar.verticalBeam(45.0, 172, Coefficients.WINDOW_AZIMUTH_NORTH_DEG) > 5.0)
    }

    @Test
    fun belgradeLightTermSwingMatchesTheResearchTable() {
        // Light term June over December, monthly means, G-NS with w = 1.08: compute.py MODEL_NS and its mean of four.
        // Matches the doc's 4.2 table, true term / miss G-NS: N 3.83 / 1.10, E 3.31 / 1.12, S 1.30 / 1.22, W 3.23 / 1.09.
        val expected = mapOf(
            WindowFacing.NORTH to 3.4813, WindowFacing.EAST to 2.9516, WindowFacing.SOUTH to 1.0628,
            WindowFacing.WEST to 2.9516, null to 1.9554,
        )
        // Bright enough that the floor never applies, so the light term's ratio is the curve's to the power 0.8.
        val lux = 20_000.0
        for ((facing, ratio) in expected) {
            val place = Place.Indoor(belgrade, LightClass.DIRECT, lux, windowFacing = facing, lightSetOn = LocalDate(2025, Month.MARCH, 20))
            fun term(month: Month) = WaterBalance.indoorLightTerm(lux, daysOf(month).map { WaterBalance.indoorLightHours(place, it) }.average())
            val got = term(Month.JUNE) / term(Month.DECEMBER)
            assertEquals(ratio, got, ratio * 0.01, "light term June / December, $facing")
        }
    }

    @Test
    fun eastAndWestFollowRaAlone() {
        // A beam term on an east or west window would lift its curve above Ra.
        for (day in 1..365) {
            val ra = Solar.extraterrestrialRadiation(belgrade, day)
            assertEquals(ra, Solar.windowLight(belgrade, day, WindowFacing.EAST), "east, day $day")
            assertEquals(ra, Solar.windowLight(belgrade, day, WindowFacing.WEST), "west, day $day")
        }
    }

    @Test
    fun notSureIsTheMeanOfTheFour() {
        for (day in listOf(1, 80, 172, 266, 355)) {
            val mean = WindowFacing.entries.map { Solar.windowLight(belgrade, day, it) }.average()
            assertEquals(mean, Solar.windowLight(belgrade, day, null), mean * 1e-12, "day $day")
        }
    }

    @Test
    fun aSouthWindowAt37NGetsMoreInDecemberThanInJune() {
        assertTrue(Solar.windowLight(37.4, 355, WindowFacing.SOUTH) > Solar.windowLight(37.4, 172, WindowFacing.SOUTH))
    }

    @Test
    fun inSydneyTheNorthWindowSwingsLeast() {
        val ra = (Month.JUNE to Month.DECEMBER).let { (jun, dec) ->
            daysOf(jun).map { Solar.extraterrestrialRadiation(sydney, it.dayOfYear) }.average() /
                daysOf(dec).map { Solar.extraterrestrialRadiation(sydney, it.dayOfYear) }.average()
        }
        val north = swing(sydney, WindowFacing.NORTH)
        // compute.py, G-NS: N 1.07, E and W 0.37 (Ra), S 0.31.
        assertEquals(1.0706, north, 0.01)
        assertEquals(0.3075, swing(sydney, WindowFacing.SOUTH), 0.005)
        assertTrue(north > ra && swing(sydney, WindowFacing.SOUTH) < ra)
        for (other in listOf(WindowFacing.EAST, WindowFacing.SOUTH, WindowFacing.WEST, null)) {
            assertTrue(abs(ln(north)) < abs(ln(swing(sydney, other))), "north swings less than $other")
        }
    }

    @Test
    fun onTheDayTheLightWasSetTheTermIsTheDayLengthOneExactly() {
        val plant = { place: Place.Indoor -> Plant(CareProfile(WaterStrategy.DRY_TOP_PART), 30.0, Pot(2.0), place) }
        for (lat in listOf(belgrade, sydney, 55.95, 70.0)) {
            for (facing in facings) {
                val days = listOf(LocalDate(2026, 1, 3), LocalDate(2026, 6, 21), LocalDate(2026, 12, 19))
                // Polar night at 70 N has its own rule, below.
                for (set in days.filter { Solar.dayLengthHours(lat, it.dayOfYear) > 0 }) {
                    val unscaled = Place.Indoor(lat, LightClass.MEDIUM)
                    val scaled = unscaled.copy(windowFacing = facing, lightSetOn = set)
                    assertEquals(Solar.dayLengthHours(lat, set.dayOfYear), WaterBalance.indoorLightHours(scaled, set))
                    val day = WeatherDay(set, 21.0, 21.0, 0.0)
                    assertEquals(WaterBalance.dailyUseMl(plant(unscaled), day, 1.0), WaterBalance.dailyUseMl(plant(scaled), day, 1.0))
                }
            }
        }
    }

    @Test
    fun withNoSetDayTheLightKeepsTheDayLength() {
        val place = Place.Indoor(belgrade, LightClass.MEDIUM, windowFacing = WindowFacing.SOUTH)
        for (day in daysOf(Month.JUNE)) assertEquals(Solar.dayLengthHours(belgrade, day.dayOfYear), WaterBalance.indoorLightHours(place, day))
    }

    @Test
    fun beforeTheSetDayTheLightKeepsTheDayLength() {
        // A replay of the days before the light was set is what it was before, so K learned then does not change.
        val place = Place.Indoor(belgrade, LightClass.MEDIUM, windowFacing = WindowFacing.NORTH, lightSetOn = LocalDate(2025, 7, 1))
        for (day in daysOf(Month.JUNE)) assertEquals(Solar.dayLengthHours(belgrade, day.dayOfYear), WaterBalance.indoorLightHours(place, day))
        assertTrue(WaterBalance.indoorLightHours(place, LocalDate(2025, 12, 1)) < Solar.dayLengthHours(belgrade, LocalDate(2025, 12, 1).dayOfYear))
    }

    @Test
    fun aDecemberAndAJuneSetPlantAgreeOnTheSameDay() {
        // The same spot: a December reading is lower than a June one by the curve's own ratio, so both predict alike.
        val dec = LocalDate(2026, 12, 21)
        val jun = LocalDate(2026, 6, 21)
        val target = LocalDate(2027, 3, 1)
        for (facing in facings) {
            val f = Solar.windowLight(belgrade, jun.dayOfYear, facing) / Solar.windowLight(belgrade, dec.dayOfYear, facing)
            val luxDec = 1000.0
            val luxJun = luxDec * f * Solar.dayLengthHours(belgrade, dec.dayOfYear) / Solar.dayLengthHours(belgrade, jun.dayOfYear)
            val a = WaterBalance.indoorLightHours(Place.Indoor(belgrade, LightClass.MEDIUM, windowFacing = facing, lightSetOn = dec), target) * luxDec
            val b = WaterBalance.indoorLightHours(Place.Indoor(belgrade, LightClass.MEDIUM, windowFacing = facing, lightSetOn = jun), target) * luxJun
            assertEquals(a, b, a * 1e-9, "$facing")
        }
    }

    @Test
    fun pastTheLimitLatitudeTheCurveIsThe66NOneAndStaysFinite() {
        for (facing in facings) {
            for (day in 1..365) {
                val at70 = Solar.windowLight(70.0, day, facing)
                assertEquals(Solar.windowLight(66.0, day, facing), at70, "day $day, $facing")
                assertTrue(at70 > 0.0 && at70.isFinite(), "day $day, $facing")
                assertEquals(Solar.windowLight(-66.0, day, facing), Solar.windowLight(-80.0, day, facing))
            }
        }
    }

    @Test
    fun theRatioIsHeldNearThePole() {
        // At 66 N a north window's curve rises about 1300-fold from December to June; the ratio stops at the bound.
        val place = Place.Indoor(69.6, LightClass.MEDIUM, windowFacing = WindowFacing.NORTH, lightSetOn = LocalDate(2026, 12, 21))
        // Set in polar night: the day length at 66 N stands in for the zero one.
        assertEquals(0.0, Solar.dayLengthHours(69.6, LocalDate(2026, 12, 21).dayOfYear))
        val set = Solar.dayLengthHours(66.0, LocalDate(2026, 12, 21).dayOfYear)
        assertEquals(set, WaterBalance.indoorLightHours(place, LocalDate(2026, 12, 21)))
        assertEquals(set * Coefficients.WINDOW_LIGHT_RATIO_MAX, WaterBalance.indoorLightHours(place, LocalDate(2027, 6, 21)), 1e-9)
        val summer = place.copy(lightSetOn = LocalDate(2026, 6, 21))
        val june = Solar.dayLengthHours(69.6, LocalDate(2026, 6, 21).dayOfYear)
        assertEquals(june / Coefficients.WINDOW_LIGHT_RATIO_MAX, WaterBalance.indoorLightHours(summer, LocalDate(2026, 12, 21)), 1e-9)
    }

    @Test
    fun theBoundChangesNothingAtTheCheckedSites() {
        for (lat in listOf(37.4, belgrade, 55.95, sydney)) {
            for (facing in facings) {
                val curve = (1..365).map { Solar.windowLight(lat, it, facing) }
                assertTrue(curve.max() / curve.min() < Coefficients.WINDOW_LIGHT_RATIO_MAX, "$lat $facing")
            }
        }
    }
}
