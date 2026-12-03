// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.FixMethodOrder
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.MethodSorters
import org.robolectric.RobolectricTestRunner
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

/** Work a test starts in the app scope ends with that test, so it cannot touch a torn-down context in the next one. */
@RunWith(RobolectricTestRunner::class)
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
class AppScopeTest {

    private val app: OvergrownApp = ApplicationProvider.getApplicationContext()

    @Test
    fun a_endsWithWorkStillRunningInTheAppScope() {
        app.graph.scope.launch {
            delay(1.seconds)
            app.getSharedPreferences("app_scope_test", Context.MODE_PRIVATE).edit().putBoolean("written", true).commit()
            leakedWorkFinished = true
        }
    }

    @Test
    fun b_startsAfterThatWorkFinished() {
        assertTrue("work the previous test left in the app scope was still running when this test started", leakedWorkFinished)
    }

    @Test
    fun c_workThatNeverFinishesFailsWithAClearMessage() {
        app.graph.scope.launch { awaitCancellation() }
        val e = assertThrows(IllegalStateException::class.java) { app.graph.finishWork(100.milliseconds) }
        assertTrue(e.message!!, e.message!!.contains("still running"))
    }

    companion object {
        // Static, so it outlives the application Robolectric makes for each test.
        @Volatile var leakedWorkFinished = false
    }
}
