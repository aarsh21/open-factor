package org.openfactor.app

import androidx.compose.ui.text.style.TextDirection
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDate
import org.json.JSONObject

private val WorkoutShortcut.icon: ImageVector get() = when (this) {
    WorkoutShortcut.WEIGHT -> Icons.Rounded.MonitorWeight
    WorkoutShortcut.PHOTOS -> Icons.Rounded.PhotoLibrary
    WorkoutShortcut.MEASUREMENTS -> Icons.Rounded.Straighten
    WorkoutShortcut.HISTORY -> Icons.Rounded.History
    WorkoutShortcut.EMPTY_WORKOUT -> Icons.Rounded.FitnessCenter
    WorkoutShortcut.NEW_PROGRAM -> Icons.Rounded.EventNote
    WorkoutShortcut.NEW_WORKOUT -> Icons.Rounded.Add
    WorkoutShortcut.FOOD -> Icons.Rounded.Restaurant
}

@Composable
private fun ShortcutIcon(shortcut: WorkoutShortcut, color: ShortcutColor?) {
    Box(
        Modifier.size(40.dp).background(color?.let { Color(it.argb) } ?: OF.elevated, OF.shape),
        contentAlignment = Alignment.Center,
    ) {
        Icon(shortcut.icon, null, tint = if (color != null) Color(0xFF202020) else LocalContentColor.current)
    }
}

private fun ShortcutPreferences.moved(from: Int, to: Int) = copy(order = order.toMutableList().apply { add(to, removeAt(from)) })

private fun List<WorkoutShortcut>.offered(photos: Boolean) =
    filter { it.availableInShortcuts && (photos || it != WorkoutShortcut.PHOTOS) }

@Composable
internal fun ShortcutEditor(initial: ShortcutPreferences, onCancel: () -> Unit, onSave: (ShortcutPreferences) -> Unit) {
    val photos = LocalLarpMode.current?.example == null
    val saver = remember { Saver<ShortcutPreferences, String>(save = { it.json().toString() }, restore = { ShortcutPreferences.decode(JSONObject(it)) }) }
    var draft by rememberSaveable(stateSaver = saver) {
        mutableStateOf(initial.copy(order = initial.order.offered(photos)))
    }
    var editor by rememberSaveable { mutableStateOf<ShortcutMode>(ShortcutMode.Order) }
    val ordering = editor == ShortcutMode.Order
    BackHandler(onBack = onCancel)
    Column(Modifier.fillMaxSize().background(OF.background)) {
        PageHeading("Shortcuts", onCancel) {
            TextButton({ onSave(draft) }) { Text("Save") }
        }
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 18.dp).padding(bottom = 112.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)) {
            SegmentedChoice(listOf(true to "Order", false to "Color"), ordering, {
                editor = if (it) ShortcutMode.Order else ShortcutMode.Color()
            }, Modifier.fillMaxWidth())
            Text(if (ordering) "The first four are the easiest to reach." else "Tap one to give it a color.", color = OF.muted)
            val visibleOrder = (draft.order + WorkoutShortcut.entries.filterNot { it in draft.order }).offered(photos)
            visibleOrder.forEach { shortcut ->
                val index = draft.order.indexOf(shortcut)
                OpenRows(inset = Gutter) {
                    val color = draft.colors[shortcut]
                    val row = if (!ordering) Modifier
                        .clickable(role = Role.Button) { editor = ShortcutMode.Color(shortcut) }
                        .semantics {
                            contentDescription = "${shortcut.label} color"
                            stateDescription = color?.label ?: "Default"
                        } else Modifier
                    Row(row.fillMaxWidth().heightIn(min = 60.dp).padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        ShortcutIcon(shortcut, color)
                        Text(shortcut.label, Modifier.weight(1f).padding(horizontal = 14.dp), color = if (index >= 0) MaterialTheme.colorScheme.onSurface else OF.muted)
                        if (ordering) {
                            if (index > 0) IconButton({ draft = draft.moved(index, index - 1) }) { Icon(Icons.Rounded.ArrowUpward, "Move ${shortcut.label} up", tint = OF.muted) }
                            if (index >= 0 && index < draft.order.lastIndex) IconButton({ draft = draft.moved(index, index + 1) }) { Icon(Icons.Rounded.ArrowDownward, "Move ${shortcut.label} down", tint = OF.muted) }
                            else if (index >= 0) Spacer(Modifier.size(48.dp))
                            IconButton({ draft = draft.copy(order = if (index < 0) draft.order + shortcut else draft.order - shortcut) }) {
                                if (index < 0) Icon(Icons.Rounded.Add, "Show ${shortcut.label}") else Icon(Icons.Rounded.Close, "Hide ${shortcut.label}", tint = OF.muted)
                            }
                        } else {
                            Text(color?.label ?: "Default", color = OF.muted)
                            Icon(Icons.Rounded.ArrowDropDown, null, Modifier.padding(end = 12.dp), tint = OF.muted)
                        }
                    }
                }
            }
            TextButton({ draft = ShortcutPreferences().let { it.copy(order = it.order.offered(photos)) } }) { Text("Reset shortcuts") }
        }
    }
    (editor as? ShortcutMode.Color)?.shortcut?.let { shortcut ->
        AlertDialog(onDismissRequest = { editor = ShortcutMode.Color() }, title = { Text("${shortcut.label} color") }, text = {
            Column(Modifier.verticalScroll(rememberScrollState()).selectableGroup()) {
                (listOf<ShortcutColor?>(null) + ShortcutColor.entries).forEach { color ->
                    val selected = draft.colors[shortcut] == color
                    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
                        .selectable(selected, role = Role.RadioButton, onClick = {
                            draft = draft.copy(colors = if (color == null) draft.colors - shortcut else draft.colors + (shortcut to color))
                            editor = ShortcutMode.Color()
                        }), verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected, null)
                        Text(color?.label ?: "Default", Modifier.weight(1f))
                        if (color != null) Box(Modifier.size(24.dp).background(Color(color.argb), OF.action))
                    }
                }
            }
        }, confirmButton = { TextButton({ editor = ShortcutMode.Color() }) { Text("Cancel") } })
    }
}

/** The short name for the large lines, where "Log" would be said four times. */
private val WorkoutShortcut.short: String get() = when (this) {
    WorkoutShortcut.FOOD -> "Food"; WorkoutShortcut.PHOTOS -> "Photos"; WorkoutShortcut.WEIGHT -> "Weight"; WorkoutShortcut.MEASUREMENTS -> "Measurements"
    else -> label
}

/** The person's own newest number or day for what a line logs. Nothing yet is left empty. */
private fun AppData.newest(shortcut: WorkoutShortcut, today: LocalDate): String = when (shortcut) {
    WorkoutShortcut.FOOD -> if (!preferences.foodTracking) null else nutrition.entries.filter { it.date == today }.sumOf { it.serving.nutrients.kcal }.takeIf { it > 0 }?.kcalText()
    WorkoutShortcut.PHOTOS -> progressPhotos.map { it.date }.filter { it <= today }.maxOrNull()?.dayTitle(today)
    WorkoutShortcut.WEIGHT -> scaleWeights.filter { it.date <= today }.maxByOrNull { it.date }?.let { "${it.weightKg.bodyWeightNumber(preferences.pounds, 1)} ${if (preferences.pounds) "lb" else "kg"}" }
    WorkoutShortcut.MEASUREMENTS -> bodyMeasurements.map { it.date }.filter { it <= today }.maxOrNull()?.dayTitle(today)
    WorkoutShortcut.EMPTY_WORKOUT -> active?.let { "Started ${preferences.clockTime(it.startedAt)}" }
    else -> null
}.orEmpty()

/** What gets logged most stands first and large, each beside what it last was. The rest is a quiet list under it. */
@Composable
internal fun ShortcutSheet(data: AppData, onClose: () -> Unit, onConfigure: () -> Unit, onAction: (WorkoutShortcut) -> Unit) = FoodSheet(onClose) {
    val today = rememberToday()
    val shortcuts = data.preferences.shortcuts
    val photos = LocalLarpMode.current?.example == null
    // Food is one touch away for whoever logs it, and last for whoever does not.
    val actions = shortcuts.order.offered(photos).sortedBy { it == WorkoutShortcut.FOOD && !data.preferences.foodTracking }
    Column(Modifier.verticalScroll(rememberScrollState())) {
        actions.forEachIndexed { index, shortcut ->
            val resumes = shortcut == WorkoutShortcut.EMPTY_WORKOUT && data.active != null
            val label = if (resumes) "Resume workout" else shortcut.label
            val large = index < 4
            val newest = data.newest(shortcut, today)
            val color = shortcuts.colors[shortcut]
            if (index == 4) Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth().actionRow { onAction(shortcut) }.semantics { stateDescription = if (large) "Top shortcut ${index + 1}" else "More shortcuts" }
                .heightIn(min = if (large) 68.dp else 52.dp).padding(horizontal = Gutter, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                if (!large || color != null) ShortcutIcon(shortcut, color)
                if (large) Box(Modifier.weight(1f)) { FitText(if (resumes) label else shortcut.short, PosterTitle.copy(fontSize = 42.sp), Modifier.clearAndSetSemantics { text = AnnotatedString(label) }) }
                else Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                if (newest.isNotEmpty()) Text(newest, color = OF.muted, style = MaterialTheme.typography.bodyLarge.copy(fontFeatureSettings = "tnum", textDirection = TextDirection.Content), maxLines = 1)
            }
        }
        if (actions.isEmpty()) Text("No shortcuts chosen", Modifier.padding(horizontal = Gutter, vertical = 16.dp), color = OF.muted)
        Row(Modifier.fillMaxWidth().actionRow(onClick = onConfigure).semantics { contentDescription = "Configure shortcuts" }.heightIn(min = 52.dp).padding(horizontal = Gutter, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) { Icon(Icons.Rounded.Tune, null, tint = OF.muted) }
            Text("Arrange these", color = OF.muted, style = MaterialTheme.typography.bodyLarge)
        }
    }
}

private sealed interface ShortcutMode : java.io.Serializable {
    data object Order : ShortcutMode
    data class Color(val shortcut: WorkoutShortcut? = null) : ShortcutMode
}
