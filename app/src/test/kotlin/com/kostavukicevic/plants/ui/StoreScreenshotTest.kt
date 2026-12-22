// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.ui

import android.Manifest
import android.app.Application
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import com.dropbox.differ.SimpleImageComparator
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.captureScreenRoboImage
import com.kostavukicevic.plants.App
import com.kostavukicevic.plants.Graph
import com.kostavukicevic.plants.LocalBoris
import com.kostavukicevic.plants.R
import com.kostavukicevic.plants.data.GardenDb
import com.kostavukicevic.plants.data.PlaceEntity
import com.kostavukicevic.plants.data.PlantEntity
import com.kostavukicevic.plants.data.WeatherDayEntity
import com.kostavukicevic.plants.engine.Coefficients
import com.kostavukicevic.plants.ui.theme.OvergrownTheme
import com.kostavukicevic.plants.ui.theme.Spacing
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.time.Duration.Companion.hours

/**
 * The store pictures in fastlane (D174), in the order the stores show them: the app itself, on one phone screen of
 * 1080 x 2160 px in light theme and Boris's voice. There is one copy of each, so a change to a screen shown here fails
 * until it is recorded again.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w360dp-h720dp-xxhdpi")
class StoreScreenshotTest {

    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(RegisterHostActivity()).around(compose)

    private val exact = RoborazziOptions(
        compareOptions = RoborazziOptions.CompareOptions(changeThreshold = 0f, imageComparator = SimpleImageComparator(maxDistance = 0f)),
    )

    private var zone: java.util.TimeZone? = null
    private lateinit var g: Graph
    private lateinit var db: GardenDb
    private var day = NOVEMBER

    @Before
    fun setUp() {
        // The time of the forecast is shown in the device's zone.
        zone = java.util.TimeZone.getDefault()
        java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone("UTC"))
        // As on a phone where the reminders are on, so Today has no line about them.
        shadowOf(ApplicationProvider.getApplicationContext<Application>()).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        // As on a phone with animations removed, so Boris stands still.
        Settings.Global.putFloat(ApplicationProvider.getApplicationContext<Application>().contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        fixedClockGraph({ day.atStartOfDayIn(TimeZone.UTC) + 10.hours }).let { (graph, d) -> g = graph; db = d }
        runBlocking { g.settings.clearAway(); g.settings.forgetEventIds() }
    }

    @After
    fun restoreZone() = java.util.TimeZone.setDefault(zone)

    private fun s(id: Int, vararg args: Any) = compose.activity.getString(id, *args)

    private fun place(name: String, outdoor: Boolean = false) =
        runBlocking { g.garden.savePlace(PlaceEntity(name = name, outdoor = outdoor, latitude = 44.8, longitude = 20.5, lightClass = "MEDIUM")) }

    /** A plant added [age] days ago and last watered [watered] days ago. */
    private fun plant(name: String, slug: String, place: Long, age: Int, watered: Int? = null, width: Double = 30.0, litres: Double = 3.0): Long = runBlocking {
        val today = day
        day = today.minus(DatePeriod(days = age))
        val id = g.garden.savePlant(PlantEntity(name = name, placeId = place, speciesSlug = slug, archetypeId = g.careDb!!.species(slug)!!.archetype, canopyWidthCm = width, potVolumeL = litres, acquiredOn = day.toString()))
        if (watered != null) {
            day = today.minus(DatePeriod(days = watered))
            g.garden.watered(id, ranOutOfBottom = true)
        }
        day = today
        id
    }

    /** Every day up to today the person says what the soil is, as the app predicts it, and waters once it is dry through. */
    private fun lookAfter(id: Long, days: Int) = runBlocking {
        val today = day
        for (ago in days downTo 1) {
            day = today.minus(DatePeriod(days = ago))
            val d = g.garden.status(id)!!.state.depletion
            when {
                d >= Coefficients.BAND_DRY_MAX -> {
                    g.garden.checkIn(id, "BONE_DRY")
                    g.garden.watered(id, ranOutOfBottom = true)
                }
                d >= Coefficients.BAND_OK_MAX -> g.garden.checkIn(id, "DRY")
            }
        }
        day = today
    }

    /** Fetched days from [back] days ago to ten days ahead. */
    private fun weather(place: Long, back: Int, one: (Int) -> Triple<Double, Double, Double>) = runBlocking {
        db.dao().upsertWeather(
            (-back until 10).map { i ->
                val (min, max, rain) = one(i)
                WeatherDayEntity(
                    placeId = place, date = day.plus(DatePeriod(days = i)).toString(), tMinC = min, tMaxC = max, precipitationMm = rain,
                    provider = "OPEN_METEO", fetchedAtEpochMs = (day.atStartOfDayIn(TimeZone.UTC) + 7.hours).toEpochMilliseconds(),
                )
            },
        )
    }

    private fun show(screen: @Composable () -> Unit = { App(null) }) = compose.setContent {
        CompositionLocalProvider(LocalBoris provides true) { OvergrownTheme(dark = false) { screen() } }
    }

    private fun waitFor(matcher: SemanticsMatcher) = compose.waitUntil(15_000) { compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }
    private fun waitFor(text: String) = waitFor(hasText(text))

    /** Past the page's own padding at the top, so the last card ends above the lower edge. */
    private fun scrollPastTopPadding() = compose.onNode(hasScrollAction()).performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, with(compose.density) { (Spacing.grid * 2).toPx() }) }

    @OptIn(ExperimentalRoborazziApi::class)
    private fun capture(number: Int) {
        compose.waitForIdle()
        captureScreenRoboImage("../fastlane/metadata/android/en-US/images/phoneScreenshots/$number.png", roborazziOptions = exact)
    }

    @Test
    fun today() {
        val living = place("Living room")
        val monstera = plant("Monstera", "monstera-deliciosa", living, age = 56, watered = 56, width = 45.0, litres = 4.0)
        lookAfter(monstera, 55)
        plant("Peace lily", "spathiphyllum", living, age = 9, watered = 1)
        plant("Aloe vera", "aloe-vera", living, age = 6, watered = 2)
        show()
        waitFor("Monstera")
        capture(1)
    }

    @Test
    fun soil() {
        // Alone, and a plant with the short hint and three answers, so the whole card and the end of the page fit.
        plant("Mint", "mentha", place("Kitchen"), age = 8, watered = 8, width = 20.0)
        show()
        waitFor(s(R.string.today_soil_question))
        capture(2)
    }

    @Test
    fun frost() {
        // Today's own weather line reads the real clock, and says a forecast is old after three days; a day far ahead is never that.
        day = LocalDate(2099, 11, 24)
        val balcony = place("Balcony", outdoor = true)
        val living = place("Living room")
        weather(balcony, 10) { i -> if (i == 1 || i == 2) Triple(-2.0, 5.0, 0.0) else Triple(15.0, 20.0, 0.0) }
        plant("Geranium", "pelargonium", balcony, age = 8, watered = 1)
        plant("Basil", "ocimum-basilicum", balcony, age = 8, watered = 1)
        plant("Peace lily", "spathiphyllum", living, age = 3, watered = 2)
        plant("Snake plant", "dracaena-trifasciata", living, age = 6, watered = 3)
        show()
        waitFor(s(R.string.weather_credit_open_meteo))
        scrollPastTopPadding()
        capture(3)
    }

    @Test
    fun learned() {
        day = JUNE
        val balcony = place("Balcony", outdoor = true)
        weather(balcony, 60) { i -> Triple(14.0 + i.mod(3), 24.0 + i.mod(4), if (i == -2 || i == 5) 12.0 else 0.0) }
        val id = plant("English lavender", "lavandula-angustifolia", balcony, age = 56, watered = 56, litres = 5.0)
        lookAfter(id, 55)
        day = JUNE.minus(DatePeriod(days = 2))
        runBlocking { g.garden.watered(id, ranOutOfBottom = true) }
        day = JUNE
        show { App(id) }
        waitFor(hasContentDescription(s(R.string.plant_next_days), substring = true))
        waitFor(s(R.string.weather_credit_open_meteo))
        capture(4)
    }

    private fun wizard() {
        place("Kitchen")
        place("Living room")
        show()
        waitFor(s(R.string.today_add_first))
        tap(s(R.string.today_add_first))
        waitFor(hasText(s(R.string.wizard_next_where)) and isEnabled())
    }

    // The click action rather than a touch, so no ripple is caught mid-fade.
    private fun tap(text: String) {
        waitFor(hasText(text) and isEnabled())
        compose.onNodeWithText(text).performSemanticsAction(SemanticsActions.OnClick)
    }

    private fun type(label: Int, text: String) = compose.onNode(hasSetTextAction() and hasText(s(label))).performScrollTo().performTextInput(text)

    @Test
    fun search() {
        wizard()
        type(R.string.wizard_name, "fern")
        capture(5)
    }

    @Test
    fun pot() {
        wizard()
        type(R.string.wizard_name, "Peace lily")
        tap("peace lily")
        tap(s(R.string.wizard_next_where))
        tap(s(R.string.place_indoor))
        tap("Kitchen")
        tap(s(R.string.wizard_next_pot))
        waitFor(s(R.string.wizard_pot_title))
        type(R.string.wizard_pot_width, "18")
        type(R.string.wizard_plant_width, "35")
        // So no field is drawn as the one being typed in.
        compose.runOnUiThread { compose.activity.currentFocus?.clearFocus() }
        compose.onNodeWithText(s(R.string.wizard_pot_title)).performScrollTo()
        capture(6)
    }

    @Test
    fun growth() {
        day = JUNE
        val living = place("Living room")
        plant("Basil", "ocimum-basilicum", living, age = 90, watered = 1, width = 20.0)
        plant("Peace lily", "spathiphyllum", living, age = 20, watered = 1)
        plant("Monstera", "monstera-deliciosa", living, age = 20, watered = 2)
        plant("Aloe vera", "aloe-vera", living, age = 20, watered = 3)
        show()
        waitFor(s(R.string.growth_title, "Basil"))
        scrollPastTopPadding()
        capture(7)
    }

    private companion object {
        val NOVEMBER = LocalDate(2026, 11, 24)
        val JUNE = LocalDate(2026, 6, 10)
    }
}
