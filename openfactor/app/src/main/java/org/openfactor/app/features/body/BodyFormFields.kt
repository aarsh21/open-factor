package org.openfactor.app

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import java.time.LocalDate

@Composable
internal fun FullBodyNumberField(
    value: String,
    onChange: (String) -> Unit,
    label: String,
    unit: String,
    invalid: Boolean,
    message: String,
    trailing: (@Composable () -> Unit)? = null,
) {
    val focus = remember { FocusRequester() }
    Column(
        Modifier.fillMaxWidth().clickable { focus.requestFocus() },
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(label, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            TextField(
                value,
                onChange,
                Modifier.weight(1f).focusRequester(focus).semantics {
                    contentDescription = "$label ($unit)"
                },
                suffix = { Text(unit) },
                singleLine = true,
                isError = invalid,
                shape = RoundedCornerShape(8.dp),
                colors =
                    TextFieldDefaults.colors(
                        focusedContainerColor = OF.elevated,
                        unfocusedContainerColor = OF.elevated,
                        focusedIndicatorColor = Color.Transparent,
                        unfocusedIndicatorColor = Color.Transparent,
                    ),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            )
            trailing?.invoke()
        }
        if (invalid)
            Text(
                message,
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
            )
    }
}

@Composable
internal fun BodyNumberField(
    value: String,
    onChange: (String) -> Unit,
    label: String,
    unit: String,
    invalid: Boolean,
    message: String,
) {
    OutlinedTextField(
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
    OutlinedTextField(
        value,
        onChange,
        Modifier.fillMaxWidth(),
        label = { Text("Date (YYYY-MM-DD)") },
        singleLine = true,
        isError = parsed == null,
        supportingText =
            if (parsed == null) ({ Text("Enter a valid date, for example 2026-10-22.") }) else null,
        trailingIcon = {
            IconButton({ picking = true }) { Icon(Icons.Rounded.CalendarMonth, "Choose date") }
        },
    )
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
