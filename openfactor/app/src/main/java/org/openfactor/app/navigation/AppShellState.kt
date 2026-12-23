package org.openfactor.app

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

@Stable
internal class AppShellUiState(
    exerciseInfoState: androidx.compose.runtime.MutableState<Boolean>,
    shortcutsState: androidx.compose.runtime.MutableState<Boolean>,
    quickWeightState: androidx.compose.runtime.MutableState<Boolean>,
    configureShortcutsState: androidx.compose.runtime.MutableState<Boolean>,
    workoutSettingsState: androidx.compose.runtime.MutableState<Boolean>,
    healthConnectState: androidx.compose.runtime.MutableState<Boolean>,
    bodyDataTabState: androidx.compose.runtime.MutableState<Int>,
    bodyChartMetricState: androidx.compose.runtime.MutableState<String>,
    bodyChartRangeState: androidx.compose.runtime.MutableState<BodyChartRange>,
    sessionInsetState: androidx.compose.runtime.MutableState<Dp>,
    foodGoalsState: androidx.compose.runtime.MutableState<Boolean>,
    updatesState: androidx.compose.runtime.MutableState<Boolean>,
    foodToLogState: androidx.compose.runtime.MutableState<String>,
    mealWordsState: androidx.compose.runtime.MutableState<String>,
    /** Kept here so the dashboard is where it was left after a page opened from it. */
    val dashboardList: LazyListState,
) {
    var exerciseInfo by exerciseInfoState
    var shortcuts by shortcutsState
    var quickWeight by quickWeightState
    var configureShortcuts by configureShortcutsState
    var workoutSettings by workoutSettingsState
    var healthConnect by healthConnectState
    var bodyDataTab by bodyDataTabState
    var bodyChartMetric by bodyChartMetricState
    var bodyChartRange by bodyChartRangeState
    var sessionInset by sessionInsetState
    var foodGoals by foodGoalsState
    var updates by updatesState
    /** A food just created in the editor, whose amount the search page asks for next. */
    var foodToLog by foodToLogState
    /** The sentence a meal was read from, for the search it goes back to. */
    var mealWords by mealWordsState
}

@Composable
internal fun rememberAppShellUiState(): AppShellUiState {
    val exerciseInfo = rememberSaveable { mutableStateOf(false) }
    val shortcuts = rememberSaveable { mutableStateOf(false) }
    val quickWeight = rememberSaveable { mutableStateOf(false) }
    val configureShortcuts = rememberSaveable { mutableStateOf(false) }
    val workoutSettings = rememberSaveable { mutableStateOf(false) }
    val healthConnect = rememberSaveable { mutableStateOf(false) }
    val bodyDataTab = rememberSaveable { mutableIntStateOf(0) }
    val bodyChartMetric = rememberSaveable { mutableStateOf("weight") }
    val bodyChartRange = rememberSaveable { mutableStateOf(BodyChartRange.WEEK) }
    val sessionInset = remember { mutableStateOf(0.dp) }
    val foodGoals = rememberSaveable { mutableStateOf(false) }
    val updates = rememberSaveable { mutableStateOf(false) }
    val foodToLog = rememberSaveable { mutableStateOf("") }
    val mealWords = rememberSaveable { mutableStateOf("") }
    val dashboardList = rememberLazyListState()
    return remember(
        exerciseInfo,
        shortcuts,
        quickWeight,
        configureShortcuts,
        workoutSettings,
        healthConnect,
        bodyDataTab,
        bodyChartMetric,
        bodyChartRange,
        sessionInset,
        foodGoals,
        updates,
        foodToLog,
        mealWords,
        dashboardList,
    ) {
        AppShellUiState(
            exerciseInfo, shortcuts, quickWeight, configureShortcuts, workoutSettings,
            healthConnect, bodyDataTab, bodyChartMetric, bodyChartRange, sessionInset,
            foodGoals, updates, foodToLog, mealWords, dashboardList,
        )
    }
}
