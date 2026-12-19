// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.ui

import android.content.res.Resources
import android.graphics.Bitmap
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
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.datetime.LocalDate
import java.io.File

internal const val PHOTO_VIEWER_TAG = "photo_viewer"
internal const val VIEWER_IMAGE_TAG = "photo_viewer_image"
internal const val VIEWER_LOADING_TAG = "photo_viewer_loading"
internal const val VIEWER_MESSAGE_TAG = "photo_viewer_message"

/** How long a page may stay empty before it shows it is loading: a decode faster than this shows no spinner at all. */
internal const val VIEWER_SPINNER_DELAY_MS = 150L

/**
 * The long side, in px, a photo is decoded at for the full-screen viewer: the screen's longer side, so a photo turned
 * either way fills it at full sharpness and no larger.
 */
internal fun viewerLongSidePx(res: Resources): Int = maxOf(res.displayMetrics.widthPixels, res.displayMetrics.heightPixels)

/**
 * The plant's photos full screen on black, newest first, one per page, swiped left and right. Opens at [startId];
 * [onUse] is offered for a photo that shows and is not already the plant's [pictureId]. Closes by itself once no
 * photo is left. [insets] keeps the controls clear of the system bars while the photo fills the screen. [decode] makes the
 * screen-size bitmap, off the main thread. [message] is shown over the page, as a failed save while it is open.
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
    message: String? = null,
    decode: (File, Int) -> Bitmap? = ::thumbnail,
) {
    BackHandler(enabled = LocalScreenIsTop.current, onBack = onClose)
    LaunchedEffect(photos.isEmpty()) { if (photos.isEmpty()) onClose() }
    if (photos.isEmpty()) return
    val pager = rememberPagerState(initialPage = photos.indexOfFirst { it.id == startId }.coerceAtLeast(0)) { photos.size }
    val longSidePx = viewerLongSidePx(LocalResources.current)
    Box(Modifier.fillMaxSize().background(Color.Black).testTag(PHOTO_VIEWER_TAG)) {
        // One neighbour each side is composed, and so decoded, ahead of a swipe; pages further away are let go.
        HorizontalPager(pager, Modifier.fillMaxSize(), beyondViewportPageCount = 1, key = { photos[it].id }) { page ->
            ViewerPage(photos[page], file, longSidePx, decode)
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
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.grid * 2)) {
                // The plant screen's own message is behind this screen-filling page, so it is repeated here.
                message?.let { Text(it, Modifier.testTag(VIEWER_MESSAGE_TAG), style = Type.secondary, color = Color.White) }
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
}

@Composable
private fun ViewerPage(photo: PhotoEntity, file: (PhotoEntity) -> File, longSidePx: Int, decode: (File, Int) -> Bitmap?) {
    val description = stringResource(R.string.photo_description, Texts.date(LocalContext.current, LocalDate.parse(photo.date)))
    val f = remember(photo.file) { file(photo) }
    // What the card or the round picture already decoded shows in the first frame, fitted the same way, so the page is
    // never black while the sharp one decodes; it is the whole photo at a smaller size, so the swap does not move it.
    val preview = remember(f) { photoCache.largest(f)?.asImageBitmap() }
    val decoded by produceState<Decoded?>(null, f, longSidePx) {
        value = withContext(Dispatchers.IO) {
            val bitmap = try {
                decode(f, longSidePx)?.asImageBitmap()
            } catch (_: OutOfMemoryError) {
                null
            }
            Decoded(bitmap, present = f.isFile)
        }
    }
    var slow by remember(f) { mutableStateOf(false) }
    LaunchedEffect(f) {
        delay(VIEWER_SPINNER_DELAY_MS)
        slow = true
    }
    val d = decoded
    val bitmap = d?.bitmap ?: preview
    // The date is read for the photo and for the placeholder alike; a page still loading has no description.
    val described = bitmap != null || d != null
    val semantics = if (described) Modifier.semantics { contentDescription = description } else Modifier
    Box(Modifier.fillMaxSize().then(semantics), contentAlignment = Alignment.Center) {
        when {
            bitmap != null -> Image(
                bitmap,
                contentDescription = null,
                modifier = Modifier.fillMaxSize().testTag(VIEWER_IMAGE_TAG),
                contentScale = ContentScale.Fit,
            )
            // A backup restore brings the rows back but not the files, which are left out of backups.
            d != null -> Text(
                stringResource(if (d.present) R.string.photo_unreadable else R.string.photo_missing),
                Modifier.padding(Spacing.screen),
                style = Type.secondary,
                color = Color.White,
                textAlign = TextAlign.Center,
            )
            slow -> CircularProgressIndicator(Modifier.testTag(VIEWER_LOADING_TAG), color = Color.White)
        }
    }
}

private class Decoded(val bitmap: ImageBitmap?, val present: Boolean)
