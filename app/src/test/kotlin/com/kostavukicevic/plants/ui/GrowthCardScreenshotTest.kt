// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.ui

import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.RoborazziTaskType
import com.github.takahirom.roborazzi.captureRoboImage
import com.kostavukicevic.plants.LocalBoris
import com.kostavukicevic.plants.data.PlantEntity
import com.kostavukicevic.plants.engine.Action
import com.kostavukicevic.plants.engine.PromptReason
import com.kostavukicevic.plants.ui.theme.Overgrown
import com.kostavukicevic.plants.ui.theme.OvergrownTheme
import com.kostavukicevic.plants.ui.theme.Spacing
import com.kostavukicevic.plants.ui.theme.Type
import kotlinx.datetime.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private const val SHOT = "growth-shot"

/**
 * Pictures for the owner's pick, written to the build directory and compared with nothing: two of the three variants
 * go once one is picked. What can fail here is cut text and small touch targets.
 */
@OptIn(ExperimentalRoborazziApi::class)
private val pictures = RoborazziOptions(taskType = RoborazziTaskType.Record)

private fun picture(name: String) = "build/growth/$name.png"

private fun plant(name: String = "Boris", widthCm: Double = 40.0): PlantEntity = fixture(name, archetype = "hardy-potted-conifer").plant.copy(canopyWidthCm = widthCm)

private val letters = GrowthVariant.entries.zip(listOf("A", "B", "C"))

@Composable
private fun Card(variant: GrowthVariant, plant: PlantEntity = plant(), saved: Double? = null) =
    GrowthCard(variant, plant, saved, onAnswer = {}, onNotNow = {}, onUndo = {}, onPhoto = {})

/** Each variant alone in a 360 dp window, light and dark, at 1.0x and 2.0x font scale: nothing cut, every target 48 dp. */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w360dp-h1600dp-xxhdpi")
class GrowthCardScreenshotTest(private val dark: Boolean, private val fontScale: Float) {

    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(RegisterHostActivity()).around(compose)

    private val suffix = "${if (dark) "dark" else "light"}_${fontScale}x"

    private fun show(card: @Composable () -> Unit) = compose.setContent {
        FontScaled(fontScale) {
            OvergrownTheme(dark = dark) {
                Box(Modifier.testTag(SHOT).fillMaxWidth().background(Overgrown.colors.ground).padding(Spacing.screen)) { card() }
            }
        }
    }

    private fun check(name: String) {
        compose.assertNoClippedText("growth $name $suffix")
        compose.assertTouchTargets("growth $name $suffix")
        compose.onNodeWithTag(SHOT).captureRoboImage(picture("${name}_$suffix"), roborazziOptions = pictures)
    }

    @Test
    fun twoSteps() {
        show { Card(GrowthVariant.TwoSteps) }
        check("A")
        compose.onNodeWithText("It has grown").performClick()
        check("A_second")
    }

    @Test
    fun widths() {
        show { Card(GrowthVariant.Widths) }
        check("B")
    }

    @Test
    fun words() {
        show { Card(GrowthVariant.Words) }
        check("C")
    }

    @Test
    fun otherWidth() {
        show { Card(GrowthVariant.Widths) }
        compose.onNodeWithText("Other width").performClick()
        check("other")
        compose.onNodeWithText("Save").performClick()
        check("other_refused")
    }

    @Test
    fun saved() {
        show { Card(GrowthVariant.Widths, saved = 50.0) }
        check("saved")
    }

    /** I3: a 12-letter name, with widths of three figures. */
    @Test
    fun longNameAndWideWidths() {
        var variant by mutableStateOf(GrowthVariant.TwoSteps)
        show { Card(variant, plant("Philodendron", 250.0)) }
        for ((v, letter) in letters) {
            variant = v
            check("long_$letter")
        }
    }

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "dark={0} fontScale={1}")
        fun params() = listOf(1.0f, 2.0f).flatMap { scale -> listOf(arrayOf<Any>(false, scale), arrayOf<Any>(true, scale)) }
    }
}

/** Each variant in the home page under Boris and one water card, and the sheets that show A, B and C together. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w360dp-h3000dp-xxhdpi")
class GrowthVariantsSheetTest {

    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(RegisterHostActivity()).around(compose)

    private fun shoot(name: String, before: () -> Unit = {}, content: @Composable () -> Unit) {
        compose.setContent { CompositionLocalProvider(LocalBoris provides true) { OvergrownTheme(dark = false, content = content) } }
        before()
        compose.assertNoClippedText(name)
        compose.onNodeWithTag(SHOT).captureRoboImage(picture(name), roborazziOptions = pictures)
    }

    @Composable
    private fun Today(variant: GrowthVariant, modifier: Modifier = Modifier) {
        val list = listOf(
            fixture("Pothos", Action.WaterNow(680, PromptReason.DRY_BY_MODEL), depletion = 0.8),
            fixture("Boris", next = LocalDate(2026, 11, 26), plant = plant(), depletion = 0.3),
            fixture("Fern", next = LocalDate(2026, 11, 28), archetype = "indoor-moisture-loving", depletion = 0.45),
        )
        Column(modifier.background(Overgrown.colors.ground).padding(Spacing.screen), verticalArrangement = Arrangement.spacedBy(Spacing.grid * 3)) {
            Text("Today", style = Type.display, color = Overgrown.colors.ink)
            HomeContent(list, TODAY, emptyList(), onPlant = {}, onAdd = {}, onWatered = { _, _ -> }, onAnswer = { _, _ -> }, prompts = { Card(variant) }) {}
        }
    }

    @Composable
    private fun Letter(letter: String, note: String) =
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.grid * 3)) {
            Box(Modifier.size(Spacing.grid * 13).background(Overgrown.colors.ink, CircleShape), contentAlignment = Alignment.Center) {
                Text(letter, style = Type.title, color = Overgrown.colors.onInk)
            }
            Text(note, style = Type.label, color = Overgrown.colors.ink)
        }

    @Test
    fun todayA() = shoot("today_A_light_1.0x") { Today(GrowthVariant.TwoSteps, Modifier.testTag(SHOT)) }

    @Test
    fun todayB() = shoot("today_B_light_1.0x") { Today(GrowthVariant.Widths, Modifier.testTag(SHOT)) }

    @Test
    fun todayC() = shoot("today_C_light_1.0x") { Today(GrowthVariant.Words, Modifier.testTag(SHOT)) }

    /** One under another, each card as wide as on a phone, so a 1080 px picture shows them at their real size. */
    @Test
    fun sheet() {
        val notes = listOf("Two taps when it has grown", "One tap, widths in cm", "One tap, in words")
        // The second A is tapped once, to show its next step.
        shoot("growth_variants", before = { compose.onAllNodesWithText("It has grown")[1].performClick() }) {
            Column(
                Modifier.testTag(SHOT).fillMaxWidth().background(Overgrown.colors.ground).padding(Spacing.screen),
                verticalArrangement = Arrangement.spacedBy(Spacing.grid * 3),
            ) {
                for ((i, pair) in letters.withIndex()) {
                    val (variant, letter) = pair
                    Letter(letter, notes[i])
                    Card(variant)
                    if (variant == GrowthVariant.TwoSteps) {
                        Text("After \"It has grown\":", style = Type.label, color = Overgrown.colors.ink)
                        Card(variant)
                    }
                }
            }
        }
    }

    /** The three home pages beside each other, for a wide screen. */
    @Test
    @Config(qualifiers = "w1080dp-h1600dp-xhdpi")
    fun sideBySide() = shoot("growth_variants_today") {
        Row(Modifier.testTag(SHOT).background(Overgrown.colors.ground)) {
            for ((variant, letter) in letters) {
                Column(Modifier.requiredWidth(360.dp).padding(top = Spacing.screen)) {
                    Box(Modifier.padding(start = Spacing.screen)) { Letter(letter, "") }
                    Today(variant)
                }
            }
        }
    }
}

/** What each answer hands the app, and the widths the card suggests. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w360dp-h1600dp-xhdpi")
class GrowthCardTest {

    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(RegisterHostActivity()).around(compose)

    private val answers = mutableListOf<Double>()
    private val taps = mutableListOf<String>()
    private var shown by mutableStateOf(0)
    private var saved by mutableStateOf<Double?>(null)

    private fun show(variant: GrowthVariant, lastCm: Double = 40.0) = compose.setContent {
        // A new key is a card seen for the first time.
        key(shown) {
            OvergrownTheme(dark = false) {
                GrowthCard(variant, plant(widthCm = lastCm), saved, onAnswer = { answers += it }, onNotNow = { taps += "not now" }, onUndo = { taps += "undo" }, onPhoto = { taps += "photo" })
            }
        }
    }

    private fun answerTo(vararg labels: String): Double {
        shown++
        answers.clear()
        for (l in labels) compose.onNodeWithText(l).performClick()
        compose.waitForIdle()
        return answers.single()
    }

    @Test
    fun suggestedWidthsAreWiderAndDifferent() {
        assertEquals(listOf(6, 7, 8), widerThan(5.0))
        assertEquals(listOf(9, 10, 12), widerThan(8.0))
        assertEquals(listOf(15, 18, 21), widerThan(14.0))
        assertEquals(listOf(45, 50, 60), widerThan(40.0))
        assertEquals(listOf(100, 110, 140), widerThan(90.0))
        assertEquals(listOf(260, 280, 300), widerThan(250.0))
    }

    /** Every width the form takes, in half centimetres: three rising whole widths it takes too, fewer only where three do not fit. */
    @Test
    fun suggestedWidthsHoldForEveryWidth() {
        for (half in 1..600) {
            val last = half / 2.0
            val wider = widerThan(last)
            assertEquals("$last", minOf(3, 300 - last.toInt()), wider.size)
            assertEquals("$last: $wider", wider.distinct().sorted(), wider)
            assertTrue("$last: $wider", wider.all { it > last && width(it.toString()) != null })
        }
    }

    @Test
    fun twoStepsAnswers() {
        show(GrowthVariant.TwoSteps)
        assertEquals(40.0, answerTo("Same size"), 0.0)
        for (w in listOf(45, 50, 60)) assertEquals(w.toDouble(), answerTo("It has grown", "$w\u00A0cm"), 0.0)
    }

    @Test
    fun widthsAnswers() {
        show(GrowthVariant.Widths)
        assertEquals(40.0, answerTo("Same"), 0.0)
        for (w in listOf(45, 50, 60)) assertEquals(w.toDouble(), answerTo("$w\u00A0cm"), 0.0)
        // I6: a button that shows only a width says what it is.
        compose.onNodeWithContentDescription("Same size, 40\u00A0cm wide").assertExists()
        compose.onNodeWithContentDescription("45\u00A0cm wide").assertExists()
    }

    @Test
    fun wordsAnswers() {
        show(GrowthVariant.Words)
        assertEquals(40.0, answerTo("Same size"), 0.0)
        assertEquals(45.0, answerTo("A little wider"), 0.0)
        assertEquals(60.0, answerTo("A lot wider"), 0.0)
        compose.onNodeWithText("Other width").assertDoesNotExist()
    }

    /** "Same size" keeps a stored width as it is, not as it is shown. */
    @Test
    fun sameSizeKeepsTheStoredWidth() {
        show(GrowthVariant.TwoSteps, lastCm = 33.333)
        compose.onNodeWithText("Last width: 33.3\u00A0cm.").assertExists()
        assertEquals(33.333, answerTo("Same size"), 0.0)
    }

    @Test
    fun otherWidthInTwoSteps() {
        show(GrowthVariant.TwoSteps)
        compose.onNodeWithText("Other width").assertDoesNotExist()
        compose.onNodeWithText("It has grown").performClick()
        compose.onNodeWithText("Other width").performClick()
        compose.onNode(hasSetTextAction()).performTextInput("47,5")
        compose.onNodeWithText("Save").performClick()
        assertEquals(listOf(47.5), answers)
    }

    /** The field takes a narrower width too, and refuses what the edit form refuses. */
    @Test
    fun otherWidthInWidths() {
        show(GrowthVariant.Widths)
        compose.onNodeWithText("Other width").performClick()
        for (bad in listOf("0", "301", "x")) {
            compose.onNode(hasSetTextAction()).performTextReplacement(bad)
            compose.onNodeWithText("Save").performClick()
            assertEquals(1, compose.onAllNodesWithText("Enter a width above 0 and up to 300 cm.").fetchSemanticsNodes().size)
        }
        assertEquals(emptyList<Double>(), answers)
        compose.onNode(hasSetTextAction()).performTextReplacement("25")
        compose.onNode(hasSetTextAction()).performImeAction()
        assertEquals(listOf(25.0), answers)
    }

    @Test
    fun notNowUndoAndPhoto() {
        show(GrowthVariant.Words)
        compose.onNodeWithText("Not now").performClick()
        saved = 50.0
        compose.onNodeWithText("Saved: 50\u00A0cm wide.").assertExists()
        compose.onNodeWithText("Has Boris grown?").assertDoesNotExist()
        compose.onNodeWithText("Undo").performClick()
        compose.onNodeWithText("Add a photo").performClick()
        assertEquals(listOf("not now", "undo", "photo"), taps)
        assertEquals(emptyList<Double>(), answers)
    }
}
