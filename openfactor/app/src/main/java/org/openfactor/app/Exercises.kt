package org.openfactor.app

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ExerciseLibrary(
    exercises: List<Exercise>,
    favorites: Set<String>,
    onFavorite: (String) -> Unit,
    onDetail: (String) -> Unit,
    onPick: ((String) -> Unit)? = null,
    onBack: (() -> Unit)? = null,
    onCustom: () -> Unit,
    picking: Boolean = false,
    gyms: List<GymProfile> = emptyList(),
    equipmentCatalog: EquipmentCatalog? = null,
    performedIds: Set<String> = emptySet(),
    deprioritizedIds: Set<String> = emptySet(),
    modifiedIds: Set<String> = emptySet(),
    allowCustom: Boolean = true,
    selectedIds: Set<String> = emptySet(),
    onSelectionChange: ((String) -> Unit)? = null,
    showMuscleShortcuts: Boolean = false,
    pickTitle: String = "Add exercises",
    videoPolicy: VideoStreaming? = null,
) {
    val guideLaunch = LocalGuideLaunch.current
    var gymId by rememberSaveable { mutableStateOf("") }
    var panel by rememberSaveable { mutableStateOf(LibraryPanel.NONE) }
    var type by rememberSaveable { mutableStateOf("All types") }
    var laterality by rememberSaveable { mutableStateOf("All lateralities") }
    val gym = gyms.find { it.id == gymId }
    var query by rememberSavedText { "" }
    var muscle by rememberSaveable { mutableStateOf("All muscles") }
    var resistanceId by rememberSaveable { mutableStateOf("") }
    var onlyFavorites by rememberSaveable { mutableStateOf(false) }
    var filter by remember { mutableStateOf(false) }
    val selection = remember { PickerSelection() }
    var scope by rememberSaveable { mutableStateOf("All") }
    val listState = rememberLazyListState()
    val filters = listOf(query, muscle, resistanceId, gym?.id.orEmpty(), type, laterality, onlyFavorites.toString(), scope)
    var previousFilters by rememberSaveable { mutableStateOf(filters) }
    LaunchedEffect(filters) {
        if (filters != previousFilters) {
            listState.scrollToItem(0)
            previousFilters = filters
        }
    }
    val resistanceItems = remember(exercises, equipmentCatalog) {
        equipmentCatalog?.resistanceItems(exercises).orEmpty()
    }
    // Equipment availability and dropdown values depend only on the catalog and gym, not on the
    // query or filters, so they stay out of the per-keystroke path.
    val availableIds = remember(exercises, gym, equipmentCatalog) {
        if (gym == null || equipmentCatalog == null) null
        else exercises.filter { equipmentCatalog.available(it, gym) }.mapTo(HashSet()) { it.id }
    }
    val types = remember(exercises) {
        listOf("All types") + exercises.mapNotNull { it.properties["Type"] }.distinct().sorted()
    }
    val lateralities = remember(exercises) {
        listOf("All lateralities") + exercises.mapNotNull { it.properties["Laterality"] }.distinct().sorted()
    }
    val muscleGroups = remember(exercises) {
        listOf("All muscles") + exercises.flatMap { it.muscles }.distinct().sorted()
    }
    // Indexing the full catalog takes noticeable time: build it on a worker, reusing any index already built.
    val searchIndex by produceState(ExerciseSearchIndexes.cached(exercises), exercises) {
        value = ExerciseSearchIndexes.cached(exercises)
            ?: withContext(Dispatchers.Default) { ExerciseSearchIndexes.forExercises(exercises) }
    }
    // Keep keyboard input, scrolling and back gestures responsive while ranking fuzzy matches.
    val results by produceState(searchIndex?.search(""), searchIndex, query) {
        val index = searchIndex ?: return@produceState
        value = if (query.isBlank()) index.search("") else withContext(Dispatchers.Default) { index.search(query) }
    }
    val filtered: List<Exercise> =
        remember(
            results,
            exercises,
            muscle,
            resistanceId,
            onlyFavorites,
            favorites,
            gym,
            type,
            laterality,
            picking,
            scope,
            performedIds,
            deprioritizedIds,
            modifiedIds,
            availableIds,
        ) {
            results.orEmpty()
                .filter { e ->
                    (if (scope == "Archived" && !picking) e.archived else !e.archived) &&
                    (scope == "All" || (scope == "Performed" && e.id in performedIds) ||
                        (scope == "Deprioritized" && e.id in deprioritizedIds) ||
                        (scope == "Modified" && e.id in modifiedIds) || scope == "Archived") &&
                    (availableIds == null || e.id in availableIds) &&
                        (type == "All types" || e.properties["Type"] == type) &&
                        (laterality == "All lateralities" ||
                            e.properties["Laterality"] == laterality) &&
                        (muscle == "All muscles" || muscle in e.muscles) &&
                        (resistanceId.isEmpty() || equipmentCatalog?.usesResistance(e, resistanceId) == true) &&
                        (!onlyFavorites || e.id in favorites)
                }
        }
    if (videoPolicy == VideoStreaming.FAST_UNMETERED) PrefetchVisibleGuides(listState, filtered)
    val hasActiveFilters = gym != null || muscle != "All muscles" || resistanceId.isNotEmpty() ||
        onlyFavorites || type != "All types" || laterality != "All lateralities" || scope != "All"
    fun clearFilters() {
        gymId = ""
        muscle = "All muscles"
        resistanceId = ""
        onlyFavorites = false
        type = "All types"
        laterality = "All lateralities"
        scope = "All"
    }
    val searchField: @Composable (Modifier) -> Unit = { searchModifier ->
        Row(
            searchModifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedTextField(
                query,
                { query = it },
                Modifier.weight(1f),
                placeholder = { Text("Search exercises", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                leadingIcon = { Icon(Icons.Rounded.Search, null) },
                trailingIcon = {
                    if (query.isNotEmpty())
                        IconButton({ query = "" }) { Icon(Icons.Rounded.Close, "Clear search") }
                },
                singleLine = true,
                shape = RoundedCornerShape(50),
                colors = searchFieldColors(),
            )
            if (picking && onBack != null)
                Button(onBack, shape = RoundedCornerShape(50)) { Text(if (onSelectionChange != null) "Done (${selectedIds.size})" else "Done") }
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize().imePadding()) {
        val pickerHeight = maxHeight
        Column(Modifier.fillMaxSize()) {
            PageHeading(
                if (picking) pickTitle else "Exercises",
                onBack,
                actions = { if (allowCustom) RoundAction(Icons.Rounded.Add, "Create custom exercise", onCustom) },
            )
            searchField(Modifier)
            Row(
                Modifier.fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 18.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (!picking) FilterChooser("Scope", listOf("All", "Performed", "Deprioritized", "Modified", "Archived"), scope) { scope = it }
                if (!picking || filter) Box {
                    ChoiceChip(
                        gym != null,
                        { panel = LibraryPanel.GYM },
                        label = { Text(gym?.name ?: "All equipment") },
                        leadingIcon = { Icon(Icons.Rounded.Warehouse, null, Modifier.size(18.dp)) },
                        trailingIcon = { Icon(Icons.Rounded.ExpandMore, null) },
                    )
                    DropdownMenu(panel == LibraryPanel.GYM, { panel = LibraryPanel.NONE }) {
                        DropdownMenuItem({ Text("All equipment") }, { gymId = ""; panel = LibraryPanel.NONE })
                        gyms.forEach { g ->
                            DropdownMenuItem(
                                text = { Text(g.name) },
                                onClick = {
                                    gymId = g.id
                                    panel = LibraryPanel.NONE
                                },
                            )
                        }
                    }
                }
                if (filter) {
                    FilterChooser("Type", types, type) { type = it }
                    FilterChooser("Laterality", lateralities, laterality) { laterality = it }
                }
                if (equipmentCatalog != null) ChoiceChip(
                    resistanceId.isNotEmpty(),
                    { panel = LibraryPanel.RESISTANCE },
                    label = { Text(resistanceItems.find { it.id == resistanceId }?.name ?: "Resistance") },
                    trailingIcon = { Icon(Icons.Rounded.ExpandMore, null) },
                    modifier = Modifier.semantics { contentDescription = "Resistance filter" },
                )
                ChoiceChip(
                    filter,
                    { filter = !filter },
                    label = { Text("Filters") },
                    leadingIcon = { Icon(Icons.Rounded.Tune, null, Modifier.size(18.dp)) },
                )
                ChoiceChip(
                    onlyFavorites,
                    { onlyFavorites = !onlyFavorites },
                    label = { Text("Favorites") },
                    leadingIcon = { Icon(Icons.Rounded.Star, null, Modifier.size(18.dp)) },
                )
                if (muscle != "All muscles")
                    ChoiceChip(
                        true,
                        { muscle = "All muscles" },
                        label = { Text("Clear $muscle") },
                        trailingIcon = { Icon(Icons.Rounded.Close, null, Modifier.size(14.dp)) },
                    )
            }
            if (filter)
                Column(Modifier.padding(horizontal = 18.dp)) {
                    FilterChooser("Muscle group", muscleGroups, muscle) { muscle = it }
                }
            if ((!picking || (showMuscleShortcuts && pickerHeight >= 500.dp)) && query.isBlank() && !WindowInsets.isImeVisible)
                ExerciseMuscleShortcuts(muscle) { m -> muscle = if (muscle == m) "All muscles" else m }
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 18.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(if (searchIndex == null) "Loading exercises…" else "${filtered.size} ${if (filtered.size == 1) "exercise" else "exercises"}",
                    Modifier.weight(1f), color = OF.muted, style = MaterialTheme.typography.labelLarge)
                if (hasActiveFilters && filtered.isNotEmpty()) TextButton({ clearFilters() }) { Text("Clear filters") }
            }
            LazyColumn(
                Modifier.weight(1f),
                state = listState,
                contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 2.dp,
                    bottom = if (onBack == null) 112.dp else 18.dp),
            ) {
                if (searchIndex == null) item {
                    LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 12.dp))
                } else if (filtered.isEmpty()) item {
                    EmptyContent(
                        if (hasActiveFilters) "No matches" else "Nothing found",
                        if (hasActiveFilters) "No exercise fits all of these filters."
                        else "Try a movement, equipment name, or abbreviation such as DB or RDL.",
                        if (hasActiveFilters) "Clear filters" else "Clear search",
                        { if (hasActiveFilters) clearFilters() else query = "" },
                    )
                    if (allowCustom) TextButton(onCustom, Modifier.fillMaxWidth()) { Text("Create custom exercise") }
                }
                items(filtered, key = { it.id }) { e ->
                    ExerciseListRow(
                        e = e,
                        picking = picking,
                        selected = e.id in selectedIds,
                        favorite = e.id in favorites,
                        onOpen = {
                            if (videoPolicy != null) guideLaunch?.start(e, videoPolicy)
                            onDetail(e.id)
                        },
                        onAction = {
                            if (picking && onSelectionChange != null) runPersistenceAction { onSelectionChange(e.id) }
                            else if (picking && onPick != null) {
                                selection.accept(e.id) { runPersistenceAction { onPick(it) } }
                            } else runPersistenceAction { onFavorite(e.id) }
                        },
                    )
                }
            }
        }
    }
    if (panel == LibraryPanel.RESISTANCE) ResistanceFilterSheet(
        resistanceItems, resistanceId, { panel = LibraryPanel.NONE },
    ) { resistanceId = it; panel = LibraryPanel.NONE }
}

private enum class LibraryPanel { NONE, GYM, RESISTANCE }

/** A picker owns at most one accepted result until navigation disposes it. */
internal class PickerSelection {
    private var selected: String? = null
    fun accept(id: String, apply: (String) -> Boolean) {
        if (selected != null) return
        selected = id
        if (!apply(id)) selected = null
    }
}
