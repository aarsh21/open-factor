package org.openfactor.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier

@Composable
internal fun AppTrainingRoutes(actions: AppScreenActions, screen: AppScreen) {
    val ctx = actions.ctx
    fun saveTemplate(target: Routine) {
        val routine = target.copy(id = newId())
        var added = false
        if (runPersistenceAction { added = ctx.vm.commands.saveRoutine(routine) == null } && added) {
            ctx.offerUndo("Template saved", { data ->
                routine in data.routines && data.templateSplits.none { routine.id in it.days } && data.active?.routineId != routine.id
            }) { runPersistenceAction { ctx.vm.commands.deleteRoutine(routine.id) } }
        }
    }
    when (screen) {
        AppScreen.SessionPicker -> ctx.routeState.SaveableStateProvider("picker") {
            ExerciseLibrary(
                ctx.exercises,
                ctx.data.favorites,
                ctx.vm.commands::favorite,
                actions::openExercise,
                actions::pickExercise,
                onBack = { actions.go(AppScreen.Session()) },
                onCustom = actions::openCustom,
                picking = true,
                gyms = ctx.data.gyms,
                equipmentCatalog = ctx.vm.equipmentCatalog,
            )
        }
        is AppScreen.SwapPicker -> ctx.routeState.SaveableStateProvider("swap-picker:${screen.entryId}") {
            ExerciseLibrary(
                ctx.exercises,
                ctx.data.favorites,
                ctx.vm.commands::favorite,
                actions::openExercise,
                actions::pickExercise,
                onBack = { actions.go(AppScreen.Session()) },
                onCustom = actions::openCustom,
                picking = true,
                gyms = ctx.data.gyms,
                equipmentCatalog = ctx.vm.equipmentCatalog,
                pickTitle = "Swap exercise",
            )
        }
        is AppScreen.CustomExercise -> {
            val source = remember(screen.duplicateExerciseId) { ctx.exercises.find { it.id == screen.duplicateExerciseId } }
            // A duplicate's bundled instructions are read on a worker; the form opens once they arrive.
            val instructions = source?.let { rememberExerciseInstructions(it) }
            if (source == null || instructions != null) {
                val initial = remember(source, instructions) {
                    source?.let { e ->
                        val (resistance, support) = ctx.vm.equipmentCatalog.requirementsFor(e)
                        e.duplicateDraft(resistance, support, instructions.orEmpty())
                    }
                }
                CustomExercise(ctx.data, ctx.vm.equipmentCatalog, actions::back, initial) { draft ->
                    val id = ctx.vm.commands.addCustom(draft)
                    ctx.navigator.customCreated(id, screen)
                }
            } else Box(Modifier.fillMaxSize().background(OF.background))
        }
        AppScreen.DraftPicker -> ctx.routeState.SaveableStateProvider("draft-picker") {
            ExerciseLibrary(
                ctx.exercises,
                ctx.data.favorites,
                ctx.vm.commands::favorite,
                actions::openExercise,
                actions::pickExercise,
                onBack = { actions.go(AppScreen.WorkoutDraft) },
                onCustom = actions::openCustom,
                picking = true,
                gyms = ctx.data.gyms,
                equipmentCatalog = ctx.vm.equipmentCatalog,
            )
        }
        AppScreen.WorkoutDraft ->
            ctx.data.workoutDraft?.let { draft ->
                WorkoutComposition(
                    draft,
                    ctx.exercises,
                    ctx.data.gyms,
                    ctx.vm.commands::editWorkoutDraft,
                    onBack = { actions.go(ctx.navigator.root) },
                    onAdd = { actions.go(AppScreen.DraftPicker) },
                    onDetail = actions::openExercise,
                    onStart = {
                        runPersistenceAction { if (ctx.vm.commands.startWorkoutDraft(draft)) actions.go(AppScreen.Session()) }
                    },
                    onDiscard = { runPersistenceAction { ctx.vm.commands.discardWorkoutDraft(draft); actions.go(ctx.navigator.root) } },
                    canStart = ctx.data.draftPhase == DraftPhase.READY,
                )
            } ?: run { LaunchedEffect(Unit) { actions.go(ctx.navigator.root) } }
        is AppScreen.Session ->
            WorkoutSession(
                ctx.data,
                ctx.exercises,
                ctx.vm,
                onBack = { actions.go(ctx.navigator.root) },
                onAdd = { actions.go(AppScreen.SessionPicker) },
                onSaveTemplate = ::saveTemplate,
                onExercise = actions::openExercise,
                onWorkoutSettings = { ctx.ui.overlay = ShellOverlay.WORKOUT },
                onGymSettings = {
                    actions.go(AppScreen.Gyms(screen))
                },
                onOpenWorkout = { actions.go(AppScreen.HistoryDetail(it, screen)) },
                onSwapSearch = { ctx.navigator.openSwapPicker(it, screen) },
                swapPick = screen.swap?.let { it.entryId to it.exerciseId },
                onSwapPickHandled = { screen.swap?.let(ctx.navigator::consumeSwap) },
                onExerciseSwapped = { undo, title ->
                    ctx.offerUndo("Swapped for $title", { it.canUndoExerciseSwap(undo) }) { runPersistenceAction { ctx.vm.commands.undoExerciseSwap(undo) } }
                },
                undoOffered = ctx.snackbar.currentSnackbarData != null,
                onBottomInset = { ctx.ui.sessionInset = it },
                onSetRemoved = { undo, label ->
                    ctx.offerUndo("$label removed", { it.canUndoSetRemoval(undo) }) { runPersistenceAction { ctx.vm.commands.undoSetRemoval(undo) } }
                },
            )
        AppScreen.History ->
            HistoryScreen(
                ctx.data.history, ctx.exercises, { actions.go(ctx.navigator.root) },
                onDetail = { actions.go(AppScreen.HistoryDetail(it, screen)) },
                onSaveTemplate = ::saveTemplate,
                prefs = ctx.data.preferences,
                onRepeat = if (ctx.data.active == null) ({ id ->
                    ctx.data.history.find { it.id == id }?.let { workout ->
                        runPersistenceAction {
                            ctx.vm.commands.repeatWorkout(workout.id)
                            actions.go(AppScreen.Session())
                        }
                    }
                }) else null,
                onStart = {
                    runPersistenceAction { ctx.navigator.prepareOrResumeWorkout(ctx.navigationWorkouts, screen) }
                },
            )
        is AppScreen.HistoryDetail ->
            ctx.data.history
                .firstOrNull { it.id == screen.workoutId }
                ?.let { w ->
                    WorkoutSummary(
                        w,
                        ctx.exercises,
                        ctx.data.preferences,
                        actions::back,
                        {
                            runPersistenceAction {
                                if (ctx.vm.commands.openFromHistory(w)) actions.go(AppScreen.Session())
                            }
                        },
                        {
                            runPersistenceAction {
                                ctx.vm.commands.deleteWorkout(w.id, w)
                                actions.go(AppScreen.History)
                            }
                        },
                        onSaveTemplate = ::saveTemplate,
                        repeatLabel = if (ctx.data.historyAction(w) == HistoryAction.RESUME) "Resume active workout" else "Repeat workout",
                        onEdit = { runPersistenceAction { ctx.vm.commands.beginPastWorkoutEdit(w.id); actions.go(AppScreen.HistoryEdit(screen)) } },
                        onRename = { name ->
                            if (runPersistenceAction { ctx.vm.commands.renameWorkout(w.id, name) }) {
                                val now = ctx.vm.data.value.history.find { it.id == w.id }?.name
                                if (now != w.name) ctx.offerUndo("Workout renamed", { data -> data.history.any { it.id == w.id && it.name == now } }) {
                                    runPersistenceAction { if (now != null) ctx.vm.commands.undoRename(w.id, now, w.name) }
                                }
                            }
                        },
                        onTimes = { after ->
                            if (after != w && runPersistenceAction { ctx.vm.commands.changeWorkoutTimes(w, after) })
                                ctx.offerUndo("Time changed", { data -> data.withWorkoutTimes(after, w) != data }) {
                                    runPersistenceAction { ctx.vm.commands.changeWorkoutTimes(after, w) }
                                }
                        },
                        history = ctx.data.history,
                        onBottomInset = { ctx.ui.summaryInset = it },
                        onDone = if (rememberJustFinished(w)) ({ actions.go(AppScreen.Root(AppTab.WORKOUT)) }) else null,
                    )
                } ?: run { LaunchedEffect(Unit) { actions.go(AppScreen.History) } }
        is AppScreen.HistoryEdit -> ctx.data.pastWorkoutEdit?.takeIf { it.original.id == screen.workoutId }?.let { edit ->
            PastWorkoutEditor(edit, ctx.exercises, ctx.data, ctx.vm,
                onChange = ctx.vm.commands::editPastWorkout,
                onDiscard = { runPersistenceAction { ctx.vm.commands.discardPastWorkoutEdit(); actions.go(screen.returnTo) } },
                onSave = ctx.vm.commands::savePastWorkoutEdit,
                onSaved = { actions.go(screen.returnTo) },
                onRemoved = { label, before, after ->
                    ctx.offerUndo("$label removed", { it.pastWorkoutEdit?.edited == after }) {
                        runPersistenceAction { ctx.vm.commands.editPastWorkout { now -> if (now == after) before else now } }
                    }
                },
                onBottomInset = { ctx.ui.sessionInset = it },
            )
        } ?: run { LaunchedEffect(Unit) { actions.go(AppScreen.History) } }
        AppScreen.Templates -> ctx.routeState.SaveableStateProvider("template-library") {
            TemplateLibraryScreen(ctx.data, ctx.exercises, { actions.go(ctx.navigator.root) }, TemplateLibraryActions(
                onCreate = { actions.editTemplate() },
                onEdit = { actions.editTemplate(it) },
                onStart = { routine, split, day -> ctx.vm.commands.startRoutine(routine.id, split, day).also { if (it == null) actions.go(AppScreen.Session()) } },
                onInstall = ctx.vm.commands::installSplit, onDelete = actions::deleteTemplate,
                onSaveSplit = ctx.vm.commands::saveSplit,
                onOpen = ctx.vm.templateInbox::open,
                onDeleteSplit = { split ->
                    ctx.vm.commands.deleteSplit(split.id)?.let { removal ->
                        ctx.offerUndo("${split.name} deleted", { it.canUndoSplitRemoval(removal) }) { runPersistenceAction { ctx.vm.commands.undoSplitRemoval(removal) } }
                    }
                }))
        }
        is AppScreen.RoutineEditor -> key(screen.draftKey) {
            TemplateEditor(ctx.data.routines.find { it.id == screen.routineId }, ctx.exercises,
                onBack = actions::back,
                onSave = { routine -> ctx.vm.commands.saveRoutine(routine).also { if (it == null) ctx.navigator.templateSaved(screen) } },
                favorites = ctx.data.favorites, onFavorite = ctx.vm.commands::favorite,
                gyms = ctx.data.gyms, equipmentCatalog = ctx.vm.equipmentCatalog,
                preview = { exercise, close, add ->
                    ExerciseDetail(exercise, ctx.data, ctx.vm, close, add, closeable = true)
                })
        }
        else -> Unit
    }
}
