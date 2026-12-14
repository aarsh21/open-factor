package org.openfactor.app

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
private fun ProgramDayAction(
    onClick: () -> Unit,
    enabled: Boolean = true,
    content: @Composable RowScope.() -> Unit,
) {
    FilledTonalButton(
        onClick,
        Modifier.heightIn(min = 48.dp),
        enabled = enabled,
        colors =
            ButtonDefaults.filledTonalButtonColors(
                containerColor = OF.elevated,
                contentColor = MaterialTheme.colorScheme.onSurface,
            ),
        shape = RoundedCornerShape(50),
        content = content,
    )
}

@Composable
fun ProgramEditor(
    data: AppData,
    selectedDayId: String,
    onSelectDay: (String) -> Unit,
    exercises: List<Exercise>,
    vm: WorkoutViewModel,
    onBack: () -> Unit,
    onPick: (String) -> Unit,
    onSaved: () -> Unit,
) {
    val p = data.programDraft ?: return
    val day = p.days.find { it.id == selectedDayId } ?: p.days.first()
    var cycleMuscles by rememberSaveable { mutableStateOf(false) }
    var rename by remember { mutableStateOf(false) }
    var options by remember { mutableStateOf(false) }
    var gymMenu by remember { mutableStateOf(false) }
    var targetId by rememberSaveable { mutableStateOf<String?>(null) }
    var deloadTargetId by rememberSaveable { mutableStateOf<String?>(null) }
    fun editDay(block: (ProgramDay) -> ProgramDay) =
        vm.commands.editProgramDraft { plan ->
            plan.copy(days = plan.days.map { if (it.id == day.id) block(it) else it })
        }
    Column(Modifier.fillMaxSize().background(OF.top)) {
        ProgramHeader("Create Program", onBack, { options = true })
        ScrollableTabRow(
            p.days.indexOf(day),
            edgePadding = 0.dp,
            containerColor = OF.top,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ) {
            p.days.forEach { d ->
                Tab(d.id == day.id, { onSelectDay(d.id) }, text = { Text(d.name) })
            }
            Tab(
                false,
                {
                    runPersistenceAction {
                        val added = ProgramDay()
                        vm.commands.editProgramDraft { it.copy(days = it.days + added) }
                        onSelectDay(added.id)
                    }
                },
                text = { Text("Add Day  +") },
            )
        }
        Row(
            Modifier.fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            ProgramDayAction(
                {
                    runPersistenceAction {
                        vm.commands.editProgramDraft {
                            it.copy(days = it.days.filterNot { d -> d.id == day.id })
                        }
                    }
                },
                enabled = p.days.size > 1,
            ) {
                Icon(Icons.Rounded.RemoveCircleOutline, null)
                Text(" Remove")
            }
            Box {
                ProgramDayAction({ gymMenu = true }, enabled = day.exercises.isNotEmpty()) {
                    Icon(Icons.Rounded.Warehouse, null)
                    Text(
                        " ${data.gyms.find { it.id == day.gymId }?.name ?: data.gyms.firstOrNull()?.name ?: "Gym"}"
                    )
                }
                DropdownMenu(gymMenu, { gymMenu = false }) {
                    data.gyms.forEach { g ->
                        DropdownMenuItem(
                            text = { Text(g.name) },
                            onClick = {
                                runPersistenceAction {
                                    editDay { it.copy(gymId = g.id) }
                                    gymMenu = false
                                }
                            },
                        )
                    }
                }
            }
            ProgramDayAction({ rename = true }, enabled = day.exercises.isNotEmpty()) {
                Icon(Icons.Rounded.Edit, null)
                Text(" Rename")
            }
            ProgramDayAction(
                {
                    runPersistenceAction {
                        vm.commands.editProgramDraft { plan ->
                            val days = plan.days.toMutableList()
                            val index = days.indexOfFirst { it.id == day.id }
                            if (index > 0) {
                                days[index] = days[index - 1]
                                days[index - 1] = day
                            }
                            plan.copy(days = days)
                        }
                    }
                },
                enabled = p.days.indexOf(day) > 0,
            ) {
                Text("Move Left")
            }
            ProgramDayAction(
                {
                    runPersistenceAction {
                        vm.commands.editProgramDraft { plan ->
                            val days = plan.days.toMutableList()
                            val index = days.indexOfFirst { it.id == day.id }
                            if (index < days.lastIndex) {
                                days[index] = days[index + 1]
                                days[index + 1] = day
                            }
                            plan.copy(days = days)
                        }
                    }
                },
                enabled = p.days.indexOf(day) < p.days.lastIndex,
            ) {
                Text("Move Right")
            }
        }
        LazyColumn(
            Modifier.weight(1f),
            contentPadding = PaddingValues(18.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (day.exercises.isEmpty())
                item {
                    Text("Rest Day", style = MaterialTheme.typography.titleLarge)
                    Spacer(Modifier.height(16.dp))
                    Surface(
                        shape = OF.shape,
                        color = OF.top,
                        border = BorderStroke(1.dp, OF.line),
                    ) {
                        Row(
                            Modifier.padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                Icons.Rounded.BeachAccess,
                                null,
                                Modifier.size(44.dp),
                                tint = OF.line,
                            )
                            Text(
                                "You can convert the rest day into a workout day by adding exercises below",
                                Modifier.padding(start = 16.dp),
                                color = OF.muted,
                            )
                        }
                    }
                }
            if (day.exercises.isNotEmpty())
                item {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "Target Muscles",
                            Modifier.weight(1f),
                            style = MaterialTheme.typography.titleLarge,
                        )
                        Row(
                            Modifier.clip(RoundedCornerShape(8.dp))
                                .background(OF.background)
                                .padding(3.dp)
                                .selectableGroup()
                        ) {
                            listOf("Day", p.cycleUnit.singular).forEachIndexed { index, label ->
                                val selected = cycleMuscles == (index == 1)
                                Box(
                                    Modifier.clip(RoundedCornerShape(6.dp))
                                        .background(
                                            if (selected) MaterialTheme.colorScheme.primary else Color.Transparent
                                        )
                                        .selectable(
                                            selected,
                                            role = Role.Tab,
                                            onClick = { cycleMuscles = index == 1 },
                                        )
                                        .heightIn(min = 48.dp)
                                        .padding(horizontal = 14.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(label, color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface)
                                }
                            }
                        }
                    }
                    val included =
                        if (cycleMuscles) p.days.flatMap { it.exercises } else day.exercises
                    val groups =
                        included
                            .flatMap { planned ->
                                val target = planned.cycles.first()
                                if (target.skip) emptyList()
                                else
                                    exercises
                                        .find { it.id == planned.exerciseId }
                                        ?.muscles
                                        .orEmpty()
                                        .map { it to target.sets.size }
                            }
                            .groupBy({ it.first }, { it.second })
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        groups.forEach { (muscle, counts) ->
                            Surface(
                                shape = OF.shape,
                                color = OF.top,
                                border = BorderStroke(1.dp, OF.line),
                            ) {
                                Row(
                                    Modifier.width(210.dp).padding(8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    MuscleImage(muscle, Modifier.size(72.dp))
                                    Column(Modifier.padding(start = 10.dp)) {
                                        Text(muscle)
                                        Text(
                                            "${counts.size} exercise${if (counts.size == 1) "" else "s"}",
                                            color = OF.muted,
                                            fontSize = 12.sp,
                                        )
                                        Text(
                                            "${counts.sum()} set${if (counts.sum() == 1) "" else "s"}",
                                            color = OF.muted,
                                            fontSize = 12.sp,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "${day.exercises.size} ${if (day.exercises.size == 1) "Exercise" else "Exercises"}",
                        Modifier.weight(1f),
                        style = MaterialTheme.typography.titleLarge,
                    )
                    TextButton({ onPick(day.id) }) {
                        Text("Add Exercises", textDecoration = TextDecoration.Underline)
                    }
                }
            }
            items(day.exercises, key = { it.id }) { planned ->
                val e = exercises.find { it.id == planned.exerciseId }
                var exerciseMenu by remember(planned.id) { mutableStateOf(false) }
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (e != null) ExerciseImage(e, Modifier.size(56.dp))
                        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                            Text(
                                e?.title ?: "Exercise",
                                style = MaterialTheme.typography.titleMedium,
                            )
                            Row(
                                Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                (e?.muscles.orEmpty() + e?.secondary.orEmpty())
                                    .distinct()
                                    .forEach { muscle ->
                                        val primary = muscle in e?.muscles.orEmpty()
                                        Surface(
                                            color = if (primary) OF.elevated else Color.Transparent,
                                            shape = RoundedCornerShape(3.dp),
                                            border =
                                                if (primary) null else BorderStroke(1.dp, OF.line),
                                        ) {
                                            Text(
                                                muscle,
                                                Modifier.padding(
                                                    horizontal = 5.dp,
                                                    vertical = 2.dp,
                                                ),
                                                fontSize = 13.sp,
                                            )
                                        }
                                    }
                            }
                        }
                        Box {
                            IconButton({ exerciseMenu = true }) {
                                Icon(
                                    Icons.Rounded.MoreVert,
                                    "Exercise options for ${e?.name ?: "exercise"}",
                                )
                            }
                            DropdownMenu(exerciseMenu, { exerciseMenu = false }) {
                                DropdownMenuItem(
                                    text = { Text("Remove Exercise") },
                                    onClick = {
                                        runPersistenceAction {
                                            editDay {
                                                it.copy(
                                                    exercises =
                                                        it.exercises.filterNot { item ->
                                                            item.id == planned.id
                                                        }
                                                )
                                            }
                                            exerciseMenu = false
                                        }
                                    },
                                )
                                listOf(-1 to "Move Up", 1 to "Move Down").forEach { (delta, label)
                                    ->
                                    val index = day.exercises.indexOf(planned)
                                    DropdownMenuItem(
                                        text = { Text(label) },
                                        enabled = index + delta in day.exercises.indices,
                                        onClick = {
                                            runPersistenceAction {
                                                editDay { d ->
                                                    val list = d.exercises.toMutableList()
                                                    val item = list.removeAt(index)
                                                    list.add(index + delta, item)
                                                    d.copy(exercises = list)
                                                }
                                                exerciseMenu = false
                                            }
                                        },
                                    )
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Surface(
                        onClick = { targetId = planned.id },
                        color = OF.top,
                        shape = OF.shape,
                        border = BorderStroke(1.dp, OF.line),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(Modifier.padding(16.dp)) {
                            Text("${p.cycleCount} ${p.cycleUnit.plural}")
                            val first = planned.cycles.first()
                            Text(
                                if (first.skip) "Skipped"
                                else
                                    "${first.sets.size} Standard ${if (first.sets.size == 1) "Set" else "Sets"}",
                                color = OF.muted,
                            )
                            if (
                                planned.cycles
                                    .map { it.copy(sets = it.sets.map { s -> s.copy(id = "") }) }
                                    .distinct()
                                    .size > 1
                            )
                                Text(
                                    "${p.cycleUnit.singular}-specific targets",
                                    color = OF.muted,
                                    fontSize = 12.sp,
                                )
                        }
                    }
                    p.deloadPlacement?.let { placement ->
                        val target = planned.targetForDeload(placement, e)
                        TextButton(
                            { deloadTargetId = planned.id },
                            enabled = target != null,
                        ) {
                            Text("Deload · ${if (placement in planned.deloadTargets) "Custom targets" else "Derived targets"}")
                        }
                        if (target == null) Text(
                            "Deload unavailable: exercise metric information is missing.",
                            color = OF.muted,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }
        }
        Column(
            Modifier.background(OF.top).padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Button(
                {
                    runPersistenceAction {
                        vm.commands.saveProgram(false)
                        onSaved()
                    }
                },
                Modifier.fillMaxWidth().heightIn(min = 52.dp),
                enabled = p.name.isNotBlank(),
                shape = RoundedCornerShape(8.dp),
                colors =
                    ButtonDefaults.buttonColors(
                        containerColor = OF.elevated,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                    ),
            ) {
                Text("Save to Library")
            }
            PrimaryAction(
                "Activate Program",
                {
                    runPersistenceAction {
                        vm.commands.saveProgram(true)
                        onSaved()
                    }
                },
                enabled = p.name.isNotBlank(),
            )
        }
    }
    if (rename)
        NameDialog("Rename Day", day.name, { rename = false }) { name ->
            runPersistenceAction {
                editDay { it.copy(name = name) }
                rename = false
            }
        }
    if (options)
        ProgramOptions(p, { options = false }) { changed ->
            runPersistenceAction {
                vm.commands.editProgramDraft { changed }
                options = false
            }
        }
    day.exercises
        .find { it.id == targetId }
        ?.let { planned ->
            ProgramTargets(
                planned,
                exercises.find { it.id == planned.exerciseId }?.title ?: "Exercise",
                p.cycleUnit,
                { targetId = null },
            ) { targets, scope ->
                runPersistenceAction {
                    vm.commands.editProgramDraft { current ->
                        current.withTargets(day.id, planned.id, targets, scope, exercises)
                    }
                    targetId = null
                }
            }
        }
    p.deloadPlacement?.let { placement ->
        day.exercises.find { it.id == deloadTargetId }?.let { planned ->
            val exercise = exercises.find { it.id == planned.exerciseId }
            planned.targetForDeload(placement, exercise)?.let { target ->
                ProgramTargets(
                    planned.copy(cycles = listOf(target)),
                    exercise?.title ?: "Exercise",
                    p.cycleUnit,
                    { deloadTargetId = null },
                    deload = placement,
                    onReset = if (placement !in planned.deloadTargets) null else ({
                        runPersistenceAction {
                            editDay { d -> d.copy(exercises = d.exercises.map {
                                if (it.id == planned.id) it.copy(deloadTargets = it.deloadTargets - placement) else it
                            }) }
                            deloadTargetId = null
                        }
                    }),
                ) { changed, _ ->
                    runPersistenceAction {
                        changed[0]?.let { override ->
                            editDay { d -> d.copy(exercises = d.exercises.map {
                                if (it.id == planned.id) it.copy(deloadTargets = it.deloadTargets + (placement to override)) else it
                            }) }
                        }
                        deloadTargetId = null
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ProgramOptions(
    p: TrainingProgram,
    onDismiss: () -> Unit,
    onSave: (TrainingProgram) -> Unit,
) {
    // Saveable: rotation recreates the activity and must not drop unsaved settings.
    var name by rememberSaveable { mutableStateOf(p.name) }
    var color by rememberSaveable { mutableLongStateOf(p.color) }
    var icon by rememberSaveable { mutableStateOf(p.icon) }
    var count by rememberSaveable { mutableIntStateOf(p.cycleCount) }
    var deload by rememberSaveable { mutableStateOf(p.deloadPlacement) }
    var reducing by rememberSaveable { mutableStateOf(false) }
    fun save() = onSave(p.resizeCycles(count).copy(name = name.trim(), color = color, icon = icon, deloadPlacement = deload))
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = OF.top,
    ) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(.9f).imePadding().padding(18.dp)) {
            Text("Program Settings", style = MaterialTheme.typography.titleLarge)
            Column(
                Modifier.weight(1f).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Number of ${p.cycleUnit.plural}", Modifier.weight(1f))
                    IconButton({ count-- }, enabled = count > 1) {
                        Icon(Icons.Rounded.Remove, "Fewer ${p.cycleUnit.plural.lowercase()}")
                    }
                    Text("$count")
                    IconButton({ count++ }, enabled = count < 52) {
                        Icon(Icons.Rounded.Add, "More ${p.cycleUnit.plural.lowercase()}")
                    }
                }
                Text(
                    "New ${p.cycleUnit.plural.lowercase()} copy the final targets. Reducing the count removes trailing targets when saved.",
                    color = OF.muted,
                    style = MaterialTheme.typography.bodySmall,
                )
                Text("Deload", style = MaterialTheme.typography.titleMedium)
                Column(Modifier.selectableGroup()) {
                    listOf(null, ProgramDeload.FIRST, ProgramDeload.LAST).forEach { placement ->
                        val label = when (placement) {
                            null -> "None"
                            ProgramDeload.FIRST -> "First ${p.cycleUnit.singular}"
                            ProgramDeload.LAST -> "Last ${p.cycleUnit.singular}"
                        }
                        Row(
                            Modifier.fillMaxWidth().selectable(
                                selected = deload == placement,
                                role = Role.RadioButton,
                                onClick = { deload = placement },
                            ).heightIn(min = 48.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = deload == placement, onClick = null)
                            Text(label, Modifier.padding(start = 12.dp))
                        }
                    }
                }
                Text("Adds a separate deload without replacing normal ${p.cycleUnit.plural.lowercase()}. Changes apply to this draft when you save.", color = OF.muted, style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(
                    name,
                    { name = it },
                    Modifier.fillMaxWidth(),
                    label = { Text("Program name") },
                )
                Text("Color & Icon", style = MaterialTheme.typography.titleMedium)
                ProgramColorChoices(color, icon) { color = it }
                ProgramIconChoices(icon) { icon = it }
            }
            PrimaryAction(
                "Save",
                { if (count < p.cycleCount) reducing = true else save() },
                enabled = name.isNotBlank(),
            )
            TextButton(onDismiss, Modifier.fillMaxWidth()) { Text("Cancel") }
        }
    }
    if (reducing)
        ConfirmDialog(
            "Remove trailing ${p.cycleUnit.plural.lowercase()}?",
            "Targets after ${p.cycleUnit.singular.lowercase()} $count will be removed from this draft. Saved programs and workout history stay unchanged until you save the program.",
            "Remove",
            { reducing = false },
            {
                reducing = false
                save()
            },
        )
}

private data class TargetInput(
    val id: String,
    val min: String = "",
    val max: String = "",
    val rir: String = "",
    val kind: SetKind = SetKind.STANDARD,
) : java.io.Serializable {
    fun valid(maxRir: Int = 10) =
        listOf(min, max).all { it.isEmpty() || (it.toIntOrNull() ?: 0) in 1..9999 } &&
            (min.isEmpty() || max.isEmpty() || min.toInt() <= max.toInt()) &&
            (rir.isEmpty() || (rir.toIntOrNull() ?: -1) in 0..maxRir)

    fun target() = SetTarget(id, min.toIntOrNull(), max.toIntOrNull(), rir.toIntOrNull(), kind)
}

private val TargetInputsSaver = androidx.compose.runtime.saveable.Saver<List<TargetInput>, ArrayList<TargetInput>>(
    save = { ArrayList(it) },
    restore = { it },
)

/** Unsaved cycle targets as plain lists: [skip, rest, [[id, min, max, RIR, kind], ...]] per cycle. */
private val CycleTargetsSaver = androidx.compose.runtime.saveable.Saver<List<CycleTarget>, ArrayList<ArrayList<Any?>>>(
    save = { cycles ->
        cycles.mapTo(ArrayList()) { cycle ->
            arrayListOf(cycle.skip, cycle.restSeconds, cycle.sets.mapTo(ArrayList()) { set ->
                arrayListOf<Any?>(set.id, set.repsMin, set.repsMax, set.rir, set.kind.name)
            })
        }
    },
    restore = { saved ->
        saved.map { cycle ->
            CycleTarget(
                sets = (cycle[2] as List<*>).map { raw ->
                    val set = raw as List<*>
                    SetTarget(set[0] as String, set[1] as Int?, set[2] as Int?, set[3] as Int?, SetKind.valueOf(set[4] as String))
                },
                skip = cycle[0] as Boolean,
                restSeconds = cycle[1] as Int?,
            )
        }
    },
)

private enum class TargetCycleScope {
    SELECTED,
    FOLLOWING,
    ALL,
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ProgramTargets(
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
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            var menu by remember { mutableStateOf(false) }
                            Box {
                                TextButton(
                                    { menu = true },
                                    Modifier.size(48.dp)
                                        .clip(RoundedCornerShape(50))
                                        .background(OF.elevated),
                                    contentPadding = PaddingValues(0.dp),
                                ) {
                                    Text("${index + 1}")
                                }
                                DropdownMenu(menu, { menu = false }) {
                                    DropdownMenuItem(
                                        text = { Text("Remove Set") },
                                        onClick = {
                                            edited = true
                                            rows = rows.filterNot { it.id == input.id }
                                            menu = false
                                        },
                                    )
                                }
                            }
                            fun replace(changed: TargetInput) {
                                edited = true
                                rows = rows.map { if (it.id == input.id) changed else it }
                            }
                            TextField(
                                input.min,
                                { replace(input.copy(min = it)) },
                                Modifier.weight(1f).semantics {
                                    contentDescription = "Target set ${index + 1} minimum reps"
                                },
                                placeholder = { Text("Optional", fontSize = 11.sp) },
                                shape = RoundedCornerShape(8.dp),
                                colors =
                                    TextFieldDefaults.colors(
                                        focusedContainerColor = OF.elevated,
                                        unfocusedContainerColor = OF.elevated,
                                        focusedIndicatorColor = Color.Transparent,
                                        unfocusedIndicatorColor = Color.Transparent,
                                    ),
                                singleLine = true,
                                isError = !input.valid(maxRir),
                                keyboardOptions =
                                    KeyboardOptions(keyboardType = KeyboardType.Number),
                            )
                            TextField(
                                input.max,
                                { replace(input.copy(max = it)) },
                                Modifier.weight(1f).semantics {
                                    contentDescription = "Target set ${index + 1} maximum reps"
                                },
                                placeholder = { Text("Optional", fontSize = 11.sp) },
                                shape = RoundedCornerShape(8.dp),
                                colors =
                                    TextFieldDefaults.colors(
                                        focusedContainerColor = OF.elevated,
                                        unfocusedContainerColor = OF.elevated,
                                        focusedIndicatorColor = Color.Transparent,
                                        unfocusedIndicatorColor = Color.Transparent,
                                    ),
                                singleLine = true,
                                isError = !input.valid(maxRir),
                                keyboardOptions =
                                    KeyboardOptions(keyboardType = KeyboardType.Number),
                            )
                            var rirMenu by remember { mutableStateOf(false) }
                            Box {
                                TextButton(
                                    { rirMenu = true },
                                    Modifier.size(48.dp)
                                        .clip(RoundedCornerShape(50))
                                        .background(OF.elevated)
                                        .semantics {
                                            contentDescription =
                                                "Target set ${index + 1} RIR: ${input.rir.ifEmpty { "not set" }}"
                                        },
                                    contentPadding = PaddingValues(0.dp),
                                ) {
                                    Text(input.rir.ifEmpty { "–" })
                                }
                                DropdownMenu(rirMenu, { rirMenu = false }) {
                                    (listOf("") + (0..maxRir).map { it.toString() }).forEach { value ->
                                        DropdownMenuItem(
                                            text = { Text(value.ifEmpty { "Not set" }) },
                                            onClick = {
                                                replace(input.copy(rir = value))
                                                rirMenu = false
                                            },
                                        )
                                    }
                                }
                            }
                        }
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
