package org.openfactor.app

import androidx.compose.runtime.Composable

@Composable
internal fun AppScreenRoutes(ctx: AppShellContext, screen: AppScreen) {
    val actions = ctx.actions(screen)
    when (screen) {
        AppScreen.Profile, AppScreen.BodyData, AppScreen.BodyCharts, is AppScreen.WeightEntry,
        AppScreen.Programs, AppScreen.ProgramSetup, is AppScreen.ProgramEditor, is AppScreen.ProgramPicker,
        is AppScreen.Gyms, is AppScreen.Gym, AppScreen.Levels, is AppScreen.ExerciseSettings,
        is AppScreen.Exercise -> AppBodyAndExerciseRoutes(actions, screen)
        AppScreen.SessionPicker, is AppScreen.SwapPicker, is AppScreen.CustomExercise, AppScreen.DraftPicker,
        AppScreen.WorkoutDraft, is AppScreen.Session, AppScreen.History, is AppScreen.HistoryDetail,
        is AppScreen.HistoryEdit, AppScreen.Templates, is AppScreen.RoutineEditor ->
            AppTrainingRoutes(actions, screen)
        is AppScreen.FoodSearch, is AppScreen.FoodEditor, is AppScreen.FoodMeal -> AppFoodRoutes(actions, screen)
        is AppScreen.Root -> AppRootRoute(actions, screen)
    }
}
