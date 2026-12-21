package org.openfactor.app

import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.time.LocalDate

/** "How am I doing today?" first, the next thing to log second, and the day itself below. */
@Composable
internal fun FoodDayScreen(
    log: NutritionLog,
    finder: FoodFinder,
    today: LocalDate,
    date: LocalDate,
    actions: FoodActions,
    onDate: (LocalDate) -> Unit,
    onSearch: (Meal) -> Unit,
    onEntry: (FoodEntry) -> Unit,
    onGoals: () -> Unit,
) {
    val day = remember(log.entries, date) { log.day(date) }
    val now = rememberMealNow()
    // On an earlier day the gap is what someone came back to fill.
    val focus = if (date == today) now else Meal.entries.firstOrNull { day.meal(it).isEmpty() } ?: now
    val usuals = remember(log, finder, focus, date) { log.usuals(focus, date, 5) }
    val earlier = remember(log.entries, focus, date) { log.earlierMeal(focus, date) }
    var nutrients by rememberSaveable { mutableStateOf(false) }
    var naming by rememberSaveable { mutableStateOf<Meal?>(null) }
    val opened = remember { System.currentTimeMillis() }
    LazyColumn(Modifier.fillMaxSize().testTag("Food day"), contentPadding = PaddingValues(bottom = 112.dp)) {
        item { PageHeading("Food", actions = { RoundAction(Icons.Rounded.Flag, "Food goals", onGoals) }) }
        item { DayHeader(date, today, onDate) }
        item { FoodWeekStrip(log, date, today, onDate) }
        item {
            Column(Modifier.padding(horizontal = 18.dp).padding(top = 14.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                FoodDayHero(day.totals, log.goals, focus, onNutrients = { nutrients = true }) { onSearch(focus) }
                if (usuals.isNotEmpty() || earlier != null) Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (usuals.isNotEmpty()) Eyebrow("USUAL AT ${focus.label.uppercase()}")
                    if (usuals.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        usuals.forEach { serving -> UsualChip(serving) { actions.logWithUndo(listOf(finder.again(serving)), date, focus) } }
                    }
                    earlier?.let { meal ->
                        QuietAction("Same as ${meal.date.dayTitle(date).inSentence()} · ${meal.kcal.kcalText()}", Icons.Rounded.Replay,
                            { actions.logWithUndo(meal.servings.map(finder::again), date, focus) }, Modifier.fillMaxWidth())
                    }
                }
                if (log.entries.isEmpty()) Text(
                    "Search the way you say it: arhar, toor or अरहर. Amounts are in katori, roti and glass, or grams if you weigh. Everything works offline.",
                    color = OF.muted, style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
        Meal.entries.forEach { meal ->
            item(key = meal.name) {
                MealSection(meal, day.meal(meal), opened, onAdd = { onSearch(meal) }, onEntry = onEntry,
                    onCopyToToday = if (date == today) null else ({ actions.logWithUndo(day.meal(meal).map { finder.again(it.serving) }, today, meal) }),
                    onSave = { naming = meal }, onDelete = { actions.deleteWithUndo(day.meal(meal)) })
            }
        }
    }
    if (nutrients) FoodNutrientSheet(date.dayTitle(today), day.totals, log, date, onGoals = { nutrients = false; onGoals() }) { nutrients = false }
    naming?.let { meal ->
        val items = day.meal(meal).map { it.serving }
        if (items.isEmpty()) naming = null
        else NameDialog("Save as a meal", items.take(2).joinToString(" and ") { it.name }.take(60), { naming = null }) { name ->
            naming = null
            actions.saveMeal(name.take(MAX_FOOD_NAME), items)
        }
    }
}

@Composable
private fun DayHeader(date: LocalDate, today: LocalDate, onDate: (LocalDate) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton({ onDate(date.minusDays(1)) }) { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, "Previous day") }
        Text(date.dayTitle(today), Modifier.semantics { heading(); contentDescription = date.longDay() }, style = MaterialTheme.typography.titleLarge)
        if (date < today) IconButton({ onDate(date.plusDays(1)) }) { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, "Next day") }
        Spacer(Modifier.weight(1f))
        if (date < today.minusDays(1)) TextButton({ onDate(today) }, Modifier.padding(end = 6.dp)) { Text("Today", color = OF.muted) }
    }
}

/** One tap, one log: the plus says what the tap does. */
@Composable
private fun UsualChip(serving: FoodServing, onClick: () -> Unit) {
    val press = remember { MutableInteractionSource() }
    val label = listOf(serving.name, serving.amountLabel()).joinToString(", ")
    Row(
        Modifier.heightIn(min = 48.dp).pressFeedback(press).clip(OF.action).background(OF.card).hairline(OF.action)
            .clickable(press, LocalIndication.current, role = Role.Button, onClick = onClick)
            .semantics(mergeDescendants = true) { contentDescription = "Log $label" }
            .padding(start = 12.dp, end = 16.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(Icons.Rounded.Add, null, Modifier.size(18.dp), tint = OF.accent)
        Column(Modifier.padding(vertical = 6.dp)) {
            Text(serving.name, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(serving.amountLabel(), style = MaterialTheme.typography.labelSmall, color = OF.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}


@Composable
private fun MealSection(
    meal: Meal, entries: List<FoodEntry>, opened: Long,
    onAdd: () -> Unit, onEntry: (FoodEntry) -> Unit, onCopyToToday: (() -> Unit)?, onSave: () -> Unit, onDelete: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    Column(Modifier.padding(horizontal = 18.dp).padding(top = 20.dp).settleSize().testTag("Meal ${meal.label}")) {
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(meal.label, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
            if (entries.isNotEmpty()) Text(entries.sumOf { it.serving.nutrients.kcal }.kcalText(), Modifier.padding(start = 10.dp),
                color = OF.muted, style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.weight(1f))
            if (entries.isNotEmpty()) Box {
                IconButton({ menu = true }) { Icon(Icons.Rounded.MoreVert, "${meal.label} options", tint = OF.muted) }
                DropdownMenu(menu, { menu = false }) {
                    if (onCopyToToday != null) DropdownMenuItem({ Text("Copy to today") }, { menu = false; onCopyToToday() })
                    DropdownMenuItem({ Text("Save as a meal") }, { menu = false; onSave() })
                    DropdownMenuItem({ Text("Remove all") }, { menu = false; onDelete() })
                }
            }
            IconButton(onAdd) { Icon(Icons.Rounded.Add, "Add to ${meal.label.lowercase()}") }
        }
        if (entries.isNotEmpty()) Column(Modifier.fillMaxWidth().clip(OF.shape).background(OF.card).hairline()) {
            entries.forEachIndexed { index, entry ->
                key(entry.id) {
                    if (index > 0) HorizontalDivider(Modifier.padding(start = 16.dp), .5.dp, OF.line)
                    EntryRow(entry, Modifier.arrival(entry.loggedAt > opened)) { onEntry(entry) }
                }
            }
        }
    }
}

@Composable
private fun EntryRow(entry: FoodEntry, modifier: Modifier, onClick: () -> Unit) {
    Row(modifier.fillMaxWidth().actionRow(onClick = onClick).heightIn(min = 60.dp).padding(horizontal = 16.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(entry.serving.name, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
            Text(entry.serving.amountLabel(), color = OF.muted, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Text(entry.serving.kcalShort, Modifier.semantics { contentDescription = entry.serving.nutrients.kcal.kcalText() },
            style = MaterialTheme.typography.bodyLarge)
    }
}
