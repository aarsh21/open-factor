package org.openfactor.app

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

/** When only the calories are known. Protein left blank stays unknown, not zero. */
@Composable
internal fun QuickAddSheet(initial: FoodServing?, meal: Meal, onMeal: (Meal) -> Unit, onDelete: (() -> Unit)?, onClose: () -> Unit, onSave: (FoodServing) -> Unit) {
    var kcal by rememberSaveable { mutableStateOf(initial?.per100g?.kcal?.foodNumber(1).orEmpty()) }
    var protein by rememberSaveable { mutableStateOf(initial?.per100g?.get(Nutrient.PROTEIN)?.foodNumber(1).orEmpty()) }
    var name by rememberSaveable { mutableStateOf(initial?.name?.takeIf { it != "Quick add" }.orEmpty()) }
    var tried by rememberSaveable { mutableStateOf(false) }
    val energy = kcal.typedNumber()?.takeIf { it in 1.0..10_000.0 }
    val grams = protein.typedNumber()?.takeIf { it in 0.0..1_000.0 }
    FoodSheet(onClose) {
        Column(Modifier.verticalScroll(rememberScrollState()).imePadding().padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Quick add", Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.headlineSmall)
                if (onDelete != null) IconButton(onDelete) { Icon(Icons.Rounded.DeleteOutline, "Remove from log", tint = OF.muted) }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                BigNumberField(kcal, { kcal = it.take(7) }, "Calories (kcal)", Modifier.weight(1f), focusNow = initial == null)
                Text("kcal", color = OF.muted, style = MaterialTheme.typography.titleLarge)
            }
            if (tried && energy == null) Text("Enter the calories, from 1 to 10,000.", color = MaterialTheme.colorScheme.error)
            FullBodyNumberField(protein, { protein = it.take(6) }, "Protein, if you know it", "g", tried && protein.isNotBlank() && grams == null, "Enter grams of protein, or leave it blank.")
            InputField(name, { name = it.take(MAX_FOOD_NAME) }, Modifier.fillMaxWidth(), label = { Text("Name (optional)") }, singleLine = true)
            Row(verticalAlignment = Alignment.CenterVertically) {
                MealMenu(meal, onMeal, Modifier.padding(end = 6.dp))
                PrimaryAction(if (initial == null) "Log" else "Save", {
                    tried = true
                    if (energy != null && (protein.isBlank() || grams != null))
                        onSave(FoodServing.quick(name, Nutrients(listOf(energy, grams) + List(Nutrient.entries.size - 2) { null })))
                }, Modifier.weight(1f))
            }
        }
    }
}

/** A comma is a decimal point on many keyboards. Null for blank and for anything that is not a plain number. */
internal fun String.typedNumber(): Double? = trim().replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0 }

@Composable
internal fun SavedMealSheet(meal: SavedMeal, onDelete: () -> Unit, onClose: () -> Unit, onLog: () -> Unit) {
    FoodSheet(onClose) {
        Row(Modifier.padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(meal.name, Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.headlineSmall)
            IconButton(onDelete) { Icon(Icons.Rounded.DeleteOutline, "Delete ${meal.name}", tint = OF.muted) }
        }
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
            meal.items.forEachIndexed { index, serving ->
                NutrientSheetRow(serving.name, serving.kcalShort, serving.amountLabel())
            }
        }
        PrimaryAction("Log ${counted(meal.items.size, "food")} · ${meal.items.sumOf { it.nutrients.kcal }.kcalText()}", onLog,
            Modifier.padding(horizontal = 20.dp).padding(top = 12.dp))
    }
}
