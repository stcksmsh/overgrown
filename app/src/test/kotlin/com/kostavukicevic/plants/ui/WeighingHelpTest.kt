// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.ui

import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import com.dropbox.differ.SimpleImageComparator
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.captureRoboImage
import com.kostavukicevic.plants.App
import com.kostavukicevic.plants.R
import com.kostavukicevic.plants.data.CalibrationEntity
import com.kostavukicevic.plants.ui.theme.Overgrown
import com.kostavukicevic.plants.ui.theme.OvergrownTheme
import com.kostavukicevic.plants.ui.theme.Spacing
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.TimeZone
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.time.Instant
import java.util.TimeZone as JavaTimeZone

/** The "How to weigh" page the weighing card opens, and the change shown beside each logged weight. */
@RunWith(RobolectricTestRunner::class)
class WeighingHelpTest {

    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(RegisterHostActivity()).around(compose)

    private fun s(id: Int, vararg args: Any) = compose.activity.getString(id, *args)

    private var zone: JavaTimeZone? = null

    // The log counts days in the device's zone; pin it so the fixture's days are the same on every machine.
    @Before
    fun pinZone() {
        zone = JavaTimeZone.getDefault()
        JavaTimeZone.setDefault(JavaTimeZone.getTimeZone("UTC"))
    }

    @After
    fun restoreZone() = JavaTimeZone.setDefault(zone)

    private fun waitFor(text: String, description: Boolean = false, substring: Boolean = false) = compose.waitUntil(10_000) {
        compose.onAllNodes(if (description) hasContentDescription(text, substring) else hasText(text, substring)).fetchSemanticsNodes().isNotEmpty()
    }

    @Test
    fun theWeighingCardLinksToThePageWithTheStepsAndSaysTheWeightsAreNotUsedYet() {
        val g = useTestDatabase()
        val id = plant(g, "Boris", place(g, "Balcony"))
        runBlocking { g.settings.setWeighing(true) }
        compose.setContent { OvergrownTheme { App(id) } }
        waitFor(s(R.string.weigh_link))
        compose.onNodeWithText(s(R.string.weigh_link)).performScrollTo().performClick()

        waitFor(s(R.string.weigh_numbers_not_used))
        for (h in listOf(R.string.weigh_title, R.string.weigh_steps, R.string.weigh_numbers)) {
            compose.onNode(hasText(s(h)) and SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading)).assertExists()
        }
        WEIGH_STEPS.forEachIndexed { i, step ->
            compose.onNodeWithText("${i + 1}.").assertExists()
            compose.onNodeWithText(s(step)).assertExists()
        }
        compose.onNodeWithText("app does not use these weights", substring = true).assertExists()
    }

    @Test
    fun eachEntryAfterTheFirstChangesFromTheOneBeforeItInTime() {
        val changes = massChanges(
            listOf(
                // Out of insertion order: id 4 was logged last but weighed first.
                entry(1, "2026-11-21T08:00:00Z", 1000.0),
                entry(2, "2026-11-23T08:00:00Z", 997.0),
                entry(3, "2026-11-23T18:00:00Z", 1177.0),
                entry(4, "2026-11-20T08:00:00Z", 1010.0),
            ),
            TimeZone.UTC,
        )
        assertEquals(setOf(1L, 2L, 3L), changes.keys)
        assertEquals(MassChange(-10.0, -10.0), changes[1])
        // A drop over two days.
        assertEquals(MassChange(-3.0, -1.5), changes[2])
        // A gain on the same day: grams only.
        assertEquals(MassChange(180.0, null), changes[3])
    }

    @Test
    fun calendarDaysAreCountedInTheGivenZone() {
        // 23:00 and 01:00 UTC are one day apart in UTC, the same day in Belgrade (UTC+1).
        val entries = listOf(entry(1, "2026-11-22T23:00:00Z", 1000.0), entry(2, "2026-11-23T01:00:00Z", 998.0))
        assertEquals(MassChange(-2.0, -2.0), massChanges(entries, TimeZone.UTC)[2])
        assertEquals(MassChange(-2.0, null), massChanges(entries, TimeZone.of("Europe/Belgrade"))[2])
    }

    @Test
    fun aChangeIsShownSignedAndReadInWords() {
        val c = compose.activity
        assertEquals("−3\u00A0g, −1.5\u00A0g/day", massChangeText(c, MassChange(-3.0, -1.5)))
        assertEquals("+180\u00A0g", massChangeText(c, MassChange(180.0, null)))
        assertEquals("0\u00A0g", massChangeText(c, MassChange(0.01, null)))
        assertEquals("3 grams less, 1.5 grams a day", massChangeSpoken(c, MassChange(-3.0, -1.5)))
        assertEquals("180 grams more", massChangeSpoken(c, MassChange(180.0, null)))
        assertEquals("1 gram less, 1 gram a day", massChangeSpoken(c, MassChange(-1.0, -1.0)))
        assertEquals("no change", massChangeSpoken(c, MassChange(0.0, 0.0)))
    }

    @Test
    fun theLogShowsTheChangesAndTalkBackReadsThemInWords() {
        val (g, db) = fixedClockGraph()
        val id = plant(g, "Boris", place(g, "Balcony"))
        runBlocking { calibrationFixture(id).forEach { db.dao().insertCalibration(it) } }
        compose.setContent { OvergrownTheme { SurfaceCard { Calibration(id, onHelp = {}, undo = testUndo()) } } }
        waitFor("+180\u00A0g")
        compose.onNodeWithText("−3\u00A0g, −1.5\u00A0g/day").assertExists()
        compose.onNode(hasContentDescription("180 grams more")).assertExists()
        compose.onNode(hasContentDescription("3 grams less, 1.5 grams a day")).assertExists()
        // The first entry has no change beside it.
        compose.onNodeWithText("1000.0\u00A0g full", substring = true).assertExists()
        compose.onAllNodes(hasContentDescription("grams", substring = true)).fetchSemanticsNodes().let { assertEquals(2, it.size) }
        compose.onAllNodes(hasText("g/day", substring = true)).fetchSemanticsNodes().let { assertEquals(1, it.size) }
    }
}

private fun entry(id: Long, at: String, grams: Double, note: String = "") =
    CalibrationEntity(id = id, plantId = 1, atEpochMs = Instant.parse(at).toEpochMilliseconds(), grams = grams, note = note)

/** Full on the 21st, a drop by the 23rd, then watered the same day. */
internal fun calibrationFixture(plantId: Long) = listOf(
    entry(0, "2026-11-21T08:00:00Z", 1000.0, "full").copy(plantId = plantId),
    entry(0, "2026-11-23T08:00:00Z", 997.0).copy(plantId = plantId),
    entry(0, "2026-11-23T18:00:00Z", 1177.0, "watered").copy(plantId = plantId),
)

/** The page and the weighing card with three entries, light and dark. Any changed pixel fails. */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w400dp-h1200dp-xhdpi")
class WeighingHelpScreenshotTest(private val dark: Boolean) {

    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(RegisterHostActivity()).around(compose)

    private val exact = RoborazziOptions(
        compareOptions = RoborazziOptions.CompareOptions(changeThreshold = 0f, imageComparator = SimpleImageComparator(maxDistance = 0f)),
    )

    private val name get() = if (dark) "dark" else "light"

    private var zone: JavaTimeZone? = null

    // Entry times are shown in the device's zone; pin it so the captures match on every machine.
    @Before
    fun pinZone() {
        zone = JavaTimeZone.getDefault()
        JavaTimeZone.setDefault(JavaTimeZone.getTimeZone("UTC"))
    }

    @After
    fun restoreZone() = JavaTimeZone.setDefault(zone)

    @OptIn(ExperimentalRoborazziApi::class)
    @Test
    fun page() {
        captureRoboImage("src/test/snapshots/weighing_help_$name.png", roborazziOptions = exact) {
            OvergrownTheme(dark = dark) {
                Box(Modifier.width(400.dp).background(Overgrown.colors.ground)) { WeighingHelpScreen(onBack = {}) }
            }
        }
    }

    @OptIn(ExperimentalRoborazziApi::class)
    @Test
    fun card() {
        val (g, db) = fixedClockGraph()
        val id = plant(g, "Boris", place(g, "Balcony"))
        runBlocking { calibrationFixture(id).forEach { db.dao().insertCalibration(it) } }
        compose.setContent {
            OvergrownTheme(dark = dark) {
                // On the ground's Surface, which gives the card's text its colour as the plant screen's Scaffold does.
                Surface(Modifier.width(400.dp), color = Overgrown.colors.ground) {
                    Box(Modifier.padding(Spacing.screen)) { SurfaceCard { Calibration(id, onHelp = {}, undo = testUndo()) } }
                }
            }
        }
        compose.waitUntil(10_000) { compose.onAllNodes(hasText("+180\u00A0g")).fetchSemanticsNodes().isNotEmpty() }
        compose.onRoot().captureRoboImage("src/test/snapshots/weighing_card_$name.png", roborazziOptions = exact)
    }

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "dark={0}")
        fun params() = listOf(arrayOf<Any>(false), arrayOf<Any>(true))
    }
}

/** An Undo holder the calibration card can delete into; nothing shows its snackbar. */
@Composable
internal fun testUndo(): UndoDelete {
    val scope = rememberCoroutineScope()
    return remember { UndoDelete(SnackbarHostState(), scope) }
}
