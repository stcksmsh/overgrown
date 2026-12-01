// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.kostavukicevic.plants.data.AlertEvent
import com.kostavukicevic.plants.data.AlertKind
import com.kostavukicevic.plants.data.PlantEntity
import com.kostavukicevic.plants.engine.AlertType
import kotlinx.datetime.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** The short action line of a cold event: small pots are brought in, everything else keeps its line. */
@RunWith(RobolectricTestRunner::class)
class TextsTest {

    private val app = ApplicationProvider.getApplicationContext<Application>()

    private fun plant(name: String, litres: Double) = PlantEntity(id = 1, name = name, placeId = 1, canopyWidthCm = 20.0, potVolumeL = litres, acquiredOn = "2026-01-01")

    private fun advice(severity: AlertType, vararg pots: Pair<String, Double>) = Texts.eventAdvice(
        app,
        AlertEvent(AlertKind.COLD, LocalDate(2026, 12, 2), LocalDate(2026, 12, 4), severity, pots.map { plant(it.first, it.second) }),
    )

    @Test
    fun smallPotAtRootFreezeCautionIsBroughtIn() =
        assertEquals("Bring Boris in for the night, or at least against a wall.", advice(AlertType.ROOT_FREEZE_CAUTION, "Boris" to 0.5))

    @Test
    fun largePotKeepsTheWall() =
        assertEquals("Move Cedar against a wall.", advice(AlertType.ROOT_FREEZE_CAUTION, "Cedar" to 20.0))

    @Test
    fun mixedEventUsesTheSmallPotLine() =
        assertEquals("Bring Boris and Cedar in for the night, or at least against a wall.", advice(AlertType.ROOT_FREEZE_CAUTION, "Boris" to 0.5, "Cedar" to 20.0))

    @Test
    fun strongAndTenderKeepTheirLines() {
        assertEquals("Move Boris somewhere sheltered.", advice(AlertType.ROOT_FREEZE_STRONG, "Boris" to 0.5))
        assertEquals(app.getString(R.string.event_do_tender, "Boris"), advice(AlertType.FROST, "Boris" to 0.5))
        assertEquals(app.getString(R.string.event_do_tender, "Boris"), advice(AlertType.COLD, "Boris" to 0.5))
    }
}
