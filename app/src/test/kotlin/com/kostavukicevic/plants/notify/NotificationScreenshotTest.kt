// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.notify

import android.Manifest
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.content.ComponentName
import android.graphics.Color
import android.view.View
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.test.core.app.ApplicationProvider
import com.dropbox.differ.SimpleImageComparator
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.captureRoboImage
import com.kostavukicevic.plants.data.AlertAck
import com.kostavukicevic.plants.data.AlertEvent
import com.kostavukicevic.plants.data.AlertKind
import com.kostavukicevic.plants.data.ColdStay
import com.kostavukicevic.plants.data.PlaceEntity
import com.kostavukicevic.plants.data.PlantEntity
import com.kostavukicevic.plants.engine.Action
import com.kostavukicevic.plants.engine.AlertType
import com.kostavukicevic.plants.engine.PromptReason
import kotlinx.datetime.LocalDate
import kotlin.time.Instant
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Notifications as the system lays them out, expanded, in each voice: the title is the same in both. A watering
 * prompt, and a cold spell's later evening and its morning above freezing.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w400dp-h800dp-xhdpi")
class NotificationScreenshotTest {

    private val app = ApplicationProvider.getApplicationContext<Application>()

    private val exact = RoborazziOptions(
        compareOptions = RoborazziOptions.CompareOptions(changeThreshold = 0f, imageComparator = SimpleImageComparator(maxDistance = 0f)),
    )

    @Before
    fun setUp() {
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        Notifier.createChannels(app)
        shadowOf(app.packageManager).addActivityIfNotPresent(ComponentName(app, ComponentActivity::class.java))
    }

    /**
     * The posted notification's expanded layout on a white panel in an activity, where Roborazzi can capture it.
     * The post time is hidden: it is shown relative to the test machine's clock, which would change the image.
     */
    private fun rendered(boris: Boolean): View {
        assertTrue(Notifier.postPrompt(app, 1, "Pothos", Action.WaterNow(700, PromptReason.DRY_BY_MODEL), emptyList(), boris))
        return shown(shadowOf(app.getSystemService(NotificationManager::class.java)).getNotification(Notifier.promptId(1)))
    }

    /** Boris's three cold nights, as the evening and morning notifications name them. */
    private val coldSpell = AlertEvent(
        AlertKind.COLD, LocalDate(2026, 12, 2), LocalDate(2026, 12, 4), AlertType.ROOT_FREEZE_CAUTION,
        listOf(PlantEntity(id = 1, name = "Boris", placeId = 1, canopyWidthCm = 20.0, potVolumeL = 0.5, acquiredOn = "2026-01-01")),
    )

    private fun renderedCold(post: () -> Boolean): View {
        assertTrue(post())
        return shown(shadowOf(app.getSystemService(NotificationManager::class.java)).getNotification(Notifier.ALERT_TAG, Notifier.alertId(AlertAck.of(coldSpell))))
    }

    private fun shown(n: Notification): View {
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        val panel = FrameLayout(activity)
        val shown = Notification.Builder.recoverBuilder(activity, n).setShowWhen(false).createBigContentView().apply(activity, panel)
        shown.setBackgroundColor(Color.WHITE)
        panel.addView(shown)
        activity.setContentView(panel)
        return shown
    }

    @Test
    fun wateringPromptPlain() = rendered(boris = false).captureRoboImage("src/test/snapshots/notification_water_plain.png", roborazziOptions = exact)

    @Test
    fun coldEveningPlain() = renderedCold { Notifier.postNight(app, AlertAck.of(coldSpell), coldSpell, -5.2, boris = false) }
        .captureRoboImage("src/test/snapshots/notification_cold_evening_plain.png", roborazziOptions = exact)

    @Test
    fun coldEveningBoris() = renderedCold { Notifier.postNight(app, AlertAck.of(coldSpell), coldSpell, -5.2, boris = true) }
        .captureRoboImage("src/test/snapshots/notification_cold_evening_boris.png", roborazziOptions = exact)

    @Test
    fun coldMorningPlain() = renderedCold { Notifier.postMorning(app, AlertAck.of(coldSpell), coldSpell, boris = false) }
        .captureRoboImage("src/test/snapshots/notification_cold_morning_plain.png", roborazziOptions = exact)

    @Test
    fun coldMorningBoris() = renderedCold { Notifier.postMorning(app, AlertAck.of(coldSpell), coldSpell, boris = true) }
        .captureRoboImage("src/test/snapshots/notification_cold_morning_boris.png", roborazziOptions = exact)

    @Test
    fun coldSmallPlain() = renderedCold { Notifier.postAlert(app, coldSpell, LocalDate(2026, 12, 1), boris = false) }
        .captureRoboImage("src/test/snapshots/notification_cold_small_plain.png", roborazziOptions = exact)

    @Test
    fun coldSmallBoris() = renderedCold { Notifier.postAlert(app, coldSpell, LocalDate(2026, 12, 1), boris = true) }
        .captureRoboImage("src/test/snapshots/notification_cold_small_boris.png", roborazziOptions = exact)

    @Test
    fun wateringPromptBoris() = rendered(boris = true).captureRoboImage("src/test/snapshots/notification_water_boris.png", roborazziOptions = exact)

    /** Once Boris's cold nights are over: back out to the balcony, with "Taken out" (D110). */
    @Test
    fun takeOut() {
        val balcony = PlaceEntity(id = 1, name = "Balcony", outdoor = true, latitude = 44.8, longitude = 20.5)
        val hall = PlaceEntity(id = 2, name = "Hall", outdoor = false, latitude = 44.8, longitude = 20.5)
        assertTrue(Notifier.postTakeOut(app, ColdStay(coldSpell.plants.single(), balcony, hall, 1, Instant.parse("2026-12-05T08:00:00Z"))))
        shown(shadowOf(app.getSystemService(NotificationManager::class.java)).getNotification(Notifier.TAKE_OUT_TAG, 1))
            .captureRoboImage("src/test/snapshots/notification_take_out.png", roborazziOptions = exact)
    }
}
