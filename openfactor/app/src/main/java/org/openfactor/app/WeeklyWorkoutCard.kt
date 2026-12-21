package org.openfactor.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.ui.graphics.drawscope.Stroke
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.time.format.DateTimeFormatter

@Composable
internal fun WeeklyWorkoutCard(week: TrainingWeek, onHistory: () -> Unit) {
    Surface(onClick = onHistory, modifier = Modifier.fillMaxWidth().semantics {
        contentDescription = "This week: ${week.workingSets} working sets, ${week.sessions} sessions, ${week.trainedMuscles} muscles. Open workout history"
    }, shape = OF.shape, color = OF.card,
        border = androidx.compose.foundation.BorderStroke(0.5.dp, OF.line)) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("This week", style = MaterialTheme.typography.titleMedium)
                    val pattern = DateTimeFormatter.ofPattern("d MMM")
                    Text("${week.first.format(pattern)} – ${week.last.format(pattern)}", color = OF.muted,
                        style = MaterialTheme.typography.labelMedium)
                }
                Icon(Icons.Rounded.ChevronRight, null, tint = OF.muted)
            }
            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(week.workingSets.toString(), style = MaterialTheme.typography.headlineLarge.copy(
                    fontWeight = FontWeight.Bold, fontFeatureSettings = "tnum"))
                Text(if (week.workingSets == 1) "working set" else "working sets", color = OF.muted,
                    style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f).padding(bottom = 5.dp))
            }
            WeekStrip(week)
            HorizontalDivider(thickness = 0.5.dp, color = OF.line)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Text("${week.sessions} ${if (week.sessions == 1) "session" else "sessions"}", Modifier.weight(1f),
                    color = OF.muted, style = MaterialTheme.typography.bodyMedium)
                Text("${week.trainedMuscles} ${if (week.trainedMuscles == 1) "muscle" else "muscles"}", Modifier.weight(1f),
                    color = OF.muted, style = MaterialTheme.typography.bodyMedium)
            }
            if (week.includesActive) Text("Includes your active workout", color = OF.muted, style = MaterialTheme.typography.bodySmall)
        }
    }
}

/**
 * Seven lamps, one per day: lit when sets were logged, ringed for today. Purely a picture of the
 * numbers already announced by the card, so it stays out of the accessibility tree.
 */
@Composable
private fun WeekStrip(week: TrainingWeek) {
    if (week.days.isEmpty()) return
    val today = rememberToday()
    val lit = OF.accent
    val idle = OF.line
    val ring = MaterialTheme.colorScheme.onSurface
    Row(Modifier.fillMaxWidth().clearAndSetSemantics {}, horizontalArrangement = Arrangement.SpaceBetween) {
        week.days.forEach { day ->
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Canvas(Modifier.size(14.dp)) {
                    if (day.sets > 0) drawCircle(lit, radius = 5.dp.toPx())
                    else drawCircle(idle, radius = 2.5.dp.toPx())
                    if (day.date == today) drawCircle(ring, radius = size.minDimension / 2 - .5.dp.toPx(), style = Stroke(1.dp.toPx()))
                }
                Text(
                    day.date.dayOfWeek.getDisplayName(TextStyle.NARROW, Locale.getDefault()),
                    color = if (day.date == today) ring else OF.muted,
                    fontSize = 11.sp, lineHeight = 14.sp, fontWeight = if (day.date == today) FontWeight.SemiBold else FontWeight.Normal,
                )
            }
        }
    }
}
