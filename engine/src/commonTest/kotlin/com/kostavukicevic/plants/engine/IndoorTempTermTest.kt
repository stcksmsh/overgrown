// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.engine

import kotlinx.datetime.LocalDate
import kotlinx.datetime.Month
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The indoor temperature term: the warm side as it was, the cold side floored at the vapour pressure ratio (D135). */
class IndoorTempTermTest {

    private val day = WeatherDay(LocalDate(2026, Month.DECEMBER, 19), Coefficients.INDOOR_TEMP_REFERENCE_C, Coefficients.INDOOR_TEMP_REFERENCE_C, 0.0)

    private fun use(roomTempC: Double?) =
        WaterBalance.dailyUseMl(Plant(CareProfile(WaterStrategy.DRY_TOP_PART), canopyWidthCm = 35.0, pot = Pot(5.0), place = Place.Indoor(44.8, LightClass.MEDIUM, roomTempC = roomTempC)), day, 1.0)

    @Test
    fun aVeryColdSpotUsesLessThanAColdRoom() {
        val veryCold = use(Coefficients.ROOM_TEMP_VERY_COLD_C)
        val coldRoom = use(Coefficients.ROOM_TEMP_COLD_ROOM_C)
        assertTrue(veryCold < coldRoom, "very cold $veryCold, cold room $coldRoom")
        assertEquals(0.67, WaterBalance.indoorTempTerm(Coefficients.ROOM_TEMP_VERY_COLD_C), 1e-9)
        assertEquals(0.79, WaterBalance.indoorTempTerm(Coefficients.ROOM_TEMP_COLD_ROOM_C), 1e-9)
        assertEquals(0.88, WaterBalance.indoorTempTerm(Coefficients.ROOM_TEMP_COOL_SPOT_C), 1e-9)
    }

    @Test
    fun theWarmSideAndTheReferenceAreUnchanged() {
        assertEquals(1.0, WaterBalance.indoorTempTerm(Coefficients.INDOOR_TEMP_REFERENCE_C))
        assertEquals(use(null), use(Coefficients.INDOOR_TEMP_REFERENCE_C))
        assertEquals(1.12, WaterBalance.indoorTempTerm(Coefficients.ROOM_TEMP_BY_HEATER_C), 1e-9)
        assertEquals(1 + Coefficients.INDOOR_TERM_BOUND, WaterBalance.indoorTempTerm(35.0))
    }

    @Test
    fun theColdSideStopsAtTheVapourPressureRatio() {
        // FAO-56 Annex 2 Table 2.3: 1.228 kPa at 10 °C, 2.487 kPa at 21 °C.
        assertTrue(abs(WaterBalance.saturationVapourPressureKpa(10.0) - 1.228) < 0.001)
        assertTrue(abs(WaterBalance.saturationVapourPressureKpa(21.0) - 2.487) < 0.001)
        val ratio = WaterBalance.saturationVapourPressureKpa(-20.0) / WaterBalance.saturationVapourPressureKpa(21.0)
        assertEquals(ratio, WaterBalance.indoorTempTerm(-20.0))
        assertTrue(WaterBalance.indoorTempTerm(-20.0) > 0.0)
    }
}
