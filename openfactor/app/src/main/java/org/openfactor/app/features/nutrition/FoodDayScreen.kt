package org.openfactor.app

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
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
    /** True once a photo of a meal can be read, too. */
    photos: Boolean, onScan: (Meal) -> Unit,
    onEntry: (FoodEntry) -> Unit,
    onGoals: () -> Unit,
) {
    val day = remember(log.entries, date) { log.day(date) }
    val now = rememberMealNow()
    // On an earlier day the gap is what someone came back to fill.
    val focus = if (date == today) now else Meal.entries.firstOrNull { day.meal(it).isEmpty() } ?: now
    var nutrients by rememberSaveable { mutableStateOf(false) }
    var copying by rememberSaveable { mutableStateOf<Meal?>(null) }
    var naming by rememberSaveable { mutableStateOf<Meal?>(null) }
    val opened = remember { System.currentTimeMillis() }
    LazyColumn(Modifier.fillMaxSize().testTag("Food day"), contentPadding = PaddingValues(bottom = 112.dp)) {
        item { DayHeading(date, today, onDate) }
        item { FoodWeekStrip(log, date, today, onDate) }
        item {
            Column(Modifier.padding(top = 8.dp)) {
                FoodDayHero(day, log.goals, focus, onNutrients = { nutrients = true }, photos, onScan = { onScan(focus) }) { onSearch(focus) }
                if (log.entries.isNotEmpty() && log.goals.kcal == null && log.goals.protein == null)
                    TextButton(onGoals, Modifier.padding(horizontal = 6.dp).padding(top = 8.dp)) { Text("Set a goal") }
            }
        }
        Meal.entries.forEach { meal ->
            item(key = meal.name) {
                MealSection(meal, day.meal(meal), opened, onAdd = { onSearch(meal) }, onEntry = onEntry,
                    onCopyToToday = if (date == today) null else ({
                        val original = day.meal(meal).map { it.serving }
                        val current = original.map(finder::again)
                        if (current == original) actions.logWithUndo(current, today, meal) else copying = meal
                    }),
                    onSave = { naming = meal }, onDelete = { actions.deleteWithUndo(day.meal(meal)) })
            }
        }
    }
    if (nutrients) FoodNutrientSheet(date.dayTitle(today), day.totals, log, date, onGoals = { nutrients = false; onGoals() }) { nutrients = false }
    copying?.let { meal ->
        val current = day.meal(meal).map { finder.again(it.serving) }
        ConfirmDialog("Copy to today?", "With current labels: " + current.joinToString { "${it.name} · ${it.amountNote()}" },
            "Copy · ${current.sumOf { it.nutrients.kcal }.kcalText()}", { copying = null }, {
                if (actions.logWithUndo(current, today, meal)) copying = null
            })
    }
    naming?.let { meal ->
        val items = day.meal(meal).map { it.serving }
        if (items.size !in 1..MAX_SAVED_MEAL_ITEMS) naming = null
        else NameDialog("Save as a meal", items.take(2).joinToString(" and ") { it.name }.take(60), { naming = null }) { name ->
            naming = null
            actions.saveMeal(name.take(MAX_FOOD_NAME), items)
        }
    }
}

/** The day is the page's title. A day further back swaps the gear for the way home. */
@Composable
private fun DayHeading(date: LocalDate, today: LocalDate, onDate: (LocalDate) -> Unit) {
    val settings = LocalOpenSettings.current
    val away = date < today.minusDays(1)
    CompositionLocalProvider(LocalOpenSettings provides settings.takeUnless { away }) {
        PageHeading(date.dayTitle(today), spoken = date.longDay()) {
            if (away) TextButton({ onDate(today) }) { Text("Today") }
            RoundAction(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, "Previous day") { onDate(date.minusDays(1)) }
            if (date < today) RoundAction(Icons.AutoMirrored.Rounded.KeyboardArrowRight, "Next day") { onDate(date.plusDays(1)) }
        }
    }
}

@Composable
private fun MealSection(
    meal: Meal, entries: List<FoodEntry>, opened: Long,
    onAdd: () -> Unit, onEntry: (FoodEntry) -> Unit, onCopyToToday: (() -> Unit)?, onSave: () -> Unit, onDelete: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    Column(Modifier.padding(top = 18.dp).settleSize().testTag("Meal ${meal.label}")) {
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(start = Gutter, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(meal.label, Modifier.semantics { heading() }, style = SectionStyle)
            if (entries.isNotEmpty()) Text(entries.sumOf { it.serving.nutrients.kcal }.kcalText(), Modifier.padding(start = 10.dp),
                color = OF.muted, style = MaterialTheme.typography.bodyLarge)
            Spacer(Modifier.weight(1f))
            if (entries.isNotEmpty()) Box {
                IconButton({ menu = true }) { Icon(Icons.Rounded.MoreVert, "${meal.label} options", tint = OF.muted) }
                DropdownMenu(menu, { menu = false }) {
                    if (onCopyToToday != null) DropdownMenuItem({ Text("Copy to today") }, { menu = false; onCopyToToday() })
                    if (entries.size <= MAX_SAVED_MEAL_ITEMS) DropdownMenuItem({ Text("Save as a meal") }, { menu = false; onSave() })
                    DropdownMenuItem({ Text("Remove all") }, { menu = false; onDelete() })
                }
            }
            IconButton(onAdd) { Icon(Icons.Rounded.Add, "Add to ${meal.label.lowercase()}") }
        }
        entries.forEach { entry -> key(entry.id) { EntryRow(entry, Modifier.arrival(entry.loggedAt > opened)) { onEntry(entry) } } }
    }
}

@Composable
private fun EntryRow(entry: FoodEntry, modifier: Modifier, onClick: () -> Unit) {
    Row(modifier.fillMaxWidth().actionRow(onClick = onClick).heightIn(min = 56.dp).padding(horizontal = Gutter, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(entry.serving.name, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
            Text(entry.serving.amountNote(), color = OF.muted, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Text(entry.serving.kcalShort, Modifier.semantics { contentDescription = entry.serving.nutrients.kcal.kcalText() },
            style = MaterialTheme.typography.bodyLarge)
    }
}
