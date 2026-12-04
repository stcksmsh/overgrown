// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.data

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import okio.Path.Companion.toOkioPath
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SettingsTest {

    private val store = PreferenceDataStoreFactory.createWithPath {
        Files.createTempDirectory("settings-test").resolve("s.preferences_pb").toOkioPath()
    }
    private val settings = Settings(store)

    @Test
    fun aFreshInstallRemindsAtEightAndFollowsTheSystemTheme() = runTest {
        assertEquals(LocalTime(8, 0), settings.reminderTime.first())
        assertEquals(ThemeChoice.SYSTEM, settings.theme.first())
        assertFalse(settings.weighing.first())
    }

    @Test
    fun choicesAreStored() = runTest {
        settings.setReminderTime(LocalTime(7, 30))
        settings.setTheme(ThemeChoice.DARK)
        settings.setWeighing(true)
        assertEquals(LocalTime(7, 30), settings.reminderTime.first())
        assertEquals(ThemeChoice.DARK, settings.theme.first())
        assertTrue(settings.weighing.first())
    }

    @Test
    fun weighingFollowsDeveloperModeUntilSet() = runTest {
        settings.setDeveloperMode(true)
        assertTrue(settings.weighing.first())
        settings.setWeighing(false)
        assertFalse(settings.weighing.first())
    }

    @Test
    fun unreadableValuesReadAsDefaults() = runTest {
        store.edit {
            it[intPreferencesKey("reminder_minute")] = 24 * 60
            it[stringPreferencesKey("theme")] = "PURPLE"
        }
        assertEquals(LocalTime(8, 0), settings.reminderTime.first())
        assertEquals(ThemeChoice.SYSTEM, settings.theme.first())
    }

    /** A phone that chose a transition under D44 keeps the key; the other settings read past it (D45). */
    @Test
    fun aTransitionStoredBeforeD45IsIgnored() = runTest {
        store.edit { it[stringPreferencesKey("transition")] = "FADE" }
        settings.setTheme(ThemeChoice.DARK)
        assertEquals(LocalTime(8, 0), settings.reminderTime.first())
        assertEquals(ThemeChoice.DARK, settings.theme.first())
        assertFalse(settings.weighing.first())
    }

    @Test
    fun borisIsTheVoiceUntilTurnedOff() = runTest {
        assertTrue(settings.borisVoice.first())
        settings.setBorisVoice(false)
        assertFalse(settings.borisVoice.first())
    }

    /** A restart is a new DataStore over the same file, after the old one has closed. */
    @Test
    fun thePlainVoiceSurvivesARestart() = runTest {
        val file = Files.createTempDirectory("voice-test").resolve("s.preferences_pb")
        val firstRun = Job()
        val before = Settings(PreferenceDataStoreFactory.createWithPath(scope = CoroutineScope(Dispatchers.IO + firstRun)) { file.toOkioPath() })
        before.setBorisVoice(false)
        firstRun.cancelAndJoin()
        val after = Settings(PreferenceDataStoreFactory.createWithPath(scope = CoroutineScope(Dispatchers.IO + Job())) { file.toOkioPath() })
        assertFalse(after.borisVoice.first())
    }

    @Test
    fun aTripIsStoredAsTwoLocalDatesAndANewOneReplacesIt() = runTest {
        assertNull(settings.away.first())
        settings.setAway(AwayPeriod(LocalDate(2026, 12, 4), LocalDate(2026, 12, 7)))
        assertEquals(AwayPeriod(LocalDate(2026, 12, 4), LocalDate(2026, 12, 7)), settings.away.first())
        settings.setAway(AwayPeriod(LocalDate(2026, 12, 5), LocalDate(2026, 12, 6)))
        assertEquals(AwayPeriod(LocalDate(2026, 12, 5), LocalDate(2026, 12, 6)), settings.away.first())
        settings.clearAway()
        assertNull(settings.away.first())
    }

    @Test
    fun ticksStayWithTheirTripAndGoWithIt() = runTest {
        settings.setAway(AwayPeriod(LocalDate(2026, 12, 4), LocalDate(2026, 12, 7)))
        settings.tickAway("water-1")
        settings.tickAway("water-1")
        settings.tickAway("protect-COLD-2")
        assertEquals(setOf("water-1", "protect-COLD-2"), settings.awayTicks.first())
        settings.tickAway(tickedOn("water-3", LocalDate(2026, 12, 3)))
        settings.untickAway("water-3")
        settings.untickAway("protect-COLD-2")
        assertEquals(setOf("water-1"), settings.awayTicks.first())
        settings.setAway(AwayPeriod(LocalDate(2026, 12, 5), LocalDate(2026, 12, 6)))
        assertEquals(emptySet(), settings.awayTicks.first())
        settings.tickAway("water-1")
        settings.clearAway()
        assertEquals(emptySet(), settings.awayTicks.first())
    }

    @Test
    fun anUnreadableTripReadsAsNone() = runTest {
        store.edit {
            it[stringPreferencesKey("away_leave")] = "2026-12-07"
            it[stringPreferencesKey("away_back")] = "2026-12-04"
        }
        assertNull(settings.away.first())
        store.edit { it[stringPreferencesKey("away_back")] = "Monday" }
        assertNull(settings.away.first())
    }

    @Test
    fun aTripPausesFromItsLeaveDayUntilTheMorningItEnds() {
        val trip = AwayPeriod(LocalDate(2026, 12, 4), LocalDate(2026, 12, 7))
        assertFalse(trip.pauses(LocalDate(2026, 12, 3)))
        assertTrue(trip.pauses(LocalDate(2026, 12, 4)))
        assertTrue(trip.pauses(LocalDate(2026, 12, 6)))
        assertFalse(trip.pauses(LocalDate(2026, 12, 7)))
    }
}
