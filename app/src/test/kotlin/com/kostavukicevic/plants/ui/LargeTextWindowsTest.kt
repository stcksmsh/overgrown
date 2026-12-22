// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.ui

import android.app.Application
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.compose.setContent
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.core.app.ActivityOptionsCompat
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.dropbox.differ.SimpleImageComparator
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.captureScreenRoboImage
import com.kostavukicevic.plants.R
import com.kostavukicevic.plants.Texts
import com.kostavukicevic.plants.data.EventEntity
import com.kostavukicevic.plants.data.PlantEntity
import com.kostavukicevic.plants.engine.Moisture
import com.kostavukicevic.plants.engine.PromptReason
import com.kostavukicevic.plants.engine.WaterStrategy
import com.kostavukicevic.plants.ui.theme.Overgrown
import com.kostavukicevic.plants.ui.theme.OvergrownTheme
import com.kostavukicevic.plants.ui.theme.Spacing
import java.io.File
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.Description
import org.junit.runner.RunWith
import org.junit.runners.model.Statement
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** [DeviceFontScale] reaches the text of a dialog, which [FontScaled] alone does not, and ends with its test. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DeviceFontScaleTest {

    private val compose = createEmptyComposeRule()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(RegisterHostActivity()).around(compose)

    /** The height of one line of text in a dialog, shown as the screenshot tests show it at [scale]. */
    private fun dialogLineHeight(scale: Float): Int {
        var height = 0
        val measure = object : Statement() {
            override fun evaluate() {
                ActivityScenario.launch(ComponentActivity::class.java).use { scenario ->
                    scenario.onActivity { it.setContent { FontScaled(scale) { AlertDialog({}, confirmButton = {}, text = { Text("Line") }) } } }
                    height = compose.onNodeWithText("Line").fetchSemanticsNode().size.height
                }
            }
        }
        DeviceFontScale(scale).apply(measure, Description.EMPTY).evaluate()
        return height
    }

    @Test
    fun aDialogsTextGrowsWithTheScaleAndTheNextTestStartsAtOne() {
        val normal = dialogLineHeight(1.0f)
        val large = dialogLineHeight(2.0f)
        assertTrue("$large px at 2.0x, $normal px at 1.0x", large > normal * 1.5f)
        assertEquals(1.0f, RuntimeEnvironment.getFontScale())
    }
}

/**
 * Golden images of each window the app opens over a screen (dialogs and bottom sheets) at 2.0x, light, on a small
 * phone, and a check on each that all its text and buttons can be reached. The menu is in [ListsScreenshotTest] and the
 * sheet with every return day in [AwayScreenshotTest]. The date picker is Material's own, so only its buttons are checked.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w360dp-h640dp-xhdpi", fontScale = 2.0f)
class LargeTextWindowsTest {

    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(RegisterHostActivity()).around(compose)

    private val exact = RoborazziOptions(
        compareOptions = RoborazziOptions.CompareOptions(changeThreshold = 0f, imageComparator = SimpleImageComparator(maxDistance = 0f)),
    )

    private fun s(id: Int, vararg args: Any) = compose.activity.getString(id, *args)

    private fun waitFor(matcher: SemanticsMatcher) =
        compose.waitUntil(15_000) { compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }

    private fun tap(matcher: SemanticsMatcher) {
        waitFor(matcher)
        compose.onNode(matcher).performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
    }

    private fun show(content: @Composable () -> Unit) = compose.setContent { OvergrownTheme { content() } }

    private fun SemanticsNode.shownInFull() = boundsInWindow.let { it.width >= size.width - 1 && it.height >= size.height - 1 }

    /**
     * Every text and everything to tap in the open window can be brought onto the screen in full, and no text is cut,
     * ellipsized, broken mid-word or on top of other text. Not [assertNoClippedText]: that needs a window where nothing scrolls.
     */
    private fun assertAllReachable(name: String) {
        compose.waitForIdle()
        val isText = SemanticsMatcher.keyIsDefined(SemanticsProperties.Text)
        // Unmerged: a merged button hides the faults of all its texts but one.
        val all = compose.onAllNodes((hasClickAction() or isText) and hasAnyAncestor(isDialog()), useUnmergedTree = true)
        fun overlaps() = overlapFaults(all.fetchSemanticsNodes().filter { SemanticsProperties.Text in it.config })
        val scrolled = compose.onAllNodes(hasAnyAncestor(isDialog()) and hasAnyAncestor(hasScrollAction()), useUnmergedTree = true)
            .fetchSemanticsNodes().map { it.id }
        val nodes = all.fetchSemanticsNodes()
        assertTrue("$name: no window is open", nodes.isNotEmpty())
        val faults = overlaps().toMutableList()
        for (i in nodes.indices) {
            if (nodes[i].id in scrolled) all[i].performScrollTo()
            val n = all[i].fetchSemanticsNode()
            if (n.size.width == 0 || n.size.height == 0 || !n.shownInFull()) faults += "\"${n.label()}\" shows ${n.boundsInWindow} of ${n.size}"
            faults += n.textFaults()
        }
        faults += overlaps()
        assertTrue("$name: ${faults.joinToString("; ")}", faults.isEmpty())
    }

    @OptIn(ExperimentalRoborazziApi::class)
    private fun captureThenReach(name: String) {
        compose.waitForIdle()
        captureScreenRoboImage("src/test/snapshots/window_${name}_light_2.0x.png", roborazziOptions = exact)
        assertAllReachable(name)
    }

    private fun checkInLine() = s(R.string.plant_history_check_in, "24 Nov", s(R.string.answer_dry_past_3cm_not_light))

    /** The plant screen of a plant with the longest name kept whole (PRECEPTS I3), its photos picked from a file. */
    private fun plantScreen(photo: Boolean = false, askWatered: Boolean = false, checkIn: Boolean = false) {
        val g = fixedClockGraph().first
        val id = runBlocking {
            g.garden.savePlant(PlantEntity(name = NAME, placeId = place(g, "Hall"), canopyWidthCm = 20.0, potVolumeL = 2.0, acquiredOn = "2026-11-01"))
                .also { if (photo) g.garden.addPhoto(it, testPhoto()) }
                .also { if (checkIn) g.garden.checkIn(it, "DRY") }
        }
        val gallery = object : ActivityResultRegistryOwner {
            override val activityResultRegistry = object : ActivityResultRegistry() {
                override fun <I, O> onLaunch(requestCode: Int, contract: ActivityResultContract<I, O>, input: I, options: ActivityOptionsCompat?) {
                    dispatchResult(requestCode, Uri.fromFile(File(compose.activity.cacheDir, "picked.png").apply { writeBytes(testPhoto()) }))
                }
            }
        }
        show {
            CompositionLocalProvider(LocalActivityResultRegistryOwner provides gallery) {
                PlantScreen(id, onBack = {}, onEdit = {}, careDb = g.careDb, askWatered = askWatered)
            }
        }
        // The strip comes from its own query; until it lands, the page under a window moves.
        waitFor(hasContentDescription(s(R.string.plant_next_days), substring = true))
        waitFor(if (checkIn) hasContentDescription(s(R.string.entry_menu_named, checkInLine())) else hasText(s(R.string.plant_history_empty)))
    }

    @Test
    fun ranOut() {
        plantScreen(askWatered = true)
        waitFor(hasText(s(R.string.plant_watered_question)))
        captureThenReach("ran_out")
    }

    @Test
    fun deletePlant() {
        plantScreen()
        tap(hasText(s(R.string.delete)) and hasClickAction())
        waitFor(hasText(s(R.string.plant_delete_question, NAME)))
        captureThenReach("delete_plant")
    }

    @Test
    fun photoSource() {
        plantScreen()
        tap(hasText(s(R.string.photo_add)))
        waitFor(hasText(s(R.string.photo_add_title)))
        captureThenReach("photo_source")
    }

    @Test
    fun usePicture() {
        plantScreen()
        tap(hasText(s(R.string.photo_add)))
        waitFor(hasText(s(R.string.photo_gallery)))
        compose.onNodeWithText(s(R.string.photo_gallery)).performClick()
        waitFor(hasText(s(R.string.photo_use_question, NAME)))
        waitFor(hasContentDescription(s(R.string.photo_description, ""), substring = true))
        captureThenReach("use_picture")
    }

    @Test
    fun deletePhoto() {
        plantScreen(photo = true)
        tap(hasText(compose.activity.resources.getQuantityString(R.plurals.photos_count, 1, 1)))
        waitFor(hasTestTag(VIEWER_IMAGE_TAG))
        compose.onNodeWithText(s(R.string.photo_delete)).performClick()
        waitFor(hasText(s(R.string.photo_delete_question)))
        captureThenReach("delete_photo")
    }

    /** The tallest the edit dialog gets: a quick "Dry" beside the four answers, and an error. */
    @Test
    fun editEntry() {
        show {
            EditEntryDialog(
                EventEntity(plantId = 1, date = "2026-11-23", type = "CHECK_IN", moisture = "DRY_OR_BONE_DRY"),
                error = s(R.string.plant_entry_before_acquired, Texts.date(compose.activity, LocalDate(2026, 11, 23))),
                onDismiss = {}, onSave = {}, strategy = WaterStrategy.DRY_TOP_PART,
            )
        }
        captureThenReach("edit_entry")
        for (m in Moisture.entries) {
            compose.onNodeWithText(answerLabel(compose.activity, m, WaterStrategy.DRY_TOP_PART)).performScrollTo().assertIsDisplayed()
        }
    }

    /** Refused twice for the same reason, the error text does not change, yet it has to be brought back into view. */
    @Test
    fun theEditErrorIsInViewAfterEachRefusedSave() {
        plantScreen(checkIn = true)
        compose.openEntryMenu(checkInLine())
        compose.onNodeWithContentDescription(s(R.string.edit_named, checkInLine())).performClick()
        waitFor(hasText(s(R.string.plant_edit_entry)))
        val error = hasText(s(R.string.plant_entry_future))
        fun errorInView() = compose.onAllNodes(error).fetchSemanticsNodes().singleOrNull()?.shownInFull() == true

        repeat(3) { tap(hasText(s(R.string.plant_day_after))) }
        compose.onNodeWithText(s(R.string.save)).performClick()
        compose.waitUntil("the first refusal is in view", 15_000) { errorInView() }

        tap(hasText(s(R.string.plant_day_before)))
        compose.waitForIdle()
        assertFalse("the error is still in view, so this test shows nothing", errorInView())
        compose.onNodeWithText(s(R.string.save)).performClick()
        compose.waitUntil("the second refusal is in view", 15_000) { errorInView() }
    }

    @Test
    fun notificationQuestion() {
        useTestDatabase()
        Onboarding.plantAdded(ApplicationProvider.getApplicationContext<Application>())
        show { NotificationQuestion() }
        waitFor(hasText(s(R.string.notifications_reason)))
        captureThenReach("notifications")
    }

    private fun settings() {
        useTestDatabase()
        show { SettingsScreen(onBack = {}, onRemindersHelp = {}) }
        // The reminder time comes from DataStore a frame after the rest.
        waitFor(hasText("08:00"))
    }

    @Test
    fun importConfirmation() {
        settings()
        tap(hasText(s(R.string.import_json)))
        waitFor(hasText(s(R.string.import_confirm_title)))
        captureThenReach("import")
    }

    @Test
    fun reminderTime() {
        settings()
        tap(hasText("08:00"))
        waitFor(hasText(s(R.string.settings_time_set)))
        captureThenReach("reminder_time")
    }

    @Test
    fun fontLicence() {
        settings()
        tap(hasText(s(R.string.about_font_licence)))
        waitFor(hasText(s(R.string.close)))
        captureThenReach("font_licence")
    }

    @Test
    fun week() {
        val week = fullToday()
        show { BorisHeader(week, emptyList(), TODAY, onPlant = {}) }
        compose.onNode(hasClickAction()).performClick()
        waitFor(hasText(s(R.string.week_title)))
        captureThenReach("week")
    }

    @Test
    fun why() {
        show { Box(Modifier.padding(Spacing.screen)) { WhyButton("Why", Overgrown.colors.ink) { SoilWhy(PromptReason.WINTER_FLOOR) } } }
        compose.onNodeWithContentDescription("Why").performClick()
        waitFor(hasText(s(R.string.help_why)))
        captureThenReach("why")
    }

    @Test
    fun theDatePickersButtonsCanBeReached() {
        place(useTestDatabase(), "Hall")
        show { AddPlantWizard(null, onDone = {}, careDb = WizardTest.FIXTURE_DB) }
        compose.onNode(hasSetTextAction() and hasText(s(R.string.wizard_name))).performScrollTo().performTextInput("Test")
        tap(hasText("Test cactus"))
        next(R.string.wizard_next_where)
        tap(hasText(s(R.string.place_indoor)))
        tap(hasText("Hall"))
        next(R.string.wizard_next_pot)
        tap(hasContentDescription(s(R.string.wizard_acquired_button, "X").substringBefore(" X"), substring = true))
        waitFor(hasText(s(R.string.wizard_ok)))
        assertAllReachable("date picker")
        // The longest month name leaves the least room for the arrow beside it.
        var left = 12
        while (compose.onAllNodes(hasText("Sep", substring = true) and hasClickAction()).fetchSemanticsNodes().isEmpty()) {
            assertTrue("no September in a year", left-- > 0)
            compose.onNodeWithContentDescription("Change to previous month").performClick()
            compose.waitForIdle()
        }
        compose.assertTouchTargets("Date picker in September")
    }

    private fun next(id: Int) {
        waitFor(hasText(s(id)) and isEnabled())
        compose.onNodeWithText(s(id)).performClick()
    }

    private companion object {
        const val NAME = "Philodendron"
    }
}
