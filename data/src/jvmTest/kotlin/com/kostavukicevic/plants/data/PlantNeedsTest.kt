// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.data

import com.kostavukicevic.plants.caredb.Archetype
import com.kostavukicevic.plants.caredb.CareDb
import com.kostavukicevic.plants.caredb.CareGroups
import com.kostavukicevic.plants.caredb.Light
import com.kostavukicevic.plants.caredb.Species
import com.kostavukicevic.plants.caredb.Taxon
import com.kostavukicevic.plants.caredb.Temperature
import com.kostavukicevic.plants.caredb.Toxicity
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** The care values the "What it needs" block reads (D88); its forecast minimum is tested in GardenTest. */
class PlantNeedsTest {

    /** Made-up values: a species with an indoor block, and an archetype. */
    private val db = CareDb(
        schemaVersion = CareDb.SUPPORTED_SCHEMA, dataVersion = 1, sourceCommit = "test",
        archetypes = mapOf("test-group" to Archetype("Test group", CareGroups(light = Light("medium"), temperature = Temperature(minTempC = 5.0)))),
        species = mapOf(
            "testus" to Species(
                archetype = "test-group",
                taxon = Taxon(acceptedName = "Testus", rank = "species"),
                light = Light("high"),
                temperature = Temperature(minTempC = 12.0),
                indoor = CareGroups(light = Light("direct"), temperature = Temperature(minTempC = 12.0)),
                toxicity = Toxicity(),
            ),
        ),
    )

    @Test
    fun aSpeciesGivesItsValuesForTheContextAndElseTheArchetypeDoes() {
        assertEquals("direct", Planner.careGroups("testus", "test-group", outdoor = false, db = db)?.light?.lightClass)
        assertEquals("high", Planner.careGroups("testus", "test-group", outdoor = true, db = db)?.light?.lightClass)
        assertEquals("medium", Planner.careGroups(null, "test-group", outdoor = true, db = db)?.light?.lightClass)
        // A species this asset lacks falls back to its archetype, as the profile does.
        assertEquals(5.0, Planner.careGroups("gone", "test-group", outdoor = false, db = db)?.temperature?.minTempC)
        assertNull(Planner.careGroups(null, null, outdoor = false, db = db))
        assertNull(Planner.careGroups(null, "unknown-group", outdoor = false, db = db))
        assertNull(Planner.careGroups("testus", "test-group", outdoor = false, db = null))
    }
}
