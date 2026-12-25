package org.openfactor.app

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import java.time.LocalDate

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PastWorkoutEditor(
    edit: PastWorkoutEdit, catalog: List<Exercise>, data: AppData, vm: WorkoutViewModel,
    onChange: ((Workout) -> Workout) -> Unit,
    onDiscard: () -> Unit,
    onSave: () -> String?,
    onSaved: () -> Unit,
) {
    val workout = edit.edited
    val prefs = data.preferences
    var panel by rememberSaveable(workout.id) { mutableStateOf<PastPanel>(PastPanel.Edit) }
    var saveError by remember { mutableStateOf<String?>(null) }
    var invalidInputs by remember { mutableStateOf<Map<PastField, Boolean>>(emptyMap()) }
    var date by rememberSaveable(workout.id) { mutableStateOf(workout.localDate().toString()) }
    val parsedDate = runCatching { LocalDate.parse(date) }.getOrNull()
    val setIds = workout.exercises.flatMapTo(HashSet()) { entry -> entry.sets.map { entry.id to it.id } }
    val error = workout.pastEditError(catalog, original = edit.original) ?: when {
        parsedDate == null -> "Enter a valid date."
        invalidInputs.any { (field, invalid) -> invalid && field.entry to field.set in setIds } -> "Check the highlighted set values."
        else -> null
    }
    fun leave() { if (edit.edited != edit.original) panel = PastPanel.Discard else onDiscard() }
    BackHandler { if (panel is PastPanel.Picker && (panel as PastPanel.Picker).guide != null) panel = PastPanel.Picker() else if (panel is PastPanel.Picker) panel = PastPanel.Edit else leave() }
    fun change(block: (Workout) -> Workout): Boolean {
        val saved = runPersistenceAction { saveError = null; onChange(block) }
        if (!saved) saveError = "Couldn't save the workout draft. Free up storage and try again."
        return saved
    }
    fun entry(id: String, block: (SessionExercise) -> SessionExercise) = change { w ->
        w.copy(exercises = w.exercises.map { if (it.id == id) block(it) else it })
    }
    Column(Modifier.fillMaxSize().imePadding()) {
        PageHeading("Edit workout", ::leave, actions = {
            TextButton({
                if (!runPersistenceAction {
                    saveError = onSave()
                    if (saveError == null) onSaved()
                }) saveError = "Couldn't save the workout. Free up storage and try again."
            }, enabled = error == null) { Text("Save") }
        })
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(18.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    InputField(workout.name, { name -> change { it.copy(name = name) } }, Modifier.fillMaxWidth(),
                        label = { Text("Workout name") }, singleLine = true, isError = workout.name.isBlank())
                    BodyDateField(date) { value ->
                        date = value
                        runCatching { LocalDate.parse(value) }.getOrNull()?.let { valid -> change { it.onDate(valid) } }
                    }
                }
            }
            items(workout.exercises, key = { it.id }) { session ->
                val exercise = catalog.find { it.id == session.exerciseId }
                val title = exercise?.title ?: session.exerciseName ?: "Exercise"
                val metrics = (edit.original.exercises.find { it.id == session.id } ?: session).metrics(exercise)
                var exercisePanel by remember { mutableStateOf(PastExercisePanel.NONE) }
                OpenRows(inset = 14.dp) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                            Box {
                                IconButton({ exercisePanel = PastExercisePanel.OPTIONS }) { Icon(Icons.Rounded.MoreVert, "Edit options for $title") }
                                DropdownMenu(exercisePanel == PastExercisePanel.OPTIONS, { exercisePanel = PastExercisePanel.NONE }) {
                                    DropdownMenuItem(text = { Text("Remove exercise") }, onClick = { exercisePanel = PastExercisePanel.REMOVE })
                                }
                            }
                        }
                        session.logicalSets().forEachIndexed { index, group ->
                            group.components.forEachIndexed { component, logs -> logs.forEach { log ->
                                val number = session.logicalSets().take(index + 1).count { it.root.warmup == group.root.warmup }
                                val label = listOfNotNull(if (log.warmup) "Warm-up $number" else "Set $number", log.side?.label,
                                    if (component > 0) "Myo $component" else if (log.kind != SetKind.STANDARD) log.kind.label else null).joinToString(" · ")
                                PastSetEditor(title, label, log, metrics, prefs, hasExtras = group.components.size > 1,
                                    onInvalid = { field, invalid -> invalidInputs = invalidInputs + (PastField(session.id, log.id, field) to invalid) },
                                    onChange = { next -> entry(session.id) { it.copy(sets = it.sets.map { s -> if (s.id == log.id) next else s }) } },
                                    onRemove = { entry(session.id) { it.withoutSet(log.id) } },
                                    onWarmup = {
                                        if (!log.warmup) {
                                            // Effort inputs disappear for the whole logical warmup, including both sides.
                                            invalidInputs = invalidInputs - group.logs.map { PastField(session.id, it.id, "RIR") }.toSet()
                                        }
                                        entry(session.id) { it.withWarmupToggled(log.id) }
                                    })
                            } }
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            QuietButton({ entry(session.id) { it.withNewSet(warmup = true) } }, Modifier.weight(1f)) { Text("Warmup") }
                            FilledTonalButton({ entry(session.id) { it.withNewSet() } }, Modifier.weight(1f)) { Text("Add set") }
                        }
                        if (session.notes.isNotBlank()) Text(session.notes, color = OF.muted)
                    }
                }
                if (exercisePanel == PastExercisePanel.REMOVE) ConfirmDialog("Remove exercise?", "This removes its sets from this edit. The saved workout changes only after Save.", "Remove", { exercisePanel = PastExercisePanel.NONE }) {
                    if (change { it.copy(exercises = it.exercises.filterNot { e -> e.id == session.id }).normalizeSupersets() })
                        exercisePanel = PastExercisePanel.NONE
                }
            }
            item { QuietButton({ panel = PastPanel.Picker() }, Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                Icon(Icons.Rounded.Add, null); Spacer(Modifier.width(8.dp)); Text("Add exercise")
            } }
            item { InputField(workout.notes, { notes -> change { it.copy(notes = notes) } }, Modifier.fillMaxWidth(), label = { Text("Workout notes") }) }
            if (saveError != null || error != null) item { Text(saveError ?: error.orEmpty(), color = MaterialTheme.colorScheme.error) }
        }
    }
    if (panel == PastPanel.Discard) ConfirmDialog("Discard changes?", "Your saved workout will stay unchanged.", "Discard", { panel = PastPanel.Edit }, onDiscard)
    if (panel is PastPanel.Picker) ModalBottomSheet(onDismissRequest = { panel = PastPanel.Edit }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = OF.background) {
        Box(Modifier.fillMaxHeight(.94f)) {
            val pick: (String) -> Unit = { id ->
                // The library/detail owns this action boundary (and resets its in-flight latch).
                saveError = null
                onChange { it.copy(exercises = it.exercises + SessionExercise(exerciseId = id)) }
                panel = PastPanel.Edit
            }
            val exercise = catalog.find { it.id == (panel as? PastPanel.Picker)?.guide }
            if (exercise != null) ExerciseDetail(exercise, data, vm, { panel = PastPanel.Picker() }, { pick(exercise.id) }, closeable = true)
            else ExerciseLibrary(catalog, data.favorites, { id -> runPersistenceAction { vm.commands.favorite(id) } }, onDetail = { panel = PastPanel.Picker(it) }, onPick = pick,
                onBack = { panel = PastPanel.Edit }, onCustom = {}, picking = true, allowCustom = false)
        }
    }
}

@Composable
private fun PastSetEditor(
    exercise: String, label: String, set: LoggedSet, metrics: List<SetMetric>, prefs: Preferences, hasExtras: Boolean,
    onInvalid: (String, Boolean) -> Unit,
    onChange: (LoggedSet) -> Unit, onRemove: () -> Unit, onWarmup: () -> Unit,
) {
    var setPanel by remember(set.id) { mutableStateOf(PastSetPanel.NONE) }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(label, Modifier.weight(1f), style = MaterialTheme.typography.labelLarge, color = OF.muted)
            Checkbox(set.completed, { checked -> onChange(set.copy(completed = checked)) },
                Modifier.semantics { contentDescription = "$exercise $label completed" })
            Box {
                IconButton({ setPanel = PastSetPanel.OPTIONS }) { Icon(Icons.Rounded.MoreVert, "Options for $exercise $label") }
                DropdownMenu(setPanel == PastSetPanel.OPTIONS, { setPanel = PastSetPanel.NONE }) {
                    DropdownMenuItem(text = { Text(if (set.warmup) "Mark as working set" else "Mark as warmup") }, onClick = {
                        setPanel = PastSetPanel.NONE
                        if (hasExtras) setPanel = PastSetPanel.WARMUP else onWarmup()
                    })
                    DropdownMenuItem(text = { Text(if (set.segmentOf != null) "Remove Myo component" else "Remove set group") }, onClick = { setPanel = PastSetPanel.NONE; onRemove() })
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            metrics.forEach { metric -> key(set.id, metric) {
                var text by rememberSavedText(set.id, metric, prefs.pounds, prefs.distanceImperial) { metric.display(set, prefs.pounds, prefs.distanceImperial) }
                // Partial reps have a field of their own here, so "8+3" is a mistake and not eight reps.
                fun read(value: String) = if (metric.isReps && value.hasPartials()) null else metric.parse(value, prefs.pounds, prefs.distanceImperial)
                val invalid = (text.isNotBlank() || set.completed) && read(text) == null
                SideEffect { onInvalid(metric.name, invalid) }
                InputField(text, { value ->
                    text = value
                    val parsed = read(value)
                    if (value.isBlank() || parsed != null) onChange(metric.update(set, parsed))
                },
                    Modifier.weight(1f).semantics { contentDescription = "Edit $exercise $label ${metric.catalogName}" },
                    label = { Text(metric.label(prefs.pounds, prefs.distanceImperial)) }, singleLine = true, isError = invalid,
                    keyboardOptions = KeyboardOptions(keyboardType = if (metric.isReps) KeyboardType.Number else KeyboardType.Decimal))
            } }
        }
        if (metrics.any { it.isReps }) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PastCountField("$exercise $label", "Partial reps", "partial reps", set.id, set.partialReps, 1..MAX_PARTIAL_REPS, Modifier.weight(1f), onInvalid) { onChange(set.copy(partialReps = it)) }
            if (!set.warmup) PastCountField("$exercise $label", "Reps left", "RIR", set.id, set.rir, 0..10, Modifier.weight(1f), onInvalid) { onChange(set.copy(rir = it)) }
        }
        HorizontalDivider(Modifier.padding(top = 8.dp), color = OF.line)
    }
    if (setPanel == PastSetPanel.WARMUP) ConfirmDialog(
        "Remove Myo components?", "Marking this set as a warmup removes its additional component values on both sides. The main set is kept. Saved history changes only after Save.",
        "Change set type", { setPanel = PastSetPanel.NONE }, { setPanel = PastSetPanel.NONE; onWarmup() },
    )
}

/** A count that may be left empty, saved only while it makes sense. */
@Composable
private fun PastCountField(
    row: String, label: String, name: String, setId: String, count: Int?, allowed: IntRange, modifier: Modifier,
    onInvalid: (String, Boolean) -> Unit, onCount: (Int?) -> Unit,
) {
    var text by rememberSavedText(setId, name, count) { count?.toString().orEmpty() }
    val invalid = text.isNotBlank() && text.toIntOrNull()?.let { it in allowed } != true
    SideEffect { onInvalid(name, invalid) }
    InputField(text, { value ->
        text = value
        val parsed = value.toIntOrNull()?.takeIf { it in allowed }
        if (value.isBlank() || parsed != null) onCount(parsed)
    }, modifier.semantics { contentDescription = "Edit $row $name" }, label = { Text(label) }, singleLine = true, isError = invalid,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
}

/** One value on this page. A set's id is its own only within its exercise. */
private data class PastField(val entry: String, val set: String, val name: String)

private sealed interface PastPanel : java.io.Serializable {
    data object Edit : PastPanel
    data object Discard : PastPanel
    data class Picker(val guide: String? = null) : PastPanel
}

private enum class PastExercisePanel { NONE, OPTIONS, REMOVE }

private enum class PastSetPanel { NONE, OPTIONS, WARMUP }
