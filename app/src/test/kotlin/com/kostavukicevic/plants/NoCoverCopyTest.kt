// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Test

/** A Covered action is not in V1, so no English string offers covering as the alternative to bringing a plant in. */
class NoCoverCopyTest {
    @Test
    fun noEnglishStringSaysOrCover() {
        val hits = File("src/main/res/values").listFiles { f -> f.extension == "xml" }!!.flatMap { f ->
            f.readLines().filter { Regex("""<string\b""").containsMatchIn(it) && "or cover" in it.lowercase() }.map { "${f.name}: ${it.trim()}" }
        }
        assertEquals(emptyList<String>(), hits)
    }

    /** The back-out event text, plain and Boris, says only that the plant can go back out. */
    @Test
    fun theBackOutEventTextNeverSaysUncovered() {
        val lines = File("src/main/res/values").listFiles { f -> f.extension == "xml" }!!.flatMap { f -> f.readLines() }
        val backOut = lines.filter { Regex("""<string name="event_back_out(_boris)?"""").containsMatchIn(it) }
        assertEquals(2, backOut.size)
        assertEquals(emptyList<String>(), backOut.filter { "cover" in it.lowercase() })
        assertEquals(emptyList<String>(), lines.filter { "help_step_uncover" in it })
    }
}
