// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.ui

import android.graphics.Bitmap
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** The in-memory photo cache: one decode per file and size, bounded in bytes. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PhotoCacheTest {

    private var decodes = 0

    /** A square RGB_565 bitmap the requested side long, two bytes a pixel: 100 px is 20 000 bytes. */
    private fun cache(maxBytes: Int) = PhotoCache(maxBytes) { _, side ->
        decodes++
        Bitmap.createBitmap(side, side, Bitmap.Config.RGB_565)
    }

    private val a = File("photos/a.jpg")
    private val b = File("photos/b.jpg")
    private val c = File("photos/c.jpg")

    @Test
    fun theSameFileAndSizeIsDecodedOnce() {
        val cache = cache(1_000_000)
        val first = cache.get(a, 100)
        assertSame(first, cache.get(a, 100))
        assertEquals(1, decodes)
        assertSame(first, cache.largest(a))
    }

    @Test
    fun differentSizesAreSeparateEntries() {
        val cache = cache(1_000_000)
        val big = cache.get(a, 100)
        val small = cache.get(a, 50)
        assertEquals(2, decodes)
        assertEquals(50, small!!.width)
        assertSame(small, cache.get(a, 50))
        assertSame(big, cache.get(a, 100))
        assertEquals(2, decodes)
        // The viewer's preview is the largest decode there is.
        assertSame(big, cache.largest(a))
        assertNull(cache.largest(b))
    }

    @Test
    fun entriesAreEvictedByByteSize() {
        assertEquals(20_000, Bitmap.createBitmap(100, 100, Bitmap.Config.RGB_565).allocationByteCount)
        // Room for two 100 px decodes, not three.
        val cache = cache(50_000)
        cache.get(a, 100)
        cache.get(b, 100)
        cache.get(c, 100)
        assertNull(cache.largest(a))
        assertNotNull(cache.largest(b))
        assertNotNull(cache.largest(c))
        cache.get(a, 100)
        assertEquals(4, decodes)
        // One decode larger than the whole cache is not kept at all.
        cache.get(a, 200)
        cache.get(a, 200)
        assertEquals(6, decodes)
    }

    @Test
    fun theLargestFallsBackToASmallerDecodeWhenTheLargestIsEvicted() {
        // Room for a 100 px decode and a 50 px one (20 000 + 5 000 bytes), not a second 50 px one on top.
        val cache = cache(26_000)
        val big = cache.get(a, 100)
        val small = cache.get(a, 50)
        assertSame(big, cache.largest(a))
        // The least recently used entry, the large one, goes.
        cache.get(b, 50)
        assertSame(small, cache.largest(a))
        assertNotNull(cache.largest(b))
    }

    @Test
    fun aFailedDecodeIsNotKept() {
        var calls = 0
        val cache = PhotoCache(1_000_000) { _, _ ->
            calls++
            null
        }
        assertNull(cache.get(a, 100))
        assertNull(cache.get(a, 100))
        assertEquals(2, calls)
        assertNull(cache.largest(a))
    }
}
