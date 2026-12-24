package org.openfactor.app

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Backspace
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Null [meal] means the amount is for a recipe, not for the log. */
internal class FoodAmountAction(val label: String, val meal: Meal?, val onMeal: (Meal) -> Unit, val onDelete: (() -> Unit)?, val onConfirm: (FoodAmount) -> Unit)

/** One food, one amount: home measures first, grams beside them, and the numbers follow every press. */
@Composable
internal fun FoodAmountSheet(initial: FoodAmount, action: FoodAmountAction, own: FoodOwnActions?, instead: (@Composable () -> Unit)? = null, onClose: () -> Unit) {
    val food = initial.food
    val saver = remember(food) {
        listSaver<FoodAmount, String>(
            { listOf(it.measure.label, it.measure.grams.toString(), it.count.toString(), it.fatChange.toString()) },
            { FoodAmount(food, FoodMeasure(it[0], it[1].toDouble()), it[2].toDouble(), it[3].toDouble()) },
        )
    }
    var amount by rememberSaveable(food.id, stateSaver = saver) { mutableStateOf(initial) }
    var input by rememberSaveable(food.id) { mutableStateOf<AmountInput>(AmountInput.Ready) }
    val pending = (input as? AmountInput.Typing)?.text
    var about by rememberSaveable(food.id) { mutableStateOf(false) }
    val tick = LocalFeel.current.let { feel -> { feel.play(Touch.KEY) } }
    fun change(next: FoodAmount) {
        input = if (next.valid) AmountInput.Ready else AmountInput.Invalid
        if (next.valid) amount = next
    }
    fun type(key: Char) {
        val before = (input as? AmountInput.Typing)?.text.orEmpty().ifEmpty { if (key == '<') amount.count.foodNumber(2) else "" }
        val text = typeAmount(before, key)
        input = AmountInput.Typing(text)
        // An unfinished number keeps the last good amount for the totals but cannot be logged.
        text.toDoubleOrNull()?.let { value -> amount.to(value).takeIf { it.valid }?.let { amount = it } }
    }
    val ready = input != AmountInput.Invalid && (pending.isNullOrEmpty() || pending.toDoubleOrNull()?.let { amount.to(it).valid } == true)
    FoodSheet(onClose) {
        if (about) {
            FoodAbout(food, amount, own) { about = false }
            return@FoodSheet
        }
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).testTag("Food amount")) {
            AmountHeading(food, action.onDelete) { about = true }
            instead?.invoke()
            Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                KeypadButton("Less", 60.dp, repeatOwner = RepeatOwner.Portion(food.id), repeat = { tick(); change(amount.less()) }) { Icon(Icons.Rounded.Remove, null) }
                AmountNumber(pending?.ifEmpty { null } ?: amount.count.portionNumber(), amount, pending != null, Modifier.weight(1.7f)) {
                    tick(); input = if (pending == null) AmountInput.Typing("") else AmountInput.Ready
                }
                KeypadButton("More", 60.dp, repeatOwner = RepeatOwner.Portion(food.id), repeat = { tick(); change(amount.more()) }) { Icon(Icons.Rounded.Add, null) }
            }
            MeasureChips(food, amount) { measure ->
                change(amount.measuredIn(measure))
                // Grams are read off a scale, so the keys are wanted at once.
                if (measure.isPlainWeight && input != AmountInput.Invalid) input = AmountInput.Typing("")
            }
            if (ready) AmountTotals(amount.serving().nutrients)
            else Text("Check the amount", Modifier.padding(horizontal = 18.dp), color = MaterialTheme.colorScheme.error)
            if (pending == null) FatStepper(amount) { tick(); change(amount.changeFat(it)) }
            else AmountKeys(amount.measure.isPlainWeight, { tick(); type(it) }, { tick(); change(amount.to(it)) }) { tick(); input = AmountInput.Ready }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp).padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            action.meal?.let { MealMenu(it, action.onMeal, Modifier.padding(end = 6.dp)) }
            if (ready) PrimaryAction("${action.label} · ${amount.serving().nutrients.kcal.kcalText()}", { action.onConfirm(amount) }, Modifier.weight(1f))
        }
    }
}

@Composable
private fun AmountHeading(food: Food, onDelete: (() -> Unit)?, onAbout: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = 18.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(food.name, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(listOf(food.brand, food.hindi, food.kind.label).filter(String::isNotEmpty).joinToString(" · "), color = OF.muted,
                style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            // A known way the numbers can be off is said here, before logging, not behind the info button.
            if (food.note.isNotEmpty()) Text(food.note, Modifier.padding(top = 4.dp, bottom = 10.dp), style = MaterialTheme.typography.bodySmall)
        }
        if (onDelete != null) IconButton(onDelete) { Icon(Icons.Rounded.DeleteOutline, "Remove", tint = OF.muted) }
        IconButton(onAbout) { Icon(Icons.Rounded.Info, "About this food", tint = OF.muted) }
    }
}

@Composable
private fun AmountNumber(text: String, amount: FoodAmount, typing: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val press = remember { MutableInteractionSource() }
    Column(
        modifier.height(60.dp).pressFeedback(press).clip(OF.field).background(if (typing) OF.elevated else OF.card)
            .actionRow(onClick = onClick).semantics(mergeDescendants = true) { contentDescription = "Amount: ${amount.serving().amountLabel()}. Tap to type" },
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
    ) {
        Text(text, fontSize = 26.sp, lineHeight = 30.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        val name = (if (amount.measure.numbered) "× " else "") + amount.measure.spoken(amount.count)
        Text(if (amount.measure.isPlainWeight) name else name + weightNote(amount), color = OF.muted, style = MaterialTheme.typography.bodySmall,
            maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
    }
}

@Composable
private fun MeasureChips(food: Food, amount: FoodAmount, onMeasure: (FoodMeasure) -> Unit) {
    val measures = remember(food, amount.measure) {
        (food.measures + listOf(amount.measure).filterNot { it.isPlainWeight } + gramMeasure(food.byVolume)).distinctBy { it.label to it.isPlainWeight }
    }
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 18.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        measures.forEach { measure ->
            ChoiceChip(measure == amount.measure, { onMeasure(measure) }, label = { Text(measure.spoken(1.0)) })
        }
    }
}

@Composable
private fun AmountTotals(nutrients: Nutrients) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 8.dp).testTag("Amount totals")) {
        listOf(Nutrient.KCAL, Nutrient.PROTEIN, Nutrient.CARBS, Nutrient.FAT).forEach { nutrient ->
            val value = nutrients[nutrient]
            Column(Modifier.weight(1f).semantics(mergeDescendants = true) { contentDescription = "${nutrient.label} ${nutrient.amount(value)}" }) {
                Text(when { value == null -> "–"; nutrient == Nutrient.KCAL -> value.wholeNumber(); else -> "${value.foodNumber()} g" },
                    fontSize = 18.sp, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyLarge, maxLines = 1)
                Text(if (nutrient == Nutrient.KCAL) "kcal" else nutrient.label.lowercase(), color = OF.muted, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

/** The one thing that differs most between kitchens gets its own control. */
@Composable
private fun FatStepper(amount: FoodAmount, onChange: (Double) -> Unit) {
    val fat = amount.food.addedFat ?: return
    if (amount.food.addedFatPer100g <= 0 && amount.fatChange == 0.0) return
    val name = fat.label.replaceFirstChar(Char::uppercase)
    val spoons = "about ${(kotlin.math.round(amount.fatSpoons * 4) / 4).portionNumber()} tsp"
    Row(Modifier.fillMaxWidth().padding(start = 18.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("$name: $spoons", style = MaterialTheme.typography.bodyLarge)
            Text(when {
                amount.fatChange == 0.0 -> "As in the typical recipe"
                else -> "${kotlin.math.abs(amount.fatChange).portionNumber()} tsp ${if (amount.fatChange > 0) "more" else "less"} than the recipe"
            }, color = OF.muted, style = MaterialTheme.typography.bodySmall)
        }
        IconButton({ onChange(-.5) }) { Icon(Icons.Rounded.Remove, "Less ${fat.label}") }
        IconButton({ onChange(.5) }) { Icon(Icons.Rounded.Add, "More ${fat.label}") }
    }
}

/** Portions get fractions, a scale gets round weights: the right-hand keys are the amounts people actually use. */
@Composable
private fun AmountKeys(weight: Boolean, onKey: (Char) -> Unit, onPreset: (Double) -> Unit, onDone: () -> Unit) {
    val presets = if (weight) listOf(50.0, 100.0, 200.0) else listOf(.25, .5, .75)
    val height = 44.dp
    Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp).testTag("Amount keypad"), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        val digit: @Composable RowScope.(Char) -> Unit = { key ->
            KeypadButton("$key", height, onClick = { onKey(key) }) { Text("$key", fontSize = 22.sp, fontWeight = FontWeight.Medium) }
        }
        val preset: @Composable RowScope.(Int) -> Unit = { at ->
            KeypadButton("Set ${presets[at].foodNumber(2)}", height, tone = KeyTone.Function, onClick = { onPreset(presets[at]) }) { KeyLabel(presets[at].portionNumber()) }
        }
        KeyRow { digit('1'); digit('2'); digit('3'); preset(0) }
        KeyRow { digit('4'); digit('5'); digit('6'); preset(1) }
        KeyRow { digit('7'); digit('8'); digit('9'); preset(2) }
        KeyRow {
            KeypadButton("Decimal point", height, onClick = { onKey('.') }) { Text(".", fontSize = 22.sp, fontWeight = FontWeight.Medium) }
            digit('0')
            KeypadButton("Delete", height, tone = KeyTone.Function, onClick = { onKey('<') }) { Icon(Icons.AutoMirrored.Rounded.Backspace, null, Modifier.size(20.dp)) }
            KeypadButton("Hide keypad", height, tone = KeyTone.Function, onClick = onDone) { KeyLabel("OK") }
        }
    }
}

private sealed interface AmountInput : java.io.Serializable {
    data object Ready : AmountInput
    data object Invalid : AmountInput
    data class Typing(val text: String) : AmountInput
}
