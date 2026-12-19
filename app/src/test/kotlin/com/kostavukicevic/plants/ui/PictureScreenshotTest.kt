// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.ui

import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.core.app.ActivityOptionsCompat
import com.dropbox.differ.SimpleImageComparator
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.captureRoboImage
import com.github.takahirom.roborazzi.captureScreenRoboImage
import com.kostavukicevic.plants.Graph
import com.kostavukicevic.plants.R
import com.kostavukicevic.plants.data.PlaceEntity
import com.kostavukicevic.plants.data.PlantEntity
import com.kostavukicevic.plants.data.alertEvents
import com.kostavukicevic.plants.engine.Action
import com.kostavukicevic.plants.engine.PromptReason
import com.kostavukicevic.plants.ui.theme.Overgrown
import com.kostavukicevic.plants.ui.theme.OvergrownTheme
import com.kostavukicevic.plants.ui.theme.Spacing
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.LocalDate
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.util.TimeZone

/**
 * Golden images of a plant's own photo in place of its glyph, light and dark: Today with a plant showing its picture
 * next to one showing its glyph, two such tiles, the plant screen header, and the question asked after a photo is
 * added.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w400dp-h900dp-xhdpi")
class PictureScreenshotTest(private val dark: Boolean) {

    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(RegisterHostActivity()).around(compose)

    private val suffix = if (dark) "dark" else "light"

    private val exact = RoborazziOptions(
        compareOptions = RoborazziOptions.CompareOptions(changeThreshold = 0f, imageComparator = SimpleImageComparator(maxDistance = 0f)),
    )

    private var zone: TimeZone? = null

    // Today shows the forecast time in the device's zone; pin it so the captures match on every machine.
    @Before
    fun pinZone() {
        zone = TimeZone.getDefault()
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
    }

    @After
    fun restoreZone() = TimeZone.setDefault(zone)

    private val g: Graph by lazy { fixedClockGraph().first }

    private fun s(id: Int, vararg args: Any) = compose.activity.getString(id, *args)

    /** A plant in a new indoor place, with a stored photo as its picture when [picture] is set. */
    private fun plant(name: String, archetype: String, picture: Boolean): PlantEntity = runBlocking {
        val place = g.garden.savePlace(PlaceEntity(name = "Living room", outdoor = false, latitude = 44.8, longitude = 20.5))
        val id = g.garden.savePlant(PlantEntity(name = name, placeId = place, archetypeId = archetype, canopyWidthCm = 27.0, potVolumeL = 2.0, acquiredOn = "2026-11-01"))
        if (picture) g.garden.setPicture(id, g.garden.addPhoto(id, testPhoto()))
        g.garden.plant(id)!!
    }

    private fun show(content: @Composable () -> Unit) = compose.setContent {
        OvergrownTheme(dark = dark) {
            Box(Modifier.fillMaxWidth().background(Overgrown.colors.ground).padding(Spacing.screen)) { content() }
        }
    }

    private fun waitFor(matcher: SemanticsMatcher) =
        compose.waitUntil(15_000) { compose.onAllNodes(matcher, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }

    private fun capture(name: String) {
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("src/test/snapshots/picture_${name}_$suffix.png", roborazziOptions = exact)
    }

    @Test
    fun today() {
        val pothos = plant("Pothos", "indoor-tropical-foliage", picture = true)
        val fern = plant("Fern", "indoor-moisture-loving", picture = false)
        val list = listOf(
            fixture("Pothos", Action.WaterNow(680, PromptReason.DRY_BY_MODEL), depletion = 0.8, plant = pothos),
            fixture("Fern", next = LocalDate(2026, 11, 28), depletion = 0.45, plant = fern),
        )
        show {
            HomeContent(
                list,
                TODAY,
                alertEvents(list, TODAY),
                onPlant = {}, onAdd = {}, onWatered = { _, _ -> }, onAnswer = { _, _ -> },
            ) { FixedWeather() }
        }
        waitFor(hasContentDescription(s(R.string.photo_of_plant, "Pothos")))
        capture("today")
    }

    @Test
    fun tiles() {
        val fern = plant("Fern", "indoor-moisture-loving", picture = true)
        val aloe = plant("Aloe", "indoor-succulent", picture = false)
        show {
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(Spacing.cardGap)) {
                RestingTile(fixture("Fern", next = LocalDate(2026, 11, 26), depletion = 0.3, plant = fern), TODAY, Modifier.weight(1f).fillMaxHeight()) {}
                RestingTile(fixture("Aloe", next = LocalDate(2026, 12, 6), depletion = 0.55, plant = aloe), TODAY, Modifier.weight(1f).fillMaxHeight()) {}
            }
        }
        waitFor(hasContentDescription(s(R.string.photo_of_plant, "Fern")))
        capture("tiles")
    }

    @Test
    fun header() {
        val fern = plant("Fern", "indoor-moisture-loving", picture = true)
        show { Column { NameBlock(fern, "Boston fern · Living room", waterLeft = 0.55f, onBack = {}, onEdit = {}) } }
        waitFor(hasContentDescription(s(R.string.photo_of_plant, "Fern")))
        capture("header")
    }

    /** The question after adding a photo from the gallery, over the plant screen. */
    @OptIn(ExperimentalRoborazziApi::class)
    @Test
    fun prompt() {
        val fern = plant("Fern", "indoor-moisture-loving", picture = false)
        val gallery = object : ActivityResultRegistryOwner {
            override val activityResultRegistry = object : ActivityResultRegistry() {
                override fun <I, O> onLaunch(requestCode: Int, contract: ActivityResultContract<I, O>, input: I, options: ActivityOptionsCompat?) {
                    val file = File(compose.activity.cacheDir, "picked.png").apply { writeBytes(testPhoto()) }
                    dispatchResult(requestCode, Uri.fromFile(file))
                }
            }
        }
        compose.setContent {
            CompositionLocalProvider(LocalActivityResultRegistryOwner provides gallery) {
                OvergrownTheme(dark = dark) { PlantScreen(fern.id, onBack = {}, onEdit = {}) }
            }
        }
        // The strip comes from its own query; until it lands, the page moves.
        waitFor(hasContentDescription(s(R.string.plant_next_days), substring = true))
        compose.onNodeWithText(s(R.string.photo_add)).performScrollTo().performClick()
        waitFor(hasText(s(R.string.photo_gallery)))
        compose.onNodeWithText(s(R.string.photo_gallery)).performClick()
        waitFor(hasText(s(R.string.photo_use_question, "Fern")))
        // The Photos card decodes the new photo off the main thread; until it lands, the page behind the dialog changes.
        waitFor(hasContentDescription(s(R.string.photo_description, ""), substring = true))
        compose.waitForIdle()
        captureScreenRoboImage("src/test/snapshots/picture_prompt_$suffix.png", roborazziOptions = exact)
    }

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "dark={0}")
        fun params() = listOf(arrayOf<Any>(false), arrayOf<Any>(true))
    }
}
