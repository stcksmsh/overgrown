// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.kostavukicevic.plants.Graph
import com.kostavukicevic.plants.R
import com.kostavukicevic.plants.data.PlaceEntity
import com.kostavukicevic.plants.data.PlantEntity
import com.kostavukicevic.plants.ui.theme.OvergrownTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** A soil check answered on Today: what it stores and what Today shows after. */
@RunWith(RobolectricTestRunner::class)
class CheckInTest {

    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(RegisterHostActivity()).around(compose)

    private val g: Graph by lazy { fixedClockGraph().first }

    private fun s(id: Int) = compose.activity.getString(id)

    /** A plant added today in a hall, acquired [daysAgo] days before, of the bundled [archetype]. */
    private fun plant(name: String, archetype: String, daysAgo: Int): Long = runBlocking {
        val hall = g.garden.savePlace(PlaceEntity(name = "Hall", outdoor = false, latitude = 44.8, longitude = 20.5))
        val acquired = LocalDate.fromEpochDays(g.garden.today().toEpochDays() - daysAgo)
        g.garden.savePlant(PlantEntity(name = name, placeId = hall, archetypeId = archetype, canopyWidthCm = 20.0, potVolumeL = 2.0, acquiredOn = acquired.toString()))
    }

    private fun checkIns(id: Long) = runBlocking { g.garden.events(id).first() }.filter { it.type == "CHECK_IN" }

    private fun asked() = compose.onAllNodes(hasText(s(R.string.today_soil_question))).fetchSemanticsNodes().isNotEmpty()

    @Test
    fun probe() {
        for (a in listOf("indoor-moisture-loving", "indoor-succulent", "indoor-tropical-foliage")) for (d in listOf(0, 1, 2, 3, 5, 7, 10, 14, 21)) {
            val id = plant("p", a, d)
            val st = runBlocking { g.garden.status(id)!! }
            runBlocking { g.garden.checkIn(id, "OK") }
            val after = runBlocking { g.garden.status(id)!! }
            println("PROBE $a $d ${st.today} ${st.state.depletion} ${st.state.belief.sd} -> OK -> ${after.today} ${after.state.depletion} ${after.state.belief.sd}")
            runBlocking { g.garden.checkIn(id, "DRY_OR_BONE_DRY") }
            val dry = runBlocking { g.garden.status(id)!! }
            println("PROBE   then DRY -> ${dry.today} ${dry.state.depletion}")
        }
    }

    @Test
    fun aFernAnsweredOkIsNotAskedAgainToday() {
        val fern = plant("Asparagus fern", "indoor-moisture-loving", daysAgo = 3)
        compose.setContent { OvergrownTheme { TodayScreen(onPlant = {}, onAdd = {}, onPlaces = {}, onSettings = {}) } }
        compose.waitUntil(15_000) { asked() }
        compose.onNodeWithText(s(R.string.answer_ok)).performScrollTo().performClick()
        compose.waitUntil(10_000) { checkIns(fern).size == 1 }
        assertEquals("OK", checkIns(fern).single().moisture)
        compose.waitUntil(10_000) { !asked() }
    }
}
