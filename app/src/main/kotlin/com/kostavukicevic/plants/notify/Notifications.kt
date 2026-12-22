// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.notify

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.kostavukicevic.plants.Graph
import com.kostavukicevic.plants.MainActivity
import com.kostavukicevic.plants.R
import com.kostavukicevic.plants.Texts
import com.kostavukicevic.plants.Voice
import com.kostavukicevic.plants.data.AlertAck
import com.kostavukicevic.plants.data.AlertEvent
import com.kostavukicevic.plants.data.AlertKind
import com.kostavukicevic.plants.data.AwayPeriod
import com.kostavukicevic.plants.data.BeforeYouGo
import com.kostavukicevic.plants.data.ColdStay
import com.kostavukicevic.plants.data.alertEvents
import com.kostavukicevic.plants.data.alreadyPosted
import com.kostavukicevic.plants.data.applyAcks
import com.kostavukicevic.plants.data.decodeAckList
import com.kostavukicevic.plants.data.encodeAckList
import com.kostavukicevic.plants.data.eventHigh
import com.kostavukicevic.plants.data.eventNights
import com.kostavukicevic.plants.data.legacyPosted
import com.kostavukicevic.plants.data.PlaceEntity
import com.kostavukicevic.plants.data.PlantEntity
import com.kostavukicevic.plants.data.PlantStatus
import com.kostavukicevic.plants.data.Reminder
import com.kostavukicevic.plants.data.isPrompt
import com.kostavukicevic.plants.engine.Action
import com.kostavukicevic.plants.engine.CareProfile
import com.kostavukicevic.plants.engine.Moisture
import com.kostavukicevic.plants.engine.Solar
import com.kostavukicevic.plants.engine.WaterStrategy
import com.kostavukicevic.plants.graph
import com.kostavukicevic.plants.weather.RefreshSchedule
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atTime
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime
import java.util.concurrent.TimeUnit
import kotlin.random.Random
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant
import kotlin.time.toJavaDuration

object Notifier {
    const val CHANNEL_PROMPTS = "prompts"
    const val CHANNEL_ALERTS = "alerts"
    const val CHANNEL_STATUS = "status"

    fun createChannels(c: Context) {
        val nm = c.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannels(
            listOf(
                NotificationChannel(CHANNEL_PROMPTS, c.getString(R.string.channel_prompts), NotificationManager.IMPORTANCE_DEFAULT),
                NotificationChannel(CHANNEL_ALERTS, c.getString(R.string.channel_alerts), NotificationManager.IMPORTANCE_HIGH),
                NotificationChannel(CHANNEL_STATUS, c.getString(R.string.channel_status), NotificationManager.IMPORTANCE_LOW),
            ),
        )
    }

    fun allowed(c: Context) = Build.VERSION.SDK_INT < 33 ||
        ContextCompat.checkSelfPermission(c, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    private fun openApp(c: Context, plantId: Long?) = PendingIntent.getActivity(
        c, plantId?.toInt() ?: 0,
        Intent(c, MainActivity::class.java).putExtra(MainActivity.EXTRA_PLANT, plantId ?: -1L).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    /**
     * Watered on a pot with holes: a notification cannot ask whether water ran out, so it opens the plant at that
     * question and records nothing. Its data URI keeps it apart from the plain open-the-app intent.
     */
    internal fun askWatered(c: Context, plantId: Long): Intent =
        Intent(c, MainActivity::class.java).setData(Uri.parse("overgrown://watered/$plantId"))
            .putExtra(MainActivity.EXTRA_PLANT, plantId).putExtra(MainActivity.EXTRA_ASK_WATERED, true)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)

    /**
     * An alert's notification opens its event's "What to do" page. Its own request code and data URI keep it apart from the plain
     * open-the-app intent and from another event's, which would otherwise share one PendingIntent and its extras.
     */
    private fun openAlert(c: Context, posted: AlertAck) = PendingIntent.getActivity(
        c, alertId(posted),
        Intent(c, MainActivity::class.java).setData(Uri.parse("overgrown://alert/${posted.kind}/${posted.start}"))
            .putExtra(MainActivity.EXTRA_ALERT_KIND, posted.kind.name).putExtra(MainActivity.EXTRA_ALERT_START, posted.start)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    /** Opens the spot chooser for the event's plants (D115); with the app closed it starts on the chooser. */
    private fun openBringIn(c: Context, posted: AlertAck, e: AlertEvent) = PendingIntent.getActivity(
        c, alertId(posted) + 1,
        Intent(c, MainActivity::class.java).setData(Uri.parse("overgrown://bringin/${posted.kind}/${posted.start}"))
            .putExtra(MainActivity.EXTRA_BRING_IN, e.plants.map { it.id }.toLongArray())
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    /**
     * The data URI names the plant or event and the answer, so no two actions share a PendingIntent even where
     * request codes collide: Android tells PendingIntents apart by action and data, not by extras.
     */
    private fun actionIntent(c: Context, requestCode: Int, action: String, data: String, extras: Intent.() -> Unit) = PendingIntent.getBroadcast(
        c, requestCode,
        Intent(c, ActionReceiver::class.java).setAction(action).setData(Uri.parse("overgrown://$data")).apply(extras),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun plantAction(c: Context, action: String, plantId: Long, index: Int, moisture: Moisture? = null) =
        actionIntent(c, (plantId * 8 + index).toInt(), action, "plant/$plantId/${moisture ?: "action"}") {
            putExtra(ActionReceiver.EXTRA_PLANT, plantId)
            if (moisture != null) putExtra(ActionReceiver.EXTRA_MOISTURE, moisture.name)
        }

    /** The action carries the posted event's kind, range, severity and plants, matched later as [alreadyPosted] does. */
    private fun eventAction(c: Context, action: String, posted: AlertAck): PendingIntent {
        val record = encodeAckList(listOf(posted))
        return actionIntent(c, 31 * alertId(posted) + action.hashCode(), action, "event/${Uri.encode(record)}") { putExtra(ActionReceiver.EXTRA_EVENT, record) }
    }

    fun promptId(plantId: Long) = (plantId * 100).toInt()

    /**
     * One notification per plant: a watering prompt, the feeding and repotting reminders due today,
     * or both together. True if it was shown. [boris] voices the body; the title is plain in both voices. A soil
     * check offers [soil]'s answers, the same as the plant's card on Today. Watered on a pot with [drainageHoles] opens
     * the app at the run-out question; on one without, it records the watering.
     */
    fun postPrompt(
        c: Context,
        plantId: Long,
        plantName: String,
        action: Action,
        reminders: List<Reminder>,
        boris: Boolean,
        soil: Texts.SoilQuestion = Texts.soilQuestion(WaterStrategy.DRY_TOP_PART, CareProfile(WaterStrategy.DRY_TOP_PART)),
        drainageHoles: Boolean = false,
        /** Replaces the plant's notification without sounding again. */
        quiet: Boolean = false,
    ): Boolean {
        if (!allowed(c)) return false
        val prompt = action.isPrompt()
        if (!prompt && reminders.isEmpty()) return false
        val title = when (action) {
            is Action.WaterNow -> c.getString(R.string.notif_water_title, plantName)
            is Action.CheckSoil -> c.getString(R.string.notif_check_title, plantName)
            Action.RepotOrWaterDaily -> c.getString(R.string.notif_repot_title, plantName)
            else -> c.getString(R.string.notif_reminder_title, plantName)
        }
        val text = (listOfNotNull(if (prompt) Texts.action(c, action, boris) else null) + reminders.map { Texts.reminder(c, it) })
            .reduceOrNull { a, b -> c.getString(R.string.two_sentences, a, b) } ?: ""
        val b = NotificationCompat.Builder(c, CHANNEL_PROMPTS)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(openApp(c, plantId))
            .setAutoCancel(true)
            .setSilent(quiet)
        // A soil check is answered with its two or three answers: Android shows at most three actions, so it has no Snooze.
        // Watered and Snooze answer a watering prompt; a reminder alone opens the plant.
        if (action is Action.CheckSoil) {
            for ((i, answer) in soil.answers.withIndex()) {
                b.addAction(0, c.getString(answer.first), plantAction(c, ActionReceiver.ACTION_ANSWER, plantId, 2 + i, answer.second))
            }
        } else if (prompt) {
            val watered = if (drainageHoles) {
                PendingIntent.getActivity(c, (plantId * 8).toInt(), askWatered(c, plantId), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            } else {
                plantAction(c, ActionReceiver.ACTION_WATERED, plantId, 0)
            }
            b.addAction(0, c.getString(R.string.notif_action_watered), watered)
                .addAction(0, c.getString(R.string.notif_action_snooze), plantAction(c, ActionReceiver.ACTION_SNOOZE, plantId, 1))
        }
        return post(c, promptId(plantId), b.build())
    }

    /** Alert notifications are tagged, so their ids never meet [promptId] or [STALE_ID]. */
    const val ALERT_TAG = "alert"

    /** One posted event's notification: the same kind and first day replace it. */
    fun alertId(posted: AlertAck) = "${posted.kind}-${posted.start}".hashCode()

    /**
     * One notification per weather event, naming all its plants: "Frost Mon-Wed: Boris". True if it was shown.
     * [boris] voices the body after the plain instruction; the title is plain in both voices.
     */
    fun postAlert(c: Context, e: AlertEvent, today: LocalDate, boris: Boolean): Boolean {
        if (!allowed(c)) return false
        val text = Texts.eventAdvice(c, e, boris)
        val b = NotificationCompat.Builder(c, CHANNEL_ALERTS)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(Texts.eventTitle(c, e, today))
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(openAlert(c, AlertAck.of(e)))
            .setAutoCancel(true)
        return post(c, alertId(AlertAck.of(e)), answers(c, b, AlertAck.of(e), e).build(), ALERT_TAG)
    }

    /**
     * A cold event's notification has "Brought in", which asks where each plant went, and "Details" (D115): a cold
     * spell is answered by bringing the plants in, so it has no Done or Dismiss. Every other kind has Done and Dismiss.
     */
    private fun answers(c: Context, b: NotificationCompat.Builder, posted: AlertAck, e: AlertEvent): NotificationCompat.Builder =
        if (e.kind == AlertKind.COLD) {
            b.addAction(0, c.getString(R.string.notif_action_brought_in), openBringIn(c, posted, e))
                .addAction(0, c.getString(R.string.bring_in_details), openAlert(c, posted))
        } else {
            b.addAction(0, c.getString(R.string.alert_done), eventAction(c, ActionReceiver.ACTION_DONE, posted))
                .addAction(0, c.getString(R.string.alert_dismiss), eventAction(c, ActionReceiver.ACTION_DISMISS, posted))
        }

    /**
     * The evening notification before one more night of a cold event already posted as [posted]: "Tonight about −5 °C:
     * Boris", then what to do. It takes the event's notification slot.
     * [minC] is that night's forecast low, null where there is none. True if it was shown.
     */
    fun postNight(c: Context, posted: AlertAck, e: AlertEvent, minC: Double?, boris: Boolean): Boolean {
        if (!allowed(c)) return false
        val text = Texts.eventAdvice(c, e, boris)
        val b = NotificationCompat.Builder(c, CHANNEL_ALERTS)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(Texts.nightTitle(c, e, minC))
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(openAlert(c, posted))
            .setAutoCancel(true)
        return post(c, alertId(posted), answers(c, b, posted, e).build(), ALERT_TAG)
    }

    /**
     * The morning notification on a cold-event day above freezing: the plants can go back out. It replaces the
     * evening's in the event's slot. True if it was shown.
     */
    fun postMorning(c: Context, posted: AlertAck, e: AlertEvent, boris: Boolean): Boolean {
        if (!allowed(c)) return false
        val text = Texts.morningAdvice(c, e, boris)
        val n = NotificationCompat.Builder(c, CHANNEL_ALERTS)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(Texts.morningTitle(c, e))
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(openAlert(c, posted))
            .setAutoCancel(true)
            .build()
        return post(c, alertId(posted), n, ALERT_TAG)
    }

    /** Takes down the notification posted for [posted]. */
    fun cancelAlert(c: Context, posted: AlertAck) = NotificationManagerCompat.from(c).cancel(ALERT_TAG, alertId(posted))

    /** A plant's take-out notification is tagged, so its id, the plant's, never meets another's. */
    const val TAKE_OUT_TAG = "takeout"

    /**
     * Once a plant's cold nights are over: "Take Boris back out to Balcony", where it is now, and "Taken out" (D110).
     * Opens the plant. True if it was shown.
     */
    fun postTakeOut(c: Context, stay: ColdStay): Boolean {
        if (!allowed(c)) return false
        val text = c.getString(R.string.inside_at, stay.inside.name)
        val n = NotificationCompat.Builder(c, CHANNEL_PROMPTS)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(c.getString(R.string.take_out_title, stay.plant.name, stay.place.name))
            .setContentText(text)
            .setContentIntent(openApp(c, stay.plant.id))
            .setAutoCancel(true)
            .addAction(0, c.getString(R.string.inside_taken_out), plantAction(c, ActionReceiver.ACTION_TAKEN_OUT, stay.plant.id, 7))
            .build()
        return post(c, stay.plant.id.toInt(), n, TAKE_OUT_TAG)
    }

    fun cancelTakeOut(c: Context, plantId: Long) = NotificationManagerCompat.from(c).cancel(TAKE_OUT_TAG, plantId.toInt())

    /** Asks for a foreground visit to refresh the forecast. [boris] voices the body; the title is plain in both voices. */
    fun postStale(c: Context, boris: Boolean) {
        if (!allowed(c)) return
        val n = NotificationCompat.Builder(c, CHANNEL_STATUS)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(c.getString(R.string.notif_stale_title))
            .setContentText(Voice.string(c.resources, boris, R.string.notif_stale_text))
            .setContentIntent(openApp(c, null))
            .setAutoCancel(true)
            .build()
        post(c, STALE_ID, n)
    }

    const val STALE_ID = 1

    /** The "Before you go" notification is tagged, so its id never meets another's. */
    const val BEFORE_TAG = "before"

    /**
     * What is left to do before a trip, "Before you go: water 2 plants, protect 1 plant". Opens Today. True if shown;
     * false also when nothing is left.
     */
    fun postBefore(c: Context, plan: BeforeYouGo): Boolean {
        if (!allowed(c)) return false
        val parts = listOfNotNull(
            plan.waterLeft.takeIf { it > 0 }?.let { c.resources.getQuantityString(R.plurals.before_notify_water, it, it) },
            plan.protectLeft.takeIf { it > 0 }?.let { c.resources.getQuantityString(R.plurals.before_notify_protect, it, it) },
            plan.heldLeft.takeIf { it > 0 }?.let { c.resources.getQuantityString(R.plurals.before_notify_held, it, it) },
        )
        if (parts.isEmpty()) return false
        val text = c.getString(R.string.before_notify, parts.reduce { acc, p -> c.getString(R.string.today_day_list, acc, p) })
        val n = NotificationCompat.Builder(c, CHANNEL_PROMPTS)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(openApp(c, null))
            .setAutoCancel(true)
            .build()
        return post(c, 0, n, BEFORE_TAG)
    }

    /** Takes down the "Before you go" notification, once its trip has ended or been replaced. */
    fun cancelBefore(c: Context) = NotificationManagerCompat.from(c).cancel(BEFORE_TAG, 0)

    /** The "Back today?" notification is tagged, so its id never meets another's. */
    const val BACK_TAG = "back"

    /** On a trip's return morning, in place of the prompts that waited: "Back today? 2 plants are waiting." Opens Today. */
    fun postBack(c: Context, plants: Int): Boolean {
        if (!allowed(c)) return false
        val text = c.resources.getQuantityString(R.plurals.back_notify, plants, plants)
        val n = NotificationCompat.Builder(c, CHANNEL_PROMPTS)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(text)
            .setContentIntent(openApp(c, null))
            .setAutoCancel(true)
            .build()
        return post(c, 0, n, BACK_TAG)
    }

    fun cancelBack(c: Context) = NotificationManagerCompat.from(c).cancel(BACK_TAG, 0)

    /** The person can revoke the permission at any moment; a missed reminder is better than a crash. */
    private fun post(c: Context, id: Int, n: android.app.Notification, tag: String? = null): Boolean {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(c, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return false
        return try {
            NotificationManagerCompat.from(c).notify(tag, id, n)
            true
        } catch (e: SecurityException) {
            android.util.Log.w("Overgrown", "notification permission revoked", e)
            false
        }
    }
}

/**
 * The actions on a notification: Watered and Snooze, the soil answers, and Done and Dismiss on an alert event.
 * A notification cannot ask whether water ran out, so Watered here records only a pot without holes; see DECISIONS.
 */
class ActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action
        val plantId = intent.getLongExtra(EXTRA_PLANT, -1).takeIf { it > 0 }
        val posted = decodeAckList(intent.getStringExtra(EXTRA_EVENT)).singleOrNull()
        // Only a band the engine knows (each strategy offers its own, Learning.soilAnswers); anything else is ignored.
        val moisture = intent.getStringExtra(EXTRA_MOISTURE)?.let { m -> Moisture.entries.find { it.name == m } }
        val valid = when (action) {
            ACTION_WATERED, ACTION_SNOOZE, ACTION_TAKEN_OUT -> plantId != null
            ACTION_ANSWER -> plantId != null && moisture != null
            ACTION_DONE, ACTION_DISMISS -> posted != null
            else -> false
        }
        if (!valid) return
        val pending = goAsync()
        val g = context.graph
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                if (action == ACTION_TAKEN_OUT && plantId != null) {
                    g.scheduler.takenOut(plantId)
                } else if (plantId != null) {
                    // A plant deleted since the notification was posted takes no answer.
                    val plant = g.garden.plant(plantId)
                    // A pot with holes is asked whether water ran out, which this broadcast cannot do, and Android 10+
                    // does not let a receiver open the app: one posted before Watered opened the app records nothing
                    // and is posted again, quietly, with the Watered that opens the question.
                    val ask = action == ACTION_WATERED && plant?.drainageHoles == true
                    val status = if (ask) g.garden.status(plantId) else null
                    val reposted = status != null && Notifier.postPrompt(
                        context, plantId, status.plant.name, status.today, status.reminders, g.settings.borisVoice.first(),
                        Texts.soilQuestion(status), drainageHoles = true, quiet = true,
                    )
                    if (plant != null) when (action) {
                        // An undrained pot cannot run out.
                        ACTION_WATERED -> if (!ask) g.garden.watered(plantId, ranOutOfBottom = false)
                        ACTION_SNOOZE -> g.garden.snooze(plantId)
                        ACTION_ANSWER -> if (moisture != null) g.garden.checkIn(plantId, moisture.name)
                    }
                    if (!reposted) NotificationManagerCompat.from(context).cancel(Notifier.promptId(plantId))
                } else if (posted != null) {
                    // A cold spell's notification answers its own night only, so its later evenings and mornings
                    // still come; Done for the whole spell is on its card in the app (D92).
                    // Matched by overlap, so a tap on a later day still finds the event. One already gone (Done on
                    // Today) or now worse than the notification said has nothing to store: the person did not see it.
                    // A refresh can split the posted range at a milder day; the answer covers every part (D42).
                    if (posted.kind != AlertKind.COLD) for (e in g.garden.alertEvents().filter { alreadyPosted(listOf(posted), it) }) {
                        if (action == ACTION_DONE) g.garden.done(e) else g.garden.dismiss(e)
                    }
                    Notifier.cancelAlert(context, posted)
                }
                g.scheduler.reschedule()
                g.changed()
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        const val ACTION_WATERED = "com.kostavukicevic.plants.WATERED"
        const val ACTION_SNOOZE = "com.kostavukicevic.plants.SNOOZE"
        const val ACTION_ANSWER = "com.kostavukicevic.plants.ANSWER"
        const val ACTION_DONE = "com.kostavukicevic.plants.DONE"
        const val ACTION_DISMISS = "com.kostavukicevic.plants.DISMISS"
        const val ACTION_TAKEN_OUT = "com.kostavukicevic.plants.TAKEN_OUT"
        const val EXTRA_PLANT = "plant"
        const val EXTRA_MOISTURE = "moisture"
        const val EXTRA_EVENT = "event"
    }
}

/** Posts one notification when it comes due, after checking it is still due. */
class NotifyWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val c = applicationContext
        val g = c.graph
        when (inputData.getString(KIND)) {
            KIND_PROMPT -> g.scheduler.runPrompt(inputData.getLong(PLANT, -1))
            // Jobs armed before DAY existed carry none: they count as the day they run.
            KIND_REMINDER -> g.scheduler.runReminder(inputData.getLong(PLANT, -1), inputData.getString(DAY)?.let(LocalDate::parse))
            KIND_ALERT -> decodeAckList(inputData.getString(KEY)).singleOrNull()?.let { g.scheduler.postEvent(it) }
            KIND_NIGHT, KIND_MORNING -> {
                val ack = decodeAckList(inputData.getString(KEY)).singleOrNull()
                val day = inputData.getString(DAY)?.let(LocalDate::parse)
                if (ack != null && day != null) {
                    if (inputData.getString(KIND) == KIND_NIGHT) g.scheduler.runNight(ack, day) else g.scheduler.runMorning(ack, day)
                }
            }
            KIND_STALE -> Notifier.postStale(c, g.settings.borisVoice.first())
            KIND_BEFORE -> g.scheduler.runBefore()
            KIND_BACK -> g.scheduler.runBack()
            KIND_TAKE_OUT -> g.scheduler.runTakeOut(inputData.getLong(PLANT, -1))
        }
        return Result.success()
    }

    companion object {
        const val KIND = "kind"; const val PLANT = "plant"; const val KEY = "key"; const val DAY = "day"
        const val KIND_PROMPT = "prompt"; const val KIND_REMINDER = "reminder"; const val KIND_ALERT = "alert"; const val KIND_STALE = "stale"
        const val KIND_NIGHT = "night"; const val KIND_MORNING = "morning"; const val KIND_BEFORE = "before"; const val KIND_BACK = "back"
        const val KIND_TAKE_OUT = "takeout"
    }
}

/**
 * The single daily background job: one Open-Meteo refresh (never MET Norway) at this install's own
 * time of day, then local recomputation and rescheduling.
 */
class RefreshWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val g = applicationContext.graph
        g.garden.refreshWeather(foreground = false)
        g.scheduler.reschedule()
        return Result.success()
    }
}

/** Plans notifications ahead from the cached forecast. No exact alarms: WorkManager delivers within minutes. */
class Scheduler(private val context: Context, private val graph: Graph) {
    private val work get() = WorkManager.getInstance(context)
    private val prefs get() = context.getSharedPreferences("posted_alerts", Context.MODE_PRIVATE)

    suspend fun ensureDailyRefresh() {
        val seed = graph.settings.installSeed { Random.nextLong() }
        val delay = RefreshSchedule.delayUntilNext(Clock.System.now(), TimeZone.currentSystemDefault(), RefreshSchedule.minuteOfDay(seed))
        val request = PeriodicWorkRequestBuilder<RefreshWorker>(1, TimeUnit.DAYS)
            .setInitialDelay(delay.toJavaDuration())
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        work.enqueueUniquePeriodicWork("daily-refresh", ExistingPeriodicWorkPolicy.KEEP, request)
    }

    /** Recomputes every plant and replaces the pending notifications. */
    suspend fun reschedule() {
        val now = Clock.System.now()
        val zone = TimeZone.currentSystemDefault()
        work.cancelAllWorkByTag(TAG)
        val statuses = graph.garden.statuses()
        val today = graph.garden.today()
        for (s in statuses) {
            s.nextPrompt?.let { (date, _) -> schedulePrompt(s.plant.id, date, today) }
            scheduleReminder(s, today, includeToday = true)
        }
        forgetPrompts(keep = statuses.map { it.plant.id }.toSet())
        forgetColdDays(today)
        // Events marked Done or dismissed are not visible, so they are not scheduled; but a cold spell dismissed on
        // its card is hidden today only (D35), so its evenings and mornings after today still come.
        val visible = graph.garden.alertEvents(statuses)
        val dones = graph.settings.alertAcks().filter { it.dismissedOn == null }
        val dismissedCold = alertEvents(statuses, today).filter { e ->
            e.kind == AlertKind.COLD && visible.none { it.key == e.key } && applyAcks(listOf(e), dones, today).first.isNotEmpty()
        }
        for (e in visible + dismissedCold) {
            // Timed by the sun at the first plant's place.
            val place = statuses.find { it.plant.id == e.plants.first().id }?.place
            val record = encodeAckList(listOf(AlertAck.of(e)))
            if (e.kind == AlertKind.COLD) {
                scheduleColdDays(e, statuses, place, record, today, now, zone, afterToday = e in dismissedCold)
                continue
            }
            if (eventPosted(e, today)) continue
            // At sunset the evening before, so there is time to move or wrap the pots.
            val at = eveningAt(place, e.start.minus(DatePeriod(days = 1)), zone)
            enqueue("alert-${e.key}", at - now, workDataOf(NotifyWorker.KIND to NotifyWorker.KIND_ALERT, NotifyWorker.KEY to record))
        }
        // If the forecast gets old, ask the person to open the app (where MET Norway may be used).
        val outdoor = statuses.filter { it.place.outdoor }
        val lastFetch = outdoor.map { it.place.id }.distinct().mapNotNull { graph.garden.lastFetchOnce(it) }.maxOrNull()
        if (outdoor.isNotEmpty()) {
            val staleAt = (lastFetch?.let { Instant.fromEpochMilliseconds(it) } ?: now) + STALE_AFTER
            enqueue("stale", staleAt - now, workDataOf(NotifyWorker.KIND to NotifyWorker.KIND_STALE))
        }
        scheduleBefore(graph.garden.beforeYouGo(statuses, visible), now, zone)
        scheduleBack(now, zone)
        scheduleTakeOuts(statuses, now, zone)
    }

    /**
     * Stores that [plantId] went into [placeId], from the spot chooser. A cold event with no plant left outside is gone,
     * so its notification comes down. False when nothing was stored: the plant is inside already (a second tap), or
     * the plant or the place changed kind, or went, since the chooser was shown.
     */
    suspend fun broughtIn(plantId: Long, placeId: Long): Boolean {
        if (graph.garden.status(plantId)?.inside != null) return false
        val before = graph.garden.alertEvents().filter { e -> e.kind == AlertKind.COLD && e.plants.any { it.id == plantId } }
        try {
            graph.garden.broughtInside(plantId, placeId)
        } catch (_: IllegalArgumentException) {
            return false
        }
        val after = graph.garden.alertEvents()
        for (e in before) if (after.none { AlertAck.of(e).overlaps(it) }) cancelEvent(e)
        return true
    }

    /** "Taken out" from the take-out prompt or its notification: stored only while the plant is still inside. */
    suspend fun takenOut(plantId: Long) {
        if (graph.garden.status(plantId)?.inside != null) graph.garden.takenOut(plantId)
        Notifier.cancelTakeOut(context, plantId)
    }

    /**
     * Each plant inside since a cold event gets its take-out notification once, at the morning after its last cold
     * night (D110). One already due is posted now, but never at night: then it waits for the morning. The record of
     * stays that ended is forgotten.
     */
    private suspend fun scheduleTakeOuts(statuses: List<PlantStatus>, now: Instant, zone: TimeZone) {
        val stays = graph.garden.coldStays(statuses) { p, d -> morningAt(p, d, zone) }
        val keys = stays.map { takeOutKey(it.event) }.toSet()
        val stale = prefs.all.keys.filter { it.startsWith(TAKE_OUT_PREFIX) && it !in keys }
        if (stale.isNotEmpty()) prefs.edit { for (k in stale) remove(k) }
        for (s in stays) {
            if (alertPosted(takeOutKey(s.event))) continue
            val local = now.toLocalDateTime(zone)
            val at = when {
                s.outAt > now -> s.outAt
                local.time >= NIGHT_START -> morningAt(s.place, local.date.plus(DatePeriod(days = 1)), zone)
                local.time < NIGHT_END -> morningAt(s.place, local.date, zone)
                else -> now
            }
            enqueue("takeout-${s.plant.id}", at - now, workDataOf(NotifyWorker.KIND to NotifyWorker.KIND_TAKE_OUT, NotifyWorker.PLANT to s.plant.id))
        }
    }

    /** Posts [plantId]'s take-out notification if its cold nights are over and it was not posted for this stay. */
    suspend fun runTakeOut(plantId: Long): Boolean {
        val zone = TimeZone.currentSystemDefault()
        val stay = graph.garden.takeOuts(graph.garden.statuses()) { p, d -> morningAt(p, d, zone) }.find { it.plant.id == plantId } ?: return false
        val key = takeOutKey(stay.event)
        synchronized(POSTED_LOCK) {
            if (alertPosted(key) || !Notifier.postTakeOut(context, stay)) return false
            markAlertPosted(key)
        }
        // Today shows the take-out card from now too.
        graph.changed()
        return true
    }

    /**
     * "Back today?", once per trip: at the reminder time on the return day, or now when that has passed on it.
     * Whether any plant is waiting is checked when it runs. The record of other trips is forgotten.
     */
    private suspend fun scheduleBack(now: Instant, zone: TimeZone) {
        val trip = graph.homecoming.trip()
        val key = trip?.let { backKey(it) }
        val stale = prefs.all.keys.filter { it.startsWith(BACK_PREFIX) && it != key }
        if (stale.isNotEmpty()) prefs.edit { for (k in stale) remove(k) }
        if (trip == null || key == null || alertPosted(key)) return
        val at = maxOf(trip.back.atTime(graph.settings.reminderTime.first()).toInstant(zone), now)
        enqueue("back", at - now, workDataOf(NotifyWorker.KIND to NotifyWorker.KIND_BACK))
    }

    /** Posts "Back today?" on a trip's return day if plants are waiting, unless posted for that trip or "I'm back" was said. */
    suspend fun runBack(): Boolean {
        val trip = graph.homecoming.endedToday() ?: return false
        val key = backKey(trip)
        if (alertPosted(key) || graph.homecoming.confirmed(trip)) return false
        val plants = graph.homecoming.waiting(trip).size
        if (plants == 0) return false
        // Checked, posted and recorded as one step: the prompt jobs of that morning call this too, and "I'm back" may
        // have been said while the plants were worked out.
        synchronized(Homecoming.BACK_LOCK) {
            if (alertPosted(key) || graph.homecoming.confirmed(trip) || !Notifier.postBack(context, plants)) return false
            markAlertPosted(key)
            return true
        }
    }

    /**
     * "Before you go", once per trip: at the reminder time the day before leaving, or now when that has passed and the
     * leave day has not. None when nothing is left to do; checked again when it runs. With no trip to prepare, the one
     * posted is taken down and the record of other trips forgotten, so a trip saved again posts again.
     */
    private suspend fun scheduleBefore(plan: BeforeYouGo?, now: Instant, zone: TimeZone) {
        val key = plan?.let { beforeKey(it) }
        val stale = prefs.all.keys.filter { it.startsWith(BEFORE_PREFIX) && it != key }
        // One posted for an ended or replaced trip comes down with its record.
        if (stale.isNotEmpty()) prefs.edit { for (k in stale) remove(k) }
        if (plan == null || stale.isNotEmpty()) Notifier.cancelBefore(context)
        if (plan == null || key == null || alertPosted(key) || plan.waterLeft + plan.protectLeft + plan.heldLeft == 0) return
        val at = plan.trip.leave.minus(DatePeriod(days = 1)).atTime(graph.settings.reminderTime.first()).toInstant(zone)
        enqueue("before", at - now, workDataOf(NotifyWorker.KIND to NotifyWorker.KIND_BEFORE))
    }

    /** Posts "Before you go" if the trip still has something left to do and it was not posted for this trip. */
    suspend fun runBefore(): Boolean {
        val statuses = graph.garden.statuses()
        val plan = graph.garden.beforeYouGo(statuses, graph.garden.alertEvents(statuses)) ?: return false
        val key = beforeKey(plan)
        if (alertPosted(key) || !Notifier.postBefore(context, plan)) return false
        markAlertPosted(key)
        return true
    }

    /**
     * A cold event's jobs: at sunset the evening before each of its days (the night that ends on it), and at sunrise
     * plus [MORNING_AFTER_SUNRISE] on each day whose forecast high is above 0 °C. An evening already past is skipped
     * unless it is today's, which posts now. A morning already past is posted now on its own day before noon, else
     * skipped. [afterToday] (dismissed today) leaves out today's evening and morning. Each is checked again when it
     * runs (D92).
     */
    private fun scheduleColdDays(
        e: AlertEvent, statuses: List<PlantStatus>, place: PlaceEntity?, record: String, today: LocalDate, now: Instant, zone: TimeZone,
        afterToday: Boolean,
    ) {
        var day = e.start
        while (day <= e.end) {
            val evening = day.minus(DatePeriod(days = 1))
            if (evening > today || evening == today && !afterToday) {
                enqueue(
                    "night-$day", eveningAt(place, evening, zone) - now,
                    workDataOf(NotifyWorker.KIND to NotifyWorker.KIND_NIGHT, NotifyWorker.KEY to record, NotifyWorker.DAY to day.toString()),
                )
            }
            val high = eventHigh(e, statuses, day)
            val morning = morningAt(place, day, zone)
            if (high != null && high > 0 && !alertPosted(morningKey(day)) && !(afterToday && day <= today) && (morning >= now || beforeNoon(day, now, zone))) {
                enqueue(
                    "morning-$day", morning - now,
                    workDataOf(NotifyWorker.KIND to NotifyWorker.KIND_MORNING, NotifyWorker.KEY to record, NotifyWorker.DAY to day.toString()),
                )
            }
            day = day.plus(DatePeriod(days = 1))
        }
    }

    /**
     * The evening job before the cold night ending on [night]. The first evening of an event, or one that has grown
     * more severe or reached another plant, posts the event's alert; every later evening posts "Tonight about −5 °C",
     * once. Nothing once the event is Done on its card, or on a day it is dismissed there: it is not visible then.
     */
    suspend fun runNight(scheduled: AlertAck, night: LocalDate) {
        val statuses = graph.garden.statuses()
        val today = graph.garden.today()
        val e = graph.garden.alertEvents(statuses).find { scheduled.overlaps(it) && night in it.start..it.end } ?: return
        val key = nightKey(night)
        if (!eventPosted(e, today)) {
            if (postEvent(AlertAck.of(e))) markAlertPosted(key)
            return
        }
        val minC = eventNights(e, statuses).find { it.date == night }?.value
        val boris = graph.settings.borisVoice.first()
        synchronized(POSTED_LOCK) {
            if (alertPosted(key)) return
            val posted = postedEvents(today).firstOrNull { it.overlaps(e) } ?: return
            if (Notifier.postNight(context, posted, e, minC, boris)) markAlertPosted(key)
        }
    }

    /**
     * The morning job on a cold-event [day]: the plants can go back out, once, if the day's forecast high is still
     * above 0 °C. Not on another day or after noon (a job held up), and not while the event is hidden on its card.
     */
    suspend fun runMorning(scheduled: AlertAck, day: LocalDate) {
        val statuses = graph.garden.statuses()
        val today = graph.garden.today()
        if (today != day || !beforeNoon(day, Clock.System.now(), TimeZone.currentSystemDefault())) return
        val e = graph.garden.alertEvents(statuses).find { scheduled.overlaps(it) && day in it.start..it.end } ?: return
        val high = eventHigh(e, statuses, day)
        if (high == null || high <= 0) return
        val boris = graph.settings.borisVoice.first()
        synchronized(POSTED_LOCK) {
            val key = morningKey(day)
            if (alertPosted(key)) return
            // An event never posted (its only night had passed when it was found) still has a slot of its own.
            val posted = postedEvents(today).firstOrNull { it.overlaps(e) } ?: AlertAck.of(e)
            if (Notifier.postMorning(context, posted, e, boris)) markAlertPosted(key)
        }
    }

    private fun beforeNoon(day: LocalDate, now: Instant, zone: TimeZone) = now < day.atTime(LocalTime(12, 0)).toInstant(zone)

    private fun sunTimes(place: PlaceEntity?, day: LocalDate, zone: TimeZone) =
        place?.let { Solar.sunriseSunset(it.latitude, it.longitude, day, zone) }

    /** Sunset on [day] at [place]; [EVENING_FALLBACK] where the sun does not set or the place is unknown. */
    fun eveningAt(place: PlaceEntity?, day: LocalDate, zone: TimeZone): Instant =
        sunTimes(place, day, zone)?.second ?: day.atTime(EVENING_FALLBACK).toInstant(zone)

    /** Sunrise plus [MORNING_AFTER_SUNRISE] on [day] at [place]; [MORNING_FALLBACK] where the sun does not rise. */
    fun morningAt(place: PlaceEntity?, day: LocalDate, zone: TimeZone): Instant =
        sunTimes(place, day, zone)?.first?.plus(MORNING_AFTER_SUNRISE) ?: day.atTime(MORNING_FALLBACK).toInstant(zone)

    /** Drops the once-only records of cold evenings and mornings before [today], and any unreadable one. */
    private fun forgetColdDays(today: LocalDate) {
        val old = prefs.all.keys.filter { k ->
            (k.startsWith(NIGHT_PREFIX) || k.startsWith(MORNING_PREFIX)) &&
                LocalDate.Formats.ISO.parseOrNull(k.substringAfter('|')).let { it == null || it < today }
        }
        if (old.isNotEmpty()) prefs.edit { old.forEach(::remove) }
    }

    /**
     * The prompt job: posts the day's watering prompt, with the day's reminders, once, then arms the next day's,
     * so a prompt left unanswered comes back each morning without waiting for a refresh. When posting fails
     * (notifications off) tomorrow's is armed all the same, once, so nothing loops and nothing waits for a refresh.
     * A job held up into the night does not post; it is armed again for the chosen time (D42).
     */
    suspend fun runPrompt(plantId: Long) {
        val status = graph.garden.status(plantId) ?: return
        val today = graph.garden.today()
        if (!status.today.isPrompt()) return
        // Armed before the trip was saved, or by a reschedule that could not move it: armed again past the trip.
        if (graph.garden.away()?.pauses(today) == true) {
            schedulePrompt(plantId, today, today)
            return
        }
        if (!promptPosted(plantId, today)) {
            if (lateAtNight()) {
                val now = Clock.System.now()
                armPrompt(plantId, nextAt(today, graph.settings.reminderTime.first(), TimeZone.currentSystemDefault(), now), now)
                return
            }
            // Held for a return (D164): told in the one "Back today?" instead of on its own, once that is out. When it
            // could not be posted, the plant's own prompt is tried as on any other day. The day after, a held plant
            // stays quiet even if none was ever posted, as when nothing was due on the return day.
            val back = graph.homecoming.returning()
            val held = back != null && back.waited.any { it.plant.id == plantId } &&
                (back.trip.back < today || runBack() || alertPosted(backKey(back.trip)))
            if (!held && !Notifier.postPrompt(context, plantId, status.plant.name, status.today, status.reminders, graph.settings.borisVoice.first(), Texts.soilQuestion(status), status.plant.drainageHoles)) {
                schedulePrompt(plantId, today.plus(DatePeriod(days = 1)), today)
                return
            }
            markPromptPosted(plantId, today)
            // "Back today?" does not carry the reminders: unmarked, a later prompt or reminder job still posts them.
            if (!held && status.reminders.isNotEmpty()) markAlertPosted(remindersKey(plantId, today))
        }
        schedulePrompt(plantId, today, today)
    }

    /**
     * The reminder job: posts the plant's feed or repot reminders once a day, then arms the next. The once-a-day
     * record is keyed by [scheduled], the day the job was armed for, not the day it happens to run: a job that runs
     * late, past midnight, still belongs to the day it was meant for. Held up into the night it does not post (D42),
     * nor on a day away (D95); it is armed again instead.
     */
    suspend fun runReminder(plantId: Long, scheduled: LocalDate?) {
        // Recomputed now: a feed or repot logged since scheduling clears the reminder.
        val status = graph.garden.status(plantId) ?: return
        val today = graph.garden.today()
        val key = remindersKey(plantId, scheduled ?: today)
        if (lateAtNight() || graph.garden.away()?.pauses(today) == true) {
            scheduleReminder(status, today, includeToday = true)
            return
        }
        // Reminders only, once a day. With a watering prompt due today, the prompt's own job carries them.
        if (!status.today.isPrompt() && status.reminders.isNotEmpty() && !alertPosted(key) &&
            Notifier.postPrompt(context, plantId, status.plant.name, Action.None, status.reminders, graph.settings.borisVoice.first())
        ) markAlertPosted(key)
        // Re-armed here, so the next reminder needs no refresh or network.
        scheduleReminder(status, today, includeToday = false)
    }

    /**
     * Arms [plantId]'s prompt for [date] at the reminder time. Once today's is shown, the next is tomorrow's. One
     * shown yesterday and still unanswered keeps its daily slot: if that has passed today (the job ran late, or a
     * reschedule replaced it), it is posted now. Any other prompt whose time has passed waits for tomorrow (D39).
     * The job is named by day so [runPrompt] can arm the next one while it runs.
     */
    suspend fun schedulePrompt(plantId: Long, date: LocalDate, today: LocalDate) {
        val now = Clock.System.now()
        val zone = TimeZone.currentSystemDefault()
        val time = graph.settings.reminderTime.first()
        val shown = prefs.getString(promptKey(plantId), null)
        val at = when {
            date > today -> nextAt(date, time, zone, now)
            shown == today.toString() -> today.plus(DatePeriod(days = 1)).atTime(time).toInstant(zone)
            shown == today.minus(DatePeriod(days = 1)).toString() -> maxOf(today.atTime(time).toInstant(zone), now)
            else -> nextAt(today, time, zone, now)
        }
        armPrompt(plantId, at, now)
    }

    /** A prompt that would fall on a day away waits for the morning of the return day. */
    private suspend fun armPrompt(plantId: Long, at: Instant, now: Instant) {
        val zone = TimeZone.currentSystemDefault()
        val away = graph.garden.away()
        val armed = at.toLocalDateTime(zone).date
        val shifted = if (away?.pauses(armed) == true) nextAt(away.back, graph.settings.reminderTime.first(), zone, now) else at
        val day = shifted.toLocalDateTime(zone).date
        enqueue("prompt-$plantId-$day", shifted - now, workDataOf(NotifyWorker.KIND to NotifyWorker.KIND_PROMPT, NotifyWorker.PLANT to plantId))
    }

    /**
     * Whether a prompt or reminder job running now was held up into the night (Doze, a phone switched off): the
     * local time is from [NIGHT_START] to [NIGHT_END] and more than [LATE] has passed since the chosen time last
     * came round. Such a job does not post at night (D42).
     */
    suspend fun lateAtNight(): Boolean {
        val zone = TimeZone.currentSystemDefault()
        val now = Clock.System.now()
        val local = now.toLocalDateTime(zone)
        if (local.time >= NIGHT_END && local.time < NIGHT_START) return false
        val time = graph.settings.reminderTime.first()
        val todays = local.date.atTime(time).toInstant(zone)
        val last = if (todays <= now) todays else local.date.minus(DatePeriod(days = 1)).atTime(time).toInstant(zone)
        return now - last > LATE
    }

    /**
     * Drops the shown-prompt record of every plant not in [keep]: deleted ones, or those an import replaced.
     * A reused id then starts clean instead of looking already prompted today.
     */
    fun forgetPrompts(keep: Set<Long> = emptySet()) {
        val stale = prefs.all.keys.filter { it.startsWith(PROMPT_PREFIX) && it.removePrefix(PROMPT_PREFIX).toLongOrNull() !in keep }
        if (stale.isNotEmpty()) prefs.edit { stale.forEach(::remove) }
    }

    /**
     * After an import, which keeps the file's plant ids: a plant with the same id, name and acquired date as one
     * of [before] is taken as the same plant and keeps its shown-prompt record, so today's prompt is not posted
     * again; any other id starts clean (D42). Then everything is rescheduled.
     */
    suspend fun imported(before: List<PlantEntity>) {
        val same = before.associate { it.id to (it.name to it.acquiredOn) }
        forgetPrompts(keep = graph.garden.plants.first().filter { same[it.id] == (it.name to it.acquiredOn) }.map { it.id }.toSet())
        reschedule()
    }

    /**
     * Reminders are scheduled ahead, like prompts, at the reminder time: today's while they are due and not yet
     * shown (tomorrow if the time has passed), else on the next day one is due. The job is named by day
     * so the worker can queue the next one while it runs.
     */
    suspend fun scheduleReminder(s: PlantStatus, today: LocalDate, includeToday: Boolean) {
        val shownToday = prefs.contains(remindersKey(s.plant.id, today))
        val due = if (includeToday && s.reminders.isNotEmpty() && !shownToday) today else s.nextReminder ?: return
        val time = graph.settings.reminderTime.first()
        val zone = TimeZone.currentSystemDefault()
        val first = nextAt(due, time, zone, Clock.System.now())
        // A reminder that would fall on a day away waits for the morning of the return day.
        val away = graph.garden.away()
        val at = if (away?.pauses(first.toLocalDateTime(zone).date) == true) nextAt(away.back, time, zone, Clock.System.now()) else first
        val armedFor = at.toLocalDateTime(TimeZone.currentSystemDefault()).date
        enqueue(
            "reminder-${s.plant.id}-$armedFor", at - Clock.System.now(),
            workDataOf(NotifyWorker.KIND to NotifyWorker.KIND_REMINDER, NotifyWorker.PLANT to s.plant.id, NotifyWorker.DAY to armedFor.toString()),
        )
    }

    /**
     * Posts the visible alert event that overlaps [scheduled], unless [eventPosted]. Checked again when it comes
     * due: Done or Dismiss since scheduling means nothing is posted. Remembered only once actually shown, so a
     * refused permission does not lose the alert. True if it was shown.
     */
    suspend fun postEvent(scheduled: AlertAck): Boolean {
        val today = graph.garden.today()
        val e = graph.garden.alertEvents().find { scheduled.overlaps(it) } ?: return false
        val boris = graph.settings.borisVoice.first()
        // Checked, posted and recorded as one step: two workers at once would otherwise both post it.
        synchronized(POSTED_LOCK) {
            if (eventPosted(e, today)) return false
            // A milder notification of the same event is replaced, not left beside the new one.
            val earlier = postedEvents(today).filter { it.overlaps(e) }
            for (a in earlier) Notifier.cancelAlert(context, a)
            if (!Notifier.postAlert(context, e, today, boris)) return false
            savePosted(postedEvents(today) + AlertAck.of(e))
            return true
        }
    }

    /**
     * Whether [e] was already posted, matched by overlap ([alreadyPosted]) so it is posted once over its whole
     * range. A posted event that a refresh extended keeps its record to the new end.
     */
    fun eventPosted(e: AlertEvent, today: LocalDate): Boolean = synchronized(POSTED_LOCK) {
        val posted = postedEvents(today)
        if (!alreadyPosted(posted, e)) return false
        val extended = posted.map { if (it.overlaps(e) && LocalDate.parse(it.end) < e.end) it.copy(end = e.end.toString()) else it }
        if (extended != posted) savePosted(extended)
        return true
    }

    /** Takes down the notifications posted for [e], after Done or Dismiss on Today. */
    fun cancelEvent(e: AlertEvent) {
        val posted = synchronized(POSTED_LOCK) { postedEvents(graph.garden.today()) }
        for (a in posted.filter { it.overlaps(e) }) Notifier.cancelAlert(context, a)
    }

    /**
     * The alert events posted, as acks, without those that have ended. Keys of per-plant alerts posted before
     * events existed become records here once, so the update does not notify about them again.
     */
    private fun postedEvents(today: LocalDate): List<AlertAck> {
        val legacy = prefs.all.keys.mapNotNull { k -> legacyPosted(k)?.let { k to it } }
        val all = decodeAckList(prefs.getString(POSTED_EVENTS, null)) + legacy.map { it.second }
        val kept = all.filter { LocalDate.parse(it.end) >= today }
        if (kept.size != all.size || legacy.isNotEmpty()) prefs.edit {
            for ((k, _) in legacy) remove(k)
            putString(POSTED_EVENTS, encodeAckList(kept))
        }
        return kept
    }

    private fun savePosted(posted: List<AlertAck>) = prefs.edit { putString(POSTED_EVENTS, encodeAckList(posted)) }

    /** Reminders alone are posted once per plant and day. */
    fun alertPosted(key: String): Boolean = prefs.contains(key)

    fun markAlertPosted(key: String) = prefs.edit { putBoolean(key, true) }

    /** A watering prompt is posted once a day; the stored value is the last day it was shown. */
    fun promptPosted(plantId: Long, today: LocalDate): Boolean = prefs.getString(promptKey(plantId), null) == today.toString()

    fun markPromptPosted(plantId: Long, today: LocalDate) = prefs.edit { putString(promptKey(plantId), today.toString()) }

    /**
     * [day] at the reminder [time], or the day after when that has passed: a time moved earlier than now waits
     * for its next occurrence instead of posting at once.
     */
    private fun nextAt(day: LocalDate, time: LocalTime, zone: TimeZone, now: Instant): Instant {
        val at = day.atTime(time).toInstant(zone)
        return if (at >= now) at else day.plus(DatePeriod(days = 1)).atTime(time).toInstant(zone)
    }

    private fun enqueue(name: String, delay: Duration, data: androidx.work.Data) {
        val request = OneTimeWorkRequestBuilder<NotifyWorker>()
            .setInitialDelay(delay.coerceAtLeast(1.minutes).toJavaDuration())
            .setInputData(data)
            .addTag(TAG)
            .build()
        work.enqueueUniqueWork(name, ExistingWorkPolicy.REPLACE, request)
    }

    companion object {
        private const val TAG = "notify"
        val STALE_AFTER = 3.days
        fun remindersKey(plantId: Long, date: LocalDate) = "reminders-$plantId-$date"
        private const val PROMPT_PREFIX = "prompt-"
        private fun promptKey(plantId: Long) = "$PROMPT_PREFIX$plantId"
        private const val POSTED_EVENTS = "events"
        private const val NIGHT_PREFIX = "cold-night|"
        private const val MORNING_PREFIX = "cold-morning|"
        fun nightKey(night: LocalDate) = "$NIGHT_PREFIX$night"
        fun morningKey(day: LocalDate) = "$MORNING_PREFIX$day"
        private const val BEFORE_PREFIX = "before|"
        fun beforeKey(plan: BeforeYouGo) = "$BEFORE_PREFIX${plan.trip.leave}|${plan.trip.back}"
        private const val BACK_PREFIX = "back|"
        fun backKey(trip: AwayPeriod) = "$BACK_PREFIX${Homecoming.key(trip)}"
        private const val TAKE_OUT_PREFIX = "takeout|"
        /** One take-out notification per stay, named by its BROUGHT_IN event. */
        fun takeOutKey(event: Long) = "$TAKE_OUT_PREFIX$event"
        val EVENING_FALLBACK = LocalTime(18, 0)
        val MORNING_FALLBACK = LocalTime(9, 0)
        val MORNING_AFTER_SUNRISE = 2.hours

        /** Guards every read-modify-write of [POSTED_EVENTS]; one per process, as the preferences file is. */
        private val POSTED_LOCK = Any()
        val NIGHT_START = LocalTime(22, 0)
        val NIGHT_END = LocalTime(7, 0)
        val LATE = 3.hours
    }
}
