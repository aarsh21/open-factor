package org.openfactor.app

import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDate
import java.time.format.TextStyle
import java.time.temporal.ChronoUnit
import java.util.Locale

private const val PosterExercises = 5

/**
 * The page's one answer to "what am I doing today?" and its one loud button: a plane of the accent from
 * edge to edge, set like a poster. Everything else on the page stays quiet around it.
 */
@Composable
private fun WorkoutPoster(
    eyebrow: String, note: String?, title: String, lines: List<String>, detail: String?, action: String, icon: ImageVector,
    modifier: Modifier = Modifier, onAction: () -> Unit,
) {
    val ink = MaterialTheme.colorScheme.onPrimary
    CompositionLocalProvider(LocalContentColor provides ink) {
        Column(modifier.fillMaxWidth().background(OF.accent).padding(horizontal = Gutter).padding(top = 16.dp, bottom = 18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(eyebrow, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                note?.let { Text(it, style = MaterialTheme.typography.labelLarge) }
            }
            FitText(title, PosterTitle, Modifier.padding(top = 10.dp, bottom = 12.dp).semantics { heading() }, ink)
            if (lines.isNotEmpty()) Column(Modifier.padding(bottom = 12.dp)) {
                val shown = if (lines.size > PosterExercises) lines.take(PosterExercises - 1) + "and ${lines.size - PosterExercises + 1} more" else lines
                shown.forEach { Text(it, style = MaterialTheme.typography.bodyLarge, lineHeight = 22.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            }
            detail?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
            val press = remember { MutableInteractionSource() }
            Button(onAction, Modifier.padding(top = 16.dp).fillMaxWidth().heightIn(min = 54.dp).pressFeedback(press), interactionSource = press, shape = OF.action,
                colors = ButtonDefaults.buttonColors(containerColor = ink, contentColor = OF.accent)) {
                Icon(icon, null, Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text(action, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
internal fun UpNextPoster(next: UpNext, catalog: Map<String, Exercise>, today: LocalDate, onStart: () -> Unit) {
    val names = remember(next.routine, catalog) { next.routine.exerciseIds.mapNotNull { catalog[it]?.title } }
    WorkoutPoster("Up next", next.last?.let { "Last done " + relativeDay(it.localDate(), today).inSentence() }, next.routine.name, names,
        next.routine.outline(next.last), "Start ${next.routine.name}", Icons.Rounded.PlayArrow, Modifier.testTag("up-next"), onStart)
}

/** The session in flight outranks any suggestion: it takes the same place with the same weight. */
@Composable
internal fun ActiveWorkoutPoster(active: Workout, catalog: Map<String, Exercise>, onResume: () -> Unit) {
    val names = remember(active.exercises, catalog) { active.exercises.mapNotNull { catalog[it.exerciseId]?.title } }
    val done = active.completedSets()
    WorkoutPoster(if (active.pausedAt != null) "Paused" else "In progress", null, active.name, names,
        if (done == 0) "No sets logged yet" else "${counted(done, "set")} logged", "Resume workout", Icons.Rounded.PlayArrow, onAction = onResume)
}

/** Without a template to suggest, the day itself is the headline. */
@Composable
internal fun OpenDayPoster(today: LocalDate, onStart: () -> Unit) =
    WorkoutPoster("Today", null, today.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.getDefault()), emptyList(),
        "Pick exercises as you go", "Start workout", Icons.Rounded.Add, onAction = onStart)

internal fun counted(count: Int, noun: String): String = "$count ${if (count == 1) noun else noun + "s"}"

/** "4 exercises · 12 sets · 52 min last time": size first, then what it really took. */
internal fun Routine.outline(last: Workout? = null): String {
    val sets = effectivePrescriptions().sumOf { it.sets }
    val minutes = last?.let { it.elapsedSeconds(it.finishedAt ?: it.startedAt) / 60 }?.takeIf { it > 0 }
    return listOfNotNull(counted(exerciseIds.size, "exercise"), counted(sets, "set").takeIf { prescriptions.isNotEmpty() },
        minutes?.let { "$it min last time" }).joinToString(" · ")
}

/** Weekday names keep their capital; the relative words lose theirs mid-sentence. */
internal fun String.inSentence() = if (this == "Today" || this == "Yesterday" || this == "Upcoming") lowercase() else this

internal fun relativeDay(date: LocalDate, today: LocalDate): String = when (val days = ChronoUnit.DAYS.between(date, today)) {
    0L -> "Today"
    1L -> "Yesterday"
    in 2L..6L -> date.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.getDefault())
    else -> if (days < 0) "Upcoming" else if (days < 14) "$days days ago" else if (days < 70) "${days / 7} weeks ago" else "${days / 30} months ago"
}
