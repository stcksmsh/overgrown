// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.RoborazziTaskType
import com.github.takahirom.roborazzi.captureRoboImage
import com.kostavukicevic.plants.R
import com.kostavukicevic.plants.Texts
import com.kostavukicevic.plants.engine.Moisture
import com.kostavukicevic.plants.engine.WaterStrategy
import com.kostavukicevic.plants.ui.theme.OvergrownTheme
import kotlinx.datetime.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Invented, so that no capture carries anyone's plant. */
private const val NAME = "Philodendron"

private val DRIED_OUT = SymptomFact(FactKind.DRY, LocalDate(2027, 3, 4))
private val HISTORY = listOf(DRIED_OUT, SymptomFact(FactKind.WATERED, LocalDate(2027, 3, 16)), SymptomFact(FactKind.MOVED, LocalDate(2027, 3, 9)))

private const val OUT = "build/symptoms"

/**
 * The three variants of the symptom checker in a 360 dp window: pictures for the owner's pick, written to the build
 * directory and compared with nothing, as two of them go once one is picked. What can fail is cut text, a small touch
 * target or a wrong first step.
 */
@OptIn(ExperimentalRoborazziApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w360dp-h4000dp-xhdpi")
class SymptomScreenshotTest {

    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(RegisterHostActivity()).around(compose)

    private data class Look(val dark: Boolean = false, val scale: Float = 1.0f) {
        val suffix = "${if (dark) "dark" else "light"}_${scale}x"
    }

    private var look by mutableStateOf(Look())

    private fun text(id: Int, vararg args: Any): String = RuntimeEnvironment.getApplication().getString(id, *args)

    private fun tap(id: Int) = compose.onNodeWithText(text(id)).performClick()

    private fun soil(m: Moisture) = tap(Texts.soilWords(WaterStrategy.DRY_TOP_PART, m))

    private fun capture(name: String) {
        // Lets the ripple of the last tap fade, so that no tile looks half picked.
        compose.mainClock.advanceTimeBy(2_000)
        val screen = "${name}_${look.suffix}"
        compose.assertNoClippedText(screen)
        compose.assertTouchTargets(screen)
        val file = File("$OUT/$screen.png")
        compose.onRoot().captureRoboImage(file.path, roborazziOptions = RoborazziOptions(taskType = RoborazziTaskType.Record))
        cropEmptyEnd(file)
    }

    /** The window is tall so that nothing scrolls; the empty ground under the last thing on the page is cut off. */
    private fun cropEmptyEnd(file: File) {
        val all = BitmapFactory.decodeFile(file.path)
        val ground = all.getPixel(0, all.height - 1)
        val row = IntArray(all.width)
        var last = all.height - 1
        while (last > 0) {
            all.getPixels(row, 0, all.width, 0, last, all.width, 1)
            if (row.any { it != ground }) break
            last--
        }
        val cropped = Bitmap.createBitmap(all, 0, 0, all.width, minOf(all.height, last + 48))
        file.outputStream().use { cropped.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    /** The light captures [names] side by side, each under its name. */
    private fun sheet(to: String, names: List<String>) {
        val shots = names.map { BitmapFactory.decodeFile("$OUT/${it}_${Look().suffix}.png") }
        val gap = 32
        val top = 64
        val sheet = Bitmap.createBitmap(shots.sumOf { it.width + gap } + gap, shots.maxOf { it.height } + top + gap, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(sheet)
        canvas.drawColor(Color.rgb(0x60, 0x60, 0x60))
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textSize = 40f }
        var x = gap
        shots.forEachIndexed { i, shot ->
            canvas.drawText("${i + 1}. ${names[i].substringAfter('_').replace('_', ' ')}", x.toFloat(), 46f, paint)
            canvas.drawBitmap(shot, x.toFloat(), top.toFloat(), null)
            x += shot.width + gap
        }
        File("$OUT/$to.png").outputStream().use { sheet.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun show(variant: SymptomVariant, facts: List<SymptomFact> = HISTORY, onSoil: (Moisture) -> Unit = {}) {
        File(OUT).mkdirs()
        compose.setContent {
            // Each look starts from a screen of its own, with nothing picked.
            key(look) {
                FontScaled(look.scale) {
                    OvergrownTheme(dark = look.dark) { SymptomScreen(NAME, WaterStrategy.DRY_TOP_PART, facts, variant, onSoil, onBack = {}) }
                }
            }
        }
    }

    private fun inEveryLook(walk: () -> Unit) {
        for (l in listOf(Look(), Look(scale = 2.0f), Look(dark = true), Look(dark = true, scale = 2.0f))) {
            look = l
            compose.waitForIdle()
            walk()
        }
    }

    private fun assertWater(shown: Boolean) {
        val node = compose.onNodeWithText(text(R.string.symptom_water_it))
        if (shown) node.assertExists() else node.assertDoesNotExist()
    }

    @Test
    fun steps() {
        val answers = mutableListOf<Moisture>()
        show(SymptomVariant.STEPS) { answers += it }
        inEveryLook {
            capture("A_symptom")
            tap(R.string.symptom_yellow)
            capture("A_soil")
            soil(Moisture.BONE_DRY)
            assertWater(true)
            capture("A_yellow_dry")
            tap(R.string.back)
            tap(R.string.back)
            tap(R.string.symptom_drooping)
            soil(Moisture.OK)
            assertWater(false)
            capture("A_drooping_damp")
        }
        assertEquals(List(4) { listOf(Moisture.BONE_DRY, Moisture.OK) }.flatten(), answers)
        sheet("sheet_A", listOf("A_symptom", "A_soil", "A_yellow_dry", "A_drooping_damp"))
    }

    @Test
    fun onePage() {
        show(SymptomVariant.ONE_PAGE)
        inEveryLook {
            capture("B_symptom")
            tap(R.string.symptom_yellow)
            capture("B_soil")
            soil(Moisture.BONE_DRY)
            assertWater(true)
            capture("B_yellow_dry")
            tap(R.string.symptom_drooping)
            soil(Moisture.OK)
            assertWater(false)
            capture("B_drooping_damp")
        }
        sheet("sheet_B", listOf("B_symptom", "B_soil", "B_yellow_dry", "B_drooping_damp"))
    }

    @Test
    fun answerFirst() {
        show(SymptomVariant.ANSWER_FIRST)
        inEveryLook {
            capture("C_symptom")
            tap(R.string.symptom_yellow)
            capture("C_soil")
            soil(Moisture.BONE_DRY)
            assertWater(true)
            capture("C_yellow_dry")
            tap(R.string.symptom_change_name)
            capture("C_yellow_row_open")
            tap(R.string.back)
            tap(R.string.symptom_drooping)
            soil(Moisture.OK)
            assertWater(false)
            capture("C_drooping_damp")
        }
        sheet("sheet_C", listOf("C_symptom", "C_soil", "C_yellow_dry", "C_yellow_row_open", "C_drooping_damp"))
    }

    /** The answers, spelled out here and not taken from the code, after which it may say to water. */
    private fun dryAnswer(strategy: WaterStrategy, soil: Moisture?) = when (strategy) {
        WaterStrategy.DRY_OUT_FULLY, WaterStrategy.EPIPHYTE_SOAK -> soil == Moisture.BONE_DRY
        WaterStrategy.DRY_TOP_PART, WaterStrategy.EVENLY_MOIST, WaterStrategy.WET_FEET -> soil == Moisture.DRY || soil == Moisture.BONE_DRY
    }

    @Test
    fun waterIsSaidOnlyAfterADryAnswer() {
        val histories = listOf(emptyList(), HISTORY, FactKind.entries.map { SymptomFact(it, LocalDate(2027, 3, 4)) })
        val answers = listOf(null, Moisture.TOO_WET, Moisture.OK, Moisture.DRY, Moisture.BONE_DRY)
        val step = Regex("""(^|[.?!:] )Water\b""")
        for (symptom in Symptom.entries) for (strategy in WaterStrategy.entries) for (soil in answers) for (facts in histories) {
            val a = symptomAnswer(symptom, strategy, soil, facts)
            val said = (a.now + a.causes.flatMap { listOf(it.name, it.check, it.step) } + listOfNotNull(a.note)).map { text(it) }
            val expected = symptom != Symptom.PESTS && dryAnswer(strategy, soil)
            assertEquals("$symptom $strategy $soil: $said", expected, said.any { step.containsMatchIn(it) })
            assertTrue("$symptom $strategy $soil: ${a.causes.size} causes", a.causes.size in 1..3)
        }
    }

    @Test
    fun aPlantThatDriesOutFullyIsNotTooDryAtBoneDry() {
        val a = symptomAnswer(Symptom.YELLOW, WaterStrategy.DRY_OUT_FULLY, Moisture.BONE_DRY, HISTORY)
        assertTrue(a.causes.none { it.name == R.string.symptom_dry_name || it.name == R.string.symptom_dried_name })
        assertNull(a.history.find { it.kind == FactKind.DRY })
        assertTrue(R.string.symptom_water_dries_fully in a.now)
    }

    @Test
    fun aDryPastAndAWetPresentShowBothAndDoNotSayWater() {
        val a = symptomAnswer(Symptom.YELLOW, WaterStrategy.DRY_TOP_PART, Moisture.TOO_WET, listOf(DRIED_OUT))
        assertEquals(listOf(DRIED_OUT), a.history)
        assertEquals(R.string.symptom_no_water, a.now.first())
        assertEquals(R.string.symptom_wet_name, a.causes.first().name)
        assertNotNull(a.causes.find { it.name == R.string.symptom_dried_name })
    }

    @Test
    fun withNoHistoryItSaysSoAndGivesTheCauses() {
        show(SymptomVariant.STEPS, facts = emptyList())
        tap(R.string.symptom_tips)
        soil(Moisture.OK)
        compose.onNodeWithText(text(R.string.symptom_history_none, NAME)).assertExists()
        compose.onNodeWithText(text(R.string.symptom_air_name)).assertExists()
    }

    @Test
    fun insectsAskNothingAboutTheSoil() {
        show(SymptomVariant.ONE_PAGE)
        tap(R.string.symptom_pests)
        compose.onNodeWithText(text(R.string.symptom_soil_question)).assertDoesNotExist()
        compose.onNodeWithText(text(R.string.symptom_mites_name)).assertExists()
    }

    @Test
    fun noStringPromisesAnything() {
        val words = File("src/main/res/values/strings_symptoms.xml").readText().replace(Regex("(?s)<!--.*?-->"), "")
        assertNull(Regex("""(?i)safe|healthy|harmless|\bit is\b""").find(words)?.value)
    }
}
