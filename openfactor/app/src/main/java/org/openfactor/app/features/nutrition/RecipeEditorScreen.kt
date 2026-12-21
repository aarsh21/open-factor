package org.openfactor.app

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp

private val itemsSaver = Saver<List<RecipeItem>, String>({ NutritionCodec.encodeItems(it) }, { NutritionCodec.decodeItems(it) })

/** What went into the pot and how many it feeds. Starting from a bundled dish, only the differences need typing. */
@Composable
internal fun RecipeEditor(base: Food?, id: String, suggestedName: String, log: NutritionLog, library: FoodLibrary?, finder: FoodFinder, onBack: () -> Unit, onSave: (Food) -> Unit) {
    val start = remember(id) { base?.takeIf { it.recipe != null }?.let(RecipeDraft::from) ?: RecipeDraft(suggestedName) }
    var name by rememberSaveable(id) { mutableStateOf(start.name) }
    var servings by rememberSaveable(id) { mutableStateOf(start.servings?.foodNumber(1).orEmpty()) }
    var cooked by rememberSaveable(id) { mutableStateOf("") }
    var items by rememberSaveable(id, stateSaver = itemsSaver) { mutableStateOf(start.items) }
    var tried by rememberSaveable { mutableStateOf(false) }
    var picking by rememberSaveable { mutableStateOf(false) }
    var editing by rememberSaveable { mutableStateOf<Int?>(null) }
    val draft = RecipeDraft(name, items, servings.typedNumber()?.takeIf { it > 0 }, cooked.typedNumber()?.takeIf { it > 0 }, start.base)
    val badNumbers = servings.isNotBlank() && draft.servings == null || cooked.isNotBlank() && draft.cookedGrams == null
    if (picking) {
        IngredientPicker(log, library, finder, { picking = false }) { item -> items = items + item; picking = false }
        return
    }
    Column(Modifier.fillMaxSize().imePadding()) {
        PageHeading(if (base == null) "New recipe" else if (base.mine) "Edit recipe" else "My version", onBack)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            OutlinedTextField(name, { name = it.take(MAX_FOOD_NAME) }, Modifier.fillMaxWidth(), label = { Text("Name") }, singleLine = true,
                isError = tried && name.isBlank(), keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences))
            Text("Ingredients, weighed raw", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
            if (items.isNotEmpty()) Column(Modifier.fillMaxWidth().clip(OF.shape).background(OF.card).hairline()) {
                items.forEachIndexed { index, item ->
                    if (index > 0) HorizontalDivider(Modifier.padding(start = 16.dp), .5.dp, OF.line)
                    IngredientRow(item, { editing = index }) { items = items.filterIndexed { at, _ -> at != index } }
                }
            }
            QuietAction("Add ingredient", Icons.Rounded.Add, { picking = true }, Modifier.fillMaxWidth())
            BodyNumberField(servings, { servings = it.take(6) }, "Servings it makes", "", tried && (servings.isNotBlank() || start.base == null) && draft.servings == null, "Enter how many people or katoris it fills")
            BodyNumberField(cooked, { cooked = it.take(7) }, "Cooked weight (optional)", "g", tried && cooked.isNotBlank() && draft.cookedGrams == null, "Enter grams, or leave blank")
            Text("Weigh the finished dish if you log it in grams. Left blank, it counts as about ${draft.finishedGrams.wholeNumber()} g. Per serving, the numbers are the same either way.",
                color = OF.muted, style = MaterialTheme.typography.bodyMedium)
            RecipeResult(draft)
            if (tried) draft.problem?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            Spacer(Modifier.height(8.dp))
        }
        PrimaryAction("Save recipe", {
            tried = true
            if (draft.problem == null && !badNumbers) onSave(draft.build(id))
        }, Modifier.padding(horizontal = 18.dp, vertical = 10.dp))
    }
    editing?.let { index ->
        val item = items.getOrNull(index)
        if (item == null) editing = null
        else FoodAmountSheet(item.asAmount(finder), FoodAmountAction("Save", null, {}, null) { amount ->
            items = items.mapIndexed { at, old -> if (at == index) old.copy(grams = amount.grams) else old }
            editing = null
        }, null) { editing = null }
    }
}

private fun RecipeItem.asAmount(finder: FoodFinder): FoodAmount {
    val food = (foodId?.let(finder::find) ?: Food(foodId ?: "ingredient", name, per100g)).copy(per100g = per100g, addedFat = null)
    return FoodAmount(food, gramMeasure(food.byVolume), grams)
}

@Composable
private fun IngredientRow(item: RecipeItem, onEdit: () -> Unit, onRemove: () -> Unit) {
    Row(Modifier.fillMaxWidth().actionRow(onClick = onEdit).padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(item.name, Modifier.weight(1f).padding(vertical = 14.dp))
        Text("${item.grams.foodNumber()} g", color = OF.muted, style = MaterialTheme.typography.bodyLarge)
        IconButton(onRemove) { Icon(Icons.Rounded.Close, "Remove ${item.name}", Modifier.size(20.dp), tint = OF.muted) }
    }
}

@Composable
private fun RecipeResult(draft: RecipeDraft) {
    val total = draft.total() ?: return
    val share = draft.servings
    val shown = if (share != null) total * (1 / share) else total
    Column(Modifier.fillMaxWidth().clip(OF.shape).background(OF.card).hairline().padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(if (share != null) "One serving" else "The whole recipe", color = OF.muted, style = MaterialTheme.typography.labelLarge)
        Text("${shown.kcal.kcalText()} · ${shown.protein.foodNumber()} g protein", style = MaterialTheme.typography.titleMedium)
        Text("${shown.carbs.foodNumber()} g carbs · ${shown.fat.foodNumber()} g fat", color = OF.muted, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun IngredientPicker(log: NutritionLog, library: FoodLibrary?, finder: FoodFinder, onBack: () -> Unit, onPick: (RecipeItem) -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    var chosen by rememberSaveable { mutableStateOf<String?>(null) }
    val focus = remember { FocusRequester() }
    BackHandler(onBack = onBack)
    val results = rememberFoodResults(query, log, library)
    // A pot starts from raw ingredients, the opposite of a plate.
    val foods = remember(results) { results?.let { found -> (found.everyday.sortedBy { it.recipe != null } + found.mine + found.packaged).distinctBy { it.id } }.orEmpty() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    Column(Modifier.fillMaxSize().imePadding()) {
        FoodSearchField(query, { query = it }, focus, onBack, "Search ingredients")
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 24.dp)) {
            if (results != null && foods.isEmpty()) item { Text("Nothing called “${results.query}”. Add it as a new food first, then use it here.", Modifier.padding(18.dp), color = OF.muted) }
            items(foods, key = { it.id }) { food ->
                val amount = remember(food) { FoodAmount(food) }
                FoodRow(food, amount, { chosen = food.id }, "Choose amount of") { chosen = food.id }
            }
        }
    }
    chosen?.let(finder::find)?.let { food ->
        FoodAmountSheet(FoodAmount(food.copy(addedFat = null)), FoodAmountAction("Add", null, {}, null) { onPick(RecipeItem(food.id, food.name, food.per100g, it.grams)) }, null) { chosen = null }
    }
}
