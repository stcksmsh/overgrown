// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.notify

import android.content.Context
import androidx.core.content.edit
import com.kostavukicevic.plants.Graph
import com.kostavukicevic.plants.data.AlertEvent
import com.kostavukicevic.plants.data.AlertKind
import com.kostavukicevic.plants.data.AwayPeriod
import com.kostavukicevic.plants.data.PlantEntity
import com.kostavukicevic.plants.data.PlantStatus
import com.kostavukicevic.plants.data.Planner
import com.kostavukicevic.plants.data.alertEvents
import com.kostavukicevic.plants.data.isPrompt
import com.kostavukicevic.plants.data.kind
import com.kostavukicevic.plants.engine.Alert
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.daysUntil
import kotlinx.datetime.plus

/** A plant whose watering prompt fell due on a day away and waited for the return: due since [since]. */
data class Waited(val plant: PlantEntity, val since: LocalDate)

/**
 * What happened during [trip], which ended today: the plants that [waited], longest first, and the [weather] alert
 * events that fell on its days outdoors.
 */
data class WelcomeBack(val trip: AwayPeriod, val waited: List<Waited>, val weather: List<AlertEvent>) {
    val nights: Int get() = trip.leave.daysUntil(trip.back)
}

/**
 * The trip just ended, for "Welcome back". The stored trip is removed on the morning of its return day or by
 * "I'm back" (D95), so a copy is kept here, in app-private preferences that are never exported, until the day after
 * its return. A new trip replaces it.
 */
class Homecoming(private val context: Context, private val graph: Graph) {
    private val prefs get() = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /**
     * The last trip: the stored one while there is one, then the one kept here until its return day has passed. A
     * kept trip whose stored one went before its return day was ended by "I'm back": it now ends today, or, when
     * that was before leaving, there was no trip.
     */
    suspend fun trip(): AwayPeriod? {
        val stored = graph.settings.away.first()
        if (stored != null) {
            if (stored != kept()) keep(stored)
            return stored
        }
        val kept = kept() ?: return null
        val today = graph.garden.today()
        val trip = when {
            kept.back <= today -> kept.takeIf { it.back == today }
            kept.leave < today -> AwayPeriod(kept.leave, today)
            else -> null
        }
        if (trip != kept) keep(trip)
        return trip
    }

    /** "I'm back": the trip ends now, kept first so it can still be told about. */
    suspend fun imBack() {
        trip()
        graph.garden.endAway()
    }

    /** The trip whose return day is today, if any. One of no nights, ended by "I'm back" on its leave day, is none. */
    suspend fun endedToday(): AwayPeriod? = trip()?.takeIf { it.back == graph.garden.today() }

    /** "Welcome back" for the trip that ended today; null on any other day and once closed. */
    suspend fun welcome(): WelcomeBack? {
        val trip = endedToday() ?: return null
        if (prefs.getString(CLOSED, null) == key(trip)) return null
        val r = replayed(trip)
        val waited = r.waited.map { (p, since) -> Waited(p, since) }.sortedWith(compareBy({ it.since }, { it.plant.name }, { it.plant.id }))
        return WelcomeBack(trip, waited, r.weather)
    }

    /** Closes "Welcome back" for the rest of [trip]'s return day. */
    fun close(trip: AwayPeriod) = prefs.edit { putString(CLOSED, key(trip)) }

    /** Whether [plantId] waited through the trip that ended today. */
    suspend fun waitedThrough(plantId: Long): Boolean {
        val trip = endedToday() ?: return false
        return replayed(trip).waited.keys.any { it.id == plantId }
    }

    /** The plants that waited through [trip] and still need watering today. */
    suspend fun waiting(trip: AwayPeriod): List<PlantEntity> =
        replayed(trip).waited.keys.filter { p -> graph.garden.status(p.id)?.today?.isPrompt() == true }

    /** What the days of a trip came to: each plant that waited, with the day it waited from, and the weather. */
    private class Replayed(val waited: Map<PlantEntity, LocalDate>, val weather: List<AlertEvent>)

    private val lock = Mutex()
    private var cached: Pair<List<Any?>, Replayed>? = null

    /**
     * [trip]'s days replayed, once for as long as what they were replayed from stays as it was: the plants, their
     * events before the return, their places and those places' weather and climatology. Today's screen reads it on
     * every change and each prompt job of the return morning asks too, and a replay runs the planner for every plant
     * on every day.
     */
    private suspend fun replayed(trip: AwayPeriod): Replayed = lock.withLock {
        val dao = graph.dao
        val plants = dao.allPlants()
        val placeIds = plants.map { it.placeId }.distinct()
        val from = listOf(
            trip,
            graph.garden.today(),
            plants,
            plants.map { p -> dao.events(p.id).filter { LocalDate.parse(it.date) < trip.back } },
            placeIds.map { dao.place(it) },
            placeIds.map { dao.weather(it) },
            placeIds.map { dao.climatology(it) },
        )
        cached?.takeIf { it.first == from }?.let { return@withLock it.second }
        val r = withContext(Dispatchers.Default) {
            val days = plants.map { p -> p to days(p, trip) }
            Replayed(
                days.mapNotNull { (p, d) -> d.since?.let { p to it } }.toMap(),
                alertEvents(days.mapNotNull { it.second.outdoors }, trip.leave).sortedWith(compareBy({ it.start }, { it.kind })),
            )
        }
        cached = from to r
        r
    }

    /** What one plant's days away came to: the day it waited [since], if it did, and outdoors its status with their alerts. */
    private class Days(val since: LocalDate?, val outdoors: PlantStatus?)

    /**
     * [plant] replayed as it stood on each day of [trip] it was in the app, from the leave day, or the day it was
     * added, to the day before the return.
     *
     * It waited since the first of the last unbroken run of those days on which the planner prompted for it; not at
     * all when the day before the return was not one.
     *
     * Its alerts, outdoors, are those of every replayed day, so an alert the planner raises only for the day it is
     * replayed on, as waterlogging, is not missed. A cold day is the night ending on it, so cold counts from the day
     * after the first replayed day to the return day, and every other kind from the first replayed day to the day
     * before the return.
     */
    private suspend fun days(plant: PlantEntity, trip: AwayPeriod): Days {
        val start = maxOf(trip.leave, added(plant) ?: trip.leave)
        var since: LocalDate? = null
        var outdoors: PlantStatus? = null
        val alerts = ArrayList<Alert>()
        var d = trip.leave
        while (d < trip.back) {
            val s = if (d >= start) replay(plant, d) else null
            since = if (s?.today?.isPrompt() == true) since ?: d else null
            if (s != null && s.place.outdoor) {
                if (outdoors == null) outdoors = s
                alerts += s.alerts
            }
            d = d.plus(DatePeriod(days = 1))
        }
        return Days(since, outdoors?.copy(alerts = alerts.distinctBy { it.type to it.date }.filter { a ->
            if (a.type.kind() == AlertKind.COLD) a.date > start && a.date <= trip.back else a.date >= start && a.date < trip.back
        }))
    }

    private fun added(plant: PlantEntity) = plant.addedOn?.let { LocalDate.Formats.ISO.parseOrNull(it) }

    /** [plant]'s status as the planner saw it on [day], from what was logged up to then. */
    private suspend fun replay(plant: PlantEntity, day: LocalDate): PlantStatus? {
        val dao = graph.dao
        val place = dao.place(plant.placeId) ?: return null
        val events = dao.events(plant.id).filter { LocalDate.parse(it.date) <= day }
        return Planner.status(plant, place, events, dao.weather(place.id), dao.climatology(place.id), graph.careDb, day)
    }

    private fun kept(): AwayPeriod? {
        val parts = prefs.getString(TRIP, null)?.split('|') ?: return null
        val leave = parts.getOrNull(0)?.let { LocalDate.Formats.ISO.parseOrNull(it) }
        val back = parts.getOrNull(1)?.let { LocalDate.Formats.ISO.parseOrNull(it) }
        return if (leave != null && back != null && back > leave) AwayPeriod(leave, back) else null
    }

    private fun keep(trip: AwayPeriod?) = prefs.edit { if (trip == null) remove(TRIP) else putString(TRIP, key(trip)) }

    companion object {
        private const val PREFS = "away_back"
        private const val TRIP = "trip"
        private const val CLOSED = "closed"
        fun key(trip: AwayPeriod) = "${trip.leave}|${trip.back}"
    }
}
