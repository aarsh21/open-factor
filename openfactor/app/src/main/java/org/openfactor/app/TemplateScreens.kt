package org.openfactor.app

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

@Composable
fun TemplateEditor(
    initial: Routine?,
    exercises: List<Exercise>,
    onBack: () -> Unit,
    onSave: (Routine) -> String?,
    favorites: Set<String> = emptySet(),
    onFavorite: (String) -> Unit = {},
    gyms: List<GymProfile> = emptyList(),
    equipmentCatalog: EquipmentCatalog? = null,
    preview: (@Composable (Exercise, () -> Unit, () -> Unit) -> Unit)? = null,
) {
    var baseline by rememberSaveable(initial?.id) { mutableStateOf(TemplateEditorInput.from(initial ?: Routine(name = "", exerciseIds = emptyList())).json()) }
    var raw by rememberSaveable(initial?.id) { mutableStateOf(baseline) }
    val draft = remember(raw) { TemplateEditorInput.decode(raw) }
    val byId = remember(exercises) { exercises.associateBy { it.id } }
    var picking by rememberSaveable { mutableStateOf(false) }
    var inspecting by rememberSaveable { mutableStateOf("") }
    var expanded by rememberSaveable { mutableStateOf("") }
    var discard by remember { mutableStateOf(false) }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    val pickerState = rememberSaveableStateHolder()
    fun change(value: TemplateEditorInput) { raw = value.json(); error = null }
    fun hasReps(id: String) = byId[id]?.loggingMetrics()?.any { it.isReps } == true
    fun add(id: String) {
        if (draft.targets.none { it.exerciseId == id }) change(draft.copy(targets = draft.targets + TemplateTargetInput.from(
            TemplateExercise(id, repsMin = 8.takeIf { hasReps(id) }, repsMax = 12.takeIf { hasReps(id) }))))
    }
    fun leave() { if (raw != baseline) discard = true else onBack() }
    BackHandler {
        when { inspecting.isNotEmpty() -> inspecting = ""; picking -> picking = false; else -> leave() }
    }
    val inspected = byId[inspecting]
    if (inspected != null && preview != null) {
        key(inspected.id) { preview(inspected, { inspecting = "" }, { add(inspected.id); inspecting = "" }) }
        return
    }
    if (picking) {
        pickerState.SaveableStateProvider("template-picker") {
            ExerciseLibrary(exercises, favorites, onFavorite,
                onDetail = { id -> if (preview != null) inspecting = id else {
                    if (draft.targets.any { it.exerciseId == id }) change(draft.copy(targets = draft.targets.filterNot { it.exerciseId == id })) else add(id)
                } },
                onBack = { picking = false }, onCustom = {}, picking = true, gyms = gyms,
                equipmentCatalog = equipmentCatalog, allowCustom = false,
                selectedIds = draft.targets.mapTo(mutableSetOf()) { it.exerciseId },
                onSelectionChange = { id ->
                    if (draft.targets.any { it.exerciseId == id }) change(draft.copy(targets = draft.targets.filterNot { it.exerciseId == id })) else add(id)
                }, showMuscleShortcuts = true)
        }
        return
    }
    val targets = draft.targets.map { it.target(hasReps(it.exerciseId)) }
    val duplicates = draft.targets.map { it.exerciseId }.distinct().size != draft.targets.size
    val valid = !duplicates && draft.name.trim().isNotBlank() && draft.name.trim().length <= 80 && draft.targets.size in 1..100 && targets.all { it != null } && draft.targets.all { it.exerciseId in byId }
    val muscles = remember(draft.targets.map { it.exerciseId }, exercises) {
        draft.targets.flatMap { byId[it.exerciseId]?.muscles.orEmpty() }.distinct()
    }
    Column(Modifier.fillMaxSize().imePadding()) {
        PageHeading(if (initial == null) "Create template" else "Edit template", ::leave)
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(18.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
            item {
                OutlinedTextField(draft.name, { change(draft.copy(name = it)) }, Modifier.fillMaxWidth(),
                    label = { Text("Template name") }, singleLine = true, isError = draft.name.length > 80,
                    supportingText = if (draft.name.length > 80) ({ Text("Use 80 characters or fewer.") }) else null)
            }
            if (muscles.isNotEmpty()) item { TemplateMuscleOverview(muscles) }
            item {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(draft.targets.size.let { "$it ${if (it == 1) "exercise" else "exercises"}" }, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                    FilledTonalIconButton({ picking = true }, Modifier.size(48.dp)) { Icon(Icons.Rounded.Add, "Add exercises") }
                }
            }
            if (draft.targets.isEmpty()) item {
                Column(Modifier.fillMaxWidth().padding(vertical = 28.dp), horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(18.dp)) {
                    Icon(Icons.Rounded.FitnessCenter, null, Modifier.size(40.dp), tint = OF.muted)
                    Text("Choose your first exercise", style = MaterialTheme.typography.titleMedium)
                    OutlinedButton({ picking = true }, Modifier.heightIn(min = 48.dp)) { Text("Add exercises") }
                }
            }
            items(draft.targets, key = { it.rowId }) { input ->
                val exercise = byId[input.exerciseId]
                val index = draft.targets.indexOf(input)
                fun edit(value: TemplateTargetInput) {
                    change(draft.copy(targets = draft.targets.map { if (it.rowId == input.rowId) value else it }))
                }
                TemplateEditorExerciseCard(
                    input = input,
                    exercise = exercise,
                    index = index,
                    targetCount = draft.targets.size,
                    templateName = draft.name,
                    hasReps = hasReps(input.exerciseId),
                    expanded = expanded == input.rowId,
                    previewable = preview != null && exercise != null,
                    onPreview = { inspecting = input.exerciseId },
                    onToggleExpanded = { expanded = if (expanded == input.rowId) "" else input.rowId },
                    onMove = { delta ->
                        change(draft.copy(targets = draft.targets.toMutableList().apply { java.util.Collections.swap(this, index, index + delta) }))
                    },
                    onRemove = { change(draft.copy(targets = draft.targets.filterNot { it.rowId == input.rowId })) },
                    onEdit = { edit(it) },
                )
            }
            item { if (draft.targets.isNotEmpty()) OutlinedButton({ picking = true }, Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Icon(Icons.Rounded.Add, null); Spacer(Modifier.width(8.dp)); Text("Add exercises") } }
            if (draft.targets.size > 100) item { Text("Use at most 100 exercises in a template.", color = MaterialTheme.colorScheme.error) }
            if (draft.targets.any { it.exerciseId !in byId }) item { Text("An exercise is unavailable. Remove it before saving.", color = MaterialTheme.colorScheme.error) }
            if (duplicates) item { Text("Each exercise can appear once. Remove duplicate entries to save.", color = MaterialTheme.colorScheme.error) }
            if (error != null) item { Text(error.orEmpty(), color = MaterialTheme.colorScheme.error) }
        }
        Box(Modifier.padding(horizontal = 18.dp, vertical = 12.dp)) {
            PrimaryAction("Save template", {
                val routine = Routine(draft.id, draft.name.trim(), draft.targets.map { it.exerciseId }, targets.filterNotNull())
                if (!runPersistenceAction {
                    error = onSave(routine)
                    if (error == null) baseline = raw
                }) error = "Couldn't save the template. Free up storage and try again."
            }, enabled = valid)
        }
    }
    if (discard) ConfirmDialog("Discard template changes?", "Your saved templates stay as they are.", "Discard", { discard = false }, { discard = false; onBack() })
}

@Composable
fun TemplateLibraryScreen(
    data: AppData, exercises: List<Exercise>, onBack: () -> Unit, onCreate: () -> Unit,
    onEdit: (Routine) -> Unit, onStart: (Routine) -> String?, onInstall: (String) -> String?, onDelete: (String) -> Unit,
) {
    val starters = remember(exercises) { starterTemplateSplits(exercises) }
    val byId = remember(data.routines) { data.routines.associateBy { it.id } }
    var showStarters by rememberSaveable { mutableStateOf(data.routines.isEmpty()) }
    var seenCount by rememberSaveable { mutableIntStateOf(data.routines.size) }
    var selectedDay by rememberSaveable { mutableIntStateOf(0) }
    val listState = rememberLazyListState()
    var starterId by rememberSaveable { mutableStateOf("") }
    var splitId by rememberSaveable { mutableStateOf("") }
    var pendingName by rememberSaveable { mutableStateOf("") }
    var installing by remember { mutableStateOf(false) }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    var delete by remember { mutableStateOf<Routine?>(null) }
    LaunchedEffect(data.routines.size) {
        if (data.routines.size > seenCount) showStarters = false
        seenCount = data.routines.size
    }
    LaunchedEffect(data.templateSplits, pendingName) {
        if (pendingName.isNotEmpty()) data.templateSplits.lastOrNull { it.name == pendingName }?.let {
            splitId = it.id; starterId = ""; pendingName = ""; installing = false; showStarters = false
        }
    }
    val starter = starters.find { it.id == starterId }
    val split = data.templateSplits.find { it.id == splitId }
    val selectedRoutine = split?.days?.getOrNull(selectedDay)?.let(byId::get)
    LaunchedEffect(starterId, splitId, selectedDay, showStarters) { listState.scrollToItem(0) }
    fun back() { if (starterId.isNotEmpty() || splitId.isNotEmpty()) { starterId = ""; splitId = ""; selectedDay = 0; error = null } else onBack() }
    BackHandler(onBack = ::back)
    Column(Modifier.fillMaxSize()) {
        PageHeading(starter?.name ?: split?.name ?: "Templates", ::back,
            actions = { if (starter == null && split == null) IconButton(onCreate) { Icon(Icons.Rounded.Add, "Create template") } })
        if (starter == null && split == null) SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 8.dp)) {
            listOf(false to "Your templates", true to "Starter splits").forEachIndexed { index, (value, label) ->
                SegmentedButton(showStarters == value, { showStarters = value }, SegmentedButtonDefaults.itemShape(index, 2)) { Text(label) }
            }
        }
        if (starter != null || split != null) TemplateWeekStrip(
            starter?.days?.map { it?.name } ?: split!!.days.map { byId[it]?.name },
            selectedDay, { selectedDay = it }, Modifier.padding(horizontal = 18.dp, vertical = 8.dp))
        LazyColumn(Modifier.weight(1f), state = listState, contentPadding = PaddingValues(18.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
            if (starter != null || split != null) {
                items(listOf(selectedDay), key = { it }) { index ->
                    val suggested = starter?.days?.get(index)
                    val routine = split?.days?.get(index)?.let(byId::get)
                    val name = suggested?.name ?: routine?.name
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text("Day ${index + 1}", Modifier.width(64.dp), color = OF.muted, style = MaterialTheme.typography.labelLarge)
                            Text(name ?: "Rest", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                            if (routine != null) IconButton({ onEdit(routine) }) { Icon(Icons.Rounded.Edit, "Edit ${routine.name}") }
                        }
                        val prescriptions = suggested?.prescriptions ?: routine?.effectivePrescriptions().orEmpty()
                        val muscles = prescriptions.flatMap { target -> exercises.find { it.id == target.exerciseId }?.muscles.orEmpty() }.distinct()
                        if (muscles.isNotEmpty()) TemplateMuscleOverview(muscles)
                        if (prescriptions.isNotEmpty()) Text(
                            prescriptions.size.let { "$it ${if (it == 1) "exercise" else "exercises"}" } + " · " +
                                prescriptions.sumOf { it.sets }.let { "$it ${if (it == 1) "set" else "sets"}" }, color = OF.muted,
                            style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(vertical = 8.dp))
                        if (name == null) Box(Modifier.fillMaxWidth().padding(vertical = 48.dp), contentAlignment = Alignment.Center) {
                            Icon(Icons.Rounded.Bedtime, null, Modifier.size(48.dp), tint = OF.muted)
                        }
                        prescriptions.forEach { target ->
                            val exercise = exercises.find { it.id == target.exerciseId }
                            Row(Modifier.fillMaxWidth().padding(start = 8.dp), verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                if (exercise != null) ExerciseImage(exercise, Modifier.size(42.dp))
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(exercise?.title ?: "Unavailable exercise", style = MaterialTheme.typography.bodyLarge)
                                    Text(templateTargetSummary(TemplateTargetInput.from(target)), color = OF.muted, style = MaterialTheme.typography.labelMedium)
                                    if (target.note.isNotBlank()) Text(target.note, color = OF.muted, style = MaterialTheme.typography.bodySmall,
                                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }

                    }
                }
            } else {
                if (!showStarters && data.templateSplits.isNotEmpty()) {
                    item { SectionTitle("Your splits") }
                    items(data.templateSplits, key = { "split-${it.id}" }) { saved ->
                        TemplateSplitRow(saved.name, saved.days.map { byId[it]?.name }, { selectedDay = 0; splitId = saved.id })
                    }
                }
                if (!showStarters && data.routines.isNotEmpty()) {
                    item { SectionTitle("Your templates", "Create", onCreate) }
                    items(data.routines, key = { it.id }) { routine ->
                        Surface(Modifier.fillMaxWidth(), shape = OF.shape, color = OF.card) {
                            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(routine.name, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                                    IconButton({ onEdit(routine) }) { Icon(Icons.Rounded.Edit, "Edit ${routine.name}") }
                                    IconButton({ delete = routine }) { Icon(Icons.Rounded.DeleteOutline, "Delete ${routine.name}") }
                                }
                                Text(routine.exerciseIds.size.let { "$it ${if (it == 1) "exercise" else "exercises"}" } + " · " +
                                    routine.effectivePrescriptions().sumOf { it.sets }.let { "$it ${if (it == 1) "set" else "sets"}" }, color = OF.muted)
                                OutlinedButton({
                                    if (!runPersistenceAction { error = onStart(routine) })
                                        error = "Couldn't start the template. Free up storage and try again."
                                }, Modifier.fillMaxWidth().heightIn(min = 48.dp), enabled = data.active == null) { Text("Start ${routine.name}") }
                            }
                        }
                    }
                }
                if (showStarters) items(starters, key = { "starter-${it.id}" }) { preset ->
                    TemplateSplitRow(preset.name, preset.days.map { it?.name }, { selectedDay = 0; starterId = preset.id })
                }
                if (!showStarters && data.routines.isEmpty()) item {
                    Text("No templates yet", style = MaterialTheme.typography.titleLarge)
                    OutlinedButton({ showStarters = true }, Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("Browse starter splits") }
                }
                item { OutlinedButton(onCreate, Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Icon(Icons.Rounded.Add, null); Spacer(Modifier.width(8.dp)); Text("Create template") } }
            }
            if (error != null) item { Text(error.orEmpty(), color = MaterialTheme.colorScheme.error) }
        }
        if (selectedRoutine != null) Box(Modifier.padding(18.dp)) {
            PrimaryAction("Start ${selectedRoutine.name}", {
                if (!runPersistenceAction { error = onStart(selectedRoutine) })
                    error = "Couldn't start the template. Free up storage and try again."
            }, enabled = data.active == null)
        }
        if (starter != null) Box(Modifier.padding(18.dp)) {
            PrimaryAction(if (installing) "Adding templates" else "Use split", {
                if (!installing) {
                    installing = true
                    if (!runPersistenceAction {
                        error = onInstall(starter.id)
                        if (error == null) pendingName = starter.name else installing = false
                    }) {
                        error = "Couldn't add the templates. Free up storage and try again."
                        installing = false
                    }
                }
            }, enabled = !installing)
        }
    }
    delete?.let { routine -> ConfirmDialog("Delete ${routine.name}?", "Your saved workouts stay in History.", "Delete", { delete = null }, {
        if (!runPersistenceAction { onDelete(routine.id); delete = null })
            error = "Couldn't delete the template. Free up storage and try again."
    }) }
}
