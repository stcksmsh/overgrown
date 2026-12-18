// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.ui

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
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.dp
import com.dropbox.differ.SimpleImageComparator
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.captureRoboImage
import com.kostavukicevic.plants.LocalBoris
import com.kostavukicevic.plants.data.CareSource
import com.kostavukicevic.plants.data.PlaceEntity
import com.kostavukicevic.plants.data.PlantStatus
import com.kostavukicevic.plants.data.alertEvents
import com.kostavukicevic.plants.engine.Action
import com.kostavukicevic.plants.engine.CareProfile
import com.kostavukicevic.plants.engine.PromptReason
import com.kostavukicevic.plants.engine.WaterStrategy
import com.kostavukicevic.plants.ui.theme.Overgrown
import com.kostavukicevic.plants.ui.theme.OvergrownTheme
import com.kostavukicevic.plants.ui.theme.Spacing
import kotlinx.datetime.LocalDate
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.util.TimeZone

/** Golden images of Today's cards, tiles and whole screen, light and dark, at 1.0x, 1.3x and 2.0x font scale, in both voices. */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w400dp-h4000dp-xhdpi")
class TodayScreenshotTest(private val dark: Boolean, private val fontScale: Float) {

    private val suffix = "${if (dark) "dark" else "light"}_${fontScale}x"

    // Any changed pixel fails, as in ThemeScreenshotTest. Built per instance, inside the Robolectric sandbox.
    private val exact = RoborazziOptions(
        compareOptions = RoborazziOptions.CompareOptions(changeThreshold = 0f, imageComparator = SimpleImageComparator(maxDistance = 0f)),
    )

    private var zone: TimeZone? = null

    // The forecast time is shown in the device's zone; pin it so the captures match on every machine.
    @Before
    fun pinZone() {
        zone = TimeZone.getDefault()
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
    }

    @After
    fun restoreZone() = TimeZone.setDefault(zone)

    // A column asked for more than the screen is tall hands its last children no room: they stack on top of the card
    // above, so the capture must end short of the screen's height or it shows an overlap, not the layout.
    private fun capture(name: String, content: @Composable () -> Unit) {
        var height = 0
        captureRoboImage("src/test/snapshots/today_${name}_$suffix.png", roborazziOptions = exact) {
            FontScaled(fontScale) {
                OvergrownTheme(dark = dark) {
                    Box(Modifier.width(SCREEN_WIDTH).onSizeChanged { height = it.height }.background(Overgrown.colors.ground).padding(Spacing.screen)) { content() }
                }
            }
        }
        val screen = RuntimeEnvironment.getApplication().resources.displayMetrics.heightPixels
        assertTrue("$name is $height px tall, cut off by the $screen px screen", height < screen)
    }

    @Composable
    private fun TwoTiles(left: String, right: String) {
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(Spacing.cardGap)) {
            RestingTile(fixture(left, next = LocalDate(2026, 11, 26), depletion = 0.3), TODAY, Modifier.weight(1f).fillMaxHeight()) {}
            RestingTile(fixture(right, next = LocalDate(2026, 12, 6), depletion = 0.55, archetype = "indoor-succulent"), TODAY, Modifier.weight(1f).fillMaxHeight()) {}
        }
    }

    @Test
    fun waterCard() = capture("water_card") {
        ActionCard(fixture("Pothos", Action.WaterNow(680, PromptReason.DRY_BY_MODEL), depletion = 0.8), onOpen = {}, onWatered = {}, onAnswer = {})
    }

    @Test
    fun soilCard() = capture("soil_card") {
        ActionCard(fixture("Snake plant", Action.CheckSoil(PromptReason.UNCERTAIN), depletion = 0.6, archetype = "indoor-succulent"), onOpen = {}, onWatered = {}, onAnswer = {})
    }

    // The soil card in the words of each strategy the three new indoor plants have.
    private fun strategyCard(name: String, strategy: WaterStrategy) = fixture(name, Action.CheckSoil(PromptReason.UNCERTAIN), depletion = 0.6).let {
        it.copy(careSource = CareSource.ARCHETYPE, engine = it.engine.copy(profile = CareProfile(strategy)))
    }

    @Test
    fun soilCardDryOutFully() = capture("soil_card_dry_out_fully") {
        ActionCard(strategyCard("Snake plant", WaterStrategy.DRY_OUT_FULLY), onOpen = {}, onWatered = {}, onAnswer = {})
    }

    @Test
    fun soilCardDryTopPart() = capture("soil_card_dry_top_part") {
        ActionCard(strategyCard("Money tree", WaterStrategy.DRY_TOP_PART), onOpen = {}, onWatered = {}, onAnswer = {})
    }

    @Test
    fun soilCardEvenlyMoist() = capture("soil_card_evenly_moist") {
        ActionCard(strategyCard("Asparagus fern", WaterStrategy.EVENLY_MOIST), onOpen = {}, onWatered = {}, onAnswer = {})
    }

    // An outdoor plant brought inside: where it is, and "Taken out" on its card and on its tile.
    private fun inside(s: PlantStatus) = s.copy(inside = PlaceEntity(id = 9, name = "Living room", outdoor = false, latitude = 44.8, longitude = 20.5))

    @Test
    fun insideCard() = capture("inside_card") {
        ActionCard(inside(fixture("Boris", Action.CheckSoil(PromptReason.UNCERTAIN), depletion = 0.6, archetype = "hardy-potted-conifer")), onOpen = {}, onWatered = {}, onAnswer = {})
    }

    @Test
    fun insideTile() = capture("inside_tile") {
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(Spacing.cardGap)) {
            RestingTile(inside(fixture("Boris", next = LocalDate(2026, 11, 26), depletion = 0.3, archetype = "hardy-potted-conifer")), TODAY, Modifier.weight(1f).fillMaxHeight()) {}
            RestingTile(fixture("Aloe", next = LocalDate(2026, 12, 6), depletion = 0.55, archetype = "indoor-succulent"), TODAY, Modifier.weight(1f).fillMaxHeight()) {}
        }
    }

    @Test
    fun twoTiles() = capture("tiles") { TwoTiles("Boris", "Aloe") }

    @Test
    fun longNameTile() = capture("long_name_tile") { TwoTiles("Monstera deliciosa variegata", "Aloe") }

    @Test
    fun wholeToday() = capture("full") {
        HomeContent(fullToday(), TODAY, alertEvents(fullToday(), TODAY), onPlant = {}, onAdd = {}, onWatered = { _, _ -> }, onAnswer = { _, _ -> }) { FixedWeather() }
    }

    // Laid out as HomeScreen lays it: the line above the cards, a card gap apart.
    @Test
    fun remindersOff() = capture("reminders_off") {
        Column(verticalArrangement = Arrangement.spacedBy(Spacing.cardGap)) {
            RemindersOffLine(REMINDER_CHANNELS, onDismiss = {})
            HomeContent(fullToday(), TODAY, alertEvents(fullToday(), TODAY), onPlant = {}, onAdd = {}, onWatered = { _, _ -> }, onAnswer = { _, _ -> }) { FixedWeather() }
        }
    }

    @Test
    fun gettingTheForecast() = capture("weather_loading") { FixedWeather(refreshing = true) }

    @Test
    fun emptyToday() = capture("empty") {
        HomeContent(emptyList(), TODAY, emptyList(), onPlant = {}, onAdd = {}, onWatered = { _, _ -> }, onAnswer = { _, _ -> }) { FixedWeather() }
    }

    // The same two screens in Boris's voice; the captures above are the plain voice.
    @Test
    fun wholeTodayInBorisVoice() = capture("full_boris") {
        CompositionLocalProvider(LocalBoris provides true) {
            HomeContent(fullToday(), TODAY, alertEvents(fullToday(), TODAY), onPlant = {}, onAdd = {}, onWatered = { _, _ -> }, onAnswer = { _, _ -> }) { FixedWeather() }
        }
    }

    @Test
    fun emptyTodayInBorisVoice() = capture("empty_boris") {
        CompositionLocalProvider(LocalBoris provides true) {
            HomeContent(emptyList(), TODAY, emptyList(), onPlant = {}, onAdd = {}, onWatered = { _, _ -> }, onAnswer = { _, _ -> }) { FixedWeather() }
        }
    }

    companion object {
        private val SCREEN_WIDTH = 400.dp

        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "dark={0} fontScale={1}")
        fun params() = listOf(1.0f, 1.3f, 2.0f).flatMap { scale -> listOf(arrayOf<Any>(false, scale), arrayOf<Any>(true, scale)) }
    }
}
