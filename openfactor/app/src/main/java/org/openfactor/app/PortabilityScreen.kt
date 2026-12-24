package org.openfactor.app

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

@Composable
internal fun DataPortabilityRows(onOpen: (SettingsPage) -> Unit) {
    SettingsRow(Icons.Rounded.IosShare, "Back up and export", "") { onOpen(SettingsPage.BACKUP) }
    SettingsRow(Icons.Rounded.Visibility, "Data visibility", "Hide fields you don’t use. Nothing is deleted") { onOpen(SettingsPage.VISIBILITY) }
}

@Composable
internal fun OfflineHelpRows(onOpen: (SettingsPage) -> Unit) {
    SettingsRow(Icons.Rounded.MenuBook, "Help & support", "Offline answers, backup safety and troubleshooting") { onOpen(SettingsPage.HELP) }
}

@Composable
internal fun PortabilityScreen(
    route: SettingsPage,
    p: Preferences,
    vm: WorkoutViewModel,
    snackbar: SnackbarHostState,
    /** The room the tab bar takes, where there is one. */
    under: Dp,
    onOpen: (SettingsPage) -> Unit,
    onClose: () -> Unit,
) {
    BackHandler(onBack = onClose)
    Column(Modifier.fillMaxSize()) {
        PageHeading(when {
            route == SettingsPage.BACKUP -> "Back up"
            route == SettingsPage.EXPORT -> "Choose what to include"
            route == SettingsPage.VISIBILITY -> "Metric visibility"
            else -> "Help & support"
        }, onClose)
        when (route) {
            SettingsPage.BACKUP -> BackupScreen(vm, snackbar, under) { onOpen(SettingsPage.EXPORT) }
            SettingsPage.EXPORT -> ChooseExportScreen(vm, snackbar, under)
            SettingsPage.VISIBILITY -> VisibilityScreen(p, vm)
            else -> OfflineHelpScreen()
        }
    }
}

@Composable
private fun VisibilityScreen(p: Preferences, vm: WorkoutViewModel) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(18.dp).padding(bottom = 112.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text("Choose which fields appear when logging new body records. Saved readings stay in history, charts and backups.", color = OF.muted)
        val groups = linkedMapOf("Progress photos" to listOf("frontPhoto" to "Front photo", "sidePhoto" to "Side photo", "backPhoto" to "Back photo")) +
            BodyMeasurement.entries.groupBy { it.group }.mapValues { (_, fields) -> fields.map { it.key to it.label } }
        groups.forEach { (group, fields) ->
            Text(group, style = MaterialTheme.typography.titleMedium)
            fields.forEach { (key, label) ->
                val visible = p.dataVisibility.isVisible(key)
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 56.dp).toggleable(visible, role = Role.Switch, onValueChange = { checked ->
                        runPersistenceAction { vm.commands.settings { it.copy(dataVisibility = it.dataVisibility.withVisible(key, checked)) } }
                    }), verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(label, Modifier.weight(1f))
                    Switch(visible, null)
                }
                HorizontalDivider()
            }
        }
    }
}
