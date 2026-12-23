package org.openfactor.app

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.AddCircle
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Contrast
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.FitnessCenter
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.MonitorWeight
import androidx.compose.material.icons.rounded.NewReleases
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.Restaurant
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Straighten
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.Warehouse
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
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
    onBack: (() -> Unit)? = null,
    onFoodGoals: () -> Unit = {},
    onUpdates: () -> Unit = {},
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
    if (dialog == "sync") {
        ServerSyncScreen(vm.sync, p.clock24Hour) { dialog = "" }
        return
    }
    if (dialog == "food") {
        FoodSettingsScreen(p, { on -> runPersistenceAction { vm.commands.setFoodTracking(on) } }, onFoodGoals) { dialog = "" }
        return
    }
    if (dialog == "ai") {
        ConnectAi(vm.meals, { dialog = "" }, FoodNotes(p.foodNotes) { kept -> runPersistenceAction { vm.commands.settings { it.copy(foodNotes = kept) } } })
        return
    }
    if (dialog == "media-credits") {
        MediaCreditsScreen { dialog = "" }
        return
    }
    Column(
        Modifier.fillMaxSize()
            .verticalScroll(rememberScrollState())
            .background(OF.background)
            .padding(horizontal = 18.dp)
            .padding(bottom = 112.dp)
    ) {
        if (onBack != null) Box(Modifier.offset(x = (-18).dp)) { PageHeading("Settings", onBack) }
        // Same place and size as every other tab, so switching tabs moves nothing but the content.
        else Text(
            "Settings", Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 10.dp),
            style = MaterialTheme.typography.displaySmall, fontSize = 32.sp, lineHeight = 46.sp,
            fontWeight = FontWeight.Normal, letterSpacing = (-.6).sp,
        )
        val update = vm.updates.state.collectAsState().value.update
        if (update != null) OpenRows { SettingsRow(Icons.Rounded.NewReleases, "Update to ${update.version}", "", onClick = onUpdates) }
        SettingsSection("You") {
            SettingsRow(Icons.Rounded.AccountCircle, "Profile", "") {
                if (onProfile != null) onProfile() else dialog = "profile"
            }
            SettingsRow(Icons.Rounded.MonitorWeight, "Body data", "", onClick = onBodyData)
            integrationSettings()
        }
        SettingsSection("Training") {
            SettingsRow(Icons.Rounded.FitnessCenter, "Workout logging", "") { dialog = "workout" }
            SettingsRow(Icons.Rounded.Timer, "Rest timer", "") { dialog = "rest" }
            SettingsRow(Icons.Rounded.Warehouse, "Gym equipment", "", onClick = onGyms)
            SettingsRow(Icons.Rounded.Search, "Exercise library", "", onClick = onExercises)
            SettingsRow(Icons.Rounded.History, "Workout history", "", onClick = onHistory)
        }
        SettingsSection("Food") {
            SettingsRow(Icons.Rounded.Restaurant, "Food log", if (p.foodTracking) "On" else "Off") { dialog = "food" }
            if (p.foodTracking) AiSettingsRow(vm.meals) { dialog = "ai" }
        }
        SettingsSection("App") {
            SettingsRow(Icons.Rounded.Straighten, "Units", "") { dialog = "units" }
            SettingsRow(Icons.Rounded.AddCircle, "Shortcuts", "") { dialog = "shortcuts" }
            SettingsRow(Icons.Rounded.Contrast, "Appearance", "") { dialog = "theme" }
            SettingsRow(Icons.Rounded.PlayCircle, "Exercise videos", p.videoStreaming.label) { dialog = "video" }
        }
        SettingsSection("Data") {
            SyncSettingsRow(vm.sync) { dialog = "sync" }
            DataPortabilityRows(onOpen = { portabilityPage = it })
            SettingsRow(
                Icons.Rounded.FileUpload,
                "Export backup",
                if (backupTask == BackupTask.EXPORTING) "Preparing backup…" else "Includes original photos; keep the file private",
                enabled = !backupBusy,
                busy = backupTask == BackupTask.EXPORTING,
            ) {
                dialog = "export"
            }
            SettingsRow(
                Icons.Rounded.FileDownload,
                "Restore backup",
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
        SettingsSection("About") {
            StorageRecoveryExportRow(vm, snackbar)
            OfflineHelpRows(onOpen = { portabilityPage = it })
            SettingsRow(Icons.Rounded.PhotoLibrary, "Exercise media credits", "") {
                dialog = "media-credits"
            }
            SettingsRow(Icons.Rounded.NewReleases, "What’s new", "Version ${BuildConfig.VERSION_NAME}", onClick = onUpdates)
            SettingsRow(Icons.Rounded.Info, "About", "") {
                dialog = "about"
            }
            SettingsRow(Icons.Rounded.Code, "Source code", "aarsh21/open-factor") {
                runCatching {
                    context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW,
                        android.net.Uri.parse("https://github.com/aarsh21/open-factor")))
                }.onFailure { scope.launch { snackbar.showSnackbar("Couldn’t open the repository. Try again with a browser installed.") } }
            }
            SettingsRow(
                Icons.Rounded.Description,
                "Licenses & attribution",
                "MIT license",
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
            "This file includes your training, body data, preferences and original progress photos, with the time and place stored in them. It is not encrypted. Choose a private location and keep the file private.",
            "Choose file",
            { dialog = "" },
            { dialog = ""; export.launch("open-factor-${LocalDate.now()}.json") },
        )
        "rest" -> RestTimerDialog(p, vm) { dialog = "" }
        "workout" ->
            WorkoutSettings(p, vm) { dialog = "" }
        "video" ->
            VideoStreamingSettings(p, vm) { dialog = "" }
        "about" ->
            AboutInfoDialog { dialog = "" }
        "licenses" ->
            LicensesInfoDialog { dialog = "" }
    }
    restoreBackup?.let { prepared ->
        ConfirmDialog(
            "Restore backup?",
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
