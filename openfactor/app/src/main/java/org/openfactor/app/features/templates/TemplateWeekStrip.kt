package org.openfactor.app

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

@Composable internal fun TemplateSplitRow(name: String, days: List<String?>, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().actionRow(onClick = onClick).padding(vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(name, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
            Icon(Icons.Rounded.ChevronRight, null)
        }
        TemplateWeekStrip(days)
    }
}
@Composable internal fun TemplateWeekStrip(
    days: List<String?>, selectedDay: Int? = null, onSelect: ((Int) -> Unit)? = null, modifier: Modifier = Modifier,
) {
    val cell: @Composable (Int, String?, Modifier) -> Unit = { index, name, cellModifier ->
        val label = when {
            name == null -> "Rest"
            name.startsWith("Full body", true) -> name.replace("body", "").replace("  ", " ")
            name.startsWith("Shoulder", true) -> "Delts"
            else -> name
        }
        val selected = selectedDay == index
        Column(cellModifier.heightIn(min = 64.dp).then(if (onSelect != null) Modifier
            .selectable(selected, role = Role.Tab) { onSelect(index) }
            .semantics(mergeDescendants = true) { contentDescription = "Day ${index + 1}, ${name ?: "Rest"}" } else Modifier)
            .padding(vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text((index + 1).toString(), color = OF.muted, style = MaterialTheme.typography.labelSmall)
            Surface(shape = androidx.compose.foundation.shape.RoundedCornerShape(8.dp),
                color = if (selected) MaterialTheme.colorScheme.onSurface else if (name == null) OF.background else OF.card,
                contentColor = if (selected) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.onSurface) {
                Text(label, Modifier.fillMaxWidth().padding(horizontal = 2.dp, vertical = 8.dp),
                    style = MaterialTheme.typography.labelSmall, minLines = 2, maxLines = 2,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center, overflow = TextOverflow.Ellipsis)
            }
        }
    }
    BoxWithConstraints(modifier.fillMaxWidth()) {
        if (onSelect != null && maxWidth < 336.dp) LazyRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            items(days.mapIndexed { index, name -> index to name }, key = { it.first }) { (index, name) -> cell(index, name, Modifier.width(52.dp)) }
        } else Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            days.forEachIndexed { index, name -> cell(index, name, Modifier.weight(1f)) }
        }
    }
}
