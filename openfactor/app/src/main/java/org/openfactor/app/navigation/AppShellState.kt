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
    overlayState: androidx.compose.runtime.MutableState<ShellOverlay>,
    bodyDataTabState: androidx.compose.runtime.MutableState<Int>,
    bodyChartMetricState: androidx.compose.runtime.MutableState<String>,
    bodyChartRangeState: androidx.compose.runtime.MutableState<BodyChartRange>,
    sessionInsetState: androidx.compose.runtime.MutableState<Dp>,
    foodToLogState: androidx.compose.runtime.MutableState<String>,
    mealWordsState: androidx.compose.runtime.MutableState<String>,
    /** Kept here so the dashboard is where it was left after a page opened from it. */
    val dashboardList: LazyListState,
) {
    var overlay by overlayState
    var bodyDataTab by bodyDataTabState
    var bodyChartMetric by bodyChartMetricState
    var bodyChartRange by bodyChartRangeState
    var sessionInset by sessionInsetState
    /** How much of a finished workout's page its buttons take, however tall its words make them. */
    var summaryInset by mutableStateOf(0.dp)
    /** A food just created in the editor, whose amount the search page asks for next. */
    var foodToLog by foodToLogState
    /** The sentence a meal was read from, for the search it goes back to. */
    var mealWords by mealWordsState
}

@Composable
internal fun rememberAppShellUiState(): AppShellUiState {
    val overlay = rememberSaveable { mutableStateOf(ShellOverlay.NONE) }
    val bodyDataTab = rememberSaveable { mutableIntStateOf(0) }
    val bodyChartMetric = rememberSaveable { mutableStateOf("weight") }
    val bodyChartRange = rememberSaveable { mutableStateOf(BodyChartRange.WEEK) }
    val sessionInset = remember { mutableStateOf(0.dp) }
    val foodToLog = rememberSaveable { mutableStateOf("") }
    val mealWords = rememberSaveable { mutableStateOf("") }
    val dashboardList = rememberLazyListState()
    return remember(
        overlay,
        bodyDataTab,
        bodyChartMetric,
        bodyChartRange,
        sessionInset,
        foodToLog,
        mealWords,
        dashboardList,
    ) {
        AppShellUiState(
            overlay, bodyDataTab, bodyChartMetric, bodyChartRange, sessionInset,
            foodToLog, mealWords, dashboardList,
        )
    }
}

internal enum class ShellOverlay { NONE, SHORTCUTS, WEIGHT, EDIT_SHORTCUTS, WORKOUT, HEALTH, GOALS, UPDATES }
