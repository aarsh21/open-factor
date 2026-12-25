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

private sealed interface TemplatePage : java.io.Serializable {
    data object Editor : TemplatePage
    data object Picker : TemplatePage
    data object Discard : TemplatePage
    data class Preview(val id: String, val from: TemplatePage) : TemplatePage
}
