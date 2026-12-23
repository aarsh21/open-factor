package org.openfactor.app

import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import java.time.LocalDate

/** Someone without a goal is asked the questions; someone with one sees it first. */
@Composable
internal fun FoodGoals(ctx: AppShellContext, onClose: () -> Unit) {
    val commands = ctx.vm.commands
    val goals = ctx.data.nutrition.goals
    var asking by rememberSaveable { mutableStateOf(goals == NutritionGoals()) }
    if (asking) GoalFlow(ctx.data, onOwn = { asking = false }, onClose = onClose) { draft ->
        var before: Pair<NutritionGoals, Int?>? = null
        val saved = runPersistenceAction { before = commands.saveGoalPlan(draft) } && before != null
        if (saved) {
            onClose()
            ctx.offerNewGoal { commands.undoGoalPlan(before!!) }
        }
        saved
    } else FoodGoalsSheet(goals, onWorkOut = { asking = true }, onClose = onClose, onSave = { typed ->
        if (runPersistenceAction { commands.saveNutritionGoals(typed) }) onClose()
    })
}

private fun AppShellContext.offerNewGoal(undo: () -> Unit) {
    val now = vm.data.value.nutrition.goals
    offerUndo("Your goal is ${now.kcal!!.toDouble().kcalText()} a day", { it.nutrition.goals == now }) { runPersistenceAction(undo) }
}

/** After a real change in weight, one quiet line on the day. It is gone once it is used. */
@Composable
internal fun newGoal(ctx: AppShellContext, today: LocalDate): Pair<String, () -> Unit>? {
    val data = ctx.data
    val better = remember(data.nutrition.goals, data.scaleWeights, today) { data.goalForNow(today) } ?: return null
    val pounds = data.preferences.pounds
    return "Update goal for ${better.plan!!.fromKg.bodyWeightNumber(pounds, 1)} ${if (pounds) "lb" else "kg"}" to {
        val before = data.nutrition.goals
        if (runPersistenceAction { ctx.vm.commands.saveNutritionGoals(better) }) ctx.offerNewGoal { ctx.vm.commands.saveNutritionGoals(before) }
    }
}
