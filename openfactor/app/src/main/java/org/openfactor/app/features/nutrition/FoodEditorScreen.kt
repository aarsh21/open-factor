package org.openfactor.app

import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp

private val labelSaver = listSaver<LabelDraft, String>(
    { listOf(it.name, it.perServing.toString(), it.servingName, it.servingGrams, it.barcode, it.byVolume.toString(), it.brand) + it.values },
    { LabelDraft(it[0], it[1].toBoolean(), it[2], it[3], it.drop(7), it[4], it[5].toBoolean(), it[6]) },
)

private enum class LabelBasis(val label: String) { GRAMS("100 g"), MILLILITRES("100 ml"), SERVING("Serving") }

/**
 * A food copied from its label, laid out like one: the page and the pack read in the same order.
 * Only calories are required; whatever the pack leaves out stays "not stated". With a [scan] the photo of the table stays above
 * it and the blanks fill in while it is read. Nothing typed is replaced, and nothing is a food until it is saved.
 */
@Composable
internal fun FoodLabelEditor(base: Food?, id: String, suggestedName: String, barcode: String, finder: FoodFinder, scan: LabelScan? = null, pack: PackActions? = null, onBack: () -> Unit, onSave: (Food) -> Unit) {
    var typed by rememberSaveable(id, stateSaver = labelSaver) { mutableStateOf(base?.let(LabelDraft::from) ?: LabelDraft(suggestedName.take(MAX_FOOD_NAME), barcode = barcode)) }
    var edited by rememberSaveable(id) { mutableStateOf(listOf<String>()) }
    fun edit(key: String, value: LabelDraft) {
        typed = value
        if (key !in edited) edited = edited + key
    }
    val draft = scan?.reading?.into(typed, edited.toSet()) ?: typed
    var tried by rememberSaveable { mutableStateOf(false) }
    var details by rememberSaveable { mutableStateOf(base != null) }
    var scanning by rememberSaveable { mutableStateOf(false) }
    val name = remember { FocusRequester() }
    // Arriving from a scan, the name is the only thing the pack has not said yet.
    LaunchedEffect(Unit) { if (base == null && scan == null && suggestedName.isEmpty() && draft.name.isEmpty()) name.requestFocus() }
    var branded by rememberSaveable { mutableStateOf(draft.brand.isNotEmpty()) }
    LaunchedEffect(scan?.reading) {
        if (draft.brand.isNotEmpty()) branded = true
        if (scan?.reading?.rows?.keys?.any { !it.primary } == true) details = true
    }
    val reading = scan?.phase == MealPhase.READING
    val stuck = scan != null && (scan.phase == MealPhase.FAILED || scan.noTable)
    BoxWithConstraints(Modifier.fillMaxSize().imePadding()) {
    val tall = maxHeight
    Column(Modifier.fillMaxSize()) {
        if (scan == null) PageHeading(if (base == null) "New food" else if (base.mine) "Edit food" else "My version", onBack)
        else {
            PackPhoto(scan.picture, tall * if (reading || stuck) .42f else .32f, onBack, pack?.photograph?.takeIf { !reading && !stuck })
            if (reading) MealRibbon(emptyList(), true)
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (scan != null) PackAnswer(scan, Modifier.padding(top = 16.dp))
            else if (base == null && pack != null) QuietAction("Photograph the pack", Icons.Rounded.PhotoCamera, pack.photograph, Modifier.fillMaxWidth())
            if (!stuck) {
            InputField(draft.name, { edit("name", typed.copy(name = it.take(MAX_FOOD_NAME))) }, Modifier.fillMaxWidth().focusRequester(name), label = { Text("Name") },
                singleLine = true, isError = tried && draft.name.isBlank(),
                supportingText = if (tried && draft.name.isBlank()) ({ Text("Name the food") }) else null,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Next))
            if (branded) InputField(draft.brand, { edit("brand", typed.copy(brand = it.take(MAX_FOOD_NAME))) }, Modifier.fillMaxWidth(), label = { Text("Brand (optional)") }, singleLine = true,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Next))
            BarcodeField(draft, tried, id, finder, { typed = typed.copy(barcode = it) }) { scanning = true }
            Text("What the label says", Modifier.padding(top = 10.dp).semantics { heading() }, style = SectionStyle)
            val basis = if (draft.perServing) LabelBasis.SERVING else if (draft.byVolume) LabelBasis.MILLILITRES else LabelBasis.GRAMS
            val large = LocalDensity.current.fontScale > 1.4f
            if (large) Text("Per", color = OF.muted, style = MaterialTheme.typography.bodyLarge)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (!large) Text("Per", color = OF.muted, style = MaterialTheme.typography.bodyLarge)
                SegmentedChoice(LabelBasis.entries.map { it to it.label }, basis, {
                    edit("basis", typed.copy(perServing = it == LabelBasis.SERVING, byVolume = if (it == LabelBasis.SERVING) draft.byVolume else it == LabelBasis.MILLILITRES))
                }, Modifier.weight(1f))
            }
            Column {
                val last = if (details) Nutrient.entries.last() else Nutrient.FAT
                Nutrient.entries.filter { it.primary || details }.forEach { nutrient ->
                    NumberLine(nutrient.label, draft.values[nutrient.ordinal], nutrient.unit, { edit(nutrient.name, typed.copy(perServing = draft.perServing, byVolume = draft.byVolume,
                        servingGrams = if (draft.perServing) draft.servingGrams else typed.servingGrams).with(nutrient, it.take(8))) }, nutrient == last,
                        if (!tried || !draft.wrong(nutrient)) null else if (nutrient.required) "Enter ${nutrient.label.lowercase()}, 0 if there is none" else "Enter a number, or leave blank")
                }
            }
            draft.impossible?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
            draft.doubtful?.let { Text(it, color = OF.muted, style = MaterialTheme.typography.bodyMedium) }
            if (details) Text("Leave blank what the pack doesn’t say. Blank is not zero.", color = OF.muted, style = MaterialTheme.typography.bodyMedium)
            else TextButton({ details = true }, contentPadding = PaddingValues(0.dp)) { Text("Add fibre, sugar, sodium and more") }
            Text("One serving", Modifier.padding(top = 10.dp).semantics { heading() }, style = SectionStyle)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                InputField(draft.servingName, { edit("measure", typed.copy(servingName = it.take(40))) }, Modifier.weight(1f), label = { Text("Called") },
                    placeholder = { Text("piece, bar, scoop") }, singleLine = true, keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next))
                Column(Modifier.weight(1f)) {
                    BodyNumberField(draft.servingGrams, { edit("grams", typed.copy(servingGrams = it.take(7))) }, if (draft.byVolume) "Holds" else "Weighs", if (draft.byVolume) "ml" else "g",
                        tried && draft.gramsWrong, if (draft.perServing) "Needed for a per serving label" else "Enter a number, or leave blank")
                }
            }
            }
            Spacer(Modifier.height(8.dp))
        }
        Column(Modifier.padding(horizontal = 18.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (scan != null && pack != null && (reading || stuck)) PackFoot(scan, pack)
            else PrimaryAction("Save food", {
                tried = true
                val copied = scan?.takeIf { it.reading.rows.isNotEmpty() }
                if (draft.ready) onSave(draft.build(id, base).let { food -> if (copied == null) food else food.copy(source = "Copied from a photo of the pack by ${copied.by}") })
            })
        }
    }
    }
    if (scanning) BarcodeScanner(null, null, { typed = typed.copy(barcode = it); scanning = false }, {}) { scanning = false }
}

@Composable
private fun BarcodeField(draft: LabelDraft, tried: Boolean, id: String, finder: FoodFinder, onChange: (String) -> Unit, onScan: () -> Unit) {
    val digits = Barcode.digits(draft.barcode)
    val taken = remember(digits, finder) { digits?.let(finder::withBarcode)?.takeIf { it.id != id } }
    val wrong = draft.barcodeWrong && (tried || digits?.length == 13)
    val note = when {
        wrong -> "One digit looks wrong. Check it against the pack, or leave it blank"
        digits != null && Barcode.isShopOwn(digits) -> "Shop label. Find this food by name or type the number in search."
        taken != null -> "Also on ${taken.name}. Scanning will find yours first"
        else -> null
    }
    InputField(draft.barcode, { onChange(it.filter { char -> char.isDigit() || char == ' ' }.take(18)) }, Modifier.fillMaxWidth(), label = { Text("Barcode (optional)") },
        trailingIcon = { IconButton(onScan) { Icon(ScanIcon, "Scan the barcode", tint = OF.foodMark) } }, singleLine = true, isError = wrong,
        supportingText = note?.let { { Text(it) } }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Next))
}
