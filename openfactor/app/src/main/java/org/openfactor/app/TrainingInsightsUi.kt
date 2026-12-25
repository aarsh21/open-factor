package org.openfactor.app

import android.content.Context
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.nio.ByteBuffer
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

@Composable
internal fun TrainingPeriodPanel(
    summary: TrainingWeek,
    period: TrainingPeriod,
    offset: Int,
    onPeriod: (TrainingPeriod) -> Unit,
    onOffset: (Int) -> Unit,
) {
    val dateLabel = if (period == TrainingPeriod.MONTH) {
        summary.first.format(DateTimeFormatter.ofPattern("MMMM yyyy"))
    } else {
        val firstPattern = if (summary.first.year != summary.last.year) "d MMM yyyy" else "d MMM"
        "${summary.first.format(DateTimeFormatter.ofPattern(firstPattern))} – ${summary.last.format(DateTimeFormatter.ofPattern("d MMM yyyy"))}"
    }
    Column {
        SegmentedChoice(TrainingPeriod.entries.map { it to it.label }, period, onPeriod, Modifier.fillMaxWidth())
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(dateLabel, Modifier.weight(1f), color = OF.muted, style = MaterialTheme.typography.bodyLarge)
            IconButton({ onOffset(offset - 1) }, enabled = offset > -520) {
                Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, "Previous training ${period.label.lowercase()}")
            }
            IconButton({ onOffset(offset + 1) }, enabled = offset < 0) {
                Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, "Next training ${period.label.lowercase()}")
            }
        }
        // Sets carry the picture below; muscles and exercises are facts beside them.
        val sets = @Composable { modifier: Modifier -> BigNumber(summary.workingSets.toString(), if (summary.workingSets == 1) "set" else "sets",
            modifier.clearAndSetSemantics { contentDescription = "${summary.workingSets} sets in selected training period" }) }
        // Large letters give the number a line of its own instead of squeezing it out.
        val large = LocalDensity.current.fontScale > 1.4f
        if (large) sets(Modifier.fillMaxWidth())
        Row(Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 18.dp), horizontalArrangement = Arrangement.spacedBy(18.dp), verticalAlignment = Alignment.Bottom) {
            if (!large) sets(Modifier.weight(1f))
            TrainingFigure("Muscles", summary.trainedMuscles)
            TrainingFigure("Exercises", summary.exercises)
        }
        DayColumns(summary.days.map { it.date to it.sets }, Modifier.bleed(), 120.dp)
        if (summary.includesActive) Text("Includes completed sets in your active workout", Modifier.padding(top = 12.dp), color = OF.muted, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun TrainingFigure(label: String, count: Int) = Figure(count.toString(), label,
    Modifier.padding(bottom = 8.dp).clearAndSetSemantics { contentDescription = "$count $label in selected training period" })

internal fun muscleWorkloadColor(sets: Double, ramp: PaletteColors = AppPalette.CHARCOAL.colors(dark = true)): String = when {
    sets >= 10 -> ramp.highlight.svgHex()
    sets >= 5 -> ramp.highlightMid.svgHex()
    sets > 0 -> ramp.highlightSoft.svgHex()
    else -> "#555555"
}

/** The two body drawings, kept once read: every history row colours one. */
internal object MuscleDrawings {
    @Volatile var front: MuscleArt? = null
    @Volatile var back: MuscleArt? = null

    private fun file(back: Boolean) = "reference/body/avatar_male_${if (back) "back" else "front"}.svg"

    /** Not every build carries them. Only looks, so it is quick enough to ask while drawing a page. */
    fun included(context: Context) = runCatching { listOf(false, true).forEach { context.assets.open(file(it)).close() } }.isSuccess

    private fun read(context: Context, back: Boolean) = context.assets.open(file(back)).bufferedReader().use { it.readText() }

    /** The same drawings as bare shapes, for a picture that colours all of them. Read once: a picture that is sent cannot wait for its body. */
    @Volatile var shapes: List<BodyShapes> = emptyList()
        private set

    fun loadShapes(context: Context): List<BodyShapes> = shapes.ifEmpty { listOf(false, true).mapNotNull { runCatching { BodyShapes(read(context, it)) }.getOrNull() }.also { shapes = it } }

    fun load(context: Context, back: Boolean): MuscleArt? = runCatching { MuscleArt(read(context, back)) }.getOrNull()?.also { if (back) this.back = it else front = it }
}

@Composable
internal fun TrainingMuscleMap(totals: Map<String, Double>, modifier: Modifier = Modifier, back: Boolean = false) {
    val context = LocalContext.current
    val ramp = OF.palette
    val drawing by produceState(if (back) MuscleDrawings.back else MuscleDrawings.front, context, back) {
        value = (if (back) MuscleDrawings.back else MuscleDrawings.front)
            ?: withContext(Dispatchers.IO) { MuscleDrawings.load(context, back) }
    }
    val art = remember(drawing, totals, ramp.highlight) {
        drawing?.colored { muscle ->
            totals.entries.find { it.key.replace(" ", "").equals(muscle, true) }?.let { muscleWorkloadColor(it.value, ramp) }
        }?.let { ByteBuffer.wrap(it.toByteArray()) }
    }
    Box(modifier, contentAlignment = Alignment.Center) {
        if (art != null) AsyncImage(art, "${if (back) "Back" else "Front"} muscle workload map", Modifier.fillMaxSize())
        else Icon(Icons.Rounded.AccessibilityNew, "Muscle workload map unavailable", Modifier.size(80.dp), tint = OF.muted)
    }
}

@Composable
internal fun TrainingMusclePanel(week: TrainingWeek, onDetails: () -> Unit, onMuscle: (String) -> Unit) {
    var back by rememberSaveable { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Muscle workload", Modifier.weight(1f).semantics { heading() }, style = SectionStyle)
            TextButton(onDetails) { Text("All muscles"); Icon(Icons.Rounded.ChevronRight, null) }
        }
        if (week.trainedMuscles == 0) {
            Text("Complete a working set to see your muscle workload.", color = OF.muted)
        } else {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(.42f).height(280.dp)) {
                    TrainingMuscleMap(week.muscles.associate { it.muscle to it.weightedSets }, Modifier.fillMaxSize(), back)
                    IconButton({ back = !back }, Modifier.align(Alignment.BottomStart)) {
                        Icon(Icons.Rounded.Sync, "Show ${if (back) "front" else "back"} muscle map")
                    }
                }
                Column(Modifier.weight(.58f)) {
                    week.muscles.filter { it.weightedSets > 0 }.take(5).forEach { muscle ->
                        Column(Modifier.fillMaxWidth().clickable { onMuscle(muscle.muscle) }.padding(vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(muscle.muscle, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                Spacer(Modifier.width(8.dp))
                                Text(muscle.weightedSets.bodyNumber(), style = MaterialTheme.typography.titleMedium)
                            }
                            val relative = (muscle.weightedSets / week.muscles.maxOf { it.weightedSets }).toFloat()
                            val track = OF.elevated
                            val accent = OF.accent
                            Canvas(Modifier.fillMaxWidth().height(4.dp)) {
                                val corners = CornerRadius(2.dp.toPx())
                                drawRoundRect(track, cornerRadius = corners)
                                drawRoundRect(accent, size = size.copy(width = size.width * relative), cornerRadius = corners)
                            }
                        }
                    }
                }
            }
            Text("Sets per muscle. Assisting muscles count as half.", style = MaterialTheme.typography.bodySmall, color = OF.muted)
        }
    }
}

/** The seven-day average is the number to trust, so it is the big one; today's reading sits beside it. */
@Composable
internal fun WeightTrend(data: AppData, onChart: () -> Unit, onLogWeight: () -> Unit) {
    val today = rememberToday()
    val readings = remember(data.scaleWeights, today) { data.scaleWeights.weightTrend(today) }
    val latest = readings.lastOrNull()
    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Weight trend", Modifier.weight(1f).semantics { heading() }, style = SectionStyle)
            TextButton(onLogWeight) { Icon(Icons.Rounded.Add, null); Text(" Log weight") }
        }
        if (latest == null) {
            Text("No weight readings yet", Modifier.padding(top = 4.dp, bottom = 12.dp), color = OF.muted)
            QuietButton(onLogWeight, Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("Log your first weight") }
        } else {
            val factor = if (data.preferences.pounds) 2.2046226218 else 1.0
            val unit = if (data.preferences.pounds) "lb" else "kg"
            Row(Modifier.bleed().fillMaxWidth().clickable(onClick = onChart).padding(horizontal = Gutter, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(18.dp), verticalAlignment = Alignment.Bottom) {
                Column(Modifier.weight(1f)) {
                    BigNumber((latest.averageKg * factor).bodyNumber(), unit, size = 60.sp)
                    Text("7-day average", color = OF.muted, style = MaterialTheme.typography.bodyMedium)
                }
                Figure((latest.weightKg * factor).bodyNumber(), latest.date.format(DateTimeFormatter.ofPattern("d MMM")), unit = unit)
            }
            val first = today.minusDays(29)
            val visible = readings.filter { it.date >= first }.ifEmpty { readings.takeLast(30) }
            WeightTrendPlot(visible, data.preferences.pounds, Modifier.fillMaxWidth().height(190.dp).clickable(onClick = onChart))
        }
    }
}

/** Exact dated readings and their trailing seven-calendar-day mean, never an estimated body value. */
@Composable
internal fun WeightTrendPlot(readings: List<WeightTrendReading>, pounds: Boolean, modifier: Modifier = Modifier) {
    if (readings.isEmpty()) return
    val factor = if (pounds) 2.2046226218 else 1.0
    val values = readings.flatMap { listOf(it.weightKg * factor, it.averageKg * factor) }
    val low = (values.min() - maxOf(.5, (values.max() - values.min()) * .15)).coerceAtLeast(0.0)
    val high = values.max() + maxOf(.5, (values.max() - values.min()) * .15)
    val first = readings.first().date
    val last = readings.last().date
    val days = ChronoUnit.DAYS.between(first, last).coerceAtLeast(1)
    val foreground = MaterialTheme.colorScheme.onSurface
    val accent = OF.accent
    val unit = if (pounds) "lb" else "kg"
    Column(Modifier.bleed().fillMaxWidth()) {
        // The line enters and leaves at the screen edges: it is a stretch of time, not a picture in a frame.
        Canvas(modifier.semantics {
            contentDescription = "Weight chart, ${readings.size} dated readings, $first to $last. Latest ${readings.last().weightKg * factor} ${if (pounds) "pounds" else "kilograms"}. The bold line is the seven-day average."
        }) {
            val inset = 8.dp.toPx()
            fun point(date: LocalDate, kg: Double) = Offset(
                if (readings.size == 1) size.width / 2 else ChronoUnit.DAYS.between(first, date).toFloat() / days * size.width,
                inset + (((high - kg * factor) / (high - low)) * (size.height - inset * 2)).toFloat(),
            )
            if (readings.size > 1) {
                val trend = Path().apply { readings.forEachIndexed { i, value -> val p = point(value.date, value.averageKg); if (i == 0) moveTo(p.x, p.y) else lineTo(p.x, p.y) } }
                val under = Path().apply { addPath(trend); lineTo(size.width, size.height); lineTo(0f, size.height); close() }
                drawPath(under, accent.copy(alpha = .14f))
                drawPath(trend, accent, style = Stroke(3.dp.toPx(), join = StrokeJoin.Round))
            } else drawCircle(accent, 6.dp.toPx(), point(readings.single().date, readings.single().averageKg))
            readings.forEach { value -> drawCircle(foreground.copy(alpha = .7f), 2.5.dp.toPx(), point(value.date, value.weightKg)) }
        }
        val span = "${values.min().bodyNumber()} to ${values.max().bodyNumber()} $unit"
        // Large type leaves no room for it between the two dates.
        val large = LocalDensity.current.fontScale > 1.4f
        Row(Modifier.fillMaxWidth().padding(horizontal = Gutter).padding(top = 8.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(first.format(DateTimeFormatter.ofPattern("d MMM")), color = OF.muted, style = MaterialTheme.typography.labelMedium)
            if (!large) Text(span, color = OF.muted, style = MaterialTheme.typography.labelMedium)
            Text(last.format(DateTimeFormatter.ofPattern("d MMM")), color = OF.muted, style = MaterialTheme.typography.labelMedium)
        }
        FlowRow(Modifier.padding(horizontal = Gutter).padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
            if (large) Text(span, color = OF.muted, style = MaterialTheme.typography.labelMedium)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Canvas(Modifier.size(6.dp)) { drawCircle(foreground.copy(alpha = .7f)) }
                Text("Readings", color = OF.muted, style = MaterialTheme.typography.labelMedium)
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Canvas(Modifier.width(14.dp).height(8.dp)) { drawLine(accent, Offset(0f, size.height / 2), Offset(size.width, size.height / 2), 3.dp.toPx()) }
                Text("7-day average", color = OF.muted, style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}
