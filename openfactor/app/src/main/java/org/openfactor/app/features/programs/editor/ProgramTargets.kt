package org.openfactor.app

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ProgramTargets(
    e: PlannedExercise,
    name: String,
    unit: ProgramCycleUnit,
    onDismiss: () -> Unit,
    deload: ProgramDeload? = null,
    onReset: (() -> Unit)? = null,
    onSave: (Map<Int, CycleTarget>, TargetSaveScope) -> Unit,
) {
    val maxRir = if (deload == null) 10 else 13
    // Everything typed here is saveable, like [cycle]: rotation recreates the activity mid-edit.
    var pending by rememberSaveable(e.id, stateSaver = CycleTargetsSaver) { mutableStateOf(e.cycles) }
    var savingOptions by rememberSaveable { mutableStateOf(false) }
    var saveScope by rememberSaveable { mutableStateOf(TargetSaveScope.EXERCISE) }
    var cycleScope by rememberSaveable { mutableStateOf(TargetCycleScope.SELECTED) }
    var cycle by
        rememberSaveable(e.id) {
            mutableIntStateOf(if (deload == null && e.cycles.haveEquivalentTargets()) -1 else 0)
        }
    var edited by rememberSaveable(cycle) { mutableStateOf(false) }
    var rows by
        rememberSaveable(cycle, stateSaver = TargetInputsSaver) {
            mutableStateOf(
                pending[cycle.coerceAtLeast(0)].sets.map {
                    TargetInput(
                        it.id,
                        it.repsMin?.toString() ?: "",
                        it.repsMax?.toString() ?: "",
                        it.rir?.toString() ?: "",
                        it.kind,
                    )
                }
            )
        }
    var skip by rememberSaveable(cycle) { mutableStateOf(pending[cycle.coerceAtLeast(0)].skip) }
    var rest by
        rememberSaveable(cycle) {
            mutableStateOf(pending[cycle.coerceAtLeast(0)].restSeconds?.toString() ?: "")
        }
    val valid =
        rows.isNotEmpty() &&
            rows.all { it.valid(maxRir) } &&
            (rest.isEmpty() || (rest.toIntOrNull() ?: -1) in 0..1800)
    fun committed(): List<CycleTarget> {
        val changed = CycleTarget(rows.map { it.target() }, skip, rest.toIntOrNull())
        return applyCycleTargetEdit(pending, cycle, changed, edited)
    }
    fun selectCycle(next: Int) {
        if (valid) {
            pending = committed()
            cycle = next
        }
    }
    fun save(scope: TargetSaveScope, cycleScope: TargetCycleScope = TargetCycleScope.SELECTED) {
        val current = CycleTarget(rows.map { it.target() }, skip, rest.toIntOrNull())
        val result =
            committed().mapIndexed { index, old ->
                if (
                    cycleScope == TargetCycleScope.ALL ||
                        (cycleScope == TargetCycleScope.FOLLOWING &&
                            index >= cycle.coerceAtLeast(0))
                )
                    current
                else old
            }
        val targets =
            result.indices
                .filter { index ->
                    result[index] != e.cycles[index] ||
                        (scope != TargetSaveScope.EXERCISE && (cycle == -1 || cycle == index)) ||
                        cycleScope == TargetCycleScope.ALL ||
                        (cycleScope == TargetCycleScope.FOLLOWING &&
                            index >= cycle.coerceAtLeast(0))
                }
                .associateWith { result[it] }
        onSave(targets, scope)
    }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = OF.top,
    ) {
        Column(
            Modifier.fillMaxWidth().fillMaxHeight(.9f).imePadding().padding(horizontal = 18.dp)
        ) {
            Text(
                name,
                Modifier.fillMaxWidth(),
                style = MaterialTheme.typography.headlineMedium.copy(fontSize = 22.sp),
                textAlign = TextAlign.Center,
            )
            Text(
                if (deload != null) "Deload"
                else if (cycle == -1) "${e.cycles.size} ${unit.plural}"
                else "${unit.singular} ${cycle + 1}",
                Modifier.fillMaxWidth().padding(bottom = 12.dp),
                textAlign = TextAlign.Center,
                color = OF.muted,
            )
            if (deload == null) Row(
                Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                FilterChip(
                    cycle == -1,
                    { selectCycle(-1) },
                    enabled = valid,
                    label = { Text("${e.cycles.size} ${unit.plural}") },
                )
                e.cycles.indices.forEach { index ->
                    FilterChip(
                        cycle == index,
                        { selectCycle(index) },
                        enabled = valid,
                        label = { Text("${unit.singular} ${index + 1}") },
                    )
                }
            }
            if (cycle == -1 && !pending.haveEquivalentTargets())
                Text(
                    "${unit.plural} have different targets. Edits here apply to all ${unit.plural.lowercase()}.",
                    color = OF.muted,
                    fontSize = 12.sp,
                )
            Column(
                Modifier.weight(1f).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Set", Modifier.width(48.dp))
                    Text("Reps Min", Modifier.weight(1f))
                    Text("Reps Max", Modifier.weight(1f))
                    Text("RIR", Modifier.width(48.dp), textAlign = TextAlign.Center)
                }
                rows.forEachIndexed { index, input ->
                    key(input.id) {
                        ProgramTargetSetRow(
                            index = index,
                            input = input,
                            maxRir = maxRir,
                            onRemove = {
                                edited = true
                                rows = rows.filterNot { it.id == input.id }
                            },
                            onReplace = { changed ->
                                edited = true
                                rows = rows.map { if (it.id == input.id) changed else it }
                            },
                        )
                    }
                }
                FilledTonalIconButton(
                    {
                        edited = true
                        rows = rows + TargetInput(newId())
                    },
                    Modifier.size(48.dp),
                ) {
                    Icon(Icons.Rounded.Add, "Add Set")
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Skip Exercise", Modifier.weight(1f))
                    Switch(
                        skip,
                        {
                            edited = true
                            skip = it
                        },
                        Modifier.semantics {
                            contentDescription = "Skip exercise in selected cycles"
                        },
                    )
                }
                OutlinedTextField(
                    rest,
                    {
                        edited = true
                        rest = it
                    },
                    Modifier.fillMaxWidth(),
                    label = { Text("Rest timer override (seconds)") },
                    supportingText = {
                        Text(
                            "Leave empty to use exercise defaults, then the workout rest timer. Zero disables rest."
                        )
                    },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                )
                if (!valid)
                    Text(
                        "Use reps 1–9999 with minimum ≤ maximum, RIR 0–$maxRir, and rest 0–1800 seconds. Keep at least one set.",
                        color = MaterialTheme.colorScheme.error,
                    )
            }
            if (cycle >= 0 && deload == null)
                TextButton(
                    { save(TargetSaveScope.EXERCISE, TargetCycleScope.ALL) },
                    Modifier.fillMaxWidth(),
                    enabled = valid,
                ) {
                    Text("Save To All ${unit.plural}")
                }
            PrimaryAction(
                "Save",
                { save(TargetSaveScope.EXERCISE) },
                Modifier.padding(top = 16.dp).fillMaxWidth(),
                enabled = valid,
            )
            if (deload == null) TextButton({ savingOptions = true }, Modifier.fillMaxWidth(), enabled = valid) { Text("More Options") }
            if (onReset != null) TextButton(onReset, Modifier.fillMaxWidth()) { Text("Use Derived Targets") }
            TextButton(onDismiss, Modifier.fillMaxWidth()) { Text("Cancel") }
        }
    }
    if (savingOptions)
        ModalBottomSheet(
            onDismissRequest = { savingOptions = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = OF.top,
        ) {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(18.dp)) {
                Text("Saving Options", style = MaterialTheme.typography.titleLarge)
                Text("${rows.size} ${if (rows.size == 1) "set" else "sets"}", color = OF.muted)
                if (cycle >= 0) {
                    Spacer(Modifier.height(18.dp))
                    Text("${unit.singular} Settings", style = MaterialTheme.typography.titleMedium)
                    Column(Modifier.selectableGroup()) {
                        listOf(
                                TargetCycleScope.SELECTED to "${unit.singular} ${cycle + 1} only",
                                TargetCycleScope.FOLLOWING to
                                    "${unit.singular} ${cycle + 1} and following ${unit.plural.lowercase()}",
                                TargetCycleScope.ALL to "All ${unit.plural.lowercase()}",
                            )
                            .forEach { (scope, label) ->
                                Row(
                                    Modifier.fillMaxWidth()
                                        .selectable(
                                            cycleScope == scope,
                                            role = Role.RadioButton,
                                            onClick = { cycleScope = scope },
                                        )
                                        .heightIn(min = 56.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(label, Modifier.weight(1f))
                                    RadioButton(cycleScope == scope, null)
                                }
                            }
                    }
                }
                Spacer(Modifier.height(18.dp))
                Text("Exercise Settings", style = MaterialTheme.typography.titleMedium)
                Column(Modifier.selectableGroup()) {
                    listOf(
                            TargetSaveScope.EXERCISE to "$name only",
                            TargetSaveScope.DAY to "All exercises for the day",
                            TargetSaveScope.PROGRAM to "All exercises in the program",
                        )
                        .forEach { (scope, label) ->
                            Row(
                                Modifier.fillMaxWidth()
                                    .selectable(
                                        saveScope == scope,
                                        role = Role.RadioButton,
                                        onClick = { saveScope = scope },
                                    )
                                    .heightIn(min = 64.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(label, Modifier.weight(1f))
                                RadioButton(saveScope == scope, null)
                            }
                        }
                }
                Text(
                    "Replaces sets, skip and rest targets in the selected ${unit.plural.lowercase()}. Other ${unit.plural.lowercase()} and saved workout history stay unchanged.",
                    color = OF.muted,
                    style = MaterialTheme.typography.bodySmall,
                )
                PrimaryAction(
                    "Save",
                    { save(saveScope, cycleScope) },
                    Modifier.padding(top = 18.dp),
                )
                TextButton({ savingOptions = false }, Modifier.fillMaxWidth()) { Text("Cancel") }
            }
        }
}
