package org.openfactor.app

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import org.json.JSONArray

internal val gymIcons =
    linkedMapOf(
        "gym" to Icons.Rounded.Warehouse,
        "home" to Icons.Rounded.Home,
        "commercial" to Icons.Rounded.Business,
        "garage" to Icons.Rounded.Garage,
        "outdoors" to Icons.Rounded.Park,
        "apartment" to Icons.Rounded.Apartment,
        "city" to Icons.Rounded.LocationCity,
        "cottage" to Icons.Rounded.Cottage,
        "castle" to Icons.Rounded.Castle,
        "cabin" to Icons.Rounded.Cabin,
        "house" to Icons.Rounded.House,
        "holiday-home" to Icons.Rounded.HolidayVillage,
        "bungalow" to Icons.Rounded.Bungalow,
        "chalet" to Icons.Rounded.Chalet,
        "villa" to Icons.Rounded.Villa,
        "roof" to Icons.Rounded.Roofing,
        "foundation" to Icons.Rounded.Foundation,
        "store" to Icons.Rounded.Storefront,
        "corporate" to Icons.Rounded.CorporateFare,
        "other-house" to Icons.Rounded.OtherHouses,
        "door" to Icons.Rounded.DoorFront,
        "domain" to Icons.Rounded.Domain,
        "home-work" to Icons.Rounded.HomeWork,
    )

@Composable
internal fun NewGymDialog(
    catalog: EquipmentCatalog,
    onDismiss: () -> Unit,
    onSave: (String, String, Set<String>) -> Unit,
) {
    var name by rememberSavedText { "New gym" }
    var icon by rememberSaveable { mutableStateOf("gym") }
    var preset by rememberSaveable { mutableStateOf("everything") }
    var panel by rememberSaveable { mutableStateOf(NewGymPanel.NONE) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("New gym profile") },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                FilledIconButton({ panel = NewGymPanel.ICON }) {
                    Icon(gymIcons[icon] ?: Icons.Rounded.Warehouse, "Choose gym icon")
                }
                InputField(name, { name = it }, label = { Text("Name") }, singleLine = true)
                Text("Pre-fill equipment?", style = MaterialTheme.typography.titleMedium)
                Box {
                    QuietButton({ panel = NewGymPanel.PRESET }) {
                        Text(
                            EquipmentCatalog.presetLabels[preset]
                                ?: if (preset == "everything") "Everything gym" else "Blank gym"
                        )
                        Icon(Icons.Rounded.ExpandMore, null)
                    }
                    DropdownMenu(panel == NewGymPanel.PRESET, { panel = NewGymPanel.NONE }) {
                        (linkedMapOf("everything" to "Everything gym") +
                                EquipmentCatalog.presetLabels +
                                ("blank" to "Blank gym"))
                            .forEach { (key, label) ->
                                DropdownMenuItem(
                                    text = { Text("$label · ${catalog.prefill(key).size}") },
                                    onClick = {
                                        preset = key
                                        panel = NewGymPanel.NONE
                                    },
                                )
                            }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                { onSave(name.trim(), icon, catalog.prefill(preset)) },
                enabled = name.isNotBlank(),
            ) {
                Text("Save")
            }
        },
        dismissButton = { TextButton(onDismiss) { Text("Cancel") } },
    )
    if (panel == NewGymPanel.ICON) AlertDialog(
        onDismissRequest = { panel = NewGymPanel.NONE }, title = { Text("Gym icon") },
        text = { GymIconChoices(icon) { icon = it; panel = NewGymPanel.NONE } },
        confirmButton = { TextButton({ panel = NewGymPanel.NONE }) { Text("Cancel") } },
    )
}

@Composable
internal fun GymIconChoices(selected: String, onSelect: (String) -> Unit) {
    Column(Modifier.heightIn(max = 300.dp).verticalScroll(rememberScrollState())) {
        gymIcons.entries.chunked(4).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                row.forEach { (key, icon) ->
                    FilledIconToggleButton(selected == key, { onSelect(key) }) {
                        Icon(icon, "$key gym icon")
                    }
                }
            }
        }
    }
}

@Composable
internal fun WeightSelectionDialog(
    name: String,
    initialKg: List<EquipmentWeight>,
    initialLb: List<EquipmentWeight>,
    initialPounds: Boolean,
    onDismiss: () -> Unit,
    onSave: (List<EquipmentWeight>, List<EquipmentWeight>) -> Unit,
) {
    var kgJson by rememberSaveable { mutableStateOf(GymCodec.encodeWeights(initialKg).toString()) }
    var lbJson by rememberSaveable { mutableStateOf(GymCodec.encodeWeights(initialLb).toString()) }
    var pounds by rememberSaveable { mutableStateOf(initialPounds) }
    var adding by rememberSaveable { mutableStateOf(false) }
    var newWeight by rememberSavedText { "" }
    val kg = GymCodec.decodeWeights(JSONArray(kgJson))
    val lb = GymCodec.decodeWeights(JSONArray(lbJson))
    val rows = if (pounds) lb else kg
    val unit = if (pounds) "lb" else "kg"
    fun update(rows: List<EquipmentWeight>) {
        val json = GymCodec.encodeWeights(rows).toString()
        if (pounds) lbJson = json else kgJson = json
    }
    Dialog(onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(color = OF.background, modifier = Modifier.fillMaxSize()) {
            Column(Modifier.safeDrawingPadding().imePadding()) {
                PageHeading(name, onDismiss, actions = {
                    IconButton({ newWeight = ""; adding = true }) { Icon(Icons.Rounded.Add, "Add weight") }
                })
                Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Weights", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                    ChoiceChip(!pounds, { pounds = false }, label = { Text("kg") })
                    Spacer(Modifier.width(8.dp))
                    ChoiceChip(pounds, { pounds = true }, label = { Text("lb") })
                }
                LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 18.dp)) {
                    if (rows.isEmpty()) item {
                        Text("No weights in $unit. Add a weight to create this list.", Modifier.padding(vertical = 24.dp), color = OF.muted)
                    }
                    items(rows, key = { it.value }) { row ->
                        val label = "${row.value.toBigDecimal().stripTrailingZeros().toPlainString()} $unit"
                        Column {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(label, style = MaterialTheme.typography.titleMedium)
                                    TextButton({
                                        update(rows.map { if (it == row) it.copy(quantity = if (it.quantity == null) 2 else null) else it })
                                    }, contentPadding = PaddingValues(0.dp)) {
                                        Text(if (row.quantity == null) "Set quantity" else "Remove quantity")
                                    }
                                }
                                Checkbox(row.enabled, { checked ->
                                    update(rows.map { if (it == row) it.copy(enabled = checked) else it })
                                }, Modifier.semantics { contentDescription = "Enable $label" })
                                IconButton({ update(rows - row) }) { Icon(Icons.Rounded.DeleteOutline, "Delete $label") }
                            }
                            row.quantity?.let { quantity ->
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    IconButton({ update(rows.map { if (it == row) it.copy(quantity = quantity - 1) else it }) }, enabled = quantity > 1) {
                                        Icon(Icons.Rounded.Remove, "Decrease $label quantity")
                                    }
                                    Text(quantity.toString(), Modifier.semantics { contentDescription = "$label quantity $quantity" })
                                    IconButton({ update(rows.map { if (it == row) it.copy(quantity = quantity + 1) else it }) }, enabled = quantity < Int.MAX_VALUE) {
                                        Icon(Icons.Rounded.Add, "Increase $label quantity")
                                    }
                                }
                            }
                            HorizontalDivider(color = OF.line)
                        }
                    }
                }
                Row(Modifier.fillMaxWidth().padding(18.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    QuietButton(onDismiss, Modifier.weight(1f)) { Text("Cancel") }
                    Button({ onSave(kg, lb) }, Modifier.weight(1f)) { Text("Save") }
                }
            }
        }
        if (adding) {
            val value = newWeight.toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0 }
            val duplicate = value != null && rows.any { it.value == value }
            AlertDialog(
                onDismissRequest = { adding = false },
                title = { Text("Add weight") },
                text = {
                    InputField(newWeight, { newWeight = it }, label = { Text("Weight ($unit)") },
                        singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        isError = newWeight.isNotBlank() && (value == null || duplicate),
                        supportingText = { Text(if (duplicate) "This weight already exists" else "Use a non-negative number") })
                },
                confirmButton = { TextButton({
                    update((rows + EquipmentWeight(value!!)).sortedBy { it.value })
                    adding = false
                }, enabled = value != null && !duplicate) { Text("Add") } },
                dismissButton = { TextButton({ adding = false }) { Text("Cancel") } },
            )
        }
    }
}

private enum class NewGymPanel { NONE, PRESET, ICON }
