package org.openfactor.app

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Tab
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.roundToInt
import java.time.LocalDate
import java.time.format.TextStyle
import java.time.temporal.ChronoUnit
import java.util.Locale

/** The day in one number and one ribbon, everything else one tap away, and the page's one loud button. */
@Composable
internal fun FoodDayHero(day: NutritionDay, goals: NutritionGoals, meal: Meal, onNutrients: () -> Unit, photos: Boolean, onScan: () -> Unit, onLog: () -> Unit) {
    val totals = day.totals
    Column {
        Column(Modifier.fillMaxWidth().actionRow(onClick = onNutrients).padding(top = 6.dp, bottom = 14.dp)) {
            Energy(totals, goals.kcal, Modifier.padding(horizontal = Gutter))
            DayRibbon(day, goals.kcal, Modifier.padding(top = 14.dp, bottom = 16.dp))
            Macros(totals, goals, Modifier.padding(horizontal = Gutter))
        }
        Row(Modifier.padding(horizontal = Gutter).padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            PrimaryAction("Log ${meal.label.lowercase()}", onLog, Modifier.weight(1f), icon = Icons.Rounded.Add)
            val press = remember { MutableInteractionSource() }
            IconButton(onScan, Modifier.size(52.dp).pressFeedback(press).clip(CircleShape).background(OF.elevated), interactionSource = press) {
                ScanMark(photos)
            }
        }
    }
}

@Composable
private fun counting(value: Double): Double {
    val motion = LocalAppMotionEnabled.current
    val shown by animateFloatAsState(value.toFloat(), if (motion) tween(AppMotion.Enter, easing = AppMotion.EaseOut) else snap(), label = "day total")
    return shown.toDouble()
}

/** "1,141 left of 2,100". Over a goal is a fact, not a fault: the same colour, and the words stay even. */
private fun against(goal: Int, value: Double, unit: String = "") =
    "${abs(goal - value.roundToInt()).toDouble().wholeNumber()}$unit ${if (value.roundToInt() <= goal) "left of" else "over"} ${goal.toDouble().wholeNumber()}"

private fun spoken(value: Double, unit: String, goal: Int?) = "${value.wholeNumber()} $unit" + (goal?.let { ", goal $it" } ?: "")

@Composable
private fun Energy(totals: NutrientTotals, goal: Int?, modifier: Modifier) {
    val more = totals.unknownIn(Nutrient.KCAL) > 0
    Column(modifier.clearAndSetSemantics { contentDescription = spoken(totals.kcal, "kilocalories", goal) }) {
        BigNumber(counting(totals.kcal).wholeNumber(), "kcal", Modifier.padding(top = 6.dp))
        if (goal != null) Text(against(goal, totals.kcal) + if (more) " +" else "", color = OF.muted, style = MaterialTheme.typography.bodyLarge)
    }
}

/** One line where it fits. A goal beside each number needs more room, so a narrow phone or large type gets two by two. */
@Composable
private fun Macros(totals: NutrientTotals, goals: NutritionGoals, modifier: Modifier) = BoxWithConstraints(modifier.fillMaxWidth()) {
    val shown = listOf(Nutrient.PROTEIN, Nutrient.CARBS, Nutrient.FAT, Nutrient.FIBRE)
    val aimed = shown.count { goals[it] != null }
    // "154/240 g" takes about 88 at the usual text size and "154 g" about 50.
    val needed = ((shown.size - aimed) * 50 + aimed * 88) * LocalDensity.current.fontScale + 36
    val rows = if (aimed > 0 && maxWidth.value < needed) shown.chunked(2) else listOf(shown)
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        rows.forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                row.forEach { Macro(totals, it, goals[it], Modifier.weight(when { rows.size > 1 -> 1f; goals[it] != null -> 1.75f; aimed == 0 && it == Nutrient.PROTEIN -> 1.3f; else -> 1f })) }
            }
        }
    }
}

@Composable
private fun Macro(totals: NutrientTotals, nutrient: Nutrient, goal: Int?, modifier: Modifier) = Figure(
    if (totals.missing(nutrient)) "–" else counting(totals[nutrient]).wholeNumber(), nutrient.label,
    modifier.clearAndSetSemantics { contentDescription = totals.describe(nutrient, goal) },
    (if (goal == null) "" else "/$goal ") + more(totals, nutrient),
) { if (goal != null && !totals.missing(nutrient)) GoalBar(totals[nutrient] / goal, Modifier.padding(top = 8.dp, end = 8.dp)) }

private fun NutrientTotals.describe(nutrient: Nutrient, goal: Int?) = when {
    missing(nutrient) -> "${nutrient.label} not stated" + goal?.let { ", goal $it" }.orEmpty()
    else -> spoken(this[nutrient], "grams of ${nutrient.label.lowercase()}", goal) + if (unknownIn(nutrient) > 0) ", partial total" else ""
}

private fun more(totals: NutrientTotals, nutrient: Nutrient) =
    if (totals.unknownIn(nutrient) > 0 && !totals.missing(nutrient)) "g+" else "g"

/**
 * The day from edge to edge: one stretch per meal, as long as its energy, and what is left of the goal as open
 * track. Past the goal the whole ribbon is filled and a notch marks where the goal was.
 */
@Composable
private fun DayRibbon(day: NutritionDay, goal: Int?, modifier: Modifier) {
    val motion = LocalAppMotionEnabled.current
    val meals = Meal.entries.map { meal ->
        val kcal = day.meal(meal).sumOf { it.serving.nutrients.kcal }
        Triple(meal.label, kcal, animateFloatAsState(kcal.toFloat(), if (motion) tween(AppMotion.Enter, easing = AppMotion.EaseOut) else snap(), label = "meal"))
    }
    val measurer = rememberTextMeasurer()
    val ink = OF.onFood
    val name = MaterialTheme.typography.labelMedium.copy(color = ink)
    val figure = MaterialTheme.typography.titleMedium.copy(color = ink, fontWeight = FontWeight.Bold, fontFeatureSettings = "tnum")
    val track = OF.elevated
    val fill = OF.food
    val page = OF.background
    val height = with(LocalDensity.current) { (16.dp + name.lineHeight.toDp() + figure.lineHeight.toDp()) }
    // Drawn, not laid out: the ribbon grows without measuring anything again.
    Spacer(modifier.fillMaxWidth().height(height).drawBehind {
        drawRect(track)
        val total = meals.sumOf { it.third.value.toDouble() }
        if (total <= 0.0) return@drawBehind
        val scale = size.width / maxOf(total, goal?.toDouble() ?: 0.0).toFloat()
        val gap = 3.dp.toPx()
        val rtl = layoutDirection == LayoutDirection.Rtl
        fun x(from: Float, width: Float) = if (rtl) size.width - from - width else from
        var at = 0f
        meals.forEach { (label, kcal, energy) ->
            val width = energy.value * scale
            if (width <= 0f) return@forEach
            drawRect(fill, Offset(x(at, width), 0f), Size(width, size.height))
            drawRect(page, Offset(x(at + width - gap / 2, gap), 0f), Size(gap, size.height))
            val margin = if (at == 0f) Gutter.toPx() else 10.dp.toPx()
            val top = measurer.measure(label, name, maxLines = 1)
            val bottom = measurer.measure(kcal.wholeNumber(), figure, maxLines = 1)
            fun place(text: TextLayoutResult) = x(at + margin, text.size.width.toFloat())
            // A name that would be cut says nothing, and the meal below has the same words; its number may still fit.
            if (top.size.width + margin + gap <= width) {
                drawText(top, topLeft = Offset(place(top), 8.dp.toPx()))
                drawText(bottom, topLeft = Offset(place(bottom), 8.dp.toPx() + top.size.height))
            } else if (bottom.size.width + margin + gap <= width) drawText(bottom, topLeft = Offset(place(bottom), (size.height - bottom.size.height) / 2))
            at += width
        }
        if (goal != null && total > goal) {
            val notch = goal * scale
            drawRect(page, Offset(x(notch, 2.dp.toPx()), 0f), Size(2.dp.toPx(), 8.dp.toPx()))
            drawRect(page, Offset(x(notch, 2.dp.toPx()), size.height - 8.dp.toPx()), Size(2.dp.toPx(), 8.dp.toPx()))
        }
    })
}

@Composable
internal fun GoalBar(progress: Double, modifier: Modifier = Modifier) {
    val motion = LocalAppMotionEnabled.current
    val filled = animateFloatAsState(progress.toFloat().coerceIn(0f, 1f), if (motion) tween(AppMotion.Enter, easing = AppMotion.EaseOut) else snap(), label = "goal")
    val track = OF.elevated
    val fill = OF.foodMark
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
            val accent = if (selected) OF.foodMark else OF.muted.copy(alpha = .55f)
            Column(
                Modifier.weight(1f).clip(OF.field)
                    .selectable(selected, remember { MutableInteractionSource() }, androidx.compose.foundation.LocalIndication.current, role = Role.Tab) { onDate(day) }
                    .semantics { contentDescription = day.longDay() + (totals?.let { ", ${it.kcal.kcalText()}" } ?: ", nothing logged") }
                    .padding(vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Spacer(Modifier.width(10.dp).height(30.dp).drawBehind {
                    val height = if (totals == null) 2.dp.toPx() else (size.height * (totals.kcal / top).toFloat()).coerceAtLeast(4.dp.toPx())
                    drawRoundRect(accent, Offset(0f, size.height - height), Size(size.width, height), CornerRadius(minOf(3.dp.toPx(), height / 2)))
                })
                Box(Modifier.size(28.dp).background(if (selected) MaterialTheme.colorScheme.primary else Color.Transparent, CircleShape)
                    .clearAndSetSemantics { }, contentAlignment = Alignment.Center) {
                    Text(day.dayOfWeek.getDisplayName(TextStyle.NARROW, Locale.getDefault()),
                        color = if (selected) MaterialTheme.colorScheme.onPrimary else OF.muted, style = MaterialTheme.typography.labelLarge,
                        maxLines = 1, overflow = TextOverflow.Clip)
                }
            }
        }
    }
}

/** What the camera reads for this person: barcodes, and whole plates once a provider is connected. */
@Composable
internal fun ScanMark(photos: Boolean) =
    if (photos) Icon(Icons.Rounded.PhotoCamera, "Photograph a meal or scan a barcode", tint = OF.foodMark) else Icon(ScanIcon, "Scan a barcode", tint = OF.foodMark)
