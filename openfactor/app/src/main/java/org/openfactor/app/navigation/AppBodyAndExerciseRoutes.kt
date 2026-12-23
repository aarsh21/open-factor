package org.openfactor.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AppBodyAndExerciseRoutes(actions: AppScreenActions, screen: AppScreen) {
    val ctx = actions.ctx
    when (screen) {
        AppScreen.Profile -> ProfileEditor(ctx.data, ctx.vm) { actions.go(ctx.navigator.root) }
        AppScreen.BodyData -> {
            BodyDataScreen(
                ctx.data, ctx.ui.bodyDataTab, { ctx.ui.bodyDataTab = it }, { actions.go(ctx.navigator.root) },
                { actions.go(AppScreen.WeightEntry(it)) },
                { actions.go(MeasurementEntry(it, screen)) },
                // A photo on its way in is saved into its day first; an editor opened meanwhile would put the day back without it.
                { if (!ctx.poseCamera.busy) actions.go(PhotoEntry(it, screen)) }, ctx.poseCamera::take, ctx.vm.photoStore,
                {
                    ctx.ui.bodyChartMetric = if (ctx.ui.bodyDataTab == 1) BodyMeasurement.NECK.key else "weight"
                    actions.go(AppScreen.BodyCharts)
                },
            )
        }
        AppScreen.BodyCharts -> BodyChartScreen(
            ctx.data, ctx.ui.bodyChartMetric, ctx.ui.bodyChartRange,
            { ctx.ui.bodyChartMetric = it }, { ctx.ui.bodyChartRange = it }, { actions.go(AppScreen.BodyData) },
            onDismissTutorial = {
                runPersistenceAction { ctx.vm.commands.settings { it.copy(dismissedTutorials = it.dismissedTutorials + "bodyCharts") } }
            },
            onLogWeight = { ctx.ui.quickWeight = true },
        )
        is AppScreen.WeightEntry -> key(screen.entryId) {
            ScaleWeightEditor(
                ctx.data.scaleWeights.find { it.id == screen.entryId }, ctx.data.preferences.pounds,
                { actions.go(AppScreen.BodyData) },
                { ctx.vm.commands.saveScaleWeight(it); ctx.ui.bodyDataTab = 0; actions.go(AppScreen.BodyData) },
                { ctx.vm.commands.deleteScaleWeight(screen.entryId); ctx.ui.bodyDataTab = 0; actions.go(AppScreen.BodyData) },
            )
        }
        AppScreen.Programs ->
            ProgramLibrary(
                ctx.data,
                ctx.vm,
                { actions.go(ctx.navigator.root) },
                {
                    if (ctx.data.programDraft != null) actions.go(AppScreen.ProgramEditor())
                    else { runPersistenceAction {
                        ctx.vm.commands.beginProgram(
                            TrainingProgram(
                                name =
                                    java.time.LocalDate.now()
                                        .format(
                                            java.time.format.DateTimeFormatter
                                                .ofPattern("d MMM yyyy")
                                        )
                            )
                        )
                        actions.go(AppScreen.ProgramSetup)
                    } }
                },
                { actions.go(AppScreen.ProgramEditor()) },
                { program, day, cycle ->
                    runPersistenceAction {
                        if (ctx.vm.commands.startProgramDay(program, day, cycle)) actions.go(AppScreen.Session())
                        else ctx.ui.shortcuts = true
                    }
                },
            )
        AppScreen.ProgramSetup ->
            ctx.data.programDraft?.let {
                ProgramSetup(
                    it,
                    ctx.vm,
                    actions::back,
                    { actions.go(AppScreen.ProgramEditor()) },
                )
            } ?: run {
                // Confirm against the latest snapshot: collected state can trail a just-made edit.
                LaunchedEffect(Unit) { if (ctx.vm.data.value.programDraft == null) actions.go(AppScreen.Programs) }
            }
        is AppScreen.ProgramEditor ->
            ProgramEditor(
                ctx.data,
                screen.selectedDayId,
                { actions.go(screen.copy(selectedDayId = it)) },
                ctx.exercises,
                ctx.vm,
                actions::back,
                { day ->
                    actions.go(AppScreen.ProgramPicker(day, screen.copy(selectedDayId = day)))
                },
                { actions.go(AppScreen.Programs) },
            )
        is AppScreen.ProgramPicker -> ctx.routeState.SaveableStateProvider("program-picker:${screen.dayId}") {
            ExerciseLibrary(
                ctx.exercises,
                ctx.data.favorites,
                ctx.vm.commands::favorite,
                actions::openExercise,
                actions::pickExercise,
                onBack = actions::back,
                onCustom = actions::openCustom,
                picking = true,
                gyms = ctx.data.gyms,
                equipmentCatalog = ctx.vm.equipmentCatalog,
            )
        }
        is AppScreen.Gyms ->
            GymProfilesScreen(ctx.data, ctx.vm, actions::back) {
                actions.go(AppScreen.Gym(it, screen))
            }
        is AppScreen.Gym ->
            ctx.data.gyms
                .firstOrNull { it.id == screen.gymId }
                ?.let { gym ->
                    GymEditorScreen(gym, ctx.data, ctx.vm, actions::back) { actions.go(screen.copy(gymId = it)) }
                } ?: run {
                    LaunchedEffect(Unit) { if (ctx.vm.data.value.gyms.none { it.id == screen.gymId }) actions.go(screen.returnTo) }
                }
        AppScreen.Levels -> ctx.routeState.SaveableStateProvider("levels") {
            LevelsScreen(ctx.data, ctx.exercises, { actions.go(ctx.navigator.root) }, onExercise = {
                actions.openExercise(it)
            })
        }
        is AppScreen.ExerciseSettings -> ctx.exercises.firstOrNull { it.id == screen.exerciseId }?.let { e ->
            ExerciseSettingsScreen(
                e, ctx.data.exerciseDefaults[e.id] ?: ExerciseDefaults(), ctx.data.preferences.restSeconds,
                actions::back, { value -> ctx.vm.commands.saveExerciseDefaults(e.id, value) }, { ctx.ui.exerciseInfo = true },
                { ctx.navigator.openCustom(screen, e.id) },
                { value -> ctx.vm.commands.archiveExercise(e.id, value) },
            )
            if (ctx.ui.exerciseInfo) ModalBottomSheet(
                onDismissRequest = { ctx.ui.exerciseInfo = false },
                sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
                containerColor = OF.background, dragHandle = null,
            ) {
                Box(Modifier.fillMaxHeight(.95f)) {
                    ExerciseDetail(e, ctx.data, ctx.vm, { ctx.ui.exerciseInfo = false }, null, closeable = true)
                }
            }
        } ?: run {
            // The detail it returns to would be missing too.
            LaunchedEffect(Unit) { if (ctx.vm.exercises().none { it.id == screen.exerciseId }) actions.go(screen.returnTo.returnTo) }
        }
        is AppScreen.Exercise ->
            ctx.exercises
                .firstOrNull { it.id == screen.exerciseId }
                ?.let { e ->
                    ExerciseDetail(
                        e,
                        ctx.data,
                        ctx.vm,
                        actions::back,
                        { ctx.navigator.pickExercise(e.id, screen, ctx.navigationWorkouts) },
                        onSettings = {
                            actions.go(AppScreen.ExerciseSettings(e.id, screen))
                        },
                        onOpenWorkout = { actions.go(AppScreen.HistoryDetail(it, screen)) },
                    )
                } ?: run {
                    LaunchedEffect(Unit) { if (ctx.vm.exercises().none { it.id == screen.exerciseId }) actions.go(screen.returnTo) }
                }
        else -> Unit
    }
}
