package org.openfactor.app

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import java.time.LocalDate

@Composable
fun BodyDataScreen(
    data: AppData,
    tab: Int,
    onTab: (Int) -> Unit,
    onBack: () -> Unit,
    onWeight: (String) -> Unit,
    onMeasurements: (String) -> Unit,
    onPhotos: (String) -> Unit,
    photoStore: ProgressPhotoStore,
    onCharts: () -> Unit,
) {
    val measurements = tab == 1
    Column(Modifier.fillMaxSize()) {
        PageHeading("Body Data", onBack)
        ScrollableTabRow(tab, edgePadding = 0.dp) {
            listOf("Scale Weight", "Measurements", "Photos").forEachIndexed { index, title ->
                Tab(tab == index, { onTab(index) }, text = { Text(title) })
            }
        }
        if (tab == 2) {
            ProgressPhotoHistory(data.progressPhotos, photoStore, onPhotos)
            return@Column
        }
        LazyColumn(
            contentPadding = PaddingValues(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                PrimaryAction(
                    if (measurements) "Log Measurements" else "Log Weight",
                    { if (measurements) onMeasurements("") else onWeight("") },
                    icon = Icons.Rounded.Add,
                )
            }
            item {
                Text(
                    "Saved on this device · included in JSON backups",
                    color = OF.muted,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            item {
                QuietButton(onCharts, Modifier.fillMaxWidth()) {
                    Icon(Icons.Rounded.ShowChart, null)
                    Spacer(Modifier.width(8.dp))
                    Text("View Charts")
                }
            }
            if (measurements) {
                if (data.bodyMeasurements.isEmpty())
                    item {
                        EmptyContent(
                            Icons.Rounded.Straighten,
                            "No measurements yet",
                            "Log visual body fat or full-body measurements in centimeters. Tap a saved record to edit or delete it.",
                        )
                    }
                items(data.bodyMeasurements.sortedByDescending { it.date }, key = { it.id }) {
                    record ->
                    OpenRows(Modifier.itemMotion(this)) {
                        ListItem(
                            headlineContent = { Text(record.date.toString()) },
                            supportingContent = {
                                Column {
                                    record.visualBodyFatPercent?.let {
                                        Text("Visual Body Fat: ${it.bodyNumber()}%")
                                    }
                                    BodyMeasurement.entries
                                        .filter { it in record.centimeters }
                                        .take(3)
                                        .forEach {
                                            Text(
                                                "${it.label}: ${record.centimeters.getValue(it).bodyNumber()} cm"
                                            )
                                        }
                                    if (record.centimeters.size > 3)
                                        Text("+${record.centimeters.size - 3} more measurements")
                                }
                            },
                            trailingContent = {
                                Icon(Icons.Rounded.Edit, "Edit measurements ${record.date}")
                            },
                            modifier = Modifier.clickable { onMeasurements(record.id) },
                            colors = ListItemDefaults.colors(containerColor = androidx.compose.ui.graphics.Color.Transparent),
                        )
                    }
                }
            } else {
                if (data.scaleWeights.isEmpty())
                    item {
                        EmptyContent(
                            Icons.Rounded.MonitorWeight,
                            "No weigh-ins yet",
                            "Log your scale weight and optional body fat. Tap a saved record to edit or delete it.",
                        )
                    }
                items(data.scaleWeights.sortedByDescending { it.date }, key = { it.id }) { record ->
                    OpenRows(Modifier.itemMotion(this)) {
                        ListItem(
                            headlineContent = {
                                Text(
                                    "${record.weightKg.bodyWeightNumber(data.preferences.pounds)} ${if (data.preferences.pounds) "lb" else "kg"}"
                                )
                            },
                            supportingContent = {
                                Text(
                                    record.date.toString() +
                                        (record.bodyFatPercent?.let {
                                            " · Body fat ${it.bodyNumber()}%"
                                        } ?: "")
                                )
                            },
                            trailingContent = {
                                Icon(Icons.Rounded.Edit, "Edit weight ${record.date}")
                            },
                            modifier = Modifier.clickable { onWeight(record.id) },
                            colors = ListItemDefaults.colors(containerColor = androidx.compose.ui.graphics.Color.Transparent),
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun ScaleWeightEditor(
    record: ScaleWeightRecord?,
    pounds: Boolean,
    onBack: () -> Unit,
    onSave: (ScaleWeightRecord) -> Unit,
    onDelete: () -> Unit,
) {
    val id = rememberSaveable { record?.id ?: newId() }
    var date by rememberSaveable { mutableStateOf((record?.date ?: LocalDate.now()).toString()) }
    var inputPounds by rememberSaveable { mutableStateOf(pounds) }
    var weight by rememberSaveable {
        mutableStateOf(record?.weightKg?.bodyWeightNumber(inputPounds, 6) ?: "")
    }
    var fat by rememberSaveable { mutableStateOf(record?.bodyFatPercent?.bodyNumber(6) ?: "") }
    var error by rememberSaveable { mutableStateOf("") }
    var deleting by remember { mutableStateOf(false) }
    val parsedWeight = weight.bodyDecimal()?.let { if (inputPounds) it / 2.2046226218 else it }
    val weightValid = parsedWeight != null && parsedWeight > 0 && parsedWeight <= 5000
    val fatValid = fat.isBlank() || fat.bodyDecimal()?.let { it in 0.0..100.0 } == true
    Column(Modifier.fillMaxSize().imePadding()) {
        PageHeading(
            "Scale Weight",
            onBack,
            actions = {
                if (record != null)
                    IconButton({ deleting = true }) {
                        Icon(Icons.Rounded.DeleteOutline, "Delete weight")
                    }
            },
        )
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            BodyDateField(
                date,
                {
                    date = it
                    error = ""
                },
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Weight unit", Modifier.weight(1f))
                listOf(false to "kg", true to "lb").forEach { (usePounds, label) ->
                    ChoiceChip(
                        inputPounds == usePounds,
                        {
                            if (inputPounds != usePounds) {
                                if (parsedWeight != null)
                                    weight = parsedWeight.bodyWeightNumber(usePounds, 6)
                                inputPounds = usePounds
                                error = ""
                            }
                        },
                        label = { Text(label) },
                    )
                }
            }
            BodyNumberField(
                weight,
                {
                    weight = it
                    error = ""
                },
                "Weight",
                if (inputPounds) "lb" else "kg",
                weight.isNotBlank() && !weightValid,
                "Enter a positive weight (at most 5000 kg).",
            )
            BodyNumberField(
                fat,
                {
                    fat = it
                    error = ""
                },
                "Body Fat (optional)",
                "%",
                !fatValid,
                "Enter 0–100%, or leave blank.",
            )
            Text(
                "Body fat is a manually entered percentage. No estimate is calculated.",
                color = OF.muted,
            )
        }
        BodySaveFooter(error) {
            runCatching {
                    require(weightValid) { "Enter a positive weight (at most 5000 kg)." }
                    require(fatValid) { "Body fat must be 0–100%, or blank." }
                    // Preserve the exact stored value when an existing entry is saved unchanged.
                    val kg =
                        if (
                            record != null &&
                                weight == record.weightKg.bodyWeightNumber(inputPounds, 6)
                        )
                            record.weightKg
                        else requireNotNull(parsedWeight)
                    val percent =
                        if (fat.isBlank()) null
                        else if (
                            record?.bodyFatPercent != null &&
                                fat == record.bodyFatPercent?.bodyNumber(6)
                        )
                            record.bodyFatPercent
                        else fat.bodyDecimal()
                    onSave(ScaleWeightRecord(id, LocalDate.parse(date), kg, percent))
                }
                .onFailure { error = it.message ?: "Could not save weight" }
        }
    }
    if (deleting)
        ConfirmDialog(
            "Delete weigh-in?",
            "This removes only this dated weight and its body fat value.",
            "Delete",
            { deleting = false },
            {
                runCatching(onDelete).onFailure { error = it.message ?: "Could not delete weight" }
                deleting = false
            },
        )
}
