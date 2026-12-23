package org.openfactor.app

import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import java.time.LocalDate

/** The poses this person keeps, in the order they are taken. */
internal fun Preferences.photoPositions() = PhotoPosition.entries.filter { dataVisibility.isVisible(it.key + "Photo") }

/** The record a photo taken today goes into. */
internal fun List<ProgressPhotoRecord>.of(day: LocalDate): ProgressPhotoRecord? = firstOrNull { it.date == day }

/** A photo that was taken is a photo that is saved: today's record gains the pose, and Undo takes it out again. */
internal class PhotoActions(
    private val vm: WorkoutViewModel,
    private val feel: Feel,
    private val snackbar: SnackbarHostState,
    private val offerUndo: (String, (AppData) -> Boolean, () -> Boolean) -> Unit,
) {
    /** Stays until it is answered: the camera's file is the only copy there is. */
    suspend fun askAgain(problem: String): Boolean =
        snackbar.showSnackbar(problem, "Try again", withDismissAction = true, duration = SnackbarDuration.Indefinite) == SnackbarResult.ActionPerformed

    /** False asks the camera for the same picture again: it could not be saved, and the person wants another try. */
    suspend fun keep(position: PhotoPosition, reference: String, today: LocalDate = LocalDate.now()): Boolean {
        val before = vm.data.value.progressPhotos.of(today)
        val after = (before ?: ProgressPhotoRecord(date = today, photos = emptyMap())).let { it.copy(photos = it.photos + (position to reference)) }
        if (runCatching { vm.commands.saveProgressPhotos(after) }.isFailure) return !askAgain("${position.label} photo isn’t saved. Free up storage and try again.")
        feel.play(Touch.LOGGED)
        offerUndo("${position.label} photo saved", { data -> data.progressPhotos.any { it == after } }) {
            runPersistenceAction {
                if (before == null) vm.commands.deleteProgressPhotos(after.id) else vm.commands.saveProgressPhotos(before)
                vm.cleanPhotos()
                feel.play(Touch.UNDONE)
            }
        }
        return true
    }
}
