// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.text.format.DateFormat
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import com.kostavukicevic.plants.R
import com.kostavukicevic.plants.data.ThemeChoice
import com.kostavukicevic.plants.ui.theme.StateBlock
import com.kostavukicevic.plants.ui.theme.Type
import com.kostavukicevic.plants.weather.MetNorway
import com.kostavukicevic.plants.weather.OpenMeteo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.datetime.LocalTime

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(onBack: () -> Unit, onRemindersHelp: () -> Unit) {
    val g = rememberGraph()
    val c = LocalContext.current
    val res = LocalResources.current
    val developer by g.settings.developerMode.collectAsState(false)
    val weighing by g.settings.weighing.collectAsState(false)
    val theme by g.settings.theme.collectAsState(ThemeChoice.SYSTEM)
    val boris by g.settings.borisVoice.collectAsState(true)
    val time by g.settings.reminderTime.collectAsState(null)
    var message by remember { mutableStateOf<String?>(null) }
    var fontLicence by remember { mutableStateOf(false) }
    var confirmImport by remember { mutableStateOf(false) }
    var pickTime by remember { mutableStateOf(false) }

    val exportZip = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { target ->
        target ?: return@rememberLauncherForActivityResult
        // Exports, the import and every setting run in the app's scope, so leaving Settings does not cut them short.
        g.scope.launch {
            message = try {
                val out = withContext(Dispatchers.IO) { c.contentResolver.openOutputStream(target) } ?: throw java.io.IOException("unwritable file")
                g.garden.exportZip(g.versionName, out) // closes out, also when it fails
                res.getString(R.string.export_done)
            } catch (e: java.io.IOException) {
                // A half-written zip would look like a good export; remove it where the provider allows.
                withContext(Dispatchers.IO) {
                    try {
                        DocumentsContract.deleteDocument(c.contentResolver, target)
                    } catch (_: java.io.FileNotFoundException) {
                        // Best effort: the message below still says the export failed.
                    } catch (_: RuntimeException) {
                        // Providers without delete throw UnsupportedOperationException, others SecurityException; same as above.
                    }
                }
                e.message
            }
        }
    }
    val exportCsv = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { target ->
        target ?: return@rememberLauncherForActivityResult
        g.scope.launch {
            message = try {
                val text = g.garden.calibrationCsv()
                withContext(Dispatchers.IO) { c.contentResolver.openOutputStream(target)?.use { it.write(text.toByteArray()) } }
                res.getString(R.string.export_done)
            } catch (e: java.io.IOException) {
                e.message
            }
        }
    }
    val importJson = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { source ->
        source ?: return@rememberLauncherForActivityResult
        g.scope.launch {
            message = try {
                val input = withContext(Dispatchers.IO) { c.contentResolver.openInputStream(source) } ?: throw java.io.IOException("unreadable file")
                val before = g.garden.plants.first()
                val missing = input.use { g.garden.import(it) }
                g.scheduler.imported(before); g.changed()
                if (missing == 0) res.getString(R.string.import_done) else res.getQuantityString(R.plurals.import_done_missing_photos, missing, missing)
            } catch (e: java.io.IOException) {
                res.getString(R.string.import_failed, e.message)
            } catch (e: IllegalArgumentException) {
                res.getString(R.string.import_failed, e.message)
            }
        }
    }

    Page(stringResource(R.string.settings), onBack = onBack) {
        SectionTitle(stringResource(R.string.settings_reminders))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.settings_reminder_time), Modifier.weight(1f))
            val shown = time?.let { "${it.hour.toString().padStart(2, '0')}:${it.minute.toString().padStart(2, '0')}" } ?: ""
            val change = stringResource(R.string.settings_reminder_time_change, shown)
            TextAction(shown, { pickTime = true }, Modifier.semantics { contentDescription = change }, flush = Flush.End, enabled = time != null)
        }
        Text(stringResource(R.string.settings_reminder_time_hint), style = MaterialTheme.typography.bodySmall)
        TextAction(stringResource(R.string.notifications_help), onRemindersHelp)

        HorizontalDivider()
        Choice(
            stringResource(R.string.settings_theme),
            listOf(
                ThemeChoice.SYSTEM to stringResource(R.string.settings_theme_system),
                ThemeChoice.LIGHT to stringResource(R.string.settings_theme_light),
                ThemeChoice.DARK to stringResource(R.string.settings_theme_dark),
            ),
            theme,
        ) { t -> g.scope.launch { g.settings.setTheme(t) } }
        Choice(
            stringResource(R.string.settings_voice),
            listOf(true to stringResource(R.string.settings_voice_mascot), false to stringResource(R.string.settings_voice_plain)),
            boris,
        ) { on -> g.scope.launch { g.settings.setBorisVoice(on) } }
        Text(stringResource(R.string.settings_units))

        HorizontalDivider()
        SectionTitle(stringResource(R.string.settings_data))
        TextAction(stringResource(R.string.export_json), { exportZip.launch("overgrown-export.zip") })
        TextAction(stringResource(R.string.import_json), { confirmImport = true })
        message?.let { Text(it) }

        HorizontalDivider()
        SwitchRow(stringResource(R.string.developer_mode), developer) { on -> g.scope.launch { g.settings.setDeveloperMode(on) } }
        if (developer) {
            // Weighing calibrates the model offline and is never an input to it, so it is a developer tool.
            SwitchRow(stringResource(R.string.settings_weighing), weighing) { on -> g.scope.launch { g.settings.setWeighing(on) } }
            Text(stringResource(R.string.settings_weighing_hint), style = MaterialTheme.typography.bodySmall)
            TextAction(stringResource(R.string.export_calibration), { exportCsv.launch("overgrown-calibration.csv") })
        }

        HorizontalDivider()
        SectionTitle(stringResource(R.string.about_title))
        Text(stringResource(R.string.about_version, g.versionName))
        Text(stringResource(R.string.about_dedication))
        Text(stringResource(R.string.about_built))
        Text(stringResource(R.string.about_licence))
        Text(stringResource(R.string.about_weather, OpenMeteo.CREDIT, OpenMeteo.LICENCE))
        TextAction(OpenMeteo.CREDIT_URL, { openLink(c, OpenMeteo.CREDIT_URL) })
        Text(stringResource(R.string.about_weather, MetNorway.CREDIT, MetNorway.LICENCE))
        TextAction(MetNorway.LICENCE_URL, { openLink(c, MetNorway.LICENCE_URL) })
        Text(stringResource(R.string.about_data))
        Text(stringResource(R.string.about_privacy))
        TextAction(stringResource(R.string.about_privacy_link), { openLink(c, PRIVACY_URL) })
        Text(stringResource(R.string.about_care_notice), style = MaterialTheme.typography.bodySmall)
        Text(stringResource(R.string.about_care_no_guarantee), style = MaterialTheme.typography.bodySmall)
        // The hair space lets a long address break after the @ and not inside a word. Not a zero-width space: the line
        // after one is laid out taller than its neighbours.
        Text(stringResource(R.string.about_contact, FEEDBACK_ADDRESS.replace("@", "@\u200A")))
        TextAction(stringResource(R.string.feedback_email), { emailFeedback(c, g.versionName) })
        TextAction(stringResource(R.string.feedback_github), { openFeedbackIssue(c, g.versionName) })
        TextAction(stringResource(R.string.about_source), { openLink(c, SOURCE_URL) })
        Text(stringResource(R.string.about_font))
        TextAction(stringResource(R.string.about_font_licence), { fontLicence = true })
    }

    if (confirmImport) {
        // Brick, as every destructive confirmation; Cancel, back and a tap outside all leave the plants as they are.
        val block = StateBlock.Brick
        AlertDialog(
            onDismissRequest = { confirmImport = false },
            containerColor = block.fill,
            titleContentColor = block.text,
            textContentColor = block.text,
            title = { Text(stringResource(R.string.import_confirm_title), Modifier.semantics { heading() }, style = Type.cardTitle) },
            text = { Text(stringResource(R.string.import_confirm_text), style = Type.body) },
            confirmButton = {
                TextButton(onClick = {
                    confirmImport = false
                    // A zip export, or a plain JSON one from an older build. Some file managers label zips with other types.
                    importJson.launch(arrayOf("application/zip", "application/x-zip-compressed", "application/json", "text/plain", "application/octet-stream"))
                }) { Text(stringResource(R.string.import_confirm), style = Type.label, color = block.text) }
            },
            dismissButton = { OnBlockButton(stringResource(R.string.cancel), onClick = { confirmImport = false }) },
        )
    }

    if (pickTime) time?.let { t ->
        val state = rememberTimePickerState(t.hour, t.minute, is24Hour = DateFormat.is24HourFormat(c))
        AlertDialog(
            onDismissRequest = { pickTime = false },
            confirmButton = {
                TextButton(onClick = {
                    pickTime = false
                    g.scope.launch {
                        g.settings.setReminderTime(LocalTime(state.hour, state.minute))
                        g.scheduler.reschedule()
                    }
                }) { Text(stringResource(R.string.settings_time_set)) }
            },
            dismissButton = { TextButton(onClick = { pickTime = false }) { Text(stringResource(R.string.cancel)) } },
            text = { TimePicker(state) },
        )
    }

    if (fontLicence) {
        val text = remember { res.openRawResource(R.raw.ofl_bricolage_grotesque).bufferedReader().use { it.readText() } }
        AlertDialog(
            onDismissRequest = { fontLicence = false },
            confirmButton = { TextButton(onClick = { fontLicence = false }) { Text(stringResource(R.string.close)) } },
            text = { Text(text, Modifier.verticalScroll(rememberScrollState()), style = MaterialTheme.typography.bodySmall) },
        )
    }
}

private const val SOURCE_URL = "https://github.com/stcksmsh/overgrown"
private const val PRIVACY_URL = "https://github.com/stcksmsh/overgrown/blob/main/docs/PRIVACY.md"
private const val FEEDBACK_ADDRESS = "support.overgrown@kostavukicevic.com"

/** The lines a feedback message starts with: room to write, then the two versions. The person can delete them. */
private fun feedbackBody(c: Context, version: String) = c.getString(R.string.feedback_body, version, Build.VERSION.RELEASE)

/** Opens a draft in the person's mail app; `mailto:` with SENDTO is answered by mail apps only. The app sends nothing. */
private fun emailFeedback(c: Context, version: String) {
    val subject = Uri.encode(c.getString(R.string.feedback_subject))
    // RFC 6068: a line break in a mailto body is CR LF.
    val body = Uri.encode(feedbackBody(c, version).replace("\n", "\r\n"))
    openLink(c, "mailto:$FEEDBACK_ADDRESS?subject=$subject&body=$body", Intent.ACTION_SENDTO)
}

private fun openFeedbackIssue(c: Context, version: String) {
    val title = Uri.encode(c.getString(R.string.feedback_subject))
    openLink(c, "$SOURCE_URL/issues/new?title=$title&body=${Uri.encode(feedbackBody(c, version))}")
}

/** A section of Settings, a heading TalkBack can jump to. */
@Composable
private fun SectionTitle(text: String) = Text(text, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
