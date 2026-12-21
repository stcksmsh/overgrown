// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.engine

import java.lang.reflect.Modifier
import kotlin.test.Test
import kotlin.test.assertEquals

/** A new engine input needs a case in [inputCases]. On the JVM only, because common code has no reflection. */
class InputListTest {

    /** The inputs of [type] and of the engine classes it holds. A data class's fields are its constructor's parameters. */
    private fun inputsOf(type: Class<*>): Set<String> = when {
        type.isEnum || type.packageName != Plant::class.java.packageName -> emptySet()
        type.isSealed -> type.permittedSubclasses.flatMap(::inputsOf).toSet()
        else -> type.declaredFields.filterNot { Modifier.isStatic(it.modifiers) }
            .flatMap { inputsOf(it.type) + "${type.simpleName}.${it.name}" }.toSet()
    }

    @Test
    fun everyInputHasACase() {
        assertEquals(inputsOf(Plant::class.java) + inputsOf(WeatherDay::class.java), inputCases.keys)
    }
}
