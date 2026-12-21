package org.openfactor.app

import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalContext
import java.time.LocalDate

/** The shared pieces of every food page. Asking for them is what loads the food list. */
private class FoodPage(val log: NutritionLog, val load: FoodLibraryLoad, val finder: FoodFinder, val actions: FoodActions) {
    val library: FoodLibrary? get() = (load as? FoodLibraryLoad.Ready)?.value
}

@Composable
private fun rememberFoodPage(ctx: AppShellContext): FoodPage {
    val context = LocalContext.current
    LaunchedEffect(Unit) { ctx.vm.foodLibrary.load(context) }
    val load by ctx.vm.foodLibrary.state.collectAsState()
    val log = ctx.data.nutrition
    val finder = remember(log, load) { FoodFinder(log, (load as? FoodLibraryLoad.Ready)?.value) }
    val offerUndo by rememberUpdatedState(ctx.offerUndo)
    val actions = remember(ctx.vm) { FoodActions(ctx.vm.commands) { message, can, undo -> offerUndo(message, can, undo) } }
    return remember(log, load, finder, actions) { FoodPage(log, load, finder, actions) }
}

@Composable
internal fun FoodDayRoute(actions: AppScreenActions, screen: AppScreen.Root) {
    val ctx = actions.ctx
    val page = rememberFoodPage(ctx)
    val today = rememberToday()
    // Null follows the calendar, so a page left open overnight shows the new day.
    var chosen by rememberSaveable { mutableStateOf<Long?>(null) }
    var editing by rememberSaveable { mutableStateOf<String?>(null) }
    val date = chosen?.let(LocalDate::ofEpochDay) ?: today
    fun search(meal: Meal) = actions.go(AppScreen.FoodSearch(date.toEpochDay(), meal, screen))
    FoodDayScreen(page.log, page.finder, today, date, page.actions,
        onDate = { chosen = it.toEpochDay().takeIf { _ -> it != today } },
        onSearch = ::search, onEntry = { editing = it.id }, onGoals = { ctx.ui.foodGoals = true })
    editing?.let { id ->
        val entry = remember(page.log.entries, id) { page.log.entries.find { it.id == id } }
        if (entry == null) editing = null
        else EntrySheet(entry, page, own = { food ->
            editing = null
            actions.go(AppScreen.FoodEditor(food.id, food.recipe != null, screen))
        }) { editing = null }
    }
}

@Composable
private fun EntrySheet(entry: FoodEntry, page: FoodPage, own: (Food) -> Unit, onClose: () -> Unit) {
    var meal by rememberSaveable(entry.id) { mutableStateOf(entry.meal) }
    val current = entry.serving.foodId?.let(page.finder::find)
    val amount = remember(entry.id, current != null) { entry.serving.editable(current) }
    val delete = { onClose(); page.actions.deleteWithUndo(listOf(entry)) }
    fun save(serving: FoodServing) { onClose(); page.actions.update(entry, entry.copy(serving = serving, meal = meal)) }
    if (amount == null) QuickAddSheet(entry.serving, meal, { meal = it }, delete, onClose, ::save)
    else FoodAmountSheet(amount, FoodAmountAction("Save", meal, { meal = it }, delete) { save(it.serving()) },
        current?.let { FoodOwnActions({ _ -> own(it) }) { food -> onClose(); page.actions.deleteFood(food) } }, onClose)
}

@Composable
internal fun AppFoodRoutes(actions: AppScreenActions, screen: AppScreen) {
    when (screen) {
        is AppScreen.FoodSearch -> FoodSearchRoute(actions, screen)
        is AppScreen.FoodEditor -> FoodEditorRoute(actions, screen)
        else -> error("Not a food page")
    }
}

@Composable
private fun FoodSearchRoute(actions: AppScreenActions, screen: AppScreen.FoodSearch) {
    val ctx = actions.ctx
    val page = rememberFoodPage(ctx)
    val today = rememberToday()
    val date = remember(screen.day) { LocalDate.ofEpochDay(screen.day) }
    val focus = remember { FocusRequester() }
    var meal by rememberSaveable { mutableStateOf(screen.meal) }
    var query by rememberSaveable { mutableStateOf("") }
    // Each log of this visit is one line of ids, so Undo takes back exactly one tap.
    var visit by rememberSaveable { mutableStateOf(listOf<String>()) }
    var names by rememberSaveable { mutableStateOf(listOf<String>()) }
    var open by rememberSaveable { mutableStateOf<String?>(null) }
    var openMeal by rememberSaveable { mutableStateOf<String?>(null) }
    var quick by rememberSaveable { mutableStateOf(false) }
    val added = remember(visit, page.log.entries) { visit.lastOrNull()?.split(' ')?.toSet()?.let { ids -> page.log.entries.filter { it.id in ids } }.orEmpty() }

    fun log(servings: List<FoodServing>, name: String) {
        val entries = page.actions.log(servings, date, meal).ifEmpty { return }
        visit = visit + entries.joinToString(" ") { it.id }
        names = names + name
        // Ready for the next dish: dal after roti is the same three taps again.
        query = ""
    }
    fun added(amount: FoodAmount) = log(listOf(amount.serving()), "Added ${amount.food.name}")
    fun editor(id: String, recipe: Boolean, name: String = "") = actions.go(AppScreen.FoodEditor(id, recipe, screen.copy(meal = meal), name))

    LaunchedEffect(Unit) {
        // Coming back from the editor: the new food's amount is the next thing to choose.
        val made = ctx.ui.foodToLog
        if (made.isNotEmpty()) { ctx.ui.foodToLog = ""; open = made }
        else if (open == null && openMeal == null && !quick) focus.requestFocus()
    }
    val callbacks = FoodSearchCallbacks(
        back = actions::back,
        // The day just added to is the answer to "Done", even when this began from another tab.
        done = { actions.go(if (screen.returnTo.tab == AppTab.FOOD) screen.returnTo else AppScreen.Root(AppTab.FOOD)) },
        open = { open = it.id }, add = ::added, addAll = ::log, openMeal = { openMeal = it.id }, quickAdd = { quick = true },
        newFood = { editor("", false, it) }, newRecipe = { editor("", true, it) },
        undo = {
            val last = added
            if (runPersistenceAction { page.actions.remove(last) }) { visit = visit.dropLast(1); names = names.dropLast(1) }
        },
        retry = { ctx.vm.foodLibrary.load(ctx.context) },
    )
    FoodSearchScreen(query, { query = it }, focus, page.log, page.load, page.finder, date, today, meal, { meal = it }, added, names.lastOrNull().orEmpty(), callbacks)
    open?.let { id ->
        val food = page.finder.find(id)
        if (food == null) { if (page.library?.packaged != null) open = null }
        else FoodAmountSheet(page.finder.usual(food), FoodAmountAction("Log", meal, { meal = it }, null) { open = null; added(it) },
            FoodOwnActions({ open = null; editor(it.id, it.recipe != null) }) { open = null; page.actions.deleteFood(it) }) { open = null }
    }
    if (quick) QuickAddSheet(null, meal, { meal = it }, null, { quick = false }) { quick = false; log(listOf(it), "Added ${it.name}") }
    openMeal?.let { id ->
        val saved = page.log.meals.find { it.id == id }
        if (saved == null) openMeal = null
        else SavedMealSheet(saved, { openMeal = null; page.actions.deleteMeal(saved) }, { openMeal = null }) {
            openMeal = null
            log(saved.items.map(page.finder::again), "Added ${saved.name}")
        }
    }
}

@Composable
private fun FoodEditorRoute(actions: AppScreenActions, screen: AppScreen.FoodEditor) {
    val ctx = actions.ctx
    val page = rememberFoodPage(ctx)
    val base = if (screen.foodId.isEmpty()) null else page.finder.find(screen.foodId)
    if (screen.foodId.isNotEmpty() && base == null) {
        // Restored before the food list is back; a food deleted meanwhile has nothing left to edit.
        if (page.library?.packaged != null) LaunchedEffect(Unit) { actions.back() }
        return
    }
    val id = rememberSaveable { base?.takeIf { it.mine }?.id ?: newId() }
    fun save(food: Food) {
        val saved = page.actions.saveFood(food) ?: return
        if (screen.returnTo is AppScreen.FoodSearch) ctx.ui.foodToLog = saved.id
        actions.back()
    }
    if (screen.recipe) RecipeEditor(base, id, screen.name, page.log, page.library, page.finder, actions::back, ::save)
    else FoodLabelEditor(base, id, screen.name, actions::back, ::save)
}
