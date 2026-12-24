package org.openfactor.app

import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import java.time.LocalDate

/** On the food page someone without a goal is asked the questions. In Settings, and with a goal, the numbers come first. */
@Composable
internal fun FoodGoals(ctx: AppShellContext, onClose: () -> Unit) {
    val commands = ctx.vm.commands
    val goals = ctx.data.nutrition.goals
    var page by rememberSaveable {
        mutableStateOf(if (goals == NutritionGoals() && ctx.navigator.rootTab != AppTab.SETTINGS) GoalPage.QUESTIONS else GoalPage.VALUES)
    }
    if (page == GoalPage.QUESTIONS) GoalFlow(ctx.data, onOwn = { page = GoalPage.VALUES }, onClose = onClose) { draft ->
        var change: GoalChange? = null
        val saved = runPersistenceAction { change = commands.saveGoalPlan(draft) } && change != null
        if (saved) {
            onClose()
            ctx.offerNewGoal { commands.undoGoalPlan(change!!) }
        }
        saved
    } else FoodGoalsSheet(goals, onWorkOut = { page = GoalPage.QUESTIONS }, onClose = onClose, onSave = { typed ->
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
    val offer = remember(data.nutrition.goals, data.scaleWeights, data.onboarding.gender, data.preferences.pounds, today) {
        data.goalRevision(today)
    } ?: return null
    val better = offer.proposed
    val pounds = data.preferences.pounds
    return "Update goal for ${better.plan!!.fromKg.bodyWeightNumber(pounds, 1)} ${if (pounds) "lb" else "kg"}" to {
        var accepted = false
        if (runPersistenceAction { accepted = ctx.vm.commands.acceptGoalRevision(offer) } && accepted)
            ctx.offerNewGoal { ctx.vm.commands.saveNutritionGoals(offer.original) }
    }
}

private enum class GoalPage { QUESTIONS, VALUES }
