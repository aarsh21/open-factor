package org.openfactor.app

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import java.time.LocalDate

/** A meal on its way into the log. Leaving it logs nothing, and Undo brings it back as it was. */
@Composable
internal fun MealRoute(actions: AppScreenActions, screen: AppScreen.FoodMeal) {
    val ctx = actions.ctx
    val meals = ctx.vm.meals
    val page = rememberFoodPage(ctx)
    val draft by meals.draft.collectAsState()
    val picture by meals.picture.collectAsState()
    var open by rememberSaveable { mutableStateOf<String?>(null) }
    /** The row being swapped, or an empty id for a food to add. */
    var picking by rememberSaveable { mutableStateOf<String?>(null) }
    var adding by rememberSaveable { mutableStateOf<String?>(null) }
    val notes = ctx.foodNotes()
    val state by meals.state.collectAsState()
    val connected = state is AiState.On
    var noting by rememberSaveable { mutableStateOf(false) }
    var connecting by rememberSaveable { mutableStateOf(false) }
    var leaving by remember { mutableStateOf(false) }
    val now = draft
    if (now == null) {
        // Logged, thrown away, or too old to be this meal any more.
        LaunchedEffect(Unit) { meals.opened.join(); if (!leaving && meals.draft.value == null) actions.back() }
        return
    }
    val feel = LocalFeel.current
    var waited by remember { mutableStateOf(false) }
    // Whoever looked away during the wait feels that there is something to look at.
    LaunchedEffect(now.phase) {
        if (waited && now.phase == MealPhase.DONE && now.items.isNotEmpty() && !now.cut) feel.play(Touch.FOUND)
        waited = now.phase == MealPhase.READING
    }
    fun food(): AppScreen.Root = (screen.returnTo as? AppScreen.Root)?.takeIf { it.tab == AppTab.FOOD } ?: AppScreen.Root(AppTab.FOOD)
    fun leave(to: AppScreen) {
        leaving = true
        val kept = meals.finish()
        val typed = to == screen.returnTo && to is AppScreen.FoodSearch
        if (typed) ctx.ui.mealWords = now.words
        actions.go(to)
        // The words are back in the search field. Anything more than that is not to be lost by one touch.
        if (kept != null && (!typed || kept.draft.photo || kept.draft.items.isNotEmpty()))
            ctx.offerUndo("Meal not logged", { meals.draft.value == null }) {
                meals.restore(kept)
                if (meals.draft.value == null) false else { ctx.navigator.navigate(screen); true }
            }
    }
    BackHandler(picking == null) { leave(screen.returnTo) }
    fun search() = leave(AppScreen.FoodSearch(now.day, now.meal, food()))
    fun remove(item: MealItem) {
        open = null
        val before = now.items
        meals.change { it.without(item.id) }
        ctx.offerUndo("${item.name} removed", { meals.draft.value?.id == now.id }) {
            // Back in its own place, with every other change kept.
            meals.change { it.copy(items = (it.items + item).distinctBy { food -> food.id }.sortedBy { food -> before.indexOfFirst { was -> was.id == food.id }.let { at -> if (at < 0) before.size else at } }) }
            true
        }
    }
    fun log() {
        val foods = now.ready
        if (!page.actions.logWithUndo(foods, LocalDate.ofEpochDay(now.day), now.meal)) return
        leaving = true
        meals.finish()
        actions.go(food())
    }
    val swapped = picking
    if (swapped != null) MealFoodPicker(now.items.find { it.id == swapped }, now.photo, now.by, page.log, page.library, page.finder, { picking = null },
        onEstimate = { chosen -> picking = null; meals.change { it.with(chosen) } }) { food ->
        picking = null
        if (swapped.isEmpty()) adding = food.id else meals.change { it.with(it.items.first { item -> item.id == swapped }.choose(food, it.photo)) }
    } else MealScreen(now, picture, connected, notes.all, MealActions(
        back = { leave(screen.returnTo) }, stop = meals::stop, again = { meals.again(always = notes.all) }, note = { if (!connected) connecting = true else noting = true }, connection = { connecting = true }, search = ::search,
        open = { if (it.serving == null) picking = it.id else open = it.id }, add = { picking = "" },
        meal = { meal -> meals.change { it.copy(meal = meal) } }, log = ::log,
    ))
    open?.let { id ->
        val item = now.items.find { it.id == id }
        val amount = item?.serving?.let { it.editable(it.foodId?.let(page.finder::find)) }
        if (item == null || amount == null) open = null
        else FoodAmountSheet(amount, FoodAmountAction("Save", null, {}, { remove(item) }) { chosen ->
            open = null
            meals.change { it.with(item.copy(serving = chosen.serving(), doubtful = false, settled = true)) }
        }, null, { SwapRow(item.options.mapNotNull(page.finder::find), { food -> meals.change { it.with(item.choose(food, it.photo)) } }) { open = null; picking = id } }) { open = null }
    }
    adding?.let { id ->
        val food = page.finder.find(id)
        if (food == null) { if (page.library?.packaged != null) adding = null }
        else FoodAmountSheet(page.finder.usual(food), FoodAmountAction("Add", null, {}, null) { chosen ->
            adding = null
            meals.change { it.with(food.pickedItem(newId(), chosen)) }
        }, null) { adding = null }
    }
    if (noting && connected) FoodNoteSheet(now.words, notes.all, "Read again", { noting = false }) { words, kept ->
        noting = false
        notes.save(kept)
        meals.again(words, kept)
    }
    if (connecting) {
        val before = remember { state }
        ConnectAiPage(meals, notes) {
            connecting = false
            // A new key or model answers the problem; asking again is still a press of its own.
            if (state != before && state is AiState.On) meals.change { it.copy(problem = AiProblem.STOPPED) }
        }
    }
}
