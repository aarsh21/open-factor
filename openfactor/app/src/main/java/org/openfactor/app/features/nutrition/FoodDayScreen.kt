package org.openfactor.app

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.platform.testTag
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
    /** True once a photo of a meal can be read, too. */
    photos: Boolean, onScan: (Meal) -> Unit,
    onEntry: (FoodEntry) -> Unit,
    onGoals: () -> Unit,
    /** A better goal for today's weight, and what saves it. Null while the present one fits. */
    newGoal: Pair<String, () -> Unit>? = null,
) {
    val day = remember(log.entries, date) { log.day(date) }
    val now = rememberMealNow()
    // On an earlier day the gap is what someone came back to fill.
    val focus = if (date == today) now else Meal.entries.firstOrNull { day.meal(it).isEmpty() } ?: now
    var panel by rememberSaveable(date) { mutableStateOf<DayPanel>(DayPanel.Log) }
    val opened = remember { System.currentTimeMillis() }
    val list = rememberLazyListState()
    val carry = remember(date) { FoodCarry() }
    FoodCarrier(carry, day, list, actions::move) {
        LazyColumn(Modifier.fillMaxSize().testTag("Food day"), list, PaddingValues(bottom = 112.dp), userScrollEnabled = !carry.held) {
            item { DayHeading(date, today, onDate) }
            item { FoodWeekStrip(log, date, today, onDate) }
            item {
                Column(Modifier.padding(top = 8.dp)) {
                    FoodDayHero(day, log.goals, focus, onNutrients = { panel = DayPanel.Nutrients }, photos, onScan = { onScan(focus) }) { onSearch(focus) }
                    if (log.entries.isNotEmpty() && log.goals == NutritionGoals())
                        TextButton(onGoals, Modifier.padding(horizontal = 6.dp).padding(top = 8.dp)) { Text("Set a goal") }
                    newGoal?.let { (what, set) -> TextButton(set, Modifier.padding(horizontal = 6.dp).padding(top = 8.dp)) { Text(what) } }
                }
            }
            Meal.entries.forEach { meal ->
                item(key = meal.name) {
                    MealSection(meal, day.meal(meal), opened, carry, onMove = { entry, to -> actions.move(entry, to) }, onAdd = { onSearch(meal) }, onEntry = onEntry,
                        onCopyToToday = if (date == today) null else ({
                            val original = day.meal(meal).map { it.serving }
                            val current = original.map(finder::again)
                            if (current == original) actions.logWithUndo(current, today, meal) else panel = DayPanel.Copy(meal)
                        }),
                        onSave = { panel = DayPanel.Name(meal) }, onDelete = { actions.deleteWithUndo(day.meal(meal)) })
                }
            }
            if (day.entries.isNotEmpty()) item {
                TextButton({ panel = DayPanel.Share }, Modifier.padding(start = 6.dp, top = 12.dp)) {
                    Icon(Icons.Rounded.Share, null, Modifier.size(18.dp), tint = OF.foodMark)
                    Spacer(Modifier.width(8.dp))
                    Text("Share day", color = MaterialTheme.colorScheme.onSurface)
                }
            }
        }
    }
    if (panel == DayPanel.Share) {
        if (day.entries.isEmpty()) LaunchedEffect(Unit) { panel = DayPanel.Log }
        else ShareFoodPage(day) { panel = DayPanel.Log }
    }
    if (panel == DayPanel.Nutrients) FoodNutrientSheet(date.dayTitle(today), day.totals, log, date, onGoals = { panel = DayPanel.Log; onGoals() }) { panel = DayPanel.Log }
    (panel as? DayPanel.Copy)?.meal?.let { meal ->
        val current = day.meal(meal).map { finder.again(it.serving) }
        ConfirmDialog("Copy to today?", "With current labels: " + current.joinToString { "${it.name} · ${it.amountNote()}" },
            "Copy · ${current.sumOf { it.nutrients.kcal }.kcalText()}", { panel = DayPanel.Log }, {
                if (actions.logWithUndo(current, today, meal)) panel = DayPanel.Log
            })
    }
    (panel as? DayPanel.Name)?.meal?.let { meal ->
        val items = day.meal(meal).map { it.serving }
        if (items.size !in 1..MAX_SAVED_MEAL_ITEMS) panel = DayPanel.Log
        else NameDialog("Save as a meal", items.take(2).joinToString(" and ") { it.name }.take(60), { panel = DayPanel.Log }) { name ->
            if (actions.saveMeal(name.take(MAX_FOOD_NAME), items)) panel = DayPanel.Log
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
    meal: Meal, entries: List<FoodEntry>, opened: Long, carry: FoodCarry, onMove: (FoodEntry, Meal) -> Unit,
    onAdd: () -> Unit, onEntry: (FoodEntry) -> Unit, onCopyToToday: (() -> Unit)?, onSave: () -> Unit, onDelete: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    val flood = carry.flood(meal)
    val ink = if (carry.over == meal) OF.onFood else MaterialTheme.colorScheme.onSurface
    Column(Modifier.receives(carry, meal).padding(top = 18.dp).settleSize().testTag("Meal ${meal.label}")) {
        Row(Modifier.fillMaxWidth().drawBehind { drawRect(flood.value) }.heightIn(min = 48.dp).padding(start = Gutter, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(meal.label, Modifier.semantics { heading() }, color = ink, style = SectionStyle)
            if (entries.isNotEmpty()) Text(entries.sumOf { it.serving.nutrients.kcal }.kcalText(), Modifier.padding(start = 10.dp),
                color = if (carry.over == meal) OF.onFood else OF.muted, style = MaterialTheme.typography.bodyLarge)
            Spacer(Modifier.weight(1f))
            if (entries.isNotEmpty()) Box {
                IconButton({ menu = true }) { Icon(Icons.Rounded.MoreVert, "${meal.label} options", tint = if (carry.over == meal) OF.onFood else OF.muted) }
                DropdownMenu(menu, { menu = false }) {
                    if (onCopyToToday != null) DropdownMenuItem({ Text("Copy to today") }, { menu = false; onCopyToToday() })
                    if (entries.size <= MAX_SAVED_MEAL_ITEMS) DropdownMenuItem({ Text("Save as a meal") }, { menu = false; onSave() })
                    DropdownMenuItem({ Text("Remove all") }, { menu = false; onDelete() })
                }
            }
            IconButton(onAdd) { Icon(Icons.Rounded.Add, "Add to ${meal.label.lowercase()}", tint = ink) }
        }
        entries.forEach { entry -> key(entry.id) { EntryLine(entry, Modifier.arrival(entry.loggedAt > opened).carried(carry, entry) { onMove(entry, it) }.actionRow { if (carry.entry == null) onEntry(entry) }) } }
    }
}

@Composable
internal fun EntryLine(entry: FoodEntry, modifier: Modifier = Modifier, /** While it is held over another meal, whose name it covers. */ to: Meal? = null) {
    Row(modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = Gutter, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(entry.serving.name, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
            Text(if (to == null) entry.serving.amountNote() else "To ${to.label.lowercase()}", color = if (to == null) OF.muted else MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Text(entry.serving.kcalShort, Modifier.semantics { contentDescription = entry.serving.nutrients.kcal.kcalText() },
            style = MaterialTheme.typography.bodyLarge)
    }
}

private sealed interface DayPanel : java.io.Serializable {
    data object Log : DayPanel
    data object Nutrients : DayPanel
    data object Share : DayPanel
    data class Name(val meal: Meal) : DayPanel
    data class Copy(val meal: Meal) : DayPanel
}
