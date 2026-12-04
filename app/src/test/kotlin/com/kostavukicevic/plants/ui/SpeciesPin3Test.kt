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

/** The compiled asset of the pinned overgrown-data ships geranium, petunia, parsley, mint and monstera as species. */
class SpeciesPin3Test {

    private val db = CareDb.parse(File("build/generated/caredb/caredb.json").readText())

    private fun speciesHits(query: String) = searchCare(db, query).mapNotNull { it.slug }

    @Test
    fun addPlantSearchFindsTheFiveNewSpecies() {
        assertTrue(speciesHits("geranium").contains("pelargonium"))
        assertTrue(speciesHits("petunia").contains("petunia"))
        assertTrue(speciesHits("parsley").contains("petroselinum-crispum"))
        assertTrue(speciesHits("mint").contains("mentha"))
        assertTrue(speciesHits("monstera").contains("monstera-deliciosa"))
    }

    @Test
    fun aPlantFromGeraniumGetsTheFrostTenderTenDegreeMinimum() {
        val groups = Planner.careGroups("pelargonium", null, outdoor = true, db = db)
        assertNotNull(groups)
        assertEquals(10.0, groups!!.toProfile().minTempC)
    }

    @Test
    fun monsteraReviewedToxicityIsToxicToHumansAndUnknownElsewhere() {
        val t = db.species("monstera-deliciosa")!!.toxicity
        assertEquals(listOf("unknown", "unknown", "unknown", "toxic"), listOf(t.cats, t.dogs, t.horses, t.humans))
    }

    @Test
    fun geraniumFindsOnlyThePelargoniumEntry() {
        assertEquals(listOf("pelargonium"), searchCare(db, "geranium").map { it.slug })
    }

    @Test
    fun mintShowsOneGenusResultPlusTheSpearmintNameRow() {
        val hits = searchCare(db, "mint")
        assertEquals(1, hits.count { it.detail == "Mentha" })
        assertEquals(listOf("mentha"), hits.mapNotNull { it.slug })
        assertTrue(hits.any { it.slug == null && it.detail == "Mentha spicata" })
    }
}
