package org.openfactor.app

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalFocusManager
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
    onFinish: () -> Unit,
    onSetRemoved: (SetRemovalUndo, String) -> Unit,
) {
    val focus = LocalFocusManager.current
    val feel = LocalFeel.current
    val knownSets = remember(se.id) { se.sets.map { it.id }.toSet() }
    val e = remember(exercises, se.exerciseId, se.exerciseName, se.fallbackMetrics) {
        exercises.find { it.id == se.exerciseId } ?: Exercise(se.exerciseId, se.exerciseName ?: "Exercise", "Other", "Other",
            properties = mapOf("Metrics" to se.metrics(null).joinToString { it.catalogName }))
    }
    val metrics = remember(e) { e.loggingMetrics() }
    var panel by rememberSaveable(se.id) { mutableStateOf(ExercisePanel.NONE) }
    // Saveable, so a half-written note's dialog comes back after rotation or process death.
    val sourceRoutine = data.routines.find { it.id == workout.routineId }?.takeIf { se.exerciseId in it.exerciseIds }
    val lastNote = remember(data.history, se.exerciseId, workout.id) { lastExerciseNote(data.history, se.exerciseId, workout.id) }
    // Last time's logs, paired row by row: shown as hints in empty fields. Only the row's own ✓ accepts them.
    // The nth entry of an exercise today pairs with the nth entry of it last time.
    val occurrence = workout.exercises.asSequence().filter { it.exerciseId == se.exerciseId }.indexOfFirst { it.id == se.id }.coerceAtLeast(0)
    val previous = remember(data.history, se.exerciseId, workout.id, occurrence) {
        previousPerformance(data.history, se.exerciseId, workout.id, occurrence)
    }
    val previousBySet = remember(previous, se.sets) { se.previousValues(previous) }
    val moreLoadCue = remember(previous, previousBySet, se.sets) { se.showsMoreLoadCue(previous, previousBySet) }
    val logicalSets = remember(se) { se.logicalSets() }
    SideEffect { keypad?.order(logicalSets, metrics) }
    val showTargets = se.sets.any { it.targetRepsMin != null || it.targetRepsMax != null || it.targetRir != null }
    Box(modifier) {
        Column {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ExerciseImage(e, Modifier.size(44.dp, 56.dp).clip(OF.field))
                Text(e.title, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge,
                    maxLines = 3, overflow = TextOverflow.Ellipsis)
                TextButton({ focus.clearFocus(); onOpenGuidance(e.id) }, contentPadding = PaddingValues(horizontal = 6.dp)) {
                    Text("Guide")
                }
                Box {
                    IconButton({ panel = ExercisePanel.MENU }) { Icon(Icons.Rounded.MoreVert, "Exercise options for ${e.title}") }
                    DropdownMenu(panel == ExercisePanel.MENU, { panel = ExercisePanel.NONE }) {
                        DropdownMenuItem(text = { Text("Exercise guide") }, onClick = { panel = ExercisePanel.NONE; focus.clearFocus(); onOpenGuidance(e.id) })
                        DropdownMenuItem(text = { Text("Swap exercise…") }, onClick = { panel = ExercisePanel.NONE; focus.clearFocus(); onSwap(se.id) })
                        DropdownMenuItem(text = { Text("Targets & rest") }, onClick = { panel = ExercisePanel.TARGETS })
                        if (e.usesLoadedBar()) DropdownMenuItem(text = { Text("Plate calculator") }, onClick = { panel = ExercisePanel.NONE; focus.clearFocus(); panel = ExercisePanel.PLATES })
                        if (metrics.any { it.isReps }) DropdownMenuItem(
                            text = { Text(if (data.preferences.rateEffortAfterExercise) "Turn off effort prompt" else "Ask effort after exercise") },
                            onClick = { panel = ExercisePanel.NONE; runPersistenceAction { vm.commands.settings { it.copy(rateEffortAfterExercise = !it.rateEffortAfterExercise) } } },
                        )
                        DropdownMenuItem(text = { Text("Exercise notes") }, onClick = { panel = ExercisePanel.NOTES })
                        if (sourceRoutine != null) DropdownMenuItem(text = { Text("Template note") }, onClick = { panel = ExercisePanel.TEMPLATE_NOTE })
                        DropdownMenuItem(text = { Text(if (se.sets.any { it.side != null }) "Use left logs only…" else "Log left and right separately") }, onClick = {
                            panel = ExercisePanel.NONE
                            if (se.sets.any { it.side != null }) panel = ExercisePanel.MERGE else runPersistenceAction { vm.commands.splitSides(se.id) }
                        }, enabled = se.sets.isNotEmpty())
                        DropdownMenuItem(text = { Text("Create superset…") }, enabled = workout.exercises.size > 1, onClick = { panel = ExercisePanel.SUPERSET })
                        if (se.supersetId != null) DropdownMenuItem(text = { Text("Leave superset") }, onClick = { panel = ExercisePanel.NONE; runPersistenceAction { vm.commands.leaveSuperset(se.id) } })
                        DropdownMenuItem(text = { Text("Move earlier") }, enabled = workout.exercises.first().id != se.id, onClick = { panel = ExercisePanel.NONE; runPersistenceAction { vm.commands.moveSessionExercise(se.id, -1) } })
                        DropdownMenuItem(text = { Text("Move later") }, enabled = workout.exercises.last().id != se.id, onClick = { panel = ExercisePanel.NONE; runPersistenceAction { vm.commands.moveSessionExercise(se.id, 1) } })
                        DropdownMenuItem(text = { Text("Remove exercise") }, onClick = { panel = ExercisePanel.REMOVE })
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
                last = lastNote, onEditSession = { panel = ExercisePanel.NOTES }, onEditTemplate = { panel = ExercisePanel.TEMPLATE_NOTE },
                onDismissLast = { runPersistenceAction { vm.commands.dismissLastNote(se.id) } },
            )
            if (moreLoadCue) Text(
                "Last time every set reached the top of its rep range. Consider adding weight.",
                Modifier.padding(top = 8.dp).testTag("progression-cue-${se.id}"),
                style = MaterialTheme.typography.bodySmall, color = OF.muted,
            )
            if (panel == ExercisePanel.TARGETS)
                WorkoutTargetsDialog(se, workout.targetRirLimit, { panel = ExercisePanel.NONE }) { values, rest ->
                    vm.commands.saveExerciseTargets(se.id, values, rest)
                    panel = ExercisePanel.NONE
                }
            Row(
                Modifier.fillMaxWidth().padding(bottom = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Set", Modifier.width(40.dp), color = OF.muted, fontSize = 12.sp)
                if (showTargets) Text("Target", Modifier.width(48.dp), color = OF.muted, fontSize = 12.sp, maxLines = 1, softWrap = false)
                metrics.forEach { metric ->
                    Text(metric.label(data.preferences.pounds, data.preferences.distanceImperial), Modifier.weight(if (metric.isLoad) 1.3f else 1f), color = OF.muted, fontSize = 12.sp, textAlign = TextAlign.Center)
                }
                Spacer(Modifier.width(48.dp))
            }
            // Past the page margin before anything clips, so a logged set is a stripe across the whole screen.
            Column(Modifier.bleed().settleSize()) {
            logicalSets.forEachIndexed { index, group ->
                group.components.forEachIndexed { componentIndex, logs ->
                    if (group.root.kind != SetKind.STANDARD || logs.size > 1) Text(
                        if (componentIndex == 0) "${if (group.root.warmup) "Warm-up" else "Set ${logicalSets.take(index + 1).count { !it.root.warmup }}"} · ${group.root.kind.label}"
                        else "Myo component $componentIndex", Modifier.padding(top = 10.dp, start = Gutter), color = OF.muted,
                        style = MaterialTheme.typography.labelMedium,
                    )
                    logs.forEach { s -> key(s.id) { Box(Modifier.arrival(s.id !in knownSets)) {
                        // Callbacks capture ids, not the per-edit workout/exercise copies, so
                        // editing one row leaves the other rows' parameters equal and skippable.
                        val seId = se.id
                        val workoutId = workout.id
                        val setId = s.id
                        val lastTime = previousBySet[s.id]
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
                            onComplete = {
                                var result = SetCommit.REJECTED
                                runPersistenceAction {
                                    result = vm.commands.commitSet(workoutId, seId, setId, s.completed, lastTime)
                                }
                                if (result != SetCommit.REJECTED && keypad?.logging != true) focus.clearFocus()
                                if (result == SetCommit.LOGGED) feel.play(Touch.LOGGED)
                                result != SetCommit.REJECTED
                            },
                            onDelete = {
                                var removed: SetRemovalUndo? = null
                                runPersistenceAction { removed = vm.commands.removeSetWithUndo(seId, setId) }
                                removed?.let { onSetRemoved(it, removedLabel) }
                                removed != null
                            },
                            onKind = { kind, isWarmup -> runPersistenceAction { vm.commands.setKind(seId, setId, kind, isWarmup) } },
                            hasExtras = group.components.size > 1,
                            showTargets = showTargets,
                            displayNumber = displayNumber,
                            keypad = keypad,
                            previous = lastTime,
                        )
                    } } }
                }
                if (group.root.kind == SetKind.MYO && !group.root.warmup) TextButton({ runPersistenceAction { vm.commands.addMyoComponent(se.id, group.root.id) } }, Modifier.padding(horizontal = Gutter)) {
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
            if (se.sets.all { it.completed }) se.lastEffortSet(metrics)?.let { last ->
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
            val next = if (done) workout.upNextExercise(se.id) else null
            if (next != null) NextExerciseAction(
                next, exercises.find { it.id == next.exerciseId }, fresh = !doneOnArrival,
                onClick = { focus.clearFocus(); runPersistenceAction { vm.commands.selectExercise(next.id) } },
                modifier = Modifier.padding(top = 12.dp),
            )
            // Nothing left anywhere: the one thing to do is finish, so it comes to the thumb.
            else if (done) PrimaryAction("Finish workout", { focus.clearFocus(); onFinish() },
                Modifier.padding(top = 12.dp).arrival(!doneOnArrival), icon = Icons.Rounded.Check)
            // Logging happens on the rows. These only shape the list, so none of them is loud.
            Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                QuietAction("Warmup", Icons.Rounded.Add, { focus.clearFocus(); runPersistenceAction { vm.commands.addWarmupSet(se.id) } }, Modifier.weight(1f))
                QuietAction("Add set", Icons.Rounded.Add, { focus.clearFocus(); runPersistenceAction { vm.commands.addSet(se.id) } }, Modifier.weight(1f))
            }
            // Offered once every row holds a value; until then each row's own ✓ is the way.
            if (se.canLogAllSets(metrics)) {
                TextButton(
                    { runPersistenceAction {
                        focus.clearFocus()
                        val before = vm.data.value.active?.takeIf { it.id == workout.id }
                            ?.exercises?.find { it.id == se.id }
                        val pending = before?.sets?.filterNot { it.completed }?.map { it.id }.orEmpty()
                        vm.commands.logAllSets(se.id)
                        val after = vm.data.value.active?.takeIf { it.id == workout.id }
                            ?.exercises?.find { it.id == se.id }
                        if (pending.isNotEmpty() && after != null && pending.all { id -> after.sets.any { it.id == id && it.completed } })
                            feel.play(Touch.LOGGED)
                    } },
                    Modifier.fillMaxWidth().padding(top = 6.dp).heightIn(min = 48.dp),
                ) {
                    Icon(Icons.Rounded.DoneAll, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Log all sets")
                }
            }
        }
    }
    // Starts empty: last time's note is a reference, not today's words to re-save.
    if (panel == ExercisePanel.NOTES) NoteDialog("Exercise notes", se.notes, { panel = ExercisePanel.NONE }, {
        vm.commands.exerciseNotes(se.id, it)
        panel = ExercisePanel.NONE
        null
    }, placeholder = lastNote?.takeIf { se.notes.isBlank() }?.text,
        supporting = lastNote?.takeIf { se.notes.isBlank() }?.let { "Starts empty. Last time's note stays with that workout." })
    if (panel == ExercisePanel.TEMPLATE_NOTE && sourceRoutine != null) NoteDialog("Template note",
        sourceRoutine.prescriptions.find { it.exerciseId == se.exerciseId }?.note.orEmpty(), { panel = ExercisePanel.NONE }, {
            vm.commands.saveTemplateNote(sourceRoutine.id, se.exerciseId, it).also { error -> if (error == null) panel = ExercisePanel.NONE }
        }, supporting = "Saved to ${sourceRoutine.name}; shows each time you start it.", limit = TEMPLATE_NOTE_LIMIT)
    if (panel == ExercisePanel.PLATES) PlateCalculatorSheet(
        initialKg = se.sets.firstOrNull { !it.completed && !it.warmup && (it.weightKg ?: 0.0) > 0 }?.weightKg
            ?: se.sets.firstOrNull { !it.completed && !it.warmup }?.let { previousBySet[it.id]?.weightKg }
            ?: se.sets.lastOrNull { it.completed && !it.warmup }?.weightKg,
        pounds = data.preferences.pounds,
        onDismiss = { panel = ExercisePanel.NONE },
    )
    if (panel == ExercisePanel.SUPERSET) SupersetDialog(workout, se.id, exercises, { panel = ExercisePanel.NONE }) { ids ->
        vm.commands.groupSuperset(ids)
        panel = ExercisePanel.NONE
    }
    if (panel == ExercisePanel.MERGE) ConfirmDialog("Use left logs only?", "Right-side values and completion will be removed. Left-side values stay unchanged.", "Keep left logs", { panel = ExercisePanel.NONE }) {
        runPersistenceAction {
            vm.commands.keepLeftSide(se.id)
            panel = ExercisePanel.NONE
        }
    }
    if (panel == ExercisePanel.REMOVE) {
        ConfirmDialog(
            "Remove ${e.name}?",
            "Its sets will be removed from this workout.",
            "Remove",
            { panel = ExercisePanel.NONE },
            {
                runPersistenceAction {
                    vm.commands.removeExercise(se.id)
                    panel = ExercisePanel.NONE
                }
            },
        )
    }
}

private enum class ExercisePanel { NONE, REMOVE, MENU, NOTES, TEMPLATE_NOTE, PLATES, SUPERSET, MERGE, TARGETS }
