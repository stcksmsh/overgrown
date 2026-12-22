// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.ui

import com.kostavukicevic.plants.caredb.Archetype
import com.kostavukicevic.plants.caredb.CareDb
import com.kostavukicevic.plants.caredb.CommonName
import com.kostavukicevic.plants.caredb.NameRow
import com.kostavukicevic.plants.caredb.Species
import com.kostavukicevic.plants.caredb.Taxon
import com.kostavukicevic.plants.caredb.Toxicity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Add-plant name matching (D118): case, script, diacritics, plurals and typos. Made-up names only. */
class NameMatchTest {

    private fun row(accepted: String, vararg names: Pair<String, String>, archetype: String = "indoor-succulent") = NameRow(
        archetype = archetype,
        taxon = Taxon(acceptedName = accepted, rank = "species"),
        commonNames = names.groupBy({ it.first }, { CommonName(it.second, "https://example.org") }),
    )

    private val db = CareDb(
        schemaVersion = CareDb.SUPPORTED_SCHEMA,
        dataVersion = 1,
        sourceCommit = "test",
        archetypes = mapOf("indoor-succulent" to Archetype("Fixture spiny group")),
        species = mapOf(
            "testus-plantus" to Species(
                archetype = "indoor-succulent",
                taxon = Taxon(acceptedName = "Testus plantus", rank = "species"),
                commonNames = mapOf(
                    "en" to listOf(CommonName("Zebrawort", "test"), CommonName("Moonrose", "test")),
                    "sr" to listOf(CommonName("Зебравица", "test")),
                ),
                toxicity = Toxicity(),
            ),
        ),
        names = mapOf(
            "testus-lilium" to row("Testus lilium", "en" to "Glimmer lily"),
            "testus-rosa" to row("Testus rosa", "en" to "Rose", "en" to "Rose of testing"),
            "testus-ruzica" to row("Testus ruzica", "sr" to "Ružica testna"),
            "testus-djurdja" to row("Testus djurdja", "sr" to "Ђурђица тестна"),
            "testus-bushus" to row("Testus bushus", "en" to "Fizzbush"),
        ),
    )

    private fun labels(query: String) = searchCare(db, query).map { it.label }

    @Test
    fun foldIgnoresCaseScriptDiacriticsAndPunctuation() {
        assertEquals("muskatla", fold("Muškatla"))
        assertEquals("muskatla", fold("Мушкатла"))
        assertEquals("muskatla", fold("MUSKATLA"))
        assertEquals("djurdjevak", fold("Đurđevak"))
        assertEquals("djurdjevak", fold("Ђурђевак"))
        assertEquals("st johns wort", fold("St. John’s wort"))
        assertEquals("moses in the cradle", fold("Moses-in-the-cradle"))
    }

    @Test
    fun singularFormsTakeTheEnglishPluralEndingsOffAndLeaveSingularsAlone() {
        for ((plural, one) in listOf(
            "lilies" to "lily", "bushes" to "bush", "tomatoes" to "tomato", "irises" to "iris", "roses" to "rose",
            "ferns" to "fern", "cacti" to "cactus", "grasses" to "grass", "aloes" to "aloe",
        )) assertTrue(plural, one in singularForms(plural))
        for (word in listOf("grass", "hibiscus", "iris", "ivy", "lily", "rose", "abie")) assertEquals(word, listOf(word), singularForms(word))
        assertEquals(listOf("glimmer lilies", "glimmer lily"), queryForms("Glimmer lilies"))
    }

    @Test
    fun aStoredNameThatLooksPluralIsFoundLetterByLetter() {
        val firs = db.copy(names = mapOf("abies-testus" to row("Abies testus")))
        for (typed in listOf("Abi", "Abie", "Abies")) assertEquals(typed, listOf("Abies testus"), searchCare(firs, typed).map { it.label })
    }

    @Test
    fun aWholeWordComesBeforeAWordThatOnlyStartsWithIt() {
        val two = db.copy(names = mapOf("alo-a" to row("Alotestia"), "alo-b" to row("Aloe testus")))
        assertEquals(listOf("Aloe testus", "Alotestia"), searchCare(two, "aloes").map { it.label })
    }

    @Test
    fun editDistanceCountsAddedDroppedChangedAndSwappedLetters() {
        assertEquals(0, editDistance("rose", "rose", 2))
        assertEquals(1, editDistance("rsoe", "rose", 2))
        assertEquals(1, editDistance("rse", "rose", 2))
        assertEquals(1, editDistance("roose", "rose", 2))
        assertEquals(1, editDistance("rote", "rose", 2))
        assertEquals(2, editDistance("zebrawort", "zebrwrot", 1))
        assertEquals(listOf(0, 1, 1, 2), listOf(3, 4, 7, 8).map(::allowedEdits))
    }

    @Test
    fun aNameIsFoundWhateverItsCaseScriptOrDiacritics() {
        assertEquals(listOf("Ružica testna"), labels("ruzica"))
        assertEquals(listOf("Ružica testna"), labels("РУЖИЦА"))
        // Đ is "dj" without diacritics, from Cyrillic Ђ as from Latin Đ.
        assertEquals(listOf("Ђурђица тестна"), labels("djurdjica"))
        assertEquals(listOf("Ђурђица тестна"), labels("Đurđica"))
    }

    @Test
    fun aPluralFindsTheSingularName() {
        assertEquals(listOf("Zebrawort"), labels("zebraworts"))
        assertEquals(listOf("Glimmer lily"), labels("glimmer lilies"))
        assertEquals(listOf("Fizzbush"), labels("fizzbushes"))
    }

    @Test
    fun aTypoFindsTheNameOnlyWhenNothingMatchesAsTyped() {
        // One swapped letter, then a dropped one, half typed.
        assertEquals(listOf("Zebrawort"), labels("zebarwort"))
        assertEquals(listOf("Zebrawort"), labels("zebrw"))
        assertEquals(listOf("Glimmer lily"), labels("glimer lily"))
        // Three letters must be right.
        assertEquals(emptyList<String>(), labels("zbr"))
        // "lily" matches as typed, so "Testus lilium", one letter from it, stays out.
        assertEquals(listOf("Glimmer lily"), labels("lily"))
        // Three letters off is too far even for a long name.
        assertEquals(emptyList<String>(), labels("qxxxawort"))
    }

    @Test
    fun theTypedNameComesFirstThenAWordStartingWithItThenOneHoldingIt() {
        // The species' "Moonrose" holds "rose" inside a word, so it comes after the name rows despite being a species.
        assertEquals(listOf("Rose", "Moonrose"), labels("rose"))
        assertEquals(listOf("Rose of testing"), labels("rose of"))
    }

    @Test
    fun aNameInTheTypedScriptLabelsTheRow() {
        assertEquals(listOf("Zebrawort"), labels("zebra"))
        assertEquals(listOf("Зебравица"), labels("зебра"))
    }

    @Test
    fun everyPlantSharingAShownNameIsShownPastTheUsualEight() {
        val shared = (1..10).associate { i -> "testus-$i" to row("Testus $i", "en" to "Shared test plant") }
        val many = db.copy(names = shared)
        assertEquals(10, searchCare(many, "shared").size)
        assertEquals(listOf(10), sharedNames(searchCare(many, "shared"), "shared").map { it.second.size })
        val distinct = (1..10).associate { i -> "testus-$i" to row("Testus $i", "en" to "Capped test plant $i") }
        assertEquals(8, searchCare(db.copy(names = distinct), "capped").size)
    }

    @Test
    fun aSharedNameGroupThatStraddlesTheCapShowsWhole() {
        val distinct = (1..6).associate { i -> "testus-$i" to row("Testus $i", "en" to "Capped test plant $i") }
        val group = (7..10).associate { i -> "testus-$i" to row("Testus $i", "en" to "Capped twin") }
        val hits = searchCare(db.copy(names = distinct + group), "capped")
        // The cap of 8 falls inside the group of four; all four show.
        assertEquals(10, hits.size)
        assertEquals(listOf(4), sharedNames(hits, "capped").map { it.second.size })
    }

    @Test
    fun aHitSharingANameWithAShownOneIsNeverCutThoughItsGroupIsAnother() {
        // The eighth hit shares "Capped twin" with the ninth, whose longer shared name groups it with the tenth.
        val distinct = (1..7).associate { i -> "testus-$i" to row("Testus $i", "en" to "Capped test plant $i") }
        val chain = mapOf(
            "testus-8" to row("Testus 8", "en" to "Capped twin"),
            "testus-9" to row("Testus 9", "en" to "Capped twin", "en" to "Capped twin longer"),
            "testus-10" to row("Testus 10", "en" to "Capped twin longer"),
        )
        val hits = searchCare(db.copy(names = distinct + chain), "capped")
        assertEquals(10, hits.size)
        assertEquals(listOf("Testus 9", "Testus 10"), sharedNames(hits, "capped").single().second.map { it.detail })
    }

    @Test
    fun aNameSharedAcrossScriptsAndDiacriticsIsOneSharedName() {
        val two = db.copy(names = mapOf("testus-a" to row("Testus a", "sr" to "Muškatla testna"), "testus-b" to row("Testus b", "sr" to "Мушкатла тестна")))
        val hits = searchCare(two, "muskatla")
        assertEquals(2, hits.size)
        val groups = sharedNames(hits, "muskatla")
        assertEquals(1, groups.size)
        assertTrue(sameName(groups.single().first, "muskatla testna"))
        assertEquals(2, groups.single().second.size)
    }

    @Test
    fun anUnsupportedPlantIsFoundByCommonOrScientificNameWhateverTheCasePluralOrSlip() {
        val air = listOf(Unsupported.AirPlant)
        for (q in listOf("air plant", "Air Plants", "Tillandsia", "tilandsia")) assertEquals(q, air, unsupportedFor(q))
        val bamboo = listOf(Unsupported.LuckyBamboo)
        for (q in listOf("lucky bamboo", "Dracaena sanderiana", "dracaena braunii", "bamboo")) assertEquals(q, bamboo, unsupportedFor(q))
        val trap = listOf(Unsupported.Flytrap)
        for (q in listOf("Venus flytrap", "venus fly trap", "venus flytraps", "Dionaea muscipula", "Венерина мухоловка")) assertEquals(q, trap, unsupportedFor(q))
    }

    @Test
    fun aSpeciesOrCultivarOfAnUnsupportedGenusIsFoundButOtherDracaenaAreNot() {
        assertEquals(listOf(Unsupported.AirPlant), unsupportedFor("Tillandsia ionantha"))
        assertEquals(listOf(Unsupported.AirPlant), unsupportedFor("Tillandsia xerographica"))
        assertEquals(listOf(Unsupported.Flytrap), unsupportedFor("Dionaea muscipula 'B52'"))
        assertEquals(emptyList<Unsupported>(), unsupportedFor("Dracaena marginata"))
    }

    @Test
    fun anUnsupportedNameDoesNotFireOnOtherPlantsOrOnShortOrGenericQueries() {
        for (q in listOf("", "a", "ai", "air", "plant", "monstera", "dracaena", "zebrawort", "fern")) assertEquals(q, emptyList<Unsupported>(), unsupportedFor(q))
    }

    @Test
    fun anOverlappingQueryStillFindsTheSupportedRowsToo() {
        val withBamboo = db.copy(names = db.names + ("testus-bambusa" to row("Testus bambusa", "en" to "Garden bamboo")))
        assertEquals(listOf("Garden bamboo"), searchCare(withBamboo, "bamboo").map { it.label })
        assertEquals(listOf(Unsupported.LuckyBamboo), unsupportedFor("bamboo"))
    }
}
