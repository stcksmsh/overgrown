// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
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

/** How a plant's own photo stands in for its glyph. The owner picks one of the two; the other then goes. */
enum class PictureLook {
    /** The photo cropped round in the glyph's spot. */
    Round,
    /** The photo as a strip across the top of the card. */
    Strip,
}

/** The look in use until the owner has picked one. Not a setting: screenshot tests provide the other through [LocalPictureLook]. */
val PICTURE_LOOK = PictureLook.Round

internal val LocalPictureLook = staticCompositionLocalOf { PICTURE_LOOK }

/** Marks the glyph wherever a picture could stand in its place, so tests can tell the two apart. */
internal const val GLYPH_TAG = "plant_glyph"

/** A plant's picture: none, so its glyph shows; still being decoded; or ready. */
internal sealed interface Picture {
    data object None : Picture
    data object Loading : Picture
    class Ready(val bitmap: ImageBitmap) : Picture
}

/**
 * The plant's picture decoded off the main thread, just large enough for its slot in the current look: a [round]
 * circle, or a strip as wide as the window and [stripHeight] high. [Picture.None] when the plant has no picture or
 * its file is gone or unreadable, so the glyph shows.
 */
@Composable
internal fun rememberPicture(plant: PlantEntity, round: Dp, stripHeight: Dp): Picture {
    if (plant.pictureId == null) return Picture.None
    val density = LocalDensity.current
    val (widthPx, heightPx) = when (LocalPictureLook.current) {
        PictureLook.Round -> with(density) { round.roundToPx() to round.roundToPx() }
        PictureLook.Strip -> LocalWindowInfo.current.containerSize.width to with(density) { stripHeight.roundToPx() }
    }
    val g = rememberGraph()
    val picture by produceState<Picture>(Picture.Loading, plant.id, plant.pictureId, widthPx, heightPx) {
        value = withContext(Dispatchers.IO) { g.garden.pictureFile(plant)?.let { cover(it, widthPx, heightPx) } }
            ?.let { Picture.Ready(it.asImageBitmap()) } ?: Picture.None
    }
    return picture
}

/**
 * The glyph's spot: the glyph, drawn by [glyph] with the modifier it is given, or in the round look the picture
 * cropped to a [size] circle. In the strip look a picture is drawn by [PictureStrip] and the spot stays empty.
 * [key] is the plant's shared-element key, so either one grows into the plant screen.
 */
@Composable
internal fun PlantMark(picture: Picture, name: String, key: String, size: Dp, glyph: @Composable (Modifier) -> Unit) {
    when {
        picture is Picture.None -> glyph(Modifier.sharedPlant("glyph", key).testTag(GLYPH_TAG))
        LocalPictureLook.current == PictureLook.Strip -> Unit
        picture is Picture.Ready -> Image(
            picture.bitmap,
            stringResource(R.string.photo_of_plant, name),
            Modifier.sharedPlant("glyph", key).size(size).clip(CircleShape),
            contentScale = ContentScale.Crop,
        )
        // Held at its size while decoding, so the card does not move when the picture lands.
        else -> Spacer(Modifier.size(size))
    }
}

/** In the strip look, the plant's picture across the top of its card, [height] high; nothing otherwise. */
@Composable
internal fun PictureStrip(picture: Picture, name: String, key: String, height: Dp) {
    if (LocalPictureLook.current != PictureLook.Strip) return
    when (picture) {
        is Picture.Ready -> Image(
            picture.bitmap,
            stringResource(R.string.photo_of_plant, name),
            Modifier.sharedPlant("glyph", key).fillMaxWidth().height(height),
            contentScale = ContentScale.Crop,
        )
        Picture.Loading -> Spacer(Modifier.fillMaxWidth().height(height))
        Picture.None -> Unit
    }
}
