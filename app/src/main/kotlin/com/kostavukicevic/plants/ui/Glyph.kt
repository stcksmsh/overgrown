// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import com.kostavukicevic.plants.R
import com.kostavukicevic.plants.data.PlantEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The six care-profile glyphs of DESIGN.md section 5. */
enum class GlyphKind(@DrawableRes val drawable: Int) {
    Conifer(R.drawable.glyph_conifer),
    Succulent(R.drawable.glyph_succulent),
    Leafy(R.drawable.glyph_leafy),
    Fern(R.drawable.glyph_fern),
    Orchid(R.drawable.glyph_orchid),
    Herb(R.drawable.glyph_herb),
}

/**
 * The glyph for a care archetype. Null or an unknown id falls back to [GlyphKind.Leafy].
 */
fun glyphFor(archetypeId: String?): GlyphKind = when (archetypeId) {
    "hardy-potted-conifer" -> GlyphKind.Conifer
    "indoor-succulent" -> GlyphKind.Succulent
    "indoor-tropical-foliage" -> GlyphKind.Leafy
    "indoor-moisture-loving" -> GlyphKind.Fern
    "indoor-epiphytic-orchid" -> GlyphKind.Orchid
    "outdoor-leafy-herb" -> GlyphKind.Herb
    else -> GlyphKind.Leafy
}

/** Draws [kind] in one flat [color], which the caller takes from the theme. */
@Composable
fun Glyph(kind: GlyphKind, color: Color, contentDescription: String?, modifier: Modifier = Modifier, size: Dp = 48.dp) {
    Icon(painterResource(kind.drawable), contentDescription, modifier.then(Modifier.size(size)), tint = color)
}

/** The shape a plant's picture is cropped to. The owner picks one; the others then go. */
enum class PictureShape {
    /** A circle the size of the glyph's spot. */
    Circle,
    /** A circle one and a half times the glyph's spot. */
    LargeCircle,
    /** A portrait oval, 3:4, as high as [LargeCircle]. */
    Oval,
}

/** The shape in use until the owner has picked one. Not a setting: screenshot tests provide the others through [LocalPictureShape]. */
internal val PICTURE_SHAPE = PictureShape.Circle

internal val LocalPictureShape = staticCompositionLocalOf { PICTURE_SHAPE }

/** The picture's size for a glyph spot of [size] in [shape]. */
internal fun pictureSize(shape: PictureShape, size: Dp): DpSize = when (shape) {
    PictureShape.Circle -> DpSize(size, size)
    PictureShape.LargeCircle -> DpSize(size * 1.5f, size * 1.5f)
    PictureShape.Oval -> DpSize(size * 1.5f * 3 / 4, size * 1.5f)
}

/** Marks a plant's glyph, so tests can tell it from its picture. */
internal const val GLYPH_TAG = "plant_glyph"

/**
 * A plant's icon: its picture, or its glyph in [color], in the same [PictureShape] footprint either way, so pictured
 * and glyph plants line up. The glyph sits on a [chip] of that shape when one is given and grows with the footprint.
 * It also shows while the picture decodes, off the main thread and just large enough for its slot, and when the
 * picture's file is gone or unreadable. [size] is the glyph's spot in the [PictureShape.Circle] shape, [glyphSize] the
 * glyph inside it. Both carry the plant's shared-element key, so either one grows into the plant screen.
 */
@Composable
internal fun PlantIcon(plant: PlantEntity, color: Color, size: Dp, glyphSize: Dp = size, chip: Color? = null) {
    val key = "plant:${plant.id}"
    val slot = pictureSize(LocalPictureShape.current, size)
    val (widthPx, heightPx) = with(LocalDensity.current) { slot.width.roundToPx() to slot.height.roundToPx() }
    val g = rememberGraph()
    val picture by produceState<ImageBitmap?>(null, plant.id, plant.pictureId, widthPx, heightPx) {
        value = if (plant.pictureId == null) null
        else withContext(Dispatchers.IO) { g.garden.pictureFile(plant)?.let { cover(it, widthPx, heightPx) } }?.asImageBitmap()
    }
    val modifier = Modifier.sharedPlant("glyph", key).size(slot)
    picture?.let { return Image(it, stringResource(R.string.photo_of_plant, plant.name), modifier.clip(OvalShape), contentScale = ContentScale.Crop) }
    // Not clipped: a glyph as large as its spot keeps its tips.
    Box(if (chip != null) modifier.background(chip, OvalShape) else modifier, contentAlignment = Alignment.Center) {
        Glyph(glyphFor(plant.archetypeId), color, contentDescription = null, Modifier.testTag(GLYPH_TAG), size = glyphSize * (slot.width / size))
    }
}

/** An oval fills its bounds; in a square it is a circle. */
private val OvalShape = GenericShape { s, _ -> addOval(Rect(0f, 0f, s.width, s.height)) }
