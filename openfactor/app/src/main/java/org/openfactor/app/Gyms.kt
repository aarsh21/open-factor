package org.openfactor.app

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import coil3.compose.AsyncImage

@Composable
fun GymProfilesScreen(
    data: AppData,
    vm: WorkoutViewModel,
    onBack: () -> Unit,
    onEdit: (String) -> Unit,
) {
    var create by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.fillMaxSize()) {
        PageHeading("Gym profiles", onBack)
        LazyColumn(
            Modifier.weight(1f),
            contentPadding = PaddingValues(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(data.gyms, key = { it.id }) { gym ->
                OpenRows(Modifier.itemMotion(this).actionRow(onClick = { onEdit(gym.id) }), inset = Gutter) {
                    Row(
                        Modifier.padding(18.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        Icon(
                            gymIcons[gym.icon] ?: Icons.Rounded.Warehouse,
                            null,
                            Modifier.size(36.dp),
                        )
                        Column(Modifier.weight(1f)) {
                            Text(gym.name, style = MaterialTheme.typography.titleLarge)
                            Text(if (data.gyms.firstOrNull()?.id == gym.id) "Default · ${gym.equipmentIds.size} pieces" else "${gym.equipmentIds.size} pieces", color = OF.muted)
                        }
                        Icon(Icons.Rounded.ChevronRight, null)
                    }
                }
            }
        }
        PrimaryAction(
            "Add a gym",
            { create = true },
            Modifier.padding(18.dp),
            icon = Icons.Rounded.Add,
        )
    }
    if (create)
        NewGymDialog(vm.equipmentCatalog, { create = false }) { name, icon, ids ->
            runPersistenceAction {
                val id = vm.commands.saveGym(GymProfile(name = name, icon = icon, equipmentIds = ids))
                create = false
                onEdit(id)
            }
        }
}

@Composable
fun GymEditorScreen(
    gym: GymProfile,
    data: AppData,
    vm: WorkoutViewModel,
    onBack: () -> Unit,
    onEdit: (String) -> Unit,
) {
    var dialog by rememberSaveable(gym.id) { mutableStateOf<GymPanel>(GymPanel.None) }
    var query by rememberSavedText { "" }
    var selectedOnly by rememberSaveable { mutableStateOf(true) }
    val catalog = vm.equipmentCatalog
    val filtered =
        catalog.items.filter {
            (it.name.contains(query, true)) && (!selectedOnly || it.id in gym.equipmentIds)
        }
    Column(Modifier.fillMaxSize()) {
        PageHeading(
            gym.name,
            onBack,
            actions = {
                IconButton({ dialog = GymPanel.Delete }, enabled = data.gyms.size > 1) {
                    Icon(Icons.Rounded.DeleteOutline, "Delete gym profile")
                }
            },
        )
        LazyColumn(
            Modifier.weight(1f),
            contentPadding = PaddingValues(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                Row(
                    Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    QuietButton({ dialog = GymPanel.Icon }) {
                        Icon(gymIcons[gym.icon] ?: Icons.Rounded.Warehouse, null)
                        Text("Edit icon")
                    }
                    QuietButton({ dialog = GymPanel.Name }) { Text("Rename") }
                    QuietButton({
                        runPersistenceAction {
                            onEdit(vm.commands.saveGym(gym.copy(id = newId(), name = "${gym.name} copy")))
                        }
                    }) {
                        Text("Duplicate")
                    }
                }
                if (data.gyms.firstOrNull()?.id != gym.id)
                    TextButton({ runPersistenceAction { vm.commands.defaultGym(gym.id) } }) { Text("Make default gym") }
            }
            item {
                Text("Equipment", style = MaterialTheme.typography.headlineSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ChoiceChip(selectedOnly, { selectedOnly = true }, label = { Text("Selected") })
                    ChoiceChip(!selectedOnly, { selectedOnly = false }, label = { Text("All") })
                }
                InputField(
                    query,
                    { query = it },
                    Modifier.fillMaxWidth(),
                    placeholder = { Text("Search equipment") },
                    singleLine = true,
                    leadingIcon = { Icon(Icons.Rounded.Search, null) },
                )
            }
            if (filtered.isEmpty())
                item {
                    Text(
                        if (query.isNotBlank()) "No equipment matches your search."
                        else "No equipment selected. Choose All to add equipment.",
                        color = OF.muted,
                    )
                }
            filtered
                .groupBy { it.category }
                .forEach { (category, entries) ->
                    item {
                        val categoryItems = catalog.items.filter { it.category == category }
                        val allSelected = categoryItems.all { it.id in gym.equipmentIds }
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(category, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                            TextButton(
                                { runPersistenceAction { vm.commands.saveGym(gym.selectCategory(categoryItems, !allSelected)) } },
                                Modifier.semantics {
                                    contentDescription = "${if (allSelected) "Deselect" else "Select"} all $category equipment"
                                },
                            ) { Text(if (allSelected) "Deselect all" else "Select all") }
                        }
                    }
                    items(entries, key = { it.id }) { item ->
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(
                                item.id in gym.equipmentIds,
                                { checked ->
                                    runPersistenceAction {
                                        vm.commands.saveGym(
                                            gym.copy(
                                                equipmentIds =
                                                    if (checked) gym.equipmentIds + item.id
                                                    else gym.equipmentIds - item.id
                                            )
                                        )
                                    }
                                },
                                Modifier.semantics { contentDescription = item.name },
                            )
                            AsyncImage(
                                "file:///android_asset/reference/equipment/${item.id}.png",
                                null,
                                Modifier.size(50.dp),
                            )
                            Column(Modifier.weight(1f).padding(start = 10.dp)) {
                                Text(item.name, style = MaterialTheme.typography.titleMedium)
                                val values = gym.weights(item, data.preferences.pounds).filter { it.enabled }
                                Text(
                                    if (values.isEmpty()) "No enabled weight selections"
                                    else values.joinToString(", ") {
                                        "${it.value.toBigDecimal().stripTrailingZeros().toPlainString()} ${if (data.preferences.pounds) "lb" else "kg"}"
                                    },
                                    color = OF.muted,
                                    maxLines = 3,
                                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                )
                                TextButton(
                                    { dialog = GymPanel.Weight(item.id) },
                                    contentPadding = PaddingValues(0.dp),
                                ) {
                                    Text("Edit weights")
                                }
                            }
                        }
                        HorizontalDivider(color = OF.line)
                    }
                }
        }
    }
    when (dialog) {
        GymPanel.Name ->
            NameDialog("Rename gym profile", gym.name, { dialog = GymPanel.None }) {
                runPersistenceAction {
                    vm.commands.saveGym(gym.copy(name = it))
                    dialog = GymPanel.None
                }
            }
        GymPanel.Icon ->
            AlertDialog(
                onDismissRequest = { dialog = GymPanel.None },
                title = { Text("Gym icon") },
                text = { GymIconChoices(gym.icon) { runPersistenceAction { vm.commands.saveGym(gym.copy(icon = it)) } } },
                confirmButton = { TextButton({ dialog = GymPanel.None }) { Text("Done") } },
            )
        GymPanel.Delete ->
            AlertDialog(
                onDismissRequest = { dialog = GymPanel.None },
                title = { Text("Delete ${gym.name}?") },
                text = { Text("This removes the gym profile and its equipment selections.") },
                confirmButton = {
                    TextButton({
                        runPersistenceAction {
                            vm.commands.deleteGym(gym.id)
                            onBack()
                        }
                    }) {
                        Text("Delete")
                    }
                },
                dismissButton = { TextButton({ dialog = GymPanel.None }) { Text("Cancel") } },
            )
        else -> Unit
    }
    catalog.items.find { it.id == (dialog as? GymPanel.Weight)?.id }?.let { item ->
        WeightSelectionDialog(
            item.name, gym.weights(item, false), gym.weights(item, true),
            data.preferences.pounds, { dialog = GymPanel.None },
        ) { kg, lb ->
            runPersistenceAction {
                vm.commands.saveGym(
                    gym.copy(
                        weightSelectionsKg = gym.weightSelectionsKg + (item.id to kg),
                        weightSelectionsLb = gym.weightSelectionsLb + (item.id to lb),
                    )
                )
                dialog = GymPanel.None
            }
        }
    }
}

private sealed interface GymPanel : java.io.Serializable {
    data object None : GymPanel
    data object Name : GymPanel
    data object Delete : GymPanel
    data object Icon : GymPanel
    data class Weight(val id: String) : GymPanel
}
