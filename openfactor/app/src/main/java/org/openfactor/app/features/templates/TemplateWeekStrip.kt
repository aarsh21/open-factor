package org.openfactor.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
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
            .clearAndSetSemantics { contentDescription = "Day ${index + 1}, ${name ?: "Rest"}" } else Modifier)
            .padding(horizontal = 2.dp, vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally,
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
            // A seventh of the screen: larger than this, "Rest" is cut in two. The names stand in full below.
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, density.fontScale.coerceAtMost(1.1f))) { Text(label, Modifier.fillMaxWidth(), color = if (selected || (onSelect == null && name != null)) MaterialTheme.colorScheme.onSurface else OF.muted,
                style = MaterialTheme.typography.labelSmall, minLines = 1, maxLines = 2,
                textAlign = TextAlign.Center, overflow = TextOverflow.Ellipsis) }
        }
    }
    BoxWithConstraints(modifier.fillMaxWidth()) {
        if (onSelect != null && maxWidth < 336.dp) {
            // Too narrow for a week: half a day shows at the edge, and a chosen one that is not all there is brought into sight.
            val list = rememberLazyListState()
            LaunchedEffect(selectedDay) {
                val day = selectedDay ?: return@LaunchedEffect
                val view = list.layoutInfo
                val seen = view.visibleItemsInfo.firstOrNull { it.index == day }
                if (seen == null || seen.offset < 0 || seen.offset + seen.size > view.viewportEndOffset)
                    list.animateScrollToItem(if (day <= list.firstVisibleItemIndex) (day - 1).coerceAtLeast(0) else (day - 3).coerceAtLeast(0))
            }
            val wide = maxWidth / 5.5f
            LazyRow(state = list) { items(days.mapIndexed { index, name -> index to name }, key = { it.first }) { (index, name) -> cell(index, name, Modifier.width(wide)) } }
        } else Row(Modifier.fillMaxWidth()) { days.forEachIndexed { index, name -> cell(index, name, Modifier.weight(1f)) } }
    }
}
