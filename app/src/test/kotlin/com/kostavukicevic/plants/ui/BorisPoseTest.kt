// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.ui

import com.kostavukicevic.plants.R
import com.kostavukicevic.plants.data.AlertKind
import com.kostavukicevic.plants.data.AlertKind.COLD
import com.kostavukicevic.plants.data.AlertKind.HEAT
import com.kostavukicevic.plants.data.AlertKind.HEAVY_RAIN
import com.kostavukicevic.plants.data.AlertKind.WATERLOGGING
import com.kostavukicevic.plants.data.AlertKind.WIND
import org.junit.Assert.assertEquals
import org.junit.Test

/** Boris's pose for the day (D149): each rule, and which rule wins when several hold. */
class BorisPoseTest {

    private val none = TodayAnswers()
    private val watered = TodayAnswers(watered = true, any = true)
    private val checked = TodayAnswers(any = true)
    private val broughtIn = TodayAnswers(broughtIn = true)

    private fun pose(alerts: Collection<AlertKind> = emptyList(), paused: Boolean = false, due: Int = 0, answers: TodayAnswers = none) =
        borisPose(alerts, paused, due, answers)

    @Test
    fun eachRuleOnItsOwn() {
        assertEquals(R.drawable.boris_cold, pose(listOf(COLD)))
        assertEquals(R.drawable.boris_brought_in, pose(answers = broughtIn))
        assertEquals(R.drawable.boris_hot, pose(listOf(HEAT)))
        assertEquals(R.drawable.boris_windy, pose(listOf(WIND)))
        assertEquals(R.drawable.boris_too_wet, pose(listOf(HEAVY_RAIN)))
        assertEquals(R.drawable.boris_too_wet, pose(listOf(WATERLOGGING)))
        assertEquals(R.drawable.boris_asleep, pose(paused = true))
        assertEquals(R.drawable.boris_thirsty, pose(due = 1))
        assertEquals(R.drawable.boris_just_watered, pose(answers = watered))
        assertEquals(R.drawable.boris_all_done, pose(answers = checked))
        assertEquals(R.drawable.boris_fine, pose())
    }

    @Test
    fun twoAlertsAtOnceFollowTheRuleOrder() {
        assertEquals(R.drawable.boris_cold, pose(listOf(HEAT, COLD)))
        assertEquals(R.drawable.boris_cold, pose(listOf(WIND, COLD, HEAVY_RAIN)))
        assertEquals(R.drawable.boris_hot, pose(listOf(WIND, HEAT)))
        assertEquals(R.drawable.boris_hot, pose(listOf(HEAVY_RAIN, HEAT)))
        assertEquals(R.drawable.boris_windy, pose(listOf(WATERLOGGING, WIND)))
    }

    @Test
    fun eachRuleBeatsTheOnesAfterIt() {
        // A cold alert still up wins over a bring-in answered today, which wins over every other alert.
        assertEquals(R.drawable.boris_cold, pose(listOf(COLD), answers = broughtIn))
        assertEquals(R.drawable.boris_brought_in, pose(listOf(HEAT, WIND, HEAVY_RAIN), answers = broughtIn))
        // An alert wins over a trip, and a trip over what is due.
        assertEquals(R.drawable.boris_too_wet, pose(listOf(WATERLOGGING), paused = true, due = 2))
        assertEquals(R.drawable.boris_asleep, pose(paused = true, due = 2, answers = watered))
        // Anything left today keeps him thirsty, whatever was answered already.
        assertEquals(R.drawable.boris_thirsty, pose(due = 1, answers = watered))
        // Watered wins over the other answers once nothing is left.
        assertEquals(R.drawable.boris_just_watered, pose(answers = TodayAnswers(watered = true, any = true)))
    }

    @Test
    fun aPoseWithoutPivotsFallsBackToTheFrontPose() {
        assertEquals(R.drawable.boris_front, drawablePose(R.drawable.ic_launcher_foreground))
        assertEquals(R.drawable.boris_cold, drawablePose(R.drawable.boris_cold))
    }
}
