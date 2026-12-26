package org.openfactor.app

import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WorkoutSession(
    data: AppData,
    exercises: List<Exercise>,
    vm: WorkoutViewModel,
    onBack: () -> Unit,
    onAdd: () -> Unit,
    onSaveTemplate: (Routine) -> Unit,
    onExercise: (String) -> Unit,
    onWorkoutSettings: () -> Unit,
    onGymSettings: () -> Unit,
    onOpenWorkout: ((String) -> Unit)? = null,
    onSwapSearch: ((String) -> Unit)? = null,
    swapPick: Pair<String, String>? = null,
    onSwapPickHandled: () -> Unit = {},
    onExerciseSwapped: (ExerciseSwapUndo, String) -> Unit = { _, _ -> },
    onSetRemoved: (SetRemovalUndo, String) -> Unit = { _, _ -> },
    /** An Undo snackbar is showing; effort sheets wait so they never end it. */
    undoOffered: Boolean = false,
    /** Live height of the rest dock or keypad, so snackbars sit above them instead of over the timer or Log set. */
    onBottomInset: (Dp) -> Unit = {},
) {
    val focus = LocalFocusManager.current
    val motion = LocalAppMotionEnabled.current
    val workout = data.active
    val finishState by vm.finishWorkout.state.collectAsState()
    // The root navigation owner handles success, even when this animated screen is absent/outgoing.
    // A prior workout's submission/failure must not disable or label a replacement session.
    val finishing = (finishState as? WorkoutFinishState.Saving)?.workoutId == workout?.id && workout != null
    val finishError = (finishState as? WorkoutFinishState.Failed)?.takeIf { it.workoutId == workout?.id }
        ?.let { "Could not save workout. Please try again." }
    var timerSettingsError by remember { mutableStateOf(false) }
    val opened = remember { workout != null }
    if (workout == null) {
        // Finishing or discarding empties this screen while it is already leaving: go quietly.
        var stayed by remember { mutableStateOf(!opened) }
        LaunchedEffect(Unit) { delay(600); stayed = true }
        if (stayed) Column {
            PageHeading("Workout", onBack)
            EmptyContent(
                "No active workout",
                "Start a workout from the Workout tab.",
                "Back",
                onBack,
                modifier = Modifier.padding(horizontal = 18.dp),
            )
        }
        return
    }
    var panel by rememberSaveable(workout.id) { mutableStateOf<SessionPanel>(SessionPanel.None) }
    val reviewing = panel == SessionPanel.ReviewForFinish
    fun dismiss() { panel = SessionPanel.None }
    fun reviewed() { if (panel is SessionPanel.Rate) dismiss() }
    val requestFinish = { runPersistenceAction {
        panel = when (val step = vm.commands.prepareFinish(workout.id)) {
            FinishStep.Unavailable -> SessionPanel.None
            is FinishStep.Correct -> SessionPanel.Correction(step.message, step.entryId)
            FinishStep.Review -> SessionPanel.ReviewForFinish
            FinishStep.Confirm -> SessionPanel.Finish()
        }
    }; Unit }
    val selected =
        workout.exercises.find { it.id == workout.selectedExerciseId }
            ?: workout.exercises.firstOrNull()
    val restUntil = workout.restUntil
    // Ticks recompose only the clock texts (and this scope once, when rest ends), never set rows.
    val clock = rememberSessionClock(workout.id, restUntil)
    val resting by remember(clock, restUntil) { derivedStateOf { workout.restPhase(clock.longValue) == RestPhase.COUNTING } }
    // The route rebuilds this callback on every edit; one identity keeps untouched set rows skippable.
    val latestSetRemoved by rememberUpdatedState(onSetRemoved)
    val setRemoved = remember { { undo: SetRemovalUndo, label: String -> latestSetRemoved(undo, label) } }
    val rest = rememberRestSpan(workout, (selected?.restSeconds ?: data.preferences.restSeconds) * 1000L)
    TraceRecomposition("WorkoutSession")
    val seenExercises = remember(workout.id) { workout.exercises.mapTo(HashSet()) { it.id } }
    val keypadState = remember { WorkoutKeypad() }
    val keypad = keypadState.takeIf { data.preferences.workoutKeypad }
    Column(Modifier.fillMaxSize().imePadding()) {
        WorkoutSessionHeader(
            workout = workout,
            vm = vm,
            onBack = onBack,
            onWorkoutSettings = onWorkoutSettings,
            onGymSettings = onGymSettings,
            onFinish = requestFinish,
            onRename = { panel = SessionPanel.Rename },
            onNotes = { panel = SessionPanel.Notes },
            onDiscard = { panel = SessionPanel.Discard },
            onSaveTemplate = onSaveTemplate,
        )
        SessionRestBar(
            data = data,
            workout = workout,
            clock = clock,
            resting = resting,
            compact = keypad?.open == true,
            vm = vm,
            onRestSettings = { panel = SessionPanel.Rest },
        )
        WorkoutExerciseSelector(
            workout, exercises, selected,
            onSelect = { focus.clearFocus(); runPersistenceAction { vm.commands.selectExercise(it) } },
            onAdd = { focus.clearFocus(); onAdd() },
            onPlace = { id, index -> runPersistenceAction { vm.commands.placeSessionExercise(id, index) } },
        )
        LazyColumn(
            Modifier.weight(1f).keypadOutsideTap(keypad) { focus.clearFocus() },
            contentPadding = PaddingValues(18.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            if (workout.exercises.isEmpty())
                item {
                    EmptyContent(
                        "What’s first?",
                        "Add an exercise and log its sets as you go.",
                        "Add exercise",
                        onAdd,
                        loud = true,
                    )
                }
            items(listOfNotNull(selected), key = { it.id }) { se ->
                val fresh = se.id !in seenExercises
                SideEffect { seenExercises += se.id }
                SessionExerciseItem(
                    data = data,
                    workout = workout,
                    exercises = exercises,
                    se = se,
                    vm = vm,
                    keypad = keypad,
                    modifier = Modifier.animateItem(
                        fadeInSpec = if (motion && fresh) tween(AppMotion.State, easing = AppMotion.EaseOut) else null,
                        placementSpec = null, fadeOutSpec = null,
                    ),
                    onOpenGuidance = { panel = SessionPanel.Guide(it) },
                    onSwap = { panel = SessionPanel.Swap(it) },
                    onRate = { panel = SessionPanel.Rate(it) },
                    onFinish = requestFinish,
                    onSetRemoved = setRemoved,
                )
            }
        }
        val density = LocalDensity.current
        DisposableEffect(Unit) { onDispose { onBottomInset(0.dp) } }
        Column(Modifier.onSizeChanged { size -> onBottomInset(with(density) { size.height.toDp() }) }) {
            RestDock(workout, clock, resting && keypad?.open != true, rest, vm) { panel = SessionPanel.Rest }
            keypad?.let { WorkoutKeypadPanel(it) { focus.clearFocus() } }
        }
    }
    // First match wins, as with the linear find it replaces.
    val catalogById = remember(exercises) { HashMap<String, Exercise>().apply { exercises.forEach { putIfAbsent(it.id, it) } } }
    fun owesEffort(entry: SessionExercise) = entry.pendingEffortSet(
        entry.metrics(catalogById[entry.exerciseId]),
    ) != null
    val promptedExercise = when {
        !data.preferences.rateEffortAfterExercise -> null
        // A modal sheet over a live Undo offer would end it (reviewing counts as an edit): wait it out.
        undoOffered && !reviewing -> null
        panel != SessionPanel.None && !reviewing -> null
        data.preferences.effortPromptTiming == EffortPromptTiming.LAST_SET -> workout.exercises.firstOrNull(::owesEffort)
        // Owed for an exercise already left (recorded by the view model). Never stacked on another
        // session sheet or dialog; an automatic advance also waits out the running rest timer.
        else -> workout.effortPrompts.firstNotNullOfOrNull { prompt ->
            workout.exercises.find { it.id == prompt.exerciseId }
                // After rest, but never by yanking the keypad away from someone already typing the next set.
                ?.takeIf { (!prompt.afterRest || (!resting && keypad?.open != true)) && it.exerciseId in catalogById && owesEffort(it) }
        }
    }
    if (reviewing && promptedExercise == null) LaunchedEffect(workout.id) {
        if (panel == SessionPanel.ReviewForFinish) panel = SessionPanel.Finish()
    }
    val ratedExercise = (panel as? SessionPanel.Rate)?.id?.let { id -> workout.exercises.find { it.id == id } } ?: promptedExercise
    // The question takes precedence over the keypad: close it first so the two never stack.
    val keypadOpen = ratedExercise != null && keypad?.open == true
    if (keypadOpen) LaunchedEffect(ratedExercise?.id) { focus.clearFocus() }
    ratedExercise?.takeIf { !keypadOpen }?.let { entry ->
        val exercise = catalogById[entry.exerciseId]
        val set = entry.lastEffortSet(entry.metrics(exercise))
        if (exercise != null && set != null) ExerciseEffortSheet(
            exercise, set,
            onDismiss = { runPersistenceAction { vm.commands.reviewExerciseEffort(entry.id, set.id, set.rir); reviewed() } },
            onSave = { value -> runPersistenceAction { vm.commands.reviewExerciseEffort(entry.id, set.id, value); reviewed() } },
        )
    }
    ExerciseSwapHost(
        data, workout, exercises, vm,
        sheetEntryId = (panel as? SessionPanel.Swap)?.id, onCloseSheet = { if (panel is SessionPanel.Swap) dismiss() },
        searchPick = swapPick, onSearchPickHandled = onSwapPickHandled, onSearchAll = onSwapSearch,
        onSwapped = onExerciseSwapped,
    )
    (panel as? SessionPanel.Guide)?.id?.let { id ->
        exercises.firstOrNull { it.id == id }?.let { exercise ->
            ModalBottomSheet(
                onDismissRequest = { dismiss() },
                sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
                containerColor = OF.background,
                dragHandle = null,
            ) {
                Box(Modifier.fillMaxHeight(.95f)) {
                    ExerciseDetail(
                        exercise, data, vm,
                        onBack = { dismiss() },
                        onAdd = null,
                        closeable = true,
                        onOpenWorkout = onOpenWorkout,
                    )
                }
            }
        }
    }
    if (panel == SessionPanel.Rest) RestTimersDialog(
        data = data,
        vm = vm,
        timerSettingsError = timerSettingsError,
        onTimerSettingsError = { timerSettingsError = it },
        onDismiss = { dismiss() },
    )
    if (panel == SessionPanel.Notes) SessionNotesDialog("Workout notes", workout.notes, { dismiss() }) {
        vm.commands.workoutNotes(it)
        dismiss()
    }
    if (panel == SessionPanel.Rename)
        NameDialog(
            "Rename workout",
            workout.name,
            { dismiss() },
            {
                runPersistenceAction {
                    vm.commands.renameActive(it)
                    dismiss()
                }
            },
        )
    (panel as? SessionPanel.Correction)?.let { correction ->
        FinishBlockedDialog(
            message = correction.message,
            entryId = correction.entryId,
            onSelectExercise = { id -> runPersistenceAction { vm.commands.selectExercise(id) } },
            onClose = { dismiss() },
        )
    }
    if (panel == SessionPanel.Discard)
        DiscardWorkoutDialog(
            workout = workout,
            onDismiss = { dismiss() },
            onConfirm = {
                runPersistenceAction {
                    vm.commands.discard(workout.id)
                    dismiss()
                    onBack()
                }
            },
        )
    (panel as? SessionPanel.Finish)?.let { finish ->
        val canSaveTemplate = remember(workout, exercises) { workout.asTemplate().validationError(exercises) == null }
        FinishWorkoutDialog(
            workout = workout,
            finishing = finishing,
            finishError = finishError,
            saveTemplate = finish.saveTemplate,
            canSaveTemplate = canSaveTemplate,
            onSaveTemplateChange = { panel = finish.copy(saveTemplate = it) },
            onDismiss = { if (!finishing) dismiss() },
            onSubmit = { vm.finishWorkout.submit(workout.id, finish.saveTemplate && canSaveTemplate) },
        )
    }
}

private sealed interface SessionPanel : java.io.Serializable {
    data object None : SessionPanel
    data object Rename : SessionPanel
    data object Notes : SessionPanel
    data object Rest : SessionPanel
    data object Discard : SessionPanel
    data object ReviewForFinish : SessionPanel
    data class Finish(val saveTemplate: Boolean = false) : SessionPanel
    data class Correction(val message: String, val entryId: String) : SessionPanel
    data class Guide(val id: String) : SessionPanel
    data class Swap(val id: String) : SessionPanel
    data class Rate(val id: String) : SessionPanel
}
