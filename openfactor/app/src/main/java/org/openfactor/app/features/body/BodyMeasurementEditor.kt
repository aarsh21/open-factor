package org.openfactor.app

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import java.time.format.DateTimeFormatter

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BodyMeasurementEditor(
    record: BodyMeasurementRecord?,
    onBack: () -> Unit,
    onSave: (BodyMeasurementRecord) -> Unit,
    onDelete: () -> Unit,
    visibility: DataVisibility = DataVisibility(),
) {
    val id = rememberSaveable { record?.id ?: newId() }
    var date by rememberSaveable { mutableStateOf((record?.date ?: LocalDate.now()).toString()) }
    var values by rememberSaveable {
        mutableStateOf(
            BodyMeasurement.entries.map { record?.centimeters?.get(it)?.bodyNumber(6) ?: "" }
        )
    }
    var visualFat by rememberSaveable {
        mutableStateOf(record?.visualBodyFatPercent?.bodyNumber(6) ?: "")
    }
    var error by rememberSaveable { mutableStateOf("") }
    var deleting by remember { mutableStateOf(false) }
    var reference by rememberSaveable { mutableStateOf(false) }
    var choosingDate by rememberSaveable { mutableStateOf(false) }
    var proposedDate by rememberSaveable { mutableStateOf(date) }
    val fatValid = visualFat.isBlank() || visualFat.bodyDecimal()?.let { it in 0.0..100.0 } == true
    val visibleFields = BodyMeasurement.entries.filter { visibility.isVisible(it.key) }
    ModalBottomSheet(
        onDismissRequest = onBack,
        // Keep a reachable outside-dismissal strip below status bars and display cutouts.
        modifier =
            Modifier.padding(
                top = WindowInsets.safeDrawing.asPaddingValues().calculateTopPadding() + 48.dp
            ),
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = OF.card,
    ) {
        Column(Modifier.fillMaxWidth().fillMaxHeight().imePadding()) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onBack) { Icon(Icons.Rounded.Close, "Close measurements") }
                TextButton(
                    {
                        proposedDate = date
                        choosingDate = true
                    },
                    Modifier.weight(1f).semantics { contentDescription = "Change measurement date" },
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                LocalDate.parse(date)
                                    .format(DateTimeFormatter.ofPattern("dd/MM/uuuu")),
                                style = MaterialTheme.typography.titleMedium,
                            )
                            Icon(Icons.Rounded.ArrowDropDown, null)
                        }
                        Text(
                            "Full Body",
                            color = OF.muted,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
                if (record != null)
                    IconButton({ deleting = true }) {
                        Icon(Icons.Rounded.DeleteOutline, "Delete measurements")
                    }
                else Spacer(Modifier.width(48.dp))
            }
            HorizontalDivider(color = OF.line)
            LazyColumn(
                Modifier.weight(1f),
                contentPadding = PaddingValues(18.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                item {
                    SectionTitle("Body Fat")
                    FullBodyNumberField(
                        visualFat,
                        {
                            visualFat = it
                            error = ""
                        },
                        "Visual Body Fat",
                        "%",
                        !fatValid,
                        "Enter 0–100%, or leave blank.",
                        trailing = {
                            FilledTonalButton(
                                { reference = true },
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier.heightIn(min = 56.dp),
                            ) {
                                Icon(Icons.Rounded.GridView, null, Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Reference")
                            }
                        },
                    )
                }
                visibleFields.forEachIndexed { visibleIndex, field ->
                    if (visibleIndex == 0 || visibleFields[visibleIndex - 1].group != field.group)
                        item { SectionTitle(field.group) }
                    item(key = field.key) {
                        // The draft retains every field, including hidden saved values.
                        val index = field.ordinal
                        val text = values[index]
                        val valid =
                            text.isBlank() ||
                                text.bodyDecimal()?.let { it > 0 && it <= 1000 } == true
                        FullBodyNumberField(
                            text,
                            { next ->
                                values =
                                    values.mapIndexed { i, value ->
                                        if (i == index) next else value
                                    }
                                error = ""
                            },
                            field.label,
                            "cm",
                            !valid,
                            "Enter more than 0 and at most 1000 cm, or leave blank.",
                        )
                    }
                }
                if (visibleFields.size < BodyMeasurement.entries.size)
                    item {
                        Text(
                            "Hidden measurements stay saved. Change their visibility in Settings.",
                            color = OF.muted,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                item {
                    Text(
                        "Enter at least one value. Circumferences are stored in cm. Visual body fat is your manually entered percentage; no estimate is calculated.",
                        color = OF.muted,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
            BodySaveFooter(error) {
                runCatching {
                        require(fatValid) { "Visual body fat must be 0–100%, or blank." }
                        val parsed =
                            BodyMeasurement.entries
                                .mapIndexedNotNull { index, field ->
                                    val text = values[index]
                                    if (text.isBlank()) null
                                    else {
                                        val original = record?.centimeters?.get(field)
                                        val number =
                                            if (original != null && text == original.bodyNumber(6))
                                                original
                                            else text.bodyDecimal()
                                        require(number != null && number > 0 && number <= 1000) {
                                            "${field.label}: enter more than 0 and at most 1000 cm."
                                        }
                                        field to number
                                    }
                                }
                                .toMap()
                        val percent =
                            if (visualFat.isBlank()) null
                            else if (
                                record?.visualBodyFatPercent != null &&
                                    visualFat == record.visualBodyFatPercent?.bodyNumber(6)
                            )
                                record.visualBodyFatPercent
                            else visualFat.bodyDecimal()
                        val entry =
                            BodyMeasurementRecord(id, LocalDate.parse(date), parsed, percent)
                        entry.validate()
                        onSave(entry)
                    }
                    .onFailure { error = it.message ?: "Could not save measurements" }
            }
        }
    }
    if (reference) BodyFatReferenceSheet { reference = false }
    if (choosingDate)
        AlertDialog(
            onDismissRequest = { choosingDate = false },
            title = { Text("Record date") },
            text = { BodyDateField(proposedDate) { proposedDate = it } },
            confirmButton = {
                TextButton(
                    {
                        date = proposedDate
                        choosingDate = false
                        error = ""
                    },
                    enabled = runCatching { LocalDate.parse(proposedDate) }.isSuccess,
                ) {
                    Text("Apply date")
                }
            },
            dismissButton = { TextButton({ choosingDate = false }) { Text("Cancel") } },
        )
    if (deleting)
        ConfirmDialog(
            "Delete measurements?",
            "This removes only this dated full-body record.",
            "Delete",
            { deleting = false },
            {
                runCatching(onDelete).onFailure {
                    error = it.message ?: "Could not delete measurements"
                }
                deleting = false
            },
        )
}
