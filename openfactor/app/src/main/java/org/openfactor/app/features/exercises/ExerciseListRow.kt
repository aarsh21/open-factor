package org.openfactor.app

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
        Modifier.fillMaxWidth().actionRow(onClick = onOpen).padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        ExerciseImage(e, Modifier.width(46.dp).height(62.dp))
        Text(e.title, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge,
            fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
        RoundAction(
            if (picking && selected) Icons.Rounded.Check
            else if (picking) Icons.Rounded.Add
            else if (favorite) Icons.Rounded.Star else Icons.Rounded.StarOutline,
            if (picking && selected) "Remove ${e.name} from selection"
            else if (picking) "Add ${e.name}"
            else if (favorite) "Remove ${e.name} from favorites" else "Add ${e.name} to favorites",
        ) {
            onAction()
        }
    }
    HorizontalDivider(Modifier.padding(start = 60.dp), color = OF.line.copy(alpha = 0.5f))
}
