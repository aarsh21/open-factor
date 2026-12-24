package org.openfactor.app

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.unit.dp

/** Finds one food by hand, to put in the place of one that was misread or beside the others. [item] is null for the latter. */
@Composable
internal fun MealFoodPicker(item: MealItem?, photo: Boolean, by: String, log: NutritionLog, library: FoodLibrary?, finder: FoodFinder, onBack: () -> Unit, onEstimate: (MealItem) -> Unit, onPick: (Food) -> Unit) {
    var query by rememberSavedText { "" }
    val focus = remember { FocusRequester() }
    BackHandler(onBack = onBack)
    val results = rememberFoodResults(query, log, library, finder)
    val near = remember(item, finder) { item?.options.orEmpty().mapNotNull(finder::find) }
    val foods = remember(results, near) { results?.let { (it.mine + it.everyday + it.packaged).distinctBy { food -> food.id } } ?: near }
    val list = rememberLazyListState()
    StartAtTop(list, results?.query)
    val open = item != null && item.serving == null
    val estimate = remember(item) { item?.takeIf { open }?.estimated(by) }
    // What there is to choose from is looked at first; the keys would cover it.
    LaunchedEffect(Unit) { if (!open || item?.options.isNullOrEmpty()) focus.requestFocus() }
    Column(Modifier.fillMaxSize().imePadding()) {
        FoodSearchField(query, { query = it }, focus, onBack)
        LazyColumn(Modifier.weight(1f), list, contentPadding = PaddingValues(bottom = 24.dp)) {
            if (query.isBlank() && near.isNotEmpty()) item { FoodListTitle(if (open) "Closest to “${item?.name}”" else "Instead of ${item?.name}") }
            if (results != null && foods.isEmpty()) item { Text("Nothing called “${results.query}”", Modifier.padding(horizontal = 18.dp, vertical = 20.dp), style = MaterialTheme.typography.titleMedium) }
            items(foods, key = { it.id }) { food ->
                // Swapped for the same helping, so the number shown is the one the row will have.
                val amount = remember(food, item) { if (item == null) finder.usual(food) else food.portionOrNull(item.guess, photo)?.let { FoodAmount(food).like(it) } }
                if (amount != null) FoodRow(food, amount, { onPick(food) }, if (item == null) "Choose amount of" else "Use") { onPick(food); true }
            }
            // Their own words, with numbers nobody has checked, for when none of the foods is it.
            if (query.isBlank()) estimate?.serving?.let { serving -> item(key = "estimate") { ServingRow(serving, "Use") { onEstimate(estimate); true } } }
        }
    }
}

private fun FoodAmount.like(serving: FoodServing) = serving.measure?.let { copy(measure = it, count = serving.count) } ?: this

/** What else it could be, one touch away, for the food whose amount is open. */
@Composable
internal fun SwapRow(options: List<Food>, onChoose: (Food) -> Unit, onSearch: () -> Unit) =
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 18.dp).padding(bottom = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("Or", color = OF.muted, style = MaterialTheme.typography.bodyMedium)
        ChoiceChip(false, onSearch, label = { Icon(Icons.Rounded.Search, "Another food", Modifier.size(20.dp)) })
        options.forEach { food -> ChoiceChip(false, { onChoose(food) }, label = { Text(food.name) }) }
    }
