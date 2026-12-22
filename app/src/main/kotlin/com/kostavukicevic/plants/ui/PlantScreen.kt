// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.ui

import android.content.ActivityNotFoundException
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import com.kostavukicevic.plants.R
import com.kostavukicevic.plants.Texts
import com.kostavukicevic.plants.caredb.CareDb
import com.kostavukicevic.plants.caredb.Toxicity
import com.kostavukicevic.plants.caredb.ToxicityLevel
import com.kostavukicevic.plants.data.CalibrationEntity
import com.kostavukicevic.plants.data.CareSource
import com.kostavukicevic.plants.data.EventDateBeforeAcquired
import com.kostavukicevic.plants.data.EventDateFuture
import com.kostavukicevic.plants.data.EventEntity
import com.kostavukicevic.plants.data.MAX_GRAMS
import com.kostavukicevic.plants.data.OutlookDay
import com.kostavukicevic.plants.data.PhotoEntity
import com.kostavukicevic.plants.data.PlantStatus
import com.kostavukicevic.plants.engine.Action
import com.kostavukicevic.plants.engine.Coefficients
import com.kostavukicevic.plants.engine.WaterStrategy
import com.kostavukicevic.plants.ui.theme.Overgrown
import com.kostavukicevic.plants.ui.theme.Radius
import com.kostavukicevic.plants.ui.theme.Spacing
import com.kostavukicevic.plants.ui.theme.Type
import com.kostavukicevic.plants.voicedResource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import java.io.File
import java.io.IOException
import kotlin.time.Instant
import com.kostavukicevic.plants.caredb.Context as CareContext

@Composable
fun PlantScreen(
    plantId: Long,
    onBack: () -> Unit,
    onEdit: () -> Unit,
    careDb: CareDb? = rememberGraph().careDb,
    onWeighingHelp: () -> Unit = {},
    /** Opens the new place form, when there is no indoor place to bring the plant into. */
    onAddPlace: () -> Unit = {},
    /** Opens on "Did water run out of the bottom?", as Watered on a notification for a pot with holes does. */
    askWatered: Boolean = false,
    /** Changes when the question is asked again while this screen is already shown. */
    asked: Int = 0,
    /** Called once [askWatered] has been asked, so the screen composed again on return does not ask again. */
    onAsked: () -> Unit = {},
) {
    val g = rememberGraph()
    val c = LocalContext.current
    val res = LocalResources.current
    val tick = changeTick()
    val status by produceState<PlantStatus?>(null, tick) { value = g.garden.status(plantId) }
    val outlook by produceState(emptyList<OutlookDay>(), status) { value = status?.let { g.garden.outlook(it) } ?: emptyList() }
    // An outdoor place with a fetched forecast: its alerts and day strip marks come from its providers' data, which
    // may differ from another place's after a fallback. Null until looked up, empty for none.
    val providers by produceState<List<String>?>(null, status) {
        value = status?.place?.let { if (it.outdoor) g.garden.providers(listOf(it.id)) else emptyList() }
    }
    val events by g.garden.events(plantId).collectAsState(null)
    val places by g.garden.places.collectAsState(null)
    // "Bring inside" was tapped: the indoor places are offered, one tap each.
    var choosingInside by remember { mutableStateOf(false) }
    val weighing by g.settings.weighing.collectAsState(false)
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    // Its own snackbar: deleting a history entry offers Undo on this screen.
    val undo = remember { UndoDelete(snackbar, scope) }
    // Asked from the effect: the screen may first compose with the new [asked] and the old [askWatered].
    var askRanOut by remember(asked) { mutableStateOf(false) }
    LaunchedEffect(askWatered, asked) {
        if (askWatered) {
            askRanOut = true
            onAsked()
        }
    }
    val photos by g.garden.photos(plantId).collectAsState(emptyList())
    var askPhotoSource by remember { mutableStateOf(false) }
    var deletePhoto by remember { mutableStateOf<PhotoEntity?>(null) }
    // The photo the full-screen viewer opened at; null while it is closed. Not saved: a rotation closes it.
    var viewing by remember { mutableStateOf<Long?>(null) }
    var askDelete by remember { mutableStateOf(false) }
    var photoMessage by remember { mutableStateOf<String?>(null) }
    var editing by remember { mutableStateOf<EventEntity?>(null) }
    var editError by remember { mutableStateOf<String?>(null) }
    // Survives the activity being recreated while the camera app is in front.
    var cameraFile by rememberSaveable { mutableStateOf<String?>(null) }
    // The photo just added, while "Use as its picture?" is asked.
    var askPicture by rememberSaveable { mutableStateOf<Long?>(null) }

    // In the app's scope: Back pressed with the tap, or deleting the plant, must not cancel the write or the reschedule.
    fun act(block: suspend () -> Unit) = g.scope.launch { block(); g.scheduler.reschedule(); g.changed() }

    // A picture changes no care, so nothing is rescheduled.
    fun usePicture(photoId: Long?) {
        g.scope.launch {
            try {
                g.garden.setPicture(plantId, photoId)
            } catch (_: IllegalArgumentException) {
                // The photo was deleted meanwhile: the glyph stays, which is what a missing picture shows anyway.
            }
            g.changed()
        }
    }

    fun addPhoto(read: () -> ByteArray?) = g.scope.launch {
        photoMessage = try {
            // A camera that reports success without writing, or an empty file, leaves nothing to store.
            val bytes = withContext(Dispatchers.IO) { read() }?.takeIf { it.isNotEmpty() }
                ?: throw IOException(res.getString(R.string.photo_unreadable))
            val today = g.garden.today()
            val date = takenOn(bytes)?.takeIf { it <= today } ?: today
            askPicture = g.garden.addPhoto(plantId, withContext(Dispatchers.Default) { forStorage(bytes) }, date)
            null
        } catch (e: IOException) {
            res.getString(R.string.photo_failed, e.message)
        } catch (e: IllegalArgumentException) {
            res.getString(R.string.photo_failed, e.message)
        } catch (_: OutOfMemoryError) {
            res.getString(R.string.photo_failed, res.getString(R.string.photo_too_large))
        }
    }

    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { taken ->
        val file = cameraFile?.let(::File) ?: return@rememberLauncherForActivityResult
        cameraFile = null
        if (taken) addPhoto { file.takeIf { it.isFile }?.readBytes().also { file.delete() } } else file.delete()
    }
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { picked ->
        picked ?: return@rememberLauncherForActivityResult
        addPhoto { c.contentResolver.openInputStream(picked)?.use { it.readBytes() } }
    }

    val colors = Overgrown.colors
    Scaffold(
        containerColor = colors.ground,
        snackbarHost = {
            SnackbarHost(snackbar) { Snackbar(it, containerColor = colors.ink, contentColor = colors.onInk, actionColor = colors.onInk) }
        },
    ) { padding ->
        val s = status
        val log = events
        // Photos waiting out a delete's Undo are already gone from the card and the viewer.
        val shownPhotos = photos.filter { "photo:${it.id}" !in undo.hidden }
        Box(Modifier.fillMaxSize()) {
            Column(
                Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(horizontal = Spacing.screen, vertical = Spacing.grid * 2)
                    .semantics { providers?.let { weatherProviders = it } },
                verticalArrangement = Arrangement.spacedBy(Spacing.cardGap),
            ) {
                if (s == null || log == null) return@Column
                val today = g.garden.today()
                NameBlock(
                    // A picture whose photo waits out its Undo is already gone from the card and the viewer, so the
                    // round picture gives the glyph back too, and there is nothing for a tap to open.
                    plant = s.plant.let { if ("photo:${it.pictureId}" in undo.hidden) it.copy(pictureId = null) else it },
                    typeAndPlace = plantType(s, careDb)?.let { stringResource(R.string.plant_type_and_place, it, s.place.name) } ?: s.place.name,
                    waterLeft = (1 - s.state.depletion).toFloat(),
                    onBack = onBack,
                    onEdit = onEdit,
                    onPicture = { viewing = s.plant.pictureId },
                )

                SurfaceCard {
                    // "Nothing to do" would read as "no need to protect it" beside a frost warning; only watering is meant.
                    val action = if (s.today == Action.None) stringResource(R.string.today_nothing_to_water) else Texts.action(c, s.today)
                    Text(action, style = Type.body.copy(fontWeight = FontWeight.SemiBold), color = colors.ink)
                    Texts.reason(c, s)?.let { Text(it, style = Type.secondary, color = colors.ink) }
                    for (r in s.reminders) Text(Texts.reminder(c, r), style = Type.secondary, color = colors.ink)
                    if (s.coldGlass) Text(voicedResource(R.string.cold_glass), style = Type.secondary, color = colors.ink)
                    for (line in alertLines(c, s.alerts)) Text(line, style = Type.secondary, color = colors.errorText)
                    s.snoozedUntil?.let { Text(stringResource(R.string.snoozed_until, Texts.date(c, it)), style = Type.secondary, color = colors.ink) }
                    Text(
                        s.nextPrompt?.let { (d, a) -> Texts.nextAction(c, a)?.let { stringResource(R.string.next_prompt, it, Texts.date(c, d)) } }
                            ?: stringResource(R.string.next_prompt_none),
                        style = Type.secondary,
                        color = colors.muted,
                    )
                }

                s.inside?.let { inside ->
                    BesideOrUnder(main = { Text(stringResource(R.string.inside_at, inside.name), style = Type.body, color = colors.ink) }) {
                        SecondaryButton(stringResource(R.string.inside_taken_out), onClick = { act { g.garden.takenOut(plantId) } })
                    }
                }

                if (outlook.isNotEmpty()) DayStrip(outlook, next = s.nextPrompt?.first)
                providers?.forEach { WeatherCredit(it) }

                LearningDots(
                    name = s.plant.name,
                    // The engine keeps no answer count; every soil check-in logged where the plant is now is one. No screen asks for
                    // an answer with a watering, so those are check-ins only. Inside for a while it learns a K of its own (D116), so
                    // only answers given inside count there.
                    // Entries waiting out a delete's Undo no longer count.
                    answers = log.count { it.id in s.answersHere && "event:${it.id}" !in undo.hidden },
                    learned = s.state.belief.sd < Coefficients.CONFIDENT_SD,
                )

                Text(stringResource(R.string.plant_check_in), style = Type.label, color = colors.ink)
                AnswerButtons(Texts.strategy(s)) { m -> act { g.garden.checkIn(plantId, m.name) } }
                // Their own row, apart from the answers, both as tall as the taller and centred when one wraps.
                EvenRows(2) {
                    PrimaryButton(stringResource(R.string.plant_watered), onClick = { askRanOut = true }, Modifier.fillMaxHeight())
                    SecondaryButton(stringResource(R.string.plant_snooze), onClick = { act { g.garden.snooze(plantId) } }, Modifier.fillMaxHeight(), textAlign = TextAlign.Center)
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.grid * 2), verticalArrangement = Arrangement.spacedBy(Spacing.grid * 2)) {
                    SecondaryButton(stringResource(R.string.plant_moved), onClick = { act { g.garden.moved(plantId) } })
                    // Only an outdoor plant comes inside for a while; an indoor one that moves for good is "Moved".
                    if (s.place.outdoor && s.inside == null) SecondaryButton(stringResource(R.string.inside_bring), onClick = { choosingInside = !choosingInside })
                    SecondaryButton(stringResource(R.string.plant_repotted), onClick = { act { g.garden.repotted(plantId) } })
                    SecondaryButton(stringResource(R.string.plant_fed), onClick = { act { g.garden.fed(plantId) } })
                    if (s.plant.pictureId != null) SecondaryButton(stringResource(R.string.photo_show_glyph), onClick = { usePicture(null) })
                }
                if (choosingInside && s.place.outdoor && s.inside == null) {
                    // Null until the places have loaded: "Add an indoor place" only once it is known there is none.
                    val indoor = places?.filter { !it.outdoor }
                    Text(stringResource(R.string.inside_where), style = Type.label, color = colors.ink)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.grid * 2), verticalArrangement = Arrangement.spacedBy(Spacing.grid * 2)) {
                        if (indoor?.isEmpty() == true) SecondaryButton(stringResource(R.string.inside_add_place), onClick = { choosingInside = false; onAddPlace() })
                        // A tap stores it, like the Away sheet's return days: nothing is selected first.
                        for (place in indoor.orEmpty()) {
                            SecondaryButton(place.name, onClick = {
                                choosingInside = false
                                act {
                                    try {
                                        g.garden.broughtInside(plantId, place.id)
                                    } catch (_: IllegalArgumentException) {
                                        // The plant or the place changed kind, or went, since the screen was drawn: nothing
                                        // is stored, and the refresh after this shows what is true now.
                                    }
                                }
                            })
                        }
                    }
                }

                Box(Modifier.testTag(PHOTOS_CARD_TAG)) {
                    SurfaceCard {
                        Text(stringResource(R.string.plant_photos), Modifier.semantics { heading() }, style = Type.cardTitle, color = colors.ink)
                        // Photos are not in the history: the newest stands for them all and opens the viewer.
                        shownPhotos.firstOrNull()?.let { newest -> NewestPhoto(newest, shownPhotos.size, onOpen = { viewing = newest.id }) }
                        TextAction(stringResource(R.string.photo_add), { askPhotoSource = true }, color = colors.ink)
                        photoMessage?.let { Text(it, style = Type.secondary, color = colors.errorText) }
                    }
                }

                SurfaceCard {
                    Text(stringResource(R.string.plant_history), Modifier.semantics { heading() }, style = Type.cardTitle, color = colors.ink)
                    // Newest first, as stored.
                    val shown = log.filter { "event:${it.id}" !in undo.hidden }.take(50)
                    if (shown.isEmpty()) Text(stringResource(R.string.plant_history_empty), style = Type.secondary, color = colors.ink)
                    else CappedList(HISTORY_LIST_TAG) {
                        for ((monday, items) in byWeek(shown) { LocalDate.parse(it.date) }) {
                            WeekHeading(weekHeading(c, monday, today))
                            for (item in items) {
                                val line = historyLine(c, item, Texts.strategy(s), places.orEmpty())
                                HistoryRow(
                                    line,
                                    onEdit = { editError = null; editing = item },
                                    onDelete = {
                                        undo.delete("event:${item.id}", res.getString(R.string.deleted, line), res.getString(R.string.undo), res.getString(R.string.delete_failed, line)) {
                                            g.outlive {
                                                g.garden.deleteEvent(item.id)
                                                g.scheduler.reschedule()
                                                g.changed()
                                            }
                                        }
                                    },
                                )
                            }
                        }
                    }
                }

                SurfaceCard { CareInfo(s, careDb, onReport = { openLink(c, reportUrl(s)) }) }

                if (weighing) SurfaceCard { Calibration(plantId, onWeighingHelp, undo) }

                DeleteButton(onClick = { askDelete = true })
                if (askDelete) {
                    AlertDialog(
                        onDismissRequest = { askDelete = false },
                        title = { Text(stringResource(R.string.plant_delete_question, s.plant.name), Modifier.semantics { heading() }) },
                        confirmButton = { DeleteButton(onClick = { askDelete = false; act { g.garden.deletePlant(plantId) }; onBack() }) },
                        dismissButton = { TextButton(onClick = { askDelete = false }) { Text(stringResource(R.string.cancel)) } },
                    )
                }
            }
            viewing?.let { start ->
                PhotoViewer(
                    shownPhotos,
                    startId = start,
                    pictureId = s?.plant?.pictureId,
                    file = g.garden::photoFile,
                    onUse = { usePicture(it.id) },
                    onDelete = { deletePhoto = it },
                    onClose = { viewing = null },
                    insets = padding,
                    message = photoMessage,
                )
            }
        }
    }

    editing?.let { e ->
        EditEntryDialog(
            e,
            error = editError,
            onDismiss = { editing = null },
            onSave = { edited ->
                g.scope.launch {
                    editError = try {
                        g.garden.updateEvent(edited)
                        null
                    } catch (x: CancellationException) {
                        throw x
                    } catch (_: EventDateFuture) {
                        res.getString(R.string.plant_entry_future)
                    } catch (x: EventDateBeforeAcquired) {
                        res.getString(R.string.plant_entry_before_acquired, Texts.date(c, x.acquiredOn))
                    } catch (_: Exception) {
                        // A database failure, or a value the dialog should not have offered; the details mean nothing to the person.
                        res.getString(R.string.plant_entry_failed)
                    }
                    if (editError == null) {
                        editing = null
                        // The engine replays from the events, so the plant and Today recompute.
                        g.scheduler.reschedule()
                        g.changed()
                    }
                }
            },
            strategy = status?.let(Texts::strategy) ?: WaterStrategy.DRY_TOP_PART,
        )
    }

    if (askRanOut) {
        AlertDialog(
            onDismissRequest = { askRanOut = false },
            title = { Text(stringResource(R.string.plant_watered_question), Modifier.semantics { heading() }) },
            // Three answers, so they stand in one column at the end, where the dialog's own buttons stand.
            confirmButton = {
                Column(horizontalAlignment = Alignment.End) {
                    for ((label, ran) in ranOutAnswers) {
                        TextButton(onClick = { askRanOut = false; act { g.garden.watered(plantId, ranOutOfBottom = ran) } }) { Text(stringResource(label)) }
                    }
                }
            },
        )
    }

    if (askPhotoSource) {
        AlertDialog(
            onDismissRequest = { askPhotoSource = false },
            title = { Text(stringResource(R.string.photo_add_title), Modifier.semantics { heading() }) },
            text = {
                Column {
                    Text(stringResource(R.string.photo_add_private), style = MaterialTheme.typography.bodySmall)
                    TextAction(stringResource(R.string.photo_camera), {
                        askPhotoSource = false
                        val (file, target) = cameraTarget(c)
                        cameraFile = file.path
                        try {
                            camera.launch(target)
                        } catch (_: ActivityNotFoundException) {
                            cameraFile = null
                            photoMessage = res.getString(R.string.photo_no_camera)
                        }
                    })
                    TextAction(stringResource(R.string.photo_gallery), {
                        askPhotoSource = false
                        gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    })
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { askPhotoSource = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }

    deletePhoto?.let { photo ->
        AlertDialog(
            onDismissRequest = { deletePhoto = null },
            title = { Text(stringResource(R.string.photo_delete_question), Modifier.semantics { heading() }) },
            confirmButton = {
                // The plant reloads once the delete commits: a deleted picture gives its glyph back.
                DeleteButton(onClick = {
                    deletePhoto = null
                    val line = res.getString(R.string.photo_description, Texts.date(c, LocalDate.parse(photo.date)))
                    undo.delete("photo:${photo.id}", res.getString(R.string.deleted, line), res.getString(R.string.undo), res.getString(R.string.delete_failed, line)) {
                        g.outlive {
                            g.garden.deletePhoto(photo.id)
                            g.changed()
                        }
                    }
                })
            },
            dismissButton = { TextButton(onClick = { deletePhoto = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }

    // Waits for the plant to load, so the question always names it.
    val pictureFor = status?.plant?.name
    val photoId = askPicture
    if (photoId != null && pictureFor != null) {
        AlertDialog(
            onDismissRequest = { askPicture = null },
            title = { Text(stringResource(R.string.photo_use_question, pictureFor), Modifier.semantics { heading() }) },
            confirmButton = { TextButton(onClick = { askPicture = null; usePicture(photoId) }) { Text(stringResource(R.string.yes)) } },
            // Stores nothing: the plant keeps what it shows.
            dismissButton = { TextButton(onClick = { askPicture = null }) { Text(stringResource(R.string.photo_not_now)) } },
        )
    }
}

/** The species' accepted name or the archetype's name, when the care database has it. */
private fun plantType(s: PlantStatus, db: CareDb?): String? =
    s.plant.speciesSlug?.let { db?.species(it)?.taxon?.acceptedName }
        ?: s.plant.archetypeId?.let { db?.archetypes?.get(it)?.name }

internal const val PHOTOS_CARD_TAG = "photos_card"

/** The newest photo across the card, cropped to 4:3, with how many there are; a tap opens the viewer. */
@Composable
private fun NewestPhoto(photo: PhotoEntity, count: Int, onOpen: () -> Unit) {
    val c = LocalContext.current
    val g = rememberGraph()
    val date = Texts.date(c, LocalDate.parse(photo.date))
    Column(
        Modifier.fillMaxWidth().clickable(onClickLabel = stringResource(R.string.photos_open), role = Role.Button, onClick = onOpen),
        verticalArrangement = Arrangement.spacedBy(Spacing.grid),
    ) {
        BoxWithConstraints(Modifier.fillMaxWidth().aspectRatio(4f / 3f).clip(RoundedCornerShape(Radius.button))) {
            val w = constraints.maxWidth
            val h = constraints.maxHeight
            val thumb by produceState<Thumb?>(null, photo.file, w, h) {
                value = withContext(Dispatchers.IO) {
                    val file = g.garden.photoFile(photo)
                    Thumb(cover(file, w, h)?.asImageBitmap(), present = file.isFile)
                }
            }
            val t = thumb ?: return@BoxWithConstraints
            when {
                t.bitmap != null -> Image(
                    t.bitmap,
                    contentDescription = stringResource(R.string.photo_description, date),
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop,
                )
                // A backup restore brings the rows back but not the files, which are left out of backups.
                !t.present -> Text(stringResource(R.string.photo_missing), style = MaterialTheme.typography.bodySmall)
                else -> Text(stringResource(R.string.photo_unreadable), style = MaterialTheme.typography.bodySmall)
            }
        }
        Text(pluralStringResource(R.plurals.photos_count, count, count), style = Type.secondary, color = Overgrown.colors.ink)
    }
}

private class Thumb(val bitmap: ImageBitmap?, val present: Boolean)

@Composable
private fun CareInfo(s: PlantStatus, careDb: CareDb?, onReport: () -> Unit) {
    val species = s.plant.speciesSlug?.let { careDb?.species(it) }
    Text(
        when (s.careSource) {
            CareSource.SPECIES -> stringResource(R.string.plant_care_source_species, species?.taxon?.acceptedName ?: s.plant.speciesSlug ?: "")
            CareSource.ARCHETYPE -> stringResource(R.string.plant_care_source_archetype, careDb?.archetypes?.get(s.plant.archetypeId)?.name ?: "")
            CareSource.GENERIC -> stringResource(R.string.plant_care_source_generic)
        },
        style = MaterialTheme.typography.bodySmall,
    )
    // In-ground hardiness is shown only as such: a pot's roots freeze far sooner.
    species?.groupsFor(CareContext.IN_GROUND)?.temperature?.minTempC?.let {
        Text(stringResource(R.string.cold_in_ground, it.toString()), style = MaterialTheme.typography.bodySmall)
    }
    // An archetype carries no toxicity: for a plant known only by its profile, every category is unknown.
    when (s.careSource) {
        CareSource.SPECIES -> species?.toxicity
        CareSource.ARCHETYPE -> Toxicity()
        CareSource.GENERIC -> null
    }?.let { ToxicityInfo(it) }
    if (s.careSource != CareSource.GENERIC) TextAction(stringResource(R.string.plant_report_wrong_data), onReport)
}

/** Each category's toxicity, then the disclaimer every toxicity display carries. Never says "safe". */
@Composable
internal fun ToxicityInfo(t: Toxicity) {
    Text(stringResource(R.string.toxicity_title), style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
    val categories = listOf(
        R.string.toxicity_cats to t.forCats,
        R.string.toxicity_dogs to t.forDogs,
        R.string.toxicity_horses to t.forHorses,
        R.string.toxicity_humans to t.forHumans,
    )
    for ((category, level) in categories) {
        val line = when (level) {
            ToxicityLevel.TOXIC -> R.string.toxicity_toxic
            ToxicityLevel.MILD_IRRITANT -> R.string.toxicity_mild_irritant
            ToxicityLevel.NO_KNOWN_TOXICITY -> R.string.toxicity_no_known
            ToxicityLevel.UNKNOWN -> R.string.toxicity_unknown
        }
        val caution = level == ToxicityLevel.TOXIC || level == ToxicityLevel.MILD_IRRITANT
        Text(
            stringResource(line, stringResource(category)),
            style = MaterialTheme.typography.bodySmall,
            fontWeight = if (caution) FontWeight.SemiBold else null,
            color = if (level == ToxicityLevel.UNKNOWN) Overgrown.colors.muted else Color.Unspecified,
        )
    }
    Text(stringResource(R.string.toxicity_disclaimer), style = MaterialTheme.typography.bodySmall)
}

@Composable
internal fun Calibration(plantId: Long, onHelp: () -> Unit, undo: UndoDelete) {
    val g = rememberGraph()
    val res = LocalContext.current.resources
    val entries by g.garden.calibration(plantId).collectAsState(emptyList())
    // The log form's own text: kept, unseen, while a weighing is edited.
    var grams by rememberSaveable(plantId) { mutableStateOf("") }
    var note by rememberSaveable(plantId) { mutableStateOf("") }
    var error by rememberSaveable(plantId) { mutableStateOf(false) }
    var editing by rememberSaveable(plantId) { mutableStateOf<Long?>(null) }
    // Not saved: a rotation keeps the edit but is no tap on Edit, so it moves neither the page nor the focus.
    var editTaps by remember { mutableIntStateOf(0) }
    // A delete waiting out its Undo is already gone from the list, and the changes between the others follow.
    val shown = entries.filter { "weighing:${it.id}" !in undo.hidden }
    val edited = shown.find { it.id == editing }
    Text(stringResource(R.string.calibration_title), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
    Text(stringResource(R.string.calibration_hint), style = MaterialTheme.typography.bodySmall)
    TextAction(stringResource(R.string.weigh_link), onHelp)
    if (edited != null) {
        WeighingEditor(
            edited, editTaps,
            onSave = { v, n -> editing = null; g.scope.launch { g.garden.updateMass(edited.id, v, n) } },
            onCancel = { editing = null },
        )
    } else {
        OutlinedTextField(
            grams, { grams = it; error = false }, label = { Text(stringResource(R.string.calibration_grams)) }, isError = error,
            singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(note, { note = it }, label = { Text(stringResource(R.string.calibration_note)) }, modifier = Modifier.fillMaxWidth())
        Button(onClick = {
            val v = weighingGrams(grams)
            if (v == null) error = true else g.scope.launch { g.garden.logMass(plantId, v, note.trim()); grams = ""; note = "" }
        }, shape = RoundedCornerShape(Radius.button)) { Text(stringResource(R.string.calibration_log)) }
        if (error) Text(stringResource(R.string.calibration_invalid), color = MaterialTheme.colorScheme.error)
    }
    CalibrationEntries(
        shown, editing,
        onEdit = { editing = it.id; editTaps++ },
        onDelete = { e, line ->
            if (e.id == editing) editing = null
            undo.delete("weighing:${e.id}", res.getString(R.string.deleted, line), res.getString(R.string.undo), res.getString(R.string.delete_failed, line)) {
                g.garden.deleteMass(e.id)
            }
        },
    )
}

/** The logged weighings, newest first, each with Edit and Delete; the one being edited is marked, its fields are in the form above. */
@Composable
internal fun CalibrationEntries(
    entries: List<CalibrationEntity>,
    editing: Long?,
    onEdit: (CalibrationEntity) -> Unit,
    onDelete: (CalibrationEntity, String) -> Unit,
) {
    val c = LocalContext.current
    val changes = remember(entries) { massChanges(entries, TimeZone.currentSystemDefault()) }
    // Nothing at all when empty: an empty list would still take a gap in the card.
    if (entries.isEmpty()) return
    CappedList(WEIGHING_LIST_TAG) {
        for (e in entries.asReversed().take(30)) {
            val line = stringResource(R.string.calibration_entry, Texts.dateTime(c, Instant.fromEpochMilliseconds(e.atEpochMs)), Texts.grams(c, e.grams), e.note)
            HistoryRow(line, onEdit = { onEdit(e) }, onDelete = { onDelete(e, line) }, selected = e.id == editing)
            val change = changes[e.id] ?: continue
            val spoken = massChangeSpoken(c, change)
            // Read in words, not "minus 3 g".
            Text(massChangeText(c, change), Modifier.semantics { contentDescription = spoken }, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold, color = Overgrown.colors.ink)
        }
    }
}

/**
 * The card's form while the weighing [e] is edited, in place of the log form: its grams and note; its time cannot
 * change. Save stays off, with the reason shown, until the grams are valid. Each new [editTaps] scrolls the form into
 * view and focuses the grams.
 */
@Composable
private fun WeighingEditor(e: CalibrationEntity, editTaps: Int, onSave: (Double, String) -> Unit, onCancel: () -> Unit) {
    val c = LocalContext.current
    var grams by rememberSaveable(e.id, stateSaver = TextFieldValue.Saver) {
        val text = Texts.grams(c, e.grams)
        mutableStateOf(TextFieldValue(text, TextRange(text.length)))
    }
    var note by rememberSaveable(e.id) { mutableStateOf(e.note) }
    val v = weighingGrams(grams.text)
    val focus = remember { FocusRequester() }
    val view = remember { BringIntoViewRequester() }
    val window = LocalWindowInfo.current
    LaunchedEffect(editTaps) {
        if (editTaps == 0) return@LaunchedEffect
        // Edit's menu is a window of its own; until it has closed, focusing the field would not open the keyboard.
        snapshotFlow { window.isWindowFocused }.first { it }
        focus.requestFocus()
        view.bringIntoView()
    }
    // Not the whole form: at large text it can be taller than the space over the keyboard, and these two matter most.
    Column(Modifier.bringIntoViewRequester(view), verticalArrangement = Arrangement.spacedBy(Spacing.cardGap)) {
        Text(
            stringResource(R.string.calibration_editing, Texts.dateTime(c, Instant.fromEpochMilliseconds(e.atEpochMs))),
            style = Type.label, color = Overgrown.colors.ink,
        )
        OutlinedTextField(
            grams, { grams = it }, label = { Text(stringResource(R.string.calibration_grams)) }, isError = v == null,
            supportingText = if (v == null) ({ Text(stringResource(R.string.calibration_invalid)) }) else null,
            singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            modifier = Modifier.fillMaxWidth().focusRequester(focus),
        )
    }
    OutlinedTextField(note, { note = it }, label = { Text(stringResource(R.string.calibration_note)) }, modifier = Modifier.fillMaxWidth())
    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.grid * 2)) {
        Button(onClick = { if (v != null) onSave(v, note.trim()) }, enabled = v != null, shape = RoundedCornerShape(Radius.button)) { Text(stringResource(R.string.save)) }
        TextAction(stringResource(R.string.cancel), onCancel, flush = Flush.None)
    }
}

/** Grams for a weighing: a positive number up to [MAX_GRAMS], a comma accepted as the decimal mark. */
internal fun weighingGrams(s: String): Double? = positive(s)?.takeIf { it <= MAX_GRAMS }

/** A prefilled issue in the data repository. */
private fun reportUrl(s: PlantStatus): String {
    val what = s.plant.speciesSlug ?: s.plant.archetypeId ?: "unknown"
    val title = Uri.encode("Wrong data: $what")
    val body = Uri.encode("Entry: $what\n\nWhat is wrong:\n\nSource that shows it (a link and a short quote):\n")
    return "https://github.com/stcksmsh/overgrown-data/issues/new?title=$title&body=$body"
}
