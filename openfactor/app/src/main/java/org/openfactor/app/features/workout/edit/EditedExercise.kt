package org.openfactor.app

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/** What one exercise of the draft can do. Each takes effect at once, on the draft only. */
internal class EditedExerciseActions(
    val onEntry: ((SessionExercise) -> SessionExercise) -> Boolean,
    /** Taken away, with a word for what it was. */
    val onRemoveSet: (setId: String, label: String) -> Boolean,
    val onRemove: () -> Unit,
    val onUnread: (EditedValue, Boolean) -> Unit,
    val onRepsLeft: (setId: String, label: String) -> Unit,
    val onGoTo: (EditedValue) -> Unit,
)

/** One set and everything the page calls it. */
private class NamedSet(val log: LoggedSet, val group: LogicalSet, val label: String, val mark: String, val heading: String?)

private fun SessionExercise.named(): List<NamedSet> {
    val groups = logicalSets()
    return groups.flatMapIndexed { index, group ->
        val number = groups.take(index + 1).count { it.root.warmup == group.root.warmup }
        val name = if (group.root.warmup) "Warm-up $number" else "Set $number"
        group.components.flatMapIndexed { part, logs -> logs.mapIndexed { side, log ->
            val kind = log.kind.label.takeIf { log.kind != SetKind.STANDARD }
            NamedSet(log, group, listOfNotNull(name, log.side?.label, if (part > 0) "Myo $part" else kind).joinToString(" · "),
                log.side?.label?.take(1) ?: if (part > 0) "+" else if (log.warmup) "W" else "$number",
                when {
                    side > 0 -> null
                    part > 0 -> "Myo $part".takeIf { log.side != null }
                    kind != null || log.side != null -> listOfNotNull(name, kind).joinToString(" · ")
                    else -> null
                })
        } }
    }
}

@Composable
internal fun EditedExercise(
    entry: SessionExercise, saved: SessionExercise?, exercise: Exercise?, metrics: List<SetMetric>, prefs: Preferences,
    keypad: WorkoutKeypad?, fields: EditedFields, actions: EditedExerciseActions,
) {
    val title = exercise?.title ?: entry.exerciseName ?: "Exercise"
    var panel by rememberSaveable(entry.id) { mutableStateOf(EditedExercisePanel.NONE) }
    // What sets were rated before they were called a failure, in case they were not one.
    var ratings by rememberSaveable(entry.id) { mutableStateOf(HashMap<String, Int?>()) }
    val rows = remember(entry) { entry.named() }
    val before = remember(saved) { saved?.sets.orEmpty().associateBy { it.id } }
    // The column is there for whoever rates their sets, and for nobody else.
    val rir = entry.sets.any { it.rir != null }
    fun add(warmup: Boolean = false) {
        val known = entry.sets.mapTo(HashSet()) { it.id }
        var added: LoggedSet? = null
        if (actions.onEntry { now -> now.withForgottenSet(metrics, warmup).also { next -> added = next.sets.firstOrNull { it.id !in known } } })
            added?.let { set -> metrics.firstOrNull()?.let { actions.onGoTo(EditedValue(entry.id, set.id, it)) } }
    }
    Column {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (exercise != null) ExerciseImage(exercise, Modifier.size(44.dp, 56.dp).clip(OF.field))
            Column(Modifier.weight(1f)) {
                Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge, maxLines = 3, overflow = TextOverflow.Ellipsis)
                if (entry.supersetId != null) Text("Superset", color = OF.muted, style = MaterialTheme.typography.labelMedium)
            }
            Box {
                IconButton({ panel = EditedExercisePanel.MENU }) { Icon(Icons.Rounded.MoreVert, "Edit options for $title", tint = OF.muted) }
                DropdownMenu(panel == EditedExercisePanel.MENU, { panel = EditedExercisePanel.NONE }) {
                    DropdownMenuItem(text = { Text("Add warm-up") }, onClick = { panel = EditedExercisePanel.NONE; add(warmup = true) })
                    DropdownMenuItem(text = { Text("Exercise notes") }, onClick = { panel = EditedExercisePanel.NOTES })
                    DropdownMenuItem(text = { Text("Remove exercise") }, onClick = { panel = EditedExercisePanel.NONE; actions.onRemove() })
                }
            }
        }
        if (entry.notes.isNotBlank()) Text(entry.notes, Modifier.fillMaxWidth().clip(OF.field)
            .clickable(onClickLabel = "Edit exercise notes", role = Role.Button) { panel = EditedExercisePanel.NOTES }.padding(vertical = 8.dp), color = OF.muted, style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.height(8.dp))
        if (rows.isNotEmpty()) SetColumns(metrics, prefs, rir = rir)
        Column(Modifier.bleed()) {
            rows.forEachIndexed { index, row -> key(row.log.id) {
                val set = row.log
                row.heading?.let { Text(it, Modifier.padding(start = Gutter, top = 8.dp), color = OF.muted, style = MaterialTheme.typography.labelMedium) }
                EditedSetRow(entry.id, set, before[set.id], metrics, prefs, "$title ${row.label}", row.mark, rir, row.group.components.size > 1, keypad,
                    next = metrics.firstOrNull()?.let { first -> rows.getOrNull(index + 1)?.let { EditedValue(entry.id, it.log.id, first) } },
                    fields = fields,
                    actions = EditedSetActions(
                        onChange = { change -> actions.onEntry { now -> now.copy(sets = now.sets.map { if (it.id == set.id) change(it) else it }) } },
                        onUnread = { metric, unread -> actions.onUnread(EditedValue(entry.id, set.id, metric), unread) },
                        onRemove = { actions.onRemoveSet(set.id, row.label) },
                        onKind = { kind, warmup -> actions.onEntry { now ->
                            if (kind == SetKind.FAILURE) ratings = HashMap(ratings).apply { now.sets.forEach { if (it.kind != SetKind.FAILURE) put(it.id, it.rir) } }
                            now.withCorrectedKind(set.id, kind, warmup, saved, ratings)
                        } },
                        onRepsLeft = { actions.onRepsLeft(set.id, "$title · ${row.label}") },
                        onMissing = { actions.onGoTo(EditedValue(entry.id, set.id, it)) },
                    ))
                if (row.group.root.kind == SetKind.MYO && row.group.logs.last().id == set.id)
                    QuietLine("Add Myo component", Icons.Rounded.Add) { actions.onEntry { it.withMyoComponent(row.group.root.id) } }
            } }
            QuietLine("Add set", Icons.Rounded.Add) { add() }
        }
    }
    if (panel == EditedExercisePanel.NOTES) NoteDialog("Exercise notes", entry.notes, { panel = EditedExercisePanel.NONE }, { notes ->
        if (actions.onEntry { it.copy(notes = notes) }) { panel = EditedExercisePanel.NONE; null } else DRAFT_FAILED
    })
}

/** Something that can be added, where it will stand. It has the row to itself, and its icon stands where a set has its number. */
@Composable
internal fun QuietLine(text: String, icon: ImageVector, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().actionRow(onClick = onClick).heightIn(min = 48.dp).padding(horizontal = Gutter),
    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
) {
    Box(Modifier.width(40.dp), Alignment.Center) { Icon(icon, null, Modifier.size(20.dp), tint = OF.muted) }
    Text(text, color = OF.muted, style = MaterialTheme.typography.labelLarge)
}

private enum class EditedExercisePanel { NONE, MENU, NOTES }
