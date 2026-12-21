package org.openfactor.app

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

@Composable
internal fun ExerciseListRow(
    e: Exercise,
    picking: Boolean,
    selected: Boolean,
    favorite: Boolean,
    onOpen: () -> Unit,
    onAction: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().actionRow(onClick = onOpen).padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        ExerciseImage(e, Modifier.width(48.dp).height(60.dp).clip(OF.field))
        Text(e.title, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge,
            fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
        // Adding is this list's job when picking; a favourite is only a mark, so it stays a mark.
        val icon = if (picking && selected) Icons.Rounded.Check
            else if (picking) Icons.Rounded.Add
            else if (favorite) Icons.Rounded.Star else Icons.Rounded.StarOutline
        val description = if (picking && selected) "Remove ${e.name} from selection"
            else if (picking) "Add ${e.name}"
            else if (favorite) "Remove ${e.name} from favorites" else "Add ${e.name} to favorites"
        if (picking) RoundAction(icon, description, onAction)
        else IconButton(onAction) { Icon(icon, description, tint = if (favorite) LocalContentColor.current else OF.muted) }
    }
    HorizontalDivider(Modifier.padding(start = 62.dp), color = OF.line.copy(alpha = 0.5f))
}
