package org.openfactor.app

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

internal class TemplateLibraryActions(
    val onCreate: () -> Unit,
    val onOpen: (android.net.Uri) -> Unit,
    val onEdit: (Routine) -> Unit,
    /** With the split and the day it was started from, when it was. */
    val onStart: (Routine, String?, Int) -> String?,
    val onInstall: (String) -> SplitInstallation,
    val onDelete: (String) -> Unit,
    val onSaveSplit: (TemplateSplit) -> String?,
    val onDeleteSplit: (TemplateSplit) -> Unit,
)

/** Every way to plan training in one list: the weeks someone follows, the workouts in them, and weeks ready to use. */
@Composable
internal fun TemplateLibraryScreen(data: AppData, exercises: List<Exercise>, onBack: () -> Unit, actions: TemplateLibraryActions) {
    val starters = remember(exercises) { starterTemplateSplits(exercises) }
    val byId = remember(data.routines) { data.routines.associateBy { it.id } }
    val catalog = remember(exercises) { exercises.associateBy { it.id } }
    var selectedDay by rememberSaveable { mutableIntStateOf(0) }
    val listState = rememberLazyListState()
    var selection by rememberSaveable { mutableStateOf<SplitSelection>(SplitSelection.Library) }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(actions.onOpen) }
    var delete by remember { mutableStateOf<Routine?>(null) }
    fun open(next: SplitSelection) { selection = next; selectedDay = 0; error = null }
    fun start(routine: Routine, split: TemplateSplit? = null) {
        if (!runPersistenceAction { error = actions.onStart(routine, split?.id, selectedDay) }) error = "Couldn't start the template. Free up storage and try again."
    }
    val here = selection
    if (here is SplitSelection.Edit) {
        val saved = data.templateSplits.find { it.id == here.id }
        SplitEditor(saved, here.id, data.routines,
            onBack = { open(if (saved == null) SplitSelection.Library else SplitSelection.Saved(here.id)) },
            onSave = { split -> actions.onSaveSplit(split).also { if (it == null) open(SplitSelection.Saved(split.id)) } },
            onDelete = saved?.let { split -> { open(SplitSelection.Library); actions.onDeleteSplit(split) } })
        return
    }
    val starter = starters.find { it.id == (here as? SplitSelection.Starter)?.id }
    val split = data.templateSplits.find { it.id == (here as? SplitSelection.Saved)?.id }
    val selectedRoutine = split?.days?.getOrNull(selectedDay)?.let(byId::get)
    LaunchedEffect(selection, selectedDay) { if (selection != SplitSelection.Library) listState.scrollToItem(0) }
    // The list holds its place by what is in view, so a split that comes back above it would come back unseen.
    val splits = data.templateSplits.size
    var shown by remember { mutableIntStateOf(splits) }
    LaunchedEffect(splits) { if (splits > shown && selection == SplitSelection.Library) listState.animateScrollToItem(0); shown = splits }
    fun back() = if (starter == null && split == null) onBack() else open(SplitSelection.Library)
    BackHandler { back() }
    Column(Modifier.fillMaxSize()) {
        PageHeading(starter?.name ?: split?.name ?: "Templates", ::back, actions = {
            if (split != null) RoundAction(Icons.Rounded.Edit, "Edit split") { open(SplitSelection.Edit(split.id)) }
            else if (starter == null) RoundAction(Icons.Rounded.Add, "Create template", actions.onCreate)
        })
        if (starter != null || split != null) TemplateWeekStrip(
            starter?.days?.map { it?.name } ?: split!!.days.map { byId[it]?.name },
            selectedDay, { selectedDay = it }, Modifier.padding(horizontal = 6.dp, vertical = 8.dp))
        LazyColumn(Modifier.weight(1f), state = listState, contentPadding = PaddingValues(18.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
            if (starter != null || split != null) items(listOf(selectedDay), key = { it }) { index ->
                val routine = split?.days?.get(index)?.let(byId::get)
                val suggested = starter?.days?.get(index)
                SplitDay(index, suggested?.name ?: routine?.name, suggested?.prescriptions ?: routine?.effectivePrescriptions().orEmpty(),
                    catalog, onEdit = routine?.let { { actions.onEdit(it) } })
            } else {
                if (data.templateSplits.isNotEmpty()) item(key = "splits") { SectionTitle("Your splits") }
                items(data.templateSplits, key = { "split-${it.id}" }) { saved ->
                    Box(Modifier.itemMotion(this)) {
                        TemplateSplitRow(saved.name, saved.days.map { byId[it]?.name }) { open(SplitSelection.Saved(saved.id)) }
                    }
                }
                if (data.routines.isNotEmpty()) item(key = "templates") { SectionTitle("Your templates") }
                items(data.routines, key = { "routine-${it.id}" }) { routine ->
                    TemplateRow(routine, catalog, data.active == null, onStart = { start(routine) }, onExercise = null,
                        onEdit = { actions.onEdit(routine) }, onDelete = { delete = routine }, modifier = Modifier.itemMotion(this).bleed())
                }
                item(key = "new") {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        // A split is a week of templates: without one there is nothing to put in it.
                        if (data.routines.isNotEmpty()) QuietAction("New split", null, { open(SplitSelection.Edit(newId())) }, Modifier.weight(1f))
                        QuietAction("New template", null, actions.onCreate, Modifier.weight(1f))
                    }
                }
                item(key = "open-template") {
                    TextButton({
                        try { picker.launch(arrayOf("*/*")) }
                        catch (_: android.content.ActivityNotFoundException) { error = "Couldn’t open the file picker." }
                    }) { Text("Open template file") }
                }
                val ready = starters.filter { preset -> data.templateSplits.none { it.name == preset.name } }
                if (ready.isNotEmpty()) item(key = "ready") { SectionTitle("Ready-made splits") }
                items(ready, key = { "starter-${it.id}" }) { preset ->
                    Box(Modifier.itemMotion(this)) {
                        TemplateSplitRow(preset.name, preset.days.map { it?.name }) { open(SplitSelection.Starter(preset.id)) }
                    }
                }
            }
            if (error != null) item { Text(error.orEmpty(), color = MaterialTheme.colorScheme.error) }
        }
        if (selectedRoutine != null && data.active == null) Box(Modifier.padding(18.dp)) {
            PrimaryAction("Start ${selectedRoutine.name}", { start(selectedRoutine, split) })
        }
        if (starter != null) Box(Modifier.padding(18.dp)) {
            PrimaryAction("Use split", {
                if (!runPersistenceAction {
                    when (val result = actions.onInstall(starter.id)) {
                        is SplitInstallation.Installed -> { selection = SplitSelection.Saved(result.id); error = null }
                        is SplitInstallation.Rejected -> error = result.reason
                    }
                }) error = "Couldn't add the templates. Free up storage and try again."
            })
        }
    }
    delete?.let { routine -> ConfirmDialog("Delete ${routine.name}?", "Your saved workouts stay in History.", "Delete", { delete = null }, {
        if (!runPersistenceAction { actions.onDelete(routine.id); delete = null })
            error = "Couldn't delete the template. Free up storage and try again."
    }) }
}

@Composable
private fun SplitDay(index: Int, name: String?, targets: List<TemplateExercise>, catalog: Map<String, Exercise>, onEdit: (() -> Unit)?) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Day ${index + 1}", Modifier.width(64.dp), color = OF.muted, style = MaterialTheme.typography.labelLarge)
            Text(name ?: "Rest", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
            if (onEdit != null) IconButton(onEdit) { Icon(Icons.Rounded.Edit, "Edit $name") }
        }
        val muscles = targets.flatMap { catalog[it.exerciseId]?.muscles.orEmpty() }.distinct()
        if (muscles.isNotEmpty()) TemplateMuscleOverview(muscles)
        if (targets.isNotEmpty()) Text("${counted(targets.size, "exercise")} · ${counted(targets.sumOf { it.sets }, "set")}",
            Modifier.padding(vertical = 8.dp), color = OF.muted, style = MaterialTheme.typography.labelLarge)
        if (name == null) Box(Modifier.fillMaxWidth().padding(vertical = 48.dp), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.Bedtime, null, Modifier.size(48.dp), tint = OF.muted)
        }
        targets.forEach { target ->
            val exercise = catalog[target.exerciseId]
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

private sealed interface SplitSelection : java.io.Serializable {
    data object Library : SplitSelection { private fun readResolve(): Any = Library }
    data class Starter(val id: String) : SplitSelection
    data class Saved(val id: String) : SplitSelection
    /** The id a new split will have, or the one it has. */
    data class Edit(val id: String) : SplitSelection
}
