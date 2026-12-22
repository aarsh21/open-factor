package org.openfactor.app

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ConflictSheet(
    conflict: SyncConflict,
    clock24Hour: Boolean,
    busy: Boolean,
    onDismiss: () -> Unit,
    onChoose: (keepLocal: Boolean) -> Unit,
) {
    var keepLocal by rememberSaveable(conflict.id) { mutableStateOf<Boolean?>(null) }
    val local = remember(conflict.local) { conflict.local?.facts(clock24Hour) }
    val remote = remember(conflict.remote) { conflict.remote?.facts(clock24Hour) }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = OF.background,
    ) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 18.dp).padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Eyebrow("Choose a version")
                Text(
                    (conflict.local ?: conflict.remote)?.name?.ifBlank { null } ?: "Workout",
                    Modifier.semantics { heading() },
                    style = MaterialTheme.typography.headlineSmall, maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
            }
            Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                VersionCard("This device", local, remote, "Deleted on this device", keepLocal == true) { keepLocal = true }
                VersionCard("Server", remote, local, "Deleted on the server", keepLocal == false) { keepLocal = false }
            }
            val deletes = (keepLocal == true && conflict.local == null) || (keepLocal == false && conflict.remote == null)
            Text(
                when {
                    keepLocal == null -> "The version you keep replaces the other on every device."
                    deletes -> "The workout will be deleted from every device."
                    else -> "The other version will be replaced on every device."
                },
                Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                color = if (deletes) MaterialTheme.colorScheme.error else OF.muted,
                style = MaterialTheme.typography.bodyMedium,
            )
            PrimaryAction(
                when (keepLocal) {
                    true -> if (deletes) "Delete everywhere" else "Keep this device’s version"
                    false -> if (deletes) "Delete everywhere" else "Keep the server’s version"
                    null -> "Choose a version"
                },
                { keepLocal?.let(onChoose) },
                enabled = keepLocal != null && !busy,
            )
        }
    }
}

/** Label and value pairs, in one fixed order so both versions line up row for row. */
private fun Workout.facts(clock24Hour: Boolean): List<Pair<String, String>> {
    val zone = ZoneId.systemDefault()
    val time = DateTimeFormatter.ofPattern(if (clock24Hour) "HH:mm" else "h:mm a")
    val started = Instant.ofEpochMilli(startedAt).atZone(zone)
    val seconds = finishedAt?.let { ((it - startedAt - pausedDurationMs) / 1000).coerceAtLeast(0) }
    return listOf(
        "Name" to name.ifBlank { "Workout" },
        "Date" to started.format(DateTimeFormatter.ofPattern("EEE d MMM yyyy")),
        "Started" to started.format(time),
        "Duration" to (seconds?.let(::historyDuration) ?: "Not finished"),
        "Exercises" to exercises.size.toString(),
        "Completed sets" to completedSets().toString(),
        "Notes" to notes.ifBlank { "None" },
    ) + exercises.map { exercise ->
        val setDetails = exercise.sets.joinToString("\n") { set ->
            listOfNotNull(
                if (set.warmup) "Warm-up" else null,
                set.side?.label,
                set.weightKg?.let { "$it kg" },
                set.reps?.let { "$it reps" },
                set.rir?.let { "$it RIR" },
                set.assistanceKg?.let { "$it kg assisted" },
                set.durationSeconds?.let { "$it s" },
                set.distanceMeters?.let { "$it m" },
                if (set.completed) null else "Not completed",
            ).joinToString(" · ")
        }
        (exercise.exerciseName ?: exercise.exerciseId) to listOf(setDetails, exercise.notes)
            .filter { it.isNotBlank() }.joinToString("\n").ifBlank { "No sets" }
    }
}

@Composable
private fun VersionCard(
    title: String,
    facts: List<Pair<String, String>>?,
    other: List<Pair<String, String>>?,
    deleted: String,
    selected: Boolean,
    onSelect: () -> Unit,
) {
    val shape = RoundedCornerShape(16.dp)
    Column(
        Modifier.fillMaxWidth().clip(shape).background(OF.card)
            .border(if (selected) 1.5.dp else 0.5.dp, if (selected) MaterialTheme.colorScheme.primary else OF.line, shape)
            .selectable(selected, role = Role.RadioButton, onClick = onSelect)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            RadioButton(selected, null)
        }
        if (facts == null) Text(deleted, color = OF.muted, style = MaterialTheme.typography.bodyMedium)
        else Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            facts.forEachIndexed { index, (label, value) ->
                // Only what differs carries full contrast, so the eye lands on the disagreement.
                val differs = other != null && other.getOrNull(index) != facts[index]
                Row(
                    Modifier.semantics(mergeDescendants = true) { if (differs) stateDescription = "Differs" },
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(label, Modifier.weight(1f), color = OF.muted, style = MaterialTheme.typography.bodyMedium)
                    Text(
                        value, Modifier.weight(1.5f),
                        color = if (differs || other == null) MaterialTheme.colorScheme.onSurface else OF.muted,
                        fontWeight = if (differs) FontWeight.SemiBold else FontWeight.Normal,
                        style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
                    )
                }
            }
        }
    }
}
