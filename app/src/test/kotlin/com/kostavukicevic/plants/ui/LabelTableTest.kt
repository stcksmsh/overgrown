// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.ui

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.kostavukicevic.plants.R
import com.kostavukicevic.plants.Texts
import com.kostavukicevic.plants.data.AlertEvent
import com.kostavukicevic.plants.data.AlertKind
import com.kostavukicevic.plants.data.OutlookDay
import com.kostavukicevic.plants.data.PlaceEntity
import com.kostavukicevic.plants.data.PlantEntity
import com.kostavukicevic.plants.data.Warmth
import com.kostavukicevic.plants.engine.Action
import com.kostavukicevic.plants.engine.Alert
import com.kostavukicevic.plants.engine.AlertType
import com.kostavukicevic.plants.engine.CareProfile
import com.kostavukicevic.plants.engine.HoldReason
import com.kostavukicevic.plants.engine.Learning
import com.kostavukicevic.plants.engine.LightClass
import com.kostavukicevic.plants.engine.Moisture
import com.kostavukicevic.plants.engine.RainExposure
import com.kostavukicevic.plants.engine.WaterStrategy
import com.kostavukicevic.plants.engine.WindExposure
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.plus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

/**
 * Every value a person picks or reads has words, no two values shown together read the same, and each surface that
 * names a value uses the one label for it: the label strings are read only through their label function, and a
 * value named on several surfaces reads alike on each. A new enum value, a copied string or a surface with its own
 * words fails here.
 */
@RunWith(RobolectricTestRunner::class)
class LabelTableTest {
    private val c = ApplicationProvider.getApplicationContext<Application>()

    /** Fails unless every value in [table] has non-blank words and no two values share them. */
    private fun <T> distinct(what: String, table: Map<T, String>) {
        for ((value, words) in table) assertTrue("$what $value has no words", words.isNotBlank())
        val shared = table.entries.groupBy({ it.value }, { it.key }).filterValues { it.size > 1 }
        assertTrue("$what values share words: $shared", shared.isEmpty())
    }

    private fun <T> labels(values: List<T>, label: (T) -> Int) = values.associateWith { c.getString(label(it)) }

    @Test
    fun everySoilAnswerShownTogetherHasItsOwnWordsForEveryStrategy() {
        val drierBands = listOf(Moisture.OK, Moisture.DRY, Moisture.BONE_DRY)
        // The quick three, the three above the wet band, the plant screen's four, and Today's wet band added to the three.
        val shownTogether = listOf(Learning.QUICK_ANSWERS, drierBands, PLANT_ANSWERS, listOf(Moisture.TOO_WET) + drierBands)
        for (strategy in WaterStrategy.entries) {
            // Every band, the quick "dry" included, names its own felt condition, so the history never reads two
            // different answers as one (D144).
            distinct("$strategy all bands", labels(Moisture.entries) { Texts.soilWords(strategy, it) })
            for (answers in shownTogether) distinct("$strategy $answers", labels(answers) { Texts.soilWords(strategy, it) })
            // The history names a past answer as the buttons did.
            for (m in Moisture.entries) assertEquals(c.getString(Texts.soilWords(strategy, m)), answerLabel(c, m, strategy))
        }
    }

    @Test
    fun theQuickDryCoversTheDryBandAndNotOnlyBoneDry() {
        // Under the winter rules the quick three span the whole pot, so the quick "dry" must also fit the Dry band
        // (D82): words that only extend into the Bone dry label leave soil damp only deep down with no answer (D147).
        for (strategy in WaterStrategy.entries) {
            val quick = c.getString(Texts.soilWords(strategy, Moisture.DRY_OR_BONE_DRY))
            val boneDry = c.getString(Texts.soilWords(strategy, Moisture.BONE_DRY))
            assertFalse("$strategy quick dry \"$quick\" names only \"$boneDry\"", boneDry.startsWith(quick))
        }
    }

    @Test
    fun theSurfaceHintAsksForTheFeelBelowWhereItsAnswersDo() {
        // "Not sticky, damp below" and "Dry under the surface" need a finger in the soil, not only on it (D147).
        val profile = CareProfile(WaterStrategy.EVENLY_MOIST)
        for (strategy in listOf(WaterStrategy.EVENLY_MOIST, WaterStrategy.WET_FEET)) {
            val hint = c.getString(Texts.soilQuestion(strategy, profile).hint!!)
            assertTrue("$strategy hint \"$hint\"", hint.contains("2–3\u00A0cm"))
        }
    }

    @Test
    fun aNotificationsThreeSoilAnswersDifferInTheirFirstTenCharacters() {
        // A notification's action row can cut a long label to its first words; the three must still tell apart (D144).
        val notificationSets = listOf(Learning.QUICK_ANSWERS, listOf(Moisture.OK, Moisture.DRY, Moisture.BONE_DRY))
        for (strategy in WaterStrategy.entries) for (answers in notificationSets) {
            distinct("$strategy $answers cut", answers.associateWith { c.getString(Texts.soilWords(strategy, it)).take(10) })
        }
    }

    @Test
    fun everyPlacePickerValueHasItsOwnLabelAndHint() {
        distinct("light", labels(LightClass.entries, ::lightLabel))
        distinct("light hint", labels(LightClass.entries, ::lightHint))
        assertEquals(LightClass.entries.toSet(), lightOrder.toSet())
        distinct("rain", labels(RainExposure.entries, ::rainLabel))
        distinct("rain hint", labels(RainExposure.entries, ::rainHint))
        distinct("wind", labels(WindExposure.entries, ::windLabel))
        distinct("wind hint", labels(WindExposure.entries, ::windHint))
        distinct("warmth", labels(Warmth.entries, ::warmthName))
        distinct("warmth hint", labels(Warmth.entries, ::warmthHint))
        distinct("pot material", labels(materialChoices, ::materialLabel))
    }

    @Test
    fun aSpotIsNamedWithThePickersWords() {
        // Only the warmth: a light the spot stored before light became each plant's is not shown (D136).
        for (w in Warmth.entries) for (l in LightClass.entries) {
            val spot = PlaceEntity(name = "Spot", outdoor = false, latitude = 0.0, longitude = 0.0, warmth = w.name, lightClass = l.name)
            assertEquals(c.getString(warmthName(w)), spotWords(c, spot))
        }
        val cool = PlaceEntity(name = "Spot", outdoor = false, latitude = 0.0, longitude = 0.0, warmth = Warmth.COOL_SPOT.name, lightClass = LightClass.MEDIUM.name)
        assertEquals("Cool spot", spotWords(c, cool))
    }

    @Test
    fun eachHoldReasonHasItsOwnWordsAndTheDayStripNamesFrostAsTheAlertDoes() {
        distinct("hold reason", HoldReason.entries.associateWith { Texts.action(c, Action.Hold(it)) })
        val frost = c.getString(Texts.coldName(AlertType.FROST), "").trim().removeSuffix(".").trim()
        assertEquals(frost.lowercase(), c.getString(R.string.plant_strip_frost))
    }

    @Test
    fun theDayStripNamesEachFrostKindAsTheColdTableDoes() {
        val wed = TODAY.plus(DatePeriod(days = 1))
        val word = { t: AlertType -> c.getString(Texts.coldName(t), "").trim().removeSuffix(".").trim().lowercase() }
        val day = { strong: Boolean -> OutlookDay(wed, 0.5, frost = true, rain = false, heat = false, strong = strong) }
        assertEquals(word(AlertType.FROST), stripFrost(c.resources, day(false)))
        assertEquals(word(AlertType.ROOT_FREEZE_STRONG), stripFrost(c.resources, day(true)))
        assertEquals("severe frost", stripFrost(c.resources, day(true)))
    }

    @Test
    fun aLabelStringIsOnlyUsedThroughItsLabelFunction() {
        val sources = File("src/main/kotlin").walk().filter { it.extension == "kt" }.associateWith { it.readLines() }
        val labelFunctions = listOf(
            "lightLabel", "lightHint", "rainLabel", "rainHint", "windLabel", "windHint", "warmthName", "warmthHint",
            "materialLabel", "soilWords", "coldName", "action",
        )
        val id = Regex("""R\.string\.(\w+)""")
        for (name in labelFunctions) {
            // The function's lines: from its declaration to the closing brace at its own indent.
            val (file, lines) = sources.entries.single { (_, l) -> l.any { it.contains(Regex("""fun $name\(""")) } }
            val start = lines.indexOfFirst { it.contains(Regex("""fun $name\(""")) }
            val indent = lines[start].takeWhile { it == ' ' }
            val end = (start + 1 until lines.size).first { lines[it] == "$indent}" }
            val ids = (start..end).flatMap { id.findAll(lines[it]).map { m -> m.groupValues[1] }.toList() }.toSet()
                // action also words the watering and soil check; only its hold reasons are labels.
                .filter { name != "action" || it.startsWith("action_hold_") }
            assertTrue("$name has no label strings", ids.isNotEmpty())
            for ((other, otherLines) in sources) for ((i, line) in otherLines.withIndex()) {
                if (other == file && i in start..end) continue
                for (m in id.findAll(line)) {
                    assertTrue("${other.name}:${i + 1} uses ${m.value}, a label of $name; call $name instead", m.groupValues[1] !in ids)
                }
            }
        }
    }

    @Test
    fun eachColdSeverityHasOneNameOnCardTodayLineAndNotification() {
        val cold = listOf(AlertType.COLD, AlertType.FROST, AlertType.ROOT_FREEZE_CAUTION, AlertType.ROOT_FREEZE_STRONG)
        val wed = TODAY.plus(DatePeriod(days = 1))
        val boris = PlantEntity(id = 1, name = "Boris", placeId = BALCONY.id, canopyWidthCm = 20.0, potVolumeL = 2.0, acquiredOn = "2026-01-01")
        val names = cold.associateWith { t ->
            val e = AlertEvent(AlertKind.COLD, wed, wed, t, listOf(boris))
            val card = Texts.eventWhat(c, e, TODAY).removeSuffix(".")
            val line = Texts.alertSummary(c, listOf(Alert(t, wed)), TODAY).removeSuffix(".")
            val title = Texts.eventTitle(c, e, TODAY).removeSuffix(": Boris").removeSuffix(". Bring Boris in.")
            assertEquals("$t: the Today line names it as the card does", card, line)
            assertEquals("$t: the notification names it as the card does", card, title)
            card
        }
        // Both milder frosts read "Frost"; severe frost and a night below the plant's minimum each have their own name.
        assertEquals(names.getValue(AlertType.FROST), names.getValue(AlertType.ROOT_FREEZE_CAUTION))
        distinct("cold severity", names.filterKeys { it != AlertType.ROOT_FREEZE_CAUTION })
    }
}
