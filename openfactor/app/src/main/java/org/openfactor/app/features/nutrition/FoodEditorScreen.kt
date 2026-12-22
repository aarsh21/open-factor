package org.openfactor.app

import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val labelSaver = listSaver<LabelDraft, String>(
    { listOf(it.name, it.perServing.toString(), it.servingName, it.servingGrams, it.barcode, it.byVolume.toString()) + it.values },
    { LabelDraft(it[0], it[1].toBoolean(), it[2], it[3], it.drop(6), it[4], it[5].toBoolean()) },
)

private enum class LabelBasis(val label: String) { GRAMS("100 g"), MILLILITRES("100 ml"), SERVING("Serving") }

/**
 * A food copied from its label, laid out like one: the page and the pack read in the same order.
 * Four numbers are needed; whatever the pack leaves out stays "not stated".
 */
@Composable
internal fun FoodLabelEditor(base: Food?, id: String, suggestedName: String, barcode: String, finder: FoodFinder, onBack: () -> Unit, onSave: (Food) -> Unit) {
    var draft by rememberSaveable(id, stateSaver = labelSaver) { mutableStateOf(base?.let(LabelDraft::from) ?: LabelDraft(suggestedName, barcode = barcode)) }
    var tried by rememberSaveable { mutableStateOf(false) }
    var details by rememberSaveable { mutableStateOf(base != null) }
    var scanning by rememberSaveable { mutableStateOf(false) }
    val name = remember { FocusRequester() }
    // Arriving from a scan, the name is the only thing the pack has not said yet.
    LaunchedEffect(Unit) { if (base == null && suggestedName.isEmpty() && draft.name.isEmpty()) name.requestFocus() }
    Column(Modifier.fillMaxSize().imePadding()) {
        PageHeading(if (base == null) "New food" else if (base.mine) "Edit food" else "My version", onBack)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            InputField(draft.name, { draft = draft.copy(name = it.take(MAX_FOOD_NAME)) }, Modifier.fillMaxWidth().focusRequester(name), label = { Text("Name") },
                singleLine = true, isError = tried && draft.name.isBlank(),
                supportingText = if (tried && draft.name.isBlank()) ({ Text("Name the food") }) else null,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Next))
            BarcodeField(draft, tried, id, finder, { draft = draft.copy(barcode = it) }) { scanning = true }
            Text("What the label says", Modifier.padding(top = 10.dp).semantics { heading() }, style = SectionStyle)
            val basis = if (draft.perServing) LabelBasis.SERVING else if (draft.byVolume) LabelBasis.MILLILITRES else LabelBasis.GRAMS
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Per", color = OF.muted, style = MaterialTheme.typography.bodyLarge)
                SegmentedChoice(LabelBasis.entries.map { it to it.label }, basis, {
                    draft = draft.copy(perServing = it == LabelBasis.SERVING, byVolume = if (it == LabelBasis.SERVING) draft.byVolume else it == LabelBasis.MILLILITRES)
                }, Modifier.weight(1f))
            }
            Column {
                val last = if (details) Nutrient.entries.last() else Nutrient.FAT
                Nutrient.entries.filter { it.required || details }.forEach { nutrient ->
                    LabelLine(nutrient.label, draft.values[nutrient.ordinal], nutrient.unit, { draft = draft.with(nutrient, it.take(8)) }, nutrient == last,
                        if (!tried || !draft.wrong(nutrient)) null else if (nutrient.required) "Enter ${nutrient.label.lowercase()}, 0 if there is none" else "Enter a number, or leave blank")
                }
            }
            draft.impossible?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
            draft.doubtful?.let { Text(it, color = OF.muted, style = MaterialTheme.typography.bodyMedium) }
            if (details) Text("Leave blank what the pack doesn’t say. Blank is not zero.", color = OF.muted, style = MaterialTheme.typography.bodyMedium)
            else TextButton({ details = true }, contentPadding = PaddingValues(0.dp)) { Text("Add fibre, sugar, sodium and more") }
            Text("One serving", Modifier.padding(top = 10.dp).semantics { heading() }, style = SectionStyle)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                InputField(draft.servingName, { draft = draft.copy(servingName = it.take(40)) }, Modifier.weight(1f), label = { Text("Called") },
                    placeholder = { Text("piece, bar, scoop") }, singleLine = true, keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next))
                Column(Modifier.weight(1f)) {
                    BodyNumberField(draft.servingGrams, { draft = draft.copy(servingGrams = it.take(7)) }, if (draft.byVolume) "Holds" else "Weighs", if (draft.byVolume) "ml" else "g",
                        tried && draft.gramsWrong, if (draft.perServing) "Needed for a per serving label" else "Enter a number, or leave blank")
                }
            }
            Spacer(Modifier.height(8.dp))
        }
        PrimaryAction("Save food", {
            tried = true
            if (draft.ready) onSave(draft.build(id, base))
        }, Modifier.padding(horizontal = 18.dp, vertical = 10.dp))
    }
    if (scanning) BarcodeScanner(null, null, { draft = draft.copy(barcode = it); scanning = false }, {}) { scanning = false }
}

@Composable
private fun BarcodeField(draft: LabelDraft, tried: Boolean, id: String, finder: FoodFinder, onChange: (String) -> Unit, onScan: () -> Unit) {
    val digits = Barcode.digits(draft.barcode)
    val taken = remember(digits, finder) { digits?.let(finder::withBarcode)?.takeIf { it.id != id } }
    val wrong = draft.barcodeWrong && (tried || digits?.length == 13)
    val note = when {
        wrong -> "One digit looks wrong. Check it against the pack, or leave it blank"
        taken != null -> "Also on ${taken.name}. Scanning will find yours first"
        else -> null
    }
    InputField(draft.barcode, { onChange(it.filter { char -> char.isDigit() || char == ' ' }.take(18)) }, Modifier.fillMaxWidth(), label = { Text("Barcode (optional)") },
        trailingIcon = { IconButton(onScan) { Icon(ScanIcon, "Scan the barcode", tint = OF.foodMark) } }, singleLine = true, isError = wrong,
        supportingText = note?.let { { Text(it) } }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Next))
}

/** One line of the printed table: the name where the pack has it, the number large on the right. */
@Composable
private fun LabelLine(label: String, value: String, unit: String, onChange: (String) -> Unit, last: Boolean, problem: String?) {
    val interactions = remember { MutableInteractionSource() }
    val focused by interactions.collectIsFocusedAsState()
    val ink = MaterialTheme.colorScheme.onSurface
    val fill = when { problem != null -> MaterialTheme.colorScheme.error.copy(alpha = .14f); focused -> ink.copy(alpha = .14f); else -> ink.copy(alpha = .07f) }
    val number = MaterialTheme.typography.titleLarge.copy(color = ink, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.End, fontFeatureSettings = "tnum")
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp).clearAndSetSemantics { }) {
            Text(label, style = MaterialTheme.typography.bodyLarge)
            if (problem != null) Text(problem, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }
        BasicTextField(value, onChange, Modifier.width(148.dp).semantics { contentDescription = "$label, $unit"; if (problem != null) error(problem) },
            textStyle = number, singleLine = true, interactionSource = interactions, cursorBrush = SolidColor(ink),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = if (last) ImeAction.Done else ImeAction.Next)) { field ->
            Row(Modifier.clip(OF.field).background(fill).heightIn(min = 48.dp).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) { field() }
                Text(unit, Modifier.width(38.dp).padding(start = 6.dp), color = OF.muted, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}
