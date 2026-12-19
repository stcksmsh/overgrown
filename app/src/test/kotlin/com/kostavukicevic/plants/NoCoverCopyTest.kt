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
}
