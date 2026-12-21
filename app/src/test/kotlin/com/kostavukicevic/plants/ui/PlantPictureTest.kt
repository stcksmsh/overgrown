// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.core.app.ActivityOptionsCompat
import com.kostavukicevic.plants.Graph
import com.kostavukicevic.plants.R
import com.kostavukicevic.plants.Texts
import com.kostavukicevic.plants.data.PlaceEntity
import com.kostavukicevic.plants.data.PlantEntity
import com.kostavukicevic.plants.ui.PlantScreenTest.Companion.SNACKBAR_GONE
import com.kostavukicevic.plants.ui.theme.OvergrownTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayOutputStream
import java.io.File

/** A plant's own photo in place of its glyph: chosen after adding a photo or from the photo viewer, given back, and lost with its file. */
@RunWith(RobolectricTestRunner::class)
// Real image decoding, so a stored photo turns into a picture as it does on a phone.
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PlantPictureTest {

    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(RegisterHostActivity()).around(compose)

    private lateinit var g: Graph
    private var plantId = 0L
    private var brokenPick = false
    private var holdPick = false
    private var heldPick: (() -> Unit)? = null

    /** The gallery: hands back a photo written to a file, as the system picker hands back a content Uri. */
    private val gallery = object : ActivityResultRegistryOwner {
        override val activityResultRegistry = object : ActivityResultRegistry() {
            override fun <I, O> onLaunch(requestCode: Int, contract: ActivityResultContract<I, O>, input: I, options: ActivityOptionsCompat?) {
                val deliver: () -> Unit = {
                    // A file that is not there fails the save, as an unreadable pick does.
                    val file = File(compose.activity.cacheDir, "picked.png")
                    if (brokenPick) file.delete() else file.writeBytes(testPhoto())
                    dispatchResult(requestCode, Uri.fromFile(file))
                }
                if (holdPick) heldPick = deliver else deliver()
            }
        }
    }

    @Before
    fun setUp() {
        // The plant picture decodes on Dispatchers.IO. If that is the JVM's first BitmapFactory.decodeFile, native
        // graphics cannot find java.nio classes on that thread and aborts the JVM (D163), so decode one here first.
        File.createTempFile("warm-up", ".png").also { it.writeBytes(testPhoto()) }.let {
            try {
                BitmapFactory.decodeFile(it.path)?.recycle()
            } finally {
                it.delete()
            }
        }
        g = fixedClockGraph().first
        plantId = runBlocking {
            val placeId = g.garden.savePlace(PlaceEntity(name = "Hall", outdoor = false, latitude = 44.8, longitude = 20.5))
            g.garden.savePlant(PlantEntity(name = "Fern", placeId = placeId, canopyWidthCm = 20.0, potVolumeL = 2.0, acquiredOn = "2026-11-01"))
        }
    }

    private fun s(id: Int, vararg args: Any) = compose.activity.getString(id, *args)

    private var today by mutableStateOf(false)

    /** The plant screen, or Today once [today] is set, both over the test database. */
    private fun start() = compose.setContent {
        CompositionLocalProvider(LocalActivityResultRegistryOwner provides gallery) {
            OvergrownTheme {
                if (today) HomeScreen(onPlant = {}, onAdd = {}, onPlaces = {}, onSettings = {})
                else PlantScreen(plantId, onBack = {}, onEdit = {})
            }
        }
    }

    private val picture get() = hasContentDescription(s(R.string.photo_of_plant, "Fern"))
    private val glyph get() = hasTestTag(GLYPH_TAG)

    private fun waitFor(matcher: SemanticsMatcher) =
        compose.waitUntil(15_000) { compose.onAllNodes(matcher, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }

    private fun waitGone(matcher: SemanticsMatcher) =
        compose.waitUntil(15_000) { compose.onAllNodes(matcher, useUnmergedTree = true).fetchSemanticsNodes().isEmpty() }

    /** Shows the picture and not the glyph. */
    private fun waitForPicture() {
        waitFor(picture)
        waitGone(glyph)
    }

    private fun waitForGlyph() {
        waitFor(glyph)
        waitGone(picture)
    }

    // The photo history loads after the header, so its buttons can appear a frame later than the picture.
    private fun tap(text: String) {
        waitFor(hasText(text))
        compose.onNodeWithText(text).performScrollTo().performClick()
    }

    private fun pictureId() = runBlocking { g.garden.plant(plantId)?.pictureId }

    private fun storedPhoto(): Long = runBlocking { g.garden.addPhoto(plantId, testPhoto()) }

    private fun addPhotoFromGallery() {
        waitFor(hasText(s(R.string.photo_add)))
        tap(s(R.string.photo_add))
        waitFor(hasText(s(R.string.photo_gallery)))
        compose.onNodeWithText(s(R.string.photo_gallery)).performClick()
        waitFor(hasText(s(R.string.photo_use_question, "Fern")))
    }

    @Test
    fun yesAfterAddingAPhotoShowsItOnThePlantScreenAndToday() {
        start()
        waitFor(glyph)
        addPhotoFromGallery()
        compose.onNodeWithText(s(R.string.yes)).performClick()
        waitForPicture()
        today = true
        waitFor(hasText("Fern"))
        waitForPicture()
    }

    @Test
    fun notNowStoresNothingAndKeepsTheGlyph() {
        start()
        addPhotoFromGallery()
        compose.onNodeWithText(s(R.string.photo_not_now)).performClick()
        waitGone(hasText(s(R.string.photo_use_question, "Fern")))
        compose.waitForIdle()
        assertNull(pictureId())
        compose.onNode(glyph, useUnmergedTree = true).assertExists()
    }

    @Test
    fun aPlantWithAPictureIsAskedAgainAndYesReplacesIt() {
        val first = storedPhoto()
        runBlocking { g.garden.setPicture(plantId, first) }
        start()
        waitForPicture()
        addPhotoFromGallery()
        compose.onNodeWithText(s(R.string.yes)).performClick()
        compose.waitUntil(15_000) { pictureId().let { it != null && it != first } }
        waitForPicture()
    }

    /** Opens the full-screen viewer from the Photos card, by its one-photo count line. */
    private fun openViewer() {
        val count = hasText(compose.activity.resources.getQuantityString(R.plurals.photos_count, 1, 1))
        waitFor(count)
        compose.onNode(count).performScrollTo().performClick()
        waitFor(hasTestTag(PHOTO_VIEWER_TAG))
    }

    private val inViewer get() = hasAnyAncestor(hasTestTag(PHOTO_VIEWER_TAG))

    @Test
    fun tappingThePictureOpensTheViewerAtItsPhoto() {
        val older = runBlocking { g.garden.addPhoto(plantId, testPhoto(), LocalDate(2026, 11, 10)) }
        runBlocking { g.garden.addPhoto(plantId, testPhoto(), LocalDate(2026, 11, 20)) }
        runBlocking { g.garden.setPicture(plantId, older) }
        start()
        waitForPicture()
        compose.onNode(picture, useUnmergedTree = true).performClick()
        // Opens at the picture's photo, not the newest.
        waitFor(hasText(Texts.date(compose.activity, LocalDate(2026, 11, 10))) and inViewer)
    }

    @Test
    fun theViewerOpenedFromThePictureShowsItsPhotoAtOnceWithNoSpinner() {
        val photo = runBlocking { g.garden.addPhoto(plantId, testPhoto(), LocalDate(2026, 11, 10)) }
        runBlocking { g.garden.setPicture(plantId, photo) }
        start()
        waitForPicture()
        compose.onNode(picture, useUnmergedTree = true).performClick()
        waitFor(hasTestTag(PHOTO_VIEWER_TAG))
        // The picture's decode is the viewer's first image, so no spinner stands in for it.
        waitFor(hasTestTag(VIEWER_IMAGE_TAG) and inViewer)
        assertEquals(0, compose.onAllNodes(hasTestTag(VIEWER_LOADING_TAG), useUnmergedTree = true).fetchSemanticsNodes().size)
    }

    @Test
    fun aFailedSaveWhileTheViewerIsOpenShowsItsMessageOnTopOfTheViewer() {
        storedPhoto()
        brokenPick = true
        holdPick = true
        start()
        waitFor(glyph)
        // The picker is open, the viewer is opened meanwhile, and then the pick comes back unreadable.
        waitFor(hasText(s(R.string.photo_add)))
        tap(s(R.string.photo_add))
        waitFor(hasText(s(R.string.photo_gallery)))
        compose.onNodeWithText(s(R.string.photo_gallery)).performClick()
        openViewer()
        compose.runOnUiThread { heldPick!!() }
        waitFor(hasTestTag(VIEWER_MESSAGE_TAG) and inViewer)
        compose.onNode(hasTestTag(VIEWER_MESSAGE_TAG), useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    fun tappingThePictureWhileAnotherPhotoWaitsOutItsUndoOpensAtThePicturesPhoto() {
        val older = runBlocking { g.garden.addPhoto(plantId, testPhoto(), LocalDate(2026, 11, 10)) }
        runBlocking { g.garden.addPhoto(plantId, testPhoto(), LocalDate(2026, 11, 20)) }
        runBlocking { g.garden.setPicture(plantId, older) }
        start()
        waitForPicture()
        // Delete the newest from the viewer, which opens at it, and close: its Undo is still showing.
        val count = hasText(compose.activity.resources.getQuantityString(R.plurals.photos_count, 2, 2))
        waitFor(count)
        compose.onNode(count).performScrollTo().performClick()
        waitFor(hasTestTag(PHOTO_VIEWER_TAG))
        compose.onNode(hasText(s(R.string.photo_delete)) and inViewer).performClick()
        compose.onNode(hasText(s(R.string.delete)) and hasAnyAncestor(isDialog())).performClick()
        waitFor(hasText(s(R.string.undo)))
        compose.onNode(hasText(s(R.string.close)) and inViewer).performClick()
        waitGone(hasTestTag(PHOTO_VIEWER_TAG))
        // The screen was scrolled to the Photos card; the picture is at the top.
        compose.onNode(picture, useUnmergedTree = true).performScrollTo().performClick()
        waitFor(hasText(Texts.date(compose.activity, LocalDate(2026, 11, 10))) and inViewer)
    }

    @Test
    fun tappingThePictureWhileItsOwnPhotoWaitsOutItsUndoOpensNothing() {
        val picturePhoto = runBlocking { g.garden.addPhoto(plantId, testPhoto(), LocalDate(2026, 11, 10)) }
        runBlocking { g.garden.addPhoto(plantId, testPhoto(), LocalDate(2026, 11, 20)) }
        runBlocking { g.garden.setPicture(plantId, picturePhoto) }
        start()
        waitForPicture()
        // Open at the picture's photo and delete it: the glyph is back at once, and Undo brings the picture back.
        compose.onNode(picture, useUnmergedTree = true).performClick()
        waitFor(hasText(Texts.date(compose.activity, LocalDate(2026, 11, 10))) and inViewer)
        compose.onNode(hasText(s(R.string.photo_delete)) and inViewer).performClick()
        compose.onNode(hasText(s(R.string.delete)) and hasAnyAncestor(isDialog())).performClick()
        waitFor(hasText(s(R.string.undo)))
        compose.onNode(hasText(s(R.string.close)) and inViewer).performClick()
        waitGone(hasTestTag(PHOTO_VIEWER_TAG))
        waitForGlyph()
        compose.onNode(glyph).assertHasNoClickAction()
        compose.onNode(hasText(s(R.string.undo))).performClick()
        waitForPicture()
    }

    @Test
    fun theGlyphOpensNothing() {
        start()
        waitFor(glyph)
        // Merged, so a clickable wrapper around the glyph would show here.
        compose.onNode(glyph).assertHasNoClickAction()
    }

    @Test
    fun aPhotoBecomesThePictureFromTheViewerAndShowGlyphGivesTheGlyphBack() {
        val photo = storedPhoto()
        start()
        waitFor(glyph)
        openViewer()
        waitFor(hasText(s(R.string.photo_use)) and inViewer)
        compose.onNode(hasText(s(R.string.photo_use)) and inViewer).performClick()
        compose.waitUntil(15_000) { pictureId() != null }
        assertEquals(photo, pictureId())
        // The picture's own photo offers nothing more to use.
        waitGone(hasText(s(R.string.photo_use)))
        compose.onNode(hasText(s(R.string.close)) and inViewer).performClick()
        waitForPicture()

        tap(s(R.string.photo_show_glyph))
        waitForGlyph()
        assertNull(pictureId())
        waitGone(hasText(s(R.string.photo_show_glyph)))
    }

    @Test
    fun deletingThePicturesPhotoGivesTheGlyphBack() {
        runBlocking { g.garden.setPicture(plantId, storedPhoto()) }
        start()
        waitForPicture()
        openViewer()
        compose.onNode(hasText(s(R.string.photo_delete)) and inViewer).performClick()
        waitFor(hasText(s(R.string.photo_delete_question)))
        // The plant's own Delete button is on the page too.
        compose.onNode(hasText(s(R.string.delete)) and hasAnyAncestor(isDialog())).performClick()
        // The last photo gone, the viewer closes; the delete commits once its Undo has passed.
        waitGone(hasTestTag(PHOTO_VIEWER_TAG))
        // The snackbar's clock starts when it shows, so advance only once it is there, and wait on the stored state.
        waitFor(hasText(s(R.string.undo)))
        waitForGlyph()
        compose.mainClock.advanceTimeBy(SNACKBAR_GONE)
        compose.waitUntilRead(15_000) { g.garden.plant(plantId)?.pictureId == null }
        assertNull(pictureId())
    }

    @Test
    fun aMissingPictureFileShowsTheGlyph() {
        val photo = storedPhoto()
        runBlocking {
            g.garden.setPicture(plantId, photo)
            assertTrue(g.garden.photoFile(g.garden.photos(plantId).first().single()).delete())
        }
        start()
        waitForGlyph()
        today = true
        waitFor(hasText("Fern"))
        waitForGlyph()
    }
}

/** A small landscape photo: sky over a green leaf. PNG, so every machine decodes the same pixels for the captures. */
internal fun testPhoto(): ByteArray {
    val bitmap = Bitmap.createBitmap(160, 120, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    canvas.drawColor(Color.rgb(150, 190, 220))
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    paint.color = Color.rgb(110, 80, 50)
    canvas.drawRect(0f, 90f, 160f, 120f, paint)
    paint.color = Color.rgb(60, 130, 60)
    canvas.drawOval(50f, 20f, 110f, 100f, paint)
    return ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
}
