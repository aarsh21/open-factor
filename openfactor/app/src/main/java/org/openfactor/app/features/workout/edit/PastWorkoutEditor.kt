package org.openfactor.app

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.first

internal const val DRAFT_FAILED = "Couldn't save the change. Free up storage and try again."
private const val SAVE_FAILED = "Couldn't save the workout. Free up storage and try again."

/**
 * A finished workout, put right where it stands: the same rows and the same keypad as while it was logged. Every change
 * is kept in a draft of its own, and the workout itself stays as it was until Save.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun PastWorkoutEditor(
    edit: PastWorkoutEdit, catalog: List<Exercise>, data: AppData, vm: WorkoutViewModel,
    onChange: ((Workout) -> Workout) -> Unit,
    onDiscard: () -> Unit,
    onSave: () -> String?,
    onSaved: () -> Unit,
    /** Offers to bring back what was just taken out of the draft. */
    onRemoved: (label: String, before: Workout, after: Workout) -> Unit,
    onBottomInset: (Dp) -> Unit = {},
) {
    val workout = edit.edited
    val prefs = data.preferences
    val focus = LocalFocusManager.current
    val feel = LocalFeel.current
    val keyboard = LocalSoftwareKeyboardController.current
    val list = rememberLazyListState()
    val byId = remember(catalog) { HashMap<String, Exercise>().apply { catalog.forEach { putIfAbsent(it.id, it) } } }
    val fields = remember(workout.id) { EditedFields() }
    val keypadState = remember(workout.id) { WorkoutKeypad(correcting = true) }
    val keypad = keypadState.takeIf { prefs.workoutKeypad }
    val typing = prefs.workoutKeypad || WindowInsets.isImeVisible
    SideEffect { fields.keyboard = typing }
    var panel by rememberSaveable(workout.id) { mutableStateOf<PastPanel>(PastPanel.Edit) }
    var failure by remember { mutableStateOf<String?>(null) }
    var unread by rememberSaveable(workout.id) { mutableStateOf<Set<EditedValue>>(emptySet()) }
    var wanted by remember { mutableStateOf<EditedValue?>(null) }
    val wrong = remember(edit, byId, unread) { edit.firstWrongValue(byId, unread) }
    // Only what no single number is to blame for. A wrong number says so itself.
    val problem = remember(edit, catalog, wrong) { if (wrong == null) workout.pastEditError(catalog, original = edit.original) else null }
    val changed = workout != edit.original

    fun change(block: (Workout) -> Workout): Boolean {
        val kept = runPersistenceAction {
            var changes = false
            onChange { before -> block(before).also { changes = it != before } }
            if (changes) failure = null
        }
        if (!kept) failure = DRAFT_FAILED
        return kept
    }
    fun entry(id: String, block: (SessionExercise) -> SessionExercise) = change { w -> w.copy(exercises = w.exercises.map { if (it.id == id) block(it) else it }) }
    fun remove(label: String, block: (Workout) -> Workout): Boolean {
        focus.clearFocus()
        var before: Workout? = null
        var after: Workout? = null
        val removed = change { w -> before = w; block(w).also { after = it } }
        if (removed) after?.takeIf { it != before }?.let { now ->
            // What was typed into it is gone with it, also when Undo brings the set back.
            unread = unread.filterTo(HashSet()) { value -> now.exercises.any { e -> e.id == value.entryId && e.sets.any { it.id == value.setId } } }
            onRemoved(label, before!!, now)
        }
        return removed
    }
    fun leave() { if (changed) { focus.clearFocus(); panel = PastPanel.Discard } else onDiscard() }
    fun save() {
        focus.clearFocus()
        if (!fields.finishRemovals()) return
        if (!runPersistenceAction {
            failure = onSave()
            if (failure == null) { feel.play(Touch.LOGGED); onSaved() }
        }) failure = SAVE_FAILED
    }
    BackHandler {
        val picker = panel as? PastPanel.Picker
        if (picker == null) leave() else panel = if (picker.guide != null) PastPanel.Picker() else PastPanel.Edit
    }
    wanted?.let { value -> LaunchedEffect(value) {
        val at = workout.exercises.indexOfFirst { it.id == value.entryId }
        if (at >= 0 && list.layoutInfo.visibleItemsInfo.none { it.index == at + 1 }) list.scrollToItem(at + 1)
        // A set that was only just added is not there before the next frame.
        repeat(3) { withFrameNanos { } }
        if (fields.focus(value) && !prefs.workoutKeypad) keyboard?.show()
        wanted = null
    } }
    Column(Modifier.fillMaxSize().imePadding()) {
        PageHeading("Edit workout", ::leave, actions = {
            // The one thing left to do: to save, or to go to what cannot be saved. While that is being typed there is neither,
            // and while anything is, the loud key is the keypad's.
            if (changed && wrong != null) { if (wrong != fields.typing) SavePill("Fix ${workout.nameOf(wrong)}", loud = false, MaterialTheme.colorScheme.error) { wanted = wrong } }
            else if (changed && problem == null) SavePill("Save", loud = keypad?.target == null, onClick = ::save)
        })
        (failure ?: problem)?.let { Text(it, Modifier.fillMaxWidth().padding(horizontal = Gutter).padding(bottom = 10.dp).semantics { liveRegion = LiveRegionMode.Polite }, color = MaterialTheme.colorScheme.error) }
        LazyColumn(
            Modifier.weight(1f).fillMaxWidth().keypadOutsideTap(keypad) { focus.clearFocus() }, list,
            contentPadding = PaddingValues(start = Gutter, end = Gutter, bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            item(key = "workout") {
                val current = fields.typing
                val columns = remember(workout.exercises, current) { workout.exercises.map { entry ->
                    entry.keypadRows().zip(entry.efforts()) { set, effort -> SetColumn(effort, entry.id == current?.entryId && set.id == current.setId) }
                } }
                EditedWorkoutPlane(workout, columns, prefs, { name -> change { it.copy(name = name) } }) { focus.clearFocus(); panel = PastPanel.Times }
            }
            items(workout.exercises, key = { it.id }) { session ->
                val exercise = byId[session.exerciseId]
                val title = exercise?.title ?: session.exerciseName ?: "Exercise"
                EditedExercise(session, edit.original.exercises.find { it.id == session.id }, exercise, edit.metrics(session, exercise), prefs, keypad, fields, EditedExerciseActions(
                    onEntry = { entry(session.id, it) },
                    onRemoveSet = { id, label -> remove(label) { w -> w.copy(exercises = w.exercises.map { if (it.id == session.id) it.withoutSet(id) else it }) } },
                    onRemove = { remove(title) { w -> w.copy(exercises = w.exercises.filterNot { it.id == session.id }).normalizeSupersets() } },
                    onUnread = { value, isUnread -> if (isUnread != value in unread) unread = if (isUnread) unread + value else unread - value },
                    onRepsLeft = { id, label -> focus.clearFocus(); panel = PastPanel.RepsLeft(session.id, id, label) },
                    onGoTo = { wanted = it },
                ))
            }
            item(key = "end") {
                Column(Modifier.bleed()) {
                    QuietLine("Add exercise", Icons.Rounded.Add) { focus.clearFocus(); panel = PastPanel.Picker() }
                    if (workout.notes.isBlank()) QuietLine("Add a note", Icons.Rounded.EditNote) { focus.clearFocus(); panel = PastPanel.Notes }
                    else Column(Modifier.padding(top = 20.dp).fillMaxWidth().clickable(onClickLabel = "Edit workout notes", role = Role.Button) { focus.clearFocus(); panel = PastPanel.Notes }
                        .padding(horizontal = Gutter, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Notes", Modifier.semantics { heading() }, style = SectionStyle)
                        Text(workout.notes, color = OF.muted)
                    }
                }
            }
        }
        val density = LocalDensity.current
        DisposableEffect(Unit) { onDispose { onBottomInset(0.dp) } }
        Box(Modifier.onSizeChanged { onBottomInset(with(density) { it.height.toDp() }) }) {
            keypad?.let { pad -> WorkoutKeypadPanel(pad, beside = { target ->
                val (entryId, setId) = target.setId.split('/', limit = 2)
                val set = workout.exercises.find { it.id == entryId }?.sets?.find { it.id == setId }
                if (target.metric.isReps && set?.warmup == false) TextButton({ focus.clearFocus(); panel = PastPanel.RepsLeft(entryId, setId, workout.labelOf(entryId, setId, byId)) }) {
                    Text(if (set.rir == null) "Reps left" else "${set.rir} left", color = OF.muted)
                }
            }) { focus.clearFocus() } }
        }
    }
    when (val open = panel) {
        PastPanel.Edit -> Unit
        PastPanel.Discard -> ConfirmDialog("Discard changes?", "Your saved workout will stay unchanged.", "Discard", { panel = PastPanel.Edit }, onDiscard)
        PastPanel.Times -> WorkoutTimeSheet(workout, prefs, "Done", { panel = PastPanel.Edit }) { set ->
            panel = PastPanel.Edit
            change { it.copy(startedAt = set.startedAt, finishedAt = set.finishedAt, pausedDurationMs = set.pausedDurationMs) }
        }
        PastPanel.Notes -> NoteDialog("Workout notes", workout.notes, { panel = PastPanel.Edit }, { notes ->
            if (change { it.copy(notes = notes) }) { panel = PastPanel.Edit; null } else DRAFT_FAILED
        })
        is PastPanel.RepsLeft -> RepsLeftSheet(open.label, workout.exercises.find { it.id == open.entryId }?.sets?.find { it.id == open.setId }?.rir, { panel = PastPanel.Edit }) { left ->
            entry(open.entryId) { it.copy(sets = it.sets.map { set -> if (set.id == open.setId) set.copy(rir = left) else set }) }
            panel = PastPanel.Edit
        }
        is PastPanel.Picker -> ModalBottomSheet(onDismissRequest = { panel = PastPanel.Edit }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = OF.background) {
            Box(Modifier.fillMaxHeight(.94f)) {
                val pick: (String) -> Unit = { id ->
                    // The library/detail owns this action boundary (and resets its in-flight latch).
                    failure = null
                    onChange { it.copy(exercises = it.exercises + SessionExercise(exerciseId = id)) }
                    panel = PastPanel.Edit
                }
                val exercise = open.guide?.let(byId::get)
                if (exercise != null) ExerciseDetail(exercise, data, vm, { panel = PastPanel.Picker() }, { pick(exercise.id) }, closeable = true)
                else ExerciseLibrary(catalog, data.favorites, { id -> runPersistenceAction { vm.commands.favorite(id) } }, onDetail = { panel = PastPanel.Picker(it) }, onPick = pick,
                    onBack = { panel = PastPanel.Edit }, onCustom = {}, picking = true, allowCustom = false)
            }
        }
    }
    // What was just added is what they want to see next.
    val exercises = remember { intArrayOf(workout.exercises.size) }
    LaunchedEffect(workout.exercises.size) {
        if (workout.exercises.size == exercises[0] + 1 && workout.exercises.last().sets.none { it.completed }) {
            snapshotFlow { list.layoutInfo.totalItemsCount }.first { it > workout.exercises.size + 1 }
            list.scrollToItem(workout.exercises.size)
        }
        exercises[0] = workout.exercises.size
    }
}

@Composable
private fun SavePill(text: String, loud: Boolean, ink: Color = MaterialTheme.colorScheme.onSurface, onClick: () -> Unit) {
    val press = remember { MutableInteractionSource() }
    Button(onClick, Modifier.heightIn(min = 48.dp).pressFeedback(press), interactionSource = press, shape = OF.action, contentPadding = PaddingValues(horizontal = 18.dp),
        colors = ButtonDefaults.buttonColors(containerColor = if (loud) MaterialTheme.colorScheme.primary else OF.elevated, contentColor = if (loud) MaterialTheme.colorScheme.onPrimary else ink)) { Text(text, maxLines = 1) }
}

/** "Set 2" becomes "set 2" in the middle of a sentence. */
private fun Workout.nameOf(value: EditedValue) = exercises.find { it.id == value.entryId }?.rowLabel(value.setId)?.replaceFirstChar { it.lowercase() }?.substringBefore(" Myo")?.substringBefore(" (") ?: "it"

private fun Workout.labelOf(entryId: String, setId: String, catalog: Map<String, Exercise>) = exercises.find { it.id == entryId }?.let { entry ->
    listOfNotNull(catalog[entry.exerciseId]?.title ?: entry.exerciseName, entry.rowLabel(setId)).joinToString(" · ")
}.orEmpty()

private sealed interface PastPanel : java.io.Serializable {
    data object Edit : PastPanel
    data object Discard : PastPanel
    data object Notes : PastPanel
    data object Times : PastPanel
    data class RepsLeft(val entryId: String, val setId: String, val label: String) : PastPanel
    data class Picker(val guide: String? = null) : PastPanel
}
