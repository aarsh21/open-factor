package org.openfactor.app

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters

/** Stable reverse chronology, independent of the order imported backups used. */
internal fun workoutHistoryDays(history: List<Workout>, selected: LocalDate? = null): List<Pair<LocalDate, List<Workout>>> =
    history.distinctBy { it.id }.sortedByDescending { it.startedAt }.groupBy { it.localDate() }.toList()
        .filter { selected == null || it.first == selected }

internal fun historyDuration(seconds: Long): String = if (seconds >= 3600)
    "%d:%02d:%02d".format(seconds / 3600, seconds % 3600 / 60, seconds % 60)
else "%d:%02d".format(seconds / 60, seconds % 60)

@Composable
fun HistoryScreen(
    history: List<Workout>,
    exercises: List<Exercise>,
    onBack: () -> Unit,
    onDetail: (String) -> Unit,
    onSaveTemplate: (Routine) -> Unit,
    prefs: Preferences = Preferences(),
    onRepeat: ((String) -> Unit)? = null,
    onStart: (() -> Unit)? = null,
) {
    val today = rememberToday()
    var weekOffset by rememberSaveable { mutableIntStateOf(0) }
    var selectedDate by rememberSaveable { mutableStateOf<String?>(null) }
    val first = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).plusWeeks(weekOffset.toLong())
    val selected = selectedDate?.let(LocalDate::parse)
    val days = remember(history) { workoutHistoryDays(history) }
    val groups = remember(days, selected) { days.filter { selected == null || it.first == selected } }
    val catalog = remember(exercises) { exercises.associateBy { it.id } }
    val dates = remember(days) { days.toMap() }
    val thisYear = remember { DateTimeFormatter.ofPattern("EEEE, d MMMM") }
    val otherYears = remember { DateTimeFormatter.ofPattern("EEEE, d MMMM yyyy") }
    Column(Modifier.fillMaxSize()) {
        PageHeading("Workout history", onBack)
        LazyColumn(
            Modifier.weight(1f),
            contentPadding = PaddingValues(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(first.format(DateTimeFormatter.ofPattern("MMMM yyyy")), Modifier.weight(1f), style = SectionStyle)
                        IconButton({ weekOffset--; selectedDate = null }, enabled = weekOffset > -520) {
                            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, "Previous history week")
                        }
                        IconButton({ weekOffset++; selectedDate = null }, enabled = weekOffset < 0) {
                            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, "Next history week")
                        }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        repeat(7) { index ->
                            val day = first.plusDays(index.toLong())
                            val saved = dates[day].orEmpty()
                            val isSelected = day == selected
                            Column(
                                Modifier.weight(1f).clip(OF.field)
                                    .clickable { selectedDate = if (isSelected) null else day.toString() }
                                    .padding(vertical = 10.dp).semantics(mergeDescendants = true) {
                                        contentDescription = "$day, ${saved.size} workouts${if (isSelected) ", selected" else ""}"
                                    },
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(day.format(DateTimeFormatter.ofPattern("EEEEE")), color = OF.muted, style = MaterialTheme.typography.labelMedium)
                                Box(Modifier.size(36.dp).background(if (isSelected) MaterialTheme.colorScheme.primary else androidx.compose.ui.graphics.Color.Transparent, RoundedCornerShape(50)),
                                    contentAlignment = Alignment.Center) {
                                    Text(day.dayOfMonth.toString(), style = MaterialTheme.typography.titleMedium,
                                        color = if (isSelected) MaterialTheme.colorScheme.onPrimary else if (day == today) MaterialTheme.colorScheme.primary else OF.muted)
                                }
                                Text(if (saved.isEmpty()) "·" else "${saved.sumOf { it.elapsedSeconds(it.finishedAt ?: it.startedAt) } / 60}m",
                                    style = MaterialTheme.typography.labelSmall, color = if (saved.isEmpty()) OF.muted else OF.complete)
                            }
                        }
                    }
                }
            }
            item {
                Row(Modifier.padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(if (selected == null) "Past workouts" else selected.format(DateTimeFormatter.ofPattern("d MMMM")),
                        Modifier.weight(1f), style = SectionStyle)
                    if (selected != null) TextButton({ selectedDate = null }) { Text("Show all") }
                }
            }
            if (groups.isEmpty()) item {
                Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 24.dp), horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    Icon(Icons.Rounded.History, null, Modifier.size(40.dp), tint = OF.muted)
                    Text(if (history.isEmpty()) "No workouts yet" else "No workouts on this day", style = MaterialTheme.typography.titleMedium)
                    if (onStart != null) PrimaryAction("Start workout", onStart, icon = Icons.Rounded.Add)
                    else if (selected != null) TextButton({ selectedDate = null }) { Text("Show all workouts") }
                }
            }
            groups.forEach { (day, workouts) ->
                item(key = "date:$day", contentType = "date") {
                    Text(day.format(if (day.year == today.year) thisYear else otherYears),
                        Modifier.padding(horizontal = 18.dp).padding(top = 10.dp), color = OF.muted, style = MaterialTheme.typography.titleSmall)
                }
                items(workouts, key = { it.id }, contentType = { "workout" }) { workout ->
                    HistoryWorkoutRow(workout, catalog, prefs, onOpen = { onDetail(workout.id) },
                        onRepeat = onRepeat?.let { repeat -> { repeat(workout.id) } }, onSaveTemplate = onSaveTemplate)
                }
            }
        }
    }
}

@Composable
private fun HistoryWorkoutRow(
    workout: Workout,
    catalog: Map<String, Exercise>,
    prefs: Preferences,
    onOpen: () -> Unit,
    onRepeat: (() -> Unit)?,
    onSaveTemplate: (Routine) -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    val totals = remember(workout, catalog) { muscleWorkloads(listOf(workout), catalog).filter { it.weightedSets > 0 }.associate { it.muscle to it.weightedSets } }
    val names = remember(workout, catalog) { workout.exercises.map { catalog[it.exerciseId]?.name ?: it.exerciseName ?: "Custom exercise" } }
    val sets = remember(workout) { workout.completedWorkingSets() }
    val volume = remember(workout, prefs.pounds) { workout.volumeKg().displayVolume(prefs.pounds) }
    val described = remember(workout) { "Open ${workout.name}, ${workout.localDate()}, $sets working sets" }
    Column(Modifier.fillMaxWidth().actionRow(onClick = onOpen).semantics { contentDescription = described }) {
        Row(Modifier.padding(start = Gutter, end = 4.dp, top = 8.dp, bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            TrainingMuscleMap(totals, Modifier.size(48.dp, 74.dp))
            Column(Modifier.weight(1f).padding(top = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(workout.name, style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(listOf(counted(sets, "set"), volume,
                    "${workout.elapsedSeconds(workout.finishedAt ?: workout.startedAt) / 60} min").joinToString(" · "),
                    style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"))
                Text(names.take(3).joinToString(", ") + if (names.size > 3) " and ${names.size - 3} more" else "",
                    color = OF.muted, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
            }
            Box {
                IconButton({ menu = true }) { Icon(Icons.Rounded.MoreVert, "Actions for ${workout.name}", tint = OF.muted) }
                DropdownMenu(menu, { menu = false }) {
                    DropdownMenuItem(text = { Text("Open workout") }, onClick = { menu = false; onOpen() }, leadingIcon = { Icon(Icons.Rounded.OpenInNew, null) })
                    if (onRepeat != null) DropdownMenuItem(text = { Text("Repeat workout") }, onClick = { menu = false; onRepeat() }, leadingIcon = { Icon(Icons.Rounded.Replay, null) })
                    val template = remember(workout) { workout.asTemplate() }
                    if (template.validationError() == null && template.exerciseIds.all(catalog::containsKey)) DropdownMenuItem(
                        text = { Text("Save as workout template") },
                        onClick = { menu = false; onSaveTemplate(template) },
                        leadingIcon = { Icon(Icons.Rounded.BookmarkAdd, null) },
                    )
                }
            }
        }
    }
}
