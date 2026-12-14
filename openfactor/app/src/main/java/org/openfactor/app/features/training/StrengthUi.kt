package org.openfactor.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import java.time.format.DateTimeFormatter

private fun unit(pounds: Boolean) = if (pounds) "lb" else "kg"

/** "102.5 kg × 5", or for set volume "512.5 kg (102.5 kg × 5)". */
internal fun RecordValue.describe(type: StrengthRecordType, pounds: Boolean): String {
    val set = "${weightKg.displayWeight(pounds)} ${unit(pounds)} × $reps"
    return when (type) {
        StrengthRecordType.HEAVIEST_WEIGHT -> set
        StrengthRecordType.ESTIMATED_ONE_REP_MAX ->
            if (reps == 1) set else "${valueKg.displayWeight(pounds)} ${unit(pounds)} ($set)"
        StrengthRecordType.BEST_SET_VOLUME -> "${valueKg.displayWeight(pounds)} ${unit(pounds)} ($set)"
    }
}

/** Records a finished workout set, shown on its summary. Nothing renders without one. */
@Composable
internal fun PersonalRecordsCard(records: List<PersonalRecord>, catalog: Map<String, Exercise>, prefs: Preferences) {
    if (records.isEmpty()) return
    Surface(Modifier.fillMaxWidth().testTag("personal-records"), shape = OF.shape, color = OF.card) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(Icons.Rounded.EmojiEvents, null, tint = OF.accent)
                Text(
                    if (records.size == 1) "1 personal record" else "${records.size} personal records",
                    style = MaterialTheme.typography.titleMedium,
                )
            }
            records.groupBy { it.exerciseId }.forEach { (exerciseId, exerciseRecords) ->
                HorizontalDivider(color = OF.line)
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(catalog[exerciseId]?.title ?: "Exercise", fontWeight = FontWeight.SemiBold)
                    exerciseRecords.forEach { record ->
                        val now = record.value.describe(record.type, prefs.pounds)
                        val before = record.previous.describe(record.type, prefs.pounds)
                        Row(
                            Modifier.fillMaxWidth().semantics(mergeDescendants = true) {
                                contentDescription = "New ${record.type.label.lowercase()}: $now. Previous best $before."
                            },
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Text(record.type.label, Modifier.weight(1f), color = OF.muted, style = MaterialTheme.typography.bodyMedium)
                            Column(horizontalAlignment = Alignment.End) {
                                Text(now, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                                Text("was $before", color = OF.muted, style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }
            }
        }
    }
}

private enum class ProgressSeries(val label: String) { ESTIMATE("Est. 1RM"), HEAVIEST("Heaviest") }

/** All-time records and a per-workout progress chart for one exercise's history tab. */
@Composable
internal fun ExerciseStrengthCard(history: List<Workout>, records: ExerciseRecords, exercise: Exercise, prefs: Preferences) {
    val progress = remember(history, exercise.id) { strengthProgress(history, exercise.id) }
    if (records.isEmpty) return
    val hasEstimates = progress.count { it.estimatedOneRepMaxKg != null } >= 2
    var series by rememberSaveable(exercise.id) { mutableStateOf(if (hasEstimates) ProgressSeries.ESTIMATE else ProgressSeries.HEAVIEST) }
    val points = remember(progress, series) {
        progress.mapNotNull { point ->
            val value = if (series == ProgressSeries.ESTIMATE) point.estimatedOneRepMaxKg else point.heaviestWeightKg
            value?.let { point.date to it }
        }
    }
    Surface(Modifier.fillMaxWidth().testTag("exercise-strength-${exercise.id}"), shape = OF.shape, color = OF.card) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text("Records", style = MaterialTheme.typography.titleMedium)
            StrengthRecordType.entries.forEach { type ->
                records.value(type)?.let { record ->
                    val text = record.describe(type, prefs.pounds)
                    Row(
                        Modifier.fillMaxWidth().semantics(mergeDescendants = true) { contentDescription = "${type.label}: $text" },
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text(type.label, Modifier.weight(1f), color = OF.muted)
                        Text(text, fontWeight = FontWeight.Medium)
                    }
                }
            }
            if (progress.size >= 2) {
                HorizontalDivider(color = OF.line)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ProgressSeries.entries.forEach { option ->
                        FilterChip(
                            selected = series == option,
                            onClick = { series = option },
                            label = { Text(option.label) },
                            enabled = option != ProgressSeries.ESTIMATE || hasEstimates,
                        )
                    }
                }
                if (points.size >= 2) StrengthChart(points, series.label, prefs.pounds)
                else Text("Not enough sets with 12 reps or fewer to chart an estimate yet.", color = OF.muted, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
private fun StrengthChart(points: List<Pair<LocalDate, Double>>, label: String, pounds: Boolean) {
    var selectedIndex by remember(points) { mutableIntStateOf(points.lastIndex) }
    val selected = points[selectedIndex.coerceIn(points.indices)]
    val low = points.minOf { it.second }
    val high = points.maxOf { it.second }
    val dateFormat = remember { DateTimeFormatter.ofPattern("d MMM yyyy") }
    val line = OF.line
    val accent = OF.accent
    val foreground = MaterialTheme.colorScheme.onSurface
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text("${selected.second.displayWeight(pounds)} ${unit(pounds)}", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.width(8.dp))
            Text(selected.first.format(dateFormat), color = OF.muted, style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(bottom = 3.dp))
        }
        // Evenly spaced by workout, so two workouts on one date stay separately selectable.
        fun x(index: Int, width: Float, pad: Float) =
            if (points.size == 1) width / 2 else pad + index.toFloat() / points.lastIndex * (width - 2 * pad)
        fun y(value: Double, height: Float, pad: Float) =
            if (high - low < 1e-9) height / 2 else (height - pad - ((value - low) / (high - low)).toFloat() * (height - 2 * pad))
        Canvas(
            Modifier.fillMaxWidth().height(150.dp).semantics {
                contentDescription = "$label chart, ${points.size} workouts from ${points.first().first} to ${points.last().first}. " +
                    "Lowest ${low.displayWeight(pounds)}, highest ${high.displayWeight(pounds)} ${unit(pounds)}. " +
                    "Selected ${selected.first}: ${selected.second.displayWeight(pounds)} ${unit(pounds)}."
                customActions = listOf(
                    CustomAccessibilityAction("Previous workout") { (selectedIndex > 0).also { if (it) selectedIndex-- } },
                    CustomAccessibilityAction("Next workout") { (selectedIndex < points.lastIndex).also { if (it) selectedIndex++ } },
                )
            }.pointerInput(points) {
                detectTapGestures { tap ->
                    val pad = 8.dp.toPx()
                    selectedIndex = points.indices.minBy { kotlin.math.abs(x(it, size.width.toFloat(), pad) - tap.x) }
                }
            },
        ) {
            val pad = 8.dp.toPx()
            listOf(pad, size.height / 2, size.height - pad).forEach { gy ->
                drawLine(line.copy(alpha = .65f), Offset(0f, gy), Offset(size.width, gy), 1.dp.toPx())
            }
            val path = Path()
            points.forEachIndexed { index, (_, value) ->
                val point = Offset(x(index, size.width, pad), y(value, size.height, pad))
                if (index == 0) path.moveTo(point.x, point.y) else path.lineTo(point.x, point.y)
            }
            drawPath(path, accent, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round))
            points.forEachIndexed { index, (_, value) ->
                val center = Offset(x(index, size.width, pad), y(value, size.height, pad))
                drawCircle(if (index == selectedIndex) foreground else accent, 3.5.dp.toPx(), center)
                if (index == selectedIndex) drawCircle(foreground, 8.dp.toPx(), center, style = Stroke(2.dp.toPx()))
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(points.first().first.format(dateFormat), color = OF.muted, style = MaterialTheme.typography.labelSmall)
            Text(points.last().first.format(dateFormat), color = OF.muted, style = MaterialTheme.typography.labelSmall)
        }
    }
}
