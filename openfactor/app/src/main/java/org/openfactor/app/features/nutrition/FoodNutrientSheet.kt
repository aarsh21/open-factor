package org.openfactor.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.time.LocalDate

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun FoodSheet(onClose: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    ModalBottomSheet(onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = OF.background,
        dragHandle = { Box(Modifier.padding(vertical = 10.dp).size(32.dp, 4.dp).clip(OF.action).background(OF.muted.copy(alpha = .5f))) }) {
        // Never the whole screen: a strip of the page behind says this is a layer and where it goes.
        val window = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.height.toDp() }
        Column(Modifier.fillMaxWidth().heightIn(max = window * .88f).padding(bottom = 16.dp), content = content)
    }
}

@Composable
internal fun NutrientSheetRow(label: String, value: String, note: String = "", strong: Boolean = false) {
    Row(Modifier.fillMaxWidth().heightIn(min = 40.dp).semantics(mergeDescendants = true) { }, verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(label, fontWeight = if (strong) FontWeight.SemiBold else FontWeight.Normal)
            if (note.isNotEmpty()) Text(note, color = OF.muted, style = MaterialTheme.typography.bodySmall)
        }
        Text(value, fontWeight = if (strong) FontWeight.SemiBold else FontWeight.Normal, style = MaterialTheme.typography.bodyLarge)
    }
}

internal fun List<NutrientTotals>.averages(): String {
    val protein = filter { it.unknownIn(Nutrient.PROTEIN) == 0 }
    val energy = "Average over ${counted(size, "logged day")}: ${map { it.kcal }.average().kcalText()}."
    return energy + if (protein.isEmpty()) "" else " Protein: ${protein.map { it.protein }.average().wholeNumber()} g over ${counted(protein.size, "day")} with complete values."
}

/** Everything known about the day, including what the foods did not say. */
@Composable
internal fun FoodNutrientSheet(title: String, totals: NutrientTotals, log: NutritionLog, date: LocalDate, onGoals: () -> Unit, onClose: () -> Unit) {
    val week = remember(log.entries, date) { log.week(date).mapNotNull { it.second } }
    val estimates = remember(log.entries, date) { log.entries.filter { it.date == date && it.serving.kind.estimate }.groupingBy { it.serving.kind }.eachCount() }
    FoodSheet(onClose) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
            Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineSmall)
            Spacer(Modifier.height(8.dp))
            Nutrient.entries.forEachIndexed { index, nutrient ->
                val unknown = totals.unknownIn(nutrient)
                val value = if (totals.missing(nutrient)) "Not stated" else nutrient.amount(totals[nutrient])
                NutrientSheetRow(nutrient.label, value, strong = index < 2,
                    note = if (unknown > 0) "Not stated for ${counted(unknown, "food")}" else "")
            }
            if (week.size > 1) {
                Spacer(Modifier.height(16.dp))
                Text(week.averages(), color = OF.muted, style = MaterialTheme.typography.bodyMedium)
            }
            estimates.forEach { (kind, count) ->
                Spacer(Modifier.height(12.dp))
                Text("${kind.label} · ${counted(count, "food")}", color = OF.muted, style = MaterialTheme.typography.bodyMedium)
            }
            Spacer(Modifier.height(16.dp))
            QuietAction(if (log.goals == NutritionGoals()) "Set a goal" else "Change goals", Icons.Rounded.Flag, onGoals, Modifier.fillMaxWidth())
        }
    }
}

/** Two numbers the person brings, for whoever has them from somewhere better than an equation. */
@Composable
internal fun FoodGoalsSheet(goals: NutritionGoals, onWorkOut: () -> Unit, onSave: (NutritionGoals) -> Unit, onClose: () -> Unit) {
    var kcal by rememberSavedText { goals.kcal?.toString().orEmpty() }
    var protein by rememberSavedText { goals.protein?.toString().orEmpty() }
    var tried by rememberSaveable { mutableStateOf(false) }
    val low = (kcal.toIntOrNull() ?: Int.MAX_VALUE) < NutritionGoals.MIN_GOAL_KCAL
    val kcalWrong = kcal.isNotBlank() && kcal.toIntOrNull()?.let { it in NutritionGoals.MIN_GOAL_KCAL..NutritionGoals.MAX_GOAL_KCAL } != true
    val proteinWrong = protein.isNotBlank() && protein.toIntOrNull()?.let { it in 10..500 } != true
    FoodSheet(onClose) {
        Column(Modifier.verticalScroll(rememberScrollState()).imePadding().padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text("Food goals", Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineSmall)
            FullBodyNumberField(kcal, { kcal = it.filter(Char::isDigit).take(5) }, "Calories a day", "kcal", tried && kcalWrong,
                if (low) "Open Factor doesn’t set goals below 1,200 kcal. A lower target belongs with a doctor or dietitian." else "Choose between 1,200 and 8,000 kcal.")
            FullBodyNumberField(protein, { protein = it.filter(Char::isDigit).take(4) }, "Protein a day", "g", tried && proteinWrong, "Choose between 10 and 500 g.")
            PrimaryAction("Save goals", {
                tried = true
                if (!kcalWrong && !proteinWrong) onSave(NutritionGoals(kcal.toIntOrNull(), protein.toIntOrNull(),
                    // A number someone typed is theirs: it no longer follows their weight.
                    goals.plan.takeIf { kcal.toIntOrNull() == goals.kcal && protein.toIntOrNull() == goals.protein }))
            })
            QuietAction("Work it out for me", null, onWorkOut, Modifier.fillMaxWidth())
        }
    }
}
