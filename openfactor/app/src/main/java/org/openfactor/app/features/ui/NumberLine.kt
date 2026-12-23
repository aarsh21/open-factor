package org.openfactor.app

import androidx.compose.ui.text.style.Hyphens
import androidx.compose.ui.platform.LocalDensity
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
    /** Said in place of the number while there is none. */ empty: String = "",
) {
    val interactions = remember { MutableInteractionSource() }
    val focused by interactions.collectIsFocusedAsState()
    // The number is what is read: with large letters it gets the room, and the unit gives way.
    val large = LocalDensity.current.fontScale > 1.4f
    val ink = MaterialTheme.colorScheme.onSurface
    val fill = when { problem != null -> MaterialTheme.colorScheme.error.copy(alpha = .14f); focused -> ink.copy(alpha = .14f); else -> ink.copy(alpha = .07f) }
    val number = MaterialTheme.typography.titleLarge.copy(color = ink, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.End, fontFeatureSettings = "tnum")
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp).clearAndSetSemantics { }) {
            Text(label, style = MaterialTheme.typography.bodyLarge.copy(hyphens = Hyphens.Auto))
            if (problem != null) Text(problem, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }
        BasicTextField(value, onChange, Modifier.width(if (large) 158.dp else 148.dp).semantics { contentDescription = description; if (problem != null) error(problem) },
            textStyle = number, singleLine = true, interactionSource = interactions, cursorBrush = SolidColor(ink),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = if (last) ImeAction.Done else ImeAction.Next)) { field ->
            Row(Modifier.clip(OF.field).background(fill).heightIn(min = 48.dp).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
                    if (value.isEmpty() && empty.isNotEmpty() && !focused) Text(empty, Modifier.clearAndSetSemantics { }, color = OF.muted, style = MaterialTheme.typography.bodyLarge)
                    field()
                }
                Box(Modifier.width(if (large) 44.dp else 38.dp).padding(start = 6.dp)) { FitText(unit, MaterialTheme.typography.bodyMedium, color = OF.muted, smallest = .5f) }
            }
        }
    }
}
