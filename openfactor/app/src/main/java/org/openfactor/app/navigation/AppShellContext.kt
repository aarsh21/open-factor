package org.openfactor.app

import android.content.Context
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.State
import androidx.compose.runtime.saveable.SaveableStateHolder
import kotlinx.coroutines.CoroutineScope

internal class AppShellContext(
    val vm: WorkoutViewModel,
    private val dataState: State<AppData>,
    val exercises: List<Exercise>,
    val navigator: AppNavigator,
    val navigationWorkouts: NavigationWorkoutActions,
    val routeState: SaveableStateHolder,
    val snackbar: SnackbarHostState,
    val scope: CoroutineScope,
    val context: Context,
    val ui: AppShellUiState,
    /** Here and not on its page, so a photo is saved even when the page is left while it is copied. */
    val poseCamera: PoseCamera?,
    val offerUndo: OfferUndo,
) {
    /** Read by the route that needs it: passing the value here would recompose the shell on every typed digit. */
    val data: AppData get() = dataState.value

    fun actions(screen: AppScreen) = AppScreenActions(this, screen)
}

/** A message, how long Undo still makes sense, and Undo itself: false when it could not be saved. */
typealias OfferUndo = (String, (AppData) -> Boolean, suspend () -> Boolean) -> Unit

internal class AppScreenActions(
    val ctx: AppShellContext,
    val screen: AppScreen,
) {
    fun go(to: AppDestination) = ctx.navigator.navigateFrom(screen, to)
    fun back() = ctx.navigator.back(screen)
    fun openExercise(id: String) = ctx.navigator.openExercise(id, screen)
    fun openCustom() = ctx.navigator.openCustom(screen)
    fun editTemplate(routine: Routine? = null) = ctx.navigator.editTemplate(routine?.id, newId(), screen)
    fun deleteTemplate(id: String) {
        val removal = ctx.vm.commands.deleteRoutine(id) ?: return
        ctx.offerUndo("${removal.routine.name} deleted", { it.canUndoRoutineRemoval(removal) }) { runPersistenceAction { ctx.vm.commands.undoRoutineRemoval(removal) } }
    }
    fun pickExercise(id: String) = ctx.navigator.pickExercise(id, screen, ctx.navigationWorkouts)
}
