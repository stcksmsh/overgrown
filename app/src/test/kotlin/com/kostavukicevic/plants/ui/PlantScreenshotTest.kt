// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.dropbox.differ.SimpleImageComparator
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.captureScreenRoboImage
import com.kostavukicevic.plants.Graph
import com.kostavukicevic.plants.R
import com.kostavukicevic.plants.caredb.CareDb
import com.kostavukicevic.plants.data.EventEntity
import com.kostavukicevic.plants.data.GardenDb
import com.kostavukicevic.plants.data.PlaceEntity
import com.kostavukicevic.plants.data.PlantEntity
import com.kostavukicevic.plants.data.Warmth
import com.kostavukicevic.plants.data.WeatherDayEntity
import com.kostavukicevic.plants.engine.Coefficients
import com.kostavukicevic.plants.ui.theme.OvergrownTheme
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.plus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.time.Duration.Companion.hours

/**
 * Golden images of the plant screen, light and dark, at 1.0x, 1.3x and 2.0x: an outdoor plant with frost ahead and two
 * weeks of history, a plant the app knows well, a plant with nothing logged, a tender plant on a cool sill in winter,
 * the edit-entry dialog, and the toxicity lines for unknown, no known and toxic fixture species. The window is tall enough to show the whole page.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w400dp-h1800dp-xhdpi")
class PlantScreenshotTest(private val dark: Boolean, private val fontScale: Float) {

    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(RegisterHostActivity()).around(DeviceFontScale(fontScale)).around(compose)

    private val suffix = "${if (dark) "dark" else "light"}_${fontScale}x"

    private val exact = RoborazziOptions(
        compareOptions = RoborazziOptions.CompareOptions(changeThreshold = 0f, imageComparator = SimpleImageComparator(maxDistance = 0f)),
    )

    private var now = PLANT_TEST_NOW
    /** Set before the graph is first used to show the fixture care database instead of the bundled one. */
    private var fixture: CareDb? = null
    private val graph: Pair<Graph, GardenDb> by lazy { fixedClockGraph({ now }, fixture) }
    private val g get() = graph.first
    private val db get() = graph.second

    private fun s(id: Int, vararg args: Any) = compose.activity.getString(id, *args)

    private fun start(plantId: Long) = compose.setContent {
        FontScaled(fontScale) {
            OvergrownTheme(dark = dark) { PlantScreen(plantId, onBack = {}, onEdit = {}, careDb = fixture ?: g.careDb) }
        }
    }

    private fun waitFor(text: String, description: Boolean = false, substring: Boolean = false) = compose.waitUntil(15_000) {
        compose.onAllNodes(if (description) hasContentDescription(text, substring) else hasText(text, substring)).fetchSemanticsNodes().isNotEmpty()
    }

    /**
     * The strip and the weather credit under it each come from a query of their own after the status; until both land,
     * the page below them moves. The providers are set, and empty, for a plant without a credit.
     */
    private fun waitForStrip(contains: String = s(R.string.plant_next_days)) {
        waitFor(contains, description = true, substring = true)
        compose.waitUntil(15_000) { compose.onAllNodes(SemanticsMatcher.keyIsDefined(WeatherProviders)).fetchSemanticsNodes().isNotEmpty() }
    }

    @OptIn(ExperimentalRoborazziApi::class)
    private fun capture(name: String) {
        compose.waitForIdle()
        captureScreenRoboImage("src/test/snapshots/plant_${name}_$suffix.png", roborazziOptions = exact)
    }

    private fun log(plantId: Long, date: String, type: String, moisture: String? = null, ranOut: Boolean? = null) =
        runBlocking { db.dao().insertEvent(EventEntity(plantId = plantId, date = date, type = type, moisture = moisture, ranOutOfBottom = ranOut)) }

    /** An outdoor juniper with frost on Friday and Monday, rain on Sunday between, and entries this week and last. */
    private fun outdoorPlant(): Long = runBlocking {
        val balcony = g.garden.savePlace(PlaceEntity(name = "Balcony", outdoor = true, latitude = 44.8, longitude = 20.5))
        val today = LocalDate(2026, 11, 24)
        db.dao().upsertWeather(
            (0 until 10).map { i ->
                val frost = i == 3 || i == 6
                WeatherDayEntity(
                    placeId = balcony, date = today.plus(DatePeriod(days = i)).toString(),
                    tMinC = if (frost) -6.0 else 4.0, tMaxC = if (frost) 3.0 else 11.0,
                    precipitationMm = if (i == 5) 8.0 else 0.0, provider = "test", fetchedAtEpochMs = PLANT_TEST_NOW.toEpochMilliseconds(),
                )
            },
        )
        g.garden.savePlant(
            PlantEntity(
                name = "Juniper", placeId = balcony, archetypeId = "hardy-potted-conifer", canopyWidthCm = 40.0, potVolumeL = 12.0,
                acquiredOn = "2026-11-01",
            ),
        ).also { id ->
            log(id, "2026-11-16", "WATERED", ranOut = true)
            log(id, "2026-11-19", "CHECK_IN", "OK")
            log(id, "2026-11-21", "FED")
            log(id, "2026-11-23", "CHECK_IN", "DRY")
            log(id, "2026-11-23", "WATERED", ranOut = false)
        }
    }

    @Test
    fun full() {
        val id = outdoorPlant()
        start(id)
        waitForStrip(s(R.string.plant_strip_frost))
        waitFor(s(R.string.plant_week_last))
        capture("full")
    }

    private fun livingRoom() = runBlocking { g.garden.savePlace(PlaceEntity(name = "Living room", outdoor = false, latitude = 44.8, longitude = 20.5, lightClass = "HIGH")) }

    /** "Bring inside" tapped: one chip per indoor place. */
    @Test
    fun insideChoice() {
        val id = outdoorPlant()
        livingRoom()
        start(id)
        waitForStrip(s(R.string.plant_strip_frost))
        compose.onNodeWithText(s(R.string.inside_bring)).performScrollTo().performClick()
        waitFor("Living room")
        compose.onNodeWithText("Living room").performScrollTo()
        capture("inside_choice")
    }

    /** Brought inside: where it is and "Taken out", no frost on the strip and no alerts. */
    @Test
    fun inside() {
        val id = outdoorPlant()
        runBlocking { g.garden.broughtInside(id, livingRoom()) }
        start(id)
        waitFor(s(R.string.inside_at, "Living room"))
        waitForStrip()
        // The place's name in the history comes from another flow than the entry: until then the line has no name.
        waitFor(s(R.string.history_brought_inside, "24 Nov", "Living room"))
        capture("inside")
    }

    @Test
    fun editEntry() {
        val id = outdoorPlant()
        start(id)
        val line = s(R.string.plant_history_check_in, "23 Nov", s(R.string.answer_dry_past_3cm_not_light))
        openEdit(line)
        capture("edit_entry")
    }

    private fun openEdit(line: String) {
        waitFor(s(R.string.entry_menu_named, line), description = true)
        waitForStrip(s(R.string.plant_strip_frost))
        compose.openEntryMenu(line)
        compose.onNodeWithContentDescription(s(R.string.edit_named, line)).performClick()
        waitFor(s(R.string.plant_edit_entry))
    }

    private val radio = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton)

    /** The answers the edit dialog offers, or only the [chosen] of them. */
    private fun answers(chosen: Boolean = false): List<String> = compose.onAllNodes(if (chosen) radio and isSelected() else radio)
        .fetchSemanticsNodes().map { it.config[SemanticsProperties.Text].joinToString("") }

    private fun save() {
        compose.onNodeWithText(s(R.string.save)).performClick()
        compose.waitUntil(15_000) { compose.onAllNodes(hasText(s(R.string.plant_edit_entry))).fetchSemanticsNodes().isEmpty() }
    }

    private val four = listOf(
        R.string.answer_top_still_damp, R.string.answer_top_3cm_dry, R.string.answer_dry_past_3cm_not_light, R.string.answer_dry_through_pot_light,
    )

    /** Today and a notification store one "Dry" for both dry bands: only an entry that has it offers it, as chosen. */
    @Test
    fun editingAQuickDryAnswer() {
        val id = outdoorPlant()
        val entry = log(id, "2026-11-22", "CHECK_IN", "DRY_OR_BONE_DRY")
        fun stored() = runBlocking { db.dao().event(entry) }!!.moisture
        fun line(answer: Int) = s(R.string.plant_history_check_in, "22 Nov", s(answer))
        val quick = R.string.answer_dry_past_3cm
        start(id)

        openEdit(line(quick))
        assertEquals((four + quick).map { s(it) }, answers())
        assertEquals(listOf(s(quick)), answers(chosen = true))
        save()
        assertEquals("DRY_OR_BONE_DRY", stored())

        openEdit(line(quick))
        compose.onNode(radio and hasText(s(R.string.answer_top_3cm_dry))).performScrollTo().performClick()
        assertEquals(listOf(s(R.string.answer_top_3cm_dry)), answers(chosen = true))
        save()
        assertEquals("OK", stored())

        openEdit(line(R.string.answer_top_3cm_dry))
        assertEquals(four.map { s(it) }, answers())
        assertEquals(listOf(s(R.string.answer_top_3cm_dry)), answers(chosen = true))
    }

    @Test
    fun empty() {
        val id = runBlocking {
            val hall = g.garden.savePlace(PlaceEntity(name = "Hall", outdoor = false, latitude = 44.8, longitude = 20.5))
            g.garden.savePlant(PlantEntity(name = "Fern", placeId = hall, archetypeId = "indoor-moisture-loving", canopyWidthCm = 20.0, potVolumeL = 2.0, acquiredOn = "2026-11-20"))
        }
        start(id)
        waitFor(s(R.string.plant_history_empty))
        waitForStrip()
        capture("empty")
    }

    /** A tender pothos on a cool window sill in November: the cold-glass line under the status (D150). */
    @Test
    fun coldGlass() {
        val id = runBlocking {
            val sill = g.garden.savePlace(PlaceEntity(name = "Sill", outdoor = false, latitude = 44.8, longitude = 20.5, warmth = Warmth.COOL_SPOT.name))
            g.garden.savePlant(PlantEntity(name = "Pothos", placeId = sill, archetypeId = "indoor-tropical-foliage", canopyWidthCm = 30.0, potVolumeL = 3.0, acquiredOn = "2026-11-20"))
        }
        start(id)
        waitFor(s(R.string.cold_glass))
        waitForStrip()
        capture("cold_glass")
    }

    /**
     * A pothos looked after for eight weeks: each day the person answers what the soil really is (the app's own
     * prediction) and waters once it is dry, until the app knows it well.
     */
    @Test
    fun learned() {
        val id = runBlocking {
            val kitchen = g.garden.savePlace(PlaceEntity(name = "Kitchen", outdoor = false, latitude = 44.8, longitude = 20.5))
            g.garden.savePlant(PlantEntity(name = "Pothos", placeId = kitchen, archetypeId = "indoor-tropical-foliage", canopyWidthCm = 30.0, potVolumeL = 3.0, acquiredOn = "2026-09-28"))
        }
        runBlocking {
            var day = LocalDate(2026, 9, 29)
            while (day < LocalDate(2026, 11, 24)) {
                now = day.atStartOfDayIn(TimeZone.UTC) + 10.hours
                val d = g.garden.status(id)!!.state.depletion
                when {
                    d >= Coefficients.BAND_DRY_MAX -> {
                        g.garden.checkIn(id, "BONE_DRY")
                        g.garden.watered(id, ranOutOfBottom = true)
                    }
                    d >= Coefficients.BAND_OK_MAX -> g.garden.checkIn(id, "DRY")
                    else -> Unit
                }
                day = day.plus(DatePeriod(days = 1))
            }
            now = PLANT_TEST_NOW
            val sd = g.garden.status(id)!!.state.belief.sd
            assertTrue("not learned: sd $sd", sd < Coefficients.CONFIDENT_SD)
        }
        start(id)
        waitFor(s(R.string.plant_knows_well, "Pothos"))
        waitForStrip()
        capture("learned")
    }

    /** An indoor plant of a fixture species from ToxicityTest, for its toxicity lines. */
    private fun toxicity(slug: String, name: String) {
        fixture = ToxicityTest.FIXTURE
        val id = runBlocking {
            val hall = g.garden.savePlace(PlaceEntity(name = "Hall", outdoor = false, latitude = 44.8, longitude = 20.5))
            g.garden.savePlant(PlantEntity(name = "Fern", placeId = hall, speciesSlug = slug, canopyWidthCm = 20.0, potVolumeL = 2.0, acquiredOn = "2026-11-20"))
        }
        start(id)
        waitFor(s(R.string.toxicity_disclaimer))
        waitForStrip()
        capture(name)
    }

    @Test
    fun toxicityUnknown() = toxicity("unknownus", "toxicity_unknown")

    @Test
    fun toxicityNoKnown() = toxicity("nonus", "toxicity_no_known")

    /** Toxic for cats, an irritant for dogs, none known for horses, unknown for people. */
    @Test
    fun toxicityToxic() = toxicity("toxicus", "toxicity_toxic")

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "dark={0} fontScale={1}")
        fun params() = listOf(1.0f, 1.3f, 2.0f).flatMap { scale -> listOf(arrayOf<Any>(false, scale), arrayOf<Any>(true, scale)) }
    }
}

