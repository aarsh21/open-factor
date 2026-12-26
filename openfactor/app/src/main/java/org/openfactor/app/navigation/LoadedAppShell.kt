package org.openfactor.app

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LoadedOpenFactorApp(vm: WorkoutViewModel, workoutOpenRequest: Int) {
    val welcome by vm.showSignIn.collectAsState()
    val poster = remember { PosterPlanes() }
    if (welcome) {
        WelcomeSignIn(vm.sync, poster, returning = remember { vm.data.value.onboarding.completed }, vm::finishWelcome)
        return
    }
    val dataState = vm.data.collectAsState()
    val data by dataState
    val libraryReady by vm.libraryReady.collectAsState()
    val libraryLoad by vm.libraryLoad.collectAsState()
    // Each typed digit replaces data.active. The shell reads data only through these slices (routes
    // and dialogs below read it in their own scopes), so it does not recompose per keystroke.
    val customExercises by remember(vm) { derivedStateOf { data.customExercises } }
    val healthConnectState by remember(vm) { derivedStateOf { data.healthConnect } }
    val activeId by remember(vm) { derivedStateOf { data.active?.id } }
    val onboardingPending by remember(vm) { derivedStateOf { data.onboarding.phase == SetupPhase.REQUIRED } }
    TraceRecomposition("OpenFactorApp")
    // Initial values come from vm.data.value: subscribing the shell to all data here would
    // recompose it for every typed digit. The Saver restores the entire typed return chain.
    val navigator = rememberSaveable(saver = AppNavigatorSaver) {
        vm.data.value.let { d -> AppNavigator(
            d.pastWorkoutEdit?.let { AppScreen.HistoryEdit(AppScreen.HistoryDetail(it.original.id)) }
                ?: if (d.active != null) AppScreen.Session() else AppScreen.Root(),
        ) }
    }
    val navigationWorkouts = remember(vm) { ViewModelNavigationWorkouts(vm) }
    WorkoutFinishNavigation(vm.finishWorkout, vm.commands, navigator)
    val ui = rememberAppShellUiState()
    val exercises = remember(vm, customExercises, libraryReady) { vm.exercises() }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val routeState = rememberSaveableStateHolder()
    val context = LocalContext.current
    val view = LocalView.current
    val lifecycleOwner = LocalLifecycleOwner.current
    if (!vm.isLarp) {
        HealthConnectForegroundSync(healthConnectState, vm.commands, enabled = ui.overlay != ShellOverlay.HEALTH)
        HealthSharing(vm.data) { vm.data.value }
        StorageRecoveryAlert(vm)
        val notificationPermission = androidx.activity.compose.rememberLauncherForActivityResult(
            androidx.activity.result.contract.ActivityResultContracts.RequestPermission(),
        ) { vm.refreshNotifications() }
        LaunchedEffect(activeId) {
            if (data.active != null && android.os.Build.VERSION.SDK_INT >= 33) {
                val prefs = context.getSharedPreferences("notification-permission", android.content.Context.MODE_PRIVATE)
                val access = when {
                    WorkoutNotifications.notificationsAllowed(context) -> NotificationAccess.ALLOWED
                    prefs.getBoolean("requested", false) -> NotificationAccess.ALREADY_ASKED
                    else -> NotificationAccess.ASK
                }
                if (access == NotificationAccess.ASK) {
                    prefs.edit().putBoolean("requested", true).apply()
                    notificationPermission.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                }
            }
        }
        LaunchedEffect(workoutOpenRequest) {
            if (workoutOpenRequest > 0 && data.active != null) navigator.navigate(AppScreen.Session())
        }
        DisposableEffect(lifecycleOwner) {
            val observer = LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_RESUME) vm.refreshNotifications()
            }
            lifecycleOwner.lifecycle.addObserver(observer)
            onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
        }
    }
    val keepAlive by remember(vm) { derivedStateOf { data.preferences.keepAlive && navigator.destination is AppScreen.Session && data.active != null &&
        data.onboarding.phase != SetupPhase.REQUIRED } }
    DisposableEffect(view, lifecycleOwner, keepAlive) {
        if (!keepAlive) return@DisposableEffect onDispose { }
        val original = view.keepScreenOn
        fun update() {
            view.keepScreenOn = when (lifecycleOwner.lifecycle.currentState) {
                Lifecycle.State.RESUMED -> true
                else -> original
            }
        }
        val observer = LifecycleEventObserver { _, _ -> update() }
        lifecycleOwner.lifecycle.addObserver(observer)
        update()
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            view.keepScreenOn = original
        }
    }
    val news = if (vm.isLarp) emptyList() else vm.updates.news.collectAsState().value
    val page = when {
        onboardingPending -> LaunchPage.SETUP
        !libraryReady -> LaunchPage.LIBRARY
        news.isNotEmpty() && activeId == null && navigator.destination is AppScreen.Root && ui.overlay == ShellOverlay.NONE -> LaunchPage.NEWS
        else -> LaunchPage.APP
    }
    if (page == LaunchPage.SETUP) {
        QuickStartScreen(data, vm.commands, poster, assistant = vm.meals) { food ->
            navigator.selectTab(if (food) AppTab.FOOD else AppTab.WORKOUT)
        }
        return
    }
    if (page == LaunchPage.LIBRARY) {
        Surface(Modifier.fillMaxSize(), color = OF.background) {
            Column(Modifier.fillMaxSize().safeDrawingPadding().padding(24.dp),
                verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Open Factor", style = MaterialTheme.typography.headlineMedium)
                Spacer(Modifier.height(24.dp))
                val failure = libraryLoad as? ExerciseLibraryLoad.Failed
                if (failure == null) {
                    StillStarting()
                    CircularProgressIndicator()
                } else {
                    Text(failure.message)
                    Spacer(Modifier.height(16.dp))
                    PrimaryAction("Try again", vm::retryLibrary)
                }
            }
        }
        return
    }
    if (page == LaunchPage.NEWS) { WhatsNewPoster(news, vm.updates.cameFrom, vm.updates::newsRead); return }
    if (!vm.isLarp && ui.overlay == ShellOverlay.HEALTH) HealthConnectPanel(data, onClose = { ui.overlay = ShellOverlay.NONE }, onSync = vm.commands::importHealthConnectSync)
    if (ui.overlay == ShellOverlay.WEIGHT) QuickWeightSheet(
        data.preferences.pounds,
        onClose = { ui.overlay = ShellOverlay.NONE },
        onSave = { vm.commands.saveScaleWeight(it); ui.overlay = ShellOverlay.NONE },
    )
    val undoOwner = remember { UndoOwner() }
    fun scheduleUndo(message: String, canUndo: (AppData) -> Boolean, undo: suspend () -> Boolean): kotlinx.coroutines.Job {
        undoOwner.job?.cancel()
        return scope.launch {
            snackbar.currentSnackbarData?.dismiss()
            var retrying = false
            while (canUndo(vm.data.value)) {
                val text = if (retrying) "$message. Undo wasn't saved. Free up storage and retry." else message
                val offer = launch {
                    vm.data.first { !canUndo(it) }
                    snackbar.currentSnackbarData?.takeIf { it.visuals.message == text }?.dismiss()
                }
                val result = snackbar.showSnackbar(
                    text,
                    if (retrying) "Retry undo" else "Undo",
                    withDismissAction = retrying,
                    duration = if (retrying) SnackbarDuration.Indefinite else SnackbarDuration.Long,
                )
                offer.cancel()
                if (result != SnackbarResult.ActionPerformed || !canUndo(vm.data.value) || undo()) break
                retrying = true
            }
        }.also { undoOwner.job = it }
    }
    fun offerUndo(message: String, canUndo: (AppData) -> Boolean, undo: suspend () -> Boolean) {
        scheduleUndo(message, canUndo, undo)
    }
    val photos = PhotoActions(vm, LocalFeel.current) { message, canUndo, undo -> scheduleUndo(message, canUndo, undo) }
    val poseCamera = if (vm.isLarp) null else rememberPoseCamera(vm.photoStore, { scope.launch { snackbar.showSnackbar(it) } }) { position, reference -> photos.keep(position, reference) }
    val ctx = AppShellContext(
        vm = vm,
        dataState = dataState,
        exercises = exercises,
        navigator = navigator,
        navigationWorkouts = navigationWorkouts,
        routeState = routeState,
        snackbar = snackbar,
        scope = scope,
        context = context,
        ui = ui,
        poseCamera = poseCamera,
        offerUndo = ::offerUndo,
    )
    val update = if (vm.isLarp) UpdateState.Quiet else vm.updates.state.collectAsState().value
    CompositionLocalProvider(LocalGuideLaunch provides rememberGuideLaunch(), LocalUpdateWaiting provides (update.update != null)) {
        AppShellContent(ctx)
        AppShellOverlays(ctx)
        IncomingTemplate(ctx)
    }
}

private enum class LaunchPage { SETUP, LIBRARY, NEWS, APP }

private class UndoOwner(var job: kotlinx.coroutines.Job? = null)

private enum class NotificationAccess { ASK, ALREADY_ASKED, ALLOWED }
