package org.openfactor.app

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** The numbers the person brings, for whoever has them from somewhere better than an equation. Any of them can be left empty. */
@Composable
internal fun FoodGoalsSheet(goals: NutritionGoals, onWorkOut: () -> Unit, onSave: (NutritionGoals) -> Unit, onClose: () -> Unit) {
    var kcal by rememberSavedText { goals.kcal.typed() }
    var protein by rememberSavedText { goals.protein.typed() }
    var carbs by rememberSavedText { goals.carbs.typed() }
    var fat by rememberSavedText { goals.fat.typed() }
    var tried by rememberSaveable { mutableStateOf(false) }
    val energy = NutritionGoals.MIN_GOAL_KCAL..NutritionGoals.MAX_GOAL_KCAL
    val ready = kcal.fits(energy) && protein.fits(NutritionGoals.PROTEIN) && carbs.fits(NutritionGoals.CARBS) && fat.fits(NutritionGoals.FAT)
    FoodSheet(onClose) {
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).imePadding().padding(horizontal = Gutter)) {
            Text("Each day", Modifier.padding(bottom = 14.dp).semantics { heading() }, style = PosterTitle.copy(fontSize = 40.sp))
            val low = (kcal.toIntOrNull() ?: Int.MAX_VALUE) < NutritionGoals.MIN_GOAL_KCAL
            GoalLine("Calories", "kcal", kcal, { kcal = it }, tried && !kcal.fits(energy),
                if (low) "Open Factor doesn’t set goals below 1,200 kcal. A lower target belongs with a doctor or dietitian." else "Choose between 1,200 and 8,000 kcal.")
            GoalLine("Protein", "g", protein, { protein = it }, tried && !protein.fits(NutritionGoals.PROTEIN), NutritionGoals.PROTEIN.asked())
            GoalLine("Carbs", "g", carbs, { carbs = it }, tried && !carbs.fits(NutritionGoals.CARBS), NutritionGoals.CARBS.asked())
            GoalLine("Fat", "g", fat, { fat = it }, tried && !fat.fits(NutritionGoals.FAT), NutritionGoals.FAT.asked(), last = true)
            Spacer(Modifier.height(18.dp))
            PrimaryAction("Save goals", {
                tried = true
                // Calories someone typed are theirs and no longer follow their weight. The other goals say nothing about that.
                if (ready) onSave(NutritionGoals(kcal.toIntOrNull(), protein.toIntOrNull(), goals.plan.takeIf { kcal.toIntOrNull() == goals.kcal }, carbs.toIntOrNull(), fat.toIntOrNull()))
            })
            QuietAction("Work it out for me", null, onWorkOut, Modifier.fillMaxWidth().padding(top = 8.dp))
        }
    }
}

@Composable
private fun GoalLine(label: String, unit: String, value: String, onChange: (String) -> Unit, wrong: Boolean, message: String, last: Boolean = false) =
    NumberLine(label, value, unit, { typed -> onChange(typed.filter(Char::isDigit).take(5)) }, last, message.takeIf { wrong }, "$label a day ($unit)", empty = "None")

private fun Int?.typed() = this?.toString().orEmpty()
private fun String.fits(range: IntRange) = isEmpty() || toIntOrNull()?.let { it in range } == true
private fun IntRange.asked() = "Choose between $first and ${last.toDouble().wholeNumber()} g."

/** "2,100 kcal · 110 g protein": only what is set, and no amount is parted from its name at the end of a line. */
internal fun NutritionGoals.inWords(): String = listOfNotNull(kcal?.toDouble()?.kcalText(), protein?.let { "$it g protein" }, carbs?.let { "$it g carbs" }, fat?.let { "$it g fat" }).joinToString(" · ") { it.replace(' ', '\u00a0') }
