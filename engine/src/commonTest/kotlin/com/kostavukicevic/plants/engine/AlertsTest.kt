// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.engine

import kotlinx.datetime.LocalDate
import kotlinx.datetime.Month
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class AlertsTest {

    private val jul = LocalDate(2026, Month.JULY, 24)
    private val gale = listOf(WeatherDay(jul, 18.0, 26.0, 0.0, meanWindMs = 12.0))

    private fun plantAt(wind: WindExposure) =
        Plant(CareProfile(WaterStrategy.DRY_TOP_PART), 35.0, Pot(8.0), Place.Outdoor(44.82, RainExposure.PARTIAL, wind))

    @Test
    fun aShelteredPotGetsNoWindAlertButNormalAndExposedPotsDo() {
        assertTrue(Alerts.forecastAlerts(plantAt(WindExposure.SHELTERED), gale).isEmpty())
        assertEquals(listOf(Alert(AlertType.WIND, jul)), Alerts.forecastAlerts(plantAt(WindExposure.NORMAL), gale))
        assertEquals(listOf(Alert(AlertType.WIND, jul)), Alerts.forecastAlerts(plantAt(WindExposure.EXPOSED), gale))
    }
}
