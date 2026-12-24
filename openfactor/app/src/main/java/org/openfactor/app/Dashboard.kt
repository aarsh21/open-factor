package org.openfactor.app

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
fun DashboardScreen(
    data: AppData,
    exercises: List<Exercise>,
    vm: WorkoutViewModel,
    onWorkout: () -> Unit,
    onHistory: () -> Unit,
    onStart: () -> Unit,
    onResume: () -> Unit,
    onBodyData: () -> Unit,
    onLogWeight: (() -> Unit)? = null,
    onHealthConnect: (() -> Unit)? = null,
    onLogFood: (() -> Unit)? = null,
    onPhotos: (() -> Unit)? = null,
    list: LazyListState = rememberLazyListState(),
) {
    val today = rememberToday()
    var page by rememberSaveable { mutableStateOf<DashboardPage>(DashboardPage.Overview) }
    val detail = (page as? DashboardPage.Detail)?.key
    fun openDetail(key: String) { page = DashboardPage.Detail(key, page) }
    fun closeDetail() { page = (page as? DashboardPage.Detail)?.parent ?: DashboardPage.Overview }
    var range by rememberSaveable { mutableStateOf(BodyChartRange.MONTH) }
    var trainingPeriod by rememberSaveable { mutableStateOf(TrainingPeriod.WEEK) }
    var periodOffset by rememberSaveable { mutableIntStateOf(0) }
    val detailState = rememberSaveableStateHolder()
    val selection = data.preferences.dashboard
    androidx.activity.compose.BackHandler(page != DashboardPage.Overview, ::closeDetail)
    if (page == DashboardPage.Customize) {
        DashboardCustomization(data, exercises, { page = DashboardPage.Overview }) { selected ->
            runPersistenceAction {
                vm.commands.settings { it.copy(dashboard = selected, showWeeklyWorkouts = true, showInsights = true, showHabits = true) }
                page = DashboardPage.Overview
            }
        }
        return
    }
    (page as? DashboardPage.Chart)?.key?.let { key ->
        BodyChartScreen(data, key, range, { page = DashboardPage.Chart(it) }, { range = it }, { page = DashboardPage.Overview },
            onLogWeight = onLogWeight)
        return
    }
    val training = remember(data.active, data.history, exercises, trainingPeriod, periodOffset, today) {
        data.trainingPeriod(exercises, trainingPeriod, periodOffset, today)
    }
    if (detail == "workload" || detail?.startsWith("muscle:") == true) {
        LevelsScreen(data, exercises, ::closeDetail, { openDetail("exercise:$it") },
            referenceDate = minOf(today, training.last), referenceStart = training.first,
            initialMuscle = detail?.takeIf { it.startsWith("muscle:") }?.removePrefix("muscle:"))
        return
    }
    detail?.let { key ->
        detailState.SaveableStateProvider(key) {
            DashboardDetail(data.copy(preferences = data.preferences.copy(dashboardAllWorkouts = true)), exercises, key,
                ::closeDetail, ::openDetail,
                today = minOf(today, training.last))
        }
        return
    }
    val visibleSections = remember(data.preferences, data.scaleWeights, data.bodyMeasurements, today) {
        selection.sections.filter { data.hasVisibleDashboardSection(it, today) }
    }
    LazyColumn(Modifier.fillMaxSize(), list, contentPadding = PaddingValues(bottom = 112.dp), verticalArrangement = Arrangement.spacedBy(28.dp)) {
        item { PageHeading("Dashboard", actions = { RoundAction(Icons.Rounded.Tune, "Customize dashboard", { page = DashboardPage.Customize }) }) }
        data.active?.let { active -> item {
            Box(Modifier.padding(horizontal = 18.dp)) { PrimaryAction("Resume ${active.name}", onResume, icon = Icons.Rounded.PlayArrow) }
        } }
        if (data.preferences.showWeeklyWorkouts && "weekly" in selection.focuses) item {
            Column(Modifier.padding(horizontal = 18.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
                TrainingPeriodPanel(training, trainingPeriod, periodOffset,
                    onPeriod = { trainingPeriod = it; periodOffset = 0 },
                    onOffset = { periodOffset = it.coerceIn(-520, 0) })
                if (data.active == null && training.workingSets == 0 && periodOffset == 0) PrimaryAction("Start workout", onStart, icon = Icons.Rounded.Add)
            }
        }
        item { Box(Modifier.padding(horizontal = 18.dp)) { TrainingMusclePanel(training, { openDetail("workload") }) { openDetail("muscle:$it") } } }
        items(visibleSections, key = { it.name }) { section ->
            DashboardTiles(data, exercises, section, ::openDetail, { page = DashboardPage.Chart(it) }, onHistory, onBodyData, onHealthConnect, onLogWeight)
        }
        if (onPhotos != null && selection.showPhotos && data.preferences.photoPositions().isNotEmpty()) item { PhotoLine(data.progressPhotos, today, onPhotos) }
        item {
            Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                QuietButton(onWorkout, Modifier.weight(1f).heightIn(min = 48.dp)) { Text("Templates") }
                QuietButton(onHistory, Modifier.weight(1f).heightIn(min = 48.dp)) { Text("History") }
            }
        }
        if (onLogFood != null && !data.preferences.foodTracking && "food" !in data.preferences.dismissedTutorials) item {
            FoodInvitation(onLogFood) { runPersistenceAction { vm.commands.settings { it.copy(dismissedTutorials = it.dismissedTutorials + "food") } } }
        }
    }
}

private sealed interface DashboardPage : java.io.Serializable {
    data object Overview : DashboardPage
    data object Customize : DashboardPage
    data class Detail(val key: String, val parent: DashboardPage) : DashboardPage
    data class Chart(val key: String) : DashboardPage
}
