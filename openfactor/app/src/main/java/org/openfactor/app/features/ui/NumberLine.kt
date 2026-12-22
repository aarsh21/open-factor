package org.openfactor.app

import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** One line of the printed table: the name where the pack has it, the number large on the right. */
@Composable
internal fun NumberLine(
    label: String, value: String, unit: String, onChange: (String) -> Unit, last: Boolean = false, problem: String? = null, description: String = "$label, $unit",
) {
    val interactions = remember { MutableInteractionSource() }
    val focused by interactions.collectIsFocusedAsState()
    val ink = MaterialTheme.colorScheme.onSurface
    val fill = when { problem != null -> MaterialTheme.colorScheme.error.copy(alpha = .14f); focused -> ink.copy(alpha = .14f); else -> ink.copy(alpha = .07f) }
    val number = MaterialTheme.typography.titleLarge.copy(color = ink, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.End, fontFeatureSettings = "tnum")
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp).clearAndSetSemantics { }) {
            Text(label, style = MaterialTheme.typography.bodyLarge)
            if (problem != null) Text(problem, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }
        BasicTextField(value, onChange, Modifier.width(148.dp).semantics { contentDescription = description; if (problem != null) error(problem) },
            textStyle = number, singleLine = true, interactionSource = interactions, cursorBrush = SolidColor(ink),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = if (last) ImeAction.Done else ImeAction.Next)) { field ->
            Row(Modifier.clip(OF.field).background(fill).heightIn(min = 48.dp).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) { field() }
                Text(unit, Modifier.width(38.dp).padding(start = 6.dp), color = OF.muted, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}
