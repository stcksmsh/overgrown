// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.kostavukicevic.plants.Graph
import com.kostavukicevic.plants.R
import com.kostavukicevic.plants.caredb.CareDb
import com.kostavukicevic.plants.data.PlaceEntity
import com.kostavukicevic.plants.data.PlantEntity
import com.kostavukicevic.plants.ui.WizardTest.Companion.FIXTURE_DB
import com.kostavukicevic.plants.ui.theme.OvergrownTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Before
import org.junit.Rule
import org.junit.rules.RuleChain

/** Shared setup for the add-plant wizard tests: the real screens, saving to an in-memory database. */
abstract class WizardTestSupport {

    protected val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(RegisterHostActivity()).around(compose)

    protected lateinit var g: Graph
    protected var done = false

    @Before
    fun setUp() {
        g = useTestDatabase()
    }

    protected fun s(id: Int, vararg args: Any) = compose.activity.getString(id, *args)

    protected fun start(plantId: Long? = null, db: CareDb = FIXTURE_DB) = compose.setContent {
        OvergrownTheme { AddPlantWizard(plantId, onDone = { done = true }, careDb = db) }
    }

    protected fun field(label: Int): SemanticsNodeInteraction = compose.onNode(hasSetTextAction() and hasText(s(label))).performScrollTo()

    protected fun tap(text: String) = compose.onNodeWithText(text).performScrollTo().performClick()
    protected fun tap(id: Int) = tap(s(id))

    /** The bottom buttons wait for the places to load before they are enabled. */
    protected fun press(id: Int) {
        compose.waitUntil(5_000) { compose.onAllNodes(hasText(s(id)) and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
        compose.onAllNodesWithText(s(id))[0].performClick()
    }

    protected fun assertStep(n: Int) = compose.onNodeWithContentDescription(s(R.string.wizard_progress_description, n, 4)).assertExists()

    protected fun saveAndWait() {
        press(R.string.save)
        compose.waitUntil(5_000) { done }
    }

    protected fun plants() = runBlocking { g.garden.plants.first() }
    protected fun places() = runBlocking { g.garden.places.first() }

    protected fun stored(plant: PlantEntity): Long = runBlocking {
        val room = g.garden.savePlace(PlaceEntity(name = "Room", outdoor = false, latitude = 44.8, longitude = 20.5))
        g.garden.savePlant(plant.copy(placeId = room, lightClass = "MEDIUM"))
    }

    protected fun startEditing(id: Long, name: String) {
        start(id)
        compose.waitUntil(5_000) { compose.onAllNodes(hasSetTextAction() and hasText(name)).fetchSemanticsNodes().isNotEmpty() }
    }
}
