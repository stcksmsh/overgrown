// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.ui

import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.VectorGroup
import androidx.compose.ui.graphics.vector.VectorPath
import androidx.compose.ui.graphics.vector.toPath
import androidx.compose.ui.res.vectorResource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class GlyphTest {
    @Test
    fun everyArchetypeHasItsGlyph() {
        assertEquals(GlyphKind.Conifer, glyphFor("hardy-potted-conifer"))
        assertEquals(GlyphKind.Succulent, glyphFor("indoor-succulent"))
        assertEquals(GlyphKind.Leafy, glyphFor("indoor-tropical-foliage"))
        assertEquals(GlyphKind.Fern, glyphFor("indoor-moisture-loving"))
        assertEquals(GlyphKind.Orchid, glyphFor("indoor-epiphytic-orchid"))
        assertEquals(GlyphKind.Herb, glyphFor("outdoor-leafy-herb"))
        assertEquals(GlyphKind.Flower, glyphFor("outdoor-annual-bedding"))
        assertEquals(GlyphKind.Geranium, glyphFor("outdoor-tender-perennial"))
        assertEquals(GlyphKind.Fruit, glyphFor("outdoor-fruiting-vegetable"))
        assertEquals(GlyphKind.Sprig, glyphFor("outdoor-mediterranean-shrub"))
        assertEquals(GlyphKind.Shrub, glyphFor("outdoor-hardy-flowering-shrub"))
        assertEquals(GlyphKind.Perennial, glyphFor("outdoor-hardy-herbaceous-perennial"))
        assertEquals(GlyphKind.Tree, glyphFor("outdoor-tender-evergreen"))
    }

    @Test
    fun nullAndUnknownFallBackToLeafy() {
        assertEquals(GlyphKind.Leafy, glyphFor(null))
        assertEquals(GlyphKind.Leafy, glyphFor("no-such-archetype"))
    }

    /** What reaches the edge of the grid is cut flat there. Measured on the shapes, so what lies outside counts too. */
    @Test
    fun everyGlyphIsWholeInsideItsGrid() {
        val app = RuntimeEnvironment.getApplication()
        val cut = GlyphKind.entries.mapNotNull { kind ->
            val image = ImageVector.vectorResource(app.theme, app.resources, kind.drawable)
            assertEquals("$kind", 48f to 48f, image.viewportWidth to image.viewportHeight)
            val drawn = shapes(image.root, Matrix())
            assertTrue("$kind draws nothing", drawn.isNotEmpty())
            drawn.filterNot { it.left > 0f && it.top > 0f && it.right < 48f && it.bottom < 48f }
                .takeIf { it.isNotEmpty() }?.let { "$kind $it" }
        }
        assertEquals(emptyList<String>(), cut)
    }

    /** The bounds of every path under [group] on the grid, a stroke with its width and caps. */
    private fun shapes(group: VectorGroup, parent: Matrix): List<RectF> {
        val at = Matrix(parent).apply {
            preTranslate(group.translationX + group.pivotX, group.translationY + group.pivotY)
            preRotate(group.rotation)
            preScale(group.scaleX, group.scaleY)
            preTranslate(-group.pivotX, -group.pivotY)
        }
        return group.flatMap { node ->
            when (node) {
                is VectorGroup -> shapes(node, at)
                is VectorPath -> listOf(bounds(node, at))
            }
        }
    }

    private fun bounds(node: VectorPath, at: Matrix): RectF {
        val outline = Path(node.pathData.toPath().asAndroidPath())
        if (node.stroke != null) {
            val pen = Paint().apply {
                style = if (node.fill != null) Paint.Style.FILL_AND_STROKE else Paint.Style.STROKE
                strokeWidth = node.strokeLineWidth
                strokeCap = if (node.strokeLineCap == StrokeCap.Round) Paint.Cap.ROUND else Paint.Cap.BUTT
                strokeJoin = if (node.strokeLineJoin == StrokeJoin.Round) Paint.Join.ROUND else Paint.Join.MITER
            }
            pen.getFillPath(Path(outline), outline)
        }
        outline.transform(at)
        return RectF().also { outline.computeBounds(it, true) }
    }
}
