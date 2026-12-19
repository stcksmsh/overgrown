// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.ui

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import com.dropbox.differ.SimpleImageComparator
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.captureRoboImage
import com.github.takahirom.roborazzi.captureScreenRoboImage
import com.kostavukicevic.plants.Graph
import com.kostavukicevic.plants.R
import com.kostavukicevic.plants.Texts
import com.kostavukicevic.plants.data.EventEntity
import com.kostavukicevic.plants.data.GardenDb
import com.kostavukicevic.plants.data.PhotoEntity
import com.kostavukicevic.plants.data.PlaceEntity
import com.kostavukicevic.plants.data.PlantEntity
import com.kostavukicevic.plants.engine.WaterStrategy
import com.kostavukicevic.plants.ui.PlantScreenTest.Companion.SNACKBAR_GONE
import com.kostavukicevic.plants.ui.theme.OvergrownTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.LocalDate
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * Photos have their own card on the plant screen, apart from the history, and open full screen: newest first, swiped
 * through, each one usable as the plant's picture or deleted with Undo. Goldens (light, 1.0x) of the card and a page.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PhotoViewerTest {

    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(RegisterHostActivity()).around(compose)

    private lateinit var g: Graph
    private lateinit var db: GardenDb
    private var plantId = 0L

    private val oldest = LocalDate(2026, 11, 10)
    private val middle = LocalDate(2026, 11, 17)
    private val newest = LocalDate(2026, 11, 22)

    @Before
    fun setUp() {
        val (graph, database) = fixedClockGraph()
        g = graph
        db = database
        plantId = runBlocking {
            val placeId = g.garden.savePlace(PlaceEntity(name = "Hall", outdoor = false, latitude = 44.8, longitude = 20.5))
            g.garden.savePlant(PlantEntity(name = "Fern", placeId = placeId, canopyWidthCm = 20.0, potVolumeL = 2.0, acquiredOn = "2026-11-01"))
        }
    }

    private fun s(id: Int, vararg args: Any) = compose.activity.getString(id, *args)

    private fun date(d: LocalDate) = Texts.date(compose.activity, d)

    /** The three photos, oldest first; returns their ids in that order. */
    private fun threePhotos(): List<Long> = runBlocking { listOf(oldest, middle, newest).map { g.garden.addPhoto(plantId, testPhoto(), it) } }

    private fun start() = compose.setContent { OvergrownTheme { PlantScreen(plantId, onBack = {}, onEdit = {}) } }

    private fun waitFor(m: SemanticsMatcher) =
        compose.waitUntil(15_000) { compose.onAllNodes(m, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }

    private fun waitGone(m: SemanticsMatcher) =
        compose.waitUntil(15_000) { compose.onAllNodes(m, useUnmergedTree = true).fetchSemanticsNodes().isEmpty() }

    private val inViewer = hasAnyAncestor(hasTestTag(PHOTO_VIEWER_TAG))
    private val inCard = hasAnyAncestor(hasTestTag(PHOTOS_CARD_TAG))

    /** The date the viewer shows over its current page. */
    private fun shownDate(d: LocalDate) = hasText(date(d)) and inViewer

    private fun cardImage(d: LocalDate) = hasContentDescription(s(R.string.photo_description, date(d))) and inCard

    private fun count(n: Int) = hasText(compose.activity.resources.getQuantityString(R.plurals.photos_count, n, n)) and inCard

    /** Taps the newest photo, by its count line, which is part of the same tap target. */
    private fun openViewer(photos: Int = 3) {
        waitFor(count(photos))
        compose.onNode(count(photos)).performScrollTo().performClick()
        waitFor(shownDate(newest))
    }

    private fun tapInViewer(label: String) {
        waitFor(hasText(label) and inViewer)
        compose.onNode(hasText(label) and inViewer).performClick()
    }

    @Test
    fun theHistoryListsEventsOnlyAndNoPhotos() {
        val events = listOf("2026-11-18" to "FED", "2026-11-20" to "WATERED", "2026-11-23" to "REPOTTED").map { (d, type) ->
            val e = EventEntity(plantId = plantId, date = d, type = type)
            runBlocking { e.copy(id = db.dao().insertEvent(e)) }
        }
        val photoDates = listOf(LocalDate(2026, 11, 19), LocalDate(2026, 11, 21))
        runBlocking { for (d in photoDates) g.garden.addPhoto(plantId, testPhoto(), d) }
        start()
        val inHistory = hasAnyAncestor(hasTestTag(HISTORY_LIST_TAG))
        for (e in events) waitFor(hasText(historyLine(compose.activity, e, WaterStrategy.DRY_TOP_PART)) and inHistory)
        // The photos have loaded: the card shows the newer one.
        waitFor(cardImage(photoDates.last()))
        for (d in photoDates) {
            val photo = hasContentDescription(s(R.string.photo_description, date(d)))
            assertEquals(0, compose.onAllNodes(photo and inHistory, useUnmergedTree = true).fetchSemanticsNodes().size)
        }
        assertEquals(0, compose.onAllNodes(hasText(s(R.string.photo_use)) and inHistory, useUnmergedTree = true).fetchSemanticsNodes().size)
    }

    @Test
    fun theCardShowsTheNewestPhotoAndTheCount() {
        threePhotos()
        start()
        waitFor(cardImage(newest))
        compose.onNode(count(3)).assertExists()
        // Only the newest stands for them.
        for (d in listOf(oldest, middle)) assertEquals(0, compose.onAllNodes(cardImage(d), useUnmergedTree = true).fetchSemanticsNodes().size)
    }

    @Test
    fun noPhotosShowsOnlyAddPhoto() {
        start()
        waitFor(hasText(s(R.string.plant_photos)))
        compose.onNode(hasText(s(R.string.photo_add)) and inCard).assertExists()
        // No empty image and no count.
        assertEquals(0, compose.onAllNodes(hasContentDescription(s(R.string.photo_description, ""), substring = true), useUnmergedTree = true).fetchSemanticsNodes().size)
        // Add photo is the card's only tap target.
        assertEquals(1, compose.onAllNodes(hasClickAction() and inCard).fetchSemanticsNodes().size)
    }

    @Test
    fun theViewerOpensAtTheNewestAndASwipeShowsTheNextOlder() {
        threePhotos()
        start()
        openViewer()
        compose.onNodeWithTag(PHOTO_VIEWER_TAG).performTouchInput { swipeLeft() }
        waitFor(shownDate(middle))
        waitGone(shownDate(newest))
        compose.onNodeWithTag(PHOTO_VIEWER_TAG).performTouchInput { swipeLeft() }
        waitFor(shownDate(oldest))
    }

    @Test
    fun closeLeavesTheViewer() {
        threePhotos()
        start()
        openViewer()
        tapInViewer(s(R.string.close))
        compose.onNodeWithTag(PHOTO_VIEWER_TAG).assertDoesNotExist()
    }

    @Test
    fun useAsPictureFromTheViewerSetsThePicture() {
        val ids = threePhotos()
        start()
        openViewer()
        tapInViewer(s(R.string.photo_use))
        compose.waitUntil(15_000) { runBlocking { g.garden.plant(plantId)?.pictureId } == ids.last() }
        // The picture's own photo offers nothing more to use.
        waitGone(hasText(s(R.string.photo_use)) and inViewer)
    }

    @Test
    fun deleteFromTheViewerMovesToTheNextAndOffersUndo() {
        val ids = threePhotos()
        start()
        openViewer()
        tapInViewer(s(R.string.photo_delete))
        waitFor(hasText(s(R.string.photo_delete_question)))
        compose.onNode(hasText(s(R.string.delete)) and hasAnyAncestor(isDialog())).performClick()
        // The deleted photo is gone at once and the next older one shows.
        waitFor(shownDate(middle))
        waitGone(shownDate(newest))
        waitFor(hasText(s(R.string.undo)))
        compose.onNode(hasText(s(R.string.undo))).performClick()
        compose.waitForIdle()
        assertEquals(ids.toSet(), runBlocking { g.garden.photos(plantId).first().map { it.id }.toSet() })
    }

    @Test
    fun deletingTheLastPhotoClosesTheViewer() {
        val id = runBlocking { g.garden.addPhoto(plantId, testPhoto(), newest) }
        start()
        openViewer(photos = 1)
        tapInViewer(s(R.string.photo_delete))
        compose.onNode(hasText(s(R.string.delete)) and hasAnyAncestor(isDialog())).performClick()
        waitGone(hasTestTag(PHOTO_VIEWER_TAG))
        compose.mainClock.advanceTimeBy(SNACKBAR_GONE)
        compose.waitUntil(15_000) { runBlocking { g.garden.photos(plantId).first() }.none { it.id == id } }
    }

    // Unreadable rather than missing: under Robolectric a deleted photo file came back empty once the card decoded it.
    @Test
    fun anUnreadableFileShowsThePlaceholderAndSwipingStillWorks() {
        threePhotos()
        runBlocking { g.garden.photoFile(g.garden.photos(plantId).first().first()).writeBytes(byteArrayOf(1, 2, 3)) }
        start()
        openViewer()
        waitFor(hasText(s(R.string.photo_unreadable)) and inViewer)
        compose.onNodeWithTag(PHOTO_VIEWER_TAG).performTouchInput { swipeLeft() }
        waitFor(shownDate(middle))
    }

    /** Holds the viewer's screen-size decode until released, so a test sees the page while it is still decoding. */
    private val release = CountDownLatch(1)
    private val heldDone = AtomicInteger()
    private val held: (File, Int) -> Bitmap? = { f, side ->
        release.await(15, TimeUnit.SECONDS)
        thumbnail(f, side).also { heldDone.incrementAndGet() }
    }

    @After
    fun releaseDecodes() = release.countDown()

    private fun onePhoto(): List<PhotoEntity> = runBlocking {
        g.garden.addPhoto(plantId, testPhoto(), newest)
        g.garden.photos(plantId).first()
    }

    private val viewerImage = hasTestTag(VIEWER_IMAGE_TAG)
    private val spinner = hasTestTag(VIEWER_LOADING_TAG)

    private fun nodes(m: SemanticsMatcher) = compose.onAllNodes(m, useUnmergedTree = true).fetchSemanticsNodes().size

    @Test
    fun theViewerDrawsWhatTheCardDecodedBeforeTheSharpPhotoIsReady() {
        val photos = onePhoto()
        var open by mutableStateOf(false)
        compose.setContent {
            OvergrownTheme {
                if (open) {
                    PhotoViewer(photos, photos.first().id, null, g.garden::photoFile, onUse = {}, onDelete = {}, onClose = {}, decode = held)
                } else {
                    PlantScreen(plantId, onBack = {}, onEdit = {})
                }
            }
        }
        waitFor(cardImage(newest))
        open = true
        compose.waitForIdle()
        // The full decode is still held, so the image on the page is the card's.
        assertEquals(0, heldDone.get())
        assertEquals(1, nodes(viewerImage and inViewer))
        assertEquals(0, nodes(spinner))
        release.countDown()
        compose.waitUntil(15_000) { heldDone.get() == 1 }
        compose.waitForIdle()
        assertEquals(1, nodes(viewerImage and inViewer))
    }

    @Test
    fun aSlowLoadShowsTheSpinnerOnlyAfterTheDelayAndUntilThePhotoArrives() {
        val photos = onePhoto()
        compose.mainClock.autoAdvance = false
        compose.setContent {
            OvergrownTheme { PhotoViewer(photos, photos.first().id, null, g.garden::photoFile, onUse = {}, onDelete = {}, onClose = {}, decode = held) }
        }
        compose.mainClock.advanceTimeBy(VIEWER_SPINNER_DELAY_MS - 50)
        // Nothing decoded this photo before, so there is no preview, and it is too soon for a spinner.
        assertEquals(0, nodes(viewerImage))
        assertEquals(0, nodes(spinner))
        compose.mainClock.advanceTimeBy(100)
        assertEquals(1, nodes(spinner))
        release.countDown()
        compose.mainClock.autoAdvance = true
        waitFor(viewerImage)
        assertEquals(0, nodes(spinner))
    }

    @Test
    fun aMissingFileShowsThePlaceholderAndNoSpinner() {
        val gone = PhotoEntity(id = 1, plantId = plantId, date = newest.toString(), file = "gone.jpg")
        compose.setContent {
            OvergrownTheme { PhotoViewer(listOf(gone), gone.id, null, g.garden::photoFile, onUse = {}, onDelete = {}, onClose = {}) }
        }
        waitFor(hasText(s(R.string.photo_missing)) and inViewer)
        compose.mainClock.advanceTimeBy(VIEWER_SPINNER_DELAY_MS * 3)
        compose.waitForIdle()
        assertEquals(0, nodes(spinner))
        assertEquals(0, nodes(viewerImage))
    }

    @Test
    @Config(qualifiers = "w400dp-h800dp-xhdpi")
    fun theViewerDecodesAtTheScreensLongSide() {
        var side = 0
        compose.setContent { side = viewerLongSidePx(LocalResources.current) }
        compose.waitForIdle()
        // 800 dp at xhdpi, two px a dp; the 240 dp thumbnail would have been 480.
        assertEquals(1600, side)
    }

    @Test
    @Config(qualifiers = "w800dp-h400dp-xhdpi")
    fun theLongSideIsTheSameTurnedSideways() {
        var side = 0
        compose.setContent { side = viewerLongSidePx(LocalResources.current) }
        compose.waitForIdle()
        assertEquals(1600, side)
    }

    @OptIn(ExperimentalRoborazziApi::class)
    private val exact = RoborazziOptions(
        compareOptions = RoborazziOptions.CompareOptions(changeThreshold = 0f, imageComparator = SimpleImageComparator(maxDistance = 0f)),
    )

    @OptIn(ExperimentalRoborazziApi::class)
    @Test
    fun cardGolden() {
        threePhotos()
        start()
        waitFor(cardImage(newest))
        compose.waitForIdle()
        compose.onNode(hasTestTag(PHOTOS_CARD_TAG)).performScrollTo()
        compose.waitForIdle()
        compose.onNodeWithTag(PHOTOS_CARD_TAG).captureRoboImage("src/test/snapshots/photos_card_light_1.0x.png", roborazziOptions = exact)
    }

    @OptIn(ExperimentalRoborazziApi::class)
    @Test
    fun viewerGolden() {
        threePhotos()
        start()
        openViewer()
        // The page is described once its photo is decoded.
        waitFor(hasContentDescription(s(R.string.photo_description, date(newest))) and inViewer)
        compose.waitForIdle()
        captureScreenRoboImage("src/test/snapshots/photos_viewer_light_1.0x.png", roborazziOptions = exact)
    }
}
