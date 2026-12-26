package org.openfactor.app

import org.json.JSONArray
import org.json.JSONObject

object DataCodec {
    private fun LoggedSet.json() =
        JSONObject()
            .put("id", id)
            .put("weightKg", weightKg ?: JSONObject.NULL)
            .put("reps", reps ?: JSONObject.NULL)
            .put("rir", rir)
            .put("completed", completed)
            .put("warmup", warmup)
            .put("targetRepsMin", targetRepsMin)
            .put("targetRepsMax", targetRepsMax)
            .put("targetRir", targetRir)
            .put("assistanceKg", assistanceKg)
            .put("durationSeconds", durationSeconds)
            .put("distanceMeters", distanceMeters)
            .put("kind", kind.name)
            .put("side", side?.name)
            .put("pairId", pairId)
            .put("segmentOf", segmentOf)
            .put("partialReps", partialReps)

    private fun SessionExercise.json() =
        JSONObject()
            .put("id", id)
            .put("exerciseId", exerciseId)
            .put("exerciseName", exerciseName)
            .put("fallbackMetrics", fallbackMetrics.takeIf { it.isNotEmpty() }?.let { metrics -> JSONArray(metrics.map { it.name }) })
            .put("sets", JSONArray(sets.map { it.json() }))
            .put("repeatHints", repeatHints?.let { hints -> JSONArray(hints.map { it.json() }) })
            .put("notes", notes)
            .put("restSeconds", restSeconds)
            .put("supersetId", supersetId)
            .put("reviewedEffortSetIds", JSONArray(reviewedEffortSetIds.sorted()))
            .put("lastNoteDismissed", lastNoteDismissed.takeIf { it })

    private fun Workout.json() =
        JSONObject()
            .put("id", id)
            .put("name", name)
            .put("startedAt", startedAt)
            .put("finishedAt", finishedAt)
            .put("restUntil", restUntil)
            .put("programId", programId)
            .put("selectedExerciseId", selectedExerciseId)
            .put("pausedAt", pausedAt)
            .put("pausedDurationMs", pausedDurationMs)
            .put("programDayId", programDayId)
            .put("programCycle", programCycle)
            .put("gymId", gymId)
            .put("routineId", routineId)
            .put("effortPrompts", effortPrompts.takeIf { it.isNotEmpty() }?.let { prompts ->
                JSONArray(prompts.map { JSONObject().put("exerciseId", it.exerciseId).put("afterRest", it.afterRest) })
            })
            .put("exercises", JSONArray(exercises.map { it.json() }))
            .put("notes", notes)

    private fun Exercise.json() =
        JSONObject()
            .put("id", id)
            .put("name", name)
            .put("muscle", muscle)
            .put("equipment", equipment)
            .put("instructions", instructions)
            .put("custom", custom)
            .put("archived", archived)
            .put("secondary", JSONArray(secondary))
            .put("frames", JSONArray(frames))
            .put("video", video)
            .put("muscles", JSONArray(muscles))
            .put("aliases", JSONArray(aliases))
            .put("equipmentOptions", JSONArray(equipmentOptions))
            .put("properties", JSONObject(properties))
            .put("bodyweight", bodyweight)
            .put("searchBoost", searchBoost)
            .put("clips", JSONArray(clips))
            .put("browseCategories", JSONArray(browseCategories))
            .put("resistanceEquipment", JSONArray(resistanceEquipment.map { JSONArray(it.toList()) }))
            .put("supportEquipment", JSONArray(supportEquipment.map { JSONArray(it.toList()) }))
            .also {
                if (generationFacts.descriptorLists.isNotEmpty() || generationFacts.recommendationLevels.isNotEmpty()) {
                    it.put("generationFacts", generationFacts.json())
                }
            }

    fun encodeHistory(history: List<Workout>): String = JSONArray(history.map { it.json() }).toString()

    fun decodeWorkout(json: JSONObject): Workout = json.workout()

    fun decodeHistory(text: String): List<Workout> = JSONArray(text).objects().map { it.workout() }

    fun decodeHistory(bytes: ByteArray): List<Workout> = RecordReader.workouts(bytes) ?: decodeHistory(bytes.toString(Charsets.UTF_8))

    fun encode(d: AppData, pretty: Boolean = true): String =
        document(d).let { if (pretty) it.toString(2) else it.toString() }

    fun workoutDocument(workout: Workout): JSONObject = workout.json().also { document ->
        val entries = document.getJSONArray("exercises")
        repeat(entries.length()) {
            entries.getJSONObject(it).remove("fallbackMetrics")
            entries.getJSONObject(it).remove("repeatHints")
        }
    }

    /** One entry of a document: [json] depends on nothing but [source], which is how [SnapshotText] knows it is unchanged. */
    internal class Part(val key: String, val source: (AppData) -> Any?, val json: (AppData) -> Any?)

    internal val parts: List<Part> = listOf(
        Part("schemaVersion", { 1 }) { 1 },
        Part("activeProgramId", { it.activeProgramId }) { d -> d.activeProgramId },
        Part("programs", { it.programs }) { d -> JSONArray(d.programs.map { ProgramCodec.encode(it) }) },
        Part("programDraft", { it.programDraft }) { d -> d.programDraft?.let { ProgramCodec.encode(it) } },
        Part("pastWorkoutEdit", { it.pastWorkoutEdit }) { d ->
            d.pastWorkoutEdit?.let {
                JSONObject().put("original", it.original.json()).put("edited", it.edited.json())
            }
        },
        Part("workoutDraft", { it.workoutDraft }) { d ->
            d.workoutDraft?.let {
                JSONObject()
                    .put("name", it.name)
                    .put("gymId", it.gymId)
                    .put("notes", it.notes)
                    .put("exercises", JSONArray(it.exercises.map { entry -> entry.json() }))
            }
        },
        Part("onboarding", { it.onboarding }) { d -> d.onboarding.json() },
        Part("scaleWeights", { it.scaleWeights }) { d -> BodyDataCodec.weights(d.scaleWeights) },
        Part("healthConnect", { it.healthConnect }) { d -> HealthConnectSyncCodec.encode(d.healthConnect) },
        Part("bodyMeasurements", { it.bodyMeasurements }) { d -> BodyDataCodec.measurements(d.bodyMeasurements) },
        Part("progressPhotos", { it.progressPhotos }) { d -> ProgressPhotoCodec.encode(d.progressPhotos) },
        Part("gyms", { it.gyms }) { d -> JSONArray(d.gyms.map { GymCodec.encode(it) }) },
        Part("active", { it.active }) { d -> d.active?.json() },
        Part("history", { it.history }) { d -> JSONArray(d.history.map { it.json() }) },
        Part("routines", { it.routines }) { d ->
            JSONArray(
                d.routines.map { TemplateCodec.encodeRoutine(it) }
            )
        },
        Part("templateSplits", { it.templateSplits }) { d -> JSONArray(d.templateSplits.map { TemplateCodec.encodeSplit(it) }) },
        Part("nextSplitId", { it.nextSplitId }) { d -> d.nextSplitId },
        Part("splitPlace", { it.splitPlace }) { d -> d.splitPlace?.let(::placeDocument) },
        Part("startedPlace", { it.startedPlace }) { d -> d.startedPlace?.let(::placeDocument) },
        Part("favorites", { it.favorites }) { d -> JSONArray(d.favorites.toList()) },
        Part("customExercises", { it.customExercises }) { d -> JSONArray(d.customExercises.map { it.json() }) },
        Part("exerciseDefaults", { it.exerciseDefaults }) { d -> ExerciseDefaultsCodec.encode(d.exerciseDefaults) },
        Part("nutrition", { it.nutrition }) { d -> NutritionCodec.encode(d.nutrition) },
        Part("preferences", { it.preferences }) { d -> PreferencesCodec.encode(d.preferences) },
    )

    fun document(d: AppData): JSONObject = JSONObject().also { document -> parts.forEach { document.put(it.key, it.json(d)) } }

    private fun JSONArray.objects() = (0 until length()).map { getJSONObject(it) }

    private fun JSONArray.strings() = (0 until length()).map { getString(it) }

    // Missing legacy fields have defaults; malformed present fields must not erase saved records.
    private fun JSONObject.array(k: String) = if (has(k)) getJSONArray(k) else JSONArray()

    private fun placeDocument(place: SplitPlace) = JSONObject().put("workoutId", place.workoutId).put("splitId", place.splitId).put("day", place.day)
    private fun place(j: JSONObject) = SplitPlace(j.getString("workoutId"), j.getString("splitId"), j.getInt("day"))

    private fun JSONObject.optionalObject(k: String): JSONObject? =
        if (isNull(k)) null else getJSONObject(k)

    private fun JSONObject.actual(key: String, maximum: Double = Double.MAX_VALUE): Double? =
        if (isNull(key)) null else getDouble(key).also {
            require(it.isFinite() && it in 0.0..maximum) { "Invalid $key actual" }
        }

    private fun JSONArray.loggedSets() = objects().map { s ->
        LoggedSet(
            s.getString("id"),
            if (!s.has("weightKg")) 0.0 else s.actual("weightKg", 5000.0),
            if (!s.has("reps")) 8 else s.actual("reps", 9999.0)?.also {
                require(it % 1.0 == 0.0) { "Reps must be a whole number" }
            }?.toInt(),
            if (s.isNull("rir")) null else s.getInt("rir").coerceIn(0, 10),
            s.optBoolean("completed"),
            s.optBoolean("warmup"),
            if (s.isNull("targetRepsMin")) null else s.getInt("targetRepsMin"),
            if (s.isNull("targetRepsMax")) null else s.getInt("targetRepsMax"),
            if (s.isNull("targetRir")) null else s.getInt("targetRir"),
            assistanceKg = s.actual("assistanceKg", 5000.0),
            durationSeconds = s.actual("durationSeconds"),
            distanceMeters = s.actual("distanceMeters"),
            kind = if (!s.has("kind")) SetKind.STANDARD else SetKind.valueOf(s.getString("kind")),
            side = if (s.isNull("side")) null else SetSide.valueOf(s.getString("side")),
            pairId = if (s.isNull("pairId")) null else s.getString("pairId"),
            segmentOf = if (s.isNull("segmentOf")) null else s.getString("segmentOf"),
            partialReps = if (s.isNull("partialReps")) null else s.getInt("partialReps").also { require(it in 1..MAX_PARTIAL_REPS) { "Invalid partial reps" } },
        )
    }

    private fun JSONObject.sessionExercise(): SessionExercise =
        SessionExercise(
            getString("id"),
            getString("exerciseId"),
            array("sets").loggedSets(),
            repeatHints = optJSONArray("repeatHints")?.loggedSets(),
            notes = optString("notes"),
            restSeconds = if (isNull("restSeconds")) null else getInt("restSeconds"),
            supersetId = if (isNull("supersetId")) null else getString("supersetId").also { require(it.isNotBlank()) },
            reviewedEffortSetIds = array("reviewedEffortSetIds").strings().toSet(),
            lastNoteDismissed = optBoolean("lastNoteDismissed"),
            exerciseName = if (isNull("exerciseName")) null else getString("exerciseName"),
            fallbackMetrics = optJSONArray("fallbackMetrics")?.let { list ->
                (0 until list.length()).map { SetMetric.valueOf(list.getString(it)) }.distinct()
            }.orEmpty(),
        ).validateSetLinks()

    private fun JSONObject.workout(): Workout =
        Workout(
            getString("id"),
            getString("name"),
            getLong("startedAt"),
            if (isNull("finishedAt")) null else getLong("finishedAt"),
            array("exercises").objects().map { it.sessionExercise() },
            optString("notes"),
            optLong("restUntil", 0),
            optString("programId").takeIf { it.isNotBlank() && it != "null" },
            optString("selectedExerciseId").takeIf { it.isNotBlank() && it != "null" },
            if (isNull("pausedAt")) null else getLong("pausedAt"),
            optLong("pausedDurationMs", 0).coerceAtLeast(0),
            optString("programDayId").takeIf { it.isNotBlank() && it != "null" },
            if (isNull("programCycle")) null else getInt("programCycle"),
            optString("gymId").takeIf { it.isNotBlank() && it != "null" },
            optString("routineId").takeIf { it.isNotBlank() && it != "null" },
            effortPrompts = array("effortPrompts").objects().map {
                EffortPrompt(it.getString("exerciseId"), it.optBoolean("afterRest"))
            },
        )

    fun decode(text: String, historyOverride: List<Workout>? = null): AppData = decode(JSONObject(text), historyOverride)

    /**
     * Only the in-progress workout of a complete document or internal storage snapshot. Skips
     * history, programs and every other collection; a damaged active workout still throws.
     */
    fun decodeActive(text: String): Workout? = JSONObject(text).let {
        requireSupportedVersion(it)
        it.optionalObject("active")?.workout()
    }

    fun requireSupportedVersion(json: JSONObject) {
        require(json.optString("format") != SCOPED_EXPORT_FORMAT) { "This file holds only part of your data" }
        val version = json.opt("schemaVersion")
        // JSON readers use either Int or Long. Never truncate fractions, wrap large values,
        // or accept strings/booleans as a supported version.
        require(version == 1 || version == 1L) { "Unsupported backup version" }
    }

    fun decode(j: JSONObject, historyOverride: List<Workout>? = null, foodOverride: List<FoodEntry>? = null): AppData {
        requireSupportedVersion(j)
        require((!j.has("storageHistory") || historyOverride != null) && (!j.has("storageFood") || foodOverride != null)) {
            "Internal storage snapshot is not a restore backup"
        }
        val programs = j.array("programs").objects().map { ProgramCodec.decode(it) }
        require(programs.map { it.id }.distinct().size == programs.size) { "Duplicate program" }
        val routines = j.array("routines").objects().map { TemplateCodec.decodeRoutine(it) }
        require(routines.map { it.id }.distinct().size == routines.size) { "Duplicate template" }
        return AppData(
            j.optionalObject("active")?.workout(),
            historyOverride ?: j.array("history").objects().map { it.workout() },
            routines,
            j.array("favorites").strings().toSet(),
            ownExercises(j.array("customExercises")),
            PreferencesCodec.decode(j.optionalObject("preferences")),
            j.optString("activeProgramId").takeIf { it.isNotBlank() && it != "null" },
            j.array("gyms").objects().map { GymCodec.decode(it) },
            programs,
            j.optionalObject("programDraft")?.let { ProgramCodec.decode(it) },
            OnboardingState.decode(j.optionalObject("onboarding")),
            BodyDataCodec.readWeights(j),
            BodyDataCodec.readMeasurements(j),
            workoutDraft = j.optionalObject("workoutDraft")?.let {
                WorkoutDraft(
                    name = it.getString("name"),
                    exercises = it.array("exercises").objects().map { entry -> entry.sessionExercise() },
                    gymId = it.optString("gymId").takeIf { id -> id.isNotBlank() && id != "null" },
                    notes = it.optString("notes"),
                )
            },
            progressPhotos = ProgressPhotoCodec.decode(j),
            exerciseDefaults = ExerciseDefaultsCodec.decode(j.optionalObject("exerciseDefaults")),
            healthConnect = HealthConnectSyncCodec.decode(j.optionalObject("healthConnect")),
            pastWorkoutEdit = j.optionalObject("pastWorkoutEdit")?.let {
                PastWorkoutEdit(it.getJSONObject("original").workout(), it.getJSONObject("edited").workout())
            },
            templateSplits = TemplateCodec.decodeSplits(j.array("templateSplits"), routines),
            nutrition = NutritionCodec.decode(j.optionalObject("nutrition"), foodOverride),
            nextSplitId = if (j.isNull("nextSplitId")) null else j.getString("nextSplitId"),
            splitPlace = j.optionalObject("splitPlace")?.let(::place),
            startedPlace = j.optionalObject("startedPlace")?.let(::place),
        )
    }

    private fun JSONObject.exercise(custom: Boolean = optBoolean("custom")): Exercise {
        val properties = optionalObject("properties")
        val muscles = array("muscles").strings()
        fun requirements(key: String): List<Set<String>> = array(key).let { groups ->
            (0 until groups.length()).map { groups.getJSONArray(it).strings().toSet() }
        }
        return Exercise(
            getString("id"),
            getString("name"),
            optString("muscle", "Other"),
            optString("equipment", "Other"),
            array("secondary").strings(),
            array("frames").strings(),
            optString("instructions"),
            optString("video").takeIf { it.isNotBlank() && it != "null" },
            custom,
            if (custom && has("muscles")) muscles else muscles.ifEmpty { listOf(optString("muscle", "Other")) },
            array("aliases").strings(),
            array("equipmentOptions").strings(),
            properties?.keys()?.asSequence()?.associateWith { properties.getString(it) } ?: emptyMap(),
            optDouble("bodyweight", 0.0).also {
                require(it.isFinite() && it >= 0.0 && (!custom || it <= 1.0)) { "Invalid bodyweight contribution" }
            },
            optDouble("searchBoost", 0.0),
            array("clips").strings(),
            array("browseCategories").strings(),
            requirements("resistanceEquipment"),
            requirements("supportEquipment"),
            optBoolean("archived"),
            ExerciseGenerationFacts.decode(if (has("generationFacts")) getJSONObject("generationFacts") else null),
        ).also { if (custom) it.loggingMetrics() }
    }

    fun ownExercises(array: JSONArray): List<Exercise> = array.objects().map { it.exercise(custom = true) }

    fun catalog(text: String, bundled: List<Exercise> = emptyList()): List<Exercise> = JSONArray(text).objects().map { it.exercise() }.withFacts(bundled)

    fun catalog(bytes: ByteArray): List<Exercise> = RecordReader.exercises(bytes) ?: catalog(bytes.toString(Charsets.UTF_8))

    /** What only the app's own catalog knows about the exercises of an imported one. */
    fun List<Exercise>.withFacts(bundled: List<Exercise>): List<Exercise> {
        if (bundled.isEmpty()) return this
        val factsById = bundled.associateBy { it.id }
        return map { exercise ->
            val facts = factsById[exercise.id]
            if (facts == null) exercise else exercise.copy(
                properties = facts.properties.filterKeys { it in listOf("Region", "Movement Patterns") } + exercise.properties,
                generationFacts = ExerciseGenerationFacts(
                    facts.generationFacts.descriptorLists + exercise.generationFacts.descriptorLists,
                    facts.generationFacts.recommendationLevels + exercise.generationFacts.recommendationLevels,
                ),
            )
        }
    }
}
