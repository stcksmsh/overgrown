// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.ui

import com.kostavukicevic.plants.caredb.CareDb
import com.kostavukicevic.plants.caredb.toProfile
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

/** The compiled asset of the pinned overgrown-data carries the cold minima that let COLD alerts fire. */
class ColdMinimaPinTest {

    private val db = CareDb.parse(File("build/generated/caredb/caredb.json").readText())

    private fun archetypeMin(id: String) = db.archetypes.getValue(id).defaults.toProfile().minTempC

    @Test
    fun threeArchetypesShipAColdMinimum() {
        assertEquals(12.8, archetypeMin("outdoor-annual-bedding"))
        assertEquals(16.2, archetypeMin("indoor-moisture-loving"))
        assertEquals(10.0, archetypeMin("outdoor-tender-evergreen"))
    }

    @Test
    fun lemonShipsTenDegrees() {
        assertEquals(10.0, db.species("citrus-limon")!!.temperature?.minTempC)
    }
}
