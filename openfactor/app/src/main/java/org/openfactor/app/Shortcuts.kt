package org.openfactor.app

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
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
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

@Composable
internal fun ShortcutEditor(initial: ShortcutPreferences, onCancel: () -> Unit, onSave: (ShortcutPreferences) -> Unit) {
    val saver = remember { Saver<ShortcutPreferences, String>(save = { it.json().toString() }, restore = { ShortcutPreferences.decode(JSONObject(it)) }) }
    var draft by rememberSaveable(stateSaver = saver) {
        mutableStateOf(initial.copy(order = initial.order.filter { it.availableInShortcuts }))
    }
    var mode by rememberSaveable { mutableStateOf("Order") }
    var colorKey by rememberSaveable { mutableStateOf("") }
    BackHandler(onBack = onCancel)
    Column(Modifier.fillMaxSize().background(OF.background)) {
        PageHeading("Shortcuts", onCancel) {
            TextButton({ onSave(draft) }) { Text("Save") }
        }
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 18.dp).padding(bottom = 112.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)) {
            SegmentedChoice(listOf("Order" to "Order", "Color" to "Color"), mode, { mode = it }, Modifier.fillMaxWidth())
            Text(if (mode == "Order") "The first four are the easiest to reach." else "Tap one to give it a color.", color = OF.muted)
            val visibleOrder = (draft.order + WorkoutShortcut.entries.filterNot { it in draft.order }).filter { it.availableInShortcuts }
            visibleOrder.forEach { shortcut ->
                val index = draft.order.indexOf(shortcut)
                OpenRows(inset = Gutter) {
                    val color = draft.colors[shortcut]
                    val row = if (mode == "Color") Modifier
                        .clickable(role = Role.Button) { colorKey = shortcut.name }
                        .semantics {
                            contentDescription = "${shortcut.label} color"
                            stateDescription = color?.label ?: "Default"
                        } else Modifier
                    Row(row.fillMaxWidth().heightIn(min = 60.dp).padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        ShortcutIcon(shortcut, color)
                        Text(shortcut.label, Modifier.weight(1f).padding(horizontal = 14.dp), color = if (index >= 0) MaterialTheme.colorScheme.onSurface else OF.muted)
                        if (mode == "Order") {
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
            TextButton({ draft = ShortcutPreferences() }) { Text("Reset shortcuts") }
        }
    }
    if (colorKey.isNotEmpty()) {
        val shortcut = WorkoutShortcut.valueOf(colorKey)
        AlertDialog(onDismissRequest = { colorKey = "" }, title = { Text("${shortcut.label} color") }, text = {
            Column(Modifier.verticalScroll(rememberScrollState()).selectableGroup()) {
                (listOf<ShortcutColor?>(null) + ShortcutColor.entries).forEach { color ->
                    val selected = draft.colors[shortcut] == color
                    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
                        .selectable(selected, role = Role.RadioButton, onClick = {
                            draft = draft.copy(colors = if (color == null) draft.colors - shortcut else draft.colors + (shortcut to color))
                            colorKey = ""
                        }), verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected, null)
                        Text(color?.label ?: "Default", Modifier.weight(1f))
                        if (color != null) Box(Modifier.size(24.dp).background(Color(color.argb), OF.action))
                    }
                }
            }
        }, confirmButton = { TextButton({ colorKey = "" }) { Text("Cancel") } })
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ShortcutSheet(p: Preferences, active: Workout?, onClose: () -> Unit, onConfigure: () -> Unit, onAction: (WorkoutShortcut) -> Unit) {
    ModalBottomSheet(onDismissRequest = onClose, containerColor = OF.top) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 28.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClose) { Icon(Icons.Rounded.Close, "Close shortcuts") }
                Text("Shortcuts", Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall)
                IconButton(onConfigure) { Icon(Icons.Rounded.Tune, "Configure shortcuts") }
            }
            val actions = p.shortcuts.order.filter { it.availableInShortcuts }
            actions.forEachIndexed { index, shortcut ->
                val label = if (shortcut == WorkoutShortcut.EMPTY_WORKOUT && active != null) "Resume workout" else shortcut.label
                ListItem(headlineContent = { Text(label) },
                    supportingContent = if (shortcut == WorkoutShortcut.EMPTY_WORKOUT && active != null) ({ Text("Started ${p.clockTime(active.startedAt)}") }) else null,
                    leadingContent = { ShortcutIcon(shortcut, p.shortcuts.colors[shortcut]) },
                    modifier = Modifier.clickable(role = Role.Button) { onAction(shortcut) }
                        .semantics { stateDescription = if (index < 4) "Top shortcut ${index + 1}" else "More shortcuts" },
                    colors = ListItemDefaults.colors(containerColor = OF.top))
            }
            if (actions.isEmpty()) Text("No shortcuts selected. Use Configure shortcuts to add actions.", Modifier.padding(16.dp), color = OF.muted)
        }
    }
}
