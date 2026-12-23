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
    val onboardingPending by remember(vm) { derivedStateOf { !data.onboarding.completed && !data.onboarding.deferred } }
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
    HealthConnectForegroundSync(healthConnectState, vm.commands, enabled = !ui.healthConnect)
    HealthSharing(vm.data) { vm.data.value }
    val view = LocalView.current
    val lifecycleOwner = LocalLifecycleOwner.current
    StorageRecoveryAlert(vm)
    val notificationPermission = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission(),
    ) { vm.refreshNotifications() }
    LaunchedEffect(activeId) {
        if (data.active != null && android.os.Build.VERSION.SDK_INT >= 33) {
            val prefs = context.getSharedPreferences("notification-permission", android.content.Context.MODE_PRIVATE)
            if (!prefs.getBoolean("requested", false) && !WorkoutNotifications.notificationsAllowed(context)) {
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
    val keepAlive by remember(vm) { derivedStateOf { data.preferences.keepAlive && navigator.destination is AppScreen.Session && data.active != null &&
        (data.onboarding.completed || data.onboarding.deferred) } }
    DisposableEffect(view, lifecycleOwner, keepAlive) {
        if (!keepAlive) return@DisposableEffect onDispose { }
        val original = view.keepScreenOn
        fun update() { view.keepScreenOn = lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) }
        val observer = LifecycleEventObserver { _, _ -> update() }
        lifecycleOwner.lifecycle.addObserver(observer)
        update()
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            view.keepScreenOn = original
        }
    }
    if (ui.healthConnect) HealthConnectPanel(data, onClose = { ui.healthConnect = false }, onSync = vm.commands::importHealthConnectSync)
    if (ui.quickWeight) QuickWeightSheet(
        data.preferences.pounds,
        onClose = { ui.quickWeight = false },
        onSave = { vm.commands.saveScaleWeight(it); ui.quickWeight = false },
    )
    if (onboardingPending) {
        QuickStartScreen(data, vm.commands, poster, assistant = vm.meals) {
            navigator.selectTab(if (it.eats && !it.trains) AppTab.FOOD else AppTab.WORKOUT)
        }
        return
    }
    if (!libraryReady) {
        Surface(Modifier.fillMaxSize(), color = OF.background) {
            Column(Modifier.fillMaxSize().safeDrawingPadding().padding(24.dp),
                verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Open Factor", style = MaterialTheme.typography.headlineMedium)
                Spacer(Modifier.height(24.dp))
                val failure = libraryLoad as? ExerciseLibraryLoad.Failed
                if (failure == null) CircularProgressIndicator()
                else {
                    Text(failure.message)
                    Spacer(Modifier.height(16.dp))
                    PrimaryAction("Try again", vm::retryLibrary)
                }
            }
        }
        return
    }
    val news by vm.updates.news.collectAsState()
    if (news.isNotEmpty() && activeId == null && navigator.destination is AppScreen.Root) { WhatsNewPoster(news, vm.updates.cameFrom, vm.updates::newsRead); return }
    fun offerUndo(message: String, canUndo: (AppData) -> Boolean, undo: () -> Boolean) {
        scope.launch {
            snackbar.currentSnackbarData?.dismiss()
            var retrying = false
            while (canUndo(vm.data.value)) {
                val offer = launch {
                    vm.data.first { !canUndo(it) }
                    snackbar.currentSnackbarData?.dismiss()
                }
                val result = snackbar.showSnackbar(
                    if (retrying) "$message. Undo wasn't saved; free up storage and retry." else message,
                    if (retrying) "Retry undo" else "Undo",
                    withDismissAction = retrying,
                    duration = if (retrying) SnackbarDuration.Indefinite else SnackbarDuration.Long,
                )
                offer.cancel()
                if (result != SnackbarResult.ActionPerformed || !canUndo(vm.data.value) || undo()) break
                retrying = true
            }
        }
    }
    val photos = PhotoActions(vm, LocalFeel.current, snackbar, ::offerUndo)
    val poseCamera = rememberPoseCamera(vm.photoStore, { scope.launch { snackbar.showSnackbar(it) } }, photos::askAgain) { position, reference -> photos.keep(position, reference) }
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
    val update by vm.updates.state.collectAsState()
    CompositionLocalProvider(LocalGuideLaunch provides rememberGuideLaunch(), LocalUpdateWaiting provides (update.update != null)) {
        AppShellContent(ctx)
        AppShellOverlays(ctx)
    }
}
