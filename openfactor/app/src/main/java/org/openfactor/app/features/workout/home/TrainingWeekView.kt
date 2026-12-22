package org.openfactor.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** The week as one big number and seven columns that meet both edges of the screen. Tapping it opens History. */
@Composable
internal fun TrainingWeekView(week: TrainingWeek, onHistory: () -> Unit, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().actionRow(onClick = onHistory).semantics {
        contentDescription = "This week: ${week.workingSets} working sets, ${week.sessions} sessions, ${week.trainedMuscles} muscles. Open workout history"
    }.padding(vertical = 10.dp)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = Gutter).padding(bottom = 14.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Text(week.workingSets.toString(), style = bigFigure(60.sp), maxLines = 1)
            Column(Modifier.weight(1f)) {
                Text(if (week.workingSets == 1) "set this week" else "sets this week", style = MaterialTheme.typography.titleMedium)
                Text("${counted(week.sessions, "session")} · ${counted(week.trainedMuscles, "muscle")}" +
                    if (week.includesActive) " · with this workout" else "", color = OF.muted, style = MaterialTheme.typography.bodyMedium)
            }
            Icon(Icons.Rounded.ChevronRight, null, tint = OF.muted)
        }
        DayColumns(week.days.map { it.date to it.sets })
    }
}
