package org.openfactor.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters

@Composable
internal fun DashboardTiles(
    data: AppData,
    exercises: List<Exercise>,
    section: DashboardSection,
    onDetail: (String) -> Unit,
    onChart: (String) -> Unit,
    onHistory: () -> Unit,
    onBodyData: () -> Unit,
    onHealthConnect: (() -> Unit)? = null,
    onLogWeight: (() -> Unit)? = null,
) {
    val selected = data.preferences.dashboard.selected(section)
    if (
        selected.isEmpty() ||
            (section == DashboardSection.INSIGHTS && !data.preferences.showInsights) ||
            (section == DashboardSection.HABITS && !data.preferences.showHabits)
    )
        return
    val today = rememberToday()
    Column(Modifier.padding(horizontal = 18.dp)) {
        when (section) {
            DashboardSection.INSIGHTS -> {
                Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    selected.forEach { key ->
                        if (key == "trend") WeightTrend(data, { onChart("weight") }, onLogWeight ?: onBodyData)
                        else OpenRows { DashboardRow("Workouts", "${remember(data.history) { data.history.distinctBy { it.id }.size }} saved") { onHistory() } }
                    }
                }
            }
            DashboardSection.HABITS -> {
                SectionTitle(section.label)
                OpenRows(inset = Gutter) {
                    selected.forEach { key ->
                        val weighIn = key == "weighIn"
                        val dates = remember(data.scaleWeights, data.history, today, key) {
                            if (weighIn) data.scaleWeights.map { it.date }.filter { !it.isAfter(today) }.toSet()
                            else data.history.filter { it.completedSets() > 0 }.mapTo(HashSet()) { it.localDate() }.apply { removeAll { it > today } }
                        }
                        val monday = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
                        val days = (0L..6L).map(monday::plusDays)
                        val goal = data.preferences.weeklyWorkoutGoal
                        HabitRow(
                            if (weighIn) "Weigh-in" else "Workouts",
                            if (!weighIn && goal != null) {
                                val count = remember(data.history, monday, today) { data.copy(active = null).trainingWorkouts(monday..today).count { it.completedSets() > 0 } }
                                "$count of $goal workouts"
                            } else counted(days.count { it in dates }, "day") + " this week",
                            days, dates, if (weighIn) onBodyData else onHistory,
                        )
                    }
                }
            }
            DashboardSection.BODY -> {
                val series = remember(data.scaleWeights, data.bodyMeasurements, data.preferences, selected, today) {
                    data.bodyChartSeries().filter {
                        it.key in selected && data.preferences.dataVisibility.isVisible(it.key) &&
                            it.points.any { point -> !point.date.isAfter(today) } &&
                            (it.key != "weight" || "trend" !in data.preferences.dashboard.insights || !data.preferences.showInsights)
                    }.sortedBy { selected.indexOf(it.key) }
                }
                if (series.isNotEmpty()) {
                    SectionTitle(section.label, "History", onBodyData)
                    OpenRows {
                        series.forEach { metric ->
                            val last =
                                metric.points
                                    .filter { !it.date.isAfter(LocalDate.now()) }
                                    .maxByOrNull { it.date }
                            DashboardRow(
                                metric.label,
                                last?.let {
                                    "${it.value.bodyNumber()} ${metric.unit} · ${it.date}"
                                } ?: "No readings yet",
                            ) {
                                onChart(metric.key)
                            }
                        }
                    }
                }
            }
            DashboardSection.MUSCLES -> {
                val counts = remember(data.active, data.history, exercises, today) {
                    val monday = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
                    muscleWorkloads(data.trainingWorkouts(monday..today), exercises)
                        .associate { it.muscle to it.weightedSets }
                }
                SectionTitle(section.label)
                OpenRows {
                    selected.forEach { muscle ->
                        val count = counts[muscle] ?: 0.0
                        DashboardRow(muscle, "${count.bodyNumber()} weighted sets this week") {
                            onDetail("muscle:$muscle")
                        }
                    }
                }
            }
            DashboardSection.EXERCISES -> {
                val catalog = remember(exercises) { exercises.associateBy { it.id } }
                val counts = remember(data.history, today) { recordedExerciseSets(data.history, today) }
                SectionTitle(section.label)
                OpenRows {
                    selected.forEach { id ->
                        val exercise = catalog[id]
                        val sets = counts[id] ?: 0
                        DashboardRow(
                            exercise?.title ?: "Unavailable exercise",
                            "$sets recorded working sets",
                        ) {
                            onDetail("exercise:$id")
                        }
                    }
                }
            }
            DashboardSection.GENERAL -> StepsPanel(data.healthConnect, data.preferences.stepGoal, onHealthConnect)
        }
    }
}

/** Seven marks on the same columns as the training week: a solid block is a day it happened. */
@Composable
private fun HabitRow(title: String, summary: String, days: List<LocalDate>, done: Set<LocalDate>, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.padding(horizontal = Gutter), verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            Text(summary, color = OF.muted, style = MaterialTheme.typography.bodyMedium)
        }
        val idle = OF.line
        val filled = OF.complete
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            days.forEach { date ->
                val on = date in done
                Column(Modifier.weight(1f).semantics(mergeDescendants = true) { contentDescription = "$date: ${if (on) "logged" else "not logged"}" },
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Canvas(Modifier.fillMaxWidth().height(14.dp)) {
                        val tall = if (on) size.height else 3.dp.toPx()
                        drawRoundRect(if (on) filled else idle, Offset(0f, size.height - tall), Size(size.width, tall), CornerRadius(3.dp.toPx()))
                    }
                    Text(date.dayOfWeek.name.take(1), Modifier.clearAndSetSemantics { }, color = OF.muted, style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}

@Composable
private fun DashboardRow(title: String, subtitle: String, onClick: () -> Unit) {
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = { Text(subtitle) },
        trailingContent = { Icon(Icons.Rounded.ChevronRight, null, tint = OF.muted) },
        modifier = Modifier.clickable(onClick = onClick),
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
    )
}

@Composable
internal fun DashboardDetail(
    data: AppData,
    exercises: List<Exercise>,
    key: String,
    onBack: () -> Unit,
    onDetail: (String) -> Unit,
    onExercise: ((String) -> Unit)? = null,
    today: LocalDate = LocalDate.now(),
) {
    val metrics = data.dashboardMetrics(exercises, today)
    val muscle = key.takeIf { it.startsWith("muscle:") }?.removePrefix("muscle:")
    val exercise =
        key.takeIf { it.startsWith("exercise:") }
            ?.removePrefix("exercise:")
            ?.let { id -> exercises.find { it.id == id } }
    val title =
        muscle
            ?: exercise?.title
            ?: when (key) {
                "workouts" -> "Workouts"
                "trend" -> "Weight trend"
                "steps" -> "Steps"
                else -> "Exercise history"
            }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 112.dp)) {
        item { PageHeading(title, onBack) }
        when {
            muscle != null -> {
                val contributions = muscleContributions(metrics.weekly, exercises, 7, muscle, today)
                item {
                    Text(
                        "Primary sets count 1. Secondary sets count ½. Warmups are excluded.",
                        Modifier.padding(18.dp),
                        color = OF.muted,
                    )
                }
                if (contributions.isEmpty())
                    item { Text("No logged sets in this period.", Modifier.padding(18.dp)) }
                items(contributions, key = { it.exercise.id }) { contribution ->
                    DashboardRow(
                        contribution.exercise.title,
                        "${contribution.weightedSets.bodyNumber()} weighted sets",
                    ) {
                        onDetail("exercise:${contribution.exercise.id}")
                    }
                }
            }
            key == "workouts" || key.startsWith("exercise:") -> {
                val history =
                    metrics.history.filter {
                        key == "workouts" ||
                            it.exercises.any { e -> e.exerciseId == key.removePrefix("exercise:") }
                    }
                if (key.startsWith("exercise:"))
                    item {
                        Text(
                            "Completed working sets",
                            Modifier.padding(18.dp),
                            color = OF.muted,
                        )
                    }
                if (exercise != null && onExercise != null)
                    item { TextButton({ onExercise(exercise.id) }) { Text("Open exercise") } }
                if (history.isEmpty()) item { Text("No exercise history", Modifier.padding(18.dp)) }
                items(history, key = { it.id }) { workout ->
                    Column(Modifier.fillMaxWidth().padding(18.dp)) {
                        Text(workout.name, style = MaterialTheme.typography.titleMedium)
                        Text(
                            "${workout.localDate()} · ${workout.completedWorkingSets()} working sets",
                            color = OF.muted,
                        )
                        if (key.startsWith("exercise:"))
                            workout.exercises
                                .filter { it.exerciseId == key.removePrefix("exercise:") }
                                .flatMap { it.logicalSets() }
                                .forEachIndexed { index, logical ->
                                    logical.components.forEachIndexed { componentIndex, logs ->
                                        logs
                                            .filter { it.completed }
                                            .forEach { set ->
                                                Text(
                                                    listOfNotNull(
                                                            "Set ${index + 1}",
                                                            set.side?.label,
                                                            if (componentIndex > 0)
                                                                "Myo $componentIndex"
                                                            else null,
                                                            set.weightKg?.let {
                                                                "${it.displayWeight(data.preferences.pounds)} ${if (data.preferences.pounds) "lb" else "kg"}"
                                                            },
                                                            set.reps?.let { "$it reps" + (set.partialReps?.let { more -> " + $more partial" } ?: "") },
                                                            set.durationSeconds?.let {
                                                                "${it.bodyNumber()} s"
                                                            },
                                                            set.distanceMeters?.let {
                                                                "${it.bodyNumber()} m"
                                                            },
                                                            if (set.warmup) "Warm-up" else null,
                                                        )
                                                        .joinToString(" · ")
                                                )
                                            }
                                    }
                                }
                    }
                    HorizontalDivider(color = OF.line)
                }
            }
            key == "trend" ->
                item {
                    Text(
                        "Weight trend is the average of available readings in the preceding seven calendar days. Missing dates are never counted as zero.",
                        Modifier.padding(18.dp),
                        color = OF.muted,
                    )
                }
            key == "steps" ->
                item {
                    Text(
                        "Connect Health Connect from Settings to import actual daily step totals.",
                        Modifier.padding(18.dp),
                        color = OF.muted,
                    )
                }
        }
    }
}
