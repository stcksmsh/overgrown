// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.kostavukicevic.plants.data.AlertEvent
import com.kostavukicevic.plants.data.AlertKind
import com.kostavukicevic.plants.data.PlantEntity
import com.kostavukicevic.plants.engine.AlertType
import com.kostavukicevic.plants.engine.Action
import com.kostavukicevic.plants.engine.HoldReason
import com.kostavukicevic.plants.engine.PromptReason
import com.kostavukicevic.plants.ui.fixture
import kotlinx.datetime.LocalDate
import kotlinx.datetime.format
import kotlinx.datetime.format.DayOfWeekNames
import kotlinx.datetime.format.MonthNames
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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
    fun theActionAfterNextIsLowerCaseAndTheSentenceActionKeepsItsCapital() {
        val water = Action.WaterNow(700, PromptReason.DRY_BY_MODEL)
        val check = Action.CheckSoil(PromptReason.DRY_BY_MODEL)
        assertEquals("water", Texts.nextAction(app, water))
        assertEquals("check the soil", Texts.nextAction(app, check))
        assertNull(Texts.nextAction(app, Action.None))
        assertNull(Texts.nextAction(app, Action.Hold(HoldReason.FROST)))
        assertEquals("Water now: about 700 ml", Texts.action(app, water))
        assertEquals("Check the soil", Texts.action(app, check))
        assertEquals("Nothing to do", Texts.action(app, Action.None))
    }

    /** A winter soil check only knows the pot could be dry; a water prompt says more. */
    @Test
    fun aWinterSoilCheckSaysThePotMayBeDry() {
        fun reason(a: Action) = Texts.reason(app, fixture("Pothos", a))
        assertEquals("May be dry by now.", reason(Action.CheckSoil(PromptReason.DRY_BY_MODEL)))
        assertEquals("Should be dry by now.", reason(Action.WaterNow(700, PromptReason.DRY_BY_MODEL)))
    }

    /** Every hint ends with a full stop, as the wizard's other hints do (D159). */
    @Test
    fun warmthAndShapeHintsEndWithAFullStop() {
        val ids = listOf(
            R.string.warmth_warm_hint, R.string.warmth_cool_spot_hint, R.string.warmth_cold_room_hint, R.string.warmth_very_cold_hint,
            R.string.warmth_by_heater_hint, R.string.shape_shallow_hint, R.string.shape_standard_hint, R.string.shape_tall_hint,
        )
        for (id in ids) {
            val hint = app.getString(id)
            assertTrue("$hint has no full stop", hint.endsWith("."))
        }
    }

    @Test
    fun theIndoorLocationNoteSaysSpot() {
        assertEquals("Indoors the location only sets the day length; no weather is fetched for this spot.", app.getString(R.string.location_indoor))
    }

    @Test
    fun aListInASentenceEndsWithAnd() {
        assertEquals("", Texts.plantNames(app, emptyList()))
        assertEquals("Fern", Texts.plantNames(app, listOf("Fern")))
        assertEquals("Fern and Aloe", Texts.plantNames(app, listOf("Fern", "Aloe")))
        assertEquals("Fern, Pachira and Aloe", Texts.plantNames(app, listOf("Fern", "Pachira", "Aloe")))
    }

    @Test
    fun englishDateNamesMatchKotlinxDatetime() {
        val n = Texts.dateNames(app)
        assertEquals(DayOfWeekNames.ENGLISH_ABBREVIATED.names, n.weekdaysShort)
        assertEquals(DayOfWeekNames.ENGLISH_FULL.names, n.weekdaysFull)
        assertEquals(MonthNames.ENGLISH_ABBREVIATED.names, n.monthsShort)
        assertEquals(MonthNames.ENGLISH_FULL.names, n.monthsFull)
        assertEquals("Mon 30 Nov", Texts.night(app, LocalDate(2026, 11, 30)))
    }

    @Test
    fun malformedDateNamesFallBackToEnglish() {
        val sevenWithTwin = listOf("Pn", "Ut", "Sr", "Če", "Pe", "Su", "Su")
        val twelveWithBlank = List(11) { "m$it" } + " "
        val n = Texts.DateNames(listOf("Pn"), sevenWithTwin, twelveWithBlank, List(13) { "m$it" })
        assertEquals(DayOfWeekNames.ENGLISH_ABBREVIATED.names, n.weekdaysShort)
        assertEquals(DayOfWeekNames.ENGLISH_FULL.names, n.weekdaysFull)
        assertEquals(MonthNames.ENGLISH_ABBREVIATED.names, n.monthsShort)
        assertEquals(MonthNames.ENGLISH_FULL.names, n.monthsFull)
        assertEquals("Mon 30 Nov", LocalDate(2026, 11, 30).format(n.nightFormat))
    }

    @Test
    fun smallDosesRoundToTenMillilitres() {
        assertEquals(20, Texts.roundDose(15))
        assertEquals(40, Texts.roundDose(44))
        assertEquals(10, Texts.roundDose(1))
        assertEquals(90, Texts.roundDose(94))
        assertEquals(100, Texts.roundDose(97))
        // From 100 ml up, still to the nearest 50 ml.
        assertEquals(100, Texts.roundDose(100))
        assertEquals(100, Texts.roundDose(124))
        assertEquals(150, Texts.roundDose(125))
        assertEquals(450, Texts.roundDose(437))
    }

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
