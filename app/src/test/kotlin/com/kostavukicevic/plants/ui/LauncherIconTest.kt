// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.ui

import android.app.Application
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import androidx.test.core.app.ApplicationProvider
import com.dropbox.differ.SimpleImageComparator
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.captureRoboImage
import com.kostavukicevic.plants.R
import java.io.File
import kotlin.math.hypot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The launcher icon (D175) as launchers draw it, and the store's icon.png, which is made from the same drawables. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, qualifiers = "xxhdpi")
class LauncherIconTest {

    // Any changed pixel fails. Built per instance, inside the Robolectric sandbox, which Roborazzi's options need.
    private val exact = RoborazziOptions(
        compareOptions = RoborazziOptions.CompareOptions(changeThreshold = 0f, imageComparator = SimpleImageComparator(maxDistance = 0f)),
    )

    /**
     * The icon, to be drawn [px] pixels wide. A vector keeps the largest bitmap it was drawn to and shrinks it for a smaller
     * one, and drawables share that through their resources, so each size has resources of its own.
     */
    private fun icon(px: Int): AdaptiveIconDrawable {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val own = Configuration(app.resources.configuration).apply { screenWidthDp = px }
        return app.createConfigurationContext(own).getDrawable(R.mipmap.ic_launcher) as AdaptiveIconDrawable
    }

    /** The middle 72 dp of the 108 dp [layers], [px] pixels wide: what a launcher shows before it masks. */
    private fun visible(px: Int, vararg layers: Drawable): Bitmap {
        val bitmap = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        for (layer in layers) {
            layer.setBounds(-px / 4, -px / 4, px + px / 4, px + px / 4)
            layer.draw(canvas)
        }
        return bitmap
    }

    private fun masked(square: Bitmap, mask: Path): Bitmap {
        val bitmap = Bitmap.createBitmap(square.width, square.height, Bitmap.Config.ARGB_8888)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = BitmapShader(square, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP) }
        Canvas(bitmap).drawPath(mask, paint)
        return bitmap
    }

    private fun round(px: Int) = Path().apply { addCircle(px / 2f, px / 2f, px / 2f, Path.Direction.CW) }

    private fun squircle(px: Int) = Path().apply {
        val s = px.toFloat()
        moveTo(s / 2, 0f)
        cubicTo(s * .1f, 0f, 0f, s * .1f, 0f, s / 2)
        cubicTo(0f, s * .9f, s * .1f, s, s / 2, s)
        cubicTo(s * .9f, s, s, s * .9f, s, s / 2)
        cubicTo(s, s * .1f, s * .9f, 0f, s / 2, 0f)
        close()
    }

    @Test
    fun masks() {
        for (dp in SIZES) {
            val px = dp * DENSITY
            val square = visible(px, icon(px).background, icon(px).foreground)
            masked(square, round(px)).captureRoboImage("src/test/snapshots/launcher_icon_round_$dp.png", exact)
            masked(square, squircle(px)).captureRoboImage("src/test/snapshots/launcher_icon_squircle_$dp.png", exact)
        }
    }

    /** A themed icon: the launcher picks both colours from the wallpaper, here a pair of greens for each theme. */
    @Test
    fun themed() {
        for ((theme, ground, tint) in listOf(Triple("light", "#CDEBC8", "#22512A"), Triple("dark", "#2A3A2B", "#B2D8AF"))) {
            for (dp in SIZES) {
                val px = dp * DENSITY
                val silhouette = icon(px).monochrome!!.mutate().apply { setTint(Color.parseColor(tint)) }
                val square = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
                square.eraseColor(Color.parseColor(ground))
                Canvas(square).drawBitmap(visible(px, silhouette), 0f, 0f, null)
                masked(square, round(px)).captureRoboImage("src/test/snapshots/launcher_icon_monochrome_${theme}_$dp.png", exact)
            }
        }
    }

    /** Google Play wants 512 x 512 without alpha, and rounds the corners itself. */
    @Test
    fun storeIcon() {
        val drawn = visible(512, icon(512).background, icon(512).foreground).apply { setHasAlpha(false) }
        val file = File("../fastlane/metadata/android/en-US/images/icon.png")
        if (System.getProperty("roborazzi.test.record") == "true") file.outputStream().use { drawn.compress(Bitmap.CompressFormat.PNG, 100, it) }
        val stored = BitmapFactory.decodeFile(file.path)
        assertNotNull("no icon at $file", stored)
        assertFalse("icon.png has an alpha channel", stored.hasAlpha())
        assertEquals(512 to 512, stored.width to stored.height)
        assertTrue("icon.png is not the app's icon: record it again with -Proborazzi.record=true", pixels(drawn).contentEquals(pixels(stored)))
    }

    /** From the tip to under the eyes he is inside the 66 dp circle that no mask cuts, and he stands on the canvas's lower edge. */
    @Test
    fun faceIsSafeAndNoGapIsUnderHim() {
        val side = 108 * 10
        val bitmap = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
        icon(side).foreground.apply { setBounds(0, 0, side, side) }.draw(Canvas(bitmap))
        val all = pixels(bitmap)
        var eyes = 0
        for (y in 0 until EYES_END * 10) for (x in 0 until side) {
            val p = all[y * side + x]
            if (Color.alpha(p) == 0) continue
            assertTrue("($x, $y) is outside the safe circle", hypot(x + .5 - side / 2, y + .5 - side / 2) <= 330)
            if (p == Color.parseColor("#1A1E1C")) eyes++
        }
        assertTrue("the eyes are not above $EYES_END dp", eyes > 1000)
        for (x in 450 until 630) assertEquals("a gap under him at $x", 255, Color.alpha(all[(side - 1) * side + x]))
    }

    @Test
    fun heIsTheSameBorisAsInTheApp() {
        fun paths(name: String) = Regex("<path[^>]*/>").findAll(File("src/main/res/drawable/$name.xml").readText())
            .map { it.value.replace(Regex("\\s+"), " ") }.toList()
        // All but the shadow beside the pot.
        assertEquals(paths("boris_front").filterNot { "#D8D8D2" in it }, paths("ic_launcher_foreground"))
    }

    private fun pixels(b: Bitmap) = IntArray(b.width * b.height).also { b.getPixels(it, 0, b.width, 0, 0, b.width, b.height) }

    private companion object {
        val SIZES = listOf(48, 192)

        /** Pixels per dp at xxhdpi, as on most phones. */
        const val DENSITY = 3

        /** The eyes end just above this many dp from the canvas's top. */
        const val EYES_END = 66
    }
}
