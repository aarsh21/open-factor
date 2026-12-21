package org.openfactor.app

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/** Calories and protein at a glance, everything else one tap away, and the page's one loud button. */
@Composable
internal fun FoodDayHero(totals: NutrientTotals, goals: NutritionGoals, meal: Meal, onNutrients: () -> Unit, onLog: () -> Unit) {
    HeroPanel {
        Column(Modifier.clip(OF.shape).actionRow(onClick = onNutrients), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Metric("kcal", totals.kcal, goals.kcal, "", totals.unknownIn(Nutrient.KCAL), Modifier.weight(1.15f))
                Metric("protein", totals.protein, goals.protein, " g", totals.unknownIn(Nutrient.PROTEIN), Modifier.weight(1f))
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "Carbs ${totals[Nutrient.CARBS].wholeNumber()} g · Fat ${totals[Nutrient.FAT].wholeNumber()} g · Fibre ${totals[Nutrient.FIBRE].wholeNumber()} g" +
                        if (totals.unknownIn(Nutrient.FIBRE) > 0) "+" else "",
                    Modifier.weight(1f), color = OF.muted, style = MaterialTheme.typography.bodyMedium,
                )
                Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, "All nutrients", tint = OF.muted)
            }
        }
        PrimaryAction("Log ${meal.label.lowercase()}", onLog, icon = Icons.Rounded.Add)
    }
}

/** Over a goal is a fact, not a fault: the same colour, and the words stay even. */
@Composable
private fun Metric(label: String, value: Double, goal: Int?, unit: String, unknown: Int, modifier: Modifier) {
    val motion = LocalAppMotionEnabled.current
    val shown by animateFloatAsState(value.toFloat(), if (motion) tween(AppMotion.Enter, easing = AppMotion.EaseOut) else snap(), label = "day total")
    val spoken = buildString {
        append(value.wholeNumber()).append(if (unit.isEmpty()) " kilocalories" else " grams of protein")
        goal?.let { append(", goal ").append(it) }
    }
    Column(modifier.clearAndSetSemantics { contentDescription = spoken }, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(shown.toDouble().wholeNumber() + unit, fontSize = 34.sp, lineHeight = 38.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-1.2).sp,
                maxLines = 1, style = MaterialTheme.typography.bodyLarge.copy(fontFeatureSettings = "tnum"))
            if (unit.isEmpty()) Text(label, Modifier.padding(bottom = 5.dp), color = OF.muted, style = MaterialTheme.typography.bodySmall)
        }
        if (goal != null) GoalBar(value / goal)
        Text(
            when {
                goal == null && unit.isEmpty() -> "eaten"
                goal == null -> label
                else -> "${abs(goal - value.roundToInt()).toDouble().wholeNumber()}$unit ${if (value.roundToInt() <= goal) "left of" else "over"} " +
                    goal.toDouble().wholeNumber() + if (unit.isEmpty()) "" else " $label"
            } + if (unknown > 0) " +" else "",
            color = OF.muted, style = MaterialTheme.typography.bodySmall, maxLines = 2,
        )
    }
}

@Composable
internal fun GoalBar(progress: Double, modifier: Modifier = Modifier) {
    val motion = LocalAppMotionEnabled.current
    val filled = animateFloatAsState(progress.toFloat().coerceIn(0f, 1f), if (motion) tween(AppMotion.Enter, easing = AppMotion.EaseOut) else snap(), label = "goal")
    val track = OF.elevated
    val fill = OF.accent
    // Drawn, not laid out: the bar grows without measuring anything again.
    Spacer(modifier.fillMaxWidth().height(6.dp).drawBehind {
        val radius = CornerRadius(size.height / 2)
        drawRoundRect(track, cornerRadius = radius)
        val width = size.width * filled.value
        if (width > 0) drawRoundRect(fill, Offset(if (layoutDirection == LayoutDirection.Ltr) 0f else size.width - width, 0f),
            Size(width.coerceAtLeast(size.height), size.height), radius)
    })
}

/** Seven days as both a picture and a way to move between them. A day without a log is empty, never a zero. */
@Composable
internal fun FoodWeekStrip(log: NutritionLog, date: LocalDate, today: LocalDate, onDate: (LocalDate) -> Unit) {
    // The window only moves by whole weeks, so a tapped day stays under the finger.
    val weeksBack = (java.time.temporal.ChronoUnit.DAYS.between(date, today).coerceAtLeast(0) / 7)
    val ending = today.minusDays(weeksBack * 7)
    val week = remember(log.entries, ending) { log.week(ending) }
    val top = maxOf(week.maxOf { it.second?.kcal ?: 0.0 }, log.goals.kcal?.toDouble() ?: 0.0, 1.0)
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp).selectableGroup(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        week.forEach { (day, totals) ->
            val selected = day == date
            val accent = if (selected) OF.accent else OF.muted.copy(alpha = .55f)
            Column(
                Modifier.weight(1f).clip(OF.field).background(if (selected) OF.card else androidx.compose.ui.graphics.Color.Transparent)
                    .selectable(selected, remember { MutableInteractionSource() }, androidx.compose.foundation.LocalIndication.current, role = Role.Tab) { onDate(day) }
                    .semantics { contentDescription = day.longDay() + (totals?.let { ", ${it.kcal.kcalText()}" } ?: ", nothing logged") }
                    .padding(vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Spacer(Modifier.width(10.dp).height(30.dp).drawBehind {
                    val height = if (totals == null) 2.dp.toPx() else (size.height * (totals.kcal / top).toFloat()).coerceAtLeast(4.dp.toPx())
                    drawRoundRect(accent, Offset(0f, size.height - height), Size(size.width, height), CornerRadius(minOf(3.dp.toPx(), height / 2)))
                })
                Text(day.dayOfWeek.getDisplayName(TextStyle.NARROW, Locale.getDefault()), Modifier.clearAndSetSemantics { },
                    color = if (selected) MaterialTheme.colorScheme.onSurface else OF.muted, style = MaterialTheme.typography.labelMedium,
                    maxLines = 1, overflow = TextOverflow.Clip)
            }
        }
    }
}
