package org.openfactor.app

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import java.util.Date

@Composable
internal fun FullBodyNumberField(value: String, onChange: (String) -> Unit, label: String, unit: String, invalid: Boolean, message: String) =
    NumberLine(label, value, unit, onChange, problem = message.takeIf { invalid }, description = "$label ($unit)")

@Composable
internal fun BodyNumberField(
    value: String,
    onChange: (String) -> Unit,
    label: String,
    unit: String,
    invalid: Boolean,
    message: String,
) {
    InputField(
        value,
        onChange,
        Modifier.fillMaxWidth(),
        label = { Text(label) },
        suffix = { Text(unit) },
        singleLine = true,
        isError = invalid,
        supportingText = if (invalid) ({ Text(message) }) else null,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BodyDateField(value: String, onChange: (String) -> Unit) {
    var picking by remember { mutableStateOf(false) }
    val parsed = runCatching { LocalDate.parse(value) }.getOrNull()
    // A date is chosen, not spelled; the picker has its own keyboard for old ones.
    Row(
        Modifier.fillMaxWidth().clip(OF.field).background(MaterialTheme.colorScheme.onSurface.copy(alpha = .07f))
            .clickable(onClickLabel = "Choose date", role = Role.Button) { picking = true }.heightIn(min = 56.dp).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text("Date", color = OF.muted, style = MaterialTheme.typography.bodySmall)
            Text(parsed?.dayTitle(rememberToday()) ?: "Choose a date")
        }
        Icon(Icons.Rounded.CalendarMonth, null, tint = OF.muted)
    }
    if (picking) {
        val state =
            rememberDatePickerState(
                initialSelectedDateMillis =
                    parsed?.takeIf { it.year in 1900..2100 }?.toEpochDay()?.times(86_400_000)
            )
        DatePickerDialog(
            onDismissRequest = { picking = false },
            confirmButton = {
                TextButton({
                    state.selectedDateMillis?.let {
                        onChange(LocalDate.ofEpochDay(it / 86_400_000).toString())
                    }
                    picking = false
                }) {
                    Text("Set date")
                }
            },
            dismissButton = { TextButton({ picking = false }) { Text("Cancel") } },
        ) {
            DatePicker(state)
        }
    }
}

@Composable
internal fun BodySaveFooter(error: String, enabled: Boolean = true, save: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error)
        PrimaryAction("Save", save, enabled = enabled)
    }
}
