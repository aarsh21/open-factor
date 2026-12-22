package org.openfactor.app

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDate
import java.time.format.TextStyle
import java.time.temporal.ChronoUnit
import java.util.Locale

/** The page's one answer to "what am I doing today?", and its one loud button. */
@Composable
internal fun UpNextCard(next: UpNext, catalog: Map<String, Exercise>, today: LocalDate, onStart: () -> Unit) {
    val exercises = remember(next.routine, catalog) { next.routine.exerciseIds.mapNotNull(catalog::get) }
    HeroPanel(Modifier.testTag("up-next")) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Eyebrow("UP NEXT", Modifier.weight(1f), color = OF.accent)
            next.last?.let { Text("Last done " + relativeDay(it.localDate(), today).inSentence(), color = OF.muted, style = MaterialTheme.typography.labelMedium) }
        }
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            HeroTitle(next.routine.name)
            Text(next.routine.outline(next.last), color = OF.muted, style = MaterialTheme.typography.bodyMedium)
        }
        if (exercises.isNotEmpty()) ExerciseStack(exercises)
        PrimaryAction("Start ${next.routine.name}", onStart, icon = Icons.Rounded.PlayArrow)
    }
}

/** The session in flight outranks any suggestion: it takes the same place with the same weight. */
@Composable
internal fun ActiveWorkoutCard(active: Workout, catalog: Map<String, Exercise>, onResume: () -> Unit) {
    val exercises = remember(active.exercises, catalog) { active.exercises.mapNotNull { catalog[it.exerciseId] } }
    val done = active.completedSets()
    HeroPanel {
        Eyebrow(if (active.pausedAt != null) "PAUSED" else "IN PROGRESS", color = OF.accent)
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            HeroTitle(active.name)
            Text(if (done == 0) "No sets logged yet" else "${counted(done, "set")} logged", color = OF.muted,
                style = MaterialTheme.typography.bodyMedium)
        }
        if (exercises.isNotEmpty()) ExerciseStack(exercises)
        PrimaryAction("Resume workout", onResume, icon = Icons.Rounded.PlayArrow)
    }
}

@Composable
internal fun HeroPanel(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Column(
        modifier.fillMaxWidth().clip(HeroShape).background(OF.card).hairline(HeroShape).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) { content() }
}

// Concentric with the pill button inside it: 26dp of button radius plus most of the 18dp inset.
private val HeroShape = androidx.compose.foundation.shape.RoundedCornerShape(30.dp)

@Composable
private fun HeroTitle(text: String) = Text(
    text, fontFamily = AppFonts.sans, fontWeight = FontWeight.SemiBold, fontSize = 30.sp, lineHeight = 34.sp,
    letterSpacing = (-.9).sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
)

private const val StackLimit = 6

/** Overlapping photos say "these exercises, in this order" in the space of one line. */
@Composable
private fun ExerciseStack(exercises: List<Exercise>) {
    val more = exercises.size - StackLimit
    Row(Modifier.clearAndSetSemantics { }, horizontalArrangement = Arrangement.spacedBy((-10).dp)) {
        exercises.take(if (more > 0) StackLimit - 1 else StackLimit).forEach { exercise ->
            Box(Modifier.size(44.dp).clip(CircleShape).background(OF.card).padding(2.dp)) {
                ExerciseImage(exercise, Modifier.fillMaxSize().clip(CircleShape))
            }
        }
        if (more > 0) Box(
            Modifier.size(44.dp).clip(CircleShape).background(OF.elevated).border(2.dp, OF.card, CircleShape),
            contentAlignment = Alignment.Center,
        ) { Text("+${more + 1}", style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum")) }
    }
}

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
