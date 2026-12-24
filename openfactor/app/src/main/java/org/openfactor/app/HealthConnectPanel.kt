package org.openfactor.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.HealthAndSafety
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import java.time.LocalDate
import java.util.Date

@Composable
fun HealthConnectSettingsRow(onClick: () -> Unit) {
    SettingsRow(Icons.Rounded.HealthAndSafety, "Health Connect", "", onClick = onClick)
}

/** One action handles connection, Android consent and the first real provider sync. */
@Composable
fun HealthConnectPanel(data: AppData, onClose: () -> Unit, onSync: (HealthConnectSyncData) -> Unit) {
    val context = LocalContext.current
    val reading = rememberHealthReading(onSync)
    val availability = reading.availability
    val state = data.healthConnect
    val connected = reading.canRead
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.safeDrawingPadding()) {
                PageHeading("Health Connect", back = onClose, actions = {
                    if (availability == HealthConnectAvailability.AVAILABLE && !reading.pending)
                        IconButton(reading::openAccess) { Icon(Icons.Rounded.Tune, "Manage Health Connect access") }
                })
                Column(Modifier.verticalScroll(rememberScrollState()).padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(24.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        Icon(Icons.Rounded.HealthAndSafety, null, Modifier.size(36.dp))
                        Text(when {
                            reading.checking -> "Checking access"
                            availability == HealthConnectAvailability.UNAVAILABLE -> "Unavailable on this device"
                            availability == HealthConnectAvailability.UPDATE_REQUIRED -> "Set up Health Connect"
                            connected -> "Connected"
                            else -> "Weight and steps not connected"
                        }, style = MaterialTheme.typography.titleLarge)
                    }
                    PrimaryAction(
                        when {
                            reading.busy -> "Syncing"
                            reading.waiting -> "Waiting for access"
                            availability == HealthConnectAvailability.UPDATE_REQUIRED -> "Set up Health Connect"
                            connected -> "Sync now"
                            else -> "Connect Health Connect"
                        },
                        reading::connect,
                        enabled = !reading.pending && availability != HealthConnectAvailability.UNAVAILABLE,
                    )
                    if (reading.pending) LinearProgressIndicator(Modifier.fillMaxWidth())
                    state.lastSyncedAtMillis?.let { syncedAt ->
                        Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
                            HealthSyncValue("Last synced", android.text.format.DateFormat.getMediumDateFormat(context)
                                .format(Date(syncedAt)) + " · " + android.text.format.DateFormat.getTimeFormat(context)
                                .format(Date(syncedAt)))
                            HealthSyncValue("Weight readings", if (state.weightAccess) state.weightReadings.toString() else "No access")
                            val stepsToday = state.dailySteps.firstOrNull { it.date == LocalDate.now() }?.count
                            HealthSyncValue("Steps today", when {
                                !state.stepsAccess -> "No access"
                                stepsToday == null -> "No reading"
                                else -> java.text.NumberFormat.getIntegerInstance().format(stepsToday)
                            })
                        }
                    }
                    reading.message(state)?.let { Text(it, Modifier.semantics { liveRegion = LiveRegionMode.Polite }) }
                    if (availability == HealthConnectAvailability.UNAVAILABLE) {
                        Text("Health Connect needs Android 9 or newer and a supported profile. Your local workouts and body records remain available.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    } else {
                        Text("Reads weight, scale body fat and daily steps for the last 30 days. Manual weight entries keep priority. Readings stay on this device and appear in your charts.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (!reading.pending && connected && !reading.grants.orEmpty().containsAll(healthConnectReadPermissions))
                            Text("Some access is off. Use the access control above to change what Health Connect shares.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (availability == HealthConnectAvailability.AVAILABLE) SharingSection(data, if (reading.pending) null else reading::openAccess)
                }
            }
        }
    }
}

private fun HealthReading.message(state: HealthConnectSyncState): String? = when (problem) {
    null -> when {
        !synced -> null
        state.weightReadings == 0 && state.dailySteps.isEmpty() -> "Connected. No shared readings in the last 30 days."
        else -> "Synced from Health Connect."
    }
    ReadingProblem.NOT_ALLOWED -> "Access wasn’t allowed. You can connect again whenever you’re ready."
    ReadingProblem.ACCESS_CHANGED -> "Access changed. Review Health Connect access, then connect again."
    ReadingProblem.UNAVAILABLE -> "Health Connect is unavailable on this device."
    ReadingProblem.FAILED -> "Health Connect couldn’t read your records. Try syncing again."
    ReadingProblem.NOT_SAVED -> "Readings couldn’t be saved. Sync again to retry."
    ReadingProblem.NO_ACCESS_SCREEN -> "The Health Connect permission screen couldn’t open. Update Health Connect and try again."
    ReadingProblem.NO_SETTINGS -> "Health Connect settings couldn’t open. Open Android Settings and search for Health Connect."
    ReadingProblem.NO_STORE -> "Install or update Health Connect from Google Play, then return here."
}

@Composable
private fun HealthSyncValue(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(label, Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.titleMedium)
    }
}

/** Android opens this rationale directly from its Health Connect permission screen. */
class HealthConnectRationaleActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            OpenFactorTheme {
                Surface(Modifier.fillMaxSize()) {
                    Column(Modifier.safeDrawingPadding()) {
                        PageHeading("Health Connect privacy", back = { finish() })
                        Column(Modifier.verticalScroll(rememberScrollState()).padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(16.dp)) {
                            Text("Open Factor reads weight, scale body fat and steps after you connect through Android’s permission screen. Overlapping step reports from different apps are checked to avoid double counting.")
                            Text("Dated readings are stored locally, included in backups and shown in your charts. Manual weight dates take priority. No account is required.")
                            Text("Sharing is a separate choice for workouts and for food, and both start off. Workouts share the name, start time and length of each one you finish. Food shares each food you log: its name, the meal, calories, protein, carbs, fat and the other nutrients it knows. Anything unknown is left out.")
                            Text("Changing or deleting a workout or food here changes or deletes its record there. You can stop and remove everything Open Factor shared at any time.")
                            Text("Health records are not sent to the exercise video service. Internet access is used to download exercise demonstrations.")
                            Text("You can deny or revoke access in Health Connect. Revoking access does not erase readings already imported into Open Factor. Open Factor never changes or deletes records written by other apps.")
                        }
                    }
                }
            }
        }
    }
}
