package org.openfactor.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

@Composable internal fun TemplateSplitRow(name: String, days: List<String?>, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().actionRow(onClick = onClick).padding(vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(name, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
            Icon(Icons.Rounded.ChevronRight, null, tint = OF.muted)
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
            // A week is seven bars: a training day stands up in the accent, a rest day stays on the floor.
            Box(Modifier.fillMaxWidth().height(28.dp), contentAlignment = Alignment.BottomCenter) {
                Box(Modifier.fillMaxWidth().height(if (name == null) 3.dp else 28.dp).clip(RoundedCornerShape(5.dp)).background(when {
                    name == null -> if (selected) MaterialTheme.colorScheme.onSurface else OF.line
                    selected || onSelect == null -> OF.accent
                    else -> OF.accent.copy(alpha = .35f)
                }))
            }
            Text(label, Modifier.fillMaxWidth(), color = if (selected || (onSelect == null && name != null)) MaterialTheme.colorScheme.onSurface else OF.muted,
                style = MaterialTheme.typography.labelSmall, minLines = 1, maxLines = 2,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center, overflow = TextOverflow.Ellipsis)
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
