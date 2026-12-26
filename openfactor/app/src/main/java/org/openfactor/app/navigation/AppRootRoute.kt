package org.openfactor.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import kotlinx.coroutines.launch

@Composable
internal fun AppRootRoute(actions: AppScreenActions, screen: AppScreen.Root) {
    val ctx = actions.ctx
    // While Food has its place in the bar, every root heading carries the way to Settings.
    val settings: (() -> Unit)? = if (ctx.data.preferences.foodTracking) ({ actions.go(AppScreen.Root(AppTab.SETTINGS, screen.tab.takeIf { it != AppTab.SETTINGS })) }) else null
    CompositionLocalProvider(LocalOpenSettings provides settings) { RootTab(actions, screen) }
}

@Composable
private fun RootTab(actions: AppScreenActions, screen: AppScreen.Root) {
    val ctx = actions.ctx
    when (screen.tab) {
        AppTab.DASHBOARD ->
            DashboardScreen(
                ctx.data,
                ctx.exercises,
                ctx.vm,
                onWorkout = { actions.go(AppScreen.Root(AppTab.WORKOUT)) },
                onHistory = { actions.go(AppScreen.History) },
                onStart = { ctx.ui.overlay = ShellOverlay.SHORTCUTS },
                onResume = { actions.go(AppScreen.Session()) },
                onBodyData = {
                    ctx.ui.bodyDataTab = 0
                    actions.go(AppScreen.BodyData)
                },
                onLogWeight = { ctx.ui.overlay = ShellOverlay.WEIGHT },
                onHealthConnect = if (ctx.vm.isLarp) null else ({ ctx.ui.overlay = ShellOverlay.HEALTH }),
                onLogFood = { ctx.navigator.logFood(screen) },
                onPhotos = if (ctx.vm.isLarp) null else ({ ctx.ui.bodyDataTab = 2; actions.go(AppScreen.BodyData) }),
                list = ctx.ui.dashboardList,
            )
        AppTab.FOOD -> ctx.routeState.SaveableStateProvider("food-day") { FoodDayRoute(actions, screen) }
        AppTab.WORKOUT -> ctx.routeState.SaveableStateProvider("workout-home") {
            // Starting a workout changes this page in the same tap that leaves it. Hold what was tapped
            // while it slides away, instead of flashing "In progress" on the way out.
            val held = remember { arrayOf(ctx.data) }
            if (ctx.navigator.contentScreen is AppScreen.Root) held[0] = ctx.data
            fun start(routine: Routine, splitId: String? = null, day: Int = 0) = runPersistenceAction {
                val failure = ctx.vm.commands.startRoutine(routine.id, splitId, day)
                if (failure == null) actions.go(AppScreen.Session())
                else ctx.scope.launch { ctx.snackbar.showSnackbar(failure) }
            }
            WorkoutHome(
                held[0],
                ctx.exercises,
                onStart = { runPersistenceAction { ctx.navigator.startWorkout(ctx.navigationWorkouts, screen) } },
                onResume = { actions.go(AppScreen.Session()) },
                onExercise = actions::openExercise,
                onRoutine = { start(it) },
                onUpNext = { start(it.routine, it.splitId, it.day) },
                onNewRoutine = { actions.editTemplate() },
                onTemplates = { actions.go(AppScreen.Templates) },
                onEditRoutine = { actions.editTemplate(it) },
                onDeleteRoutine = actions::deleteTemplate,
                onDraft = { actions.go(AppScreen.WorkoutDraft) },
                onHistory = { actions.go(AppScreen.History) },
                onOpenWorkout = { actions.go(AppScreen.HistoryDetail(it, screen)) },
            )
        }
        AppTab.EXERCISES -> ctx.routeState.SaveableStateProvider("exercise-library") {
            ExerciseLibrary(
                ctx.exercises,
                ctx.data.favorites,
                ctx.vm.commands::favorite,
                actions::openExercise,
                videoPolicy = ctx.data.preferences.videoStreaming.takeIf { ctx.navigator.destination == screen },
                onCustom = actions::openCustom,
                gyms = ctx.data.gyms,
                equipmentCatalog = ctx.vm.equipmentCatalog,
                performedIds = remember(ctx.data.history) { performedExercises(ctx.data.history) },
                deprioritizedIds = remember(ctx.data.exerciseDefaults) { ctx.data.exerciseDefaults.filterValues { it.doNotRecommend }.keys },
                modifiedIds = remember(ctx.data.exerciseDefaults) { ctx.data.exerciseDefaults.filterValues { it.hasOverrides }.keys },
            )
        }
        AppTab.SETTINGS ->
            SettingsScreen(
                ctx.data.preferences,
                ctx.vm,
                ctx.snackbar,
                onBack = if (screen.showsBar) null else actions::back,
                onFoodGoals = { ctx.ui.overlay = ShellOverlay.GOALS },
                onUpdates = { ctx.ui.overlay = ShellOverlay.UPDATES },
                offerUndo = ctx.offerUndo,
                onProfile = { actions.go(AppScreen.Profile) },
                onExercises = { actions.go(AppScreen.Root(AppTab.EXERCISES)) },
                onHistory = { actions.go(AppScreen.History) },
                onBodyData = { actions.go(AppScreen.BodyData) },
                onGyms = {
                    actions.go(AppScreen.Gyms(screen))
                },
                integrationSettings = {
                    if (healthConnectAvailability(ctx.context) != HealthConnectAvailability.UNAVAILABLE)
                        HealthConnectSettingsRow { ctx.ui.overlay = ShellOverlay.HEALTH }
                },
            )
        }
}
