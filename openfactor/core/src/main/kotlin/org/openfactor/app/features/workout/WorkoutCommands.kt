package org.openfactor.app

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Local product operations. Android supplies storage, catalog, clock and host side effects. */
class WorkoutCommands(
    initial: AppData,
    scope: CoroutineScope,
    write: (AppData) -> Unit,
    private val catalog: () -> List<Exercise> = { emptyList() },
    internal val equipmentPreset: (String) -> Set<String> = { emptySet() },
    private val equipmentItems: () -> List<EquipmentItem> = { emptyList() },
    internal val nowMillis: () -> Long = System::currentTimeMillis,
    private val requirePhotoFiles: (AppData) -> Unit = { require(it.photoReferences().isEmpty()) { "A photo store is required" } },
    private val onPublished: (AppData, AppData) -> Unit = { _, _ -> },
    onDeferredFailure: (Throwable) -> Unit = {},
) {
    private val _data = MutableStateFlow(initial)
    val data = _data.asStateFlow()
    private val saver = CoalescedSaver<AppData>(TYPED_SAVE_DELAY_MS, scope, onDeferredFailure, write)
    val persistence = saver.state
    private var healthGeneration = 0L

    @Synchronized fun healthSyncGeneration(): Long = healthGeneration

    @Synchronized fun importHealthConnectSyncIfCurrent(sync: HealthConnectSyncData, expectedGeneration: Long): Boolean {
        if (expectedGeneration != healthGeneration) return false
        importHealthConnectSync(sync)
        return true
    }

    fun saveGym(gym: GymProfile): String {
        update { d ->
            d.copy(
                gyms =
                    if (d.gyms.any { it.id == gym.id })
                        d.gyms.map { if (it.id == gym.id) gym else it }
                    else d.gyms + gym
            )
        }
        return gym.id
    }

    fun defaultGym(id: String) = update { d ->
        d.copy(gyms = d.gyms.sortedBy { if (it.id == id) 0 else 1 })
    }

    fun deleteGym(id: String) = update { d ->
        if (d.gyms.size > 1) d.copy(gyms = d.gyms.filterNot { it.id == id }) else d
    }

    private class Library(val catalog: List<Exercise>, val custom: List<Exercise>) { val all = catalog + custom }
    @Volatile private var library: Library? = null

    /** The same list for as long as nothing in it changes, so what was worked out for it, like its search index, is found again. */
    fun exercises(d: AppData = _data.value): List<Exercise> {
        val catalog = catalog()
        if (d.customExercises.isEmpty()) return catalog
        val known = library?.takeIf { it.catalog === catalog && it.custom === d.customExercises }
        return (known ?: Library(catalog, d.customExercises).also { library = it }).all
    }

    /** The host calls this before its lifetime ends; failure remains observable and retryable. */
    fun flushPendingSaves(): Boolean = saver.flushQuietly()

    fun retryPendingSaves(): Boolean = saver.flushQuietly()

    fun dismissPersistenceFailure(): Boolean = saver.dismissFailure()

    @Synchronized fun <T> withSnapshot(block: (AppData) -> T): T = block(_data.value)

    /** Commit a server page through the same writer as local changes, never replacing drafts or settings. */
    @Synchronized fun installSyncedHistory(history: List<Workout>) {
        val previous = _data.value
        val editing = previous.pastWorkoutEdit?.original?.id
        require(editing == null || previous.history.find { it.id == editing } == history.find { it.id == editing })
        val next = previous.copy(history = history)
        saver.saveNow(next)
        _data.value = next
        if (previous != next) onPublished(previous, next)
    }

    /** Trusted storage adapters install attachments before replacing the durable snapshot. */
    @Synchronized fun replaceData(data: AppData, installAttachments: () -> Unit = {}) {
        installAttachments()
        saver.saveNow(data)
        val previous = _data.value
        healthGeneration++
        _data.value = data
        onPublished(previous, data)
    }

    fun ensureDefaultGym(equipmentIds: Set<String>) = update { data ->
        if (data.gyms.isNotEmpty()) data
        else data.copy(gyms = listOf(GymProfile(name = "Everything gym", equipmentIds = equipmentIds)))
    }

    /** All feature commands use this one serialized, durable publication boundary. */
    @Synchronized internal fun update(coalesce: (AppData, AppData) -> Boolean = { _, _ -> false }, block: (AppData) -> AppData) {
        val previous = _data.value
        val next = block(previous).withEffortPrompts(previous)
        if (next == previous) return
        // Only typed set values may trail on a worker; every other change is durable before it publishes.
        if (coalesce(previous, next)) saver.saveLater(next) else saver.saveNow(next)
        if (previous.healthConnect != next.healthConnect || previous.scaleWeights != next.scaleWeights) healthGeneration++
        _data.value = next
        onPublished(previous, next)
    }

    // One choke point, so every selection change (tabs, Next, auto-advance, supersets) is covered.
    private fun AppData.withEffortPrompts(previous: AppData): AppData {
        val workout = active ?: return this
        val updated = workout.withEffortPromptTransition(previous.active, preferences) { metricsFor(it, this) }
        return if (updated === workout) this else copy(active = updated)
    }

    private fun metricsFor(entry: SessionExercise, d: AppData): List<SetMetric> =
        entry.metrics(catalog().find { it.id == entry.exerciseId } ?: d.customExercises.find { it.id == entry.exerciseId })

    /** Take the decision and enqueue effort questions against one locked workout. */
    @Synchronized fun prepareFinish(workoutId: String): FinishStep {
        val data = _data.value
        val workout = data.active?.takeIf { it.id == workoutId } ?: return FinishStep.Unavailable
        if (workout.completedSets() == 0) return FinishStep.Unavailable
        val catalog = exercises(data)
        val corrections = workout.setCorrections({ metricsFor(it, data) }) { entry ->
            catalog.find { it.id == entry.exerciseId }?.title ?: entry.exerciseName ?: "Exercise"
        }
        val message = corrections.finishBlockedMessage()
        if (message != null) return FinishStep.Correct(message, corrections.first().entryId)
        return if (askEffortBeforeFinish()) FinishStep.Review else FinishStep.Confirm
    }

    /** True when an owed effort question must be answered or skipped before the finish confirmation. */
    @Synchronized fun askEffortBeforeFinish(): Boolean {
        update { d -> d.copy(active = d.active?.withEffortPromptsBeforeFinish(d.preferences) { metricsFor(it, d) }) }
        return _data.value.let { it.preferences.asksEffortOnLeave && it.active?.effortPrompts?.isNotEmpty() == true }
    }

    fun saveScaleWeight(record: ScaleWeightRecord) = update { it.withScaleWeight(record) }

    fun importHealthConnectSync(sync: HealthConnectSyncData) = update { it.withHealthConnectSync(sync) }

    /** Deleting an imported reading remembers it, so the next Health Connect sync cannot restore it. */
    fun deleteScaleWeight(id: String) = update { it.withoutScaleWeight(id) }

    fun saveBodyMeasurements(record: BodyMeasurementRecord) = update { it.withBodyMeasurements(record) }

    fun deleteBodyMeasurements(id: String) = update {
        it.copy(bodyMeasurements = it.bodyMeasurements.filterNot { record -> record.id == id })
    }

    fun saveProgressPhotos(record: ProgressPhotoRecord) {
        record.validate()
        update { data ->
            data.copy(progressPhotos = listOf(record) +
                data.progressPhotos.filterNot { it.id == record.id }).also(requirePhotoFiles)
        }
    }

    fun deleteProgressPhotos(id: String) {
        update { it.copy(progressPhotos = it.progressPhotos.filterNot { record -> record.id == id }) }
    }

    fun prepareWorkout() = update { d ->
        if (d.draftPhase != DraftPhase.ABSENT) d
        else d.copy(workoutDraft = WorkoutDraft(gymId = d.gyms.firstOrNull()?.id))
    }

    fun editWorkoutDraft(block: (WorkoutDraft) -> WorkoutDraft) = update { d ->
        d.copy(workoutDraft = d.workoutDraft?.let(block))
    }

    fun addDraftExercise(id: String) = update { d ->
        d.copy(workoutDraft = d.workoutDraft?.let {
            it.copy(exercises = it.exercises + newSessionExercise(id, d.exerciseDefaults[id]))
        })
    }

    fun discardWorkoutDraft(expected: WorkoutDraft? = null) = update {
        if (expected != null && expected != it.workoutDraft) it else it.copy(workoutDraft = null)
    }

    fun startWorkoutDraft(expected: WorkoutDraft? = null): Boolean {
        var started = false
        update { data ->
            if (data.draftPhase != DraftPhase.READY || (expected != null && data.workoutDraft != expected)) data
            else data.startWorkoutDraft(nowMillis()).also { started = true }
        }
        return started
    }

    fun start(name: String = "Workout", ids: List<String> = emptyList()) = update { data ->
        if (data.active != null) data
        else data.copy(active = Workout(
            name = name,
            startedAt = nowMillis(),
            exercises = ids.map { id -> newSessionExercise(id, data.exerciseDefaults[id]) },
        ))
    }

    fun repeatWorkout(id: String) = update { data ->
        val workout = data.history.find { it.id == id } ?: return@update data
        if (data.active != null) return@update data
        val known = exercises(data).mapTo(hashSetOf()) { it.id }
        data.copy(active = Workout(name = workout.name, startedAt = nowMillis(), exercises = workout.exercises.map { old ->
            val fresh = newSessionExercise(old.exerciseId, data.exerciseDefaults[old.exerciseId])
            if (old.exerciseId in known) fresh else fresh.copy(exerciseName = old.exerciseName, fallbackMetrics = old.metrics(null))
        }))
    }

    fun startRest(seconds: Int) = editActive {
        it.copy(restUntil = if (seconds > 0) nowMillis() + seconds * 1000L else 0L)
    }

    fun extendRest(seconds: Int) = editActive {
        val now = nowMillis()
        val until = maxOf(now, it.restUntil) + seconds * 1000L
        it.copy(restUntil = until.takeIf { end -> end > now } ?: 0L)
    }

    fun clearRest() = editActive { it.copy(restUntil = 0) }

    /**
     * The device clock was set by [deltaMs] while [workoutId] was active: move its wall-clock
     * instants with it, so elapsed time and the rest countdown keep their real length.
     */
    fun shiftActiveWallClock(workoutId: String, deltaMs: Long) = editActive {
        if (it.id == workoutId) it.shiftedWallClock(deltaMs) else it
    }

    fun pauseWorkout(paused: Boolean) = editActive {
        it.withPause(paused, nowMillis())
    }

    fun selectExercise(id: String) = editActive { w ->
        if (w.exercises.any { it.id == id }) w.copy(selectedExerciseId = id) else w
    }

    fun renameActive(name: String) = editActive {
        it.copy(name = name.trim().ifBlank { "Workout" })
    }

    private fun editActive(coalesce: (AppData, AppData) -> Boolean = { _, _ -> false }, block: (Workout) -> Workout) = update(coalesce) { d ->
        d.copy(active = d.active?.let(block))
    }

    fun addExercise(id: String) = update { d ->
        d.copy(active = d.active?.let {
            val exercise = newSessionExercise(id, d.exerciseDefaults[id])
            it.copy(exercises = it.exercises + exercise, selectedExerciseId = exercise.id)
        })
    }

    fun removeExercise(id: String) = editActive {
        it.copy(exercises = it.exercises.filterNot { e -> e.id == id }).normalizeSupersets()
    }

    fun groupSuperset(ids: Set<String>) = editActive { it.withSuperset(ids) }

    @Synchronized fun swapExercise(entryId: String, replacementId: String, scope: SwapScope): ExerciseSwapUndo? {
        val before = _data.value
        update { d -> d.withExerciseSwap(entryId, replacementId, scope, exercises(d)) }
        // Snapshot what was published (after update()'s effort bookkeeping), not the raw block result.
        return before.exerciseSwapUndo(_data.value)
    }

    fun undoExerciseSwap(undo: ExerciseSwapUndo) = update { it.withoutExerciseSwap(undo) }

    fun leaveSuperset(id: String) = editActive { w ->
        w.copy(exercises = w.exercises.map { if (it.id == id) it.copy(supersetId = null) else it }).normalizeSupersets()
    }

    fun moveSessionExercise(id: String, offset: Int) = editActive { w ->
        w.withExerciseMoved(id, w.exercises.indexOfFirst { it.id == id } + offset)
    }

    /** A drop: the exercise lands at [index] in one saved change, however many it passed on the way. */
    fun placeSessionExercise(id: String, index: Int) = editActive { it.withExerciseMoved(id, index) }

    private fun editSessionExercise(id: String, block: (SessionExercise) -> SessionExercise) = editActive { w ->
        w.copy(exercises = w.exercises.map { if (it.id == id) block(it).validateSetLinks() else it })
    }

    fun splitSides(id: String) = editSessionExercise(id) { it.withSplitSides() }
    fun keepLeftSide(id: String) = editSessionExercise(id) { it.withLeftSideOnly() }
    fun setKind(id: String, setId: String, kind: SetKind, warmup: Boolean = false) =
        editSessionExercise(id) { it.withSetKind(setId, kind, warmup) }
    fun addMyoComponent(id: String, rootId: String) = editSessionExercise(id) { it.withMyoComponent(rootId) }

    fun saveExerciseTargets(
        exerciseId: String,
        targets: Map<String, WorkingSetTarget>,
        restSeconds: Int?,
    ) = editActive { it.withExerciseTargets(exerciseId, targets, restSeconds) }

    fun addWarmupSet(exerciseId: String) = editActive { it.withEmptyWarmupSet(exerciseId) }

    fun addSet(exerciseId: String) = editSessionExercise(exerciseId) { it.withNewSet() }

    fun removeSet(exerciseId: String, setId: String) = editSessionExercise(exerciseId) { it.withoutSet(setId) }

    /** The swipe and accessibility removal: no confirmation, an Undo offer instead. */
    @Synchronized fun removeSetWithUndo(exerciseId: String, setId: String): SetRemovalUndo? {
        val before = _data.value
        update { d -> d.withRemovedSet(exerciseId, setId) }
        return before.setRemovalUndo(_data.value)
    }

    fun undoSetRemoval(undo: SetRemovalUndo) = update { it.withoutSetRemoval(undo) }

    fun editSet(exerciseId: String, setId: String, block: (LoggedSet) -> LoggedSet) =
        editActive({ previous, next -> previous.onlyTypedSetValuesChanged(next, exerciseId, setId) }) { w ->
            w.copy(
                exercises =
                    w.exercises.map {
                        if (it.id == exerciseId)
                            it.copy(sets = it.sets.map { s -> if (s.id == setId) block(s) else s })
                        else it
                    }
            )
        }

    /** [lastTime] holds the values the row shows as hints; completing it accepts them where it is empty. */
    fun toggleSetCompletion(exerciseId: String, setId: String, lastTime: LoggedSet? = null) = update { d ->
        d.copy(
            active =
                d.active?.withSetRepeated(
                    exerciseId,
                    setId,
                    lastTime,
                    d.preferences,
                    nowMillis(),
                    d.active.exercises.find { it.id == exerciseId }?.let { metricsFor(it, d) } ?: loggingMetricsOf(null),
                )
        )
    }

    fun exerciseNotes(id: String, notes: String) = editActive { w ->
        w.copy(exercises = w.exercises.map { if (it.id == id) it.copy(notes = notes) else it })
    }

    fun dismissLastNote(id: String) = editActive { w ->
        w.copy(exercises = w.exercises.map { if (it.id == id) it.copy(lastNoteDismissed = true) else it })
    }

    fun workoutNotes(notes: String) = editActive { it.copy(notes = notes) }

    fun discard(expectedId: String? = null) = update {
        if (expectedId == null || it.active?.id == expectedId) it.copy(active = null, startedPlace = null) else it
    }

    fun finish(saveTemplate: Boolean = false, expectedWorkoutId: String? = null): String? {
        var finishedId: String? = null
        update { data ->
            val workout = data.active ?: return@update data
            if (expectedWorkoutId != null && workout.id != expectedWorkoutId) return@update data
            if (workout.completedSets() == 0) return@update data
            // A logged set emptied or made invalid by a later edit never reaches history.
            if (workout.setCorrections({ metricsFor(it, data) }).isNotEmpty()) return@update data
            val now = nowMillis()
            data.copy(
                active = null,
                startedPlace = null,
                splitPlace = data.startedPlace?.takeIf { it.workoutId == workout.id } ?: data.splitPlace,
                nextSplitId = data.nextSplitId.takeIf { data.routines.none { it.id == workout.templateId } },
                history = listOf(workout.withPause(false, now).copy(finishedAt = now, effortPrompts = emptyList(),
                    exercises = workout.exercises.map { if (it.fallbackMetrics.isEmpty()) it else it.copy(fallbackMetrics = emptyList()) })) + data.history,
                routines = if (saveTemplate) data.routines + Routine(name = workout.name.trim().ifBlank { "Routine" },
                    exerciseIds = workout.exercises.map { it.exerciseId }) else data.routines,
            ).also { finishedId = workout.id }
        }
        return finishedId
    }

    fun deleteWorkout(id: String, expected: Workout? = null) = update {
        if (expected != null && (expected.id != id || expected !in it.history)) return@update it
        it.copy(history = it.history.filterNot { w -> w.id == id },
            pastWorkoutEdit = it.pastWorkoutEdit?.takeUnless { edit -> edit.original.id == id })
    }

    fun beginPastWorkoutEdit(id: String) = update { it.beginPastWorkoutEdit(id) }
    fun editPastWorkout(block: (Workout) -> Workout) = update { d ->
        d.copy(pastWorkoutEdit = d.pastWorkoutEdit?.let { it.copy(edited = block(it.edited)) })
    }
    fun discardPastWorkoutEdit() = update { it.copy(pastWorkoutEdit = null) }
    fun savePastWorkoutEdit(): String? {
        var error: String? = null
        update { d ->
            try { d.commitPastWorkoutEdit(exercises(d)) }
            catch (e: IllegalArgumentException) { error = e.message; d }
        }
        return error
    }

    fun logAllSets(exerciseId: String) = update { d ->
        val entry = d.active?.exercises?.find { it.id == exerciseId }
        val metrics = entry?.let { metricsFor(it, d) } ?: loggingMetricsOf(null)
        d.copy(active = d.active?.withAllSetsCompleted(exerciseId, d.preferences, nowMillis(), metrics))
    }
    fun reviewExerciseEffort(exerciseId: String, setId: String, rir: Int?) =
        editSessionExercise(exerciseId) { it.withReviewedEffort(setId, rir) }

    fun favorite(id: String) = update {
        it.copy(favorites = if (id in it.favorites) it.favorites - id else it.favorites + id)
    }

    fun settings(block: (Preferences) -> Preferences) = update {
        it.copy(preferences = block(it.preferences))
    }

    fun saveExerciseDefaults(id: String, value: ExerciseDefaults) = update { d ->
        d.copy(exerciseDefaults = if (value == ExerciseDefaults()) d.exerciseDefaults - id else d.exerciseDefaults + (id to value))
    }

    fun archiveExercise(id: String, archived: Boolean) = update { d ->
        d.copy(customExercises = d.customExercises.map { if (it.id == id) it.copy(archived = archived) else it })
    }

    fun addCustom(draft: CustomExerciseDraft): String {
        val e = draft.toExercise(equipmentItems())
        update { it.copy(customExercises = it.customExercises + e) }
        return e.id
    }

}
