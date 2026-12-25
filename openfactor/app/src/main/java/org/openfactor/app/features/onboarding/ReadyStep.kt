package org.openfactor.app

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.sp
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.TextStyle
import java.util.Locale

/** The day of the next workout, the way somebody would say it. */
internal fun ProfileSetupDraft.firstDay(today: LocalDate, locale: Locale): String {
    val away = (0..6).firstOrNull { (today.dayOfWeek.value - 1 + it) % 7 in days } ?: 0
    return when (away) { 0 -> "Today"; 1 -> "Tomorrow"; else -> today.plusDays(away.toLong()).dayOfWeek.getDisplayName(TextStyle.FULL, locale) }
}

/** What the training page will offer first: the templates someone has, or the first of those they are about to get. */
internal fun ProfileSetupDraft.firstWorkout(data: AppData): String =
    data.upNext()?.routine?.name ?: starterWeek(days)?.takeIf { plan }?.days?.firstNotNullOfOrNull { it?.name } ?: "First workout"

/**
 * What the answers came to: the first workout with the week standing in its edge, and the day's calories under the line
 * the weight will follow. Nothing to learn and nothing to do here but start; with both halves, either one is a way in.
 */
@Composable
internal fun ReadyStep(stage: SetupStage, draft: ProfileSetupDraft, data: AppData, today: LocalDate, modifier: Modifier, /** True for the food half. */ onStart: (Boolean) -> Unit) = Column(modifier) {
    val locale = LocalConfiguration.current.locales[0]
    val goal = remember(draft, data.nutrition.goals, today) { data.withGoalPlan(draft, today).nutrition.goals }
    val both = draft.trains && draft.eats
    val size = if (roomy()) 60.sp else 48.sp
    val line = if (goal.plan?.targetKg == null) Slope.Flat else if (goal.plan?.aim == BodyAim.LOSE) Slope(0f, READY_WEEK, .7f) else Slope(READY_WEEK, 0f, .7f)
    SideEffect { stage.line = line }
    @Composable
    fun ColumnScope.half(plane: () -> Rect, ink: Color, eyebrow: String, detail: String, label: String, food: Boolean, headline: @Composable (Color) -> Unit) {
        val arrow = Icons.AutoMirrored.Rounded.ArrowForward.takeIf { both }
        PlaneRow(plane, ink, eyebrow, "", detail, arrow, arrow, true, Modifier.weight(1f).then(
            if (!both) Modifier.semantics(mergeDescendants = true) { }
            else Modifier.clickable(remember { MutableInteractionSource() }, null, onClickLabel = label, role = Role.Button) { onStart(food) }), headline)
    }
    if (draft.trains) half(stage::trainingPlane, MaterialTheme.colorScheme.onPrimary, draft.firstDay(today, locale), if (draft.days.isEmpty()) "" else counted(draft.weeklyGoal, "workout") + " a week", "Start training", false) { ink ->
        FitText(draft.firstWorkout(data), PosterTitle.copy(fontSize = size), color = ink)
    }
    if (draft.eats) goal.kcal.let { kcal ->
        val protein = goal.protein?.let { ", $it g protein" }.orEmpty()
        half({ stage.food.value }, OF.onFood, if (kcal == null) "Next" else "", if (kcal == null) "" else "kcal a day$protein", "Start logging", true) { ink ->
            if (kcal == null) FitText(Meal.at(LocalTime.now()).label, PosterTitle.copy(fontSize = size), color = ink)
            else FitText(kcal.toDouble().wholeNumber(), bigFigure(if (roomy()) 84.sp else 64.sp), color = ink)
        }
    }
}
