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
    if (picking) DayPicker(parsed, null, { picking = false }) { onChange(it.toString()); picking = false }
}

/** A day is chosen, not spelled. After [latest] there is nothing to choose. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DayPicker(day: LocalDate?, latest: LocalDate?, onDismiss: () -> Unit, onPick: (LocalDate) -> Unit) {
    val state = rememberDatePickerState(
        initialSelectedDateMillis = day?.takeIf { it.year in 1900..2100 }?.toEpochDay()?.times(86_400_000),
        selectableDates = remember(latest) {
            if (latest == null) DatePickerDefaults.AllDates else object : SelectableDates {
                override fun isSelectableDate(utcTimeMillis: Long) = utcTimeMillis / 86_400_000 <= latest.toEpochDay()
                override fun isSelectableYear(year: Int) = year <= latest.year
            }
        },
    )
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton({ state.selectedDateMillis?.let { onPick(LocalDate.ofEpochDay(it / 86_400_000)) } ?: onDismiss() }) { Text("Set date") } },
        dismissButton = { TextButton(onDismiss) { Text("Cancel") } },
    ) { DatePicker(state) }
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
