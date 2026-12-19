// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.data

import com.kostavukicevic.plants.engine.Action
import com.kostavukicevic.plants.engine.Alert
import com.kostavukicevic.plants.engine.AlertType
import com.kostavukicevic.plants.engine.AlertType.COLD
import com.kostavukicevic.plants.engine.AlertType.HEAT
import com.kostavukicevic.plants.engine.AlertType.WIND
import com.kostavukicevic.plants.engine.HoldReason
import com.kostavukicevic.plants.engine.PromptReason
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.plus
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BeforeYouGoTest {

    // Monday; the trip leaves on Wednesday and is back on Saturday.
    private val mon = LocalDate(2026, 11, 23)
    private fun day(n: Int) = mon.plus(DatePeriod(days = n))
    private val trip = AwayPeriod(day(2), day(5))

    private val balcony = PlaceEntity(id = 1, name = "Balcony", outdoor = true, latitude = 44.8167, longitude = 20.4589)
    private val indoors = PlaceEntity(id = 2, name = "Living room", outdoor = false, latitude = 44.8167, longitude = 20.4589)
    private val base = Planner.status(
        PlantEntity(id = 1, name = "Boris", placeId = 1, canopyWidthCm = 30.0, potVolumeL = 10.0, acquiredOn = mon.toString()),
        balcony, emptyList(), emptyList(), emptyList(), null, mon,
    )

    private fun status(
        id: Long, name: String, vararg alerts: Pair<AlertType, LocalDate>, prompt: LocalDate? = null, place: PlaceEntity = balcony,
        watered: LocalDate? = null, action: Action = Action.None, check: Boolean = false,
    ) = base.copy(
        plant = base.plant.copy(id = id, name = name, placeId = place.id),
        place = place,
        alerts = alerts.map { Alert(it.first, it.second) },
        today = action,
        nextPrompt = prompt?.let { it to if (check) Action.CheckSoil(PromptReason.UNCERTAIN) else Action.WaterNow(100, PromptReason.DRY_BY_MODEL) },
        lastWatered = watered,
    )

    private fun plan(vararg s: PlantStatus, today: LocalDate = mon, ticks: Set<String> = emptySet()) =
        beforeYouGo(s.toList(), alertEvents(s.toList(), today), trip, today, ticks)

    @Test
    fun aPlantDueBeforeTheReturnIsWateredAndOneDueOnItIsFine() {
        val p = plan(status(1, "Boris", prompt = day(4)), status(2, "Fern", prompt = day(5), place = indoors), status(3, "Ivy"))!!
        assertEquals(listOf("Boris"), p.water.map { it.status.plant.name })
        assertTrue(p.water.single().doseMl >= 0)
        assertEquals(listOf("Fern", "Ivy"), p.fine.map { it.name })
        assertTrue(p.protect.isEmpty())
        assertEquals(1, p.waterLeft)
    }

    @Test
    fun theDoseForAnIndoorPlantLeftToDryIsTheOneTodayShows() {
        // No care data gives dry-top-part; indoors, the engine waters it against half the reservoir (D112).
        // Soil checked dry today, so today's action is a watering with its dose.
        val fern = Planner.status(
            PlantEntity(id = 2, name = "Fern", placeId = 2, canopyWidthCm = 30.0, potVolumeL = 2.0, acquiredOn = day(-30).toString()),
            indoors, listOf(EventEntity(id = 1, plantId = 2, date = mon.toString(), type = "CHECK_IN", moisture = "DRY")),
            emptyList(), emptyList(), null, mon,
        )
        val today = fern.today as Action.WaterNow
        assertEquals(today.doseMl, plan(fern)!!.water.single().doseMl)
    }

    @Test
    fun aPlantWateredTodayIsNotListedUnlessItWasTickedHere() {
        val watered = status(1, "Boris", prompt = day(1), watered = day(1))
        assertTrue(plan(watered, today = day(1))!!.water.isEmpty())
        val ticked = plan(watered, today = day(1), ticks = setOf(tickedOn(waterTick(1), day(1))))!!
        assertEquals(listOf("Boris"), ticked.water.map { it.status.plant.name })
        assertEquals(0, ticked.waterLeft)
    }

    @Test
    fun aWateringTickedBeforeTheDayBeforeLeavingNoLongerCounts() {
        val due = status(1, "Boris", prompt = day(1))
        val old = plan(due, today = day(1), ticks = setOf(tickedOn(waterTick(1), mon)))!!
        assertEquals(listOf("Boris"), old.water.map { it.status.plant.name })
        assertEquals(1, old.waterLeft)
        assertEquals(0, plan(due, today = day(1), ticks = setOf(tickedOn(waterTick(1), day(1))))!!.waterLeft)
        assertEquals(0, plan(due, today = day(2), ticks = setOf(tickedOn(waterTick(1), day(2))))!!.waterLeft)
    }

    @Test
    fun aWateringTickedEarlyStaysTickedForTheRestOfThatDay() {
        // Watered on Monday for a Wednesday trip: lastWatered is today and the next prompt is still before the return.
        val watered = status(1, "Boris", prompt = day(4), watered = mon)
        val ticks = setOf(tickedOn(waterTick(1), mon, event = 7))
        val same = plan(watered, today = mon, ticks = ticks)!!
        assertEquals(listOf("Boris"), same.water.map { it.status.plant.name })
        assertEquals(0, same.waterLeft)
        // From the next day the old tick no longer counts; still due before the return, the plant is listed again.
        val next = plan(watered, today = day(1), ticks = ticks)!!
        assertEquals(1, next.waterLeft)
    }

    @Test
    fun aTickKeepsTheEventItLoggedAndWhetherItWasASoilCheck() {
        val due = status(1, "Boris", prompt = day(1))
        val watered = tickedOn(waterTick(1), day(1), event = 12)
        val checked = tickedOn(waterTick(1), day(1), event = 13, checked = true)
        assertEquals(12L, tickedEvent(watered))
        assertEquals(13L, tickedEvent(checked))
        assertEquals(null, tickedEvent(tickedOn(waterTick(1), day(1))))
        assertEquals(emptySet(), plan(due, today = day(1), ticks = setOf(watered))!!.checked)
        val p = plan(due, today = day(1), ticks = setOf(checked))!!
        assertEquals(setOf(waterTick(1)), p.checked)
        assertEquals(0, p.waterLeft)
    }

    @Test
    fun aPlantHeldTodayIsNotWateredBeforeTheTripNorFineWhenDueBeforeTheReturn() {
        val frost = status(1, "Boris", prompt = day(1), action = Action.Hold(HoldReason.FROST))
        val p = plan(frost)!!
        assertTrue(p.water.isEmpty())
        assertTrue(p.fine.isEmpty())
        // It gets a held line with the reason, which counts as left to do until ticked.
        assertEquals(listOf(HeldBefore(frost, HoldReason.FROST)), p.held)
        assertEquals(listOf("held-1"), p.lines)
        assertEquals(1, p.heldLeft)
        assertEquals(0, plan(frost, ticks = setOf(tickedOn("held-1", mon)))!!.heldLeft)
        // With everything else ticked, the held line alone is still left to do.
        val fern = status(2, "Fern", prompt = day(1))
        val rest = plan(frost, fern, ticks = setOf(tickedOn(waterTick(2), mon)))!!
        assertEquals(listOf(0, 0, 1), listOf(rest.waterLeft, rest.protectLeft, rest.heldLeft))
        // A soil check held for the cold, due while away, is not fine either; one due on the return day is.
        val check = status(1, "Boris", prompt = day(4), check = true, action = Action.Hold(HoldReason.TOO_COLD))
        assertTrue(plan(check)!!.fine.isEmpty())
        assertEquals(listOf(HoldReason.TOO_COLD), plan(check)!!.held.map { it.reason })
        val onReturn = status(1, "Boris", prompt = day(5), check = true, action = Action.Hold(HoldReason.TOO_COLD))
        assertEquals(listOf("Boris"), plan(onReturn)!!.fine.map { it.name })
        assertTrue(plan(onReturn)!!.held.isEmpty())
        // With a protect line instead, it is not also fine.
        val cold = status(1, "Boris", COLD to day(3), prompt = day(1), action = Action.Hold(HoldReason.TOO_COLD))
        assertTrue(plan(cold)!!.fine.isEmpty())
    }

    @Test
    fun aSoilCheckPromptAsksToCheckFirst() {
        val p = plan(status(1, "Boris", prompt = day(1), check = true), status(2, "Fern", prompt = day(1)))!!
        assertEquals(listOf(true, false), p.water.map { it.checkFirst })
    }

    @Test
    fun coldCountsForTheNightsAwayAndHeatForTheDaysAway() {
        // Cold on Wednesday is the night before leaving; Thursday and Saturday's nights are away.
        val plants = arrayOf(status(1, "Boris", COLD to day(2), COLD to day(3)), status(2, "Fern", HEAT to day(2)), status(3, "Ivy", COLD to day(5)))
        val p = plan(*plants)!!
        val summary = p.protect.map { "${it.event.kind} ${it.event.start}..${it.event.end} ${it.event.plants.map { pl -> pl.name }}" }
        assertEquals(listOf("HEAT ${day(2)}..${day(2)} [Fern]", "COLD ${day(3)}..${day(3)} [Boris]", "COLD ${day(5)}..${day(5)} [Ivy]"), summary)
        assertTrue(p.fine.isEmpty())
        assertEquals(3, p.protectLeft)
        assertEquals(2, plan(*plants, ticks = setOf(p.protect.first().tick))!!.protectLeft)
    }

    @Test
    fun anAlertAfterTheReturnOrIndoorsOrOfAnotherKindGetsNoLine() {
        val p = plan(
            status(1, "Boris", COLD to day(6), HEAT to day(6)),
            status(2, "Fern", COLD to day(3), place = indoors),
            status(3, "Ivy", WIND to day(3)),
        )!!
        assertTrue(p.protect.isEmpty())
        assertEquals(listOf("Boris", "Fern", "Ivy"), p.fine.map { it.name })
    }

    @Test
    fun anEventMarkedDoneHasNoLine() {
        val s = listOf(status(1, "Boris", COLD to day(3)))
        assertTrue(beforeYouGo(s, emptyList(), trip, mon, emptySet())!!.protect.isEmpty())
    }

    @Test
    fun theCardLastsUntilTheLeaveDayEndsAndNeedsAPlant() {
        val s = status(1, "Boris", prompt = day(3))
        assertEquals(1, plan(s, today = day(2))!!.water.size)
        assertNull(plan(s, today = day(3)))
        assertNull(beforeYouGo(emptyList(), emptyList(), trip, mon, emptySet()))
    }

    @Test
    fun aTripPastTheForecastSaysHowFarItCovers() {
        val s = status(1, "Boris")
        assertNull(plan(s)!!.forecastEnd)
        // The planner sees today and nine days on: back on the tenth day is still covered, the eleventh is not.
        assertNull(beforeYouGo(listOf(s), emptyList(), AwayPeriod(mon, day(10)), mon, emptySet())!!.forecastEnd)
        assertEquals(day(9), beforeYouGo(listOf(s), emptyList(), AwayPeriod(mon, day(11)), mon, emptySet())!!.forecastEnd)
    }
}
