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
    val library: FoodLibrary? get() = (load as? FoodLibraryLoad.Ready)?.value
}

@Composable
internal fun rememberFoodPage(ctx: AppShellContext): FoodPage {
    val context = LocalContext.current
    LaunchedEffect(Unit) { ctx.vm.foodLibrary.load(context) }
    val load by ctx.vm.foodLibrary.state.collectAsState()
    val log = ctx.data.nutrition
    val finder = remember(log, load) { FoodFinder(log, (load as? FoodLibraryLoad.Ready)?.value) }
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
        onSearch = { search(it) }, photos = ctx.vm.meals.state.collectAsState().value is AiState.On, onScan = { search(it, scan = true) }, onEntry = { editing = it.id }, onGoals = { ctx.ui.foodGoals = true }, newGoal = newGoal(ctx, today))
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
    val delete = { onClose(); page.actions.deleteWithUndo(listOf(entry)) }
    fun save(serving: FoodServing) { onClose(); page.actions.update(entry, entry.copy(serving = serving, meal = meal)) }
    if (amount == null) QuickAddSheet(entry.serving, meal, { meal = it }, delete, onClose, ::save)
    else FoodAmountSheet(amount, FoodAmountAction("Save", meal, { meal = it }, delete) { save(it.serving()) },
        current?.let { FoodOwnActions({ _ -> own(it) }) { food -> onClose(); page.actions.deleteFood(food) } }, onClose = onClose)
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
    // Each log of this visit is one line of ids, so Undo takes back exactly one tap.
    var visit by rememberSaveable { mutableStateOf(listOf<String>()) }
    var names by rememberSaveable { mutableStateOf(listOf<String>()) }
    var open by rememberSaveable { mutableStateOf<String?>(null) }
    var openMeal by rememberSaveable { mutableStateOf<String?>(null) }
    var quick by rememberSaveable { mutableStateOf(false) }
    var scanning by rememberSaveable { mutableStateOf(screen.scan) }
    var scanned by rememberSaveable { mutableStateOf<String?>(null) }
    // Straight from the day: closing the camera returns there, not to a search nobody asked for.
    var straightToScan by rememberSaveable { mutableStateOf(screen.scan) }
    val meals = ctx.vm.meals
    val reader = (meals.state.collectAsState().value as? AiState.On)?.connection
    val unlogged by meals.draft.collectAsState()
    var connecting by rememberSaveable { mutableStateOf(false) }
    val notes = ctx.foodNotes()
    var note by rememberSavedText { "" }
    var noting by rememberSaveable { mutableStateOf(false) }
    /** What to do as soon as somebody can read a photo. */
    var pack by rememberSaveable { mutableStateOf(false) }
    /** Straight from the day, Back goes back to the day; otherwise to this search with its words still in it. */
    fun read(words: String, photo: ByteArray?) {
        meals.read(date.toEpochDay(), meal, words, photo, notes.all)
        actions.go(AppScreen.FoodMeal(if (straightToScan) screen.returnTo else screen.copy(meal = meal, scan = false)))
    }
    fun endScan() { scanning = false; scanned = null; straightToScan = false }
    val added = remember(visit, page.log.entries) { visit.lastOrNull()?.split(' ')?.toSet()?.let { ids -> page.log.entries.filter { it.id in ids } }.orEmpty() }

    fun log(servings: List<FoodServing>, name: String) {
        val entries = page.actions.log(servings, date, meal).ifEmpty { return }
        visit = visit + entries.joinToString(" ") { it.id }
        names = names + name
        // Ready for the next dish: dal after roti is the same three taps again.
        query = ""
    }
    fun added(amount: FoodAmount) = log(listOf(amount.serving()), "Added ${amount.food.name}")
    fun editor(id: String, recipe: Boolean, name: String = "", barcode: String = "") = actions.go(AppScreen.FoodEditor(id, recipe, screen.copy(meal = meal, scan = false), name, barcode))

    LaunchedEffect(Unit) {
        ctx.vm.labels.close()
        // Back from a meal that was not logged: its words are where they were typed.
        if (ctx.ui.mealWords.isNotEmpty()) { query = ctx.ui.mealWords; ctx.ui.mealWords = "" }
        // Coming back from the editor: the new food's amount is the next thing to choose.
        val made = ctx.ui.foodToLog
        if (made.isNotEmpty()) { ctx.ui.foodToLog = ""; endScan(); open = made }
        else if (open == null && openMeal == null && !quick && !scanning) focus.requestFocus()
    }
    val callbacks = FoodSearchCallbacks(
        back = actions::back,
        // The day just added to is the answer to "Done", even when this began from another tab.
        done = { actions.go(if (screen.returnTo.tab == AppTab.FOOD) screen.returnTo else AppScreen.Root(AppTab.FOOD)) },
        open = { open = it.id }, add = ::added, addAll = ::log, openMeal = { openMeal = it.id }, quickAdd = { quick = true },
        newFood = { typed -> Barcode.digits(typed).let { if (it == null) editor("", false, typed) else editor("", false, barcode = it) } },
        scan = { scanned = null; scanning = true }, newRecipe = { editor("", true, it) },
        undo = {
            val last = added
            if (runPersistenceAction { page.actions.remove(last) }) { visit = visit.dropLast(1); names = names.dropLast(1) }
        },
        retry = { ctx.vm.foodLibrary.load(ctx.context) },
        reader = reader?.label, readMeal = { if (reader != null) read(it, null) else connecting = true },
        unlogged = unlogged, openUnlogged = { actions.go(AppScreen.FoodMeal(screen.copy(meal = meal, scan = false))) },
    )
    FoodSearchScreen(query, { query = it }, focus, page.log, page.load, page.finder, date, today, meal, { meal = it }, added, names.lastOrNull().orEmpty(), callbacks)
    // One camera at a time: a page that opens a second one would leave the first without a picture.
    if (scanning && !(pack && reader != null)) {
        val code = scanned
        val known = remember(code, page.finder) { code?.takeUnless(Barcode::isShopOwn)?.let(page.finder::withBarcode) }
        // The number is asked of every pack, so a list still loading is waited for rather than called unknown.
        val unknown = code != null && known == null && (Barcode.isShopOwn(code) || page.library?.packaged != null)
        LaunchedEffect(known) { if (known != null) { delay(FOUND_PAUSE); endScan(); open = known.id } }
        BarcodeScanner(code, if (!unknown) null else when {
            Barcode.isShopOwn(code) -> ScanAnswer("This is the shop’s own label", "Shops print these themselves, often a new one for every weight. Search for the food by name instead.", "Search by name") { endScan(); focus.requestFocus() }
            else -> {
                val typed = "Type it in" to { editor("", false, barcode = code) }
                val photographed = "Photograph the pack" to { pack = true; if (reader == null) connecting = true }
                // Loud is what works right away; the other is one key away.
                val (first, second) = if (reader != null) photographed to typed else typed to photographed
                ScanAnswer("Not in the app yet", "Add it once. From then on, scanning finds it, and it stays in your backup.", first.first, second, first.second)
            }
        }, { scanned = it }, { scanned = null }, if (reader == null) null else PlateReader(spokenNotes(note, notes.all), { noting = true }) { photo -> read(note, photo) }, { connecting = true }) { if (straightToScan) actions.back() else endScan() }
    }
    if (noting) FoodNoteSheet(note, notes.all, "Done", { noting = false }) { words, kept -> noting = false; note = words; notes.save(kept) }
    if (pack && reader != null) LabelCamera({ pack = false }) { front, table ->
        ctx.vm.labels.read(front, table)
        editor("", false, barcode = scanned.orEmpty())
    }
    open?.let { id ->
        val food = page.finder.find(id)
        if (food == null) { if (page.library?.packaged != null) open = null }
        else FoodAmountSheet(page.finder.usual(food), FoodAmountAction("Log", meal, { meal = it }, null) { open = null; added(it) },
            FoodOwnActions({ open = null; editor(it.id, it.recipe != null) }) { open = null; page.actions.deleteFood(it) }) { open = null }
    }
    if (connecting) ConnectAiPage(meals, notes) { connecting = false; if (meals.state.value !is AiState.On) pack = false }
    if (quick) QuickAddSheet(null, meal, { meal = it }, null, { quick = false }) { quick = false; log(listOf(it), "Added ${it.name}") }
    openMeal?.let { id ->
        val saved = page.log.meals.find { it.id == id }?.let(page.finder::current)
        if (saved == null) openMeal = null
        else SavedMealSheet(saved, { openMeal = null; page.actions.deleteMeal(saved) }, { openMeal = null }) {
            openMeal = null
            log(saved.items, "Added ${saved.name}")
        }
    }
}

@Composable
private fun FoodEditorRoute(actions: AppScreenActions, screen: AppScreen.FoodEditor) {
    val ctx = actions.ctx
    val page = rememberFoodPage(ctx)
    val base = if (screen.foodId.isEmpty()) null else page.finder.find(screen.foodId)
    // An Undo left over from the page before would lie over Save.
    LaunchedEffect(Unit) { ctx.snackbar.currentSnackbarData?.dismiss() }
    if (screen.foodId.isNotEmpty() && base == null) {
        // Restored before the food list is back; a food deleted meanwhile has nothing left to edit.
        if (page.library?.packaged != null) LaunchedEffect(Unit) { actions.back() }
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
    val labels = ctx.vm.labels
    val scan by labels.scan.collectAsState()
    val reader = (ctx.vm.meals.state.collectAsState().value as? AiState.On)?.connection
    var pack by rememberSaveable { mutableStateOf(false) }
    var connecting by rememberSaveable { mutableStateOf(false) }
    FoodLabelEditor(base, id, screen.name, screen.barcode, page.finder, scan.takeIf { base == null },
        PackActions({ if (reader != null) pack = true else { pack = true; connecting = true } }, labels::stop, labels::again, { connecting = true }, labels::close), actions::back, ::save)
    if (pack && reader != null) LabelCamera({ pack = false }) { front, table -> pack = false; labels.read(front, table) }
    if (connecting) ConnectAiPage(ctx.vm.meals, ctx.foodNotes()) { connecting = false; if (ctx.vm.meals.state.value !is AiState.On) pack = false }
}

@Composable
internal fun AppShellContext.foodNotes() = FoodNotes(data.preferences.foodNotes) { kept -> runPersistenceAction { vm.commands.settings { it.copy(foodNotes = kept) } } }
