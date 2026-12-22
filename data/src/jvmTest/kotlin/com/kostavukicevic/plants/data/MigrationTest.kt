// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.data

import androidx.room.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import com.kostavukicevic.plants.engine.LightClass
import com.kostavukicevic.plants.engine.Place
import com.kostavukicevic.plants.engine.PotMaterial
import com.kostavukicevic.plants.engine.Solar
import com.kostavukicevic.plants.engine.WaterBalance
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.daysUntil
import kotlinx.datetime.todayIn
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.Duration.Companion.minutes

class MigrationTest {

    /** Builds an older database exactly as its exported schema describes it. */
    private fun oldDatabase(path: String, version: Int, extra: List<String> = emptyList()) {
        // Gradle runs the tests in the module directory.
        val schema = Json.parseToJsonElement(File("schemas/com.kostavukicevic.plants.data.GardenDb/$version.json").readText())
            .jsonObject.getValue("database").jsonObject
        assertEquals(version, schema.getValue("version").jsonPrimitive.content.toInt())
        val conn = BundledSQLiteDriver().open(path)
        try {
            for (entity in schema.getValue("entities").jsonArray.map { it.jsonObject }) {
                val table = entity.getValue("tableName").jsonPrimitive.content
                conn.execSQL(entity.getValue("createSql").jsonPrimitive.content.replace("\${TABLE_NAME}", table))
                for (index in entity["indices"]?.jsonArray.orEmpty()) {
                    conn.execSQL(index.jsonObject.getValue("createSql").jsonPrimitive.content.replace("\${TABLE_NAME}", table))
                }
            }
            for (q in schema.getValue("setupQueries").jsonArray) conn.execSQL(q.jsonPrimitive.content)
            conn.execSQL("INSERT INTO place (id, name, outdoor, latitude, longitude, rainExposure, windExposure, dryAir) VALUES (1, 'Balcony', 1, 44.8, 20.5, 'OPEN', 'NORMAL', 0)")
            conn.execSQL(
                "INSERT INTO plant (id, name, placeId, canopyWidthCm, potVolumeL, potShape, potMaterial, drainageHoles, inNurseryPot, rootBound, acquiredOn) " +
                    "VALUES (7, 'Boris', 1, 35.0, 3.0, 'STANDARD', 'PLASTIC', 1, 0, 0, '2026-10-01')",
            )
            conn.execSQL("INSERT INTO event (id, plantId, date, type, ranOutOfBottom) VALUES (3, 7, '2026-11-20', 'WATERED', 1)")
            for (q in extra) conn.execSQL(q)
            conn.execSQL("PRAGMA user_version = $version")
        } finally {
            conn.close()
        }
    }

    @Test
    fun versionOneMigratesWithPlantsAndEventsIntact() = runTest(timeout = FIRST_LOAD) {
        val path = Files.createTempDirectory("migration-test").resolve(GardenDb.FILE_NAME).toString()
        oldDatabase(path, 1)

        val db = Room.databaseBuilder<GardenDb>(path)
            .setDriver(BundledSQLiteDriver())
            .setQueryCoroutineContext(Dispatchers.Default)
            .build()
        try {
            val dao = db.dao()
            assertEquals(listOf(7L to "Boris"), dao.allPlants().map { it.id to it.name })
            assertEquals(listOf(EventEntity(id = 3, plantId = 7, date = "2026-11-20", type = "WATERED", ranOutOfBottom = true)), dao.allEvents())
            assertTrue(dao.allPhotos().isEmpty())
            val id = dao.insertPhoto(PhotoEntity(plantId = 7, date = "2026-11-21", file = "a.jpg"))
            assertEquals("a.jpg", dao.photo(id)?.file)
        } finally {
            db.close()
        }
    }

    @Test
    fun versionTwoMigratesWithBothNewPlantDatesNull() = runTest(timeout = FIRST_LOAD) {
        val path = Files.createTempDirectory("migration-test").resolve(GardenDb.FILE_NAME).toString()
        oldDatabase(path, 2)

        val db = Room.databaseBuilder<GardenDb>(path)
            .setDriver(BundledSQLiteDriver())
            .setQueryCoroutineContext(Dispatchers.Default)
            .build()
        try {
            val dao = db.dao()
            val plant = dao.allPlants().single()
            assertEquals(7L to "Boris", plant.id to plant.name)
            assertNull(plant.addedOn)
            assertNull(plant.potChangedOn)
            assertEquals(listOf(EventEntity(id = 3, plantId = 7, date = "2026-11-20", type = "WATERED", ranOutOfBottom = true)), dao.allEvents())
        } finally {
            db.close()
        }
    }

    @Test
    fun versionThreeMigratesWithThePotUnchangedAndNoWidth() = runTest(timeout = FIRST_LOAD) {
        val path = Files.createTempDirectory("migration-test").resolve(GardenDb.FILE_NAME).toString()
        oldDatabase(path, 3)

        val db = Room.databaseBuilder<GardenDb>(path)
            .setDriver(BundledSQLiteDriver())
            .setQueryCoroutineContext(Dispatchers.Default)
            .build()
        try {
            val dao = db.dao()
            val plant = dao.allPlants().single()
            assertEquals(7L to "Boris", plant.id to plant.name)
            assertEquals(3.0, plant.potVolumeL)
            assertEquals("STANDARD", plant.potShape)
            assertNull(plant.potHeightCm)
            assertNull(plant.potWidthCm)
            assertEquals(listOf(EventEntity(id = 3, plantId = 7, date = "2026-11-20", type = "WATERED", ranOutOfBottom = true)), dao.allEvents())
        } finally {
            db.close()
        }
    }

    @Test
    fun versionFourMigratesWithEachPlantTakingItsPlacesLight() = runTest(timeout = FIRST_LOAD) {
        val path = Files.createTempDirectory("migration-test").resolve(GardenDb.FILE_NAME).toString()
        val plant = "INSERT INTO plant (id, name, placeId, canopyWidthCm, potVolumeL, potShape, potMaterial, drainageHoles, inNurseryPot, rootBound, acquiredOn) VALUES "
        oldDatabase(
            path, 4,
            listOf(
                "INSERT INTO place (id, name, outdoor, latitude, longitude, rainExposure, windExposure, lightClass, lux, dryAir) " +
                    "VALUES (2, 'Living room', 0, 44.8, 20.5, 'OPEN', 'NORMAL', 'HIGH', 6200.0, 1)",
                "INSERT INTO place (id, name, outdoor, latitude, longitude, rainExposure, windExposure, dryAir) VALUES (3, 'Hall', 0, 44.8, 20.5, 'OPEN', 'NORMAL', 0)",
                plant + "(8, 'Fern', 2, 30.0, 10.0, 'STANDARD', 'PLASTIC', 1, 0, 0, '2026-10-01')",
                plant + "(9, 'Ivy', 2, 20.0, 2.0, 'STANDARD', 'PLASTIC', 1, 0, 0, '2026-10-01')",
                plant + "(10, 'Palm', 3, 40.0, 8.0, 'STANDARD', 'PLASTIC', 1, 0, 0, '2026-10-01')",
            ),
        )

        val db = Room.databaseBuilder<GardenDb>(path)
            .setDriver(BundledSQLiteDriver())
            .setQueryCoroutineContext(Dispatchers.Default)
            .build()
        try {
            val dao = db.dao()
            val light = dao.allPlants().associate { it.name to (it.lightClass to it.lux) }
            assertEquals(mapOf("Boris" to (null to null), "Fern" to ("HIGH" to 6200.0), "Ivy" to ("HIGH" to 6200.0), "Palm" to (null to null)), light)
            assertEquals(listOf(EventEntity(id = 3, plantId = 7, date = "2026-11-20", type = "WATERED", ranOutOfBottom = true)), dao.allEvents())
        } finally {
            db.close()
        }
    }

    @Test
    fun versionFiveMigratesWithPlantsAndPhotosKeptAndNoPicture() = runTest(timeout = FIRST_LOAD) {
        val path = Files.createTempDirectory("migration-test").resolve(GardenDb.FILE_NAME).toString()
        oldDatabase(
            path, 5,
            listOf(
                "UPDATE plant SET lightClass = 'HIGH', lux = 6200.0, potWidthCm = 18.0 WHERE id = 7",
                "INSERT INTO photo (id, plantId, date, file) VALUES (4, 7, '2026-11-21', 'a.jpg')",
            ),
        )

        val db = Room.databaseBuilder<GardenDb>(path)
            .setDriver(BundledSQLiteDriver())
            .setQueryCoroutineContext(Dispatchers.Default)
            .build()
        try {
            val dao = db.dao()
            val plant = dao.allPlants().single()
            assertEquals(7L to "Boris", plant.id to plant.name)
            assertEquals("HIGH" to 6200.0, plant.lightClass to plant.lux)
            assertEquals(18.0, plant.potWidthCm)
            assertNull(plant.pictureId)
            assertEquals(listOf(PhotoEntity(id = 4, plantId = 7, date = "2026-11-21", file = "a.jpg")), dao.allPhotos())
            assertEquals(listOf(EventEntity(id = 3, plantId = 7, date = "2026-11-20", type = "WATERED", ranOutOfBottom = true)), dao.allEvents())
            dao.setPicture(7, 4)
            assertEquals(4L, dao.plant(7)?.pictureId)
        } finally {
            db.close()
        }
    }

    @Test
    fun versionSixMigratesWithPlantsAndEventsKeptAndNoPlantInside() = runTest(timeout = FIRST_LOAD) {
        val path = Files.createTempDirectory("migration-test").resolve(GardenDb.FILE_NAME).toString()
        oldDatabase(
            path, 6,
            listOf(
                "UPDATE plant SET lightClass = 'HIGH', pictureId = 4 WHERE id = 7",
                "INSERT INTO photo (id, plantId, date, file) VALUES (4, 7, '2026-11-21', 'a.jpg')",
                "INSERT INTO event (id, plantId, date, type, moisture) VALUES (5, 7, '2026-11-22', 'CHECK_IN', 'DRY')",
            ),
        )

        val db = Room.databaseBuilder<GardenDb>(path)
            .setDriver(BundledSQLiteDriver())
            .setQueryCoroutineContext(Dispatchers.Default)
            .build()
        try {
            val dao = db.dao()
            val plant = dao.allPlants().single()
            assertEquals(7L to "Boris", plant.id to plant.name)
            assertEquals("HIGH" to 4L, plant.lightClass to plant.pictureId)
            assertEquals(
                listOf(
                    EventEntity(id = 3, plantId = 7, date = "2026-11-20", type = "WATERED", ranOutOfBottom = true),
                    EventEntity(id = 5, plantId = 7, date = "2026-11-22", type = "CHECK_IN", moisture = "DRY"),
                ),
                dao.allEvents(),
            )
            dao.insertEvent(EventEntity(plantId = 7, date = "2026-11-23", type = "BROUGHT_IN", placeId = 1))
            assertEquals(1L, dao.allEvents().last().placeId)
        } finally {
            db.close()
        }
    }

    @Test
    fun versionSevenMigratesWithEveryPlaceWarm() = runTest(timeout = FIRST_LOAD) {
        val path = Files.createTempDirectory("migration-test").resolve(GardenDb.FILE_NAME).toString()
        oldDatabase(
            path, 7,
            listOf("INSERT INTO place (id, name, outdoor, latitude, longitude, rainExposure, windExposure, dryAir) VALUES (2, 'Shelf', 0, 44.8, 20.5, 'OPEN', 'NORMAL', 1)"),
        )

        val db = Room.databaseBuilder<GardenDb>(path)
            .setDriver(BundledSQLiteDriver())
            .setQueryCoroutineContext(Dispatchers.Default)
            .build()
        try {
            val places = db.dao().allPlaces()
            assertEquals(listOf(1L to "WARM", 2L to "WARM"), places.map { it.id to it.warmth })
            assertTrue(places.single { it.id == 2L }.dryAir)
        } finally {
            db.close()
        }
    }

    @Test
    fun versionEightMigratesWithNoWindowAndTheLightSetOnTheUpgradeDay() = runTest(timeout = FIRST_LOAD) {
        val path = Files.createTempDirectory("migration-test").resolve(GardenDb.FILE_NAME).toString()
        oldDatabase(
            path, 8,
            listOf(
                "INSERT INTO place (id, name, outdoor, latitude, longitude, rainExposure, windExposure, dryAir, warmth) VALUES (2, 'Shelf', 0, 44.8, 20.5, 'OPEN', 'NORMAL', 0, 'WARM')",
                "INSERT INTO plant (id, name, placeId, canopyWidthCm, potVolumeL, potShape, potMaterial, drainageHoles, inNurseryPot, rootBound, acquiredOn, addedOn, lightClass) " +
                    "VALUES (8, 'Fern', 2, 30.0, 10.0, 'STANDARD', 'PLASTIC', 1, 0, 0, '2026-01-01', '2026-01-01', 'HIGH')",
            ),
        )
        val upgradeDay = Clock.System.todayIn(TimeZone.currentSystemDefault())

        val db = Room.databaseBuilder<GardenDb>(path)
            .setDriver(BundledSQLiteDriver())
            .setQueryCoroutineContext(Dispatchers.Default)
            .build()
        try {
            val plants = db.dao().allPlants()
            assertEquals(listOf(null, null), plants.map { it.windowFacing })
            // SQLite's local day and the JVM's can straddle midnight between the two reads.
            for (p in plants) assertTrue(upgradeDay.daysUntil(LocalDate.parse(p.lightSetOn!!)) in -1..1, "light set on ${p.lightSetOn}")
            // On the upgrade day the light the engine uses is the day-length one it used before (D141), so the plan does not move.
            val fern = plants.single { it.id == 8L }
            val setOn = LocalDate.parse(fern.lightSetOn!!)
            val place = Planner.enginePlace(db.dao().allPlaces().single { it.id == 2L }, fern) as Place.Indoor
            val before = Place.Indoor(44.8, LightClass.HIGH, roomTempC = place.roomTempC)
            assertEquals(WaterBalance.indoorUseMl(before, 0.07, PotMaterial.PLASTIC, 1.0, Solar.dayLengthHours(44.8, setOn.dayOfYear)), WaterBalance.indoorUseMl(place, 0.07, PotMaterial.PLASTIC, 1.0, WaterBalance.indoorLightHours(place, setOn)))
        } finally {
            db.close()
        }
    }

    @Test
    fun versionNineMigratesWithEveryPlantAndEventUnchangedAndNoWidthHistory() = runTest(timeout = FIRST_LOAD) {
        val path = Files.createTempDirectory("migration-test").resolve(GardenDb.FILE_NAME).toString()
        oldDatabase(
            path, 9,
            listOf(
                "INSERT INTO place (id, name, outdoor, latitude, longitude, rainExposure, windExposure, dryAir, warmth) VALUES (2, 'Shelf', 0, 44.8, 20.5, 'OPEN', 'NORMAL', 0, 'WARM')",
                "INSERT INTO plant (id, name, placeId, archetypeId, canopyWidthCm, potVolumeL, potHeightCm, potShape, potMaterial, drainageHoles, inNurseryPot, rootBound, acquiredOn, " +
                    "lastRepotOn, addedOn, potChangedOn, potWidthCm, lightClass, lux, pictureId, windowFacing, lightSetOn) VALUES " +
                    "(8, 'Fern', 2, 'fern', 30.5, 10.0, 22.0, 'TALL', 'TERRACOTTA', 0, 1, 1, '2026-01-01', '2026-02-01', '2026-01-02', '2026-02-02', 18.5, 'HIGH', 6200.0, 4, 'SOUTH', '2026-03-01')",
                "INSERT INTO event (id, plantId, date, type, moisture) VALUES (5, 7, '2026-11-22', 'CHECK_IN', 'DRY')",
                "INSERT INTO event (id, plantId, date, type, placeId) VALUES (6, 7, '2026-11-23', 'BROUGHT_IN', 2)",
                "INSERT INTO event (id, plantId, date, type, snoozedUntil) VALUES (9, 8, '2026-11-23', 'SNOOZED', '2026-11-24')",
            ),
        )

        val db = Room.databaseBuilder<GardenDb>(path)
            .setDriver(BundledSQLiteDriver())
            .setQueryCoroutineContext(Dispatchers.Default)
            .build()
        try {
            val dao = db.dao()
            assertEquals(
                listOf(
                    PlantEntity(id = 7, name = "Boris", placeId = 1, canopyWidthCm = 35.0, potVolumeL = 3.0, acquiredOn = "2026-10-01"),
                    PlantEntity(
                        id = 8, name = "Fern", placeId = 2, archetypeId = "fern", canopyWidthCm = 30.5, potVolumeL = 10.0, potHeightCm = 22.0, potShape = "TALL",
                        potMaterial = "TERRACOTTA", drainageHoles = false, inNurseryPot = true, rootBound = true, acquiredOn = "2026-01-01", lastRepotOn = "2026-02-01",
                        addedOn = "2026-01-02", potChangedOn = "2026-02-02", potWidthCm = 18.5, lightClass = "HIGH", lux = 6200.0, pictureId = 4,
                        windowFacing = "SOUTH", lightSetOn = "2026-03-01", startWidthCm = null,
                    ),
                ),
                dao.allPlants(),
            )
            assertEquals(
                listOf(
                    EventEntity(id = 3, plantId = 7, date = "2026-11-20", type = "WATERED", ranOutOfBottom = true),
                    EventEntity(id = 5, plantId = 7, date = "2026-11-22", type = "CHECK_IN", moisture = "DRY"),
                    EventEntity(id = 6, plantId = 7, date = "2026-11-23", type = "BROUGHT_IN", placeId = 2),
                    EventEntity(id = 9, plantId = 8, date = "2026-11-23", type = "SNOOZED", snoozedUntil = "2026-11-24", widthCm = null),
                ),
                dao.allEvents(),
            )
            dao.insertSized(EventEntity(plantId = 8, date = "2026-11-24", type = "SIZED", widthCm = 40.0))
            assertEquals(30.5 to 40.0, dao.plant(8)?.let { it.startWidthCm to it.canopyWidthCm })
        } finally {
            db.close()
        }
    }

    companion object {
        /**
         * The tests run in real time, with no virtual time to skip. The first to run load the bundled SQLite library and
         * Room, which on a loaded machine took longer than runTest's default minute.
         */
        val FIRST_LOAD = 5.minutes
    }
}
