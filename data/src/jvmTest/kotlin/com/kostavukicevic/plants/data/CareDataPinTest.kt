// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.data

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Guards the pinned overgrown-data submodule. The app's care asset is compiled from these files
 * and the compiler keeps only entries with `status: reviewed`, so what is reviewed here is what ships.
 */
class CareDataPinTest {
    // Stop at this project's root: walking further could reach another checkout's submodule.
    private val dataRoot = File(
        generateSequence(File("").absoluteFile) { it.parentFile }
            .first { File(it, "settings.gradle.kts").isFile },
        "overgrown-data",
    ).also {
        check(File(it, "archetypes").isDirectory) {
            "overgrown-data submodule not initialised: run git submodule update --init"
        }
    }

    private fun status(file: File): String =
        file.readLines().first { it.startsWith("status:") }.removePrefix("status:").trim()

    private fun ids(dir: String, reviewed: Boolean): Set<String> =
        File(dataRoot, dir).listFiles { f -> f.extension == "yaml" }!!
            .filter { (status(it) == "reviewed") == reviewed }
            .map { it.nameWithoutExtension }
            .toSet()

    @Test
    fun exactlyTheThirteenReviewedArchetypesShip() {
        assertEquals(
            setOf(
                "hardy-potted-conifer",
                "indoor-epiphytic-orchid",
                "indoor-moisture-loving",
                "indoor-succulent",
                "indoor-tropical-foliage",
                "outdoor-annual-bedding",
                "outdoor-fruiting-vegetable",
                "outdoor-hardy-herbaceous-perennial",
                "outdoor-hardy-flowering-shrub",
                "outdoor-leafy-herb",
                "outdoor-mediterranean-shrub",
                "outdoor-tender-evergreen",
                "outdoor-tender-perennial",
            ),
            ids("archetypes", reviewed = true),
        )
        assertEquals(emptySet(), ids("archetypes", reviewed = false))
    }

    @Test
    fun exactlyTheTwentyFiveReviewedSpeciesShip() {
        assertEquals(
            setOf(
                "buxus-sempervirens",
                "chamaecyparis-lawsoniana",
                "citrus-limon",
                "dracaena-trifasciata",
                "impatiens-walleriana",
                "ocimum-basilicum",
                "capsicum-annuum",
                "lavandula-angustifolia",
                "salvia-rosmarinus",
                "solanum-lycopersicum",
                "pelargonium",
                "petunia",
                "petroselinum-crispum",
                "mentha",
                "monstera-deliciosa",
                "aloe-vera",
                "cyclamen-persicum",
                "dieffenbachia",
                "euphorbia-pulcherrima",
                "hydrangea",
                "kalanchoe-blossfeldiana",
                "nerium-oleander",
                "olea-europaea",
                "spathiphyllum",
                "zamioculcas-zamiifolia",
            ),
            ids("species", reviewed = true),
        )
        assertEquals(emptySet(), ids("species", reviewed = false))
    }

    /** Every pet value that is not unknown, as the owner approved it (D166). */
    @Test
    fun theOwnerApprovedPetToxicityShips() {
        val pets = listOf("cats", "dogs", "horses")
        val actual = File(dataRoot, "species").listFiles { f -> f.extension == "yaml" }!!.associate { file ->
            val block = file.readLines().dropWhile { it != "toxicity:" }.drop(1).takeWhile { it.startsWith(" ") }
            val values = block.map { it.trim() }.filter { it.substringBefore(':') in pets && !it.endsWith(" unknown") }
            if (values.isNotEmpty()) assertTrue("  status: reviewed" in block, "${file.name}: toxicity not reviewed")
            file.nameWithoutExtension to values
        }.filterValues { it.isNotEmpty() }
        assertEquals(
            mapOf(
                "aloe-vera" to listOf("dogs: toxic"),
                "buxus-sempervirens" to listOf("dogs: toxic", "horses: toxic"),
                "cyclamen-persicum" to listOf("dogs: toxic"),
                "dracaena-trifasciata" to listOf("cats: toxic"),
                "euphorbia-pulcherrima" to listOf("cats: mild_irritant", "dogs: mild_irritant"),
                "kalanchoe-blossfeldiana" to listOf("cats: toxic", "dogs: toxic"),
                "pelargonium" to listOf("cats: toxic"),
                "solanum-lycopersicum" to listOf("dogs: toxic"),
            ),
            actual,
        )
    }

    @Test
    fun theCypressAndTheSnakePlantAreReviewed() {
        assertTrue("chamaecyparis-lawsoniana" in ids("species", reviewed = true))
        assertTrue("dracaena-trifasciata" in ids("species", reviewed = true))
    }
}
