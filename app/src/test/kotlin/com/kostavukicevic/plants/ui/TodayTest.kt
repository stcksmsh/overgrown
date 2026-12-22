// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.ui

import android.content.Context
import android.graphics.Color
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.kostavukicevic.plants.App
import com.kostavukicevic.plants.Graph
import com.kostavukicevic.plants.MainActivity
import com.kostavukicevic.plants.R
import com.kostavukicevic.plants.Texts
import com.kostavukicevic.plants.data.CareSource
import com.kostavukicevic.plants.data.EventEntity
import com.kostavukicevic.plants.data.Garden
import com.kostavukicevic.plants.data.GardenDb
import com.kostavukicevic.plants.data.PlaceEntity
import com.kostavukicevic.plants.data.PlantEntity
import com.kostavukicevic.plants.data.PlantStatus
import com.kostavukicevic.plants.data.Planner
import com.kostavukicevic.plants.engine.Action
import com.kostavukicevic.plants.engine.Alert
import com.kostavukicevic.plants.engine.AlertType
import com.kostavukicevic.plants.engine.EngineState
import com.kostavukicevic.plants.engine.HoldReason
import com.kostavukicevic.plants.engine.Moisture
import com.kostavukicevic.plants.engine.PromptReason
import com.kostavukicevic.plants.ui.theme.OvergrownTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import kotlin.time.Instant
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import com.kostavukicevic.plants.data.WeatherDayEntity
import com.kostavukicevic.plants.data.alertEvents
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import com.kostavukicevic.plants.weather.HttpResponse
import com.kostavukicevic.plants.weather.HttpTransport
import com.kostavukicevic.plants.weather.InMemoryResponseStore
import com.kostavukicevic.plants.weather.MetNorway
import com.kostavukicevic.plants.weather.OpenMeteo
import com.kostavukicevic.plants.weather.WeatherService
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import kotlinx.datetime.TimeZone
import java.io.File
import java.io.IOException
import kotlin.time.Clock

/** The Today screen's cards, their order, their words and what their buttons store. */
@RunWith(RobolectricTestRunner::class)
class TodayTest {

    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(RegisterHostActivity()).around(compose)

    private lateinit var g: Graph

    @Before
    fun setUp() {
        g = useTestDatabase()
    }

    private fun s(id: Int, vararg args: Any) = compose.activity.getString(id, *args)
    private fun q(id: Int, n: Int, vararg args: Any) = compose.activity.resources.getQuantityString(id, n, *args)

    private fun show(list: List<PlantStatus>, onWatered: (PlantStatus, Boolean) -> Unit = { _, _ -> }, onAnswer: (PlantStatus, Moisture) -> Unit = { _, _ -> }) =
        compose.setContent {
            OvergrownTheme {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    HomeContent(list, TODAY, alertEvents(list, TODAY), onPlant = {}, onAdd = {}, onWatered = onWatered, onAnswer = onAnswer) { FixedWeather() }
                }
            }
        }

    /** A plant stored in the test database, so a button's event can be read back. */
    private fun stored(name: String): PlantEntity = runBlocking { g.garden.plant(plant(g, name, place(g, "Hall")))!! }

    private fun events(p: PlantEntity) = runBlocking { g.garden.events(p.id).first() }

    // Positions, not bounds: bounds are clipped to the visible part of the scrolling column.
    private fun top(text: String) = compose.onNodeWithText(text).fetchSemanticsNode().positionInRoot.y

    private fun allText(): List<String> = compose.onAllNodes(SemanticsMatcher("any") { true }, useUnmergedTree = true).fetchSemanticsNodes().flatMap { n ->
        n.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } + n.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()
    }

    /** Secondary buttons on a state block are white in both themes (D41), read from the rendered pixels. */
    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    // Tall enough for the soil card, with its Why button, and the alert card under it, unscrolled.
    @Config(qualifiers = "w400dp-h1600dp")
    fun buttonsOnAStateBlockAreWhiteInBothThemes() {
        var dark by mutableStateOf(false)
        val soil = fixture("Snake plant", Action.CheckSoil(PromptReason.UNCERTAIN))
        val cold = fixture("Boris", alerts = listOf(Alert(AlertType.ROOT_FREEZE_CAUTION, LocalDate(2026, 11, 25))))
        compose.setContent {
            OvergrownTheme(dark = dark) {
                Column {
                    ActionCard(soil, onOpen = {}, onWatered = {}, onAnswer = {})
                    AlertCard(alertEvents(listOf(cold), TODAY).single(), TODAY, onDone = {}, onDismiss = {})
                }
            }
        }
        for (d in listOf(false, true)) {
            dark = d
            compose.waitForIdle()
            for (label in listOf(R.string.answer_top_3cm_dry, R.string.answer_dry_past_3cm_not_light, R.string.answer_dry_through_pot_light, R.string.alert_done)) {
                val image = compose.onNodeWithText(s(label)).captureToImage().asAndroidBitmap()
                // Just inside the top edge, clear of the label and the rounded corners.
                assertEquals("${s(label)}, dark=$d", Color.WHITE, image.getPixel(image.width / 2, 3))
            }
        }
    }

    /** A water card for [p], whose Watered stores through [waterFromToday] as the real Today does. */
    private fun showWaterCard(p: PlantEntity) =
        show(
            listOf(fixture(p.name, Action.WaterNow(437, PromptReason.DRY_BY_MODEL), depletion = 0.8, plant = p)),
            onWatered = { s, ran -> runBlocking { waterFromToday(g.garden, s.plant, ran) } },
        )

    private fun waterings(p: PlantEntity) = events(p).filter { it.type == "WATERED" }

    /** Taps Watered on a pot with holes and answers [answer] to whether water ran out; returns what was stored. */
    private fun waterAndAnswer(answer: Int): List<EventEntity> {
        val p = stored("Pothos")
        showWaterCard(p)
        compose.onNodeWithText(s(R.string.plant_watered)).performClick()
        compose.onNodeWithText(s(R.string.plant_watered_question)).assertExists()
        // Asked, not yet stored.
        assertTrue(waterings(p).isEmpty())
        compose.onNode(hasText(s(answer)) and hasClickAction()).performClick()
        compose.waitUntil(10_000) { waterings(p).isNotEmpty() }
        compose.onNodeWithText(s(R.string.plant_watered_question)).assertDoesNotExist()
        return waterings(p)
    }

    @Test
    fun waterCardShowsLevelAndDose() {
        showWaterCard(stored("Pothos"))
        compose.onNodeWithText(s(R.string.today_level, s(R.string.level_getting_dry), 20)).assertExists()
        compose.onNodeWithText(s(R.string.today_water_dose, 450)).assertExists()
        // No-break spaces keep a number with its unit and the dot with its neighbours at any font scale; the percent
        // is written as on the plant screen, "20%".
        compose.onNodeWithText("Getting dry\u00A0·\u00A020%").assertExists()
        compose.onNodeWithText("Water about 450\u00A0ml").assertExists()
        compose.onNodeWithContentDescription(q(R.plurals.pot_gauge_description, 20, 20)).assertExists()
    }

    @Test
    fun wateredAnsweredNoStoresNotRunOut() {
        val watered = waterAndAnswer(R.string.no)
        assertEquals(1, watered.size)
        assertEquals(false, watered.single().ranOutOfBottom)
    }

    @Test
    fun wateredAnsweredALittleStoresRunOut() {
        val watered = waterAndAnswer(R.string.ran_out_little)
        assertEquals(1, watered.size)
        assertEquals(true, watered.single().ranOutOfBottom)
    }

    @Test
    fun wateredAnsweredYesStoresRunOut() {
        assertEquals(true, waterAndAnswer(R.string.ran_out_yes).single().ranOutOfBottom)
    }

    @Test
    fun cancellingTheQuestionStoresNothing() {
        val p = stored("Pothos")
        showWaterCard(p)
        compose.onNodeWithText(s(R.string.plant_watered)).performClick()
        compose.onNode(hasText(s(R.string.cancel)) and hasClickAction()).performClick()
        compose.waitForIdle()
        compose.onNodeWithText(s(R.string.plant_watered_question)).assertDoesNotExist()
        assertTrue(waterings(p).isEmpty())
    }

    @Test
    fun eachTapAsksAgainAndStoresOneWatering() {
        val p = stored("Pothos")
        showWaterCard(p)
        for (n in 1..2) {
            compose.onNodeWithText(s(R.string.plant_watered)).performClick()
            compose.onNode(hasText(s(R.string.no)) and hasClickAction()).performClick()
            compose.waitUntil(10_000) { waterings(p).size == n }
        }
    }

    @Test
    fun aPotWithoutHolesIsNotAsked() {
        val p = runBlocking { g.garden.plant(g.garden.savePlant(stored("Pothos").copy(id = 0, name = "Basil", drainageHoles = false)))!! }
        showWaterCard(p)
        compose.onNodeWithText(s(R.string.plant_watered)).performClick()
        compose.waitUntil(10_000) { waterings(p).isNotEmpty() }
        compose.onNodeWithText(s(R.string.plant_watered_question)).assertDoesNotExist()
        assertEquals(false, waterings(p).single().ranOutOfBottom)
    }

    @Test
    fun waterLevelWordsFollowTheAnswerBands() {
        val c = compose.activity
        assertEquals(s(R.string.level_wet), Texts.waterLevel(c, 0.71))
        assertEquals(s(R.string.level_moist), Texts.waterLevel(c, 0.69))
        assertEquals(s(R.string.level_moist), Texts.waterLevel(c, 0.31))
        assertEquals(s(R.string.level_getting_dry), Texts.waterLevel(c, 0.29))
        assertEquals(s(R.string.level_getting_dry), Texts.waterLevel(c, 0.06))
        assertEquals(s(R.string.level_dry), Texts.waterLevel(c, 0.04))
    }

    @Test
    fun soilCardStoresTheFingerTestAnswers() {
        val expected = listOf(R.string.answer_top_3cm_dry to Moisture.OK, R.string.answer_dry_past_3cm_not_light to Moisture.DRY, R.string.answer_dry_through_pot_light to Moisture.BONE_DRY)
        val p = stored("Fern")
        show(listOf(fixture("Fern", Action.CheckSoil(PromptReason.UNCERTAIN), plant = p)), onAnswer = { st, m -> runBlocking { g.garden.checkIn(st.plant.id, m.name) } })
        for ((label, _) in expected) {
            compose.onNodeWithText(s(label)).performClick()
            compose.waitForIdle()
        }
        val answers = events(p).filter { it.type == "CHECK_IN" }.sortedBy { it.id }.map { it.moisture }
        assertEquals(expected.map { it.second.name }, answers)
    }

    @Test
    fun orderIsAlertsThenDoNowThenAllFine() {
        val frost = listOf(Alert(AlertType.ROOT_FREEZE_CAUTION, LocalDate(2026, 11, 25)))
        show(
            listOf(
                fixture("Ash", next = LocalDate(2026, 11, 26)),
                fixture("Birch", Action.WaterNow(300, PromptReason.DRY_BY_MODEL), depletion = 0.8),
                fixture("Cedar", alerts = frost, next = LocalDate(2026, 11, 27)),
                fixture("Dahlia", Action.CheckSoil(PromptReason.UNCERTAIN)),
                fixture("Elm", Action.WaterNow(500, PromptReason.DRY_BY_MODEL), depletion = 0.9, alerts = frost),
            ),
        )
        val card = "${s(R.string.event_cold, "Wed")} ${s(R.string.event_do_cold_small, "Cedar and Elm")}"
        val alert = compose.onAllNodesWithText(card).fetchSemanticsNodes().maxOf { it.positionInRoot.y }
        val water = compose.onAllNodesWithText(s(R.string.plant_watered)).fetchSemanticsNodes().map { it.positionInRoot.y }
        val soil = top(s(R.string.today_soil_question))
        val fine = compose.onAllNodesWithText(s(R.string.tile_fine_check, "Thu"), substring = true).fetchSemanticsNodes().minOf { it.positionInRoot.y }
        assertTrue("alerts above Do now", alert < water.min())
        assertTrue("Do now above All fine", maxOf(water.max(), soil) < fine)
        // Cedar and Elm share one alert card. Elm also has a water card and is not also a resting tile; Cedar has a tile.
        compose.onAllNodesWithText(card).assertCountEquals(1)
        compose.onAllNodesWithText("Elm").assertCountEquals(1)
        compose.onAllNodesWithText("Cedar").assertCountEquals(1)
        compose.onAllNodesWithText("Ash").assertCountEquals(1)
        compose.onAllNodes(hasText(s(R.string.tile_fine_check, "Fri"))).assertCountEquals(1)
    }

    @Test
    fun restingTileDates() {
        show(
            listOf(
                fixture("Thursday", next = LocalDate(2026, 11, 26)),
                fixture("Six days", next = LocalDate(2026, 11, 30)),
                fixture("Seven days", next = LocalDate(2026, 12, 1)),
                fixture("Later", next = LocalDate(2026, 12, 6)),
                fixture("Beyond", next = null),
                fixture("Snoozed", next = LocalDate(2026, 11, 25)).copy(snoozedUntil = LocalDate(2026, 11, 25)),
            ),
        )
        for (line in listOf("Fine. Check Thu.", "Fine. Check Mon.", "Fine. Check 1\u00A0Dec.", "Fine. Check 6\u00A0Dec.", "Fine.", "Fine. Check Wed.")) {
            compose.onNodeWithText(line).assertExists()
        }
    }

    @Test
    fun aHeldPlantRestsWithItsReason() {
        show(listOf(fixture("Boris", Action.Hold(HoldReason.FROST))))
        compose.onNodeWithText(s(R.string.action_hold_frost)).assertExists()
    }

    @Test
    fun emptyTodayIsOneSentenceAndOneButton() {
        compose.setContent { OvergrownTheme { App(null) } }
        compose.waitUntil(5_000) { compose.onAllNodes(hasText(s(R.string.today_empty))).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText(s(R.string.today_add_first)).assertExists()
        compose.onNodeWithText(s(R.string.refresh)).assertDoesNotExist()
        compose.onNodeWithText(s(R.string.forecast_never)).assertDoesNotExist()
        compose.onNodeWithText(s(R.string.weather_credit_open_meteo)).assertDoesNotExist()
    }

    @Test
    fun noModelWordsOnTheFullToday() {
        show(fullToday())
        val text = allText()
        assertTrue(text.any { it.contains("Watered") })
        for (never in NEVER) assertTrue("\"$never\" on Today: $text", text.none { it.contains(never, ignoreCase = true) })
    }

    @Test
    fun anAlertIsWhatBorisSaysFirst() {
        val frost = (25..27).map { Alert(AlertType.ROOT_FREEZE_STRONG, LocalDate(2026, 11, it)) }
        val list = listOf(fixture("Boris", alerts = frost, next = LocalDate(2026, 11, 28)))
        show(list)
        // An alert is an ask, so Boris is big and sums it up; the card under him says what to do, said once.
        val events = alertEvents(list, TODAY)
        val top = homeAsks(list, events).first() as HomeAsk.Alert
        compose.onNodeWithText(alertSummary(compose.activity, events, TODAY, boris = false)).assertExists()
        compose.onAllNodes(hasText(Texts.eventAdvice(compose.activity, top.event), substring = true)).assertCountEquals(1)
        val text = allText()
        for (never in NEVER) assertTrue("\"$never\" on Today: $text", text.none { it.contains(never, ignoreCase = true) })
    }

    @Test
    fun theAlertLineSumsUpTheAlertsInBothVoices() {
        val c = compose.activity
        val boris = fixture("Boris", alerts = listOf(Alert(AlertType.ROOT_FREEZE_STRONG, LocalDate(2026, 11, 25))))
        val fern = fixture("Fern", alerts = listOf(Alert(AlertType.WIND, LocalDate(2026, 11, 26))))
        val one = alertEvents(listOf(boris), TODAY)
        val two = alertEvents(listOf(boris, fern), TODAY)
        for (voice in listOf(false, true)) {
            val line = alertSummary(c, one, TODAY, voice)
            assertNotEquals(Texts.eventCard(c, one.single(), TODAY), line)
            assertFalse(line, line.contains(Texts.eventAdvice(c, one.single())))
            // Several alerts: the first, most urgent one, and every plant they name.
            val tail = if (voice) " I counted." else ""
            assertEquals("Severe frost Wed. Protect 2 plants.$tail", alertSummary(c, two, TODAY, voice))
        }
        // No number right after the day: "Wed. 1" reads as a date.
        assertEquals("Severe frost Wed. One plant to protect.", alertSummary(c, one, TODAY, boris = false))
        assertEquals("Severe frost Wed. One plant to protect. Just the one.", alertSummary(c, one, TODAY, boris = true))
    }

    @Test
    fun theRealTodayScreenStoresWateredAndTheThreeAnswers() {
        // The engine's answer moves with the season, so the garden runs on the shared fixed date, not the wall clock.
        g = fixedClockGraph().first
        val hall = place(g, "Hall")
        // Three new plants, so a card that goes once answered still leaves one to answer the next.
        val asked = listOf("Fern", "Ivy", "Palm").map { plant(g, it, hall) }
        val pothos = plant(g, "Pothos", hall)
        // Eight fourteen-day cycles of dry, watered and OK halfway, the last seventeen days ago: the engine is sure enough
        // to say water, where a plant with no history only asks for a soil check.
        runBlocking {
            for (k in 9 downTo 1) {
                val day = 3 + k * 14
                storeEvent(pothos, day, "CHECK_IN", Moisture.DRY_OR_BONE_DRY.name)
                storeEvent(pothos, day, "WATERED")
                if (k > 1) storeEvent(pothos, day - 7, "CHECK_IN", Moisture.OK.name)
            }
        }
        compose.setContent { OvergrownTheme { HomeScreen(onPlant = {}, onAdd = {}, onPlaces = {}, onSettings = {}) } }
        compose.waitUntil(10_000) { compose.onAllNodes(hasText(s(R.string.today_soil_question))).fetchSemanticsNodes().isNotEmpty() }

        fun eventsOf(id: Long) = runBlocking { g.garden.events(id).first() }
        // Each write reloads the screen a moment later, and a card can change under the next tap: answered, Fern
        // asks to be watered instead, so its answer buttons go. A press that starts on a button the reload then
        // removes is lost. So each tap waits until the screen shows what is stored: the soil cards by name, in
        // order, and the number of Watered buttons.
        fun showsStored() {
            val doNow = runBlocking { TodayGroups(g.garden.statuses()).doNow }
            val soil = doNow.filter { it.today is Action.CheckSoil }.map { it.plant.name }
            val water = doNow.count { it.today is Action.WaterNow }
            compose.waitUntil(10_000) {
                val cards = compose.onAllNodes(hasText(s(R.string.today_soil_question))).fetchSemanticsNodes()
                cards.map { it.config[SemanticsProperties.Text].first().text } == soil &&
                    compose.onAllNodes(hasText(s(R.string.plant_watered))).fetchSemanticsNodes().size == water
            }
        }
        val before = eventsOf(pothos).count { it.type == "WATERED" }
        // A tap is a real touch at the node's place, so the button must be on screen first.
        compose.onNodeWithText(s(R.string.plant_watered)).performScrollTo().performClick()
        compose.onNode(hasText(s(R.string.ran_out_yes)) and hasClickAction()).performScrollTo().performClick()
        compose.waitUntil(10_000) { eventsOf(pothos).count { it.type == "WATERED" } == before + 1 }
        showsStored()
        val watered = eventsOf(pothos).filter { it.type == "WATERED" }.maxBy { it.id }
        assertEquals(g.garden.today().toString(), watered.date)
        assertEquals(true, watered.ranOutOfBottom)

        val expected = listOf(R.string.answer_top_3cm_dry to Moisture.OK, R.string.answer_dry_past_3cm_not_light to Moisture.DRY, R.string.answer_dry_through_pot_light to Moisture.BONE_DRY)
        fun answers() = asked.flatMap { eventsOf(it) }.filter { it.type == "CHECK_IN" }.sortedBy { it.id }
        for ((n, answer) in expected.withIndex()) {
            compose.waitUntil(10_000) { compose.onAllNodes(hasText(s(answer.first))).fetchSemanticsNodes().isNotEmpty() }
            compose.onAllNodesWithText(s(answer.first))[0].performScrollTo().performClick()
            compose.waitUntil(10_000) { answers().size == n + 1 }
            showsStored()
        }
        assertEquals(expected.map { it.second.name }, answers().map { it.moisture })
    }

    /** An event [daysAgo] days before today, which the app itself only records for today. */
    private suspend fun storeEvent(plantId: Long, daysAgo: Int, type: String, moisture: String? = null) {
        val db = Garden::class.java.getDeclaredField("db").apply { isAccessible = true }.get(g.garden) as GardenDb
        val date = LocalDate.fromEpochDays(g.garden.today().toEpochDays() - daysAgo)
        db.dao().insertEvent(EventEntity(plantId = plantId, date = date.toString(), type = type, ranOutOfBottom = if (type == "WATERED") true else null, moisture = moisture))
    }

    @Test
    fun alertDaysSplitAtGaps() {
        val c = compose.activity
        fun frost(vararg days: Int) = Texts.alertSummary(c, days.map { Alert(AlertType.ROOT_FREEZE_CAUTION, LocalDate(2026, 11, it)) }, TODAY)
        // Today is Tuesday 24 Nov; a frost Wednesday and Friday must not read as one Wed-Fri range.
        assertEquals("Frost Wed, Fri.", frost(25, 27))
        assertEquals("Frost Wed-Thu, Sat.", frost(25, 26, 28))
        assertEquals("Frost Wed-Fri.", frost(25, 26, 27))
        assertEquals("Frost Wed.", frost(25, 25))
    }

    /** The garden on the test database, with every weather request answered by [http]. */
    private fun weatherBy(http: HttpTransport): GardenDb {
        val db = Garden::class.java.getDeclaredField("db").apply { isAccessible = true }.get(g.garden) as GardenDb
        val now = { Clock.System.now() }
        val om = OpenMeteo(http, InMemoryResponseStore(), now)
        val met = MetNorway(http, InMemoryResponseStore(), now, "test", TimeZone.UTC)
        val app = compose.activity.application
        val garden = Garden(db, g.settings, WeatherService(om, met, g.settings), om, { null }, now, { TimeZone.currentSystemDefault() }, File(app.filesDir, "photos"))
        Graph::class.java.getDeclaredField("garden").apply { isAccessible = true }.set(g, garden)
        return db
    }

    private fun outdoorPlant() = runBlocking { plant(g, "Rosemary", g.garden.savePlace(BALCONY.copy(id = 0))) }

    private fun showHomeScreen() {
        compose.setContent { OvergrownTheme { HomeScreen(onPlant = {}, onAdd = {}, onPlaces = {}, onSettings = {}) } }
        compose.waitUntil(10_000) { compose.onAllNodes(hasText(s(R.string.refresh))).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun waitForText(text: String, substring: Boolean = false) =
        compose.waitUntil(10_000) { compose.onAllNodes(hasText(text, substring = substring)).fetchSemanticsNodes().isNotEmpty() }

    private fun forecastBody(): String {
        val d = g.garden.today()
        val days = listOf(d, LocalDate.fromEpochDays(d.toEpochDays() + 1)).joinToString(",") { "\"$it\"" }
        return """{"daily":{"time":[$days],"temperature_2m_max":[9.8,5.3],"temperature_2m_min":[1.5,0.5],""" +
            """"precipitation_sum":[0.0,0.0],"wind_speed_10m_mean":[4.99,3.11],"relative_humidity_2m_mean":[83,67],"et0_fao_evapotranspiration":[0.68,1.14]}}"""
    }

    @Test
    fun refreshShowsGettingTheForecastThenTheNewTimeWithoutReopening() {
        val answer = CompletableDeferred<HttpResponse>()
        weatherBy { url, _ -> if ("archive" in url) HttpResponse(503, emptyMap(), "") else answer.await() }
        outdoorPlant()
        showHomeScreen()
        compose.onNodeWithText(s(R.string.forecast_never)).assertExists()

        compose.onNodeWithText(s(R.string.refresh)).performScrollTo().performClick()
        waitForText(s(R.string.forecast_loading))
        compose.onNodeWithText(s(R.string.forecast_never)).assertDoesNotExist()
        compose.onNodeWithText(s(R.string.refresh)).assertIsNotEnabled()

        answer.complete(HttpResponse(200, emptyMap(), forecastBody()))
        waitForText(s(R.string.forecast_fetched, ""), substring = true)
        compose.onNodeWithText(s(R.string.forecast_loading)).assertDoesNotExist()
        compose.onNodeWithText(s(R.string.forecast_never)).assertDoesNotExist()
        compose.onNodeWithText(s(R.string.refresh)).assertIsEnabled()
    }

    @Test
    fun aFetchThatEndsBeforeTodayLoadsStillShows() {
        val db = weatherBy { _, _ -> HttpResponse(503, emptyMap(), "") }
        val placeId = runBlocking { g.garden.savePlace(BALCONY.copy(id = 0)) }
        plant(g, "Rosemary", placeId)
        compose.setContent { OvergrownTheme { HomeScreen(onPlant = {}, onAdd = {}, onPlaces = {}, onSettings = {}) } }
        // As the fetch on opening the app: its rows land and it signals a change before Today has loaded.
        runBlocking { db.dao().upsertWeather(listOf(WeatherDayEntity(placeId, g.garden.today().toString(), 1.0, 9.0, 0.0, provider = "OPEN_METEO", fetchedAtEpochMs = Clock.System.now().toEpochMilliseconds()))) }
        g.changed()
        waitForText(s(R.string.forecast_fetched, ""), substring = true)
        compose.onNodeWithText(s(R.string.forecast_never)).assertDoesNotExist()
        // The licence asks for the credit, as a link, wherever its forecast shows.
        compose.onNode(hasText(s(R.string.weather_credit_open_meteo)) and hasClickAction()).assertExists()
    }

    @Test
    fun todayCreditsEveryProviderOfThePlacesItShows() {
        val db = weatherBy { _, _ -> HttpResponse(503, emptyMap(), "") }
        val a = runBlocking { g.garden.savePlace(BALCONY.copy(id = 0)) }
        val b = runBlocking { g.garden.savePlace(BALCONY.copy(id = 0, name = "Roof", latitude = 59.9, longitude = 10.7)) }
        plant(g, "Rosemary", a)
        plant(g, "Thyme", b)
        val at = FETCHED.toEpochMilliseconds()
        runBlocking {
            db.dao().upsertWeather(listOf(WeatherDayEntity(a, g.garden.today().toString(), 1.0, 9.0, 0.0, provider = "OPEN_METEO", fetchedAtEpochMs = at)))
            // B fell back to MET Norway on a later fetch.
            db.dao().upsertWeather(listOf(WeatherDayEntity(b, g.garden.today().toString(), 1.0, 9.0, 0.0, provider = "MET_NORWAY", fetchedAtEpochMs = at + 60_000)))
        }
        showHomeScreen()
        waitForText(s(R.string.weather_credit_met))
        waitForText(s(R.string.weather_credit_open_meteo))
    }

    @Test
    fun aFailedFetchSaysSoAndKeepsTheLastTime() {
        val db = weatherBy { _, _ -> throw IOException("offline") }
        val placeId = runBlocking { g.garden.savePlace(BALCONY.copy(id = 0)) }
        plant(g, "Rosemary", placeId)
        val earlier = FETCHED.toEpochMilliseconds()
        runBlocking { db.dao().upsertWeather(listOf(WeatherDayEntity(placeId, g.garden.today().toString(), 1.0, 9.0, 0.0, provider = "OPEN_METEO", fetchedAtEpochMs = earlier))) }
        showHomeScreen()
        val fetchedLine = s(R.string.forecast_fetched, Texts.dateTime(compose.activity, FETCHED))
        // The time loads after the plants, so wait for it rather than expect it with the Refresh button.
        compose.waitUntil(10_000) { compose.onAllNodes(hasText(fetchedLine), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }

        compose.onNodeWithText(s(R.string.refresh)).performScrollTo().performClick()
        waitForText(s(R.string.forecast_failed))
        compose.onNodeWithText(fetchedLine, useUnmergedTree = true).assertExists()
        compose.onNodeWithText(s(R.string.refresh)).assertIsEnabled()
    }

    @Test
    fun aFailedFirstFetchSaysSoInsteadOfNoForecastYet() {
        weatherBy { _, _ -> throw IOException("offline") }
        outdoorPlant()
        showHomeScreen()
        compose.onNodeWithText(s(R.string.refresh)).performScrollTo().performClick()
        waitForText(s(R.string.forecast_failed))
        compose.onNodeWithText(s(R.string.forecast_never)).assertDoesNotExist()
    }

    @Test
    fun theFetchOnOpeningTheAppShowsOnTodayUntilItEnds() {
        val answer = CompletableDeferred<HttpResponse>()
        weatherBy { url, _ -> if ("archive" in url) HttpResponse(503, emptyMap(), "") else answer.await() }
        outdoorPlant()
        // Animations off, as a test device would have them: the app root then draws Boris's
        // still, so this test does not depend on animation timing.
        Settings.Global.putFloat(compose.activity.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        // The real activity: its onResume starts the fetch, as when the app is opened.
        val app = Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            waitForText(s(R.string.forecast_loading))
            compose.onNodeWithText(s(R.string.refresh)).assertIsNotEnabled()
            assertTrue(g.fetching.value)

            answer.complete(HttpResponse(200, emptyMap(), forecastBody()))
            waitForText(s(R.string.forecast_fetched, ""), substring = true)
            compose.onNodeWithText(s(R.string.forecast_loading)).assertDoesNotExist()
            assertFalse(g.fetching.value)
        } finally {
            app.close()
        }
    }

    @Test
    fun aFailedFetchEndsFetchingAndIsMarkedFailed() {
        weatherBy { _, _ -> throw IOException("offline") }
        outdoorPlant()
        runBlocking { g.refreshWeather(foreground = true) }
        assertFalse(g.fetching.value)
        assertTrue(g.fetchFailed.value)
    }

    @Test
    fun aCancelledFetchIsNotAFailureAndEndsFetching() {
        val never = CompletableDeferred<HttpResponse>()
        weatherBy { _, _ -> never.await() }
        outdoorPlant()
        runBlocking {
            val job = launch(Dispatchers.Default) { g.refreshWeather(foreground = true) }
            withTimeout(10_000) { g.fetching.first { it } }
            job.cancelAndJoin()
        }
        assertFalse(g.fetching.value)
        assertFalse(g.fetchFailed.value)
    }

    companion object {
        private val NEVER = listOf("estimate", "depletion", "confidence", "Soil water used", "Nothing to do")
    }
}

/** The day every Today fixture is seen from: a Tuesday. */
internal val TODAY = LocalDate(2026, 11, 24)

/** The plain week line [BorisHeader] shows for [list], worked out the same way, for tests that expect the header text in full. */
internal fun plainWeekLine(c: Context, list: List<PlantStatus>, today: LocalDate): String {
    val items = weekItems(list, today)
    val due = items.count { it.date == today }
    return when {
        due > 0 -> c.resources.getQuantityString(R.plurals.week_summary_today, due, due)
        items.isNotEmpty() -> c.getString(R.string.week_summary_next, Texts.day(c, items.first().date, today))
        else -> c.getString(R.string.week_summary_none)
    }
}

internal val BALCONY = PlaceEntity(id = 1, name = "Balcony", outdoor = true, latitude = 44.8, longitude = 20.5)

/** A plant's status as Today receives it, without running the engine. */
internal fun fixture(
    name: String,
    today: Action = Action.None,
    depletion: Double = 0.4,
    next: LocalDate? = null,
    alerts: List<Alert> = emptyList(),
    archetype: String? = "indoor-tropical-foliage",
    plant: PlantEntity = PlantEntity(id = name.hashCode().toLong(), name = name, placeId = BALCONY.id, archetypeId = archetype, canopyWidthCm = 20.0, potVolumeL = 2.0, acquiredOn = "2026-01-01"),
    place: PlaceEntity = BALCONY,
) = PlantStatus(
    plant = plant,
    place = place,
    engine = Planner.enginePlant(plant, place, Planner.profile(plant, place, null).first),
    state = EngineState(depletion = depletion),
    today = today,
    alerts = alerts,
    nextPrompt = next?.let { it to Action.CheckSoil(PromptReason.DRY_BY_MODEL) },
    snoozedUntil = null,
    gapDays = 0,
    careSource = CareSource.GENERIC,
)

/** One alert, one water card, one soil card and three fine plants. */
internal fun fullToday() = listOf(
    fixture("Boris", alerts = listOf(Alert(AlertType.ROOT_FREEZE_CAUTION, LocalDate(2026, 11, 25))), next = LocalDate(2026, 11, 26), archetype = "hardy-potted-conifer", depletion = 0.3),
    fixture("Pothos", Action.WaterNow(680, PromptReason.DRY_BY_MODEL), depletion = 0.8),
    fixture("Snake plant", Action.CheckSoil(PromptReason.UNCERTAIN), depletion = 0.6, archetype = "indoor-succulent"),
    fixture("Fern", next = LocalDate(2026, 11, 28), archetype = "indoor-moisture-loving", depletion = 0.45),
    fixture("Moth orchid", next = LocalDate(2026, 12, 6), archetype = "indoor-epiphytic-orchid", depletion = 0.2),
)

/** The weather status with a fixed fetch time, so captures do not change with the clock. */
@Composable
internal fun FixedWeather(refreshing: Boolean = false) = WeatherStatus(FETCHED.toEpochMilliseconds() to listOf("OPEN_METEO"), FETCHED, refreshing, failed = false) {}

private val FETCHED = Instant.parse("2026-11-24T07:30:00Z")
