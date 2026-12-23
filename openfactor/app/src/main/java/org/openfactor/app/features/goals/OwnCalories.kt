package org.openfactor.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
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

/** A calorie goal somebody brings themselves, typed at the size it is read. [worked] is the number it replaced, one touch from being back. */
@Composable
internal fun OwnCaloriesSheet(now: Int, used: Int, least: Int, worked: Int?, onClose: () -> Unit, /** Null goes back to the one worked out. */ onUse: (Int?) -> Unit) {
    var text by rememberSaveable { mutableStateOf("$now") }
    val kcal = text.toIntOrNull()
    val fits = kcal != null && kcal in NutritionGoals.MIN_GOAL_KCAL..NutritionGoals.MAX_GOAL_KCAL
    FoodSheet(onClose) {
        Column(Modifier.verticalScroll(rememberScrollState()).imePadding().padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Calories a day", Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineSmall)
            Row {
                BigNumberField(text, { text = it.filter(Char::isDigit).take(4) }, "Calories a day, kcal", Modifier.alignByBaseline().width(IntrinsicSize.Max).widthIn(min = 40.dp), focusNow = true, cursor = OF.food, replaces = true)
                Text("kcal", Modifier.alignByBaseline().padding(start = 8.dp), color = OF.muted, style = MaterialTheme.typography.titleLarge)
            }
            // Always one line, so nothing under it moves while the number is typed.
            Text(when {
                !fits -> "Choose from ${NutritionGoals.MIN_GOAL_KCAL.toDouble().wholeNumber()} to ${NutritionGoals.MAX_GOAL_KCAL.toDouble().wholeNumber()}."
                kcal!! < least -> "Under ${least.toDouble().wholeNumber()}, ask a doctor or dietitian first."
                else -> "You use about ${used.toDouble().wholeNumber()} a day."
            }, color = OF.muted, style = MaterialTheme.typography.bodyMedium)
            PrimaryAction("Use this number", { onUse(kcal) }, enabled = fits)
            if (worked != null) QuietAction("Back to ${worked.toDouble().wholeNumber()}", null, { onUse(null) }, Modifier.fillMaxWidth())
        }
    }
}
