package org.openfactor.app

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/** When a workout was, as one quiet line that opens the page to change it. */
@Composable
internal fun WorkoutWhen(text: String, ink: Color, modifier: Modifier = Modifier, onOpen: () -> Unit) = Row(
    modifier.clip(OF.field).clickable(onClick = onOpen)
        .clearAndSetSemantics { contentDescription = "Date and time, $text"; role = Role.Button; onClick("Change date and time") { onOpen(); true } }
        .heightIn(min = 48.dp).padding(horizontal = 8.dp),
    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
) {
    Icon(Icons.Rounded.Schedule, null, Modifier.size(18.dp), tint = ink)
    Text(text, color = ink, fontWeight = FontWeight.Medium)
}

/** "Today, 6:10 PM" */
internal fun Workout.startInWords(prefs: Preferences, today: LocalDate) = "${localDate().dayTitle(today)}, ${prefs.clockTime(startedAt)}"

/** 65 minutes as the hours and minutes people say: 1 h 5 min. */
internal fun lengthParts(minutes: Long): List<Pair<String, String>> = listOfNotNull(
    (minutes / 60).takeIf { it > 0 }?.let { "$it" to "h" }, (minutes % 60).takeIf { it > 0 || minutes < 60 }?.let { "$it" to "min" },
)

internal fun Workout.lengthInWords() = lengthParts(elapsedSeconds(startedAt) / 60).joinToString(" ") { (number, unit) -> "$number $unit" }

private enum class Asked { DATE, START, FINISH }

/** When a finished workout was. How long that makes it is the headline; the ends are pulled along the hours or given exactly. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun WorkoutTimeSheet(workout: Workout, prefs: Preferences, confirm: String, onDismiss: () -> Unit, onConfirm: (Workout) -> Unit) {
    var draft by rememberSaveable(workout.id, stateSaver = Saver<Workout, LongArray>(
        { longArrayOf(it.startedAt, it.finishedAt ?: it.startedAt, it.pausedDurationMs) },
        { workout.copy(startedAt = it[0], finishedAt = it[1], pausedDurationMs = it[2]) },
    )) { mutableStateOf(workout) }
    var asked by rememberSaveable { mutableStateOf<Asked?>(null) }
    val today = rememberToday()
    val finish = draft.finishedAt ?: return
    val finishDay = finish.at().toLocalDate()
    ModalBottomSheet(onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = OF.card) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 20.dp)) {
            WorkoutLength(draft, Modifier.padding(horizontal = Gutter))
            WorkoutTimeline(draft, prefs, Modifier.padding(top = 18.dp, bottom = 10.dp)) { draft = it }
            Column(Modifier.padding(horizontal = Gutter)) {
                TimeLine("Date", draft.localDate().dayTitle(today)) { asked = Asked.DATE }
                TimeLine("Started", prefs.clockTime(draft.startedAt)) { asked = Asked.START }
                TimeLine("Finished", prefs.clockTime(finish), finishDay.takeIf { it != draft.localDate() }?.dayTitle(today)) { asked = Asked.FINISH }
                // A minute that was only begun counts, so what is left adds up to the length above.
                if (draft.pausedDurationMs > 0) TimeLine("Paused", lengthParts((draft.pausedDurationMs + 59_999) / 60_000).joinToString(" ") { "${it.first} ${it.second}" }, removes = true) {
                    draft = draft.copy(pausedDurationMs = 0)
                }
                Box(Modifier.padding(top = 14.dp).fillMaxWidth().heightIn(min = 52.dp), Alignment.Center) {
                    if (finish > System.currentTimeMillis()) Text("The finish is later than now.", Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center)
                    else PrimaryAction(confirm, { onConfirm(draft) })
                }
            }
        }
    }
    when (asked) {
        Asked.DATE -> DayPicker(draft.localDate(), today, { asked = null }) { draft = draft.onDate(it); asked = null }
        Asked.START -> ClockPicker("Started", draft.startedAt.at().toLocalTime(), prefs.clock24Hour, { asked = null }) { draft = draft.startingAt(it); asked = null }
        Asked.FINISH -> ClockPicker("Finished", finish.at().toLocalTime(), prefs.clock24Hour, { asked = null }) { draft = draft.finishingAt(it); asked = null }
        null -> Unit
    }
}

private fun Long.at() = Instant.ofEpochMilli(this).atZone(ZoneId.systemDefault())

@Composable
private fun WorkoutLength(workout: Workout, modifier: Modifier) {
    val spoken = workout.lengthInWords()
    Row(modifier.clearAndSetSemantics { contentDescription = "Duration: $spoken" }.fitWidth(.36f), Arrangement.spacedBy(12.dp)) {
        lengthParts(workout.elapsedSeconds(workout.startedAt) / 60).forEach { (number, unit) ->
            Row(Modifier.alignByBaseline()) {
                Text(number, Modifier.alignByBaseline(), style = bigFigure(76.sp), maxLines = 1)
                Text(unit, Modifier.alignByBaseline().padding(start = 6.dp), color = OF.muted, fontSize = 18.sp, fontWeight = FontWeight.Medium, maxLines = 1)
            }
        }
    }
}

/** What it is on the left, what it says on a fill that is pressed to change it. */
@Composable
private fun TimeLine(label: String, value: String, note: String? = null, removes: Boolean = false, onClick: () -> Unit) {
    val spoken = listOfNotNull(label, note, value).joinToString(", ")
    Row(
        Modifier.fillMaxWidth().clip(OF.field).clickable(onClick = onClick)
            .clearAndSetSemantics { contentDescription = spoken; role = Role.Button; onClick(if (removes) "Remove pause" else "Change") { onClick(); true } }
            .padding(vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            FitText(label, MaterialTheme.typography.bodyLarge, smallest = .6f)
            if (note != null) Text(note, color = OF.muted, style = MaterialTheme.typography.bodySmall)
        }
        Row(Modifier.clip(OF.field).background(MaterialTheme.colorScheme.onSurface.copy(alpha = .07f)).heightIn(min = 48.dp).padding(horizontal = 16.dp),
            Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            Text(value, style = MaterialTheme.typography.titleLarge.copy(fontSize = 20.sp, fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum"), maxLines = 1)
            if (removes) Icon(Icons.Rounded.Close, null, Modifier.size(18.dp), tint = OF.muted)
        }
    }
}

/** A time is chosen on the clock, or typed where a clock has no room. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ClockPicker(title: String, time: LocalTime, hours24: Boolean, onDismiss: () -> Unit, onPick: (LocalTime) -> Unit) {
    val state = rememberTimePickerState(time.hour, time.minute, hours24)
    val scheme = MaterialTheme.colorScheme
    val colors = TimePickerDefaults.colors(
        timeSelectorSelectedContainerColor = scheme.primary, timeSelectorSelectedContentColor = scheme.onPrimary,
        periodSelectorBorderColor = Color.Transparent, periodSelectorSelectedContainerColor = scheme.primary, periodSelectorSelectedContentColor = scheme.onPrimary,
        periodSelectorUnselectedContainerColor = OF.elevated, periodSelectorUnselectedContentColor = scheme.onSurface,
    )
    val type = MaterialTheme.typography
    val figures = bigFigure(type.displayLarge.fontSize)
    AlertDialog(
        onDismissRequest = onDismiss, modifier = Modifier.widthIn(max = 344.dp), properties = DialogProperties(usePlatformDefaultWidth = false),
        title = { Text(title) },
        text = {
            MaterialTheme(typography = type.copy(displayLarge = figures, displayMedium = figures.copy(fontSize = type.displayMedium.fontSize))) {
                if (LocalConfiguration.current.screenHeightDp >= 560) TimePicker(state, colors = colors, layoutType = TimePickerLayoutType.Vertical)
                else TimeInput(state, colors = colors)
            }
        },
        confirmButton = { TextButton({ onPick(LocalTime.of(state.hour, state.minute)) }) { Text("Set time") } },
        dismissButton = { TextButton(onDismiss) { Text("Cancel") } },
    )
}
