// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.ui

import com.kostavukicevic.plants.caredb.CareDb
import com.kostavukicevic.plants.caredb.toProfile
import com.kostavukicevic.plants.data.Planner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** The compiled asset of the pinned overgrown-data ships tomato, pepper, rosemary and English lavender as species. */
class SpeciesPin2Test {

    private val db = CareDb.parse(File("build/generated/caredb/caredb.json").readText())

    private fun speciesHits(query: String) = searchCare(db, query).mapNotNull { it.slug }

    @Test
    fun addPlantSearchFindsTheFourNewSpecies() {
        assertTrue(speciesHits("tomato").contains("solanum-lycopersicum"))
        assertTrue(speciesHits("rosemary").contains("salvia-rosmarinus"))
        assertTrue(speciesHits("English lavender").contains("lavandula-angustifolia"))
        assertTrue(speciesHits("sweet pepper").contains("capsicum-annuum"))
    }

    @Test
    fun aNameOnASpeciesAndANameRowOfTheSameTaxonShowsOneResult() {
        for ((query, taxon) in listOf("tomato" to "Solanum lycopersicum", "rosemary" to "Salvia rosmarinus", "sweet pepper" to "Capsicum annuum")) {
            val hits = searchCare(db, query)
            assertEquals(query, 1, hits.count { it.slug != null || it.detail == taxon || it.label == taxon })
            assertEquals(query, emptyList<Pair<String, List<CareMatch>>>(), sharedNames(hits, query))
        }
    }

    @Test
    fun chilliPepperStaysOnTheGenusNameRow() {
        val hits = searchCare(db, "chilli pepper")
        assertTrue(hits.none { it.slug != null })
        assertTrue(hits.any { it.slug == null && it.detail == "Capsicum" })
    }

    @Test
    fun lavenderShowsTheGenusRowAndTheEnglishLavenderSpecies() {
        val hits = searchCare(db, "lavender")
        assertTrue(hits.any { it.slug == "lavandula-angustifolia" })
        assertTrue(hits.any { it.slug == null && it.detail == "Lavandula" })
    }

    @Test
    fun aPlantFromRosemaryGetsTheMinusThreePointEightColdMinimum() {
        val groups = Planner.careGroups("salvia-rosmarinus", null, outdoor = true, db = db)
        assertNotNull(groups)
        assertEquals(-3.8, groups!!.toProfile().minTempC)
    }
}
