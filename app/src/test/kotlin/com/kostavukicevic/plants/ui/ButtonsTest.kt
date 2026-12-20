// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.ui

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import com.kostavukicevic.plants.engine.AlertType
import com.kostavukicevic.plants.ui.theme.OvergrownTheme
import com.kostavukicevic.plants.ui.theme.Spacing
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

/** One button shape and one text action (D160). */
@RunWith(RobolectricTestRunner::class)
class ButtonsTest {
    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(RegisterHostActivity()).around(compose)

    private fun bounds(text: String) = compose.onNodeWithText(text, useUnmergedTree = true).getBoundsInRoot()

    /** Material's default button shape is a pill; DESIGN 4 says radius 12 for every filled and outlined button. */
    @Test
    fun everyFilledOrOutlinedButtonHasTheButtonRadius() {
        val bare = mutableListOf<String>()
        val call = Regex("""(?<![A-Za-z])(Button|OutlinedButton)\(""")
        for (file in File("src/main/kotlin/com/kostavukicevic/plants/ui").walk().filter { it.extension == "kt" }) {
            val s = file.readText()
            for (m in call.findAll(s)) {
                var i = m.range.last + 1
                var depth = 1
                while (depth > 0) {
                    when (s[i]) {
                        '(' -> depth++
                        ')' -> depth--
                    }
                    i++
                }
                val args = s.substring(m.range.last + 1, i - 1)
                if ("shape = RoundedCornerShape(Radius.button)" !in args) bare += "${file.name}:${s.take(m.range.first).count { it == '\n' } + 1}"
            }
        }
        assertTrue("Buttons without the button radius: $bare", bare.isEmpty())
    }

    @Test
    fun theScanSeesButtons() {
        val calls = File("src/main/kotlin/com/kostavukicevic/plants/ui").walk().filter { it.extension == "kt" }
            .sumOf { Regex("""(?<![A-Za-z])(Button|OutlinedButton)\(""").findAll(it.readText()).count() }
        assertTrue("found $calls", calls >= 10)
    }

    @Test
    fun aTextActionLabelStartsOnTheTextColumn() {
        compose.setContent {
            OvergrownTheme {
                Column(Modifier.padding(start = Spacing.screen)) {
                    Text("Column text")
                    TextAction("Privacy policy", {})
                    TextAction("Why?", {})
                }
            }
        }
        val column = bounds("Column text").left
        same(column.value, bounds("Privacy policy").left.value)
        same(column.value, bounds("Why?").left.value)
    }

    /** At 2.0x a long label wraps; its start edge, which every line keeps, is still the column's. */
    @Test
    fun aWrappedTextActionStaysOnTheColumn() {
        compose.setContent {
            OvergrownTheme {
                Column(Modifier.width(160.dp).padding(start = Spacing.screen)) {
                    Text("Column text")
                    TextAction("Reminders not arriving at all today?", {})
                }
            }
        }
        val label = compose.onNodeWithText("Reminders not arriving at all today?", useUnmergedTree = true)
        same(bounds("Column text").left.value, label.getBoundsInRoot().left.value)
        assertTrue(label.getBoundsInRoot().bottom - label.getBoundsInRoot().top > 30.dp)
    }

    /** Bring-in's "Why?" is on its own row under the buttons; at 2.0x it still starts on the card's text column. */
    @Test
    fun theBringInWhyStartsOnTheCardColumnAtLargeText() {
        val caution = sample(AlertType.ROOT_FREEZE_CAUTION, 7)
        val nights = nightsOf(AlertType.ROOT_FREEZE_CAUTION, -3.0, -3.4, -4.1, -4.6, -5.2, -4.4, -3.6)
        val boris = BringIn(caution.plants.single(), BALCONY, caution, nights.minBy { it.value!! })
        compose.setContent {
            FontScaled(2f) {
                OvergrownTheme { Box(Modifier.width(400.dp)) { BringInCard(boris, TODAY, explain = false, onBroughtIn = {}, onDetails = {}) } }
            }
        }
        same(bounds("Bring Boris in from ${BALCONY.name}").left.value, compose.onNodeWithContentDescription("Why bring in Boris", useUnmergedTree = true).getBoundsInRoot().left.value)
    }

    @Test
    fun anEndTextActionEndsOnTheColumn() {
        compose.setContent {
            OvergrownTheme {
                Column(Modifier.fillMaxWidth().padding(horizontal = Spacing.screen)) {
                    Text("Column text", Modifier.fillMaxWidth())
                    TextAction("Edit", {}, Modifier.align(Alignment.End), flush = Flush.End)
                }
            }
        }
        same(bounds("Column text").right.value, bounds("Edit").right.value)
    }

    @Test
    fun theTopBarAndTheListRowLineUpWithThePageAndCardColumns() {
        compose.setContent {
            OvergrownTheme {
                val undo = UndoDelete(remember { SnackbarHostState() }, rememberCoroutineScope())
                val hall = ListItem("place:1", "Hall", null, null, {}, {})
                ListPage("Places", onBack = {}, addLabel = "Add place", onAdd = {}, empty = "", undo = undo, items = listOf(hall))
            }
        }
        // The card's own padding sits between the page column and the row's text.
        val card = Spacing.cardPadding.value
        same(bounds("Hall").left.value - card, bounds("Back").left.value)
        same(bounds("Delete").right.value + card, bounds("Add place").right.value)
    }

    private fun same(expected: Float, actual: Float) = assertEquals(expected, actual, 1f)
}
