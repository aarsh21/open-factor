package org.openfactor.app

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.BackHandler
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun SettingsScreen(
    p: Preferences,
    vm: WorkoutViewModel,
    snackbar: SnackbarHostState,
    onExercises: () -> Unit,
    onHistory: () -> Unit,
    onGyms: () -> Unit,
    onBodyData: () -> Unit,
    onProfile: (() -> Unit)? = null,
    integrationSettings: @Composable ColumnScope.() -> Unit = {},
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val data by vm.data.collectAsState()
    var dialog by rememberSaveable { mutableStateOf("") }
    var portabilityPage by rememberSaveable { mutableStateOf("") }
    var restoreBackup by remember { mutableStateOf<PreparedPhotoBackup?>(null) }
    var backupTask by remember { mutableStateOf(BackupTask.NONE) }
    val backupBusy = backupTask != BackupTask.NONE
    // A confirmed restore owns its prepared files until it finishes; leaving the dialog must not delete them.
    val restoreHandoff = remember { java.util.concurrent.atomic.AtomicReference<PreparedPhotoBackup?>(null) }
    DisposableEffect(restoreBackup) {
        val prepared = restoreBackup
        onDispose { if (prepared != null && !restoreHandoff.compareAndSet(prepared, null)) prepared.close() }
    }
    val export =
        rememberLauncherForActivityResult(
            ActivityResultContracts.CreateDocument("application/json")
        ) { uri ->
            if (uri != null) {
                backupTask = BackupTask.EXPORTING
                scope.launch {
                    val result = withContext(Dispatchers.IO) {
                        runCatching {
                            // Truncate: a provider may hand back an existing, longer document.
                            context.contentResolver.openOutputStream(uri, "wt")?.use { vm.export(it) }
                                ?: error("Could not open file")
                        }.onFailure {
                            // Never leave a truncated file that looks like a backup.
                            runCatching { android.provider.DocumentsContract.deleteDocument(context.contentResolver, uri) }
                        }
                    }
                    backupTask = BackupTask.NONE
                    snackbar.showSnackbar(
                        if (result.isSuccess) "Backup exported"
                        else "Export failed: ${result.exceptionOrNull()?.message}"
                    )
                }
            }
        }
    val import =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) {
                backupTask = BackupTask.READING
                scope.launch(Dispatchers.IO) {
                    var prepared: PreparedPhotoBackup? = null
                    try {
                        prepared = context.contentResolver.openInputStream(uri)?.use {
                            vm.photoStore.prepare(it)
                        } ?: error("Could not read backup")
                        withContext(Dispatchers.Main) { restoreBackup = prepared }
                        prepared = null
                    } catch (error: Exception) {
                        if (error is CancellationException) throw error
                        withContext(Dispatchers.Main) {
                            snackbar.showSnackbar("Could not read backup: ${error.message}")
                        }
                    } finally {
                        prepared?.close()
                        withContext(Dispatchers.Main) { if (backupTask == BackupTask.READING) backupTask = BackupTask.NONE }
                    }
                }
            }
        }
    if (portabilityPage.isNotEmpty()) {
        PortabilityScreen(portabilityPage, p, vm, snackbar, onClose = { portabilityPage = "" })
        return
    }
    if (dialog == "shortcuts") {
        ShortcutEditor(p.shortcuts, { dialog = "" }) { changed ->
            runPersistenceAction {
                vm.commands.settings { it.copy(shortcuts = changed) }
                dialog = ""
            }
        }
        return
    }
    if (dialog == "profile") {
        ProfileEditor(data, vm) { dialog = "" }
        return
    }
    if (dialog == "units") {
        UnitsSettings(p, vm) { dialog = "" }
        return
    }
    if (dialog == "theme") {
        AppearanceSettings(p, vm) { dialog = "" }
        return
    }
    if (dialog == "media-credits") {
        MediaCreditsScreen { dialog = "" }
        return
    }
    Column(
        Modifier.fillMaxSize()
            .verticalScroll(rememberScrollState())
            .background(OF.palette.settingsBackground)
            .padding(horizontal = 18.dp)
            .padding(top = 42.dp, bottom = 112.dp)
    ) {
        Text(
            "Settings",
            modifier = Modifier.fillMaxWidth(),
            style = MaterialTheme.typography.displaySmall,
            fontSize = 40.sp,
            lineHeight = 58.sp,
            fontWeight = FontWeight.Normal,
            letterSpacing = (-.6).sp,
        )
        SettingsSection("YOU") {
            SettingsRow(Icons.Rounded.AccountCircle, "Profile", "") {
                if (onProfile != null) onProfile() else dialog = "profile"
            }
            SettingsRow(Icons.Rounded.MonitorWeight, "Body data", "", onClick = onBodyData)
            integrationSettings()
        }
        SettingsSection("TRAINING") {
            SettingsRow(Icons.Rounded.FitnessCenter, "Workout logging", "") { dialog = "workout" }
            SettingsRow(Icons.Rounded.Timer, "Rest timer", "") { dialog = "rest" }
            SettingsRow(Icons.Rounded.Warehouse, "Gym equipment", "", onClick = onGyms)
            SettingsRow(Icons.Rounded.Search, "Exercise library", "", onClick = onExercises)
            SettingsRow(Icons.Rounded.History, "Workout history", "", onClick = onHistory)
        }
        SettingsSection("APP") {
            SettingsRow(Icons.Rounded.Straighten, "Units", "") { dialog = "units" }
            SettingsRow(Icons.Rounded.AddCircle, "Shortcuts", "") { dialog = "shortcuts" }
            SettingsRow(Icons.Rounded.Contrast, "Appearance", "") { dialog = "theme" }
            SettingsRow(Icons.Rounded.PlayCircle, "Exercise videos", p.videoStreaming.label) { dialog = "video" }
        }
        SettingsSection("DATA") {
            DataPortabilityRows(onOpen = { portabilityPage = it })
            SettingsRow(
                Icons.Rounded.FileUpload,
                "Export Backup",
                if (backupTask == BackupTask.EXPORTING) "Preparing backup…" else "Includes original photos; keep the file private",
                enabled = !backupBusy,
                busy = backupTask == BackupTask.EXPORTING,
            ) {
                dialog = "export"
            }
            SettingsRow(
                Icons.Rounded.FileDownload,
                "Restore Backup",
                when (backupTask) {
                    BackupTask.READING -> "Reading backup…"
                    BackupTask.RESTORING -> "Restoring backup…"
                    else -> "Import an Open Factor JSON backup"
                },
                enabled = !backupBusy,
                busy = backupTask == BackupTask.READING || backupTask == BackupTask.RESTORING,
            ) {
                import.launch(arrayOf("application/json", "text/plain", "application/zip", "application/octet-stream"))
            }
        }
        SettingsSection("ABOUT") {
            StorageRecoveryExportRow(vm, snackbar)
            OfflineHelpRows(onOpen = { portabilityPage = it })
            SettingsRow(Icons.Rounded.PhotoLibrary, "Exercise media credits", "") {
                dialog = "media-credits"
            }
            SettingsRow(Icons.Rounded.Info, "About", "Version ${BuildConfig.VERSION_NAME}") {
                dialog = "about"
            }
            SettingsRow(Icons.Rounded.Code, "Source Code", "aarsh21/open-factor") {
                runCatching {
                    context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW,
                        android.net.Uri.parse("https://github.com/aarsh21/open-factor")))
                }.onFailure { scope.launch { snackbar.showSnackbar("Couldn’t open the repository. Try again with a browser installed.") } }
            }
            SettingsRow(
                Icons.Rounded.Description,
                "Licenses & Attribution",
                "MIT License",
            ) {
                dialog = "licenses"
            }
        }
        Text(
            "Open Factor",
            Modifier.align(Alignment.CenterHorizontally).padding(top = 24.dp),
            color = OF.muted,
            fontSize = 12.sp,
        )
    }
    when (dialog) {
        "export" -> ConfirmDialog(
            "Export complete backup?",
            "This file includes your training, body data, preferences and original progress photos with image metadata. It is not encrypted. Choose a private location and keep the file private.",
            "Choose file",
            { dialog = "" },
            { dialog = ""; export.launch("open-factor-${LocalDate.now()}.json") },
        )
        "rest" -> {
            var seconds by rememberSaveable { mutableStateOf(p.restSeconds.toString()) }
            var automatic by rememberSaveable { mutableStateOf(p.autoRest) }
            val validSeconds = seconds.toIntOrNull()?.let { it in 0..1800 } == true
            AlertDialog(
                onDismissRequest = { dialog = "" },
                title = { Text("Rest Timer") },
                text = {
                    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        OutlinedTextField(
                            seconds,
                            { seconds = it },
                            label = { Text("Seconds (0–1800)") },
                            singleLine = true,
                            keyboardOptions =
                                androidx.compose.foundation.text.KeyboardOptions(
                                    keyboardType =
                                        androidx.compose.ui.text.input.KeyboardType.Number
                                ),
                        )
                        PreferenceSwitch("Start after completing a set", "", automatic) { automatic = it }
                    }
                },
                confirmButton = {
                    TextButton(
                        {
                            runPersistenceAction {
                                vm.commands.settings {
                                    it.copy(
                                        restSeconds = seconds.toInt().coerceIn(0, 1800),
                                        autoRest = automatic,
                                    )
                                }
                                dialog = ""
                            }
                        },
                        enabled = validSeconds,
                    ) {
                        Text("Save")
                    }
                },
                dismissButton = { TextButton({ dialog = "" }) { Text("Cancel") } },
            )
        }
        "workout" ->
            WorkoutSettings(p, vm) { dialog = "" }
        "video" ->
            VideoStreamingSettings(p, vm) { dialog = "" }
        "about" ->
            InfoDialog(
                "Open Factor",
                "Open Factor ${BuildConfig.VERSION_NAME}\n\nWorkouts, progress photos and preferences stay on this device. Exercise demonstrations can stream over HTTPS and use a local cache. Health Connect is optional.\n\nBack up your data before uninstalling or clearing app storage.",
            ) {
                dialog = ""
            }
        "licenses" ->
            InfoDialog(
                "Licenses & Attribution",
                "Application code: MIT License.\n\nExercise demonstration videos: thank you to Jeff Nippard. AndroidX, Kotlin and Material icons are used under their respective open source licenses.\n\nLocally imported reference content retains its original ownership and is not relicensed by this application. See the repository's asset provenance records.",
            ) {
                dialog = ""
            }
    }
    restoreBackup?.let { prepared ->
        ConfirmDialog(
            "Restore Backup?",
            "This replaces all training, body data, private progress photos and preferences on this device. Records absent from the backup will be removed, including photos when restoring an older backup.",
            "Restore",
            onDismiss = { restoreBackup = null },
            onConfirm = {
                // Photo installation, the full-history write and recovery checks run off the main thread.
                // vm.restore keeps its own serialization: replaceData is synchronized with every other edit.
                restoreHandoff.set(prepared)
                restoreBackup = null
                backupTask = BackupTask.RESTORING
                scope.launch {
                    val result = withContext(Dispatchers.IO) {
                        try { runCatching { vm.restore(prepared) } } finally { prepared.close() }
                    }
                    backupTask = BackupTask.NONE
                    snackbar.showSnackbar(
                        if (result.isSuccess) "Backup restored"
                        else "Restore failed: ${result.exceptionOrNull()?.message}"
                    )
                }
            },
        )
    }
    if (backupTask == BackupTask.RESTORING) BusyDialog("Restoring backup…", "Keep Open Factor open until the restore finishes.")
}

private enum class BackupTask { NONE, EXPORTING, READING, RESTORING }

@Composable
private fun BusyDialog(title: String, text: String) {
    AlertDialog(
        onDismissRequest = {},
        properties = androidx.compose.ui.window.DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false),
        title = { Text(title) },
        text = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                CircularProgressIndicator(Modifier.size(32.dp))
                Text(text)
            }
        },
        confirmButton = {},
    )
}

@Composable
private fun VideoStreamingSettings(p: Preferences, vm: WorkoutViewModel, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Exercise videos") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Downloaded and bundled videos always play automatically. Choose when other videos may stream.",
                    color = OF.muted, style = MaterialTheme.typography.bodyMedium)
                Column(Modifier.selectableGroup()) {
                    VideoStreaming.entries.forEach { option ->
                        PreferenceChoice(option.label, p.videoStreaming == option, option.description) {
                            runPersistenceAction { vm.commands.settings { it.copy(videoStreaming = option) } }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onDismiss) { Text("Done") } },
    )
}

@Composable
fun WorkoutSettings(p: Preferences, vm: WorkoutViewModel, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Workout settings") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                PreferenceSwitch("Rate effort after exercise", "Ask for reps left after all sets are logged", p.rateEffortAfterExercise) { checked ->
                    runPersistenceAction { vm.commands.settings { it.copy(rateEffortAfterExercise = checked) } }
                }
                if (p.rateEffortAfterExercise) Column(Modifier.selectableGroup()) {
                    EffortPromptTiming.entries.forEach { timing ->
                        PreferenceChoice(timing.label, p.effortPromptTiming == timing) { runPersistenceAction { vm.commands.settings { it.copy(effortPromptTiming = timing) } } }
                    }
                }
                PreferenceSwitch("Advance after exercise", "Move to unfinished exercises after the last set", p.exerciseAutoNext) { checked ->
                    runPersistenceAction { vm.commands.settings { it.copy(exerciseAutoNext = checked) } }
                }
                PreferenceSwitch("Keep screen on", "Keep the screen on while the workout logger is visible", p.keepAlive) { checked ->
                    runPersistenceAction { vm.commands.settings { it.copy(keepAlive = checked) } }
                }
                PreferenceSwitch("Workout timer", "Show elapsed time during workout sessions", p.showWorkoutTimer) { checked ->
                    runPersistenceAction { vm.commands.settings { it.copy(showWorkoutTimer = checked) } }
                }
                PreferenceSwitch("Workout keypad", "Enter set values with the in-app keypad instead of the system keyboard", p.workoutKeypad) { checked ->
                    runPersistenceAction { vm.commands.settings { it.copy(workoutKeypad = checked) } }
                }
            }
        },
        confirmButton = { TextButton(onDismiss) { Text("Done") } },
    )
}

@Composable
internal fun SettingsSection(title: String, content: @Composable ColumnScope.() -> Unit) {
    Text(
        title,
        Modifier.padding(top = 24.dp, bottom = 12.dp),
        fontSize = 13.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = 0.6.sp,
        color = OF.palette.settingsMuted,
    )
    Column(
        Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(OF.palette.settingsGroup)
            .border(0.5.dp, OF.palette.settingsBorder, RoundedCornerShape(14.dp)),
        content = content,
    )
}

@Composable
internal fun SettingsRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    enabled: Boolean = true,
    busy: Boolean = false,
    onClick: () -> Unit,
) {
    Column {
        Row(
            Modifier.fillMaxWidth()
                .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
                .padding(horizontal = 16.dp, vertical = 15.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(15.dp),
        ) {
            Box(
                Modifier.size(40.dp).clip(RoundedCornerShape(12.dp))
                    .background(OF.palette.settingsIcon),
                contentAlignment = Alignment.Center,
            ) {
                Icon(icon, null, Modifier.size(25.dp))
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, fontSize = 17.sp, color = if (enabled || busy) Color.Unspecified else OF.muted)
                if (subtitle.isNotEmpty()) Text(subtitle, color = OF.palette.settingsMuted, style = MaterialTheme.typography.bodySmall)
            }
            if (busy) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
            else Icon(Icons.Rounded.ChevronRight, null, tint = OF.muted)
        }
        HorizontalDivider(
            Modifier.padding(start = 71.dp),
            thickness = 0.5.dp,
            color = OF.palette.settingsDivider,
        )
    }
}

@Composable
internal fun InfoDialog(title: String, text: String, onDismiss: () -> Unit) =
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = { TextButton(onDismiss) { Text("Done") } },
    )

@Composable
internal fun PreferenceSwitch(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
        .toggleable(checked, role = Role.Switch, onValueChange = onChange),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title)
            if (subtitle.isNotEmpty()) Text(subtitle, color = OF.muted, style = MaterialTheme.typography.bodySmall)
        }
        Switch(checked, null)
    }
}

@Composable
internal fun PreferenceChoice(label: String, selected: Boolean, subtitle: String = "", onSelect: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
        .selectable(selected, role = Role.RadioButton, onClick = onSelect)
        .padding(horizontal = 12.dp, vertical = if (subtitle.isEmpty()) 0.dp else 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        RadioButton(selected, null)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(label)
            if (subtitle.isNotEmpty()) Text(subtitle, color = OF.muted, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun UnitsSettings(p: Preferences, vm: WorkoutViewModel, onClose: () -> Unit) {
    BackHandler(onBack = onClose)
    Column(Modifier.fillMaxSize().background(OF.background)) {
        PageHeading("Units", onClose)
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 18.dp).padding(bottom = 112.dp)) {
            SettingsSection("WEIGHT UNITS") {
                Column(Modifier.selectableGroup()) {
                    PreferenceChoice("Kilograms (kg)", !p.pounds) { runPersistenceAction { vm.commands.settings { it.copy(pounds = false) } } }
                    PreferenceChoice("Pounds (lb)", p.pounds) { runPersistenceAction { vm.commands.settings { it.copy(pounds = true) } } }
                }
            }
            SettingsSection("HEIGHT UNITS") {
                Column(Modifier.selectableGroup()) {
                    PreferenceChoice("Centimeters", !p.heightInFeet) { runPersistenceAction { vm.commands.settings { it.copy(heightInFeet = false) } } }
                    PreferenceChoice("Feet and Inches", p.heightInFeet) { runPersistenceAction { vm.commands.settings { it.copy(heightInFeet = true) } } }
                }
                Text("Applies to profile height. Body circumferences remain in centimeters.",
                    Modifier.padding(16.dp), color = OF.muted)
            }
            SettingsSection("CLOCK UNITS") {
                Column(Modifier.selectableGroup()) {
                    PreferenceChoice("12 Hour", !p.clock24Hour) { runPersistenceAction { vm.commands.settings { it.copy(clock24Hour = false) } } }
                    PreferenceChoice("24 Hour", p.clock24Hour) { runPersistenceAction { vm.commands.settings { it.copy(clock24Hour = true) } } }
                }
                Text("Workout start times use this format.", Modifier.padding(16.dp), color = OF.muted)
            }
            SettingsSection("DISTANCE") {
                Column(Modifier.selectableGroup()) {
                    PreferenceChoice("Kilometers and Meters", !p.distanceImperial) { runPersistenceAction { vm.commands.settings { it.copy(distanceImperial = false) } } }
                    PreferenceChoice("Miles and Yards", p.distanceImperial) { runPersistenceAction { vm.commands.settings { it.copy(distanceImperial = true) } } }
                }
            }
        }
    }
}
