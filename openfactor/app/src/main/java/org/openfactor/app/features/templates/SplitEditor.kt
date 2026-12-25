package org.openfactor.app

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/** The week stands at the top and fills up as it is chosen. A new one moves on by itself, so seven taps make a week. */
@Composable
internal fun SplitEditor(
    initial: TemplateSplit?, id: String, routines: List<Routine>,
    onBack: () -> Unit, onSave: (TemplateSplit) -> String?, onDelete: (() -> Unit)?,
) {
    // Saved state holds text only: an empty day is a rest day.
    val before = remember(initial) { arrayListOf(initial?.name.orEmpty()) + (initial?.days ?: List(7) { null }).map { it.orEmpty() } }
    var draft by rememberSaveable(id) { mutableStateOf(ArrayList(before)) }
    var day by rememberSaveable(id) { mutableIntStateOf(0) }
    var leaving by rememberSaveable(id) { mutableStateOf(false) }
    var error by rememberSaveable(id) { mutableStateOf<String?>(null) }
    val byId = remember(routines) { routines.associateBy { it.id } }
    val name = draft.first()
    val days = draft.drop(1).map { it.takeIf(byId::containsKey) }
    fun change(index: Int, value: String) { draft = ArrayList(draft).apply { set(index, value) }; error = null }
    fun choose(routine: String?) {
        change(day + 1, routine.orEmpty())
        if (initial == null && day < days.lastIndex) day++
    }
    fun leave() { if (draft != before) leaving = true else onBack() }
    BackHandler(onBack = ::leave)
    Column(Modifier.fillMaxSize().imePadding()) {
        PageHeading(if (initial == null) "New split" else "Edit split", ::leave)
        TemplateWeekStrip(days.map { byId[it]?.name }, day, { day = it }, Modifier.padding(horizontal = 6.dp, vertical = 8.dp))
        LazyColumn(Modifier.weight(1f).selectableGroup(), contentPadding = PaddingValues(bottom = 18.dp)) {
            item(key = "day") {
                Text("Day ${day + 1}", Modifier.padding(horizontal = Gutter, vertical = 10.dp)
                    .semantics { heading(); liveRegion = LiveRegionMode.Polite }, style = SectionStyle)
            }
            item(key = "rest") { DayChoice("Rest", null, days[day] == null) { choose(null) } }
            items(routines, key = { "routine-${it.id}" }) { routine -> DayChoice(routine.name, routine.outline(), days[day] == routine.id) { choose(routine.id) } }
            item(key = "name") {
                InputField(name, { change(0, it) }, Modifier.fillMaxWidth().padding(horizontal = Gutter, vertical = 18.dp),
                    label = { Text("Split name") }, placeholder = { Text(splitNameFor(days, routines), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    singleLine = true, isError = name.trim().length > SPLIT_NAME_LIMIT,
                    supportingText = if (name.trim().length > SPLIT_NAME_LIMIT) ({ Text("Use $SPLIT_NAME_LIMIT characters or fewer.") }) else null)
            }
            if (onDelete != null) item(key = "delete") {
                TextButton({ if (!runPersistenceAction(onDelete)) error = "Couldn't delete the split. Free up storage and try again." },
                    Modifier.padding(horizontal = 6.dp).heightIn(min = 48.dp)) { Text("Delete split", color = MaterialTheme.colorScheme.error) }
            }
            error?.let { item(key = "error") { Text(it, Modifier.padding(horizontal = Gutter), color = MaterialTheme.colorScheme.error) } }
        }
        if (days.any { it != null }) Box(Modifier.padding(horizontal = Gutter, vertical = 12.dp)) {
            PrimaryAction("Save split", {
                if (!runPersistenceAction { error = onSave(TemplateSplit(id, name, days)) })
                    error = "Couldn't save the split. Free up storage and try again."
            }, enabled = name.trim().length <= SPLIT_NAME_LIMIT)
        }
    }
    if (leaving) ConfirmDialog("Discard split changes?", "Your saved splits stay as they are.", "Discard", { leaving = false }, { leaving = false; onBack() })
}

@Composable
private fun DayChoice(name: String, detail: String?, chosen: Boolean, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().selectable(chosen, role = Role.RadioButton, onClick = onClick).heightIn(min = 60.dp).padding(horizontal = Gutter, vertical = 10.dp),
    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
) {
    Column(Modifier.weight(1f)) {
        Text(name, style = MaterialTheme.typography.titleMedium, fontWeight = if (chosen) FontWeight.Bold else FontWeight.Medium,
            maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (detail != null) Text(detail, color = OF.muted, style = MaterialTheme.typography.bodyMedium)
    }
    if (chosen) Icon(Icons.Rounded.Check, null, tint = OF.accent)
}
