package org.openfactor.app

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExerciseDetail(
    e: Exercise,
    data: AppData,
    vm: WorkoutViewModel,
    onBack: () -> Unit,
    onAdd: (() -> Unit)?,
    closeable: Boolean = false,
    onSettings: (() -> Unit)? = null,
    onOpenWorkout: ((String) -> Unit)? = null,
) {
    var tab by rememberSaveable(e.id) { mutableStateOf(ExerciseTab.GUIDE) }
    val detailListState = rememberLazyListState()
    val mediaVisible by remember {
        derivedStateOf { detailListState.firstVisibleItemIndex == 0 }
    }
    var collapsedSections by rememberSaveable(e.id) { mutableStateOf(emptyList<Int>()) }
    val history = remember(data.history, e.id, tab == ExerciseTab.HISTORY) {
        if (tab != ExerciseTab.HISTORY) return@remember emptyList()
        data.history.filter { w -> w.exercises.any { entry ->
            entry.exerciseId == e.id && entry.sets.any { it.completed }
        } }.sortedByDescending { it.startedAt }
    }
    val strengthRecords = remember(history, e.id) { exerciseRecords(history, e.id) }
    val instructions = rememberExerciseInstructions(e).orEmpty()
    val sections = remember(instructions) { markdownItems(instructions) }
    Column(Modifier.fillMaxSize()) {
        PageHeading(
            e.title,
            if (closeable) null else onBack,
            displayTitle = false,
            compact = true,
            actions = {
                if (closeable) IconButton(onBack) { Icon(Icons.Rounded.Close, "Close info") }
                if (onSettings != null) IconButton(onSettings) { Icon(Icons.Rounded.Tune, "Exercise settings") }
                // A toggle, so assistive technology announces whether this exercise is a favorite.
                val favorite = e.id in data.favorites
                IconToggleButton(favorite, { runPersistenceAction { vm.commands.favorite(e.id) } }) {
                    Icon(
                        if (favorite) Icons.Rounded.Star else Icons.Rounded.StarOutline,
                        "Toggle favorite",
                    )
                }
            },
        )
        SecondaryTabRow(tab.ordinal, containerColor = OF.background) {
            ExerciseTab.entries.forEach { choice ->
                Tab(tab == choice, { tab = choice }, text = { Text(choice.label) })
            }
        }
        BoxWithConstraints(Modifier.weight(1f)) {
            val mediaViewportHeight = maxHeight
            LazyColumn(
                Modifier.fillMaxSize(),
                state = detailListState,
                contentPadding = if (tab == ExerciseTab.GUIDE) PaddingValues(bottom = 18.dp) else PaddingValues(18.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                if (tab == ExerciseTab.GUIDE) {
                    item { ExerciseMedia(e, mediaViewportHeight, active = mediaVisible, streaming = data.preferences.videoStreaming) }
                    if (instructions.isNotBlank())
                        sections.forEachIndexed { index, (heading, text) ->
                            item {
                                Column(
                                    Modifier.padding(horizontal = 18.dp),
                                    verticalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    if (heading != null)
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Text(heading, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                                            val collapsed = index in collapsedSections
                                            TextButton(
                                                onClick = {
                                                    collapsedSections = if (collapsed) collapsedSections - index else collapsedSections + index
                                                },
                                                modifier = Modifier.semantics {
                                                    contentDescription = "${if (collapsed) "Expand" else "Collapse"} $heading"
                                                },
                                            ) { Text(if (collapsed) "Expand" else "Collapse") }
                                        }
                                    if (index !in collapsedSections)
                                        Text(text, style = MaterialTheme.typography.bodyLarge, color = OF.muted)
                                }
                            }
                        }
                } else if (tab == ExerciseTab.MUSCLES) {
                    item { ExerciseAnatomy(e, if (data.onboarding.gender == ProfileGender.WOMAN) "female" else "male") }
                    if (e.properties.isNotEmpty())
                        item {
                            SectionTitle("Properties")
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceAround,
                            ) {
                                listOf("Range of Motion", "Stability").forEach { p ->
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        Text(p.sentenceCase(), color = OF.muted)
                                        Text(
                                            "${e.properties[p] ?: "–"}/5",
                                            style = MaterialTheme.typography.headlineMedium,
                                        )
                                    }
                                }
                            }
                        }
                    item {
                        SectionTitle("Resistance equipment")
                        Text(
                            e.equipmentOptions.ifEmpty { listOf(e.equipment) }.joinToString(if (e.custom) " or " else ", "),
                            style = MaterialTheme.typography.bodyLarge,
                        )
                    }
                    if (e.custom && e.supportEquipment.isNotEmpty()) item {
                        SectionTitle("Support equipment")
                        val names = vm.equipmentCatalog.items.associate { it.id to it.name }
                        Text(e.supportEquipment.joinToString(" or ") { group ->
                            group.map { names[it] ?: it }.sorted().joinToString(" + ")
                        })
                    }
                    item {
                        SectionTitle("Details")
                        if (e.aliases.isNotEmpty()) {
                            Text("Alternative names", color = OF.muted)
                            Text(e.aliases.joinToString(", "), Modifier.padding(bottom = 12.dp))
                        }
                        val type = e.infoTypeLabel
                        e.properties
                            .filterKeys { it !in listOf("Range of Motion", "Stability", "Movement Patterns") && (it != "Region" || type == null) }
                            .forEach { (label, value) ->
                                Text(label.sentenceCase(), color = OF.muted)
                                Text(if (label == "Type") type ?: value else value, Modifier.padding(bottom = 12.dp))
                            }
                        Text("Body weight contribution", color = OF.muted)
                        Text("${(e.bodyweight*100).toInt()}%")
                    }
                } else {
                    if (history.isEmpty())
                        item {
                            EmptyContent(
                                "Not done yet",
                                "Your sets and records for this exercise show up here.",
                            )
                        }
                    if (!strengthRecords.isEmpty) item(key = "strength") { ExerciseStrengthCard(history, strengthRecords, e, data.preferences) }
                    items(history, key = { it.id }) { w ->
                        ExerciseHistoryCard(w, e, data.preferences, onOpenWorkout)
                    }
                }
            }
        }
        if (onAdd != null) Box(Modifier.padding(18.dp)) {
            PrimaryAction(
                "Add exercise",
                { runPersistenceAction { onAdd() } },
                icon = Icons.Rounded.Add,
            )
        }
    }
}

private fun cleanMarkdown(text: String) =
    text.replace(Regex("\\[([^]]+)]\\([^)]*\\)"), "$1").replace("**", "").replace("__", "")

private fun descriptionSection(text: String) =
    cleanMarkdown(
            text
                .substringAfter("## Description", text.substringBefore("## Exercise technique"))
                .trim()
        )
        .take(2400)

private fun markdownItems(text: String): List<Pair<String?, String>> =
    text
        .split(Regex("\\n(?=##? )"))
        .map { part ->
            val lines = part.trim().lines()
            if (lines.firstOrNull()?.startsWith("#") == true)
                lines.first().trimStart('#', ' ') to cleanMarkdown(lines.drop(1).joinToString("\n")).trim()
            else null to cleanMarkdown(part)
        }
        .filter { it.first != null || it.second.isNotBlank() }

/** Catalog property names are stored in title case; labels on a page are not. */
private fun String.sentenceCase() = take(1) + drop(1).lowercase()

private enum class ExerciseTab(val label: String) { GUIDE("Guide"), MUSCLES("Muscles"), HISTORY("History") }
