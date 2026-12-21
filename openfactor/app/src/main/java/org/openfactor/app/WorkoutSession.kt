package org.openfactor.app

import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FitnessCenter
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
                Icons.Rounded.FitnessCenter,
                "No active workout",
                "Start a workout from the Workout tab.",
                "Back",
                onBack,
            )
        }
        return
    }
    var guidanceExerciseId by rememberSaveable { mutableStateOf<String?>(null) }
    // Saveable: MainActivity is recreated on rotation, and an open dialog must survive it.
    var confirm by rememberSaveable(workout.id) { mutableStateOf("") }
    var rename by rememberSaveable(workout.id) { mutableStateOf(false) }
    var workoutNotes by rememberSaveable(workout.id) { mutableStateOf(false) }
    var restSettings by rememberSaveable { mutableStateOf(false) }
    var rateExerciseId by rememberSaveable(workout.id) { mutableStateOf<String?>(null) }
    // Finish leaves the current exercise too: ask what is owed first, then continue to the confirmation.
    var finishAfterEffort by rememberSaveable(workout.id) { mutableStateOf(false) }
    // A logged set emptied by a later edit: Finish explains which one instead of saving it.
    var finishBlocked by rememberSaveable(workout.id) { mutableStateOf<String?>(null) }
    var finishBlockedEntry by rememberSaveable(workout.id) { mutableStateOf<String?>(null) }
    val requestFinish = { runPersistenceAction {
        val current = vm.data.value.active?.takeIf { it.id == workout.id }
        val corrections = current?.setCorrections(
            { entry -> loggingMetricsOf(exercises.find { it.id == entry.exerciseId }) },
            { entry -> exercises.find { it.id == entry.exerciseId }?.title ?: "Exercise" },
        ).orEmpty()
        when {
            corrections.isNotEmpty() -> {
                finishBlocked = corrections.finishBlockedMessage()
                finishBlockedEntry = corrections.first().entryId
            }
            vm.commands.askEffortBeforeFinish() -> finishAfterEffort = true
            else -> confirm = "finish"
        }
    }; Unit }
    var swapEntryId by rememberSaveable(workout.id) { mutableStateOf<String?>(null) }
    val selected =
        workout.exercises.find { it.id == workout.selectedExerciseId }
            ?: workout.exercises.firstOrNull()
    val restUntil = workout.restUntil
    // Ticks recompose only the clock texts (and this scope once, when rest ends), never set rows.
    val clock = rememberSessionClock(workout.id, restUntil)
    var saveTemplate by rememberSaveable { mutableStateOf(false) }
    val resting by remember(clock, restUntil) { derivedStateOf { restUntil > clock.longValue } }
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
            onRename = { rename = true },
            onNotes = { workoutNotes = true },
            onDiscard = { confirm = "discard" },
        )
        SessionRestBar(
            data = data,
            workout = workout,
            clock = clock,
            resting = resting,
            compact = keypad?.open == true,
            vm = vm,
            onRestSettings = { restSettings = true },
        )
        WorkoutExerciseSelector(
            workout, exercises, selected,
            onSelect = { focus.clearFocus(); runPersistenceAction { vm.commands.selectExercise(it) } },
            onAdd = { focus.clearFocus(); onAdd() },
        )
        LazyColumn(
            Modifier.weight(1f).keypadOutsideTap(keypad) { focus.clearFocus() },
            contentPadding = PaddingValues(18.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            if (workout.exercises.isEmpty())
                item {
                    EmptyContent(
                        Icons.Rounded.FitnessCenter,
                        "Build your workout",
                        "Add an exercise to start logging your sets.",
                        "Add Exercise",
                        onAdd,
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
                    onOpenGuidance = { guidanceExerciseId = it },
                    onSwap = { swapEntryId = it },
                    onRate = { rateExerciseId = it },
                    onFinish = requestFinish,
                    onSetRemoved = setRemoved,
                )
            }
        }
        val density = LocalDensity.current
        DisposableEffect(Unit) { onDispose { onBottomInset(0.dp) } }
        Column(Modifier.onSizeChanged { size -> onBottomInset(with(density) { size.height.toDp() }) }) {
            RestDock(workout, clock, resting && keypad?.open != true, rest, vm) { restSettings = true }
            keypad?.let { WorkoutKeypadPanel(it) { focus.clearFocus() } }
        }
    }
    // First match wins, as with the linear find it replaces.
    val catalogById = remember(exercises) { HashMap<String, Exercise>().apply { exercises.forEach { putIfAbsent(it.id, it) } } }
    fun owesEffort(entry: SessionExercise) = entry.pendingEffortSet(
        loggingMetricsOf(catalogById[entry.exerciseId]),
    ) != null
    val promptedExercise = when {
        !data.preferences.rateEffortAfterExercise -> null
        // A modal sheet over a live Undo offer would end it (reviewing counts as an edit): wait it out.
        undoOffered && !finishAfterEffort -> null
        data.preferences.effortPromptTiming == EffortPromptTiming.LAST_SET -> workout.exercises.firstOrNull(::owesEffort)
        // Owed for an exercise already left (recorded by the view model). Never stacked on another
        // session sheet or dialog; an automatic advance also waits out the running rest timer.
        guidanceExerciseId != null || swapEntryId != null || restSettings || confirm.isNotEmpty() || rename || workoutNotes || finishBlocked != null -> null
        else -> workout.effortPrompts.firstNotNullOfOrNull { prompt ->
            workout.exercises.find { it.id == prompt.exerciseId }
                // After rest, but never by yanking the keypad away from someone already typing the next set.
                ?.takeIf { (!prompt.afterRest || (!resting && keypad?.open != true)) && it.exerciseId in catalogById && owesEffort(it) }
        }
    }
    if (finishAfterEffort && promptedExercise == null) LaunchedEffect(Unit) { finishAfterEffort = false; confirm = "finish" }
    val ratedExercise = rateExerciseId?.let { id -> workout.exercises.find { it.id == id } } ?: promptedExercise
    // The question takes precedence over the keypad: close it first so the two never stack.
    val keypadOpen = ratedExercise != null && keypad?.open == true
    if (keypadOpen) LaunchedEffect(ratedExercise?.id) { focus.clearFocus() }
    ratedExercise?.takeIf { !keypadOpen }?.let { entry ->
        val exercise = catalogById[entry.exerciseId]
        val set = entry.lastEffortSet(loggingMetricsOf(exercise))
        if (exercise != null && set != null) ExerciseEffortSheet(
            exercise, set,
            onDismiss = { runPersistenceAction { vm.commands.reviewExerciseEffort(entry.id, set.id, set.rir); rateExerciseId = null } },
            onSave = { value -> runPersistenceAction { vm.commands.reviewExerciseEffort(entry.id, set.id, value); rateExerciseId = null } },
        )
    }
    ExerciseSwapHost(
        data, workout, exercises, vm,
        sheetEntryId = swapEntryId, onCloseSheet = { swapEntryId = null },
        searchPick = swapPick, onSearchPickHandled = onSwapPickHandled, onSearchAll = onSwapSearch,
        onSwapped = onExerciseSwapped,
    )
    guidanceExerciseId?.let { id ->
        exercises.firstOrNull { it.id == id }?.let { exercise ->
            ModalBottomSheet(
                onDismissRequest = { guidanceExerciseId = null },
                sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
                containerColor = OF.background,
                dragHandle = null,
            ) {
                Box(Modifier.fillMaxHeight(.95f)) {
                    ExerciseDetail(
                        exercise, data, vm,
                        onBack = { guidanceExerciseId = null },
                        onAdd = null,
                        closeable = true,
                        onOpenWorkout = onOpenWorkout,
                    )
                }
            }
        }
    }
    if (restSettings) RestTimersDialog(
        data = data,
        vm = vm,
        timerSettingsError = timerSettingsError,
        onTimerSettingsError = { timerSettingsError = it },
        onDismiss = { restSettings = false },
    )
    if (workoutNotes) SessionNotesDialog("Workout notes", workout.notes, { workoutNotes = false }) {
        vm.commands.workoutNotes(it)
        workoutNotes = false
    }
    if (rename)
        NameDialog(
            "Rename Workout",
            workout.name,
            { rename = false },
            {
                runPersistenceAction {
                    vm.commands.renameActive(it)
                    rename = false
                }
            },
        )
    finishBlocked?.let { message ->
        FinishBlockedDialog(
            message = message,
            entryId = finishBlockedEntry,
            onSelectExercise = { id -> runPersistenceAction { vm.commands.selectExercise(id) } },
            onClose = { finishBlocked = null; finishBlockedEntry = null },
        )
    }
    if (confirm == "discard")
        DiscardWorkoutDialog(
            workout = workout,
            onDismiss = { confirm = "" },
            onConfirm = {
                runPersistenceAction {
                    vm.commands.discard()
                    confirm = ""
                    onBack()
                }
            },
        )
    if (confirm == "finish")
        FinishWorkoutDialog(
            workout = workout,
            finishing = finishing,
            finishError = finishError,
            saveTemplate = saveTemplate,
            onSaveTemplateChange = { saveTemplate = it },
            onDismiss = { if (!finishing) confirm = "" },
            onSubmit = { vm.finishWorkout.submit(workout.id, saveTemplate) },
        )
}
