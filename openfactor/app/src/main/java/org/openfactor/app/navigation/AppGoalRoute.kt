package org.openfactor.app

import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import java.time.LocalDate

/** On the food page someone without a goal is asked the questions. In Settings, and with a goal, the numbers come first. */
@Composable
internal fun FoodGoals(ctx: AppShellContext, onClose: () -> Unit) {
    val commands = ctx.vm.commands
    val goals = ctx.data.nutrition.goals
    var asking by rememberSaveable { mutableStateOf(goals == NutritionGoals() && (ctx.navigator.destination as? AppScreen.Root)?.tab != AppTab.SETTINGS) }
    if (asking) GoalFlow(ctx.data, onOwn = { asking = false }, onClose = onClose) { draft ->
        var change: GoalChange? = null
        val saved = runPersistenceAction { change = commands.saveGoalPlan(draft) } && change != null
        if (saved) {
            onClose()
            ctx.offerNewGoal { commands.undoGoalPlan(change!!) }
        }
        saved
    } else FoodGoalsSheet(goals, onWorkOut = { asking = true }, onClose = onClose, onSave = { typed ->
        if (typed == goals) onClose()
        else if (runPersistenceAction { commands.saveNutritionGoals(typed) }) {
            onClose()
            ctx.offerUndo(if (typed == NutritionGoals()) "Food goals removed" else "Food goals saved", { it.nutrition.goals == typed }) { runPersistenceAction { commands.saveNutritionGoals(goals) } }
        }
    })
}

private fun AppShellContext.offerNewGoal(undo: () -> Unit) {
    val now = vm.data.value.nutrition.goals
    offerUndo(now.kcal?.let { "Your goal is ${it.toDouble().kcalText()} a day" } ?: "Calorie goal removed", { it.nutrition.goals == now }) { runPersistenceAction(undo) }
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
