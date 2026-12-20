// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants

import android.app.Application
import android.content.res.Resources
import android.provider.Settings
import androidx.test.core.app.ApplicationProvider
import com.kostavukicevic.plants.caredb.CommonName
import com.kostavukicevic.plants.ui.City
import com.kostavukicevic.plants.ui.MassChange
import com.kostavukicevic.plants.ui.WizardState
import com.kostavukicevic.plants.ui.commonName
import com.kostavukicevic.plants.ui.massChangeSpoken
import com.kostavukicevic.plants.ui.massChangeText
import com.kostavukicevic.plants.ui.oneDecimal
import kotlin.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Locale
import java.util.TimeZone

/**
 * Times, decimals, lists and joins follow the app's locale and the phone's 12/24-hour setting. English reads as
 * before; German (no translation yet, so English words) takes its decimal comma from the configuration.
 */
@RunWith(RobolectricTestRunner::class)
class LocaleFormatTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()

    private val at = Instant.parse("2026-11-23T15:05:00Z")

    private fun dateTimeIn(clock: String): String {
        val zone = TimeZone.getDefault()
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
        try {
            Settings.System.putString(app.contentResolver, Settings.System.TIME_12_24, clock)
            return Texts.dateTime(app, at)
        } finally {
            TimeZone.setDefault(zone)
        }
    }

    @Test @Config(qualifiers = "en")
    fun timeIs24HourAsBeforeWhenThePhoneIs() = assertEquals("23 Nov 15:05", dateTimeIn("24"))

    @Test @Config(qualifiers = "en")
    fun timeIs12HourWhenThePhoneIs() {
        val line = dateTimeIn("12")
        assertTrue(line, Regex("23 Nov 3:05[\u00A0\u202F]PM").matches(line))
    }

    /** A weighing line is "time: mass"; the time, with its AM or PM, is one unbreakable word, so the colon never starts a line. */
    @Test @Config(qualifiers = "en")
    fun theTimeOfADateTimeNeverBreaks() {
        for (clock in listOf("12", "24")) {
            val time = dateTimeIn(clock).removePrefix("23 Nov ")
            assertTrue("$clock: $time", ' ' !in time)
        }
    }

    @Test @Config(qualifiers = "de")
    fun germanTimeIs24Hour() = assertTrue(dateTimeIn("24").endsWith(" 15:05"))

    @Test @Config(qualifiers = "en")
    fun englishTenthsKeepTheDot() {
        assertEquals("4.5 °C", Texts.low(app, 4.5))
        assertEquals("\u22122.5 °C", Texts.low(app, -2.5))
    }

    @Test @Config(qualifiers = "de")
    fun germanTenthsTakeAComma() {
        assertEquals("4,5 °C", Texts.low(app, 4.5))
        assertEquals("\u22122,5 °C", Texts.low(app, -2.5))
        assertEquals("0,0 °C", Texts.low(app, -0.01))
    }

    @Test
    fun wizardDecimalFollowsTheLocale() {
        assertEquals("2.5", oneDecimal(2.5))
        assertEquals("2.5", oneDecimal(2.5, Locale.ENGLISH))
        assertEquals("2,5", oneDecimal(2.5, Locale.GERMAN))
        assertEquals("3", oneDecimal(3.04, Locale.GERMAN))
    }

    @Test @Config(qualifiers = "en")
    fun englishGramsAsBefore() {
        assertEquals("\u22123\u00A0g, \u22121.5\u00A0g/day", massChangeText(app, MassChange(-3.0, -1.5)))
        assertEquals("3 grams less, 1.5 grams a day", massChangeSpoken(app, MassChange(-3.0, -1.5)))
    }

    @Test @Config(qualifiers = "de")
    fun germanGramsTakeAComma() {
        assertEquals("\u22123\u00A0g, \u22121,5\u00A0g/day", massChangeText(app, MassChange(-3.0, -1.5)))
        assertEquals("3 grams less, 1,5 grams a day", massChangeSpoken(app, MassChange(-3.0, -1.5)))
        assertEquals("+2,5\u00A0g", massChangeText(app, MassChange(2.5, null)))
    }

    /** Resources whose list pair is "|", so a join that bypasses [R.string.list_pair] shows. */
    private fun barPairResources() = object : Resources(app.resources.assets, app.resources.displayMetrics, app.resources.configuration) {
        override fun getString(id: Int, vararg formatArgs: Any?): String =
            if (id == R.string.list_pair) "${formatArgs[0]}|${formatArgs[1]}" else app.resources.getString(id, *formatArgs)
    }

    @Test @Config(qualifiers = "en")
    fun listsJoinThroughListPair() {
        assertEquals("Balcony, Kitchen, Hall", Texts.joined(app.resources, listOf("Balcony", "Kitchen", "Hall")))
        assertEquals("Balcony|Kitchen|Hall", Texts.joined(barPairResources(), listOf("Balcony", "Kitchen", "Hall")))
        assertEquals("Balcony", Texts.joined(app.resources, listOf("Balcony")))
        assertEquals("", Texts.joined(app.resources, emptyList()))
    }

    @Test @Config(qualifiers = "en")
    fun aWeighingKeepsItsMassWithItsUnit() {
        assertEquals("23 Nov: 1177.0\u00A0g watered", app.getString(R.string.calibration_entry, "23 Nov", "1177.0", "watered"))
    }

    @Test @Config(qualifiers = "en")
    fun cityLabelComesFromItsResource() {
        val pair = app.getString(R.string.wizard_city_country)
        assertEquals("Belgrade, Serbia", City("Belgrade", "Serbia", 44.82, 20.47).label(pair))
        assertEquals("Belgrade, Serbia", City("Belgrade", "Serbia", 44.82, 20.47).label())
        assertEquals("Belgrade", City("Belgrade", "", 44.82, 20.47).label(pair))
    }

    @Test @Config(qualifiers = "de")
    fun germanCoordinatesStayAscii() {
        val st = WizardState("")
        st.useLocation(
            44.81234, 20.46789, emptyList(), app.getString(R.string.wizard_city_far),
            app.getString(R.string.wizard_city_country), app.getString(R.string.wizard_coordinates),
        )
        assertEquals("44.81, 20.47", st.cityPicked)
        assertEquals("44.81", st.lat)
        assertEquals("20.47", st.lon)
    }

    @Test
    fun commonNameTakesTheAppLanguageFirst() {
        val names = mapOf(
            "en" to listOf(CommonName("Snake plant", "a")),
            "de" to listOf(CommonName("Bogenhanf", "b")),
        )
        assertEquals("Bogenhanf", commonName(names, "Dracaena trifasciata", "de"))
        assertEquals("Snake plant", commonName(names, "Dracaena trifasciata", "en"))
        assertEquals("Snake plant", commonName(names, "Dracaena trifasciata", "sr"))
        assertEquals("Dracaena trifasciata", commonName(emptyMap(), "Dracaena trifasciata", "de"))
    }
}
