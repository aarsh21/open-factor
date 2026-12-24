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
    var panel by rememberSaveable { mutableStateOf<MealPanel>(MealPanel.Review) }
    fun review() { panel = MealPanel.Review }
    val notes = ctx.foodNotes()
    val state by meals.state.collectAsState()
    val connected = state is AiState.On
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
        if (waited && now.review == MealReview.COMPLETE) feel.play(Touch.FOUND)
        waited = now.phase == MealPhase.READING
    }
    fun food(): AppScreen.Root = (screen.returnTo as? AppScreen.Root)?.takeIf { it.tab == AppTab.FOOD } ?: AppScreen.Root(AppTab.FOOD)
    fun leave(to: AppScreen) {
        if (leaving || meals.draft.value?.id != now.id) return
        leaving = true
        val kept = meals.finish()
        val typed = to == screen.returnTo && to is AppScreen.FoodSearch
        if (typed) ctx.ui.mealWords = now.words
        actions.go(to)
        // The words are back in the search field. Anything more than that is not to be lost by one touch.
        if (kept != null && (!typed || kept.draft.photo || kept.draft.items.isNotEmpty()))
            ctx.offerUndo("Meal not logged", { meals.canRestore(kept) }) {
                if (meals.restore(kept)) ctx.navigator.navigate(screen)
                true
            }
    }
    BackHandler(panel == MealPanel.Review) { leave(screen.returnTo) }
    fun search() = leave(AppScreen.FoodSearch(now.day, now.meal, food()))
    fun remove(item: MealItem) {
        review()
        val before = now.items
        meals.change { it.without(item.id) }
        ctx.offerUndo("${item.name} removed", { meals.draft.value?.id == now.id }) {
            // Back in its own place, with every other change kept.
            meals.change { it.copy(items = (it.items + item).distinctBy { food -> food.id }.sortedBy { food -> before.indexOfFirst { was -> was.id == food.id }.let { at -> if (at < 0) before.size else at } }) }
            true
        }
    }
    fun log() {
        if (leaving || meals.draft.value != now || !now.canLog) return
        val foods = now.ready
        if (!page.actions.logWithUndo(foods, LocalDate.ofEpochDay(now.day), now.meal)) return
        leaving = true
        meals.finish()
        actions.go(food())
    }
    val picker = panel as? MealPanel.Pick
    if (picker != null) MealFoodPicker(now.items.find { it.id == picker.replace }, now.photo, now.by, page.log, page.library, page.finder, { review() },
        onEstimate = { chosen -> review(); meals.change { it.with(chosen) } }) { food ->
        review()
        if (picker.replace == null) panel = MealPanel.Add(food.id)
        else meals.change { draft ->
            draft.items.find { it.id == picker.replace }?.let { draft.with(it.choose(food, draft.photo)) } ?: draft
        }
    } else MealScreen(now, picture, connected, notes.all, MealActions(
        back = { leave(screen.returnTo) }, stop = meals::stop, again = { meals.again(always = notes.all) }, note = { panel = if (connected) MealPanel.Note else MealPanel.Connect }, connection = { panel = MealPanel.Connect }, search = ::search,
        open = { if (it.serving == null) panel = MealPanel.Pick(it.id) else panel = MealPanel.Edit(it.id) }, add = { panel = MealPanel.Pick() },
        meal = { meal -> meals.change { it.copy(meal = meal) } }, log = ::log,
    ))
    (panel as? MealPanel.Edit)?.id?.let { id ->
        val item = now.items.find { it.id == id }
        val amount = item?.serving?.let { it.editable(it.foodId?.let(page.finder::find)) }
        if (item == null || amount == null) review()
        else FoodAmountSheet(amount, FoodAmountAction("Save", null, {}, { remove(item) }) { chosen ->
            review()
            meals.change { it.with(item.copy(serving = chosen.serving(), doubtful = false, settled = true)) }
        }, null, { SwapRow(item.options.mapNotNull(page.finder::find), { food -> meals.change { it.with(item.choose(food, it.photo)) } }) { panel = MealPanel.Pick(id) } }) { review() }
    }
    (panel as? MealPanel.Add)?.id?.let { id ->
        val food = page.finder.find(id)
        if (food == null) { if (page.load.settled) review() }
        else FoodAmountSheet(page.finder.usual(food), FoodAmountAction("Add", null, {}, null) { chosen ->
            review()
            meals.change { it.with(food.pickedItem(newId(), chosen)) }
        }, null) { review() }
    }
    if (panel == MealPanel.Note && connected) FoodNoteSheet(now.words, notes.all, "Read again", { review() }) { words, kept ->
        review()
        notes.save(kept)
        meals.again(words, kept)
    }
    if (panel == MealPanel.Connect) {
        val before = remember { state }
        ConnectAiPage(meals, notes) {
            review()
            // A new key or model answers the problem; asking again is still a press of its own.
            if (state != before && state is AiState.On) meals.change { it.copy(problem = AiProblem.STOPPED) }
        }
    }
}

private sealed interface MealPanel : java.io.Serializable {
    data object Review : MealPanel
    data object Note : MealPanel
    data object Connect : MealPanel
    data class Edit(val id: String) : MealPanel
    data class Pick(val replace: String? = null) : MealPanel
    data class Add(val id: String) : MealPanel
}
