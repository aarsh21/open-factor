package org.openfactor.app

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import coil3.compose.SubcomposeAsyncImage

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ResistanceFilterSheet(equipment: List<EquipmentItem>, selected: String, dismiss: () -> Unit, select: (String) -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    val order = listOf("Personal", "Free Weights", "Loadable Bars", "Fixed Weight Bars", "Bands & Ropes", "Cable Machines", "Cardio", "Plate Loaded Machines", "Pin Loaded Machines")
    val groups = remember(equipment, query) {
        equipment.filter { it.name.contains(query, true) }.groupBy { it.category }
            .toList().sortedBy { order.indexOf(it.first).takeIf { index -> index >= 0 } ?: order.size }
    }
    ModalBottomSheet(onDismissRequest = dismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(.9f).imePadding()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(dismiss) { Icon(Icons.Rounded.Close, "Close Resistance") }
                Text("Resistance", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                Spacer(Modifier.width(48.dp))
            }
            key(query) {
                LazyColumn(Modifier.weight(1f)) {
                    item {
                        ListItem(
                            headlineContent = { Text("All Resistance") },
                            trailingContent = { RadioButton(selected.isEmpty(), null) },
                            modifier = Modifier.clickable { select("") },
                        )
                    }
                    if (groups.isEmpty()) item { Text("No matching equipment", Modifier.padding(18.dp), color = OF.muted) }
                    groups.forEach { (category, items) ->
                        item(key = "category-$category") {
                            Box(Modifier.padding(horizontal = 16.dp)) { SectionTitle(if (category == "Personal") "Bodyweight" else category) }
                        }
                        items(items, key = { it.id }) { item ->
                            ListItem(
                                headlineContent = { Text(if (item.name.equals("Bodyweight only", true)) "Bodyweight Only" else item.name) },
                                leadingContent = { SubcomposeAsyncImage("file:///android_asset/reference/equipment/${item.id}.png", null, Modifier.size(48.dp),
                                    error = { Icon(Icons.Rounded.FitnessCenter, null, tint = OF.muted) }) },
                                trailingContent = { RadioButton(item.id == selected, null) },
                                modifier = Modifier.clickable { select(item.id) },
                            )
                            HorizontalDivider(color = OF.line)
                        }
                    }
                }
            }
            OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth().padding(12.dp),
                placeholder = { Text("Filter equipment by name") }, leadingIcon = { Icon(Icons.Rounded.Search, null) },
                trailingIcon = { if (query.isNotEmpty()) IconButton({ query = "" }) { Icon(Icons.Rounded.Close, "Clear equipment search") } },
                singleLine = true, shape = RoundedCornerShape(50), colors = searchFieldColors())
        }
    }
}

@Composable
internal fun FilterChooser(
    title: String,
    values: List<String>,
    selected: String,
    onSelect: (String) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        TextButton({ expanded = true }) {
            Text(if (selected.startsWith("All ")) title else selected)
            Icon(Icons.Rounded.ExpandMore, null)
        }
        DropdownMenu(expanded, { expanded = false }) {
            values.forEach { v ->
                DropdownMenuItem(
                    text = { Text(v) },
                    onClick = {
                        expanded = false
                        onSelect(v)
                    },
                )
            }
        }
    }
}
