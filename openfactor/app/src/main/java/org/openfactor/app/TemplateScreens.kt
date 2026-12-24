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
    var page by rememberSaveable(initial?.id) { mutableStateOf<TemplatePage>(TemplatePage.Editor) }
    fun closePreview() { page = (page as? TemplatePage.Preview)?.from ?: TemplatePage.Editor }
    var expanded by rememberSaveable { mutableStateOf("") }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    val pickerState = rememberSaveableStateHolder()
    fun change(value: TemplateEditorInput) { raw = value.json(); error = null }
    fun hasReps(id: String) = byId[id]?.loggingMetrics()?.any { it.isReps } == true
    fun add(id: String) {
        if (draft.targets.none { it.exerciseId == id }) change(draft.copy(targets = draft.targets + TemplateTargetInput.from(
            TemplateExercise(id, repsMin = 8.takeIf { hasReps(id) }, repsMax = 12.takeIf { hasReps(id) }))))
    }
    fun leave() { if (raw != baseline) page = TemplatePage.Discard else onBack() }
    BackHandler {
        when { page is TemplatePage.Preview -> closePreview(); page == TemplatePage.Picker -> page = TemplatePage.Editor; else -> leave() }
    }
    val inspected = (page as? TemplatePage.Preview)?.let { byId[it.id] }
    if (inspected != null && preview != null) {
        key(inspected.id) { preview(inspected, { closePreview() }, { add(inspected.id); closePreview() }) }
        return
    }
    if (page == TemplatePage.Picker) {
        pickerState.SaveableStateProvider("template-picker") {
            ExerciseLibrary(exercises, favorites, onFavorite,
                onDetail = { id -> if (preview != null) page = TemplatePage.Preview(id, TemplatePage.Picker) else {
                    if (draft.targets.any { it.exerciseId == id }) change(draft.copy(targets = draft.targets.filterNot { it.exerciseId == id })) else add(id)
                } },
                onBack = { page = TemplatePage.Editor }, onCustom = {}, picking = true, gyms = gyms,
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
                InputField(draft.name, { change(draft.copy(name = it)) }, Modifier.fillMaxWidth(),
                    label = { Text("Template name") }, singleLine = true, isError = draft.name.length > 80,
                    supportingText = if (draft.name.length > 80) ({ Text("Use 80 characters or fewer.") }) else null)
            }
            if (muscles.isNotEmpty()) item { TemplateMuscleOverview(muscles) }
            item {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(draft.targets.size.let { "$it ${if (it == 1) "exercise" else "exercises"}" }, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                    FilledTonalIconButton({ page = TemplatePage.Picker }, Modifier.size(48.dp)) { Icon(Icons.Rounded.Add, "Add exercises") }
                }
            }
            if (draft.targets.isEmpty()) item {
                Column(Modifier.fillMaxWidth().padding(vertical = 28.dp), horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(18.dp)) {
                    Icon(Icons.Rounded.FitnessCenter, null, Modifier.size(40.dp), tint = OF.muted)
                    Text("Choose your first exercise", style = MaterialTheme.typography.titleMedium)
                    QuietButton({ page = TemplatePage.Picker }, Modifier.heightIn(min = 48.dp)) { Text("Add exercises") }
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
                    onPreview = { page = TemplatePage.Preview(input.exerciseId, TemplatePage.Editor) },
                    onToggleExpanded = { expanded = if (expanded == input.rowId) "" else input.rowId },
                    onMove = { delta ->
                        change(draft.copy(targets = draft.targets.toMutableList().apply { java.util.Collections.swap(this, index, index + delta) }))
                    },
                    onRemove = { change(draft.copy(targets = draft.targets.filterNot { it.rowId == input.rowId })) },
                    onEdit = { edit(it) },
                )
            }
            item { if (draft.targets.isNotEmpty()) QuietButton({ page = TemplatePage.Picker }, Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Icon(Icons.Rounded.Add, null); Spacer(Modifier.width(8.dp)); Text("Add exercises") } }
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
    if (page == TemplatePage.Discard) ConfirmDialog("Discard template changes?", "Your saved templates stay as they are.", "Discard", { page = TemplatePage.Editor }, { page = TemplatePage.Editor; onBack() })
}

@Composable
fun TemplateLibraryScreen(
    data: AppData, exercises: List<Exercise>, onBack: () -> Unit, onCreate: () -> Unit,
    onEdit: (Routine) -> Unit, onStart: (Routine) -> String?, onInstall: (String) -> SplitInstallation, onDelete: (String) -> Unit,
) {
    val starters = remember(exercises) { starterTemplateSplits(exercises) }
    val byId = remember(data.routines) { data.routines.associateBy { it.id } }
    val catalog = remember(exercises) { exercises.associateBy { it.id } }
    var showStarters by rememberSaveable { mutableStateOf(data.routines.isEmpty()) }
    var seenCount by rememberSaveable { mutableIntStateOf(data.routines.size) }
    var selectedDay by rememberSaveable { mutableIntStateOf(0) }
    val listState = rememberLazyListState()
    var selection by rememberSaveable { mutableStateOf<SplitSelection>(SplitSelection.Library) }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    var delete by remember { mutableStateOf<Routine?>(null) }
    LaunchedEffect(data.routines.size) {
        if (data.routines.size > seenCount) showStarters = false
        seenCount = data.routines.size
    }
    val starter = starters.find { it.id == (selection as? SplitSelection.Starter)?.id }
    val split = data.templateSplits.find { it.id == (selection as? SplitSelection.Saved)?.id }
    val selectedRoutine = split?.days?.getOrNull(selectedDay)?.let(byId::get)
    LaunchedEffect(selection, selectedDay, showStarters) { listState.scrollToItem(0) }
    fun back() {
        if (selection == SplitSelection.Library) onBack()
        else { selection = SplitSelection.Library; selectedDay = 0; error = null }
    }
    BackHandler { back() }
    Column(Modifier.fillMaxSize()) {
        PageHeading(starter?.name ?: split?.name ?: "Templates", ::back,
            actions = { if (starter == null && split == null) IconButton(onCreate) { Icon(Icons.Rounded.Add, "Create template") } })
        if (starter == null && split == null) SegmentedChoice(listOf(false to "Your templates", true to "Starter splits"),
            showStarters, { showStarters = it }, Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 8.dp))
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
                        TemplateSplitRow(saved.name, saved.days.map { byId[it]?.name }, { selectedDay = 0; selection = SplitSelection.Saved(saved.id) })
                    }
                }
                if (!showStarters && data.routines.isNotEmpty()) {
                    if (data.templateSplits.isNotEmpty()) item { SectionTitle("Templates") }
                    items(data.routines, key = { it.id }) { routine ->
                        TemplateRow(
                            routine, catalog, data.active == null,
                            onStart = {
                                if (!runPersistenceAction { error = onStart(routine) })
                                    error = "Couldn't start the template. Free up storage and try again."
                            },
                            onExercise = null, onEdit = { onEdit(routine) }, onDelete = { delete = routine },
                            modifier = Modifier.bleed(),
                        )
                    }
                }
                if (showStarters) items(starters, key = { "starter-${it.id}" }) { preset ->
                    TemplateSplitRow(preset.name, preset.days.map { it?.name }, { selectedDay = 0; selection = SplitSelection.Starter(preset.id) })
                }
                if (!showStarters && data.routines.isEmpty()) item {
                    Text("No templates yet", style = MaterialTheme.typography.titleLarge)
                    QuietButton({ showStarters = true }, Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("Browse starter splits") }
                }
                item { QuietButton(onCreate, Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Icon(Icons.Rounded.Add, null); Spacer(Modifier.width(8.dp)); Text("Create template") } }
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
            PrimaryAction("Use split", {
                if (selection is SplitSelection.Starter && !runPersistenceAction {
                    when (val result = onInstall(starter.id)) {
                        is SplitInstallation.Installed -> {
                            selection = SplitSelection.Saved(result.id)
                            showStarters = false
                            error = null
                        }
                        is SplitInstallation.Rejected -> error = result.reason
                    }
                }) error = "Couldn't add the templates. Free up storage and try again."
            })
        }
    }
    delete?.let { routine -> ConfirmDialog("Delete ${routine.name}?", "Your saved workouts stay in History.", "Delete", { delete = null }, {
        if (!runPersistenceAction { onDelete(routine.id); delete = null })
            error = "Couldn't delete the template. Free up storage and try again."
    }) }
}

private sealed interface TemplatePage : java.io.Serializable {
    data object Editor : TemplatePage
    data object Picker : TemplatePage
    data object Discard : TemplatePage
    data class Preview(val id: String, val from: TemplatePage) : TemplatePage
}

private sealed interface SplitSelection : java.io.Serializable {
    data object Library : SplitSelection
    data class Starter(val id: String) : SplitSelection
    data class Saved(val id: String) : SplitSelection
}
