package org.openfactor.app

data class WorkoutDraft(
    val name: String = "Workout",
    val exercises: List<SessionExercise> = emptyList(),
    val gymId: String? = null,
    val notes: String = "",
)

fun AppData.startWorkoutDraft(now: Long): AppData {
    val draft = workoutDraft ?: return this
    if (draftPhase != DraftPhase.READY) return this
    return copy(
        active = Workout(
            name = draft.name,
            startedAt = now,
            exercises = draft.exercises,
            selectedExerciseId = draft.exercises.firstOrNull()?.id,
            gymId = draft.gymId,
            notes = draft.notes,
        ),
        workoutDraft = null,
    )
}

enum class DraftPhase { ABSENT, READY, WAITING_FOR_SESSION }

val AppData.draftPhase: DraftPhase get() = when {
    workoutDraft == null -> DraftPhase.ABSENT
    active != null -> DraftPhase.WAITING_FOR_SESSION
    else -> DraftPhase.READY
}

enum class HistoryAction { UNAVAILABLE, RESUME, REPEAT }

/** A stale summary cannot repeat a changed workout or open an empty logger. Another name is still the same workout. */
fun AppData.historyAction(expected: Workout): HistoryAction = when {
    history.none { it.copy(name = expected.name) == expected } -> HistoryAction.UNAVAILABLE
    active != null -> HistoryAction.RESUME
    else -> HistoryAction.REPEAT
}

fun WorkoutCommands.openFromHistory(expected: Workout): Boolean = withSnapshot { data ->
    when (data.historyAction(expected)) {
        HistoryAction.UNAVAILABLE -> false
        HistoryAction.RESUME -> true
        HistoryAction.REPEAT -> { repeatWorkout(expected.id); true }
    }
}
