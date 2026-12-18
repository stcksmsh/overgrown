// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.ui

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.kostavukicevic.plants.LocalBoris
import com.kostavukicevic.plants.data.PlantStatus
import com.kostavukicevic.plants.engine.Action
import com.kostavukicevic.plants.engine.PromptReason
import com.kostavukicevic.plants.ui.theme.Overgrown
import com.kostavukicevic.plants.ui.theme.OvergrownTheme
import kotlinx.datetime.LocalDate
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.util.TimeZone

/**
 * Each [BorisSizeLook] on the real home page, light, at 1.0x and 2.0x: the compact header in away mode (banner shown,
 * nothing asked) and the big block with one water ask. The PNGs are for the owner to pick a look by eye, so they go to
 * the untracked scratch folder, not the goldens; the test also checks that the Boris mark takes the look's size.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w400dp-h800dp-xhdpi")
class BorisSizeCaptureTest {

    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(RegisterHostActivity()).around(compose)

    private var zone: TimeZone? = null

    // The forecast time is shown in the device's zone; pin it as HomeScreenshotTest does.
    @Before
    fun pinZone() {
        zone = TimeZone.getDefault()
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
    }

    @After
    fun restoreZone() = TimeZone.setDefault(zone)

    private val resting = listOf(
        fixture("Fern", next = LocalDate(2026, 11, 28), archetype = "indoor-moisture-loving", depletion = 0.45),
        fixture("Moth orchid", next = LocalDate(2026, 12, 6), archetype = "indoor-epiphytic-orchid", depletion = 0.2),
        fixture("Aloe", next = LocalDate(2026, 12, 6), archetype = "indoor-succulent", depletion = 0.55),
    )
    private val pothos = fixture("Pothos", Action.WaterNow(680, PromptReason.DRY_BY_MODEL), depletion = 0.8)

    private fun capture(name: String, look: BorisSizeLook, list: List<PlantStatus>, away: Boolean, fontScale: Float, mark: Dp) {
        compose.setContent {
            FontScaled(fontScale) {
                CompositionLocalProvider(LocalBoris provides true) {
                    OvergrownTheme(dark = false) {
                        Surface(color = Overgrown.colors.ground) {
                            Box(Modifier.width(400.dp)) {
                                HomePage(onAdd = {}, onPlaces = {}, onSettings = {}) {
                                    HomeContent(
                                        list,
                                        TODAY,
                                        emptyList(),
                                        onPlant = {},
                                        onAdd = {},
                                        onWatered = { _, _ -> },
                                        onAnswer = { _, _ -> },
                                        notices = { if (away) AwayBanner(LocalDate(2026, 11, 30), TODAY, onBack = {}) },
                                        look = look,
                                    ) { FixedWeather() }
                                }
                            }
                        }
                    }
                }
            }
        }
        compose.waitForIdle()
        val bounds = compose.onNodeWithTag(BORIS_MARK_TAG, useUnmergedTree = true).getUnclippedBoundsInRoot()
        assertEquals(mark.value, (bounds.right - bounds.left).value, 0.5f)
        val dir = File("../.claude/tmp/boris-size").apply { mkdirs() }
        File(dir, "boris_size_${name}_${look.name.lowercase()}_${mark.value.toInt()}dp_light_${fontScale}x.png").outputStream().use {
            compose.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }

    private fun compact(look: BorisSizeLook, fontScale: Float) =
        capture("compact_away", look, resting, away = true, fontScale = fontScale, mark = look.compact)

    private fun big(look: BorisSizeLook, fontScale: Float) =
        capture("big_water", look, resting + pothos, away = false, fontScale = fontScale, mark = look.big)

    @Test
    fun todayIsTheShippedSizes() {
        assertEquals(BorisSizeLook.Today, BORIS_SIZE_LOOK)
        assertEquals(HEADER_MARK, BorisSizeLook.Today.compact)
        assertEquals(BIG_BORIS_MARK, BorisSizeLook.Today.big)
    }

    @Test fun compactToday1x() = compact(BorisSizeLook.Today, 1.0f)

    @Test fun compactToday2x() = compact(BorisSizeLook.Today, 2.0f)

    @Test fun compactMedium1x() = compact(BorisSizeLook.Medium, 1.0f)

    @Test fun compactMedium2x() = compact(BorisSizeLook.Medium, 2.0f)

    @Test fun compactLarge1x() = compact(BorisSizeLook.Large, 1.0f)

    @Test fun compactLarge2x() = compact(BorisSizeLook.Large, 2.0f)

    @Test fun bigToday1x() = big(BorisSizeLook.Today, 1.0f)

    @Test fun bigToday2x() = big(BorisSizeLook.Today, 2.0f)

    @Test fun bigMedium1x() = big(BorisSizeLook.Medium, 1.0f)

    @Test fun bigMedium2x() = big(BorisSizeLook.Medium, 2.0f)

    @Test fun bigLarge1x() = big(BorisSizeLook.Large, 1.0f)

    @Test fun bigLarge2x() = big(BorisSizeLook.Large, 2.0f)
}
