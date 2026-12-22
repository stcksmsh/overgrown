// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.data

import androidx.room.AutoMigration
import androidx.room.ColumnInfo
import androidx.room.ConstructedBy
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.RoomDatabaseConstructor
import androidx.room.Transaction
import androidx.room.Update
import androidx.room.Upsert
import androidx.room.migration.AutoMigrationSpec
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.execSQL
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.Serializable

// Enumerations are stored by name and dates as ISO strings: readable in an export, stable across versions.

@Serializable
@Entity(tableName = "place")
data class PlaceEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val outdoor: Boolean,
    /** As entered; rounded to 2 decimals before any request. */
    val latitude: Double,
    val longitude: Double,
    val altitudeM: Double? = null,
    val rainExposure: String = "OPEN",
    val windExposure: String = "NORMAL",
    /**
     * The light a plant is preselected with when it is brought in here, and the fallback for a plant with no light of
     * its own (a LightClass name; null reads as MEDIUM). The plant's own light is [PlantEntity.lightClass], since version 5 (D136).
     */
    val lightClass: String? = null,
    /** Not read since version 5: light belongs to each plant. Kept so older rows stay as they were. */
    val lux: Double? = null,
    val dryAir: Boolean = false,
    /** Indoors, how warm the spot is: a [Warmth] name. Unused outdoors. */
    @ColumnInfo(defaultValue = "WARM") val warmth: String = "WARM",
)

@Serializable
@Entity(tableName = "plant", indices = [Index("placeId")])
data class PlantEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val placeId: Long,
    /** A species slug from the care database, or null when an archetype is used. */
    val speciesSlug: String? = null,
    val archetypeId: String? = null,
    /** The width today: the newest SIZED event's, else the only one there is. */
    val canopyWidthCm: Double,
    val potVolumeL: Double,
    val potHeightCm: Double? = null,
    val potShape: String = "STANDARD",
    val potMaterial: String = "PLASTIC",
    val drainageHoles: Boolean = true,
    val inNurseryPot: Boolean = false,
    val rootBound: Boolean = false,
    val acquiredOn: String,
    val lastRepotOn: String? = null,
    /** The day the plant was entered in the app; null for plants added before this was kept. */
    val addedOn: String? = null,
    /** The last day a pot field was edited; null when never edited, or edited before this was kept. */
    val potChangedOn: String? = null,
    /** The pot's width across the top as entered; null for plants saved before it was kept. */
    val potWidthCm: Double? = null,
    /** Indoors, the light at the plant's own spot: a LightClass name, or null for the engine's default. Unused outdoors. */
    val lightClass: String? = null,
    /** A measured lux, which the engine prefers over [lightClass]; the light check never stores one (D28). */
    val lux: Double? = null,
    /** One of the plant's own photos, shown in place of its glyph; null shows the glyph. */
    val pictureId: Long? = null,
    /** Indoors, the way the plant's window faces: a WindowFacing name, or null where the person is not sure (D141). */
    val windowFacing: String? = null,
    /** The day the plant's light was last set or confirmed, which the light's seasonal curve starts from (D141). */
    val lightSetOn: String? = null,
    /** The width before the first SIZED event; null while there is none (D171). */
    val startWidthCm: Double? = null,
)

@Serializable
@Entity(tableName = "event", indices = [Index("plantId", "date")])
data class EventEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val plantId: Long,
    val date: String,
    /** WATERED, CHECK_IN, MOVED, REPOTTED, SNOOZED, FED, BROUGHT_IN, TAKEN_OUT, SIZED */
    val type: String,
    val ranOutOfBottom: Boolean? = null,
    val moisture: String? = null,
    val snoozedUntil: String? = null,
    /** BROUGHT_IN only: the indoor place an outdoor plant was brought into for a while. */
    val placeId: Long? = null,
    /** SIZED only: the plant's width from this day on, also when it had not grown (D171). */
    val widthCm: Double? = null,
)

@Serializable
@Entity(tableName = "weather_day", primaryKeys = ["placeId", "date"])
data class WeatherDayEntity(
    val placeId: Long,
    val date: String,
    val tMinC: Double,
    val tMaxC: Double,
    val precipitationMm: Double,
    val meanWindMs: Double? = null,
    val meanRelativeHumidityPct: Double? = null,
    val et0Mm: Double? = null,
    val provider: String,
    val fetchedAtEpochMs: Long,
)

@Serializable
@Entity(tableName = "climatology", primaryKeys = ["placeId", "month"])
data class ClimatologyEntity(
    val placeId: Long,
    val month: Int,
    val tMinC: Double,
    val tMaxC: Double,
    val precipitationMm: Double,
    val meanWindMs: Double? = null,
    val meanRelativeHumidityPct: Double? = null,
    val et0Mm: Double? = null,
)

/** Weather client cache and back-off state, keyed by provider and location. */
@Entity(tableName = "response_cache")
data class ResponseEntity(
    @PrimaryKey val key: String,
    val body: String,
    val fetchedAtEpochMs: Long,
    val expiresEpochMs: Long? = null,
    val lastModified: String? = null,
    val notBeforeEpochMs: Long? = null,
    val consecutiveFailures: Int = 0,
)

/** Calibration mode: pot mass with a timestamp. This is how the engine gets validated. */
@Serializable
@Entity(tableName = "calibration", indices = [Index("plantId")])
data class CalibrationEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val plantId: Long,
    val atEpochMs: Long,
    val grams: Double,
    val note: String = "",
)

/** A photo of a plant. The image is a file in the app's private photo directory, never in the database. */
@Serializable
@Entity(tableName = "photo", indices = [Index("plantId", "date")])
data class PhotoEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val plantId: Long,
    /** The day the photo was taken, as an ISO date. */
    val date: String,
    /** A plain file name inside the photo directory, never a path. */
    val file: String,
)

@Dao
interface GardenDao {
    @Query("SELECT * FROM place ORDER BY name") fun places(): Flow<List<PlaceEntity>>
    @Query("SELECT * FROM place ORDER BY id") suspend fun allPlaces(): List<PlaceEntity>
    @Query("SELECT * FROM place WHERE id = :id") suspend fun place(id: Long): PlaceEntity?
    @Upsert suspend fun upsertPlace(p: PlaceEntity): Long
    @Query("DELETE FROM place WHERE id = :id") suspend fun deletePlace(id: Long)

    @Query("SELECT * FROM plant ORDER BY name") fun plants(): Flow<List<PlantEntity>>
    @Query("SELECT * FROM plant ORDER BY id") suspend fun allPlants(): List<PlantEntity>
    @Query("SELECT * FROM plant WHERE id = :id") suspend fun plant(id: Long): PlantEntity?
    @Upsert suspend fun upsertPlant(p: PlantEntity): Long
    @Query("DELETE FROM plant WHERE id = :id") suspend fun deletePlant(id: Long)
    @Query("UPDATE plant SET pictureId = :photoId WHERE id = :plantId") suspend fun setPicture(plantId: Long, photoId: Long?)
    @Query("UPDATE plant SET pictureId = NULL WHERE pictureId = :photoId") suspend fun clearPicture(photoId: Long)

    @Insert suspend fun insertEvent(e: EventEntity): Long
    @Query("SELECT * FROM event WHERE plantId = :plantId ORDER BY date, id") suspend fun events(plantId: Long): List<EventEntity>
    @Query("SELECT * FROM event WHERE plantId = :plantId ORDER BY date DESC, id DESC") fun eventsFlow(plantId: Long): Flow<List<EventEntity>>
    @Query("SELECT * FROM event ORDER BY id") suspend fun allEvents(): List<EventEntity>
    @Query("DELETE FROM event WHERE id = :id") suspend fun deleteEvent(id: Long)
    @Query("SELECT * FROM event WHERE id = :id") suspend fun event(id: Long): EventEntity?
    @Update suspend fun updateEvent(e: EventEntity)

    /** A later forecast for a day replaces an earlier one; that day's last forecast is its pseudo-observation. */
    @Upsert suspend fun upsertWeather(days: List<WeatherDayEntity>)
    @Query("SELECT * FROM weather_day WHERE placeId = :placeId ORDER BY date") suspend fun weather(placeId: Long): List<WeatherDayEntity>
    @Query("SELECT * FROM weather_day ORDER BY placeId, date") suspend fun allWeather(): List<WeatherDayEntity>
    @Query("SELECT MAX(fetchedAtEpochMs) FROM weather_day WHERE placeId = :placeId") fun lastFetchFlow(placeId: Long): Flow<Long?>
    @Query("SELECT DISTINCT provider FROM weather_day WHERE placeId IN (:placeIds) ORDER BY provider") suspend fun providers(placeIds: List<Long>): List<String>

    @Upsert suspend fun upsertClimatology(months: List<ClimatologyEntity>)
    @Query("SELECT * FROM climatology WHERE placeId = :placeId") suspend fun climatology(placeId: Long): List<ClimatologyEntity>

    @Query("SELECT * FROM response_cache WHERE `key` = :key") suspend fun response(key: String): ResponseEntity?
    @Upsert suspend fun upsertResponse(r: ResponseEntity)

    @Insert suspend fun insertCalibration(c: CalibrationEntity): Long
    @Query("SELECT * FROM calibration WHERE plantId = :plantId ORDER BY atEpochMs") fun calibrationFlow(plantId: Long): Flow<List<CalibrationEntity>>
    @Query("SELECT * FROM calibration ORDER BY plantId, atEpochMs") suspend fun allCalibration(): List<CalibrationEntity>
    @Query("UPDATE calibration SET grams = :grams, note = :note WHERE id = :id") suspend fun updateCalibration(id: Long, grams: Double, note: String)
    @Query("DELETE FROM calibration WHERE id = :id") suspend fun deleteCalibration(id: Long)

    @Insert suspend fun insertPhoto(p: PhotoEntity): Long
    @Query("SELECT * FROM photo WHERE plantId = :plantId ORDER BY date DESC, id DESC") fun photosFlow(plantId: Long): Flow<List<PhotoEntity>>
    @Query("SELECT * FROM photo WHERE plantId = :plantId") suspend fun photosOf(plantId: Long): List<PhotoEntity>
    @Query("SELECT * FROM photo ORDER BY id") suspend fun allPhotos(): List<PhotoEntity>
    @Query("SELECT * FROM photo WHERE id = :id") suspend fun photo(id: Long): PhotoEntity?
    @Query("DELETE FROM photo WHERE id = :id") suspend fun deletePhoto(id: Long)

    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun importPlaces(p: List<PlaceEntity>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun importPlants(p: List<PlantEntity>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun importEvents(e: List<EventEntity>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun importCalibration(c: List<CalibrationEntity>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun importPhotos(p: List<PhotoEntity>)
    @Query("DELETE FROM place") suspend fun clearPlaces()
    @Query("DELETE FROM plant") suspend fun clearPlants()
    @Query("DELETE FROM event") suspend fun clearEvents()
    @Query("DELETE FROM weather_day") suspend fun clearWeather()
    @Query("DELETE FROM calibration") suspend fun clearCalibration()
    @Query("DELETE FROM climatology") suspend fun clearClimatology()
    @Query("DELETE FROM photo") suspend fun clearPhotos()
    @Query("DELETE FROM event WHERE plantId = :plantId") suspend fun deleteEventsOf(plantId: Long)
    @Query("DELETE FROM calibration WHERE plantId = :plantId") suspend fun deleteCalibrationOf(plantId: Long)
    @Query("DELETE FROM photo WHERE plantId = :plantId") suspend fun deletePhotosOf(plantId: Long)
    @Query("SELECT id FROM plant WHERE placeId = :placeId") suspend fun plantIdsAt(placeId: Long): List<Long>
    @Query("DELETE FROM weather_day WHERE placeId = :placeId") suspend fun deleteWeatherAt(placeId: Long)
    @Query("DELETE FROM climatology WHERE placeId = :placeId") suspend fun deleteClimatologyAt(placeId: Long)

    /** Stores the SIZED event [e]; the plant's current width follows, and the first one keeps the width before it. */
    @Transaction
    suspend fun insertSized(e: EventEntity): Long {
        val plant = requireNotNull(plant(e.plantId)) { "no plant ${e.plantId}" }
        if (plant.startWidthCm == null) upsertPlant(plant.copy(startWidthCm = plant.canopyWidthCm))
        return insertEvent(e).also { syncWidth(e.plantId) }
    }

    @Transaction
    suspend fun updateSized(e: EventEntity) {
        updateEvent(e); syncWidth(e.plantId)
    }

    @Transaction
    suspend fun deleteSized(e: EventEntity) {
        deleteEvent(e.id); syncWidth(e.plantId)
    }

    /** Keeps the current width on the newest SIZED event, or back on the start width once there is none. */
    @Transaction
    suspend fun syncWidth(plantId: Long) {
        val plant = plant(plantId) ?: return
        upsertPlant(plant.withWidthFrom(events(plantId)))
    }

    /** Stores [p] with its corrected width, which [newest], its newest SIZED event, takes too. */
    @Transaction
    suspend fun correctWidth(p: PlantEntity, newest: EventEntity) {
        updateEvent(newest.copy(widthCm = p.canopyWidthCm)); upsertPlant(p)
    }

    /** A plant and everything recorded about it. The caller deletes the photo files. */
    @Transaction
    suspend fun deletePlantFully(plantId: Long) {
        deleteEventsOf(plantId); deleteCalibrationOf(plantId); deletePhotosOf(plantId); deletePlant(plantId)
    }

    /** A photo, and its plant goes back to the glyph if this was its picture. The caller deletes the file. */
    @Transaction
    suspend fun deletePhotoFully(id: Long) {
        clearPicture(id); deletePhoto(id)
    }

    /** A place, its plants and its weather. */
    @Transaction
    suspend fun deletePlaceFully(placeId: Long) {
        for (id in plantIdsAt(placeId)) deletePlantFully(id)
        deleteWeatherAt(placeId); deleteClimatologyAt(placeId); deletePlace(placeId)
    }

    /** Import: everything replaced, or nothing. */
    @Transaction
    suspend fun replaceAll(
        places: List<PlaceEntity>, plants: List<PlantEntity>, events: List<EventEntity>,
        weather: List<WeatherDayEntity>, calibration: List<CalibrationEntity>, photos: List<PhotoEntity>,
    ) {
        // Climatology is keyed by place id and not exported: an imported place 1 may be another city.
        clearPhotos(); clearCalibration(); clearEvents(); clearWeather(); clearClimatology(); clearPlants(); clearPlaces()
        importPlaces(places); importPlants(plants); importEvents(events); upsertWeather(weather); importCalibration(calibration); importPhotos(photos)
        // The current width follows the history here as on every other change, also in an edited file where they differ.
        // From the events as stored: one without an id gets its id here, and of two with the same id the later stays (D172).
        for (p in allPlants()) syncWidth(p.id)
    }
}

/** The plant with its widths as its own [events], ordered by date and id, give them (D171). */
fun PlantEntity.withWidthFrom(events: List<EventEntity>): PlantEntity {
    val last = events.lastOrNull { it.type == "SIZED" }?.widthCm
    return if (last != null) copy(canopyWidthCm = last) else copy(canopyWidthCm = startWidthCm ?: canopyWidthCm, startWidthCm = null)
}

@Database(
    entities = [
        PlaceEntity::class, PlantEntity::class, EventEntity::class, WeatherDayEntity::class,
        ClimatologyEntity::class, ResponseEntity::class, CalibrationEntity::class, PhotoEntity::class,
    ],
    version = 10,
    // 2 adds the photo table and changes nothing else. 3 adds plant.addedOn and plant.potChangedOn, null on existing rows.
    // 4 adds plant.potWidthCm, null on existing rows. 5 adds plant.lightClass and plant.lux, copied from the plant's place.
    // 6 adds plant.pictureId, null on existing rows, so every plant keeps its glyph. 7 adds event.placeId, null on
    // existing rows, so no plant is inside. 8 adds place.warmth, WARM on existing rows, the temperature the engine
    // assumed before, so no plan changes on upgrade. 9 adds plant.windowFacing, null (not sure), and plant.lightSetOn, the
    // upgrade day, so the light on the upgrade day is what it was before (D141). 10 adds plant.startWidthCm and
    // event.widthCm, null on existing rows, so every plant keeps one width for its whole history (D171).
    autoMigrations = [
        AutoMigration(from = 1, to = 2), AutoMigration(from = 2, to = 3), AutoMigration(from = 3, to = 4),
        AutoMigration(from = 4, to = 5, spec = LightToPlant::class), AutoMigration(from = 5, to = 6),
        AutoMigration(from = 6, to = 7), AutoMigration(from = 7, to = 8), AutoMigration(from = 8, to = 9, spec = LightSetOnUpgrade::class),
        AutoMigration(from = 9, to = 10),
    ],
)
@ConstructedBy(GardenDbConstructor::class)
abstract class GardenDb : RoomDatabase() {
    abstract fun dao(): GardenDao

    companion object {
        const val FILE_NAME = "garden.db"
    }
}

/** Every plant keeps exactly the light its place gave it, so no plan changes on upgrade. */
class LightToPlant : AutoMigrationSpec {
    override fun onPostMigrate(connection: SQLiteConnection) {
        connection.execSQL(
            "UPDATE plant SET lightClass = (SELECT lightClass FROM place WHERE place.id = plant.placeId), " +
                "lux = (SELECT lux FROM place WHERE place.id = plant.placeId)",
        )
    }
}

/**
 * Every plant's light counts as set on the upgrade day: its light that day is the day-length one it had before, the
 * days before keep the day length, and the seasonal curve starts from there (D141). Its add day would move the plan on
 * the upgrade day itself for a plant added in another season.
 */
class LightSetOnUpgrade : AutoMigrationSpec {
    override fun onPostMigrate(connection: SQLiteConnection) {
        connection.execSQL("UPDATE plant SET lightSetOn = date('now', 'localtime')")
    }
}

/** Room generates the actual for each target. */
expect object GardenDbConstructor : RoomDatabaseConstructor<GardenDb> {
    override fun initialize(): GardenDb
}
