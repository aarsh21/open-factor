package org.openfactor.app

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.autoSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import java.time.LocalDate

private enum class CustomChoice { METRIC1, METRIC2, TYPE, LATERALITY, JOINT1, JOINT2 }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CustomExercise(data: AppData, catalog: EquipmentCatalog, onBack: () -> Unit, initialDraft: CustomExerciseDraft? = null, onSave: (CustomExerciseDraft) -> Unit) {
    var draft by rememberSaveable(stateSaver = autoSaver()) { mutableStateOf(initialDraft ?: CustomExerciseDraft()) }
    var step by rememberSaveable { mutableStateOf(CustomStep.BASICS) }
    var panel by rememberSaveable { mutableStateOf<CustomPanel>(CustomPanel.None) }
    fun back() { if (step != CustomStep.BASICS) step = CustomStep.entries[step.ordinal - 1] else onBack() }
    BackHandler { back() }
    val equipmentNames = remember(catalog) { catalog.items.associate { it.id to it.name } }
    fun groupName(group: Set<String>, empty: String = "Bodyweight Only") =
        group.map { equipmentNames[it] ?: it }.sorted().joinToString(" + ").ifEmpty { empty }
    Column(Modifier.fillMaxSize().imePadding()) {
        PageHeading("New exercise", ::back)
        StepBar(step.ordinal, CustomStep.entries.size, Modifier.padding(horizontal = Gutter))
        key(step) {
            Column(
                Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                Text(
                    step.title,
                    style = MaterialTheme.typography.displaySmall,
                )
                when (step) {
                    CustomStep.BASICS -> {
                        if (initialDraft != null) Text(
                            "Review the copied properties before creating a separate exercise. Choose any missing type or equipment. Demonstration media, history and exercise overrides are not copied.",
                            color = OF.muted,
                        )
                        InputField(draft.name, { draft = draft.copy(name = it) }, Modifier.fillMaxWidth(),
                            label = { Text("Exercise name") }, supportingText = { Text("Required") }, singleLine = true)
                        Text("Trackable metric · required", style = MaterialTheme.typography.titleMedium)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ChoiceField("Trackable metric 1", draft.metric1?.customLabel ?: "None", Modifier.weight(1f), showLabel = false) { panel = CustomPanel.Choice(CustomChoice.METRIC1) }
                            ChoiceField("Trackable metric 2", draft.metric2?.customLabel ?: "None", Modifier.weight(1f), showLabel = false) { panel = CustomPanel.Choice(CustomChoice.METRIC2) }
                        }
                        if (draft.metrics.isNotEmpty() && !draft.copy(name = "check", type = CustomExerciseType.COMPOUND_UPPER).validBasics)
                            Text("Choose different metric types for the two fields.", color = MaterialTheme.colorScheme.error)
                        ChoiceField("Type", draft.type?.label ?: "Select type") { panel = CustomPanel.Choice(CustomChoice.TYPE) }
                        ChoiceField("Laterality", draft.laterality) { panel = CustomPanel.Choice(CustomChoice.LATERALITY) }
                    }
                    CustomStep.MUSCLES -> {
                        Text("Tap a muscle to cycle through Primary, Secondary, and unselected.", color = OF.muted)
                        val upper = listOf("Chest", "Upper Back", "Lats", "Biceps", "Triceps", "Front Delts", "Side Delts", "Lower Back", "Abs", "Rear Delts", "Upper Traps", "Forearms", "Obliques", "Neck", "Serratus")
                        val lower = listOf("Quads", "Glutes", "Hamstrings", "Calves", "Adductors", "Abductors", "Hip flexors", "Tibs")
                        listOf("Upper" to upper, "Lower" to lower).forEach { (label, muscles) ->
                            Text(label, style = MaterialTheme.typography.titleLarge)
                            muscles.chunked(3).forEach { row ->
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    row.forEach { muscle ->
                                        val role = when (muscle) { in draft.primary -> "Primary"; in draft.secondary -> "Secondary"; else -> "Unselected" }
                                        Column(
                                            Modifier.weight(1f).clickable { draft = draft.cycleMuscle(muscle) }
                                                .semantics { contentDescription = "Select $muscle"; stateDescription = role },
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                        ) {
                                            Box {
                                                MuscleImage(muscle, Modifier.fillMaxWidth().aspectRatio(1f))
                                                if (role != "Unselected") Icon(Icons.Rounded.CheckCircle, role, Modifier.align(Alignment.TopEnd), tint = if (role == "Primary") OF.accent else MaterialTheme.colorScheme.primary)
                                            }
                                            Text(muscle, style = MaterialTheme.typography.bodyMedium)
                                            if (role != "Unselected") Text(role, color = OF.muted, style = MaterialTheme.typography.labelMedium)
                                        }
                                    }
                                    repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                                }
                            }
                        }
                    }
                    CustomStep.EQUIPMENT -> {
                        if (draft.resistance.isEmpty()) Text("Select resistance equipment or Bodyweight Only to continue.", color = MaterialTheme.colorScheme.error)
                        draft.resistance.forEachIndexed { index, group ->
                            EquipmentRequirementRow(if (index == 0) "Resistance" else "Alternate Resistance ${index + 1}", groupName(group),
                                { panel = CustomPanel.Equipment(index, support = false) },
                                if (index == 0) null else ({ draft = draft.copy(resistance = draft.resistance.filterIndexed { i, _ -> i != index }) }))
                        }
                        HorizontalDivider(color = OF.line)
                        Text("Support", style = MaterialTheme.typography.titleLarge)
                        Text("Equipment that assists, stabilizes, or makes the movement possible, without adding resistance", color = OF.muted)
                        draft.support.forEachIndexed { index, group ->
                            EquipmentRequirementRow("Support ${index + 1}", groupName(group),
                                { panel = CustomPanel.Equipment(index, support = true) },
                                { draft = draft.copy(support = draft.support.filterIndexed { i, _ -> i != index }) })
                        }
                        QuietButton({ panel = CustomPanel.Equipment(draft.support.size, support = true) }) { Text(if (draft.support.isEmpty()) "Add support" else "Add alternate support") }
                        if (draft.support.isEmpty()) Text("Optional", color = OF.muted)
                    }
                    CustomStep.DETAILS -> {
                        RatingField("Range of motion", draft.rom) { draft = draft.copy(rom = it) }
                        RatingField("Stability", draft.stability) { draft = draft.copy(stability = it) }
                        InputField(
                            draft.bodyPercent, { draft = draft.copy(bodyPercent = it) }, Modifier.fillMaxWidth(),
                            label = { Text("Body weight contribution") }, suffix = { Text("%") }, singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            isError = draft.bodyPercent.isNotBlank() && draft.contribution == null,
                            supportingText = { Text(if (draft.bodyPercent.isNotBlank() && draft.contribution == null) "Enter a percentage from 0 to 100" else "Required · 0% for no body weight contribution") },
                        )
                        val weight = data.scaleWeights.filter { it.date <= LocalDate.now() }.maxByOrNull { it.date }
                        if (weight != null && draft.contribution != null)
                            Text("${(weight.weightKg * requireNotNull(draft.contribution) / 100).displayWeight(data.preferences.pounds)} ${if (data.preferences.pounds) "lb" else "kg"} at your current weight", color = OF.muted)
                        ChoiceField("Primary joint action", draft.primaryJoint.ifBlank { "None" }) { panel = CustomPanel.Choice(CustomChoice.JOINT1) }
                        ChoiceField("Secondary joint action", draft.secondaryJoint.ifBlank { "None" }) { panel = CustomPanel.Choice(CustomChoice.JOINT2) }
                        InputField(
                            draft.alternateNames, { draft = draft.copy(alternateNames = it) }, Modifier.fillMaxWidth(),
                            minLines = 2, maxLines = 4,
                            label = { Text("Alternate names") }, supportingText = { Text("Separate names with commas") },
                        )
                        InputField(draft.instructions, { draft = draft.copy(instructions = it) }, Modifier.fillMaxWidth(), label = { Text("Instructions and technique notes") }, minLines = 2, maxLines = 6)
                    }
                    CustomStep.REVIEW -> {
                        Surface(color = OF.palette.warning, contentColor = OF.palette.onWarning, shape = OF.shape) {
                            Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                Icon(Icons.Rounded.Warning, null)
                                Column {
                                    Text("Most fields are final", style = MaterialTheme.typography.titleMedium)
                                    Text("You won’t be able to edit them after the exercise is created.")
                                }
                            }
                        }
                        ReviewField("Exercise name", draft.name)
                        ReviewField("Trackable metric · final", draft.metrics.joinToString(", ") { it.customLabel })
                        ReviewField("Type", draft.type?.label ?: "Select type")
                        ReviewField("Laterality · Final", draft.laterality)
                        ReviewField("Target muscles", (draft.primary.map { "$it (Primary)" } + draft.secondary.map { "$it (Secondary)" }).joinToString(", ").ifEmpty { "None" })
                        ReviewField("Resistance", draft.resistance.joinToString(" or ") { groupName(it) })
                        ReviewField("Support", draft.support.joinToString(" or ") { groupName(it) }.ifEmpty { "None" })
                        ReviewField("Range of motion", "${draft.rom}/5")
                        ReviewField("Stability", "${draft.stability}/5")
                        ReviewField("Body weight contribution", "${draft.bodyPercent}%")
                        ReviewField("Primary joint action", draft.primaryJoint.ifBlank { "None" })
                        ReviewField("Secondary joint action", draft.secondaryJoint.ifBlank { "None" })
                        ReviewField("Alternate names", draft.alternateNames.ifBlank { "None" })
                        if (draft.instructions.isNotBlank()) ReviewField("Instructions", draft.instructions)
                    }
                }
            }
        }
        Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (step == CustomStep.MUSCLES) Text("${draft.primary.size} primary, ${draft.secondary.size} secondary")
            if (step == CustomStep.EQUIPMENT) QuietButton(
                { panel = CustomPanel.Equipment(draft.resistance.size, support = false) }, Modifier.fillMaxWidth().heightIn(min = 52.dp),
            ) { Text(if (draft.resistance.isEmpty()) "Add resistance" else "Add alternate resistance") }
            PrimaryAction(
                if (step == CustomStep.REVIEW) "Create" else if (step == CustomStep.MUSCLES && draft.primary.isEmpty() && draft.secondary.isEmpty()) "Skip" else "Next",
                { if (step == CustomStep.REVIEW) runPersistenceAction { onSave(draft) } else step = CustomStep.entries[step.ordinal + 1] },
                enabled = when (step) {
                    CustomStep.BASICS -> draft.validBasics
                    CustomStep.MUSCLES -> true
                    CustomStep.EQUIPMENT -> draft.resistance.isNotEmpty()
                    CustomStep.DETAILS -> draft.validDetails
                    CustomStep.REVIEW -> draft.validBasics && draft.validDetails
                },
            )
        }
    }
    (panel as? CustomPanel.Choice)?.choice?.let { selected ->
        val title = when (selected) {
            CustomChoice.METRIC1 -> "Trackable metric 1"; CustomChoice.METRIC2 -> "Trackable metric 2"
            CustomChoice.TYPE -> "Type"; CustomChoice.LATERALITY -> "Laterality"
            CustomChoice.JOINT1 -> "Primary joint action"; CustomChoice.JOINT2 -> "Secondary joint action"
        }
        val options = when (selected) {
            CustomChoice.METRIC1, CustomChoice.METRIC2 -> listOf("None") + customMetricOrder.map { it.customLabel }
            CustomChoice.TYPE -> CustomExerciseType.entries.map { it.label }
            CustomChoice.LATERALITY -> listOf("Bilateral", "Unilateral", "Asymmetrical")
            CustomChoice.JOINT1, CustomChoice.JOINT2 -> listOf("None") + catalog.jointActions
        }
        val current = when (selected) {
            CustomChoice.METRIC1 -> draft.metric1?.customLabel ?: "None"
            CustomChoice.METRIC2 -> draft.metric2?.customLabel ?: "None"
            CustomChoice.TYPE -> draft.type?.label ?: ""
            CustomChoice.LATERALITY -> draft.laterality
            CustomChoice.JOINT1 -> draft.primaryJoint.ifBlank { "None" }
            CustomChoice.JOINT2 -> draft.secondaryJoint.ifBlank { "None" }
        }
        val descriptions = if (selected in listOf(CustomChoice.METRIC1, CustomChoice.METRIC2))
            customMetricOrder.associate { it.customLabel to it.customDescription } else emptyMap()
        ChoiceSheet(title, options, current, descriptions, { panel = CustomPanel.None }) { value ->
            draft = when (selected) {
                CustomChoice.METRIC1 -> draft.copy(metric1 = customMetricOrder.find { it.customLabel == value })
                CustomChoice.METRIC2 -> draft.copy(metric2 = customMetricOrder.find { it.customLabel == value })
                CustomChoice.TYPE -> draft.copy(type = CustomExerciseType.entries.first { it.label == value })
                CustomChoice.LATERALITY -> draft.copy(laterality = value)
                CustomChoice.JOINT1 -> draft.copy(primaryJoint = value.takeUnless { it == "None" }.orEmpty())
                CustomChoice.JOINT2 -> draft.copy(secondaryJoint = value.takeUnless { it == "None" }.orEmpty())
            }
            panel = CustomPanel.None
        }
    }
    (panel as? CustomPanel.Equipment)?.let { (equipmentIndex, supportEdit) ->
        val groups = if (supportEdit) draft.support else draft.resistance
        EquipmentChoiceSheet(
            if (supportEdit) "Support equipment" else "Resistance equipment", catalog.items,
            groups.getOrNull(equipmentIndex).orEmpty(), !supportEdit, { panel = CustomPanel.None },
        ) { selected ->
            val updated = groups.toMutableList().apply {
                if (equipmentIndex == size) add(selected) else this[equipmentIndex] = selected
            }
            draft = if (supportEdit) draft.copy(support = updated) else draft.copy(resistance = updated)
            panel = CustomPanel.None
        }
    }
}

private val customMetricOrder = listOf(SetMetric.REPS, SetMetric.REPS_PER_SIDE, SetMetric.WEIGHT, SetMetric.WEIGHT_PER_SIDE, SetMetric.WEIGHT_PER_SIDE_PERSISTENT, SetMetric.ASSISTANCE, SetMetric.DURATION, SetMetric.DURATION_PER_SIDE, SetMetric.DISTANCE_SHORT, SetMetric.DISTANCE_LONG, SetMetric.DISTANCE_PER_SIDE)
private val SetMetric.customLabel get() = when (this) {
    SetMetric.WEIGHT_PER_SIDE_PERSISTENT -> "Weight per side (Persistent)"
    SetMetric.ASSISTANCE -> "Weight (Assistance)"
    else -> catalogName
}
private val SetMetric.customDescription get() = when (this) {
    SetMetric.REPS -> "Track the number of repetitions performed"
    SetMetric.REPS_PER_SIDE -> "Track the number of repetitions performed per side"
    SetMetric.WEIGHT -> "Track the load used for each set"
    SetMetric.WEIGHT_PER_SIDE -> "Track the load used for each set per side"
    SetMetric.WEIGHT_PER_SIDE_PERSISTENT -> "Track singular weight used on both sides"
    SetMetric.ASSISTANCE -> "Track assisted or supported weight"
    SetMetric.DURATION -> "Track time for each set"
    SetMetric.DURATION_PER_SIDE -> "Track time for each set per side"
    SetMetric.DISTANCE_SHORT -> "Track short distances, like sprints or carries"
    SetMetric.DISTANCE_LONG -> "Track longer distances"
    SetMetric.DISTANCE_PER_SIDE -> "Track short distances per side"
}

@Composable
private fun ChoiceField(label: String, value: String, modifier: Modifier = Modifier.fillMaxWidth(), showLabel: Boolean = true, onClick: () -> Unit) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (showLabel) Text(label, style = MaterialTheme.typography.titleMedium)
        Surface(onClick, color = OF.elevated, shape = RoundedCornerShape(8.dp), modifier = Modifier.fillMaxWidth().semantics { contentDescription = label }) {
            Row(Modifier.padding(16.dp).heightIn(min = 24.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(value, Modifier.weight(1f)); Icon(Icons.Rounded.ExpandMore, null)
            }
        }
    }
}

@Composable
private fun RatingField(label: String, value: Int, change: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(label, style = MaterialTheme.typography.titleMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                repeat(5) { Box(Modifier.size(18.dp, 6.dp).background(if (it < value) OF.accent else OF.line)) }
            }
        }
        IconButton({ change(value - 1) }, enabled = value > 0) { Icon(Icons.Rounded.Remove, "Decrease $label") }
        Text(value.toString(), Modifier.padding(horizontal = 8.dp))
        IconButton({ change(value + 1) }, enabled = value < 5) { Icon(Icons.Rounded.Add, "Increase $label") }
    }
}

@Composable
private fun ReviewField(label: String, value: String) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(label, style = MaterialTheme.typography.titleMedium)
        Surface(shape = RoundedCornerShape(8.dp), color = OF.card, border = BorderStroke(1.dp, OF.line)) {
            Text(value, Modifier.fillMaxWidth().padding(16.dp))
        }
    }
}

@Composable
private fun EquipmentRequirementRow(label: String, names: String, edit: () -> Unit, remove: (() -> Unit)?) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) { Text(label, style = MaterialTheme.typography.titleMedium); Text(names, color = OF.muted) }
        TextButton(edit, Modifier.semantics { contentDescription = "Edit $label" }) { Text("Edit") }
        if (remove != null) IconButton(remove) { Icon(Icons.Rounded.Close, "Remove $label") }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ChoiceSheet(title: String, options: List<String>, selected: String, descriptions: Map<String, String>, dismiss: () -> Unit, select: (String) -> Unit) {
    var query by rememberSavedText { "" }
    ModalBottomSheet(onDismissRequest = dismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().heightIn(max = 600.dp)) {
            PageHeading(title, dismiss)
            if (options.size > 20) InputField(query, { query = it }, Modifier.fillMaxWidth().padding(horizontal = 18.dp), placeholder = { Text("Search $title") }, singleLine = true)
            LazyColumn(Modifier.weight(1f, fill = false), contentPadding = PaddingValues(bottom = 24.dp)) {
                items(options.filter { it.contains(query, true) }) { option ->
                    ListItem(
                        headlineContent = { Text(option) },
                        supportingContent = descriptions[option]?.let { description -> ({ Text(description) }) },
                        trailingContent = { RadioButton(option == selected, null) },
                        modifier = Modifier.clickable { select(option) },
                    )
                    HorizontalDivider(color = OF.line)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EquipmentChoiceSheet(title: String, equipment: List<EquipmentItem>, initial: Set<String>, bodyweight: Boolean, dismiss: () -> Unit, save: (Set<String>) -> Unit) {
    var selected by rememberSaveable { mutableStateOf(initial.toList()) }
    var query by rememberSavedText { "" }
    ModalBottomSheet(onDismissRequest = dismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().heightIn(max = 650.dp).imePadding()) {
            PageHeading(title, dismiss)
            Text("Select all equipment needed for this option.", Modifier.padding(horizontal = 18.dp), color = OF.muted)
            InputField(query, { query = it }, Modifier.fillMaxWidth().padding(18.dp), placeholder = { Text("Search equipment") }, singleLine = true)
            LazyColumn(Modifier.weight(1f)) {
                if (bodyweight && query.isBlank()) item {
                    ListItem(headlineContent = { Text("Bodyweight Only") }, trailingContent = { RadioButton(selected.isEmpty(), { selected = emptyList() }) }, modifier = Modifier.clickable { selected = emptyList() })
                }
                items(equipment.filter { it.name.contains(query, true) && !it.name.equals("Bodyweight only", true) }, key = { it.id }) { item ->
                    fun toggle() { selected = if (item.id in selected) selected - item.id else selected + item.id }
                    ListItem(headlineContent = { Text(item.name) }, supportingContent = { Text(item.category) }, trailingContent = { Checkbox(item.id in selected, { toggle() }) }, modifier = Modifier.clickable { toggle() })
                }
            }
            Row(Modifier.padding(18.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                TextButton(dismiss) { Text("Cancel") }
                PrimaryAction("Done", { save(selected.toSet()) }, modifier = Modifier.weight(1f), enabled = bodyweight || selected.isNotEmpty())
            }
        }
    }
}

private enum class CustomStep(val title: String) {
    BASICS("Name and type"), MUSCLES("Muscles"), EQUIPMENT("Equipment"), DETAILS("Details"), REVIEW("One last look"),
}
private sealed interface CustomPanel : java.io.Serializable {
    data object None : CustomPanel
    data class Choice(val choice: CustomChoice) : CustomPanel
    data class Equipment(val index: Int, val support: Boolean) : CustomPanel
}
