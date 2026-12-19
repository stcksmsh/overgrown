package com.kostavukicevic.plants.ui

import androidx.compose.runtime.saveable.SaverScope
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The wizard survives rotation and process death through [WizardState.saver]; the look step must come back as it was. */
class WizardStateSaverTest {

    private val scope = object : SaverScope {
        override fun canBeSaved(value: Any) = true
    }

    private fun roundTrip(st: WizardState): WizardState {
        val saved = with(WizardState.saver) { scope.save(st) }!!
        return WizardState.saver.restore(saved)!!
    }

    private fun assertLookKept(before: WizardState) {
        val after = roundTrip(before)
        assertEquals(before.lookGroupOutdoor, after.lookGroupOutdoor)
        assertEquals(before.look, after.look)
        assertEquals(before.archetype, after.archetype)
        assertEquals(before.looksOutdoor(), after.looksOutdoor())
        assertEquals(before.acquiredOn, after.acquiredOn)
    }

    @Test
    fun noGroupChosenStaysNull() {
        val st = WizardState("2026-12-11")
        assertNull(st.lookGroupOutdoor)
        assertLookKept(st)
        assertNull(roundTrip(st).lookGroupOutdoor)
        assertNull(roundTrip(st).look)
    }

    @Test
    fun noGroupChosenWithAPickedLook() {
        val st = WizardState("2026-12-11").apply { pickLook(Look.Herb) }
        assertNull(st.lookGroupOutdoor)
        assertLookKept(st)
        assertEquals(Look.Herb, roundTrip(st).look)
    }

    @Test
    fun indoorGroupAndAPickedLook() {
        val st = WizardState("2026-12-11").apply { pickLookGroup(false); pickLook(Look.Fern) }
        assertEquals(false, st.lookGroupOutdoor)
        assertLookKept(st)
        val after = roundTrip(st)
        assertEquals(false, after.lookGroupOutdoor)
        assertEquals(Look.Fern, after.look)
        assertEquals("indoor-moisture-loving", after.archetype)
    }

    @Test
    fun outdoorGroupAndAPickedLook() {
        val st = WizardState("2026-12-11").apply { pickLookGroup(true); pickLook(Look.Citrus) }
        assertEquals(true, st.lookGroupOutdoor)
        assertLookKept(st)
        val after = roundTrip(st)
        assertEquals(true, after.lookGroupOutdoor)
        assertEquals(Look.Citrus, after.look)
        assertEquals("outdoor-tender-evergreen", after.archetype)
    }

    @Test
    fun outdoorGroupWithNoLookPicked() {
        val st = WizardState("2026-12-11").apply { pickLookGroup(true) }
        assertLookKept(st)
        assertEquals(true, roundTrip(st).lookGroupOutdoor)
        assertNull(roundTrip(st).look)
    }
}
