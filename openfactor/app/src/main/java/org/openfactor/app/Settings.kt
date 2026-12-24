package org.openfactor.app

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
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
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.FileDownload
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
    var dialog by rememberSaveable { mutableStateOf(SettingsPage.ROOT) }
    // Android can return the picker result to a recreated activity. Prepared files belong to the old one.
    var backupTask by rememberSaveable(
        stateSaver = androidx.compose.runtime.saveable.Saver<BackupTask, Boolean>(
            save = { if (it == BackupTask.Picking) true else null },
            restore = { BackupTask.Picking },
        ),
    ) { mutableStateOf<BackupTask>(BackupTask.Idle) }
    val backupBusy = backupTask != BackupTask.Idle
    DisposableEffect(Unit) {
        onDispose { (backupTask as? BackupTask.Confirm)?.prepared?.close() }
    }
    val import =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (backupTask != BackupTask.Picking) return@rememberLauncherForActivityResult
            if (uri == null) backupTask = BackupTask.Idle else {
                backupTask = BackupTask.Reading
                scope.launch(Dispatchers.IO) {
                    var prepared: PreparedPhotoBackup? = null
                    try {
                        prepared = context.contentResolver.openInputStream(uri)?.use {
                            vm.photoStore.prepare(it)
                        } ?: error("Could not read backup")
                        withContext(Dispatchers.Main) {
                            backupTask = BackupTask.Confirm(checkNotNull(prepared))
                            prepared = null
                        }
                    } catch (error: Exception) {
                        if (error is CancellationException) throw error
                        withContext(Dispatchers.Main) {
                            snackbar.showSnackbar("Could not read backup: ${error.message}")
                        }
                    } finally {
                        prepared?.close()
                        withContext(Dispatchers.Main) { if (backupTask == BackupTask.Reading) backupTask = BackupTask.Idle }
                    }
                }
            }
        }
    if (dialog.portability) {
        PortabilityScreen(dialog, p, vm, snackbar, under = if (onBack == null) 108.dp else 14.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding(), onOpen = { dialog = it }, onClose = { dialog = if (dialog == SettingsPage.EXPORT) SettingsPage.BACKUP else SettingsPage.ROOT })
        return
    }
    if (dialog == SettingsPage.SHORTCUTS) {
        ShortcutEditor(p.shortcuts, { dialog = SettingsPage.ROOT }) { changed ->
            runPersistenceAction {
                vm.commands.settings { it.copy(shortcuts = changed) }
                dialog = SettingsPage.ROOT
            }
        }
        return
    }
    if (dialog == SettingsPage.PROFILE) {
        ProfileEditor(data, vm) { dialog = SettingsPage.ROOT }
        return
    }
    if (dialog == SettingsPage.UNITS) {
        UnitsSettings(p, vm) { dialog = SettingsPage.ROOT }
        return
    }
    if (dialog == SettingsPage.THEME) {
        AppearanceSettings(p, vm) { dialog = SettingsPage.ROOT }
        return
    }
    if (dialog == SettingsPage.SYNC) {
        ServerSyncScreen(vm.sync, p.clock24Hour) { dialog = SettingsPage.ROOT }
        return
    }
    if (dialog == SettingsPage.FOOD) {
        FoodSettingsScreen(p, { on -> runPersistenceAction { vm.commands.setFoodTracking(on) } }) { dialog = SettingsPage.ROOT }
        return
    }
    if (dialog == SettingsPage.AI) {
        ConnectAi(vm.meals, { dialog = SettingsPage.ROOT }, FoodNotes(p.foodNotes) { kept -> runPersistenceAction { vm.commands.settings { it.copy(foodNotes = kept) } } })
        return
    }
    if (dialog == SettingsPage.MEDIA_CREDITS) {
        MediaCreditsScreen { dialog = SettingsPage.ROOT }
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
                if (onProfile != null) onProfile() else dialog = SettingsPage.PROFILE
            }
            SettingsRow(Icons.Rounded.MonitorWeight, "Body data", "", onClick = onBodyData)
            integrationSettings()
        }
        SettingsSection("Training") {
            SettingsRow(Icons.Rounded.FitnessCenter, "Workout logging", "") { dialog = SettingsPage.WORKOUT }
            SettingsRow(Icons.Rounded.Timer, "Rest timer", "") { dialog = SettingsPage.REST }
            SettingsRow(Icons.Rounded.Warehouse, "Gym equipment", "", onClick = onGyms)
            SettingsRow(Icons.Rounded.Search, "Exercise library", "", onClick = onExercises)
            SettingsRow(Icons.Rounded.History, "Workout history", "", onClick = onHistory)
        }
        SettingsSection("Food") {
            SettingsRow(Icons.Rounded.Restaurant, "Food log", if (p.foodTracking) "On" else "Off") { dialog = SettingsPage.FOOD }
            if (p.foodTracking) SettingsRow(Icons.Rounded.Flag, "Food goals", data.nutrition.goals.inWords(), onClick = onFoodGoals)
            if (p.foodTracking) AiSettingsRow(vm.meals) { dialog = SettingsPage.AI }
        }
        SettingsSection("App") {
            SettingsRow(Icons.Rounded.Straighten, "Units", "") { dialog = SettingsPage.UNITS }
            SettingsRow(Icons.Rounded.AddCircle, "Shortcuts", "") { dialog = SettingsPage.SHORTCUTS }
            SettingsRow(Icons.Rounded.Contrast, "Appearance", "") { dialog = SettingsPage.THEME }
            SettingsRow(Icons.Rounded.PlayCircle, "Exercise videos", p.videoStreaming.label) { dialog = SettingsPage.VIDEO }
        }
        SettingsSection("Data") {
            SyncSettingsRow(vm.sync) { dialog = SettingsPage.SYNC }
            DataPortabilityRows(onOpen = { dialog = it })
            SettingsRow(
                Icons.Rounded.FileDownload,
                "Restore backup",
                when (backupTask) {
                    BackupTask.Reading -> "Reading backup…"
                    BackupTask.Restoring -> "Restoring backup…"
                    else -> ""
                },
                enabled = !backupBusy,
                busy = backupTask == BackupTask.Reading || backupTask == BackupTask.Restoring,
            ) {
                if (backupTask == BackupTask.Idle) {
                    backupTask = BackupTask.Picking
                    try { import.launch(arrayOf("application/json", "text/plain", "application/zip", "application/octet-stream")) }
                    catch (_: android.content.ActivityNotFoundException) {
                        backupTask = BackupTask.Idle
                        scope.launch { snackbar.showSnackbar("Couldn’t open the file picker.") }
                    }
                }
            }
        }
        SettingsSection("About") {
            StorageRecoveryExportRow(vm, snackbar)
            OfflineHelpRows(onOpen = { dialog = it })
            SettingsRow(Icons.Rounded.PhotoLibrary, "Exercise media credits", "") {
                dialog = SettingsPage.MEDIA_CREDITS
            }
            SettingsRow(Icons.Rounded.NewReleases, "What’s new", "Version ${BuildConfig.VERSION_NAME}", onClick = onUpdates)
            SettingsRow(Icons.Rounded.Info, "About", "") {
                dialog = SettingsPage.ABOUT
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
                dialog = SettingsPage.LICENSES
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
        SettingsPage.REST -> RestTimerDialog(p, vm) { dialog = SettingsPage.ROOT }
        SettingsPage.WORKOUT ->
            WorkoutSettings(p, vm) { dialog = SettingsPage.ROOT }
        SettingsPage.VIDEO ->
            VideoStreamingSettings(p, vm) { dialog = SettingsPage.ROOT }
        SettingsPage.ABOUT ->
            AboutInfoDialog { dialog = SettingsPage.ROOT }
        SettingsPage.LICENSES ->
            LicensesInfoDialog { dialog = SettingsPage.ROOT }
        else -> Unit
    }
    (backupTask as? BackupTask.Confirm)?.prepared?.let { prepared ->
        ConfirmDialog(
            "Restore backup?",
            "The file has ${(prepared.data.whatIsSaved() + "your goals and settings").inWords()}.\n\nThey replace everything that is in the app now, food and photos too.",
            "Restore",
            onDismiss = {
                if ((backupTask as? BackupTask.Confirm)?.prepared === prepared) {
                    backupTask = BackupTask.Idle
                    prepared.close()
                }
            },
            onConfirm = {
                // Photo installation, the full-history write and recovery checks run off the main thread.
                // vm.restore keeps its own serialization: replaceData is synchronized with every other edit.
                if ((backupTask as? BackupTask.Confirm)?.prepared !== prepared) return@ConfirmDialog
                backupTask = BackupTask.Restoring
                scope.launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) {
                    val result = withContext(Dispatchers.IO + kotlinx.coroutines.NonCancellable) {
                        runCatching { prepared.use { vm.restore(it) } }
                    }
                    backupTask = BackupTask.Idle
                    snackbar.showSnackbar(
                        if (result.isSuccess) "Backup restored"
                        else "Restore failed: ${result.exceptionOrNull()?.message}"
                    )
                }
            },
        )
    }
    if (backupTask == BackupTask.Restoring) BusyDialog("Restoring backup…", "Keep Open Factor open until the restore finishes.")
}


internal enum class SettingsPage(val portability: Boolean = false) {
    ROOT, SHORTCUTS, PROFILE, UNITS, THEME, SYNC, FOOD, AI, MEDIA_CREDITS, WORKOUT, REST, VIDEO, ABOUT, LICENSES,
    BACKUP(true), EXPORT(true), VISIBILITY(true), HELP(true),
}
