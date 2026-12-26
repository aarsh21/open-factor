package org.openfactor.app

/** A null split makes a new week. An existing week must still match the one shown before replacing a day. */
data class TemplatePlacement(val split: TemplateSplit?, val day: Int)

class TemplateImport internal constructor(private val before: AppData, private val saved: AppData) {
    private val restore = RestoreUndo(before, saved)

    /** Don't strand an exercise that has since been used, or pull a template out of a new split or workout. */
    fun possible(now: AppData): Boolean = restore.possible(now) && now.templateSplits == saved.templateSplits &&
        now.active == saved.active && now.history == saved.history && now.workoutDraft == saved.workoutDraft &&
        now.pastWorkoutEdit == saved.pastWorkoutEdit && now.favorites == saved.favorites && now.exerciseDefaults == saved.exerciseDefaults

    internal fun undone(now: AppData): AppData = if (possible(now)) restore.undone(now) else now
}

/** One durable write for the template, any custom exercises it needs and its optional place in the week. */
fun WorkoutCommands.addTemplate(file: SharedTemplate, placement: TemplatePlacement? = null): TemplateImport? {
    var result: TemplateImport? = null
    update { data ->
        val split = placement?.split
        if (placement != null && (placement.day !in 0..6 || (split != null && split !in data.templateSplits))) return@update data
        if (data.routines.any { it.id == file.routine.id }) return@update data

        val newExercises = mutableListOf<Exercise>()
        val mapped = mutableMapOf<String, String>()
        for (exercise in file.custom) {
            // Two exercises with the same name may have different metrics. Never merge on name alone.
            val same = data.customExercises.find { it.id !in mapped.values && it == exercise.copy(id = it.id) }
            if (same == null) newExercises.add(exercise) else mapped[exercise.id] = same.id
        }
        val targets = file.routine.prescriptions.map { it.copy(exerciseId = mapped[it.exerciseId] ?: it.exerciseId) }
        val routine = file.routine.copy(exerciseIds = targets.map { it.exerciseId }, prescriptions = targets)
        val catalog = exercises(data)
        if (newExercises.any { added -> catalog.any { it.id == added.id } } ||
            routine.validationError(catalog + newExercises) != null) return@update data
        val added = data.copy(routines = data.routines + routine, customExercises = data.customExercises + newExercises)
        val saved = if (placement == null) added else {
            val week = split ?: TemplateSplit(name = "", days = List(7) { null })
            added.withSavedSplit(week.copy(days = week.days.mapIndexed { index, id -> if (index == placement.day) routine.id else id }))
        }
        result = TemplateImport(data, saved)
        saved
    }
    return result
}

fun WorkoutCommands.undoTemplateImport(undo: TemplateImport) = update { undo.undone(it) }
