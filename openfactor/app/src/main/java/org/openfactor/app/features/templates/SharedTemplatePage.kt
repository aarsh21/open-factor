package org.openfactor.app

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun ShareTemplate(routine: Routine, catalog: Map<String, Exercise>, close: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var notes by rememberSaveable { mutableStateOf(false) }
    var sending by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    FullPage(close) {
        TemplatePreview("Share template", routine, catalog, close, notes, error,
            options = {
                if (routine.prescriptions.any { it.note.isNotBlank() }) {
                    Row(Modifier.fillMaxWidth().toggleable(notes, role = Role.Switch) { notes = it }.padding(horizontal = Gutter, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Include template notes", Modifier.weight(1f))
                        Switch(notes, null)
                    }
                }
            }) {
            if (sending) CircularProgressIndicator() else PrimaryAction("Share file", {
                if (!sending) {
                    sending = true
                    scope.launch {
                        try {
                            val send = templateShareIntent(context, routine, catalog, notes)
                            context.startActivity(Intent.createChooser(send, null))
                            close()
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (_: Exception) {
                            error = "Couldn’t share this template."
                        } finally {
                            sending = false
                        }
                    }
                }
            })
        }
    }
}

@Composable
internal fun TemplateFileStatus(failed: Boolean, close: () -> Unit) {
    Column(Modifier.fillMaxSize()) {
        PageHeading("Shared template", close)
        Box(Modifier.fillMaxSize().padding(Gutter), contentAlignment = Alignment.Center) {
            if (failed) Text("Couldn’t open this file as an Open Factor template.") else CircularProgressIndicator()
        }
    }
}

@Composable
internal fun ReceiveTemplate(file: SharedTemplate, data: AppData, exercises: List<Exercise>, close: () -> Unit,
    add: (TemplatePlacement?) -> String?) {
    val catalog = remember(file, exercises) { (exercises + file.custom).associateBy { it.id } }
    var choosing by rememberSaveable { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    if (!choosing) {
        TemplatePreview("Shared template", file.routine, catalog, close, true, error) {
            TextButton({ error = add(null) }) { Text("Save template only") }
            PrimaryAction("Add to split", { choosing = true; error = null })
        }
    } else {
        ChooseTemplateDay(file.routine, data, close, add)
    }
}

@Composable
private fun TemplatePreview(
    title: String, routine: Routine, catalog: Map<String, Exercise>, close: () -> Unit, notes: Boolean, error: String?,
    options: @Composable () -> Unit = {}, actions: @Composable () -> Unit,
) {
    val targets = remember(routine) { routine.effectivePrescriptions() }
    Column(Modifier.fillMaxSize()) {
        PageHeading(title, close)
        LazyColumn(Modifier.weight(1f)) {
            item {
                val ink = MaterialTheme.colorScheme.onPrimary
                Column(Modifier.fillMaxWidth().background(OF.accent).padding(Gutter), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(routine.name, color = ink, style = PosterTitle.copy(fontSize = 44.sp, lineHeight = 46.sp))
                    Text("${counted(targets.size, "exercise")} · ${counted(targets.sumOf { it.sets }, "set")}", color = ink)
                }
                options()
                Spacer(Modifier.height(8.dp))
            }
            items(targets, key = { it.exerciseId }) { target ->
                val exercise = catalog.getValue(target.exerciseId)
                Row(Modifier.fillMaxWidth().padding(horizontal = Gutter, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    ExerciseImage(exercise, Modifier.size(44.dp))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(exercise.title, style = MaterialTheme.typography.titleMedium)
                        val rest = target.restSeconds?.let { if (it == 0) "No rest" else "${it}s rest" }
                        val summary = templateTargetSummary(TemplateTargetInput.from(target))
                        Text(listOfNotNull(summary, rest).joinToString(" · "), color = OF.muted, style = MaterialTheme.typography.bodyMedium)
                        if (exercise.custom) Text("Custom · ${exercise.loggingMetrics().joinToString { it.catalogName }} · ${exercise.equipment}",
                            color = OF.muted, style = MaterialTheme.typography.bodyMedium)
                        if (notes && target.note.isNotBlank()) Text(target.note, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }
        Column(Modifier.fillMaxWidth().padding(horizontal = Gutter, vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            actions()
        }
    }
}

/** Choosing a filled day replaces only its place in the week. Both workouts remain in Templates. */
@Composable
private fun ChooseTemplateDay(routine: Routine, data: AppData, close: () -> Unit, add: (TemplatePlacement?) -> String?) {
    val names = remember(data.routines) { data.routines.associate { it.id to it.name } }
    var splitId by rememberSaveable { mutableStateOf<String?>(if (data.templateSplits.isEmpty()) "" else null) }
    var day by rememberSaveable { mutableIntStateOf(0) }
    var error by remember { mutableStateOf<String?>(null) }
    val split = data.templateSplits.find { it.id == splitId }
    val fresh = splitId == ""
    Column(Modifier.fillMaxSize()) {
        PageHeading(when {
            fresh -> "New split"
            split != null -> "Choose day"
            else -> "Add to split"
        }, close)
        if (split == null && !fresh) {
            LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(Gutter), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                items(data.templateSplits, key = { it.id }) { week ->
                    TemplateSplitRow(week.name, week.days.map { names[it] }) {
                        splitId = week.id
                        day = week.days.indexOf(null)
                    }
                }
                item { QuietAction("New split", null, { splitId = ""; day = 0 }, Modifier.fillMaxWidth()) }
            }
            return
        }
        val days = split?.days?.map { names[it] } ?: List(7) { null }
        val proposed = days.mapIndexed { index, name -> if (index == day) routine.name else name }
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            item {
                Text(split?.name ?: routine.name, Modifier.padding(horizontal = Gutter), style = SectionStyle)
                TemplateWeekStrip(proposed, day.takeIf { it >= 0 }, { day = it; error = null }, Modifier.padding(horizontal = 6.dp, vertical = 8.dp))
            }
            if (day >= 0) item {
                Column(Modifier.fillMaxWidth().background(OF.accent).padding(Gutter), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    val ink = MaterialTheme.colorScheme.onPrimary
                    Text("Day ${day + 1}", color = ink)
                    Text(routine.name, style = SectionStyle, color = ink)
                    days[day]?.let { Text("Replaces $it", color = ink) }
                }
            }
            if (data.templateSplits.isNotEmpty()) item {
                TextButton({ splitId = null; error = null }, Modifier.padding(horizontal = 6.dp)) { Text("Choose another split") }
            }
        }
        if (day >= 0) Column(Modifier.padding(horizontal = Gutter, vertical = 12.dp)) {
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            PrimaryAction(if (days[day] == null) "Add to day ${day + 1}" else "Replace day ${day + 1}",
                { error = add(TemplatePlacement(split, day)) })
        }
    }
}
