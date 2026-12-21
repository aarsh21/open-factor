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

/** Everything known about the day, including what the foods did not say. */
@Composable
internal fun FoodNutrientSheet(title: String, totals: NutrientTotals, log: NutritionLog, date: LocalDate, onGoals: () -> Unit, onClose: () -> Unit) {
    val week = remember(log.entries, date) { log.week(date).mapNotNull { it.second } }
    val estimates = remember(log.entries, date) { log.entries.count { it.date == date && it.serving.kind.estimate } }
    FoodSheet(onClose) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
            Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineSmall)
            Spacer(Modifier.height(8.dp))
            Nutrient.entries.forEachIndexed { index, nutrient ->
                if (index > 0) HorizontalDivider(thickness = .5.dp, color = OF.line)
                val unknown = totals.unknownIn(nutrient)
                val value = if (unknown == totals.count && unknown > 0) "Not stated" else nutrient.amount(totals[nutrient])
                NutrientSheetRow(nutrient.label, value, strong = index < 2,
                    note = if (unknown > 0) "${counted(unknown, "food")} ${if (unknown == 1) "doesn’t" else "don’t"} say, so the real total is higher" else "")
            }
            if (week.size > 1) {
                Spacer(Modifier.height(16.dp))
                Text("Average of ${week.size} logged days this week: ${(week.sumOf { it.kcal } / week.size).kcalText()} and ${(week.sumOf { it.protein } / week.size).wholeNumber()} g protein.",
                    color = OF.muted, style = MaterialTheme.typography.bodyMedium)
            }
            if (estimates > 0) {
                Spacer(Modifier.height(12.dp))
                Text("$estimates of ${counted(totals.count, "food")} ${if (estimates == 1) "is an estimate" else "are estimates"} from typical recipes. Home cooking varies, so read the day as a guide, not a measurement.",
                    color = OF.muted, style = MaterialTheme.typography.bodyMedium)
            }
            Spacer(Modifier.height(16.dp))
            QuietAction(if (log.goals == NutritionGoals()) "Set a goal" else "Change goals", Icons.Rounded.Flag, onGoals, Modifier.fillMaxWidth())
        }
    }
}

/** Two optional numbers the person brings. Nothing is worked out from weight, age or a wished-for loss. */
@Composable
internal fun FoodGoalsSheet(goals: NutritionGoals, onSave: (NutritionGoals) -> Unit, onClose: () -> Unit) {
    var kcal by rememberSaveable { mutableStateOf(goals.kcal?.toString().orEmpty()) }
    var protein by rememberSaveable { mutableStateOf(goals.protein?.toString().orEmpty()) }
    var tried by rememberSaveable { mutableStateOf(false) }
    val low = (kcal.toIntOrNull() ?: Int.MAX_VALUE) < NutritionGoals.MIN_GOAL_KCAL
    val kcalWrong = kcal.isNotBlank() && kcal.toIntOrNull()?.let { it in NutritionGoals.MIN_GOAL_KCAL..8000 } != true
    val proteinWrong = protein.isNotBlank() && protein.toIntOrNull()?.let { it in 10..500 } != true
    FoodSheet(onClose) {
        Column(Modifier.verticalScroll(rememberScrollState()).imePadding().padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text("Food goals", Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineSmall)
            Text("Optional. Leave either one blank to just keep a log.", color = OF.muted)
            FullBodyNumberField(kcal, { kcal = it.filter(Char::isDigit).take(5) }, "Calories a day", "kcal", tried && kcalWrong,
                if (low) "Open Factor doesn’t set goals below 1,200 kcal. A lower target belongs with a doctor or dietitian." else "Choose between 1,200 and 8,000 kcal.")
            FullBodyNumberField(protein, { protein = it.filter(Char::isDigit).take(4) }, "Protein a day", "g", tried && proteinWrong, "Choose between 10 and 500 g.")
            Text("The app won’t suggest a number. If you are pregnant or manage a health condition, use the target your doctor or dietitian gave you.",
                color = OF.muted, style = MaterialTheme.typography.bodySmall)
            PrimaryAction("Save goals", {
                tried = true
                if (!kcalWrong && !proteinWrong) onSave(NutritionGoals(kcal.toIntOrNull(), protein.toIntOrNull()))
            })
        }
    }
}
