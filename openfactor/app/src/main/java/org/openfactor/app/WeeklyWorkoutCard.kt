package org.openfactor.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.sp
import java.time.format.TextStyle
import java.util.Locale
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

@Composable
internal fun WeeklyWorkoutCard(week: TrainingWeek, onHistory: () -> Unit, modifier: Modifier = Modifier) {
    Surface(onClick = onHistory, modifier = modifier.fillMaxWidth().semantics {
        contentDescription = "This week: ${week.workingSets} working sets, ${week.sessions} sessions, ${week.trainedMuscles} muscles. Open workout history"
    }, shape = OF.shape, color = OF.card,
        border = androidx.compose.foundation.BorderStroke(0.5.dp, OF.line)) {
        Column(Modifier.padding(horizontal = 18.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("This week", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                Icon(Icons.Rounded.ChevronRight, null, tint = OF.muted)
            }
            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                Column(Modifier.weight(1f)) {
                    Text(week.workingSets.toString(), style = MaterialTheme.typography.headlineLarge.copy(
                        fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum", letterSpacing = (-1).sp, fontSize = 38.sp, lineHeight = 42.sp))
                    Text(if (week.workingSets == 1) "working set" else "working sets", color = OF.muted, style = MaterialTheme.typography.bodySmall)
                }
                WeekBars(week, Modifier.weight(1.5f))
            }
            Text("${counted(week.sessions, "session")} · ${counted(week.trainedMuscles, "muscle")}" +
                if (week.includesActive) " · includes your active workout" else "",
                color = OF.muted, style = MaterialTheme.typography.bodySmall)
        }
    }
}

private val BarHeight = 44.dp

/**
 * A bar per day, as tall as that day's sets, against the best day of the same week. Purely a
 * picture of the numbers already announced by the card, so it stays out of the accessibility tree.
 */
@Composable
private fun WeekBars(week: TrainingWeek, modifier: Modifier) {
    if (week.days.isEmpty()) return
    val today = rememberToday()
    val most = week.days.maxOf { it.sets }.coerceAtLeast(1)
    val lit = OF.accent
    val idle = OF.line
    Row(modifier.clearAndSetSemantics {}, horizontalArrangement = Arrangement.SpaceBetween) {
        week.days.forEach { day ->
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Canvas(Modifier.size(10.dp, BarHeight)) {
                    val tall = if (day.sets == 0) size.width / 2 else (size.height * day.sets / most).coerceAtLeast(size.width)
                    val wide = if (day.sets == 0) size.width / 2 else size.width
                    drawRoundRect(if (day.sets == 0) idle else if (day.date == today) lit else lit.copy(alpha = .55f),
                        Offset((size.width - wide) / 2, size.height - tall), Size(wide, tall), CornerRadius(wide / 2))
                }
                Text(
                    day.date.dayOfWeek.getDisplayName(TextStyle.NARROW, Locale.getDefault()),
                    color = if (day.date == today) MaterialTheme.colorScheme.onSurface else OF.muted,
                    fontSize = 11.sp, lineHeight = 14.sp, fontWeight = if (day.date == today) FontWeight.SemiBold else FontWeight.Normal,
                )
            }
        }
    }
}
