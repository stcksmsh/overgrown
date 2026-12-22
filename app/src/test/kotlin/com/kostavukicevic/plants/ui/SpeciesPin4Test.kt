// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.ui

import com.kostavukicevic.plants.caredb.CareDb
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** The compiled asset of the pinned overgrown-data ships the batch 5 and 6 species, with only owner-reviewed toxicity. */
class SpeciesPin4Test {

    private val db = CareDb.parse(File("build/generated/caredb/caredb.json").readText())

    private fun speciesHits(query: String) = searchCare(db, query).mapNotNull { it.slug }

    @Test
    fun searchFindsEachNewSpeciesByItsCommonName() {
        val expected = mapOf(
            "peace lily" to "spathiphyllum",
            "aloe" to "aloe-vera",
            "kalanchoe" to "kalanchoe-blossfeldiana",
            "zz plant" to "zamioculcas-zamiifolia",
            "poinsettia" to "euphorbia-pulcherrima",
            "cyclamen" to "cyclamen-persicum",
            "olive" to "olea-europaea",
            "dieffenbachia" to "dieffenbachia",
        )
        for ((query, slug) in expected) {
            assertTrue("$query should find $slug, found ${speciesHits(query)}", speciesHits(query).contains(slug))
        }
    }

    @Test
    fun peaceLilyShowsItsReviewedHumanToxicity() {
        val t = db.species("spathiphyllum")!!.toxicity
        assertEquals(listOf("unknown", "unknown", "unknown", "toxic"), listOf(t.cats, t.dogs, t.horses, t.humans))
    }

    @Test
    fun aloeIsToxicToDogsAndUnknownForTheRest() {
        val t = db.species("aloe-vera")!!.toxicity
        assertEquals(listOf("unknown", "toxic", "unknown", "unknown"), listOf(t.cats, t.dogs, t.horses, t.humans))
    }
}
