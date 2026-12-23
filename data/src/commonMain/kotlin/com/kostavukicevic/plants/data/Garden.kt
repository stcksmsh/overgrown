// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.room.immediateTransaction
import androidx.room.useWriterConnection
import com.kostavukicevic.plants.caredb.CareDb
import com.kostavukicevic.plants.engine.AlertType
import com.kostavukicevic.plants.engine.Alerts
import com.kostavukicevic.plants.engine.Coefficients
import com.kostavukicevic.plants.engine.Engine
import com.kostavukicevic.plants.engine.LightClass
import com.kostavukicevic.plants.engine.Moisture
import com.kostavukicevic.plants.engine.PotMaterial
import com.kostavukicevic.plants.engine.PotShape
import com.kostavukicevic.plants.engine.RainExposure
import com.kostavukicevic.plants.engine.WeatherDay
import com.kostavukicevic.plants.engine.WeatherQuality
import com.kostavukicevic.plants.engine.WindExposure
import com.kostavukicevic.plants.engine.WindowFacing
import com.kostavukicevic.plants.weather.CachedResponse
import com.kostavukicevic.plants.weather.Climatology
import com.kostavukicevic.plants.weather.Coordinates
import com.kostavukicevic.plants.weather.DailyWeather
import com.kostavukicevic.plants.weather.FallbackState
import com.kostavukicevic.plants.weather.FetchResult
import com.kostavukicevic.plants.weather.OpenMeteo
import com.kostavukicevic.plants.weather.ResponseStore
import com.kostavukicevic.plants.weather.Series
import com.kostavukicevic.plants.weather.WeatherService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.daysUntil
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import kotlinx.datetime.toLocalDateTime
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.BufferedInputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlin.time.Duration
import kotlin.time.Instant

/** The most a pot weighing can be: no pot a person weighs is heavier, so more is a typo. */
const val MAX_GRAMS = 100_000.0

class EventDateFuture(date: LocalDate) : IllegalArgumentException("date is in the future: $date")
class EventDateBeforeAcquired(date: LocalDate, val acquiredOn: LocalDate) :
    IllegalArgumentException("date $date is before the plant was acquired on $acquiredOn")

/** One day of the plant screen's strip; [waterLeft] is 0..1 at the start of the day. [strong] marks a frost day whose root freeze is the severe kind. */
data class OutlookDay(val date: LocalDate, val waterLeft: Double, val frost: Boolean, val rain: Boolean, val heat: Boolean, val strong: Boolean = false)

/**
 * An outdoor plant brought into [inside] while a cold event named it, by the BROUGHT_IN [event]. It may go back to
 * [place] from [outAt], once its last cold night is over (D110).
 */
data class ColdStay(val plant: PlantEntity, val place: PlaceEntity, val inside: PlaceEntity, val event: Long, val outAt: Instant)

/** The app's single entry to stored data, weather and the engine. */
class Garden(
    private val db: GardenDb,
    private val settings: Settings,
    private val weather: WeatherService,
    private val openMeteo: OpenMeteo,
    private val careDb: () -> CareDb?,
    private val now: () -> Instant,
    private val timeZone: () -> TimeZone,
    /** App-private directory holding the photo files; excluded from Auto Backup. */
    private val photoDir: File,
) {
    private val dao = db.dao()

    fun today(): LocalDate = now().toLocalDateTime(timeZone()).date

    val places: Flow<List<PlaceEntity>> get() = dao.places()
    val plants: Flow<List<PlantEntity>> get() = dao.plants()
    fun events(plantId: Long) = dao.eventsFlow(plantId)
    fun calibration(plantId: Long) = dao.calibrationFlow(plantId)
    fun lastFetch(placeId: Long) = dao.lastFetchFlow(placeId)
    suspend fun lastFetchOnce(placeId: Long): Long? = dao.lastFetchFlow(placeId).first()
    /** Every provider whose stored days these places use: fallback is per place, and a place falls back mid-range. */
    suspend fun providers(placeIds: List<Long>): List<String> = dao.providers(placeIds)

    /** A read and the write that depends on it as one step, so no other write lands in between (D172). */
    private suspend fun <T> inTransaction(block: suspend () -> T): T =
        db.useWriterConnection { tx -> tx.immediateTransaction { block() } }

    suspend fun place(id: Long) = dao.place(id)
    suspend fun plant(id: Long) = dao.plant(id)
    suspend fun savePlace(p: PlaceEntity) = dao.upsertPlace(p).let { if (p.id != 0L) p.id else it }
    /**
     * Records the day a plant is added and the day its pot really changes, for the planner's repot advice. Its light
     * counts as set today when the plant is new, when its light or window changed, or when the person [confirmedLight]
     * again, as on bringing it in; the light's seasonal curve starts from that day (D141). A changed width corrects the
     * current one, from the newest SIZED event on; growth is [sized] (D171). With [keepWidth] the width stays the
     * stored one, whatever the caller read before: it may have grown since (D172).
     */
    suspend fun savePlant(edited: PlantEntity, confirmedLight: Boolean = false, keepWidth: Boolean = false): Long {
        requireWidth(edited.canopyWidthCm)
        return inTransaction {
            val stored = if (edited.id != 0L) dao.plant(edited.id) else null
            val p = if (keepWidth && stored != null) edited.copy(canopyWidthCm = stored.canopyWidthCm) else edited
            val day = today().toString()
            val dated = when {
                stored == null -> p.copy(addedOn = day)
                // The nursery pot and root-bound answers are part of the pot here (D65), though the engine does not use them.
                Triple(Planner.pot(stored), stored.inNurseryPot, stored.rootBound) != Triple(Planner.pot(p), p.inNurseryPot, p.rootBound) ->
                    p.copy(potChangedOn = day)
                else -> p
            }
            val lightChanged = stored == null || confirmedLight ||
                Triple(stored.lightClass, stored.lux, stored.windowFacing) != Triple(p.lightClass, p.lux, p.windowFacing)
            val saved = (if (lightChanged) dated.copy(lightSetOn = day) else dated).copy(startWidthCm = stored?.startWidthCm)
            val newestWidth = if (stored != null && stored.canopyWidthCm != p.canopyWidthCm) dao.events(p.id).lastOrNull { it.type == "SIZED" } else null
            val id = if (newestWidth != null) { dao.correctWidth(saved, newestWidth); p.id } else dao.upsertPlant(saved).let { if (p.id != 0L) p.id else it }
            // A plant given another place is no longer where it was brought in to. Without "Taken out", the open move would
            // keep it inside at a new outdoor place, or put it inside again once it is moved back outdoors.
            if (stored != null && stored.placeId != p.placeId) {
                val last = dao.events(id).lastOrNull { it.type == "BROUGHT_IN" || it.type == "TAKEN_OUT" }
                if (last?.type == "BROUGHT_IN") takenOut(id)
            }
            id
        }
    }
    suspend fun deletePlant(id: Long) {
        val photos = dao.photosOf(id)
        dao.deletePlantFully(id)
        deleteFiles(photos.map { it.file })
    }

    /** The plants that keep each place in use, by place id and in name order: its own, and those inside it for the winter. */
    suspend fun placeUsers(): Map<Long, List<PlantEntity>> = statuses().sortedBy { it.plant.name }
        .flatMap { s -> listOfNotNull(s.place.id, s.inside?.id).map { it to s.plant } }
        .groupBy({ it.first }, { it.second })

    /**
     * Deletes a place no plant uses ([placeUsers]); false, and nothing changed, otherwise. Checked in the delete's own
     * transaction, so a plant added or brought in meanwhile is not lost.
     */
    suspend fun deletePlace(id: Long): Boolean = db.useWriterConnection { tx ->
        tx.immediateTransaction {
            if (id in placeUsers()) false else { dao.deletePlaceFully(id); true }
        }
    }
    suspend fun deleteEvent(id: Long) {
        val stored = dao.event(id)
        if (stored?.type == "SIZED") return dao.deleteSized(stored)
        dao.deleteEvent(id)
        if (stored?.type == "REPOTTED") syncLastRepot(stored.plantId)
    }

    /**
     * Changes a logged event's date, answer and drained flag; its plant, type, snooze end and width stay.
     * Refuses a future date, a date before the plant was acquired (the planner starts there and would
     * drop the entry), a check-in without an answer and an answer the planner could not parse, as
     * import does. Throws [EventDateFuture], [EventDateBeforeAcquired] or IllegalArgumentException.
     */
    suspend fun updateEvent(edited: EventEntity) {
        val stored = requireNotNull(dao.event(edited.id)) { "no event ${edited.id}" }
        val plant = requireNotNull(dao.plant(stored.plantId)) { "no plant ${stored.plantId}" }
        // Both parse calls throw IllegalArgumentException on a bad value.
        val date = LocalDate.parse(edited.date)
        if (date > today()) throw EventDateFuture(date)
        val acquiredOn = LocalDate.parse(plant.acquiredOn)
        if (date < acquiredOn) throw EventDateBeforeAcquired(date, acquiredOn)
        if (stored.type == "CHECK_IN") require(edited.moisture != null) { "a check-in needs an answer" }
        edited.moisture?.let(Moisture::valueOf)
        val changed = stored.copy(date = edited.date, moisture = edited.moisture, ranOutOfBottom = edited.ranOutOfBottom)
        if (stored.type == "SIZED") return dao.updateSized(changed)
        dao.updateEvent(changed)
        if (stored.type == "REPOTTED") syncLastRepot(stored.plantId)
    }

    /** Keeps the plant's last repot on its latest repot entry, or none, so the reminder follows the history. */
    private suspend fun syncLastRepot(plantId: Long) = inTransaction {
        dao.plant(plantId)?.let { plant ->
            val last = dao.events(plantId).lastOrNull { it.type == "REPOTTED" }?.date
            dao.upsertPlant(plant.copy(lastRepotOn = last))
        }
    }

    suspend fun watered(plantId: Long, ranOutOfBottom: Boolean, moisture: String? = null) =
        dao.insertEvent(EventEntity(plantId = plantId, date = today().toString(), type = "WATERED", ranOutOfBottom = ranOutOfBottom, moisture = moisture))

    suspend fun checkIn(plantId: Long, moisture: String) =
        dao.insertEvent(EventEntity(plantId = plantId, date = today().toString(), type = "CHECK_IN", moisture = moisture))

    suspend fun snooze(plantId: Long, days: Int = 1) =
        dao.insertEvent(EventEntity(plantId = plantId, date = today().toString(), type = "SNOOZED", snoozedUntil = today().plus(DatePeriod(days = days)).toString()))

    suspend fun moved(plantId: Long) = dao.insertEvent(EventEntity(plantId = plantId, date = today().toString(), type = "MOVED"))

    /**
     * An outdoor plant brought into the indoor place [placeId] for a while; a later one replaces the place. Only an
     * outdoor plant, and only into an indoor place: anything else throws IllegalArgumentException. Checked in the
     * insert's own transaction, so a plant or place deleted meanwhile gets no move.
     */
    suspend fun broughtInside(plantId: Long, placeId: Long): Long {
        // The replay only reads, so it stays outside the write transaction.
        val cold = dao.plant(plantId)?.let { lastColdNight(it) } != null
        val id = inTransaction {
            val plant = requireNotNull(dao.plant(plantId)) { "no plant $plantId" }
            require(dao.place(plant.placeId)?.outdoor == true) { "plant $plantId is not outdoors" }
            require(dao.place(placeId)?.outdoor == false) { "place $placeId is not an indoor place" }
            dao.insertEvent(EventEntity(plantId = plantId, date = today().toString(), type = "BROUGHT_IN", placeId = placeId))
        }
        // Only a stay begun while a cold event names the plant earns a "Take it back out" prompt (D110).
        if (cold) settings.addColdStay(id)
        return id
    }

    /**
     * The last cold night from today that [plant] would have outside, inside or not: the date of its latest cold,
     * frost or root-freeze alert, the night ending on that morning (D92). Null when none is ahead.
     */
    private suspend fun lastColdNight(plant: PlantEntity): LocalDate? {
        val place = dao.place(plant.placeId)?.takeIf { it.outdoor } ?: return null
        // Without the places, no BROUGHT_IN resolves, so this is the plant as if it had stayed out.
        val outside = Planner.status(plant, place, dao.events(plant.id), dao.weather(place.id), dao.climatology(place.id), careDb(), today())
        return outside.alerts.filter { it.type.kind() == AlertKind.COLD && it.date >= today() }.maxOfOrNull { it.date }
    }

    /**
     * Where [plantId] goes when it is brought inside in one tap: the indoor place it last went to, if that is still an
     * indoor place, else the only indoor place there is. Null when neither is known.
     */
    suspend fun lastIndoorPlace(plantId: Long): PlaceEntity? {
        val indoor = dao.allPlaces().filter { !it.outdoor }
        val last = dao.events(plantId).lastOrNull { it.type == "BROUGHT_IN" }?.placeId
        return indoor.find { it.id == last } ?: indoor.singleOrNull()
    }

    /**
     * The plants inside since a cold event named them, from [statuses], each with the moment it may go back out: the
     * morning ([morningAt]) after its last cold night, or of today once the forecast shows no cold night ahead. With no
     * forecast for the coming night, nothing says the cold has passed: the stay is kept but has no moment yet. A stay
     * that ended, or was replaced by a later move, is forgotten.
     */
    suspend fun coldStays(statuses: List<PlantStatus>, morningAt: (PlaceEntity, LocalDate) -> Instant): List<ColdStay> {
        val stored = settings.coldStays.first()
        if (stored.isEmpty()) return emptyList()
        val today = today()
        val out = ArrayList<ColdStay>()
        val kept = HashSet<Long>()
        for (s in statuses) {
            val inside = s.inside ?: continue
            val event = dao.events(s.plant.id).lastOrNull { it.type == "BROUGHT_IN" }?.id ?: continue
            if (event !in stored) continue
            kept += event
            val night = lastColdNight(s.plant)
                ?: today.takeIf { dao.weather(s.place.id).any { LocalDate.parse(it.date) > today } }
                ?: continue
            out += ColdStay(s.plant, s.place, inside, event, morningAt(s.place, maxOf(night, today)))
        }
        settings.keepColdStays(kept)
        return out
    }

    /** [ColdStay]s whose take-out time has come. */
    suspend fun takeOuts(statuses: List<PlantStatus>, morningAt: (PlaceEntity, LocalDate) -> Instant): List<ColdStay> =
        coldStays(statuses, morningAt).filter { it.outAt <= now() }

    /** The plant is back at its own place from today. */
    suspend fun takenOut(plantId: Long) = dao.insertEvent(EventEntity(plantId = plantId, date = today().toString(), type = "TAKEN_OUT"))

    suspend fun fed(plantId: Long) = dao.insertEvent(EventEntity(plantId = plantId, date = today().toString(), type = "FED"))

    /** The plant is [widthCm] wide from today, grown or not; the days before keep the width they had (D171). */
    suspend fun sized(plantId: Long, widthCm: Double): Long {
        requireWidth(widthCm)
        return dao.insertSized(EventEntity(plantId = plantId, date = today().toString(), type = "SIZED", widthCm = widthCm))
    }

    /** The plant to ask "Has it grown?" today ([Planner.growthQuestion]); not one of [asked], which need water or a soil check. */
    suspend fun growthQuestion(asked: Set<Long>): PlantEntity? {
        val notNow = settings.growthNotNow.first()
        val facts = dao.allPlants().mapNotNull { p ->
            val place = dao.place(p.placeId) ?: return@mapNotNull null
            GrowthFacts(
                p, place, Planner.season(p, place, careDb()),
                lastSized = dao.events(p.id).filter { it.type == "SIZED" }.maxOfOrNull { LocalDate.parse(it.date) },
                notNow = notNow[p.id], asked = p.id in asked,
            )
        }
        return Planner.growthQuestion(facts, today())
    }

    /** "Not now" on the growth question about [plantId]. */
    suspend fun growthNotNow(plantId: Long) = settings.setGrowthNotNow(plantId, today())

    private fun requireWidth(cm: Double) = require(cm > 0 && cm.isFinite()) { "width must be a positive number of cm" }

    suspend fun repotted(plantId: Long) {
        inTransaction {
            dao.insertEvent(EventEntity(plantId = plantId, date = today().toString(), type = "REPOTTED"))
            dao.plant(plantId)?.let { dao.upsertPlant(it.copy(lastRepotOn = today().toString())) }
        }
    }

    fun photos(plantId: Long) = dao.photosFlow(plantId)
    fun photoFile(photo: PhotoEntity) = File(photoDir, photo.file)

    /** Shows [photoId], one of the plant's own photos, in place of its glyph; null goes back to the glyph. */
    suspend fun setPicture(plantId: Long, photoId: Long?) {
        if (photoId != null) require(dao.photo(photoId)?.plantId == plantId) { "photo $photoId is not of plant $plantId" }
        dao.setPicture(plantId, photoId)
    }

    /** The file of the plant's picture, or null when it shows its glyph. The file itself may be missing or unreadable. */
    suspend fun pictureFile(plant: PlantEntity): File? =
        plant.pictureId?.let { dao.photo(it) }?.takeIf { it.plantId == plant.id }?.let(::photoFile)

    /** Stores the image bytes as they are, under a new name, and records them for the plant on the given day. */
    suspend fun addPhoto(plantId: Long, bytes: ByteArray, date: LocalDate = today()): Long {
        require(bytes.isNotEmpty()) { "empty photo" }
        val name = UUID.randomUUID().toString() + extension(bytes)
        val file = File(photoDir, name)
        withContext(Dispatchers.IO) {
            photoDir.mkdirs()
            file.writeBytes(bytes)
        }
        return try {
            dao.insertPhoto(PhotoEntity(plantId = plantId, date = date.toString(), file = name))
        } catch (e: Exception) {
            withContext(Dispatchers.IO) { file.delete() }
            throw e
        }
    }

    suspend fun deletePhoto(id: Long) {
        val photo = dao.photo(id) ?: return
        dao.deletePhotoFully(id)
        deleteFiles(listOf(photo.file))
    }

    // NonCancellable: a rollback or cleanup that stops halfway leaves orphan files or rows without files.
    private suspend fun deleteFiles(names: Collection<String>) = withContext(NonCancellable + Dispatchers.IO) {
        for (name in names) File(photoDir, name).delete()
    }

    private fun extension(b: ByteArray) = when {
        b.size >= 2 && b[0] == 0xFF.toByte() && b[1] == 0xD8.toByte() -> ".jpg"
        b.size >= 4 && b[0] == 0x89.toByte() && b[1] == 'P'.code.toByte() && b[2] == 'N'.code.toByte() && b[3] == 'G'.code.toByte() -> ".png"
        else -> ""
    }

    suspend fun logMass(plantId: Long, grams: Double, note: String = "") {
        require(grams > 0 && grams.isFinite()) { "mass must be a positive number of grams" }
        dao.insertCalibration(CalibrationEntity(plantId = plantId, atEpochMs = now().toEpochMilliseconds(), grams = grams, note = note))
    }

    /** Changes a weighing's grams and note; its time stays. Positive and at most [MAX_GRAMS], as the screen allows. */
    suspend fun updateMass(id: Long, grams: Double, note: String) {
        require(grams > 0 && grams <= MAX_GRAMS) { "mass must be between 0 and $MAX_GRAMS g" }
        dao.updateCalibration(id, grams, note)
    }

    suspend fun deleteMass(id: Long) = dao.deleteCalibration(id)

    private val refreshing = Mutex()

    /**
     * Fetches weather for every outdoor place. In the background only Open-Meteo is asked.
     * One refresh at a time, so two quick triggers never ask a provider twice.
     */
    suspend fun refreshWeather(foreground: Boolean): Map<Long, FetchResult> = refreshing.withLock { refreshAll(foreground) }

    private suspend fun refreshAll(foreground: Boolean): Map<Long, FetchResult> {
        val out = LinkedHashMap<Long, FetchResult>()
        // Indoor advice needs no weather: an indoor-only garden makes no request.
        for (place in dao.allPlaces().filter { it.outdoor }) {
            val at = Coordinates.of(place.latitude, place.longitude)
            val result = weather.fetch(at, foreground)
            when (result) {
                is FetchResult.Fresh -> store(place.id, result.provider.name, result.days, result.fetchedAt)
                else -> Unit
            }
            if (foreground && dao.climatology(place.id).isEmpty()) fetchClimatology(place.id, at)
            out[place.id] = result
        }
        return out
    }

    private suspend fun store(placeId: Long, provider: String, days: List<DailyWeather>, fetchedAt: Instant) {
        dao.upsertWeather(days.map {
            WeatherDayEntity(placeId, it.date.toString(), it.tMinC, it.tMaxC, it.precipitationMm, it.meanWindMs, it.meanRelativeHumidityPct, it.et0Mm, provider, fetchedAt.toEpochMilliseconds())
        })
    }

    /** Five years of history, once per place, to fill gaps with monthly means. */
    private suspend fun fetchClimatology(placeId: Long, at: Coordinates) {
        val end = today().minus(DatePeriod(days = 7))
        val start = end.minus(DatePeriod(years = 5))
        val history = openMeteo.archive(at, start, end).getOrNull() ?: return
        val clim = Climatology.from(history)
        dao.upsertClimatology(clim.months.map { (m, d) ->
            ClimatologyEntity(placeId, m.ordinal + 1, d.tMinC, d.tMaxC, d.precipitationMm, d.meanWindMs, d.meanRelativeHumidityPct, d.et0Mm)
        })
    }

    /** [plantId]'s status, planned [days] ahead; past the forecast outdoors, on typical weather. */
    suspend fun status(plantId: Long, days: Int = Planner.FORECAST_DAYS): PlantStatus? {
        val plant = dao.plant(plantId) ?: return null
        val place = dao.place(plant.placeId) ?: return null
        val events = dao.events(plantId)
        val places = if (events.any { it.type == "BROUGHT_IN" }) dao.allPlaces() else emptyList()
        return Planner.status(plant, place, events, dao.weather(place.id), dao.climatology(place.id), careDb(), today(), places, days)
    }

    suspend fun statuses(): List<PlantStatus> = dao.allPlants().mapNotNull { status(it.id) }

    /**
     * The next [Planner.FORECAST_DAYS] days from today if nothing more is logged: water left at the
     * start of each day, and frost, rain and heat marks from a fetched forecast only, so none
     * indoors, for a plant brought inside, or on days filled from climatology. Frost is marked on the days
     * the plant gets a cold alert named frost (frost or root freeze), so never where the alert says nothing.
     */
    suspend fun outlook(status: PlantStatus): List<OutlookDay> {
        val today = today()
        val end = today.plus(DatePeriod(days = Planner.FORECAST_DAYS - 1))
        val place = status.place
        val outside = place.outdoor && status.inside == null
        val days = if (outside) outdoorDays(place.id, today, end) else Planner.indoorDays(today, end)
        var state = status.state
        val frostNamed = setOf(AlertType.FROST, AlertType.ROOT_FREEZE_CAUTION, AlertType.ROOT_FREEZE_STRONG)
        return days.map { day ->
            val forecast = outside && day.quality == WeatherQuality.FORECAST
            val alerts = if (forecast) Alerts.forecastAlerts(status.engine, listOf(day)) else emptyList()
            OutlookDay(
                date = day.date,
                waterLeft = 1 - state.depletion,
                frost = alerts.any { it.type in frostNamed },
                rain = forecast && day.precipitationMm >= Coefficients.RAIN_MIN_MM,
                heat = forecast && day.tMaxC >= Coefficients.HEAT_ALERT_MAX_C,
                strong = alerts.any { it.type == AlertType.ROOT_FREEZE_STRONG },
            ).also { state = Engine.advance(status.engine, state, day) }
        }
    }

    /**
     * The fetched forecast days from today for the outdoor place [placeId], as the cold alerts read them: days filled
     * from climatology are not a forecast. Empty indoors, for an unknown place, or with no forecast stored.
     */
    suspend fun forecast(placeId: Long): List<WeatherDay> {
        val place = dao.place(placeId)?.takeIf { it.outdoor } ?: return emptyList()
        val today = today()
        return outdoorDays(place.id, today, today.plus(DatePeriod(days = Planner.FORECAST_DAYS - 1)))
            .filter { it.quality != WeatherQuality.CLIMATOLOGY_FILL }
    }

    private suspend fun outdoorDays(placeId: Long, today: LocalDate, end: LocalDate): List<WeatherDay> {
        val stored = dao.weather(placeId).associate { LocalDate.parse(it.date) to Planner.daily(it) }
        return Series.build(stored, from = today, to = end, today = today, climatology = Planner.climatology(dao.climatology(placeId)))
    }

    /** Today's alert events, one per weather event, without those the person marked Done or dismissed today. */
    suspend fun alertEvents(): List<AlertEvent> = alertEvents(statuses())

    /** [alertEvents] for statuses the caller already has. */
    suspend fun alertEvents(statuses: List<PlantStatus>): List<AlertEvent> {
        val day = today()
        var visible = emptyList<AlertEvent>()
        settings.updateAlertAcks { acks -> applyAcks(alertEvents(statuses, day), acks, day).also { visible = it.first }.second }
        return visible
    }

    /** "I protected the plants": hidden for the event's whole range unless it gets worse or reaches another plant. */
    suspend fun done(event: AlertEvent) = settings.updateAlertAcks { acked(it, event, dismissedOn = null) }

    /** "Not now": hidden for today. */
    suspend fun dismiss(event: AlertEvent) = settings.updateAlertAcks { acked(it, event, dismissedOn = today()) }

    // ---- Away -----------------------------------------------------------------------------

    /**
     * The day a trip saved now starts by default: today, or tomorrow from [AwayPeriod.LEAVE_TOMORROW_FROM], when
     * the person is more likely packing for a morning departure.
     */
    fun defaultLeave(): LocalDate {
        val local = now().toLocalDateTime(timeZone())
        return if (local.time >= AwayPeriod.LEAVE_TOMORROW_FROM) local.date.plus(DatePeriod(days = 1)) else local.date
    }

    /** The stored trip until the morning of its return day, which ends it; an ended one is removed here. */
    suspend fun away(): AwayPeriod? {
        val p = settings.away.first() ?: return null
        if (p.back > today()) return p
        settings.clearAway()
        return null
    }

    /** How long until [day] starts here; negative once it has. */
    fun timeUntil(day: LocalDate): Duration = day.atStartOfDayIn(timeZone()) - now()

    /** Stores a trip, replacing any other. */
    suspend fun setAway(p: AwayPeriod) = settings.setAway(p)

    /** "I'm back": the trip ends now. */
    suspend fun endAway() = settings.clearAway()

    /**
     * "Before you go" for the stored trip, from [statuses] and the [visible] alert events; null when there is none to
     * show. For a trip back after the forecast, each plant's next watering is planned up to the return, on typical
     * weather past the forecast.
     */
    suspend fun beforeYouGo(statuses: List<PlantStatus>, visible: List<AlertEvent>): BeforeYouGo? {
        val trip = away() ?: return null
        val today = today()
        val days = today.daysUntil(trip.back)
        val planned = if (days <= Planner.FORECAST_DAYS) statuses else statuses.map { s -> s.copy(nextPrompt = status(s.plant.id, days)?.nextPrompt) }
        return beforeYouGo(planned, visible, trip, today, settings.awayTicks.first())
    }

    /**
     * Ticks a "Before you go" line, [WaterBefore.tick] or [ProtectBefore.tick], today, for the stored trip. [event] is
     * the watering or soil check the tick logged ([checked] for a check), which unticking deletes.
     */
    suspend fun tickBefore(tick: String, event: Long? = null, checked: Boolean = false) =
        settings.tickAway(tickedOn(tick, today(), event, checked))

    /** Unticks a "Before you go" line, whenever it was ticked, and deletes the event the tick logged, so it is undone. */
    suspend fun untickBefore(tick: String) {
        val logged = settings.awayTicks.first().filter { it.startsWith("$tick@") }.mapNotNull(::tickedEvent)
        settings.untickAway(tick)
        logged.forEach { deleteEvent(it) }
    }

    // ---- Export, import, calibration CSV ------------------------------------------------

    private val json = Json { prettyPrint = true; ignoreUnknownKeys = true; encodeDefaults = true }

    suspend fun exportJson(appVersion: String): String = json.encodeToString(
        Export.serializer(),
        Export(
            format = Export.FORMAT, version = Export.VERSION, appVersion = appVersion, exportedAt = now().toString(),
            places = dao.allPlaces(), plants = dao.allPlants(), events = dao.allEvents(),
            weather = dao.allWeather(), calibration = dao.allCalibration(), photos = dao.allPhotos(),
        ),
    )

    /**
     * The full export: a zip with [Export.ZIP_JSON] and every photo file under [Export.ZIP_PHOTOS].
     * Closes [out]. A photo whose file is gone is still listed in the JSON; import skips it.
     */
    suspend fun exportZip(appVersion: String, out: OutputStream) = out.use {
        val text = exportJson(appVersion)
        val photos = dao.allPhotos()
        withContext(Dispatchers.IO) {
            ZipOutputStream(out).use { zip ->
                zip.putNextEntry(ZipEntry(Export.ZIP_JSON))
                zip.write(text.encodeToByteArray())
                zip.closeEntry()
                for (p in photos) {
                    val f = File(photoDir, p.file)
                    if (!f.isFile) continue
                    zip.putNextEntry(ZipEntry(Export.ZIP_PHOTOS + p.file))
                    f.inputStream().use { it.copyTo(zip) }
                    zip.closeEntry()
                }
            }
        }
    }

    /**
     * Replaces everything with a zip export or a plain JSON export, in one transaction: a bad file changes nothing.
     * Returns how many photos were left out because the file did not contain their image.
     */
    suspend fun import(input: InputStream): Int {
        val source = BufferedInputStream(input)
        val zip = withContext(Dispatchers.IO) {
            source.mark(2)
            (source.read() == 'P'.code && source.read() == 'K'.code).also { source.reset() }
        }
        if (!zip) return importJson(withContext(Dispatchers.IO) { readBounded(source, MAX_JSON_BYTES).decodeToString() })

        val staging = File(photoDir.path + ".import")
        try {
            val text = withContext(Dispatchers.IO) {
                staging.deleteRecursively()
                staging.mkdirs()
                var text: String? = null
                var entries = 0
                var total = 0L
                ZipInputStream(source).use { z ->
                    while (true) {
                        val entry = z.nextEntry ?: break
                        val name = entry.name
                        require(++entries <= MAX_ZIP_ENTRIES) { "too many entries in the file" }
                        require(safeEntry(name)) { "unsafe path in the file: $name" }
                        when {
                            name == Export.ZIP_JSON -> text = readBounded(z, MAX_JSON_BYTES).also { total += it.size }.decodeToString()
                            entry.isDirectory -> Unit
                            name.startsWith(Export.ZIP_PHOTOS) -> {
                                val file = name.removePrefix(Export.ZIP_PHOTOS)
                                require(SAFE_NAME.matches(file)) { "unexpected entry in the file: $name" }
                                total += File(staging, file).outputStream().use { copyBounded(z, it, MAX_PHOTO_BYTES) }
                            }
                        }
                        require(total <= MAX_ZIP_TOTAL_BYTES) { "the file is too large" }
                    }
                }
                text ?: throw IllegalArgumentException("no ${Export.ZIP_JSON} in the file")
            }
            return replace(parse(text), staging)
        } finally {
            withContext(NonCancellable + Dispatchers.IO) { staging.deleteRecursively() }
        }
    }

    /** A plain JSON export. Its photos have no image here, so none is kept. */
    suspend fun importJson(text: String): Int = replace(parse(text), null)

    private fun parse(text: String): Export {
        val e = json.decodeFromString(Export.serializer(), text)
        require(e.format == Export.FORMAT) { "not an Overgrown export" }
        require(e.version <= Export.VERSION) { "export version ${e.version} is newer than this app" }
        // Before version 3 the light was the place's: each plant takes its place's, as the database migration does.
        val lit = if (e.version >= 3) e else {
            val byId = e.places.associateBy { it.id }
            e.copy(plants = e.plants.map { p -> byId[p.placeId]?.let { p.copy(lightClass = it.lightClass, lux = it.lux) } ?: p })
        }
        // Before version 5 no light had a set day: each counts as set on the import day, as the database migration does (D141).
        val dated = if (e.version >= 5) lit else lit.copy(plants = lit.plants.map { it.copy(lightSetOn = today().toString()) })
        // Before version 6 there was no start width and no history that could need one (D172).
        val upgraded = if (e.version >= 6) dated else dated.copy(plants = dated.plants.map { it.copy(startWidthCm = null) })
        // Only an outdoor plant goes inside, and only into an indoor place. A move into a place that is not in the file,
        // or that is not indoors, or of a plant that is not outdoors, counts as outside. The app writes such moves
        // itself when a place is deleted or a place or plant changes kind later, so they are kept as history, not
        // refused; their place id is cleared so no later edit or reused id can take the plant in again.
        val places = upgraded.places.associateBy { it.id }
        val plantOutdoor = upgraded.plants.associate { it.id to (places[it.placeId]?.outdoor == true) }
        val placed = upgraded.copy(
            // A warmth this app does not know, from a later or edited file, reads as the default rather than refusing the file.
            places = upgraded.places.map { if (Warmth.of(it.warmth).name != it.warmth) it.copy(warmth = Warmth.WARM.name) else it },
            events = upgraded.events.map { ev ->
                val into = ev.placeId?.let(places::get)
                if (ev.placeId != null && (into?.outdoor != false || plantOutdoor[ev.plantId] != true)) ev.copy(placeId = null) else ev
            },
        )
        validate(placed) // before anything is replaced: a bad file changes nothing
        return placed
    }

    /**
     * New photo files are copied in first and removed again if the database refuses the import;
     * the old ones are deleted only after it succeeded. Returns how many photos had no image in [staging].
     */
    private suspend fun replace(parsed: Export, staging: File?): Int {
        val (photos, missing) = parsed.photos.partition { staging != null && File(staging, it.file).isFile }
        val old = dao.allPhotos().map { it.file }.toSet()
        // Files this import created, removed again if anything fails before the database accepts it.
        val copied = mutableListOf<String>()
        try {
            withContext(Dispatchers.IO) {
                photoDir.mkdirs()
                // Checked up front so a full disk refuses the import instead of failing halfway through the copies.
                val needed = photos.sumOf { File(staging, it.file).length() }
                if (needed + FREE_SPACE_MARGIN_BYTES > photoDir.usableSpace) throw java.io.IOException("not enough free space for the photos")
                for (p in photos) {
                    // Names are random, so a live file with this name is this same photo: never overwrite it.
                    if (p.file in old && File(photoDir, p.file).isFile) continue
                    copied += p.file
                    File(staging, p.file).copyTo(File(photoDir, p.file), overwrite = true)
                }
            }
            // A picture whose photo was left out, or is another plant's, gives the plant its glyph back.
            val photoOwner = photos.associate { it.id to it.plantId }
            val plants = parsed.plants.map { p -> if (p.pictureId != null && photoOwner[p.pictureId] != p.id) p.copy(pictureId = null) else p }
            dao.replaceAll(parsed.places, plants, parsed.events, parsed.weather, parsed.calibration, photos)
        } catch (t: Throwable) {
            deleteFiles(copied)
            throw t
        }
        // These hold ids, which now name the imported events and plants: an untick, a stay's end or a "Not now" would
        // touch the wrong one.
        settings.forgetEventIds()
        deleteFiles(old - photos.map { it.file }.toSet())
        return missing.size
    }

    /** Reads at most [limit] bytes; a larger stream refuses the file instead of filling memory. */
    private fun readBounded(input: InputStream, limit: Long): ByteArray =
        java.io.ByteArrayOutputStream().also { copyBounded(input, it, limit) }.toByteArray()

    private fun copyBounded(input: InputStream, out: OutputStream, limit: Long): Long {
        val buffer = ByteArray(64 * 1024)
        var copied = 0L
        while (true) {
            val n = input.read(buffer)
            if (n < 0) return copied
            copied += n
            require(copied <= limit) { "an entry in the file is too large" }
            out.write(buffer, 0, n)
        }
    }

    /** Zip slip: an entry that could land outside the staging directory refuses the whole file. */
    private fun safeEntry(name: String) =
        !name.startsWith("/") && !name.startsWith("\\") && !(name.length > 1 && name[1] == ':') &&
            name.split('/', '\\').none { it == ".." }

    /** Every value the planner will parse, checked now; throws IllegalArgumentException naming the first bad one. */
    private fun validate(e: Export) {
        fun date(s: String?, what: String) = require(s != null && runCatching { LocalDate.parse(s) }.isSuccess) { "bad date in $what: $s" }
        val placeIds = e.places.map { it.id }.toSet()
        for (p in e.places) {
            require(p.latitude in -90.0..90.0 && p.longitude in -180.0..180.0) { "bad coordinates for place ${p.id}" }
            require(runCatching { RainExposure.valueOf(p.rainExposure); WindExposure.valueOf(p.windExposure) }.isSuccess) { "bad exposure for place ${p.id}" }
            // No longer read since version 3, but still stored, so still checked.
            p.lightClass?.let { require(runCatching { LightClass.valueOf(it) }.isSuccess) { "bad light class for place ${p.id}" } }
        }
        val plantIds = e.plants.map { it.id }.toSet()
        val withStartWidth = e.plants.filter { it.startWidthCm != null }.map { it.id }.toSet()
        for (p in e.plants) {
            require(p.placeId in placeIds) { "plant ${p.id} refers to a missing place" }
            require(p.canopyWidthCm > 0 && p.potVolumeL > 0 && (p.potWidthCm ?: 1.0) > 0) { "plant ${p.id} has a non-positive size" }
            p.startWidthCm?.let { require(it > 0 && it.isFinite()) { "bad start width for plant ${p.id}" } }
            require(runCatching { PotShape.valueOf(p.potShape); PotMaterial.valueOf(p.potMaterial) }.isSuccess) { "bad pot for plant ${p.id}" }
            p.lightClass?.let { require(runCatching { LightClass.valueOf(it) }.isSuccess) { "bad light class for plant ${p.id}" } }
            p.lux?.let { require(it.isFinite() && it >= 0) { "bad lux for plant ${p.id}" } }
            p.windowFacing?.let { require(runCatching { WindowFacing.valueOf(it) }.isSuccess) { "bad window direction for plant ${p.id}" } }
            p.lightSetOn?.let { date(it, "plant ${p.id}") }
            date(p.acquiredOn, "plant ${p.id}")
            p.lastRepotOn?.let { date(it, "plant ${p.id}") }
            p.addedOn?.let { date(it, "plant ${p.id}") }
            p.potChangedOn?.let { date(it, "plant ${p.id}") }
        }
        for (ev in e.events) {
            require(ev.plantId in plantIds) { "event ${ev.id} refers to a missing plant" }
            date(ev.date, "event ${ev.id}")
            val types = setOf("WATERED", "CHECK_IN", "MOVED", "REPOTTED", "SNOOZED", "FED") +
                (if (e.version >= 4) setOf("BROUGHT_IN", "TAKEN_OUT") else emptySet()) +
                (if (e.version >= 6) setOf("SIZED") else emptySet())
            require(ev.type in types) { "unknown event type ${ev.type}" }
            require(ev.placeId == null || ev.type == "BROUGHT_IN") { "event ${ev.id} names a place" }
            require(ev.widthCm == null || ev.type == "SIZED") { "event ${ev.id} names a width" }
            if (ev.type == "SIZED") {
                require(ev.widthCm != null) { "event ${ev.id} has no width" }
                require(ev.widthCm > 0 && ev.widthCm.isFinite()) { "bad width in event ${ev.id}" }
                require(ev.plantId in withStartWidth) { "plant ${ev.plantId} has a width in event ${ev.id} but no start width" }
            }
            if (ev.type == "CHECK_IN") require(ev.moisture != null) { "check-in ${ev.id} has no answer" }
            ev.moisture?.let { require(runCatching { Moisture.valueOf(it) }.isSuccess) { "bad answer in event ${ev.id}" } }
            ev.snoozedUntil?.let { date(it, "event ${ev.id}") }
        }
        for (w in e.weather) {
            require(w.placeId in placeIds) { "weather refers to a missing place" }
            date(w.date, "weather")
        }
        for (c in e.calibration) require(c.plantId in plantIds && c.grams > 0) { "bad calibration reading ${c.id}" }
        for (p in e.photos) {
            require(p.plantId in plantIds) { "photo ${p.id} refers to a missing plant" }
            date(p.date, "photo ${p.id}")
            require(SAFE_NAME.matches(p.file)) { "bad file name for photo ${p.id}" }
        }
    }

    suspend fun calibrationCsv(): String = buildString {
        appendLine("plant_id,plant_name,timestamp_utc,grams,note")
        val names = dao.allPlants().associate { it.id to it.name }
        for (c in dao.allCalibration()) {
            appendLine(listOf(c.plantId.toString(), csv(names[c.plantId] ?: ""), Instant.fromEpochMilliseconds(c.atEpochMs).toString(), c.grams.toString(), csv(c.note)).joinToString(","))
        }
    }

    private fun csv(s: String) = if (s.any { it == ',' || it == '"' || it == '\n' }) "\"" + s.replace("\"", "\"\"") + "\"" else s
}

@Serializable
data class Export(
    val format: String,
    val version: Int,
    val appVersion: String,
    val exportedAt: String,
    val places: List<PlaceEntity>,
    val plants: List<PlantEntity>,
    val events: List<EventEntity>,
    val weather: List<WeatherDayEntity>,
    val calibration: List<CalibrationEntity>,
    /** Absent in version 1 exports. */
    val photos: List<PhotoEntity> = emptyList(),
) {
    companion object {
        const val FORMAT = "overgrown-export"
        /**
         * 2 added photos. 3 moved the light from the place to the plant. 4 added bringing a plant inside and taking it out.
         * 5 added the plant's window direction and the day its light was set. 6 added the SIZED event with
         * its width, and the plant's start width.
         */
        const val VERSION = 6
        /** Zip layout: the JSON at the root, photo files in a folder beside it. */
        const val ZIP_JSON = "garden.json"
        const val ZIP_PHOTOS = "photos/"
    }
}

/** A plain file name: letters, digits, dot, dash, underscore, not starting with a dot. */
private val SAFE_NAME = Regex("[A-Za-z0-9][A-Za-z0-9._-]*")

/*
 * Import limits, far above any real garden (stored photos are at most about 4 MB, garden.json a few MB after
 * years of use) but low enough that a damaged or hostile file is refused before it fills memory or storage.
 * Sizes count the bytes actually inflated, not what the zip claims.
 */
internal const val MAX_JSON_BYTES = 32L * 1024 * 1024
internal const val MAX_PHOTO_BYTES = 32L * 1024 * 1024
internal const val MAX_ZIP_TOTAL_BYTES = 1L * 1024 * 1024 * 1024

/** Left free after an import's photo copies, so the database and the rest of the phone can still write. */
private const val FREE_SPACE_MARGIN_BYTES = 64L * 1024 * 1024
internal const val MAX_ZIP_ENTRIES = 20_000

/** Weather client cache in the database. */
class DbResponseStore(private val dao: GardenDao) : ResponseStore {
    override suspend fun load(key: String) = dao.response(key)?.let {
        CachedResponse(
            body = it.body,
            fetchedAt = Instant.fromEpochMilliseconds(it.fetchedAtEpochMs),
            expires = it.expiresEpochMs?.let(Instant::fromEpochMilliseconds),
            lastModified = it.lastModified,
            notBefore = it.notBeforeEpochMs?.let(Instant::fromEpochMilliseconds),
            consecutiveFailures = it.consecutiveFailures,
        )
    }

    override suspend fun save(key: String, value: CachedResponse) = dao.upsertResponse(
        ResponseEntity(
            key = key, body = value.body,
            fetchedAtEpochMs = value.fetchedAt.toEpochMilliseconds().coerceAtLeast(0),
            expiresEpochMs = value.expires?.toEpochMilliseconds(),
            lastModified = value.lastModified,
            notBeforeEpochMs = value.notBefore?.toEpochMilliseconds(),
            consecutiveFailures = value.consecutiveFailures,
        ),
    )
}

/** Settings in DataStore. */
class Settings(private val store: DataStore<Preferences>) : FallbackState {
    private val fallbackKey = booleanPreferencesKey("weather_fallback")
    private val failuresKey = intPreferencesKey("weather_failures")
    private val installSeedKey = longPreferencesKey("install_seed")
    private val developerKey = booleanPreferencesKey("developer_mode")
    private val alertAcksKey = stringPreferencesKey("alert_acks")
    private val reminderMinuteKey = intPreferencesKey("reminder_minute")
    private val themeKey = stringPreferencesKey("theme")
    private val weighingKey = booleanPreferencesKey("weighing")
    private val borisVoiceKey = booleanPreferencesKey("boris_voice")
    private val awayLeaveKey = stringPreferencesKey("away_leave")
    private val awayBackKey = stringPreferencesKey("away_back")
    private val awayTicksKey = stringSetPreferencesKey("away_ticks")
    private val coldStaysKey = stringSetPreferencesKey("cold_stays")
    private val growthNotNowKey = stringSetPreferencesKey("growth_not_now")
    private val acksSerializer = ListSerializer(AlertAck.serializer())

    override suspend fun useFallback() = store.data.first()[fallbackKey] ?: false
    override suspend fun setFallback(on: Boolean) { store.edit { it[fallbackKey] = on } }
    override suspend fun failures() = store.data.first()[failuresKey] ?: 0
    override suspend fun setFailures(n: Int) { store.edit { it[failuresKey] = n } }

    /** Drawn once per install, so each install refreshes at its own time of day. */
    suspend fun installSeed(draw: () -> Long): Long {
        store.data.first()[installSeedKey]?.let { return it }
        val seed = draw()
        store.edit { it[installSeedKey] = seed }
        return seed
    }

    val developerMode: Flow<Boolean> get() = store.data.map { it[developerKey] ?: false }
    suspend fun setDeveloperMode(on: Boolean) { store.edit { it[developerKey] = on } }

    /** The one daily time for watering prompts and reminders. Stored as minutes after midnight; a bad value reads as the default. */
    val reminderTime: Flow<LocalTime> get() = store.data.map { p ->
        p[reminderMinuteKey]?.takeIf { it in 0 until MINUTES_PER_DAY }?.let { LocalTime(it / 60, it % 60) } ?: DEFAULT_REMINDER_TIME
    }
    suspend fun setReminderTime(t: LocalTime) { store.edit { it[reminderMinuteKey] = t.hour * 60 + t.minute } }

    val theme: Flow<ThemeChoice> get() = store.data.map { p -> ThemeChoice.entries.find { it.name == p[themeKey] } ?: ThemeChoice.SYSTEM }
    suspend fun setTheme(t: ThemeChoice) { store.edit { it[themeKey] = t.name } }

    /** Pot weighing on the plant screen. Until it is set, it follows developer mode, which showed weighing before. */
    val weighing: Flow<Boolean> get() = store.data.map { it[weighingKey] ?: it[developerKey] ?: false }
    suspend fun setWeighing(on: Boolean) { store.edit { it[weighingKey] = on } }

    /** Boris's voice for the lines that have one; off is plain everywhere. On until the person turns it off. */
    val borisVoice: Flow<Boolean> get() = store.data.map { it[borisVoiceKey] ?: true }
    suspend fun setBorisVoice(on: Boolean) { store.edit { it[borisVoiceKey] = on } }

    /**
     * The person's trip, as local dates, so a clock or zone change on the way keeps the days. Kept on the phone only:
     * not in the export. An unreadable or empty pair reads as none.
     */
    val away: Flow<AwayPeriod?> get() = store.data.map { p ->
        val leave = p[awayLeaveKey]?.let { LocalDate.Formats.ISO.parseOrNull(it) }
        val back = p[awayBackKey]?.let { LocalDate.Formats.ISO.parseOrNull(it) }
        if (leave != null && back != null && back > leave) AwayPeriod(leave, back) else null
    }
    /** A new trip starts with nothing ticked before it. */
    suspend fun setAway(a: AwayPeriod) {
        store.edit {
            it[awayLeaveKey] = a.leave.toString()
            it[awayBackKey] = a.back.toString()
            it.remove(awayTicksKey)
        }
    }
    suspend fun clearAway() {
        store.edit {
            it.remove(awayLeaveKey)
            it.remove(awayBackKey)
            it.remove(awayTicksKey)
        }
    }

    /** The "Before you go" lines ticked for the stored trip, kept with it on the phone only. */
    val awayTicks: Flow<Set<String>> get() = store.data.map { it[awayTicksKey] ?: emptySet() }
    /**
     * Stores [tick] in place of the line's older ticks, without deleting their events: a line is ticked again only once
     * its older tick no longer counts, and unticking must then undo only the latest one.
     */
    suspend fun tickAway(tick: String) {
        val line = tick.substringBefore('@')
        store.edit { p -> p[awayTicksKey] = (p[awayTicksKey] ?: emptySet()).filterNot { it == line || it.startsWith("$line@") }.toSet() + tick }
    }

    /** Removes [tick], also as stored with the day it was ticked ([tickedOn]). */
    suspend fun untickAway(tick: String) {
        store.edit { p -> p[awayTicksKey] = (p[awayTicksKey] ?: emptySet()).filterNot { it == tick || it.startsWith("$tick@") }.toSet() }
    }

    /** The BROUGHT_IN event ids of stays begun for a cold event, kept on the phone only: not in the export. */
    val coldStays: Flow<Set<Long>> get() = store.data.map { p -> p[coldStaysKey].orEmpty().mapNotNull { it.toLongOrNull() }.toSet() }
    suspend fun addColdStay(event: Long) { store.edit { it[coldStaysKey] = it[coldStaysKey].orEmpty() + event.toString() } }
    /** Forgets every stay not in [events]. */
    suspend fun keepColdStays(events: Set<Long>) {
        store.edit { p ->
            val kept = p[coldStaysKey].orEmpty().filter { it.toLongOrNull() in events }.toSet()
            if (kept != p[coldStaysKey].orEmpty()) p[coldStaysKey] = kept
        }
    }

    /** The day "Not now" was last tapped on each plant's growth question, stored as "plant id@day" on the phone only. */
    val growthNotNow: Flow<Map<Long, LocalDate>> get() = store.data.map { p ->
        p[growthNotNowKey].orEmpty().associate { it.substringBefore('@').toLong() to LocalDate.parse(it.substringAfter('@')) }
    }
    suspend fun setGrowthNotNow(plantId: Long, day: LocalDate) {
        store.edit { p -> p[growthNotNowKey] = p[growthNotNowKey].orEmpty().filterNot { it.startsWith("$plantId@") }.toSet() + "$plantId@$day" }
    }

    /** Forgets the ticks, the cold stays and each "Not now", which name events or plants by id, when those are replaced. */
    suspend fun forgetEventIds() {
        store.edit {
            it.remove(awayTicksKey)
            it.remove(coldStaysKey)
            it.remove(growthNotNowKey)
        }
    }

    /** Done and Dismiss on alert events, as JSON. An unreadable value is treated as none, so alerts show again. */
    suspend fun alertAcks(): List<AlertAck> = decodeAcks(store.data.first()[alertAcksKey])

    /** Read, change and write in one DataStore transaction; writes only when something changed. */
    suspend fun updateAlertAcks(change: (List<AlertAck>) -> List<AlertAck>) {
        store.edit { prefs ->
            val old = decodeAcks(prefs[alertAcksKey])
            val new = change(old)
            if (new == old) return@edit
            if (new.isEmpty()) prefs.remove(alertAcksKey) else prefs[alertAcksKey] = Json.encodeToString(acksSerializer, new)
        }
    }

    private fun decodeAcks(text: String?): List<AlertAck> =
        text?.let { runCatching { Json.decodeFromString(acksSerializer, it) }.getOrNull() } ?: emptyList()

    companion object {
        /** The owner's default (docs/DECISIONS.md D39). */
        val DEFAULT_REMINDER_TIME = LocalTime(8, 0)
        private const val MINUTES_PER_DAY = 24 * 60
    }
}

/**
 * A trip: away from [leave] and home again on [back], a later day. Watering prompts and reminders are paused on
 * [leave] and each day after it before [back]; [back] itself is home.
 */
data class AwayPeriod(val leave: LocalDate, val back: LocalDate) {
    init {
        require(back > leave) { "back $back is not after leave $leave" }
    }

    fun pauses(day: LocalDate) = day >= leave && day < back

    companion object {
        val LEAVE_TOMORROW_FROM = LocalTime(16, 0)
    }
}

/** The app theme: the system's light or dark, or one of them always. */
enum class ThemeChoice { SYSTEM, LIGHT, DARK }
