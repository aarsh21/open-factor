package org.openfactor.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.CallSplit
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

@Composable
internal fun ColumnScope.Connected(state: SyncUiState, sync: SyncActions, clock24Hour: Boolean) {
    var panel by rememberSaveable(state.sessionId) { mutableStateOf<SyncPanel>(SyncPanel.None) }
    val now = rememberNow()

    Panel {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            StatusHeader(
                state.health, state.headline(),
                listOf(state.username, syncServerName(state.server)).filter(String::isNotBlank).joinToString(" · "),
            )
            HorizontalDivider(thickness = 0.5.dp, color = OF.line)
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Metric("Pending", state.pending.toString(), Modifier.weight(1f))
                Metric("Last sync", state.lastSync?.let { relativeTime(it, now, clock24Hour) } ?: "Never", Modifier.weight(1.4f))
            }
        }
    }
    ErrorNotice(state.error)
    BusyAction("Sync now", "Syncing…", state.busy, true, sync::syncNow, icon = Icons.Rounded.Sync)

    if (state.conflicts.isNotEmpty()) {
        SectionLabel("Needs review")
        Panel {
            state.conflicts.forEachIndexed { index, conflict ->
                val workout = conflict.local ?: conflict.remote
                ListRow(
                    Icons.AutoMirrored.Rounded.CallSplit,
                    workout?.name?.ifBlank { null } ?: "Workout",
                    when {
                        conflict.local == null -> "Deleted on this device, changed on the server"
                        conflict.remote == null -> "Changed on this device, deleted on the server"
                        else -> "Changed on this device and on the server"
                    },
                    last = index == state.conflicts.lastIndex,
                    onClick = { panel = SyncPanel.Compare(conflict.id) },
                ) { Icon(Icons.Rounded.ChevronRight, null, tint = OF.muted) }
            }
        }
    }

    SectionLabel("Devices", "Refresh", enabled = !state.busy, onAction = sync::refreshDevices)
    Panel {
        if (state.devices.isEmpty())
            Text(
                if (state.busy) "Loading devices…" else "No devices listed. Refresh when the server is reachable.",
                Modifier.padding(16.dp), color = OF.muted, style = MaterialTheme.typography.bodyMedium,
            )
        // This device first; the rest in sign-in order, so the list does not shuffle between refreshes.
        val devices = remember(state.devices, state.sessionId) {
            state.devices.sortedWith(compareByDescending<SyncDevice> { it.id == state.sessionId }.thenBy { it.createdAt })
        }
        devices.forEachIndexed { index, device ->
            val current = device.id == state.sessionId
            ListRow(
                Icons.Rounded.Smartphone,
                device.device.ifBlank { "Unnamed device" },
                "Signed in ${dateOf(device.createdAt)}",
                last = index == devices.lastIndex,
            ) {
                if (current) Tag("This device")
                else TextButton({ panel = SyncPanel.Revoke(device.id) }, enabled = !state.busy) {
                    Text("Revoke", color = if (state.busy) Color.Unspecified else MaterialTheme.colorScheme.error)
                }
            }
        }
    }

    SectionLabel("Connection")
    Panel {
        ListRow(
            Icons.Rounded.LinkOff, "Disconnect", "Workouts stay on this device",
            last = true, tint = MaterialTheme.colorScheme.error, onClick = { panel = SyncPanel.Disconnect },
        ) {}
    }
    Text(
        "Sync is not a backup. Keep exporting backups from Settings.",
        Modifier.padding(horizontal = 4.dp), color = OF.muted, style = MaterialTheme.typography.bodySmall,
    )

    state.conflicts.firstOrNull { it.id == (panel as? SyncPanel.Compare)?.id }?.let { conflict ->
        ConflictSheet(conflict, clock24Hour, state.busy, onDismiss = { panel = SyncPanel.None }) { keepLocal ->
            panel = SyncPanel.None
            sync.resolve(conflict.id, keepLocal)
        }
    }
    state.devices.firstOrNull { it.id == (panel as? SyncPanel.Revoke)?.id }?.let { device ->
        ConfirmDialog(
            "Revoke ${device.device.ifBlank { "this device" }}?",
            "It is signed out of the server and stops syncing. Workouts already on that device stay there.",
            "Revoke",
            onDismiss = { panel = SyncPanel.None },
            onConfirm = { panel = SyncPanel.None; sync.revoke(device.id) },
        )
    }
    if (panel == SyncPanel.Disconnect) ConfirmDialog(
        "Disconnect from ${syncServerName(state.server)}?",
        buildString {
            append("Every workout stays on this device and new ones stay local. Data already on the server remains there.")
            if (state.pending > 0) append(
                if (state.pending == 1) "\n\n1 change has not been uploaded and will not reach the server."
                else "\n\n${state.pending} changes have not been uploaded and will not reach the server."
            )
            if (state.conflicts.isNotEmpty()) append("\n\nWorkouts waiting for review keep this device’s version.")
        },
        "Disconnect",
        onDismiss = { panel = SyncPanel.None },
        onConfirm = { panel = SyncPanel.None; sync.disconnect() },
    )
}

private sealed interface SyncPanel : java.io.Serializable {
    data object None : SyncPanel
    data object Disconnect : SyncPanel
    data class Compare(val id: String) : SyncPanel
    data class Revoke(val id: String) : SyncPanel
}
