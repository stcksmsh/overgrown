// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.ui

import androidx.compose.ui.test.junit4.ComposeTestRule
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.future.future
import java.util.concurrent.CompletableFuture

/**
 * Waits until [check] holds, reading it off the main thread. Under Robolectric the test thread is the main looper: a
 * blocking read there can wait on work only that looper runs, and then hangs the run instead of timing out.
 */
internal fun ComposeTestRule.waitUntilRead(timeoutMillis: Long = 10_000, check: suspend () -> Boolean) {
    var read: CompletableFuture<Boolean>? = null
    waitUntil(timeoutMillis) {
        val r = read ?: CoroutineScope(Dispatchers.IO).future { check() }.also { read = it }
        when {
            !r.isDone -> false
            r.get() -> true
            else -> { read = null; false }
        }
    }
}
