package org.openfactor.app

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp

private val labelSaver = listSaver<LabelDraft, String>(
    { listOf(it.name, it.perServing.toString(), it.servingName, it.servingGrams) + it.values },
    { LabelDraft(it[0], it[1].toBoolean(), it[2], it[3], it.drop(4)) },
)

/** A food from its label. Four numbers are needed; whatever the pack leaves out stays "not stated". */
@Composable
internal fun FoodLabelEditor(base: Food?, id: String, suggestedName: String, onBack: () -> Unit, onSave: (Food) -> Unit) {
    var draft by rememberSaveable(id, stateSaver = labelSaver) { mutableStateOf(base?.let(LabelDraft::from) ?: LabelDraft(suggestedName)) }
    var tried by rememberSaveable { mutableStateOf(false) }
    var details by rememberSaveable { mutableStateOf(base != null) }
    Column(Modifier.fillMaxSize().imePadding()) {
        PageHeading(if (base == null) "New food" else if (base.mine) "Edit food" else "My version", onBack)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            OutlinedTextField(draft.name, { draft = draft.copy(name = it.take(MAX_FOOD_NAME)) }, Modifier.fillMaxWidth(), label = { Text("Name") },
                singleLine = true, isError = tried && draft.name.isBlank(),
                supportingText = if (tried && draft.name.isBlank()) ({ Text("Name the food") }) else null,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Next))
            SegmentedChoice(listOf(false to "Per 100 g", true to "Per serving"), draft.perServing, { draft = draft.copy(perServing = it) }, Modifier.fillMaxWidth())
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(draft.servingName, { draft = draft.copy(servingName = it.take(40)) }, Modifier.weight(1f), label = { Text("Serving") },
                    placeholder = { Text("piece") }, singleLine = true, keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next))
                Column(Modifier.weight(1f)) {
                    BodyNumberField(draft.servingGrams, { draft = draft.copy(servingGrams = it.take(7)) }, "Weighs", "g", tried && draft.gramsWrong,
                        if (draft.perServing) "Needed for a per serving label" else "Enter grams, or leave blank")
                }
            }
            val field: @Composable (Nutrient) -> Unit = { nutrient ->
                BodyNumberField(draft.values[nutrient.ordinal], { draft = draft.with(nutrient, it.take(8)) }, nutrient.label, nutrient.unit,
                    tried && draft.wrong(nutrient), if (nutrient.required) "Enter ${nutrient.label.lowercase()}, 0 if there is none" else "Enter a number, or leave blank")
            }
            Nutrient.entries.filter { it.required }.forEach { field(it) }
            draft.impossible?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
            draft.doubtful?.let { Text(it, color = OF.muted, style = MaterialTheme.typography.bodyMedium) }
            if (details) {
                Text("Leave blank what the pack doesn’t say. Blank is not zero.", color = OF.muted, style = MaterialTheme.typography.bodyMedium)
                Nutrient.entries.filterNot { it.required }.forEach { field(it) }
            } else TextButton({ details = true }) { Text("Add fibre, sugar, sodium and more") }
            Spacer(Modifier.height(8.dp))
        }
        PrimaryAction("Save food", {
            tried = true
            if (draft.ready) onSave(draft.build(id, base))
        }, Modifier.padding(horizontal = 18.dp, vertical = 10.dp))
    }
}
