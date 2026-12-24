package org.openfactor.app

import androidx.compose.ui.graphics.PathEffect
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.ceil
import kotlin.math.roundToLong
import java.text.NumberFormat
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Composable
internal fun StepsPanel(state: HealthConnectSyncState, goal: Int?, onHealthConnect: (() -> Unit)?) {
    val today = rememberToday()
    var window by rememberSaveable { mutableStateOf(StepWindow(today)) }
    val current = window.on(today)
    val length = current.days
    val history = remember(state.dailySteps, today, length) { state.stepHistory(today, length) }
    val index = history.days.indexOfFirst { it.date == current.selected }.takeIf { it >= 0 } ?: history.days.lastIndex
    val selected = history.days[index]
    val formatter = remember { NumberFormat.getIntegerInstance() }
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Steps", Modifier.weight(1f).semantics { heading() }, style = SectionStyle)
            if (onHealthConnect != null && state.lastSyncedAtMillis != null) TextButton(onHealthConnect) { Text("Health Connect") }
        }
        val synced = state.lastSyncedAtMillis
        if (synced == null) {
            Text("See your steps next to your training.", color = OF.muted)
            if (onHealthConnect != null) QuietAction("Connect Health Connect", null, onHealthConnect, Modifier.fillMaxWidth())
        } else {
            SegmentedChoice(listOf(7 to "7 days", 30 to "30 days"), length, { window = StepWindow(today, it) }, Modifier.fillMaxWidth())
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).semantics(mergeDescendants = true) {}) {
                    BigNumber(selected.count?.let(formatter::format) ?: "—", if (selected.count == null) "" else "steps", size = 60.sp)
                    Text((if (selected.date == today) "Today" else selected.date.format(DateTimeFormatter.ofPattern("EEE, d MMM"))) + (goal?.let { ", goal ${formatter.format(it)}" } ?: ""), color = OF.muted)
                }
                IconButton({ window = current.copy(selected = history.days[index - 1].date) }, enabled = index > 0) {
                    Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, "Previous step day")
                }
                IconButton({ window = current.copy(selected = history.days[index + 1].date) }, enabled = index < history.days.lastIndex) {
                    Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, "Next step day")
                }
            }
            StepBars(history, goal, selected.date) { window = current.copy(selected = it) }
            if (selected.count == null) Text("No reading for this date", color = OF.muted, style = MaterialTheme.typography.bodySmall)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                StepStat("Total", if (history.observedDays == 0) "—" else formatter.format(history.total), Modifier.weight(1f))
                StepStat("Daily average", history.average?.let { formatter.format(it.roundToLong()) } ?: "—", Modifier.weight(1f))
                StepStat("Best day", history.best?.count?.let(formatter::format) ?: "—", Modifier.weight(1f))
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("${history.observedDays} of $length days recorded", color = OF.muted, style = MaterialTheme.typography.labelMedium)
                Text("Synced " + Instant.ofEpochMilli(synced).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("d MMM, HH:mm")), color = OF.muted, style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}

@Composable
private fun StepStat(label: String, value: String, modifier: Modifier) =
    Figure(value, label, modifier.semantics(mergeDescendants = true) {})

@Composable
private fun StepBars(history: StepHistory, goal: Int?, selected: LocalDate, onSelect: (LocalDate) -> Unit) {
    val max = (history.days.mapNotNull { it.count }.maxOrNull()?.coerceAtLeast(1000L) ?: 1000L).coerceAtLeast(goal?.toLong() ?: 0L)
    val ceiling = (ceil(max / 1000.0) * 1000.0).coerceAtLeast(1000.0)
    val muted = OF.muted
    val accent = OF.accent
    val foreground = MaterialTheme.colorScheme.onSurface
    Column(Modifier.bleed().fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Canvas(Modifier.fillMaxWidth().height(154.dp).semantics {
            val day = history.days.find { it.date == selected }
            contentDescription = "Daily step chart. ${history.days.first().date} to ${history.days.last().date}. Selected $selected: ${day?.count?.let { "$it steps" } ?: "no reading"}. Use Previous step day and Next step day to inspect each date. Gaps are missing readings."
        }.pointerInput(history) {
            detectTapGestures { offset ->
                val index = (offset.x / size.width * history.days.size).toInt().coerceIn(history.days.indices)
                onSelect(history.days[index].date)
            }
        }) {
            val bottom = size.height - 8.dp.toPx()
            val cell = size.width / history.days.size
            val width = cell - if (history.days.size <= 7) 3.dp.toPx() else 2.dp.toPx()
            // The goal is a line the bars reach or do not.
            if (goal != null) (bottom - goal / ceiling * bottom).toFloat().let { drawLine(muted, Offset(0f, it), Offset(size.width, it), 1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 4.dp.toPx()))) }
            history.days.forEachIndexed { index, day ->
                val x = cell * (index + .5f)
                val color = if (day.date == selected) foreground else accent
                when {
                    day.count == null -> drawLine(muted, Offset(x - width.coerceAtMost(8.dp.toPx()) / 2, bottom - 1.dp.toPx()), Offset(x + width.coerceAtMost(8.dp.toPx()) / 2, bottom - 1.dp.toPx()), 1.5.dp.toPx())
                    day.count == 0L -> drawCircle(color, 2.5.dp.toPx(), Offset(x, bottom - 3.dp.toPx()), style = Stroke(1.5.dp.toPx()))
                    else -> {
                        val height = (requireNotNull(day.count).toDouble() / ceiling * bottom).toFloat().coerceAtLeast(3.dp.toPx())
                        drawRoundRect(color, Offset(x - width / 2, bottom - height), Size(width, height), CornerRadius(3.dp.toPx()))
                    }
                }
                if (day.date == selected) drawCircle(foreground, 2.dp.toPx(), Offset(x, size.height - 1.dp.toPx()))
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = Gutter), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(history.days.first().date.format(DateTimeFormatter.ofPattern("d MMM")), color = OF.muted, style = MaterialTheme.typography.labelSmall)
            Text(history.days.last().date.format(DateTimeFormatter.ofPattern("d MMM")), color = OF.muted, style = MaterialTheme.typography.labelSmall)
        }
    }
}

internal data class StepWindow(val today: LocalDate, val days: Int = 7, val selected: LocalDate = today) : java.io.Serializable {
    fun on(date: LocalDate) = if (date == today && selected in date.minusDays(days - 1L)..date) this else StepWindow(date, days)
}
