// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import com.kostavukicevic.plants.Graph
import com.kostavukicevic.plants.R
import com.kostavukicevic.plants.Texts
import com.kostavukicevic.plants.data.PlaceEntity
import com.kostavukicevic.plants.data.PlantEntity
import com.kostavukicevic.plants.engine.Alert
import com.kostavukicevic.plants.engine.AlertType
import com.kostavukicevic.plants.engine.WaterStrategy
import com.kostavukicevic.plants.ui.theme.OvergrownTheme
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/** The plant screen's care line in plain words, and one cold line per kind naming its nights as the day strip does. */
@RunWith(RobolectricTestRunner::class)
class PlantPolishTest {

    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(RegisterHostActivity()).around(compose)

    private val graph: Pair<Graph, *> by lazy { fixedClockGraph(careDb = ToxicityTest.FIXTURE) }
    private val g get() = graph.first

    private fun showsCareLine(line: String, speciesSlug: String? = null, archetypeId: String? = null) {
        val id = runBlocking {
            val hall = g.garden.savePlace(PlaceEntity(name = "Hall", outdoor = false, latitude = 44.8, longitude = 20.5))
            g.garden.savePlant(
                PlantEntity(name = "Test", placeId = hall, speciesSlug = speciesSlug, archetypeId = archetypeId, canopyWidthCm = 20.0, potVolumeL = 2.0, acquiredOn = "2026-11-01"),
            )
        }
        compose.setContent { OvergrownTheme { PlantScreen(id, onBack = {}, onEdit = {}, careDb = ToxicityTest.FIXTURE) } }
        compose.waitUntil(15_000) { compose.onAllNodes(hasText(line)).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test
    fun aSpeciesPlantNamesItsSpecies() = showsCareLine("Care rules for: Toxicus testus", speciesSlug = "toxicus")

    @Test
    fun aProfilePlantNamesItsProfileWithoutQuotes() = showsCareLine("Care rules for: Fixture group", archetypeId = "fixture-group")

    @Test
    fun aPlantWithNoTypeSaysItUsesGeneralRules() = showsCareLine("Using general care rules. Pick a plant type for better advice.")

    @Test
    fun noStringSaysNoCareDataOrQuotesAProfile() {
        val files = File("src/main/res").walk().filter { it.extension == "xml" && it.parentFile.name.startsWith("values") }.toList()
        assertTrue("no values files found from ${File(".").absolutePath}", files.isNotEmpty())
        val offending = mutableListOf<String>()
        for (f in files) {
            val strings = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(f).documentElement.getElementsByTagName("string")
            for (i in 0 until strings.length) {
                val e = strings.item(i) as Element
                if ("No care data" in e.textContent || "profile \"" in e.textContent) offending += "${f.parentFile.name}/${f.name}/${e.getAttribute("name")}"
            }
        }
        assertTrue("jargon in: $offending", offending.isEmpty())
    }

    private fun bounds(text: String) = compose.onNodeWithText(text).fetchSemanticsNode().boundsInRoot

    /** As on Today's soil card: labels too long for half the width each are stacked at full width, all one height. */
    @Test
    fun theSoilAnswersStackAsOnTodayAndWateredAndSnoozeShareARow() {
        val c = compose.activity
        showsCareLine(c.getString(R.string.plant_care_source_generic))
        // Whichever strategy the generic plant is watered by: the one whose words are on screen.
        val strategy = WaterStrategy.entries.first { st -> compose.onAllNodes(hasText(answerLabel(c, PLANT_ANSWERS.first(), st))).fetchSemanticsNodes().isNotEmpty() }
        val answers = PLANT_ANSWERS.map { bounds(answerLabel(c, it, strategy)) }
        assertEquals("answers not one width: $answers", 1, answers.map { it.width }.distinct().size)
        assertEquals("answers not one left edge: $answers", 1, answers.map { it.left }.distinct().size)
        assertEquals("answers not one height: $answers", 1, answers.map { it.height }.distinct().size)
        assertTrue("answers not stacked: $answers", answers.zipWithNext().all { (a, b) -> a.bottom <= b.top })
        val watered = bounds(c.getString(R.string.plant_watered))
        val snooze = bounds(c.getString(R.string.plant_snooze))
        assertEquals("Watered and Snooze not in one row", watered.top, snooze.top)
        assertEquals("Watered and Snooze not one height", watered.height, snooze.height)
        assertTrue("Watered and Snooze inside the answers", watered.top >= answers.last().bottom)
    }

    private fun lines(vararg alerts: Alert) = alertLines(compose.activity, alerts.toList())

    // Fri 27 Nov, Sat 28 Nov, Mon 30 Nov, Wed 2 Dec 2026.
    private val fri = LocalDate(2026, 11, 27)
    private val sat = LocalDate(2026, 11, 28)
    private val mon = LocalDate(2026, 11, 30)
    private val wed = LocalDate(2026, 12, 2)

    @Test
    fun twoFrostNightsAreOneLineNamingBothDays() {
        val caution = AlertType.ROOT_FREEZE_CAUTION
        assertEquals(
            listOf("Frost Fri and Mon. Move the pot against a wall or insulate it."),
            lines(Alert(caution, fri), Alert(caution, mon)),
        )
    }

    @Test
    fun oneFrostNightHasNoAnd() {
        assertEquals(listOf("Frost Fri. This plant is frost-tender. Bring it indoors."), lines(Alert(AlertType.FROST, fri)))
    }

    @Test
    fun threeRunsTakeTheStripsListAndConsecutiveNightsARange() {
        val strong = AlertType.ROOT_FREEZE_STRONG
        assertEquals(
            listOf("Severe frost Fri-Sat, Mon, Wed. Move the pot somewhere sheltered or wrap it well."),
            lines(Alert(strong, fri), Alert(strong, sat), Alert(strong, mon), Alert(strong, wed)),
        )
    }

    /** A repeated night counts once. */
    @Test
    fun eachColdKindKeepsItsOwnNameAndOtherAlertsKeepTheirLines() {
        val heat = Alert(AlertType.HEAT, wed)
        assertEquals(
            listOf(
                "Cold nights Fri. Colder than this plant takes. Bring it indoors.",
                Texts.alert(compose.activity, heat),
                "Severe frost Mon. Move the pot somewhere sheltered or wrap it well.",
            ),
            lines(Alert(AlertType.COLD, fri), heat, Alert(AlertType.ROOT_FREEZE_STRONG, mon), Alert(AlertType.COLD, fri)),
        )
    }

    @Test
    fun noColdEventsNoLine() {
        assertEquals(emptyList<String>(), lines())
    }
}
