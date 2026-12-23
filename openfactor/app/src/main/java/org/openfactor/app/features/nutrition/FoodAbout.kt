package org.openfactor.app

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.SoupKitchen
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/** [edit] opens the person's own food, or starts their version of a bundled one. */
internal class FoodOwnActions(val edit: (Food) -> Unit, val delete: (Food) -> Unit)

/** Where every number came from, what it does not know, and the recipe it was worked out from. */
@Composable
internal fun FoodAbout(food: Food, amount: FoodAmount, own: FoodOwnActions?, onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 18.dp).testTag("Food details")) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onBack, Modifier.offset(x = (-12).dp)) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back to the amount") }
            Text(food.name, Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        AboutSource(food)
        NutrientTable(food, amount)
        food.recipe?.let { RecipeLines(it, food.kind) }
        if (own != null) {
            Spacer(Modifier.height(18.dp))
            if (food.mine) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                QuietAction("Edit", Icons.Rounded.Edit, { own.edit(food) }, Modifier.weight(1f))
                QuietAction("Delete", Icons.Rounded.DeleteOutline, { own.delete(food) }, Modifier.weight(1f))
            } else QuietAction("Make my own version", Icons.Rounded.SoupKitchen, { own.edit(food) }, Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun AboutSource(food: Food) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(food.kind.label, style = MaterialTheme.typography.titleMedium)
        val explained = when (food.kind) {
            FoodKind.RECIPE -> "Worked out from the recipe below, not measured in a laboratory. Home cooking varies: change the oil or make your own version for a closer number."
            FoodKind.STAND_IN -> "No free source has measured this food, so its closest relative stands in for it."
            FoodKind.PUBLISHED_RECIPE -> "Calculated from a published recipe, not measured on your plate."
            FoodKind.MY_RECIPE -> "Worked out from the ingredients you entered."
            FoodKind.PACKAGED -> "Typed from the pack by Open Food Facts volunteers. Check it against the pack in your hand: recipes change."
            FoodKind.MAKER -> "Copied from the maker’s own label. Recipes change, so check the pack in your hand."
            FoodKind.AI -> "The app has no numbers of its own for this food. AI${food.cite.takeIf(String::isNotEmpty)?.let { " ($it)" }.orEmpty()} gave these, and nobody has checked them."
            FoodKind.CUSTOM -> if (food.source.isEmpty()) "The numbers you entered." else ""
            else -> ""
        }
        if (explained.isNotEmpty()) Text(explained, color = OF.muted, style = MaterialTheme.typography.bodyMedium)
        if (food.note.isNotEmpty()) Text(food.note, color = OF.muted, style = MaterialTheme.typography.bodyMedium)
        if (food.source.isNotEmpty() && food.kind != FoodKind.RECIPE) SelectionContainer {
            Text(food.source + if (food.cite.isEmpty() || food.cite.startsWith("of:")) "" else " (${if (food.kind == FoodKind.PACKAGED) "barcode " else ""}${food.cite})",
                color = OF.muted, style = MaterialTheme.typography.bodySmall)
        }
        if (food.state.isNotEmpty() && food.category != "Packaged") Text("Weighed ${food.state}.", color = OF.muted, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun NutrientTable(food: Food, amount: FoodAmount) {
    val serving = amount.serving()
    val plain = amount.measure.isPlainWeight && amount.count == 100.0
    Spacer(Modifier.height(14.dp))
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
        Spacer(Modifier.weight(1.1f))
        if (!plain) Text(serving.amountLabel(), Modifier.weight(1f), textAlign = TextAlign.End, color = OF.muted, style = MaterialTheme.typography.labelMedium)
        Text("100 ${food.unit}", Modifier.weight(.9f), textAlign = TextAlign.End, color = OF.muted, style = MaterialTheme.typography.labelMedium)
    }
    Nutrient.entries.forEach { nutrient ->
        Row(Modifier.fillMaxWidth().padding(top = 10.dp).semantics(mergeDescendants = true) { }, verticalAlignment = Alignment.CenterVertically) {
            Text(nutrient.label, Modifier.weight(1.1f), style = MaterialTheme.typography.bodyMedium)
            if (!plain) NutrientCell(nutrient, serving.nutrients[nutrient], Modifier.weight(1f))
            NutrientCell(nutrient, food.per100g[nutrient], Modifier.weight(.9f))
        }
    }
}

@Composable
private fun NutrientCell(nutrient: Nutrient, value: Double?, modifier: Modifier) = Text(
    if (value == null) "–" else nutrient.amount(value),
    if (value == null) modifier.semantics { contentDescription = "not stated" } else modifier,
    textAlign = TextAlign.End, style = MaterialTheme.typography.bodyLarge.copy(fontSize = MaterialTheme.typography.bodyMedium.fontSize),
    color = if (value == null) OF.muted else MaterialTheme.colorScheme.onSurface,
)

@Composable
private fun RecipeLines(recipe: FoodRecipe, kind: FoodKind) {
    Spacer(Modifier.height(20.dp))
    Text(if (kind == FoodKind.MY_RECIPE) "What went in" else "The typical recipe", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
    Text("Raw weights. Makes about ${recipe.cookedGrams.wholeNumber()} g cooked.", Modifier.padding(top = 2.dp, bottom = 4.dp), color = OF.muted, style = MaterialTheme.typography.bodySmall)
    recipe.items.forEach { item ->
        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
            Text(item.name, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            Text("${item.grams.foodNumber()} g", style = MaterialTheme.typography.bodyMedium)
        }
    }
}
