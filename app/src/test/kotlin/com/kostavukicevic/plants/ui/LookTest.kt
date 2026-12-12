// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.ui

import com.kostavukicevic.plants.caredb.CareDb
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** The add-plant look tiles against the shipped archetypes (D118). */
class LookTest {

    // The asset `:app:compileCareAsset` generates from the submodule; Gradle runs unit tests from the module directory.
    private val db = CareDb.parse(File("build/generated/caredb/caredb.json").readText())

    @Test
    fun everyShippedArchetypeHasOneLookAndOneGlyphOfItsOwn() {
        assertEquals(db.archetypes.keys, Look.entries.map { it.archetype }.toSet())
        assertEquals(Look.entries.size, Look.entries.map { it.archetype }.distinct().size)
        assertEquals(db.archetypes.size, db.archetypes.keys.map(::glyphFor).distinct().size)
        for (l in Look.entries) assertEquals(l.name, glyphFor(l.archetype), l.glyph)
    }

    @Test
    fun theIndoorGroupHasTheHouseplantLooksAndTheOutdoorGroupTheRest() {
        assertEquals(listOf(Look.Succulent, Look.Leafy, Look.Fern, Look.Orchid, Look.Herb), Look.entries.filter { it.indoor })
        assertEquals(
            listOf(Look.Flowers, Look.Geranium, Look.Vegetable, Look.Herb, Look.WoodyHerb, Look.Shrub, Look.Citrus, Look.Conifer),
            Look.entries.filter { it.outdoor },
        )
        assertTrue(Look.entries.all { it.indoor || it.outdoor })
    }

    @Test
    fun theGroupShownFollowsTheChoiceThenThePickedLookThenWhereThePlantLives() {
        val st = WizardState("2026-12-11")
        assertFalse(st.looksOutdoor())
        st.outdoor = true
        assertTrue(st.looksOutdoor())
        st.pickLook(Look.Fern)
        assertFalse(st.looksOutdoor())
        // A look in both groups leaves it to where the plant lives.
        st.pickLook(Look.Herb)
        assertTrue(st.looksOutdoor())
        st.lookGroupOutdoor = false
        assertFalse(st.looksOutdoor())
    }

    @Test
    fun switchingGroupDropsALookTheNewGroupDoesNotShowAndKeepsOneItDoes() {
        val st = WizardState("2026-12-11")
        st.pickLookGroup(true)
        st.pickLook(Look.Citrus)
        st.pickLookGroup(false)
        assertNull(st.look)
        assertNull(st.archetype)
        st.pickLook(Look.Herb)
        st.pickLookGroup(true)
        assertEquals(Look.Herb, st.look)
        assertEquals("outdoor-leafy-herb", st.archetype)
    }
}
