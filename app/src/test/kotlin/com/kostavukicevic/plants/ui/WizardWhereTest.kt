// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.ui

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import com.kostavukicevic.plants.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

/** The wizard's place step: new places and their location. */
@RunWith(RobolectricTestRunner::class)
class WizardWhereTest : WizardTestSupport() {

    /** Steps 1 and 2 up to a new outdoor place, where "Use my location" shows. */
    private fun toNewOutdoorPlace() {
        start()
        field(R.string.wizard_name).performTextInput("Zzplant")
        press(R.string.wizard_next_where)
        tap(R.string.place_outdoor)
    }

    private fun latLonFields(): Pair<String, String> {
        tap(R.string.wizard_advanced)
        return typed(R.string.field_latitude) to typed(R.string.field_longitude)
    }

    private fun typed(label: Int) = field(label).fetchSemanticsNode().config[SemanticsProperties.EditableText].text

    @Test
    fun theManifestAsksForApproximateLocationOnly() {
        val app = compose.activity.application
        val asked = app.packageManager.getPackageInfo(app.packageName, PackageManager.GET_PERMISSIONS).requestedPermissions!!.toList()
        assertTrue(Manifest.permission.ACCESS_COARSE_LOCATION in asked)
        assertFalse(Manifest.permission.ACCESS_FINE_LOCATION in asked)
        assertFalse(Manifest.permission.ACCESS_BACKGROUND_LOCATION in asked)
    }

    @Test
    fun aLocationFixIsRoundedBeforeItIsKept() {
        val st = WizardState("")
        st.useLocation(44.81234, 20.46789, listOf(City("Belgrade", "Serbia", 44.82, 20.47)), compose.activity.getString(R.string.wizard_city_far))
        assertEquals("44.81", st.lat)
        assertEquals("20.47", st.lon)
        assertEquals(44.81, st.latitude()!!, 0.0)
        assertEquals(20.47, st.longitude()!!, 0.0)
        assertEquals("Belgrade, Serbia", st.cityPicked)
        assertEquals("Belgrade", st.placeName)
    }

    @Test
    fun aFarCityGivesTheDistanceAndNoPlaceName() {
        val st = WizardState("")
        st.useLocation(30.0, -40.0, listOf(City("Horta", "Portugal", 38.53, -28.64)), compose.activity.getString(R.string.wizard_city_far))
        assertEquals("Horta, Portugal (1408 km)", st.cityPicked)
        assertEquals("", st.placeName)
        assertEquals("30", st.lat)
    }

    @Test
    fun useMyLocationWithPermissionFillsRoundedCoordinatesAndTheCity() {
        val app = compose.activity.application
        shadowOf(app).grantPermissions(Manifest.permission.ACCESS_COARSE_LOCATION)
        val lm = app.getSystemService(LocationManager::class.java)
        val providers = listOf(LocationManager.FUSED_PROVIDER, LocationManager.NETWORK_PROVIDER, LocationManager.GPS_PROVIDER)
        providers.forEach { shadowOf(lm).setProviderEnabled(it, true) }
        toNewOutdoorPlace()
        field(R.string.wizard_place_name).performTextInput("Balcony")
        providers.forEach { p -> shadowOf(lm).setLastKnownLocation(p, Location(p).apply { latitude = 44.81234; longitude = 20.46789 }) }
        tap(R.string.wizard_use_location)

        val near = s(R.string.wizard_city_picked, "Belgrade, Serbia")
        compose.waitUntil(5_000) { compose.onAllNodesWithText(near).fetchSemanticsNodes().isNotEmpty() }
        // The name the person typed stays.
        assertEquals("Balcony", typed(R.string.wizard_place_name))
        assertEquals("44.81" to "20.47", latLonFields())
        compose.onNodeWithText(s(R.string.wizard_location_denied)).assertDoesNotExist()
    }

    @Test
    fun useMyLocationDeniedLeavesTheFieldsAndSaysSo() {
        toNewOutdoorPlace()
        tap(R.string.wizard_use_location)
        val request = shadowOf(compose.activity).lastRequestedPermission!!
        assertEquals(listOf(Manifest.permission.ACCESS_COARSE_LOCATION), request.requestedPermissions.toList())
        compose.runOnUiThread {
            compose.activity.activityResultRegistry.dispatchResult(
                request.requestCode, Activity.RESULT_OK,
                Intent()
                    .putExtra(ActivityResultContracts.RequestMultiplePermissions.EXTRA_PERMISSIONS, request.requestedPermissions)
                    .putExtra(ActivityResultContracts.RequestMultiplePermissions.EXTRA_PERMISSION_GRANT_RESULTS, intArrayOf(PackageManager.PERMISSION_DENIED)),
            )
        }
        compose.onNodeWithText(s(R.string.wizard_location_denied)).performScrollTo().assertExists()
        compose.onNodeWithText(s(R.string.wizard_city_picked, "Belgrade, Serbia")).assertDoesNotExist()
        assertEquals("", typed(R.string.wizard_place_name))
        assertEquals("" to "", latLonFields())
    }

    private fun assertLocationUnavailableAndFieldsUnchanged() {
        compose.onNodeWithText(s(R.string.wizard_location_unavailable)).performScrollTo().assertExists()
        compose.onNodeWithText(s(R.string.wizard_city_picked, "Belgrade, Serbia")).assertDoesNotExist()
        assertEquals("", typed(R.string.wizard_place_name))
        assertEquals("" to "", latLonFields())
    }

    @Test
    fun useMyLocationWithLocationOffSaysSoAndLeavesTheFields() {
        val app = compose.activity.application
        shadowOf(app).grantPermissions(Manifest.permission.ACCESS_COARSE_LOCATION)
        val lm = app.getSystemService(LocationManager::class.java)
        shadowOf(lm).setLocationEnabled(false)
        toNewOutdoorPlace()
        tap(R.string.wizard_use_location)
        compose.waitUntil(5_000) { compose.onAllNodesWithText(s(R.string.wizard_location_unavailable)).fetchSemanticsNodes().isNotEmpty() }
        assertLocationUnavailableAndFieldsUnchanged()
    }

    @Test
    fun useMyLocationWithAProviderOnButNoFixSaysSoAfterTheTimeoutAndLeavesTheFields() {
        val app = compose.activity.application
        shadowOf(app).grantPermissions(Manifest.permission.ACCESS_COARSE_LOCATION)
        val lm = app.getSystemService(LocationManager::class.java)
        listOf(LocationManager.FUSED_PROVIDER, LocationManager.NETWORK_PROVIDER).forEach { shadowOf(lm).setProviderEnabled(it, true) }
        toNewOutdoorPlace()
        tap(R.string.wizard_use_location)
        compose.onNodeWithText(s(R.string.wizard_location_unavailable)).assertDoesNotExist()
        // The 10 s timeout runs on the test clock, so nothing sleeps.
        compose.mainClock.advanceTimeBy(10_500)
        compose.waitUntil(5_000) { compose.onAllNodesWithText(s(R.string.wizard_location_unavailable)).fetchSemanticsNodes().isNotEmpty() }
        assertLocationUnavailableAndFieldsUnchanged()
    }

    @Test
    fun useMyLocationDoesNotAskGpsWhichApproximatePermissionCannotUse() {
        val app = compose.activity.application
        shadowOf(app).grantPermissions(Manifest.permission.ACCESS_COARSE_LOCATION)
        val lm = app.getSystemService(LocationManager::class.java)
        listOf(LocationManager.FUSED_PROVIDER, LocationManager.NETWORK_PROVIDER).forEach { shadowOf(lm).setProviderEnabled(it, false) }
        shadowOf(lm).setProviderEnabled(LocationManager.GPS_PROVIDER, true)
        toNewOutdoorPlace()
        tap(R.string.wizard_use_location)
        val unavailable = s(R.string.wizard_location_unavailable)
        compose.waitUntil(5_000) {
            // A GPS fix is on offer the whole time; taking it would fill the fields.
            shadowOf(lm).simulateLocation(Location(LocationManager.GPS_PROVIDER).apply { latitude = 44.81234; longitude = 20.46789 })
            compose.onAllNodesWithText(unavailable).fetchSemanticsNodes().isNotEmpty()
        }
        assertLocationUnavailableAndFieldsUnchanged()
    }
}
