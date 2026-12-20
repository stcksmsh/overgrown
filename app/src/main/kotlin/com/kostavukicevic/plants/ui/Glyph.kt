// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.kostavukicevic.plants.R
import com.kostavukicevic.plants.data.PlantEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The care-profile glyphs of DESIGN.md section 5: one per archetype. */
enum class GlyphKind(@DrawableRes val drawable: Int) {
    Conifer(R.drawable.glyph_conifer),
    Succulent(R.drawable.glyph_succulent),
    Leafy(R.drawable.glyph_leafy),
    Fern(R.drawable.glyph_fern),
    Orchid(R.drawable.glyph_orchid),
    Herb(R.drawable.glyph_herb),
    Flower(R.drawable.glyph_flower),
    Geranium(R.drawable.glyph_geranium),
    Fruit(R.drawable.glyph_fruit),
    Sprig(R.drawable.glyph_sprig),
    Shrub(R.drawable.glyph_shrub),
    Perennial(R.drawable.glyph_perennial),
    Tree(R.drawable.glyph_tree),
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
    "outdoor-annual-bedding" -> GlyphKind.Flower
    "outdoor-tender-perennial" -> GlyphKind.Geranium
    "outdoor-fruiting-vegetable" -> GlyphKind.Fruit
    "outdoor-mediterranean-shrub" -> GlyphKind.Sprig
    "outdoor-hardy-flowering-shrub" -> GlyphKind.Shrub
    "outdoor-hardy-herbaceous-perennial" -> GlyphKind.Perennial
    "outdoor-tender-evergreen" -> GlyphKind.Tree
    else -> GlyphKind.Leafy
}

/** Draws [kind] in one flat [color], which the caller takes from the theme. */
@Composable
fun Glyph(kind: GlyphKind, color: Color, contentDescription: String?, modifier: Modifier = Modifier, size: Dp = 48.dp) {
    Icon(painterResource(kind.drawable), contentDescription, modifier.then(Modifier.size(size)), tint = color)
}

/** Marks a plant's glyph, so tests can tell it from its picture. */
internal const val GLYPH_TAG = "plant_glyph"

/**
 * A plant's icon: its picture cropped to a circle the size of the glyph's spot, or its glyph in [color], so pictured
 * and glyph plants share one footprint. The glyph sits on a circle [chip] when one is given. It also shows while the
 * picture decodes, off the main thread and just large enough for its spot, and when the picture's file is gone or
 * unreadable. [size] is the spot, [glyphSize] the glyph inside it. Both carry the plant's shared-element key, so
 * either one grows into the plant screen.
 */
@Composable
internal fun PlantIcon(plant: PlantEntity, color: Color, size: Dp, glyphSize: Dp = size, chip: Color? = null) {
    val key = "plant:${plant.id}"
    val px = with(LocalDensity.current) { size.roundToPx() }
    val g = rememberGraph()
    val picture by produceState<ImageBitmap?>(null, plant.id, plant.pictureId, px) {
        value = if (plant.pictureId == null) null
        else withContext(Dispatchers.IO) { g.garden.pictureFile(plant)?.let { cover(it, px, px) } }?.asImageBitmap()
    }
    val modifier = Modifier.sharedPlant("glyph", key).size(size)
    picture?.let { return Image(it, stringResource(R.string.photo_of_plant, plant.name), modifier.clip(CircleShape), contentScale = ContentScale.Crop) }
    // Not clipped: a glyph as large as its spot keeps its tips.
    Box(if (chip != null) modifier.background(chip, CircleShape) else modifier, contentAlignment = Alignment.Center) {
        Glyph(glyphFor(plant.archetypeId), color, contentDescription = null, Modifier.testTag(GLYPH_TAG), size = glyphSize)
    }
}
