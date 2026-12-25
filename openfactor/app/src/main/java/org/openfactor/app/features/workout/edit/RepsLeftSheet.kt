package org.openfactor.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/** How many more reps there would have been. One tap answers it, and only an answer that makes sense can be given. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun RepsLeftSheet(set: String, chosen: Int?, onDismiss: () -> Unit, onChoose: (Int?) -> Unit) = ModalBottomSheet(
    onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = OF.card,
) {
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = Gutter).padding(bottom = 24.dp)) {
        Text("Reps left", style = MaterialTheme.typography.titleLarge)
        Text(set, Modifier.padding(top = 2.dp, bottom = 18.dp), color = OF.muted)
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(0..5, 6..10).forEach { row -> Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                row.forEach { left ->
                    val picked = left == chosen
                    Box(
                        Modifier.weight(1f).heightIn(min = 56.dp).clip(OF.field).background(if (picked) MaterialTheme.colorScheme.primary else OF.elevated)
                            .selectable(picked, role = Role.RadioButton) { onChoose(left) }.semantics { contentDescription = if (left == 1) "1 rep left" else "$left reps left" },
                        contentAlignment = Alignment.Center,
                    ) { Text("$left", color = if (picked) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, maxLines = 1) }
                }
                if (row.count() < 6) Spacer(Modifier.weight(1f))
            } }
        }
        if (chosen != null) TextButton({ onChoose(null) }, Modifier.padding(top = 10.dp).fillMaxWidth().heightIn(min = 48.dp)) { Text("Remove rating") }
    }
}
