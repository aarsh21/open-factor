package org.openfactor.app

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Notes
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.SoupKitchen
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate

internal class FoodResults(val query: String, val mine: List<Food>, val everyday: List<Food>, val packaged: List<Food>) {
    val isEmpty: Boolean get() = mine.isEmpty() && everyday.isEmpty() && packaged.isEmpty()
}

/** Earlier results stay until the new ones are ready: typing never flashes an empty list. */
@Composable
internal fun rememberFoodResults(query: String, log: NutritionLog, library: FoodLibrary?, finder: FoodFinder): FoodResults? {
    // Years of entries and every own food are read for these, which must not hold up the page or a letter being typed.
    val familiar by produceState<Map<String, Int>?>(null, log.entries) { value = withContext(Dispatchers.Default) { log.familiarity() } }
    val mine by produceState<FoodSearchIndex?>(null, log.foods, library?.words) { value = library?.let { withContext(Dispatchers.Default) { FoodSearchIndex(log.foods, it.words) } } }
    val results = remember { mutableStateOf<FoodResults?>(null) }
    LaunchedEffect(query, mine, library, familiar) {
        val text = query.trim()
        val own = mine
        val eaten = familiar
        results.value = if (text.isEmpty() || library == null || own == null || eaten == null) null
            else withContext(Dispatchers.Default) { foodResults(text, own, library, finder, eaten) }
    }
    return results.value.takeIf { query.isNotBlank() }
}

/** Null while packets are still being read and nothing else matches: "not in the app" is only said once every pack was asked. */
internal fun foodResults(text: String, mine: FoodSearchIndex, library: FoodLibrary, finder: FoodFinder, familiar: Map<String, Int>): FoodResults? {
    val barcode = Barcode.digits(text)
    val found = if (barcode != null) {
        val pack = listOfNotNull(finder.withBarcode(barcode))
        FoodResults(text, pack.filter { it.mine }, emptyList(), pack.filterNot { it.mine })
    } else FoodResults(text, mine.search(text, familiar, 8), library.everyday(text, familiar, 40), library.packaged(text, familiar, 25))
    return found.takeUnless { it.isEmpty && library.packaged == null }
}

/**
 * Opens the list at the best match whenever [answer] changes. A list otherwise holds on to the row it was showing,
 * and a better match that arrives above that row would stay out of sight.
 */
@Composable
internal fun StartAtTop(list: LazyListState, answer: Any?) = DisposableEffect(list, answer) {
    list.requestScrollToItem(0)
    onDispose { }
}

private val SearchShape = androidx.compose.foundation.shape.RoundedCornerShape(28.dp)

/** What one visit to the search page can do; the page itself owns no data. */
internal class FoodSearchCallbacks(
    val back: () -> Unit,
    val done: () -> Unit,
    val open: (Food) -> Unit,
    val add: (FoodAmount) -> Boolean,
    val addAll: (List<FoodServing>, String) -> Boolean,
    val openMeal: (SavedMeal) -> Unit,
    val quickAdd: () -> Unit,
    val newFood: (String) -> Unit,
    val scan: () -> Unit,
    val newRecipe: (String) -> Unit,
    val undo: () -> Unit,
    val retry: () -> Unit,
    /** Who reads a whole meal, or null while nobody does. */
    val reader: String?,
    val readMeal: ((String) -> Unit)?,
    /** A meal that was read but neither logged nor thrown away, because the app was closed on it. */
    val unlogged: MealDraft?,
    val openUnlogged: () -> Unit,
)

@Composable
internal fun FoodSearchScreen(
    query: String, onQuery: (String) -> Unit, focus: FocusRequester,
    log: NutritionLog, load: FoodLibraryLoad, finder: FoodFinder,
    date: LocalDate, today: LocalDate, meal: Meal, onMeal: (Meal) -> Unit,
    /** What was logged during this visit, newest last. */
    added: List<FoodEntry>, addedName: String, on: FoodSearchCallbacks,
) {
    val library = load.library
    val results = rememberFoodResults(query, log, library, finder)
    val list = rememberLazyListState()
    val keyboard = LocalSoftwareKeyboardController.current
    // Suggestions arrive above whatever was first too, once the food list is read.
    StartAtTop(list, results?.query to (library == null))
    // Reading the list means the keyboard has done its job.
    LaunchedEffect(list) { list.interactionSource.interactions.collect { if (it is DragInteraction.Start) keyboard?.hide() } }
    Column(Modifier.fillMaxSize().imePadding()) {
        val meant = on.reader != null && readsAsMeal(query)
        FoodSearchField(query, onQuery, focus, on.back, on.scan, if (on.reader != null) "Search, or write the whole meal" else "Search foods", on.reader != null, on.readMeal.takeIf { meant })
        Row(Modifier.padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(if (date == today) "Add to" else "Add to ${date.dayTitle(today).inSentence()},", color = OF.muted, style = MaterialTheme.typography.bodyMedium)
            MealMenu(meal, onMeal)
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth().testTag("Food results"), list, contentPadding = PaddingValues(bottom = 24.dp)) {
            // It needs no food list to be offered, and what the list finds goes under it.
            if (meant) item(key = "meal") { ReadMeal(query, on) }
            if (load is FoodLibraryLoad.Failed) item {
                EmptyContent(if (library == null) "The food list didn’t load" else "Packaged foods didn’t load",
                    "Your log is safe. Try reading the list again.", "Try again", on.retry, modifier = Modifier.padding(horizontal = 18.dp))
            }
            when {
                query.isBlank() -> {
                    on.unlogged?.let { item(key = "unlogged") { UnloggedRow(it, on.openUnlogged) } }
                    startingPoints(log, finder, date, meal, on)
                }
                results != null && results.isEmpty -> if (!meant) item { NoFoodFound(results.query, on) }
                results != null -> {
                    if (Barcode.digits(results.query)?.let(Barcode::isShopOwn) == true)
                        item { FoodListTitle("This is the shop’s own label") }
                    foodSection("Your foods", results.mine, finder, on)
                    foodSection(if (results.mine.isEmpty()) "" else "Foods", results.everyday, finder, on)
                    foodSection("Packaged", results.packaged, finder, on)
                    item(key = "create") { CreateRows(results.query, on) }
                }
            }
        }
        VisitTray(added, addedName, meal, log, date, on.undo, on.done)
    }
}

@Composable
internal fun FoodSearchField(query: String, onQuery: (String) -> Unit, focus: FocusRequester, onBack: () -> Unit, onScan: (() -> Unit)? = null, placeholder: String = "Search foods",
    /** Room for a sentence, and what the keyboard's own button does with one. */
    long: Boolean = false, onRead: ((String) -> Unit)? = null) {
    val keyboard = LocalSoftwareKeyboardController.current
    Row(Modifier.fillMaxWidth().padding(start = 6.dp, end = 18.dp, top = 10.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
        OutlinedTextField(
            query, { onQuery(it.replace('\n', ' ')) }, Modifier.weight(1f).focusRequester(focus).semantics { contentDescription = placeholder },
            placeholder = { Text(placeholder, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            trailingIcon = {
                if (query.isNotEmpty()) IconButton({ onQuery("") }) { Icon(Icons.Rounded.Close, "Clear search") }
                else if (onScan != null) IconButton(onScan) { ScanMark(long) }
            },
            singleLine = !long, maxLines = if (long) 4 else 1, shape = SearchShape, colors = searchFieldColors(),
            keyboardOptions = KeyboardOptions(imeAction = if (onRead != null) ImeAction.Go else ImeAction.Search),
            keyboardActions = KeyboardActions { keyboard?.hide(); onRead?.invoke(query) },
        )
    }
}

@Composable
internal fun MealMenu(meal: Meal, onMeal: (Meal) -> Unit, modifier: Modifier = Modifier) {
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        TextButton({ open = true }, contentPadding = PaddingValues(horizontal = 8.dp)) {
            Text(meal.label.lowercase(), color = MaterialTheme.colorScheme.onSurface)
            Icon(ExpandMoreIcon, "Change meal", tint = OF.muted)
        }
        DropdownMenu(open, { open = false }) {
            Meal.entries.forEach { choice ->
                DropdownMenuItem({ Text(choice.label) }, { open = false; onMeal(choice) },
                    trailingIcon = if (choice == meal) ({ Icon(CheckIcon, "Selected") }) else null)
            }
        }
    }
}

private fun LazyListScope.startingPoints(log: NutritionLog, finder: FoodFinder, date: LocalDate, meal: Meal, on: FoodSearchCallbacks) {
    val earlier = log.earlierMeal(meal, date)?.let { it.copy(servings = it.servings.map(finder::again)) }
    if (earlier != null) item(key = "earlier") {
        FoodActionRow(Icons.Rounded.Replay, "Same as ${earlier.date.dayTitle(date).inSentence()}",
            earlier.servings.joinToString { it.name } + " · " + earlier.kcal.kcalText()) { on.addAll(earlier.servings, "${meal.label} copied") }
    }
    val recent = log.recent(8)
    if (recent.isNotEmpty()) {
        item(key = "recent title") { FoodListTitle("Recent") }
        items(recent, key = { "recent " + it.key }) { serving ->
            val food = serving.foodId?.let(finder::find)
            if (food != null) FoodRow(food, food.usualAmount(serving), { on.open(food) }) { on.add(food.usualAmount(serving)) }
            else ServingRow(serving) { on.addAll(listOf(serving), "Added ${serving.name}") }
        }
    }
    if (log.meals.isNotEmpty()) {
        item(key = "meals title") { FoodListTitle("Saved meals") }
        items(log.meals.sortedByDescending { it.updatedAt }, key = { "meal " + it.id }) { saved ->
            val current = finder.current(saved)
            SavedMealRow(current, { on.openMeal(current) }) { on.addAll(current.items, "Added ${current.name}") }
        }
    }
    val shown = recent.mapNotNullTo(HashSet()) { it.foodId }
    // Someone new sees dinner on the page before typing a letter; what they log soon replaces it.
    val common = if (recent.size >= 5) emptyList() else FoodCatalog.common(meal).filterNot { it in shown }.mapNotNull(finder::find).take(10 - recent.size)
    if (common.isNotEmpty()) {
        item(key = "common title") { FoodListTitle("Common for ${meal.label.lowercase()}") }
        items(common, key = { "common " + it.id }) { food -> finder.usual(food).let { amount -> FoodRow(food, amount, { on.open(food) }) { on.add(amount) } } }
    }
    val mine = log.foods.filterNot { it.id in shown }.sortedByDescending { it.updatedAt }
    if (mine.isNotEmpty()) {
        item(key = "mine title") { FoodListTitle("Your foods") }
        items(mine.take(30), key = { "mine " + it.id }) { food -> finder.usual(food).let { amount -> FoodRow(food, amount, { on.open(food) }) { on.add(amount) } } }
    }
    item(key = "create title") { FoodListTitle("Add your own") }
    item(key = "create") { CreateRows("", on) }
}

private fun LazyListScope.foodSection(title: String, foods: List<Food>, finder: FoodFinder, on: FoodSearchCallbacks) {
    if (foods.isEmpty()) return
    if (title.isNotEmpty()) item(key = title) { FoodListTitle(title) }
    items(foods, key = { it.id }, contentType = { "food" }) { food ->
        val amount = remember(food, finder) { finder.usual(food) }
        FoodRow(food, amount, { on.open(food) }) { on.add(amount) }
    }
}

/** A sentence is read as one meal. */
@Composable
private fun ReadMeal(query: String, on: FoodSearchCallbacks) =
    PrimaryAction("Read this meal", { on.readMeal?.invoke(query) }, Modifier.padding(horizontal = 18.dp).padding(top = 14.dp, bottom = 10.dp))

/** For one food that nothing was found for, or for someone who has not connected anyone yet. */
@Composable
private fun ReadMealRow(query: String, on: FoodSearchCallbacks) =
    FoodActionRow(Icons.AutoMirrored.Rounded.Notes, "Read it with AI", "") { on.readMeal?.invoke(query) }

@Composable
private fun UnloggedRow(draft: MealDraft, onOpen: () -> Unit) =
    FoodActionRow(Icons.Rounded.Replay, "Not logged yet", draft.words.ifEmpty { if (draft.items.isEmpty()) "Your photo" else draft.items.joinToString { it.serving?.name ?: it.guess.name } }, onOpen)

@Composable
private fun CreateRows(query: String, on: FoodSearchCallbacks) {
    Column {
        FoodActionRow(Icons.Rounded.Bolt, "Quick add", "Just the calories, when that’s all you know", on.quickAdd)
        FoodActionRow(Icons.Rounded.EditNote, if (query.isEmpty()) "New food" else if (Barcode.digits(query) != null) "New food with this barcode" else "New food “${query.take(30)}”", "From a label, per 100 g or per serving") { on.newFood(query) }
        FoodActionRow(Icons.Rounded.SoupKitchen, "New recipe", "Your ingredients, your oil, your servings") { on.newRecipe(query) }
    }
}

@Composable
private fun NoFoodFound(query: String, on: FoodSearchCallbacks) {
    Column {
        val barcode = Barcode.digits(query)
        if (barcode != null && Barcode.isShopOwn(barcode)) {
            Text("This is the shop’s own label", Modifier.padding(18.dp), style = MaterialTheme.typography.titleMedium)
            Text("Search by name instead", Modifier.padding(horizontal = 18.dp), color = OF.muted)
            return@Column
        }
        Text(if (barcode == null) "Nothing called “$query”" else "This barcode isn’t in the app yet", Modifier.padding(horizontal = 18.dp).padding(top = 20.dp).semantics { heading() }, style = MaterialTheme.typography.titleMedium)
        Text(if (barcode == null) "Try another name for it, or add it yourself." else "Add the food from its label and the barcode is saved with it.", Modifier.padding(horizontal = 18.dp).padding(top = 4.dp, bottom = 12.dp), color = OF.muted)
        if (on.readMeal != null && barcode == null && (on.reader != null || readsAsMeal(query))) ReadMealRow(query, on)
        CreateRows(query, on)
    }
}

/** Rises once something is logged and stays: several dishes make one meal, and Undo is right beside them. */
@Composable
private fun VisitTray(added: List<FoodEntry>, name: String, meal: Meal, log: NutritionLog, date: LocalDate, onUndo: () -> Unit, onDone: () -> Unit) {
    val motion = LocalAppMotionEnabled.current
    AnimatedVisibility(
        added.isNotEmpty(),
        enter = if (motion) slideInVertically(tween(AppMotion.Step, easing = AppMotion.EaseOut)) { it / 2 } + fadeIn(tween(AppMotion.State)) else EnterTransition.None,
        exit = ExitTransition.None, label = "logged this visit",
    ) {
        val total = remember(log.entries, date, meal) { log.entries.filter { it.date == date && it.meal == meal }.sumOf { it.serving.nutrients.kcal } }
        Row(Modifier.fillMaxWidth().background(OF.top).padding(start = 18.dp, end = 12.dp, top = 8.dp, bottom = 8.dp).testTag("Logged tray"),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Column(Modifier.weight(1f).semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }) {
                Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelLarge)
                Text("${meal.label} ${total.kcalText()}", color = OF.muted, style = MaterialTheme.typography.bodySmall, maxLines = 1)
            }
            TextButton(onUndo) { Text("Undo", color = OF.muted) }
            PrimaryAction("Done", onDone, Modifier.width(96.dp))
        }
    }
}
