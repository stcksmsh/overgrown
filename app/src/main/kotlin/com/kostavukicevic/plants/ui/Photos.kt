// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.util.LruCache
import androidx.core.content.FileProvider
import kotlinx.datetime.LocalDate
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import kotlin.math.roundToInt

/** Above this a photo is downscaled before it is stored; below it is kept byte for byte. */
private const val MAX_STORED_BYTES = 4 * 1024 * 1024
private const val DOWNSCALED_LONG_SIDE_PX = 3000

/** The camera app writes here, through the FileProvider declared in the manifest; the photo is then copied into the photo directory. */
fun cameraTarget(context: Context): Pair<File, Uri> {
    val file = File(context.cacheDir, "camera/capture.jpg")
    file.parentFile?.mkdirs()
    file.delete()
    return file to FileProvider.getUriForFile(context, "${context.packageName}.photos", file)
}

/** The day the photo was taken, from its EXIF data, if it has one. */
fun takenOn(bytes: ByteArray): LocalDate? {
    val exif = exif(ByteArrayInputStream(bytes)) ?: return null
    val stamp = exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL) ?: exif.getAttribute(ExifInterface.TAG_DATETIME) ?: return null
    // "yyyy:MM:dd HH:mm:ss"; a malformed stamp means the day is unknown and the caller uses today.
    return try {
        LocalDate.parse(stamp.take(10).replace(':', '-'))
    } catch (_: IllegalArgumentException) {
        null
    }
}

/** EXIF is optional: an image without readable EXIF has no date and no rotation. */
private fun exif(input: InputStream): ExifInterface? = try {
    ExifInterface(input)
} catch (_: IOException) {
    null
}

/**
 * The bytes to store: unchanged up to [MAX_STORED_BYTES], else a JPEG with its long side at most
 * [DOWNSCALED_LONG_SIDE_PX], turned upright (re-encoding drops the EXIF orientation).
 * Can throw [OutOfMemoryError] on a huge image; the caller reports it.
 */
fun forStorage(bytes: ByteArray): ByteArray {
    if (bytes.size <= MAX_STORED_BYTES) return bytes
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    if (bounds.outWidth <= 0) return bytes // not decodable here: keep it as it is
    val options = BitmapFactory.Options().apply { inSampleSize = sampleFor(bounds, DOWNSCALED_LONG_SIDE_PX) }
    val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options) ?: return bytes
    val upright = scaleUpright(decoded, DOWNSCALED_LONG_SIDE_PX, orientation(ByteArrayInputStream(bytes)))
    return ByteArrayOutputStream().also { upright.compress(Bitmap.CompressFormat.JPEG, 90, it) }.toByteArray()
}

/**
 * Decoded photos kept in memory by file and long side, so the card, the round picture and the viewer each decode a
 * photo once while it is in use, and the viewer can draw one already decoded in its first frame. Bounded in bytes.
 * A stored photo's file is named once and never rewritten, so an entry cannot go stale; one for a deleted photo ages out.
 * Cached bitmaps are shared and so are never recycled.
 */
internal class PhotoCache(maxBytes: Int, private val decode: (File, Int) -> Bitmap?) {
    // The largest decode kept for each file, maintained where entries change so that reading it copies nothing: the
    // viewer asks while composing. Every change to [entries] happens under this object's lock, as does every read.
    private val largestByFile = HashMap<String, Bitmap>()

    private val entries = object : LruCache<Pair<String, Int>, Bitmap>(maxBytes) {
        override fun sizeOf(key: Pair<String, Int>, value: Bitmap) = value.allocationByteCount

        override fun entryRemoved(evicted: Boolean, key: Pair<String, Int>, oldValue: Bitmap, newValue: Bitmap?) = refresh(key.first)
    }

    private fun refresh(path: String) {
        val largest = entries.snapshot().filterKeys { it.first == path }.values.maxByOrNull { it.width.toLong() * it.height }
        if (largest == null) largestByFile.remove(path) else largestByFile[path] = largest
    }

    /** The photo decoded at [longSidePx], from memory when it is there; null if the file is gone or unreadable. */
    fun get(file: File, longSidePx: Int): Bitmap? {
        val key = file.path to longSidePx
        return entries.get(key) ?: decode(file, longSidePx)?.also {
            synchronized(this) {
                entries.put(key, it)
                refresh(file.path)
            }
        }
    }

    /** The largest decode of [file] in memory, at any long side, without decoding; null if there is none. */
    fun largest(file: File): Bitmap? = synchronized(this) { largestByFile[file.path] }
}

/** An eighth of the heap, the usual share for an image cache, so photos never crowd out the rest of the app. */
internal val photoCache = PhotoCache((Runtime.getRuntime().maxMemory() / 8).coerceAtMost(Int.MAX_VALUE.toLong()).toInt(), ::decodeThumbnail)

/** A small upright bitmap of the stored photo, its long side at most [longSidePx]; null if the file is gone or unreadable. */
fun thumbnail(file: File, longSidePx: Int): Bitmap? = photoCache.get(file, longSidePx)

private fun decodeThumbnail(file: File, longSidePx: Int): Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.path, bounds)
    if (bounds.outWidth <= 0) return null
    val options = BitmapFactory.Options().apply {
        inSampleSize = sampleFor(bounds, longSidePx)
        inPreferredConfig = Bitmap.Config.RGB_565 // half the memory; photos have no transparency
    }
    val decoded = BitmapFactory.decodeFile(file.path, options) ?: return null
    return scaleUpright(decoded, longSidePx, file.inputStream().use { orientation(it) })
}

/**
 * The stored photo decoded just large enough to cover a [widthPx] by [heightPx] slot when cropped to it, upright;
 * null if the file is gone or unreadable. Its shorter side reaches the slot's longer one, so the crop never scales
 * up whichever way the photo is turned.
 */
fun cover(file: File, widthPx: Int, heightPx: Int): Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.path, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    // A panorama would otherwise be decoded many times wider than any slot.
    val ratio = minOf(MAX_COVER_RATIO, maxOf(bounds.outWidth, bounds.outHeight).toFloat() / minOf(bounds.outWidth, bounds.outHeight))
    return thumbnail(file, (maxOf(widthPx, heightPx) * ratio).roundToInt())
}

private const val MAX_COVER_RATIO = 3f

/** The largest power of two that keeps the decoded long side at or above [longSidePx]: the cheap part of the scaling. */
private fun sampleFor(bounds: BitmapFactory.Options, longSidePx: Int): Int {
    val longSide = maxOf(bounds.outWidth, bounds.outHeight)
    var sample = 1
    while (longSide / (sample * 2) >= longSidePx) sample *= 2
    return sample
}

private fun orientation(input: InputStream): Int =
    exif(input)?.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL) ?: ExifInterface.ORIENTATION_NORMAL

/** Scales down to [longSidePx] and rotates upright in one pass, so at most one more bitmap is made; the input is recycled. */
private fun scaleUpright(bitmap: Bitmap, longSidePx: Int, orientation: Int): Bitmap {
    val degrees = when (orientation) {
        ExifInterface.ORIENTATION_ROTATE_90 -> 90f
        ExifInterface.ORIENTATION_ROTATE_180 -> 180f
        ExifInterface.ORIENTATION_ROTATE_270 -> 270f
        else -> 0f
    }
    val scale = minOf(1f, longSidePx.toFloat() / maxOf(bitmap.width, bitmap.height))
    if (degrees == 0f && scale == 1f) return bitmap
    val matrix = Matrix().apply { postScale(scale, scale); postRotate(degrees) }
    val result = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    if (result !== bitmap) bitmap.recycle()
    return result
}
