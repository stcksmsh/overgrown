// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.engine

import com.kostavukicevic.plants.engine.Coefficients.HARGREAVES_COEFFICIENT
import com.kostavukicevic.plants.engine.Coefficients.HARGREAVES_TEMP_OFFSET_C
import com.kostavukicevic.plants.engine.Coefficients.MJ_TO_MM
import com.kostavukicevic.plants.engine.Coefficients.SOLAR_CONSTANT
import com.kostavukicevic.plants.engine.Coefficients.WINDOW_AZIMUTH_NORTH_DEG
import com.kostavukicevic.plants.engine.Coefficients.WINDOW_AZIMUTH_SOUTH_DEG
import com.kostavukicevic.plants.engine.Coefficients.WINDOW_LATITUDE_LIMIT_DEG
import com.kostavukicevic.plants.engine.Coefficients.WINDOW_SUN_WEIGHT
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.atTime
import kotlinx.datetime.offsetAt
import kotlinx.datetime.toInstant
import kotlin.math.PI
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

/** Solar geometry and reference evapotranspiration, FAO-56 chapter 3. */
object Solar {

    private fun inverseRelativeDistance(dayOfYear: Int) = 1 + 0.033 * cos(2 * PI * dayOfYear / 365)

    private fun declination(dayOfYear: Int) = 0.409 * sin(2 * PI * dayOfYear / 365 - 1.39)

    /** Sunset hour angle in radians. Clamped so polar day and night stay finite. */
    private fun sunsetHourAngle(latitudeDeg: Double, dayOfYear: Int): Double {
        val x = -tan(latitudeDeg * PI / 180) * tan(declination(dayOfYear))
        return acos(x.coerceIn(-1.0, 1.0))
    }

    /** Extraterrestrial radiation Ra, MJ m-2 day-1 (FAO-56 eq. 21). */
    fun extraterrestrialRadiation(latitudeDeg: Double, dayOfYear: Int): Double {
        val phi = latitudeDeg * PI / 180
        val decl = declination(dayOfYear)
        val ws = sunsetHourAngle(latitudeDeg, dayOfYear)
        return 24 * 60 / PI * SOLAR_CONSTANT * inverseRelativeDistance(dayOfYear) *
            (ws * sin(phi) * sin(decl) + cos(phi) * cos(decl) * sin(ws))
    }

    /**
     * Extraterrestrial beam on a vertical plane facing [azimuthDeg] (degrees from south, west positive, the PVGIS
     * convention), MJ m-2 day-1: the solar constant times dr times the cosine of incidence, integrated over the hours the
     * sun is up and in front of the plane. The closed form of `ra_vertical` in docs/research/seasonal-light/compute.py,
     * with FAO-56's declination and sunset hour angle; signed latitude, so the southern hemisphere needs no special case.
     */
    fun verticalBeam(latitudeDeg: Double, dayOfYear: Int, azimuthDeg: Double): Double {
        val phi = latitudeDeg * PI / 180
        val decl = declination(dayOfYear)
        val a = azimuthDeg * PI / 180
        // The plane's outward normal, east and north components; cos(incidence) = p + q cos h + r sin h at hour angle h.
        val normalEast = -sin(a)
        val normalNorth = -cos(a)
        val p = normalNorth * cos(phi) * sin(decl)
        val q = -normalNorth * sin(phi) * cos(decl)
        val r = -normalEast * cos(decl)
        val m = sqrt(q * q + r * r)
        val ws = sunsetHourAngle(latitudeDeg, dayOfYear)
        // p + m cos(h - theta) is positive for h within theta +- half; that arc, taken around the circle, meets the day.
        val integral = if (m == 0.0) {
            if (p > 0) 2 * ws * p else 0.0
        } else {
            val theta = atan2(r, q)
            val c = -p / m
            if (c >= 1) {
                0.0
            } else {
                val half = if (c <= -1) PI else acos(c)
                (-1..1).sumOf { k ->
                    val lo = maxOf(-ws, theta - half + 2 * PI * k)
                    val hi = minOf(ws, theta + half + 2 * PI * k)
                    if (hi > lo) p * (hi - lo) + m * (sin(hi - theta) - sin(lo - theta)) else 0.0
                }
            }
        }
        return 24 * 60 / PI * SOLAR_CONSTANT * inverseRelativeDistance(dayOfYear) * integral / 2
    }

    /**
     * The seasonal curve of a window's light, model G-NS of docs/research/seasonal-light.md section 6: Ra for an east or
     * west window, Ra plus [WINDOW_SUN_WEIGHT] times the window's own [verticalBeam] for a north or south one, and the
     * mean of the four for [facing] null (not sure). Only ratios of it are used. Evaluated at the latitude held within
     * [WINDOW_LATITUDE_LIMIT_DEG], where the sun rises every day, so the curve never reaches zero.
     */
    fun windowLight(latitudeDeg: Double, dayOfYear: Int, facing: WindowFacing?): Double {
        val lat = latitudeDeg.coerceIn(-WINDOW_LATITUDE_LIMIT_DEG, WINDOW_LATITUDE_LIMIT_DEG)
        val ra = extraterrestrialRadiation(lat, dayOfYear)
        fun beam(azimuthDeg: Double) = WINDOW_SUN_WEIGHT * verticalBeam(lat, dayOfYear, azimuthDeg)
        return when (facing) {
            WindowFacing.EAST, WindowFacing.WEST -> ra
            WindowFacing.NORTH -> ra + beam(WINDOW_AZIMUTH_NORTH_DEG)
            WindowFacing.SOUTH -> ra + beam(WINDOW_AZIMUTH_SOUTH_DEG)
            null -> ra + (beam(WINDOW_AZIMUTH_NORTH_DEG) + beam(WINDOW_AZIMUTH_SOUTH_DEG)) / 4
        }
    }

    /** Day length in hours (FAO-56 eq. 34). */
    fun dayLengthHours(latitudeDeg: Double, dayOfYear: Int): Double =
        24 / PI * sunsetHourAngle(latitudeDeg, dayOfYear)

    /**
     * Whether nights are longer than days at this latitude, equinox to equinox: the cold half of the year by the sun,
     * not the month, so June is in it south of the equator. Never on the equator itself.
     */
    fun longNights(latitudeDeg: Double, dayOfYear: Int): Boolean = latitudeDeg * declination(dayOfYear) < 0

    /**
     * Sunrise and sunset on [date] at a place, or null where the sun stays up or down all day. The sun's centre at
     * -0.833 degrees, the usual allowance for refraction and the sun's radius (NOAA solar calculator), with the
     * FAO-56 declination. Solar noon is 12:00 local time moved by the place's longitude against [zone]'s UTC offset
     * that day, 4 minutes per degree, and by the equation of time (FAO-56 eq. 32-33).
     */
    fun sunriseSunset(latitudeDeg: Double, longitudeDeg: Double, date: LocalDate, zone: TimeZone): Pair<Instant, Instant>? {
        val dayOfYear = date.dayOfYear
        val phi = latitudeDeg * PI / 180
        val decl = declination(dayOfYear)
        val x = (sin(-0.833 * PI / 180) - sin(phi) * sin(decl)) / (cos(phi) * cos(decl))
        if (x < -1 || x > 1) return null
        val halfDayHours = acos(x) * 12 / PI
        val utcOffsetHours = zone.offsetAt(date.atTime(12, 0).toInstant(zone)).totalSeconds / 3600.0
        val b = 2 * PI * (dayOfYear - 81) / 364
        val equationOfTimeHours = 0.1645 * sin(2 * b) - 0.1255 * cos(b) - 0.025 * sin(b)
        val noonHours = 12 + (15 * utcOffsetHours - longitudeDeg) / 15 - equationOfTimeHours
        // Local clock hours, counted from midnight at that day's noon offset.
        val midnight = date.atStartOfDayIn(TimeZone.UTC) - (utcOffsetHours * 3600).seconds
        fun at(hours: Double) = midnight + (hours * 3600).seconds
        return at(noonHours - halfDayHours) to at(noonHours + halfDayHours)
    }

    /** Hargreaves-Samani reference evapotranspiration, mm day-1 (FAO-56 eq. 52). */
    fun hargreavesEt0(tMinC: Double, tMaxC: Double, latitudeDeg: Double, dayOfYear: Int): Double {
        val range = (tMaxC - tMinC).coerceAtLeast(0.0)
        val tMean = (tMaxC + tMinC) / 2
        val et0 = HARGREAVES_COEFFICIENT * (tMean + HARGREAVES_TEMP_OFFSET_C) * sqrt(range) *
            extraterrestrialRadiation(latitudeDeg, dayOfYear) * MJ_TO_MM
        return et0.coerceAtLeast(0.0)
    }
}
