package org.openfactor.app

import java.time.LocalDate

/** The poses this person keeps, in the order they are taken. */
internal fun Preferences.photoPositions() = PhotoPosition.entries.filter { dataVisibility.isVisible(it.key + "Photo") }

/** The record a photo taken today goes into. */
internal fun List<ProgressPhotoRecord>.of(day: LocalDate): ProgressPhotoRecord? = firstOrNull { it.date == day }

/** A photo that was taken is a photo that is saved: today's record gains the pose, and Undo takes it out again. */
internal class PhotoActions(
    private val vm: WorkoutViewModel,
    private val feel: Feel,
    private val offerUndo: (String, (AppData) -> Boolean, () -> Boolean) -> kotlinx.coroutines.Job,
) {
    /** False when it could not be saved: the camera then still has the picture. */
    fun keep(position: PhotoPosition, reference: String, today: LocalDate = LocalDate.now()): Boolean {
        val commands = vm.commands
        val change = commands.withSnapshot { data ->
            val before = data.progressPhotos.of(today)
            val record = before ?: ProgressPhotoRecord(date = today, photos = emptyMap())
            val after = record.copy(photos = record.photos + (position to reference))
            val previous = before?.photos?.get(position)?.takeUnless { it == reference }
            // Saving triggers cleanup synchronously. Keep a replaced original until the offer ends.
            val pin = previous?.let { vm.photoStore.retain(setOf(it)) }
            try {
                commands.saveProgressPhotos(after)
                Change(before, after, pin)
            } catch (_: Exception) {
                pin?.close()
                null
            }
        } ?: return false
        feel.play(Touch.LOGGED)
        offerUndo("${position.label} photo saved", { data -> change.after in data.progressPhotos }) {
            runPersistenceAction {
                commands.withSnapshot { data ->
                    if (change.after !in data.progressPhotos) return@withSnapshot
                    if (change.before == null) commands.deleteProgressPhotos(change.after.id)
                    else commands.saveProgressPhotos(change.before)
                    feel.play(Touch.UNDONE)
                }
            }
        }.invokeOnCompletion { change.pin?.let(vm::releasePhotoReader) }
        return true
    }

    private class Change(val before: ProgressPhotoRecord?, val after: ProgressPhotoRecord, val pin: java.io.Closeable?)
}
