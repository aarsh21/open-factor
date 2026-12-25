package org.openfactor.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import java.time.LocalDate

/** One set in the outline of the workout: how much was done in it, and whether it is being corrected right now. */
internal data class SetColumn(val effort: Float?, val current: Boolean)

/**
 * The workout as it will be saved. The page stands up into the colour, a column for every set, so a number with a zero
 * too many is seen at once.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun EditedWorkoutPlane(workout: Workout, columns: List<List<SetColumn>>, prefs: Preferences, onRename: (String) -> Unit, onDate: (LocalDate) -> Unit) {
    val ink = MaterialTheme.colorScheme.onPrimary
    var picking by remember { mutableStateOf(false) }
    val day = workout.localDate().dayTitle(rememberToday())
    Column(Modifier.bleed().fillMaxWidth().background(OF.accent).padding(top = 10.dp)) {
        WorkoutTitle(workout.name, ink, Modifier.padding(horizontal = Gutter), full = 60f, live = true, onRename = onRename)
        FlowRow(Modifier.fillMaxWidth().padding(start = Gutter - 8.dp, end = Gutter), Arrangement.SpaceBetween, Arrangement.Center) {
            Row(
                Modifier.clip(OF.field).clickable { picking = true }.clearAndSetSemantics { contentDescription = "Date, $day"; role = Role.Button; onClick("Choose date") { picking = true; true } }
                    .heightIn(min = 48.dp).padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(Icons.Rounded.CalendarMonth, null, Modifier.size(18.dp), tint = ink)
                Text(day, color = ink, fontWeight = FontWeight.Medium)
            }
            Text(listOfNotNull(counted(workout.completedSets(), "set"), workout.volumeKg().takeIf { it > 0 }?.displayVolume(prefs.pounds)).joinToString(" · "),
                Modifier.align(Alignment.CenterVertically).padding(start = 8.dp), color = ink, style = MaterialTheme.typography.bodyLarge.copy(fontFeatureSettings = "tnum"))
        }
        val page = OF.background
        val now = MaterialTheme.colorScheme.onSurface
        Canvas(Modifier.fillMaxWidth().padding(top = 2.dp).height(52.dp)) { outline(columns, page, now) }
    }
    if (picking) DayPicker(workout.localDate(), rememberToday(), { picking = false }) { picking = false; onDate(it) }
}

private fun DrawScope.outline(exercises: List<List<SetColumn>>, page: Color, now: Color) {
    val side = Gutter.toPx()
    val sets = exercises.sumOf { it.size }
    if (sets == 0) return
    val room = size.width - side * 2
    // A set is as wide as fits, and a little air tells one exercise from the next.
    val unit = (room / (sets + (exercises.size - 1) * .7f)).coerceAtMost(26.dp.toPx())
    val gap = (unit * .16f).coerceAtMost(3.dp.toPx())
    var x = side
    exercises.forEach { exercise ->
        exercise.forEach { set ->
            if (set.effort != null) {
                val tall = size.height * (.14f + .86f * set.effort)
                val left = if (layoutDirection == LayoutDirection.Ltr) x else size.width - x - unit
                drawRect(if (set.current) now else page, Offset(left, size.height - tall), Size(unit - gap, tall))
            }
            x += unit
        }
        x += unit * .7f
    }
}
