package org.openfactor.app

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
internal fun SessionExerciseItem(
    data: AppData,
    workout: Workout,
    exercises: List<Exercise>,
    se: SessionExercise,
    vm: WorkoutViewModel,
    keypad: WorkoutKeypad?,
    modifier: Modifier = Modifier,
    onOpenGuidance: (String) -> Unit,
    onSwap: (String) -> Unit,
    onRate: (String) -> Unit,
    onSetRemoved: (SetRemovalUndo, String) -> Unit,
) {
    val focus = LocalFocusManager.current
    val haptics = LocalHapticFeedback.current
    val knownSets = remember(se.id) { se.sets.map { it.id }.toSet() }
    val e = remember(exercises, se.exerciseId) {
        exercises.find { it.id == se.exerciseId } ?: Exercise(se.exerciseId, "Exercise", "Other", "Other")
    }
    val metrics = remember(e) { e.loggingMetrics() }
    var remove by rememberSaveable(se.id) { mutableStateOf(false) }
    var exerciseMenu by remember { mutableStateOf(false) }
    // Saveable, so a half-written note's dialog comes back after rotation or process death.
    var exerciseNotes by rememberSaveable(se.id) { mutableStateOf(false) }
    var templateNote by rememberSaveable(se.id) { mutableStateOf(false) }
    val sourceRoutine = data.routines.find { it.id == workout.routineId }?.takeIf { se.exerciseId in it.exerciseIds }
    val lastNote = remember(data.history, se.exerciseId, workout.id) { lastExerciseNote(data.history, se.exerciseId, workout.id) }
    // Last time's logs, paired row by row: shown as hints in empty fields, never copied in.
    // The nth entry of an exercise today pairs with the nth entry of it last time.
    val occurrence = workout.exercises.asSequence().filter { it.exerciseId == se.exerciseId }.indexOfFirst { it.id == se.id }.coerceAtLeast(0)
    val previous = remember(data.history, se.exerciseId, workout.id, occurrence) {
        previousPerformance(data.history, se.exerciseId, workout.id, occurrence)
    }
    val previousBySet = remember(previous, se.sets) { se.previousValues(previous) }
    val moreLoadCue = remember(previous, previousBySet, se.sets) { se.showsMoreLoadCue(previous, previousBySet) }
    var plateCalculator by rememberSaveable(se.id) { mutableStateOf(false) }
    var superset by rememberSaveable(se.id) { mutableStateOf(false) }
    var mergeSides by rememberSaveable(se.id) { mutableStateOf(false) }
    val logicalSets = remember(se) { se.logicalSets() }
    SideEffect { keypad?.order(logicalSets, metrics) }
    var targets by rememberSaveable(se.id) { mutableStateOf(false) }
    val showTargets = se.sets.any { it.targetRepsMin != null || it.targetRepsMax != null || it.targetRir != null }
    Surface(color = OF.background, modifier = modifier) {
        Column {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ExerciseImage(e, Modifier.size(42.dp, 54.dp))
                Text(e.title, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge,
                    maxLines = 3, overflow = TextOverflow.Ellipsis)
                TextButton({ focus.clearFocus(); onOpenGuidance(e.id) }) {
                    Text("Guide")
                }
                Box {
                    IconButton({ exerciseMenu = true }) { Icon(Icons.Rounded.MoreVert, "Exercise options for ${e.title}") }
                    DropdownMenu(exerciseMenu, { exerciseMenu = false }) {
                        DropdownMenuItem(text = { Text("Exercise guide") }, onClick = { exerciseMenu = false; focus.clearFocus(); onOpenGuidance(e.id) })
                        DropdownMenuItem(text = { Text("Swap exercise…") }, onClick = { exerciseMenu = false; focus.clearFocus(); onSwap(se.id) })
                        DropdownMenuItem(text = { Text("Targets & rest") }, onClick = { exerciseMenu = false; targets = true })
                        if (e.usesLoadedBar()) DropdownMenuItem(text = { Text("Plate calculator") }, onClick = { exerciseMenu = false; focus.clearFocus(); plateCalculator = true })
                        if (metrics.any { it.isReps }) DropdownMenuItem(
                            text = { Text(if (data.preferences.rateEffortAfterExercise) "Turn off effort prompt" else "Ask effort after exercise") },
                            onClick = { exerciseMenu = false; runPersistenceAction { vm.commands.settings { it.copy(rateEffortAfterExercise = !it.rateEffortAfterExercise) } } },
                        )
                        DropdownMenuItem(text = { Text("Exercise notes") }, onClick = { exerciseMenu = false; exerciseNotes = true })
                        if (sourceRoutine != null) DropdownMenuItem(text = { Text("Template note") }, onClick = { exerciseMenu = false; templateNote = true })
                        DropdownMenuItem(text = { Text(if (se.sets.any { it.side != null }) "Use left logs only…" else "Log left and right separately") }, onClick = {
                            exerciseMenu = false
                            if (se.sets.any { it.side != null }) mergeSides = true else runPersistenceAction { vm.commands.splitSides(se.id) }
                        }, enabled = se.sets.isNotEmpty())
                        DropdownMenuItem(text = { Text("Create superset…") }, enabled = workout.exercises.size > 1, onClick = { exerciseMenu = false; superset = true })
                        if (se.supersetId != null) DropdownMenuItem(text = { Text("Leave superset") }, onClick = { exerciseMenu = false; runPersistenceAction { vm.commands.leaveSuperset(se.id) } })
                        DropdownMenuItem(text = { Text("Move earlier") }, enabled = workout.exercises.first().id != se.id, onClick = { exerciseMenu = false; runPersistenceAction { vm.commands.moveSessionExercise(se.id, -1) } })
                        DropdownMenuItem(text = { Text("Move later") }, enabled = workout.exercises.last().id != se.id, onClick = { exerciseMenu = false; runPersistenceAction { vm.commands.moveSessionExercise(se.id, 1) } })
                        DropdownMenuItem(text = { Text("Remove Exercise") }, onClick = { exerciseMenu = false; remove = true })
                    }
                }
            }
            if (se.supersetId != null) Text(
                "Superset · " + workout.exercises.filter { it.supersetId == se.supersetId }
                    .joinToString(" + ") { entry -> exercises.find { it.id == entry.exerciseId }?.title ?: "Exercise" },
                Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodySmall, color = OF.muted,
            )
            ExerciseNotes(
                se, pinned = data.exerciseDefaults[e.id]?.note.orEmpty(), templateName = sourceRoutine?.name,
                templateNote = sourceRoutine?.prescriptions?.find { it.exerciseId == se.exerciseId }?.note.orEmpty(),
                last = lastNote, onEditSession = { exerciseNotes = true }, onEditTemplate = { templateNote = true },
                onDismissLast = { runPersistenceAction { vm.commands.dismissLastNote(se.id) } },
            )
            if (moreLoadCue) Text(
                "Last time every set reached the top of its rep range. Consider adding weight.",
                Modifier.padding(top = 8.dp).testTag("progression-cue-${se.id}"),
                style = MaterialTheme.typography.bodySmall, color = OF.muted,
            )
            if (targets)
                WorkoutTargetsDialog(se, workout.targetRirLimit, { targets = false }) { values, rest ->
                    vm.commands.saveExerciseTargets(se.id, values, rest)
                    targets = false
                }
            Row(
                Modifier.fillMaxWidth().padding(bottom = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Set", Modifier.width(40.dp), color = OF.muted, fontSize = 12.sp)
                if (showTargets) Text("Target", Modifier.width(48.dp), color = OF.muted, fontSize = 12.sp)
                metrics.forEach { metric ->
                    Text(metric.label(data.preferences.pounds, data.preferences.distanceImperial), Modifier.weight(if (metric.isLoad) 1.3f else 1f), color = OF.muted, fontSize = 12.sp, textAlign = TextAlign.Center)
                }
                Spacer(Modifier.width(48.dp))
            }
            Column(Modifier.settleSize()) {
            logicalSets.forEachIndexed { index, group ->
                group.components.forEachIndexed { componentIndex, logs ->
                    if (group.root.kind != SetKind.STANDARD || logs.size > 1) Text(
                        if (componentIndex == 0) "${if (group.root.warmup) "Warm-up" else "Set ${logicalSets.take(index + 1).count { !it.root.warmup }}"} · ${group.root.kind.label}"
                        else "Myo component $componentIndex", Modifier.padding(top = 10.dp), color = OF.muted,
                        style = MaterialTheme.typography.labelMedium,
                    )
                    logs.forEach { s -> key(s.id) { Box(Modifier.arrival(s.id !in knownSets)) {
                        // Callbacks capture ids, not the per-edit workout/exercise copies, so
                        // editing one row leaves the other rows' parameters equal and skippable.
                        val seId = se.id
                        val workoutId = workout.id
                        val setId = s.id
                        val displayNumber = logicalSets.take(index + 1).count { it.root.warmup == group.root.warmup }
                        val removedLabel = when {
                            componentIndex > 0 -> "Myo component $componentIndex"
                            group.root.warmup -> "Warm-up $displayNumber"
                            else -> "Set $displayNumber"
                        }
                        SetRow(
                            index, s, data.preferences, metrics,
                            exerciseName = e.title + (s.side?.let { " ${it.label.lowercase()}" } ?: "") +
                                (if (componentIndex > 0) " Myo component $componentIndex" else ""),
                            onChange = { changed -> runPersistenceAction { vm.commands.editSet(seId, setId) { changed } } },
                            onComplete = { runPersistenceAction {
                                if (keypad?.logging != true) focus.clearFocus()
                                val before = vm.data.value.active?.takeIf { it.id == workoutId }
                                    ?.exercises?.find { it.id == seId }?.sets?.find { it.id == setId }
                                vm.commands.toggleSetCompletion(seId, setId)
                                val after = vm.data.value.active?.takeIf { it.id == workoutId }
                                    ?.exercises?.find { it.id == seId }?.sets?.find { it.id == setId }
                                // Acknowledge a committed log, never undo, validation or restoration.
                                if (before?.completed == false && after?.completed == true)
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            } },
                            onRemove = { runPersistenceAction { vm.commands.removeSet(seId, setId) } },
                            onDelete = { runPersistenceAction { vm.commands.removeSetWithUndo(seId, setId)?.let { onSetRemoved(it, removedLabel) } } },
                            onKind = { kind, isWarmup -> runPersistenceAction { vm.commands.setKind(seId, setId, kind, isWarmup) } },
                            hasExtras = group.components.size > 1,
                            showTargets = showTargets,
                            displayNumber = displayNumber,
                            keypad = keypad,
                            previous = previousBySet[s.id],
                        )
                    } } }
                }
                if (group.root.kind == SetKind.MYO && !group.root.warmup) TextButton({ runPersistenceAction { vm.commands.addMyoComponent(se.id, group.root.id) } }) {
                    Icon(Icons.Rounded.Add, null, Modifier.size(18.dp))
                    Text("Add Myo component", Modifier.padding(start = 6.dp))
                }
            }
            }
            if (se.sets.any { it.needsCorrection(metrics) }) se.setCorrections(metrics, e.title).forEach { correction ->
                Text(
                    correction.message, Modifier.padding(top = 8.dp).testTag("set-correction-${correction.setId}"),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error,
                )
            }
            if (se.sets.any { !it.completed }) {
                val canLogAll = se.canLogAllSets(metrics)
                PrimaryAction(
                    "Log all sets",
                    { runPersistenceAction {
                        focus.clearFocus()
                        val before = vm.data.value.active?.takeIf { it.id == workout.id }
                            ?.exercises?.find { it.id == se.id }
                        val pending = before?.sets?.filterNot { it.completed }?.map { it.id }.orEmpty()
                        vm.commands.logAllSets(se.id)
                        val after = vm.data.value.active?.takeIf { it.id == workout.id }
                            ?.exercises?.find { it.id == se.id }
                        if (pending.isNotEmpty() && after != null && pending.all { id -> after.sets.any { it.id == id && it.completed } })
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    } },
                    Modifier.padding(top = 16.dp),
                    enabled = canLogAll,
                    icon = Icons.Rounded.DoneAll,
                )
                if (!canLogAll) Text(
                    "Enter valid values for every set.",
                    Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodySmall, color = OF.muted,
                )
            } else se.lastEffortSet(metrics)?.let { last ->
                TextButton(
                    { focus.clearFocus(); onRate(se.id) },
                    Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(top = 8.dp),
                ) {
                    Text(last.rir?.let { "Last set · $it RIR" } ?: "Rate last set")
                    Spacer(Modifier.width(6.dp))
                    Icon(Icons.Rounded.Edit, null, Modifier.size(16.dp))
                }
            }
            // Moving on is the most common navigation between sets; it goes through selectExercise.
            val done = se.workoutExerciseProgress().done
            val doneOnArrival = remember(se.id) { done }
            if (done) workout.upNextExercise(se.id)?.let { next ->
                NextExerciseAction(
                    next, exercises.find { it.id == next.exerciseId }, fresh = !doneOnArrival,
                    onClick = { focus.clearFocus(); runPersistenceAction { vm.commands.selectExercise(next.id) } },
                    modifier = Modifier.padding(top = 12.dp),
                )
            }
            Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                val warmupPress = remember { MutableInteractionSource() }
                val addPress = remember { MutableInteractionSource() }
                OutlinedButton({ focus.clearFocus(); runPersistenceAction { vm.commands.addWarmupSet(se.id) } },
                    Modifier.weight(1f).heightIn(min = 48.dp).pressFeedback(warmupPress), interactionSource = warmupPress) {
                    Icon(Icons.Rounded.Add, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Warmup")
                }
                FilledTonalButton({ focus.clearFocus(); runPersistenceAction { vm.commands.addSet(se.id) } },
                    Modifier.weight(1f).heightIn(min = 48.dp).pressFeedback(addPress), interactionSource = addPress) {
                    Icon(Icons.Rounded.Add, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Add set")
                }
            }
        }
    }
    // Starts empty: last time's note is a reference, not today's words to re-save.
    if (exerciseNotes) NoteDialog("Exercise notes", se.notes, { exerciseNotes = false }, {
        vm.commands.exerciseNotes(se.id, it)
        exerciseNotes = false
        null
    }, placeholder = lastNote?.takeIf { se.notes.isBlank() }?.text,
        supporting = lastNote?.takeIf { se.notes.isBlank() }?.let { "Starts empty. Last time's note stays with that workout." })
    if (templateNote && sourceRoutine != null) NoteDialog("Template note",
        sourceRoutine.prescriptions.find { it.exerciseId == se.exerciseId }?.note.orEmpty(), { templateNote = false }, {
            vm.commands.saveTemplateNote(sourceRoutine.id, se.exerciseId, it).also { error -> if (error == null) templateNote = false }
        }, supporting = "Saved to ${sourceRoutine.name}; shows each time you start it.", limit = TEMPLATE_NOTE_LIMIT)
    if (plateCalculator) PlateCalculatorSheet(
        initialKg = se.sets.firstOrNull { !it.completed && !it.warmup && (it.weightKg ?: 0.0) > 0 }?.weightKg
            ?: se.sets.firstOrNull { !it.completed && !it.warmup }?.let { previousBySet[it.id]?.weightKg }
            ?: se.sets.lastOrNull { it.completed && !it.warmup }?.weightKg,
        pounds = data.preferences.pounds,
        onDismiss = { plateCalculator = false },
    )
    if (superset) SupersetDialog(workout, se.id, exercises, { superset = false }) { ids ->
        vm.commands.groupSuperset(ids)
        superset = false
    }
    if (mergeSides) ConfirmDialog("Use left logs only?", "Right-side values and completion will be removed. Left-side values stay unchanged.", "Keep left logs", { mergeSides = false }) {
        runPersistenceAction {
            vm.commands.keepLeftSide(se.id)
            mergeSides = false
        }
    }
    if (remove) {
        ConfirmDialog(
            "Remove ${e.name}?",
            "Its sets will be removed from this workout.",
            "Remove",
            { remove = false },
            {
                runPersistenceAction {
                    vm.commands.removeExercise(se.id)
                    remove = false
                }
            },
        )
    }
}
