// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.ui

import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import com.kostavukicevic.plants.Graph
import com.kostavukicevic.plants.R
import com.kostavukicevic.plants.data.ThemeChoice
import com.kostavukicevic.plants.ui.theme.Overgrown
import com.kostavukicevic.plants.ui.theme.OvergrownTheme
import com.kostavukicevic.plants.ui.theme.Type
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.LocalTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowToast

/** The Settings screen: import asks first, weighing only under developer options, theme, voice, reminder time and About. */
@RunWith(RobolectricTestRunner::class)
class SettingsTest {

    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(RegisterHostActivity()).around(compose)

    private lateinit var g: Graph

    @Before
    fun setUp() {
        g = useTestDatabase()
        compose.setContent { OvergrownTheme { SettingsScreen(onBack = {}, onRemindersHelp = {}) } }
    }

    private fun s(id: Int, vararg args: Any) = compose.activity.getString(id, *args)

    private fun waitFor(text: String) = compose.waitUntil(5_000) { compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty() }

    private fun gone(text: String) = compose.waitUntil(5_000) { compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isEmpty() }

    /**
     * Reads a stored value off the main thread while [compose] keeps the main looper running; fails after 5 s, so
     * a read that waits for a value doubles as a bounded wait for it. A runBlocking read on the main thread can
     * deadlock: the screen's own collector may hold DataStore's first read and need the main thread to finish it.
     */
    private fun <T> stored(read: suspend () -> T): T {
        val value = CoroutineScope(Dispatchers.IO).async { read() }
        try {
            compose.waitUntil(5_000) { value.isCompleted }
        } finally {
            value.cancel()
        }
        return runBlocking { value.await() }
    }

    private fun startedActivity(): Intent? = shadowOf(compose.activity).nextStartedActivity

    /** The two lines and the room above them: all a feedback message may carry. */
    private fun feedbackBody() = "\n\n\nApp version: ${g.versionName}\nAndroid version: ${Build.VERSION.RELEASE}"

    @Test
    fun sendFeedbackDraftsAnEmailWithOnlyTheVersions() {
        assertTrue(g.versionName.isNotBlank() && Build.VERSION.RELEASE.isNotBlank())
        compose.onNodeWithText("Send feedback").performScrollTo().performClick()
        compose.waitForIdle()
        val intent = startedActivity()!!
        assertEquals(Intent.ACTION_SENDTO, intent.action)
        assertNull("nothing but the URI", intent.extras)
        val uri = intent.dataString!!
        assertEquals("mailto:support.overgrown@kostavukicevic.com", uri.substringBefore('?'))
        val fields = uri.substringAfter('?').split('&').associate { it.substringBefore('=') to Uri.decode(it.substringAfter('=')) }
        assertEquals(mapOf("subject" to "Overgrown feedback", "body" to feedbackBody().replace("\n", "\r\n")), fields)
    }

    @Test
    fun theGitHubActionOpensAPrefilledIssue() {
        compose.onNodeWithText("Open a GitHub issue").performScrollTo().performClick()
        compose.waitForIdle()
        val intent = startedActivity()!!
        assertEquals(Intent.ACTION_VIEW, intent.action)
        val uri = intent.data!!
        assertEquals("https://github.com/stcksmsh/overgrown/issues/new", uri.toString().substringBefore('?'))
        assertEquals(setOf("title", "body"), uri.queryParameterNames)
        assertEquals("Overgrown feedback", uri.getQueryParameter("title"))
        assertEquals(feedbackBody(), uri.getQueryParameter("body"))
    }

    @Test
    fun withoutAMailAppAToastSaysSoAndTheAddressStaysOnThePage() {
        shadowOf(compose.activity.application).checkActivities(true)
        compose.onNodeWithText("Send feedback").performScrollTo().performClick()
        compose.waitForIdle()
        assertNull(startedActivity())
        assertEquals(s(R.string.link_no_app), ShadowToast.getTextOfLatestToast())
        compose.onNodeWithText("support.overgrown@\u200Akostavukicevic.com", substring = true).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun importAsksFirstAndCancelOpensNoPicker() {
        compose.onNodeWithText(s(R.string.import_json)).performScrollTo().performClick()
        waitFor(s(R.string.import_confirm_title))
        assertNull("the picker opened before the confirmation", startedActivity())
        compose.onNodeWithText(s(R.string.cancel)).performClick()
        gone(s(R.string.import_confirm_title))
        compose.waitForIdle()
        assertNull(startedActivity())
    }

    @Test
    fun confirmingImportOpensThePicker() {
        compose.onNodeWithText(s(R.string.import_json)).performScrollTo().performClick()
        waitFor(s(R.string.import_confirm_title))
        compose.onNodeWithText(s(R.string.import_confirm)).performClick()
        compose.waitForIdle()
        assertEquals(Intent.ACTION_OPEN_DOCUMENT, startedActivity()?.action)
    }

    @Test
    fun weighingIsOnlyUnderDeveloperOptions() {
        val weighing = isToggleable() and hasContentDescription(s(R.string.settings_weighing))
        assertFalse(stored { g.settings.developerMode.first() })
        compose.onNodeWithText(s(R.string.developer_mode)).performScrollTo()
        compose.waitForIdle()
        compose.onNode(weighing).assertDoesNotExist()
        compose.onNodeWithText(s(R.string.settings_weighing_hint)).assertDoesNotExist()

        compose.onNode(isToggleable() and hasContentDescription(s(R.string.developer_mode))).performScrollTo().performClick()
        stored { g.settings.developerMode.first { it } }
        compose.waitUntil(5_000) { compose.onAllNodes(weighing).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText(s(R.string.settings_weighing_hint)).assertExists()
        // Settings outlive a test in this process, so the switch flips whatever it was left at.
        val was = stored { g.settings.weighing.first() }
        compose.onNode(weighing).performScrollTo().performClick()
        stored { g.settings.weighing.first { it != was } }

        compose.onNode(isToggleable() and hasContentDescription(s(R.string.developer_mode))).performScrollTo().performClick()
        stored { g.settings.developerMode.first { !it } }
        compose.waitUntil(5_000) { compose.onAllNodes(weighing).fetchSemanticsNodes().isEmpty() }
    }

    @Test
    fun aThemeTapIsStored() {
        compose.onNodeWithText(s(R.string.settings_theme_dark)).performScrollTo().performClick()
        stored { g.settings.theme.first { it == ThemeChoice.DARK } }
    }

    @Test
    fun aCancelledTimePickerChangesNothing() {
        val change = s(R.string.settings_reminder_time_change, "08:00")
        compose.waitUntil(5_000) { compose.onAllNodes(hasContentDescription(change)).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithContentDescription(change).performClick()
        waitFor(s(R.string.settings_time_set))
        compose.onNodeWithText(s(R.string.cancel)).performClick()
        gone(s(R.string.settings_time_set))
        assertEquals(LocalTime(8, 0), stored { g.settings.reminderTime.first() })
    }

    @Test
    fun theVoiceIsBorisUntilPlainIsChosenAndThePlainChoiceIsStored() {
        assertTrue(stored { g.settings.borisVoice.first() })
        compose.onNodeWithText(s(R.string.settings_voice)).performScrollTo().assertExists()
        compose.waitUntil(5_000) { compose.onAllNodes(hasText(s(R.string.settings_voice_mascot)) and isSelected()).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText(s(R.string.settings_voice_plain)).performScrollTo().performClick()
        stored { g.settings.borisVoice.first { !it } }
        compose.waitUntil(5_000) { compose.onAllNodes(hasText(s(R.string.settings_voice_plain)) and isSelected()).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test
    fun aboutIsBuiltForBoris() {
        compose.onNodeWithText("Built for Boris, a false cypress on a balcony in Belgrade.").performScrollTo().assertExists()
    }

    /** Android's backup copies the data off the phone, so "stays on this phone" alone would be untrue. */
    @Test
    fun aboutNamesAndroidsBackup() {
        compose.onNodeWithText("if Android's backup is on", substring = true, ignoreCase = true).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("without the photos, to your own Google account", substring = true).assertExists()
    }

    /** The general care notice: general information, check your own plant, no guarantee. */
    @Test
    fun aboutShowsTheCareNotice() {
        compose.onNodeWithText(s(R.string.about_care_notice)).performScrollTo().assertExists()
        compose.onNodeWithText("Check your own plant: there is no guarantee that this advice suits it.").performScrollTo().assertExists()
    }
}

/** A wrapped [TextAction] label at 2.0x text: every pixel of it is drawn, on each edge of its column. */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w400dp-h800dp-xhdpi")
class TextActionWrapTest(private val dark: Boolean) {

    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(RegisterHostActivity()).around(DeviceFontScale(2.0f)).around(compose)

    @Test
    fun aWrappedLabelIsDrawnWhole() {
        // The second label is one word longer than the line.
        val labels = listOf("https://open-meteo.com/en/licence", "Donaudampfschifffahrt", "Water me now and then")
        val cases = Flush.entries.flatMap { flush -> labels.map { flush to it } }
        var case by mutableStateOf(cases.first())
        compose.setContent {
            FontScaled(2.0f) {
                OvergrownTheme(dark = dark) {
                    val (flush, label) = case
                    val ink = Overgrown.colors.ink
                    Column(Modifier.background(Overgrown.colors.ground).width(200.dp)) {
                        TextAction(label, {}, flush = flush, color = ink, labelModifier = Modifier.testTag("label"))
                        // The same label with no button around it to cut it.
                        Text(
                            label,
                            Modifier.padding(start = if (flush == Flush.Start) 0.dp else 12.dp, end = if (flush == Flush.End) 0.dp else 12.dp).testTag("plain"),
                            style = Type.label,
                            color = ink,
                            textAlign = when (flush) {
                                Flush.Start -> TextAlign.Start
                                Flush.End -> TextAlign.End
                                Flush.None -> TextAlign.Center
                            },
                            textDecoration = TextDecoration.Underline,
                        )
                    }
                }
            }
        }
        val cut = cases.filter {
            case = it
            compose.waitForIdle()
            val label = compose.onNodeWithTag("label", useUnmergedTree = true).captureToImage().asAndroidBitmap()
            val plain = compose.onNodeWithTag("plain").captureToImage().asAndroidBitmap()
            val oneLine = with(compose.density) { 48.dp.roundToPx() }
            assertTrue("$it does not wrap", plain.height > oneLine)
            assertEquals("$it", plain.width to plain.height, label.width to label.height)
            !label.sameAs(plain)
        }
        assertEquals("cut", emptyList<Pair<Flush, String>>(), cut)
    }

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "dark={0}")
        fun params() = listOf(false, true)
    }
}
