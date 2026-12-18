// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.ui

import android.content.res.Resources
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import com.kostavukicevic.plants.R
import com.kostavukicevic.plants.Texts
import com.kostavukicevic.plants.data.PhotoEntity
import com.kostavukicevic.plants.ui.theme.Spacing
import com.kostavukicevic.plants.ui.theme.Type
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.datetime.LocalDate
import java.io.File

internal const val PHOTO_VIEWER_TAG = "photo_viewer"

/**
 * The long side, in px, a photo is decoded at for the full-screen viewer: the screen's longer side, so a photo turned
 * either way fills it at full sharpness and no larger.
 */
internal fun viewerLongSidePx(res: Resources): Int = maxOf(res.displayMetrics.widthPixels, res.displayMetrics.heightPixels)

/**
 * The plant's photos full screen on black, newest first, one per page, swiped left and right. Opens at [startId];
 * [onUse] is offered for a photo that shows and is not already the plant's [pictureId]. Closes by itself once no
 * photo is left. [insets] keeps the controls clear of the system bars while the photo fills the screen.
 */
@Composable
internal fun PhotoViewer(
    photos: List<PhotoEntity>,
    startId: Long,
    pictureId: Long?,
    file: (PhotoEntity) -> File,
    onUse: (PhotoEntity) -> Unit,
    onDelete: (PhotoEntity) -> Unit,
    onClose: () -> Unit,
    insets: PaddingValues = PaddingValues(),
) {
    BackHandler(enabled = LocalScreenIsTop.current, onBack = onClose)
    LaunchedEffect(photos.isEmpty()) { if (photos.isEmpty()) onClose() }
    if (photos.isEmpty()) return
    val pager = rememberPagerState(initialPage = photos.indexOfFirst { it.id == startId }.coerceAtLeast(0)) { photos.size }
    val longSidePx = viewerLongSidePx(LocalResources.current)
    Box(Modifier.fillMaxSize().background(Color.Black).testTag(PHOTO_VIEWER_TAG)) {
        // One neighbour each side is composed, and so decoded, ahead of a swipe; pages further away are let go.
        HorizontalPager(pager, Modifier.fillMaxSize(), beyondViewportPageCount = 1, key = { photos[it].id }) { page ->
            ViewerPage(photos[page], file, longSidePx)
        }
        // A deleted page shifts the list under the pager, which may be left past the end.
        val shown = photos[pager.currentPage.coerceAtMost(photos.lastIndex)]
        val date = Texts.date(LocalContext.current, LocalDate.parse(shown.date))
        Column(Modifier.fillMaxSize().padding(insets).padding(Spacing.grid * 2), verticalArrangement = Arrangement.SpaceBetween) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Text(date, style = Type.label, color = Color.White)
                TextButton(onClick = onClose, Modifier.heightIn(min = Spacing.minTouchTarget)) {
                    Text(stringResource(R.string.close), style = Type.label, color = Color.White)
                }
            }
            // Wraps at large text in a narrow window instead of squeezing the labels.
            FlowRow(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(Spacing.grid * 2, Alignment.End),
                verticalArrangement = Arrangement.spacedBy(Spacing.grid * 2),
            ) {
                if (shown.id != pictureId) SecondaryButton(stringResource(R.string.photo_use), onClick = { onUse(shown) })
                DeleteButton({ onDelete(shown) }, label = stringResource(R.string.photo_delete))
            }
        }
    }
}

@Composable
private fun ViewerPage(photo: PhotoEntity, file: (PhotoEntity) -> File, longSidePx: Int) {
    val description = stringResource(R.string.photo_description, Texts.date(LocalContext.current, LocalDate.parse(photo.date)))
    val decoded by produceState<Decoded?>(null, photo.file, longSidePx) {
        value = withContext(Dispatchers.IO) {
            val f = file(photo)
            val bitmap = try {
                thumbnail(f, longSidePx)?.asImageBitmap()
            } catch (_: OutOfMemoryError) {
                null
            }
            Decoded(bitmap, present = f.isFile)
        }
    }
    // The date is read for the decoded photo and for the placeholder alike; a page still decoding has no description.
    val d = decoded
    Box(Modifier.fillMaxSize().then(if (d != null) Modifier.semantics { contentDescription = description } else Modifier), contentAlignment = Alignment.Center) {
        if (d == null) return@Box
        if (d.bitmap != null) {
            Image(d.bitmap, contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
        } else {
            // A backup restore brings the rows back but not the files, which are left out of backups.
            Text(
                stringResource(if (d.present) R.string.photo_unreadable else R.string.photo_missing),
                Modifier.padding(Spacing.screen),
                style = Type.secondary,
                color = Color.White,
                textAlign = TextAlign.Center,
            )
        }
    }
}

private class Decoded(val bitmap: ImageBitmap?, val present: Boolean)
