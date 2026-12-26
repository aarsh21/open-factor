package org.openfactor.app

import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.LocalDate

/** Long enough to see the window close on the pack and feel the answer, short enough to never be waited for. */
private const val FOUND_PAUSE = 260L

/** The shared pieces of every food page. Asking for them is what loads the food list. */
internal class FoodPage(val log: NutritionLog, val load: FoodLibraryLoad, val finder: FoodFinder, val actions: FoodActions) {
    val library: FoodLibrary? get() = load.library
}

@Composable
internal fun rememberFoodPage(ctx: AppShellContext): FoodPage {
    val context = LocalContext.current
    LaunchedEffect(Unit) { ctx.vm.foodLibrary.load(context) }
    val load by ctx.vm.foodLibrary.state.collectAsState()
    val log = ctx.data.nutrition
    val finder = remember(log, load) { FoodFinder(log, load.library) }
    val offerUndo by rememberUpdatedState(ctx.offerUndo)
    val feel = LocalFeel.current
    val actions = remember(ctx.vm, feel) { FoodActions(ctx.vm.commands, feel) { message, can, undo -> offerUndo(message, can, undo) } }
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
    fun search(meal: Meal, scan: Boolean = false) = actions.go(AppScreen.FoodSearch(date.toEpochDay(), meal, screen, scan))
    FoodDayScreen(page.log, page.finder, today, date, page.actions,
        onDate = { chosen = it.toEpochDay().takeIf { _ -> it != today } },
        onSearch = { search(it) }, photos = !ctx.vm.isLarp && ctx.vm.meals.state.collectAsState().value is AiState.On, onScan = { search(it, scan = true) }, onEntry = { editing = it.id }, onGoals = { ctx.ui.overlay = ShellOverlay.GOALS }, newGoal = newGoal(ctx, today))
    editing?.let { id ->
        val entry = remember(page.log.entries, id) { page.log.entries.find { it.id == id } }
        if (entry == null) editing = null
        else EntrySheet(entry, page, own = { food ->
            editing = null
            actions.go(AppScreen.FoodEditor(food.id, food.recipe != null, screen, entry = entry.id))
        }) { editing = null }
    }
}

@Composable
private fun EntrySheet(entry: FoodEntry, page: FoodPage, own: (Food) -> Unit, onClose: () -> Unit) {
    var meal by rememberSaveable(entry.id) { mutableStateOf(entry.meal) }
    val current = entry.serving.foodId?.let(page.finder::find)
    val amount = remember(entry.id, current != null) { entry.serving.editable(current) }
    val delete = { if (page.actions.deleteWithUndo(listOf(entry))) onClose() }
    fun save(serving: FoodServing) { if (page.actions.update(entry, entry.copy(serving = serving, meal = meal))) onClose() }
    if (amount == null) QuickAddSheet(entry.serving, meal, { meal = it }, delete, onClose, ::save)
    else FoodAmountSheet(amount, FoodAmountAction("Save", meal, { meal = it }, delete) { save(it.serving()) },
        current?.let { FoodOwnActions({ _ -> own(it) }) { food -> if (page.actions.deleteFood(food)) onClose() } }, onClose = onClose)
}

@Composable
internal fun AppFoodRoutes(actions: AppScreenActions, screen: AppScreen) {
    when (screen) {
        is AppScreen.FoodSearch -> FoodSearchRoute(actions, screen)
        is AppScreen.FoodEditor -> FoodEditorRoute(actions, screen)
        is AppScreen.FoodMeal -> MealRoute(actions, screen)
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
    var query by rememberSavedText { "" }
    var visit by rememberSaveable { mutableStateOf(listOf<FoodLogTap>()) }
    var panel by rememberSaveable { mutableStateOf<SearchPanel>(if (screen.scan) SearchPanel.Scan(true) else SearchPanel.Listing) }
    val scan = panel as? SearchPanel.Scan
    val meals = if (ctx.vm.isLarp) null else ctx.vm.meals
    val reader = (meals?.state?.collectAsState()?.value as? AiState.On)?.connection
    val unlogged = meals?.draft?.collectAsState()?.value
    val notes = ctx.foodNotes()
    var note by rememberSavedText { "" }
    /** Straight from the day, Back goes back to the day; otherwise to this search with its words still in it. */
    fun read(words: String, photo: ByteArray?) {
        meals?.read(date.toEpochDay(), meal, words, photo, ctx.vm.data.value.preferences.foodNotes) ?: return
        actions.go(AppScreen.FoodMeal(if (scan?.direct == true) screen.returnTo else screen.copy(meal = meal, scan = false)))
    }
    fun dismiss() { panel = SearchPanel.Listing }
    val added = remember(visit, page.log.entries) {
        val ids = visit.lastOrNull()?.ids.orEmpty()
        page.log.entries.filter { it.id in ids }.takeIf { it.size == ids.size }.orEmpty()
    }

    fun log(servings: List<FoodServing>, name: String): Boolean {
        val entries = page.actions.log(servings, date, meal).ifEmpty { return false }
        visit = visit + FoodLogTap(name, entries.map { it.id })
        query = ""
        dismiss()
        return true
    }
    fun added(amount: FoodAmount) = log(listOf(amount.serving()), "Added ${amount.food.name}")
    fun editor(id: String, recipe: Boolean, name: String = "", barcode: String = "") = actions.go(AppScreen.FoodEditor(id, recipe, screen.copy(meal = meal, scan = false), name, barcode))

    LaunchedEffect(Unit) {
        if (meals != null) ctx.vm.labels.close()
        // Back from a meal that was not logged: its words are where they were typed.
        if (ctx.ui.mealWords.isNotEmpty()) { query = ctx.ui.mealWords; ctx.ui.mealWords = "" }
        // Coming back from the editor: the new food's amount is the next thing to choose.
        val made = ctx.ui.foodToLog
        if (made.isNotEmpty()) { ctx.ui.foodToLog = ""; panel = SearchPanel.Amount(made) }
        else if (panel == SearchPanel.Listing) focus.requestFocus()
    }
    val callbacks = FoodSearchCallbacks(
        back = actions::back,
        // The day just added to is the answer to "Done", even when this began from another tab.
        done = { actions.go(if (screen.returnTo.tab == AppTab.FOOD) screen.returnTo else AppScreen.Root(AppTab.FOOD)) },
        open = { panel = SearchPanel.Amount(it.id) }, add = ::added, addAll = ::log, openMeal = { panel = SearchPanel.Saved(it.id) }, quickAdd = { panel = SearchPanel.Quick },
        newFood = { typed -> Barcode.digits(typed).let { if (it == null) editor("", false, typed) else editor("", false, barcode = it) } },
        scan = { panel = SearchPanel.Scan(false) }, newRecipe = { editor("", true, it) },
        undo = {
            val last = added
            if (runPersistenceAction { page.actions.remove(last) }) { visit = visit.dropLast(1) }
        },
        retry = { ctx.vm.foodLibrary.load(ctx.context) },
        reader = reader?.label, readMeal = if (meals == null) null else ({ if (reader != null) read(it, null) else panel = SearchPanel.Connect }),
        unlogged = unlogged, openUnlogged = { actions.go(AppScreen.FoodMeal(screen.copy(meal = meal, scan = false))) },
    )
    FoodSearchScreen(query, { query = it }, focus, page.log, page.load, page.finder, date, today, meal, { meal = it }, added, visit.lastOrNull()?.name.orEmpty(), callbacks)
    if (scan != null) {
        val code = scan.code
        val known = remember(code, page.finder) { code?.takeUnless(Barcode::isShopOwn)?.let(page.finder::withBarcode) }
        val unknown = code != null && known == null && (Barcode.isShopOwn(code) || page.load.settled)
        val camera = scan.step == ScanStep.PACK && reader != null
        LaunchedEffect(scan, known) {
            if (known != null && scan.step == ScanStep.LOOKUP) {
                delay(FOUND_PAUSE)
                if (panel == scan) panel = SearchPanel.Amount(known.id)
            } else if (!camera && scan.step == ScanStep.PACK) panel = scan.copy(step = ScanStep.LOOKUP)
        }
        if (camera) LabelCamera({ panel = scan.copy(step = ScanStep.LOOKUP) }) { front, table ->
            if (panel == scan) {
                ctx.vm.labels.read(front, table)
                dismiss()
                editor("", false, barcode = code.orEmpty())
            }
        } else BarcodeScanner(code, if (!unknown) null else when {
            Barcode.isShopOwn(code) -> ScanAnswer("This is the shop’s own label", "Shops print these themselves, often a new one for every weight. Search for the food by name instead.", "Search by name") { dismiss(); focus.requestFocus() }
            page.load is FoodLibraryLoad.Failed -> ScanAnswer("Packaged foods didn’t load", "Try reading the list again.", "Try again") { callbacks.retry() }
            meals == null -> ScanAnswer("Not in the app yet", "Enter the numbers from the label.", "Type it in") {
                dismiss()
                editor("", false, barcode = code)
            }
            else -> {
                val typed = "Type it in" to { dismiss(); editor("", false, barcode = code) }
                val photographed = "Photograph the pack" to { panel = scan.copy(step = if (reader == null) ScanStep.CONNECT_PACK else ScanStep.PACK) }
                val (first, second) = if (reader != null) photographed to typed else typed to photographed
                ScanAnswer("Not in the app yet", "Add it once. From then on, scanning finds it, and it stays in your backup.", first.first, second, first.second)
            }
        }, { if (panel == scan && scan.step == ScanStep.LOOKUP) panel = scan.copy(code = it) },
            { panel = scan.copy(code = null) },
            if (reader == null) null else PlateReader(
                spokenNotes(note, notes.all),
                onNote = { if (panel == scan) panel = scan.copy(step = ScanStep.NOTE) },
                editing = { (panel as? SearchPanel.Scan)?.step == ScanStep.NOTE },
            ) { photo ->
                if (ctx.navigator.destination == screen && panel == scan.copy(step = ScanStep.LOOKUP)) read(note, photo)
            }, if (meals == null) null else ({ panel = scan.copy(step = ScanStep.CONNECT_MEAL) })) { if (scan.direct) actions.back() else dismiss() }
        if (scan.step == ScanStep.NOTE) FoodNoteSheet(note, notes.all, "Done", { panel = scan.copy(step = ScanStep.LOOKUP) }) { words, kept ->
            note = words
            notes.save(kept)
            panel = scan.copy(step = ScanStep.LOOKUP)
        }
        if (meals != null && (scan.step == ScanStep.CONNECT_PACK || scan.step == ScanStep.CONNECT_MEAL)) ConnectAiPage(meals, notes) {
            val ready = scan.step == ScanStep.CONNECT_PACK && meals.state.value is AiState.On
            panel = scan.copy(step = if (ready) ScanStep.PACK else ScanStep.LOOKUP)
        }
    }
    (panel as? SearchPanel.Amount)?.let { amount ->
        val food = page.finder.find(amount.id)
        if (food == null) { if (page.load.settled) LaunchedEffect(amount) { dismiss() } }
        else FoodAmountSheet(page.finder.usual(food), FoodAmountAction("Log", meal, { meal = it }, null) { added(it) },
            FoodOwnActions({ dismiss(); editor(it.id, it.recipe != null) }) { if (page.actions.deleteFood(it)) dismiss() }, onClose = ::dismiss)
    }
    if (meals != null && panel == SearchPanel.Connect) ConnectAiPage(meals, notes, ::dismiss)
    if (panel == SearchPanel.Quick) QuickAddSheet(null, meal, { meal = it }, null, ::dismiss) { log(listOf(it), "Added ${it.name}") }
    (panel as? SearchPanel.Saved)?.let { selected ->
        val saved = page.log.meals.find { it.id == selected.id }?.let(page.finder::current)
        if (saved == null) LaunchedEffect(selected) { dismiss() }
        else SavedMealSheet(saved, { if (page.actions.deleteMeal(saved)) dismiss() }, ::dismiss) { log(saved.items, "Added ${saved.name}") }
    }
}

private data class FoodLogTap(val name: String, val ids: List<String>) : java.io.Serializable
private enum class ScanStep { LOOKUP, NOTE, CONNECT_MEAL, CONNECT_PACK, PACK }
private sealed interface SearchPanel : java.io.Serializable {
    data object Listing : SearchPanel
    data object Quick : SearchPanel
    data object Connect : SearchPanel
    data class Amount(val id: String) : SearchPanel
    data class Saved(val id: String) : SearchPanel
    data class Scan(val direct: Boolean, val code: String? = null, val step: ScanStep = ScanStep.LOOKUP) : SearchPanel
}

private enum class LabelPanel { EDIT, CONNECT, CONNECT_PACK, CAMERA }

@Composable
private fun FoodEditorRoute(actions: AppScreenActions, screen: AppScreen.FoodEditor) {
    val ctx = actions.ctx
    val page = rememberFoodPage(ctx)
    val base = if (screen.foodId.isEmpty()) null else page.finder.find(screen.foodId)
    // An Undo left over from the page before would lie over Save.
    LaunchedEffect(Unit) { ctx.snackbar.currentSnackbarData?.dismiss() }
    if (screen.foodId.isNotEmpty() && base == null) {
        // Restored before the food list is back; a food deleted meanwhile has nothing left to edit.
        if (page.load.settled) LaunchedEffect(Unit) { actions.back() }
        return
    }
    val id = rememberSaveable { base?.takeIf { it.mine }?.id ?: newId() }
    fun save(food: Food) {
        val from = (screen.returnTo as? AppScreen.FoodSearch)?.day?.let(LocalDate::ofEpochDay) ?: page.log.entries.find { it.id == screen.entry }?.date
        val saved = try {
            page.actions.saveFood(food, setOfNotNull(from, LocalDate.now()), screen.entry, base) ?: return
        } catch (problem: FoodTooDense) {
            ctx.scope.launch { ctx.snackbar.showSnackbar(problem.message.orEmpty()) }
            return
        }
        // A food that was only corrected leaves Undo in reach; how much of it is asked of a new one.
        if (screen.returnTo is AppScreen.FoodSearch && base?.mine != true) ctx.ui.foodToLog = saved.id
        actions.back()
    }
    if (screen.recipe) { RecipeEditor(base, id, screen.name, page.log, page.library, page.finder, actions::back, ::save); return }
    if (ctx.vm.isLarp) {
        FoodLabelEditor(base, id, screen.name, screen.barcode, page.finder, onBack = actions::back, onSave = ::save)
        return
    }
    val labels = ctx.vm.labels
    val scan by labels.scan.collectAsState()
    val reader = (ctx.vm.meals.state.collectAsState().value as? AiState.On)?.connection
    var panel by rememberSaveable { mutableStateOf(LabelPanel.EDIT) }
    FoodLabelEditor(base, id, screen.name, screen.barcode, page.finder, scan.takeIf { base == null },
        PackActions({ panel = if (reader != null) LabelPanel.CAMERA else LabelPanel.CONNECT_PACK },
            labels::stop, labels::again, { panel = LabelPanel.CONNECT }, labels::close), actions::back, ::save)
    when (panel) {
        LabelPanel.EDIT -> Unit
        LabelPanel.CAMERA -> LabelCamera({ panel = LabelPanel.EDIT }) { front, table -> panel = LabelPanel.EDIT; labels.read(front, table) }
        LabelPanel.CONNECT, LabelPanel.CONNECT_PACK -> ConnectAiPage(ctx.vm.meals, ctx.foodNotes()) {
            panel = if (panel == LabelPanel.CONNECT_PACK && ctx.vm.meals.state.value is AiState.On) LabelPanel.CAMERA else LabelPanel.EDIT
        }
    }
}

@Composable
internal fun AppShellContext.foodNotes() = FoodNotes(data.preferences.foodNotes) { kept -> runPersistenceAction { vm.commands.settings { it.copy(foodNotes = kept) } } }
