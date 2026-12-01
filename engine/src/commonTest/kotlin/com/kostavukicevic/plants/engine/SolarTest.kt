// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.engine

import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Instant

class SolarTest {

    private val belgrade = TimeZone.of("Europe/Belgrade")

    private fun assertNear(expected: LocalTime, actual: Instant, date: LocalDate) {
        val local = actual.toLocalDateTime(belgrade)
        assertEquals(date, local.date)
        val minutes = abs(local.time.toSecondOfDay() - expected.toSecondOfDay()) / 60.0
        assertTrue(minutes <= 5, "expected $expected, got ${local.time}")
    }

    /**
     * Published values for Belgrade, timeanddate.com/sun/serbia/belgrade (NOAA's method): 1 December 2026 sunrise
     * 06:55, sunset 15:58 (CET, UTC+1); 21 June 2026 sunrise 04:52, sunset 20:27 (CEST, UTC+2). Without the equation
     * of time the December times are 11 minutes late; without the longitude against the zone's offset, 82 minutes.
     */
    @Test
    fun belgradeSunriseAndSunsetMatchThePublishedTimes() {
        val winter = LocalDate(2026, 12, 1)
        val (winterRise, winterSet) = Solar.sunriseSunset(44.8, 20.46, winter, belgrade)!!
        assertNear(LocalTime(6, 55), winterRise, winter)
        assertNear(LocalTime(15, 58), winterSet, winter)
        val summer = LocalDate(2026, 6, 21)
        val (summerRise, summerSet) = Solar.sunriseSunset(44.8, 20.46, summer, belgrade)!!
        assertNear(LocalTime(4, 52), summerRise, summer)
        assertNear(LocalTime(20, 27), summerSet, summer)
    }

    @Test
    fun polarNightAndPolarDayHaveNoSunriseOrSunset() {
        assertNull(Solar.sunriseSunset(78.2, 15.6, LocalDate(2026, 12, 21), TimeZone.UTC))
        assertNull(Solar.sunriseSunset(78.2, 15.6, LocalDate(2026, 6, 21), TimeZone.UTC))
    }
}
