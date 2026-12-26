package org.openfactor.app

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import android.graphics.Bitmap
import java.io.Closeable
import java.io.File
import java.security.DigestInputStream
import java.security.MessageDigest
import java.time.LocalDate
import java.util.Random

private const val START = 1_500_000_000_123L
private const val TEXT = "Quotes: \"lift\"; slash \\; tab\tline\nbreak · Renée é 日本語 🏋️"
private val FIRST_DATE: LocalDate = LocalDate.of(2016, 2, 28)
private val EXERCISE_IDS = List(6) { "custom-backup-$it" }

internal fun backupRoundTripFixture(
    workoutCount: Int,
    bodyCount: Int,
    photoRecordCount: Int,
    assets: List<BackupRoundTripAsset>,
    dense: Boolean,
): AppData {
    val history = List(workoutCount) { backupRoundTripWorkout("history-$it", it, active = false, dense = dense) }
    val active = backupRoundTripWorkout("active", workoutCount, active = true, dense = true)
    val draftSession = backupRoundTripWorkout("composition", workoutCount + 1, active = true, dense = true)
    val savedProgram = backupRoundTripProgram("program").copy(asSplit = true)
    return AppData(
        // Ten foods a day for as long as anyone has logged them.
        nutrition = backupRoundTripNutrition(entryCount = if (workoutCount > 1000) 12_000 else 60),
        active = active,
        history = history,
        routines = listOf(
            Routine(
                id = "routine", name = "Strength · 日本語", exerciseIds = EXERCISE_IDS,
                prescriptions = EXERCISE_IDS.mapIndexed { index, id ->
                    TemplateExercise(id, sets = index + 1, warmupSets = 1, repsMin = 6, repsMax = 12, restSeconds = 45 + index * 15, note = "Template $index $TEXT")
                },
            ),
        ),
        favorites = setOf(EXERCISE_IDS.first(), EXERCISE_IDS.last()),
        customExercises = EXERCISE_IDS.mapIndexed { index, id ->
            Exercise(
                id = id, name = "Custom $index · Élan", muscle = "Chest", equipment = "Dumbbell",
                custom = true, instructions = TEXT, secondary = listOf("Triceps"),
                muscles = listOf("Chest", "Triceps"), aliases = listOf("Alias $index", "日本語 $index"),
                equipmentOptions = listOf("Dumbbell"),
                properties = mapOf("Metrics" to when (index) {
                    1 -> "Assistance weight, Reps"
                    2 -> "Duration, Distance long"
                    3 -> "Weight per side, Reps per side"
                    else -> "Weight, Reps"
                }),
                bodyweight = if (index == 1) 0.875 else 0.0,
                frames = listOf("own-$index.png"), video = "own-$index.mp4", clips = listOf("clip-$index.mp4"), browseCategories = listOf("Push"),
                generationFacts = ExerciseGenerationFacts(mapOf("exclusionGroupings" to listOf("press")), mapOf("strengthAccessoryRecommendationLevel" to 1.5)),
                searchBoost = index * 0.125, archived = index == 5,
                resistanceEquipment = listOf(setOf("dumbbell", "barbell")),
                supportEquipment = listOf(setOf("bench")),
            )
        },
        preferences = backupRoundTripPreferences(),
        activeProgramId = savedProgram.id,
        gyms = listOf(
            GymProfile(
                id = "gym", name = "Garage · 東京", icon = "gym",
                equipmentIds = setOf("dumbbell", "barbell", "bench"),
                weightsKg = mapOf("dumbbell" to listOf(1.125, 12.3456789, 24.75)),
                weightSelectionsKg = mapOf("dumbbell" to listOf(EquipmentWeight(12.3456789, quantity = 2), EquipmentWeight(17.5, enabled = false))),
                weightSelectionsLb = mapOf("barbell" to listOf(EquipmentWeight(45.125, quantity = 1))),
            ),
            GymProfile(id = "travel-gym", name = "Travel", equipmentIds = setOf("bench")),
        ),
        programs = listOf(savedProgram),
        programDraft = backupRoundTripProgram("program-draft"),
        onboarding = OnboardingState(
            step = 2, completed = true, deferred = true, name = "Renée · 日本語", pounds = true,
            heightCm = "173.456789", weightKg = "67.123456789", preset = "home",
            gymName = "Garage · 東京", gymId = "gym", gender = ProfileGender.NON_BINARY,
            profileDraft = ProfileSetupDraft(
                step = SetupStep.HEALTH, name = "Renée", gender = ProfileGender.NON_BINARY, pounds = true,
                heightInFeet = true, weightText = "148.12345", heightText = "5", heightInchesText = "8.125",
                weeklyGoal = 5, rateEffort = false, autoRest = false, restSeconds = 77,
                weightEdited = true, weightSourceDate = FIRST_DATE.toString(), weightSourceId = "weight-0",
                localWeightId = "profile-local-weight", trains = false, eats = true, plan = false, days = setOf(0, 1, 3, 4, 6),
                aim = BodyAim.LOSE, ageText = "33", day = DayKind.LABOUR, steps = 9500, paceKg = .25, targetKg = 61.5, genderSaid = true, ownKcal = 2150,
            ),
        ),
        scaleWeights = List(bodyCount) { index ->
            ScaleWeightRecord(
                id = "weight-$index", date = FIRST_DATE.plusDays(index.toLong()),
                weightKg = 67.123456789 + (index % 1700) * 0.000123457,
                bodyFatPercent = if (index % 3 == 0) null else 12.123456789 + (index % 100) * 0.012345679,
                healthConnectOrigin = when (index % 3) {
                    1 -> "com.example.scale"
                    2 -> "com.example.other.scale"
                    else -> null
                },
            )
        },
        bodyMeasurements = List(bodyCount) { index ->
            BodyMeasurementRecord(
                id = "measurement-$index", date = FIRST_DATE.plusDays(index.toLong()),
                centimeters = BodyMeasurement.entries.filter { dense || it.ordinal % 3 == index % 3 }
                    .associateWith { field -> 20.123456789 + field.ordinal * 4.567891234 + (index % 1000) * 0.000123457 },
                visualBodyFatPercent = if (index % 4 == 0) null else 18.987654321 + (index % 100) * 0.001234567,
            )
        },
        workoutDraft = WorkoutDraft(
            name = "Unstarted composition", exercises = draftSession.exercises, gymId = "travel-gym", notes = TEXT,
        ),
        progressPhotos = List(photoRecordCount) { index ->
            ProgressPhotoRecord(
                id = "photo-$index",
                // Multiple records on one date must not be merged; dates straddle leap day.
                date = FIRST_DATE.plusDays((index / 2).toLong()),
                photos = PhotoPosition.entries.take(1 + index % 3).mapIndexed { positionIndex, position ->
                    position to assets[(index + positionIndex * 7) % assets.size].reference
                }.toMap(),
                notes = "Photo $index $TEXT",
            )
        },
        exerciseDefaults = mapOf(
            EXERCISE_IDS[0] to ExerciseDefaults(note = TEXT, restSeconds = 77, doNotRecommend = true),
            EXERCISE_IDS[1] to ExerciseDefaults(note = "Pinned · é", restSeconds = 0),
        ),
        healthConnect = HealthConnectSyncState(
            lastSyncedAtMillis = START, firstDate = FIRST_DATE, lastDate = FIRST_DATE.plusDays(29),
            dailySteps = List(30) { HealthConnectStepDay(FIRST_DATE.plusDays(it.toLong()), if (it == 0) 0L else 8_000L + it * 113) },
            deletedWeights = listOf(HealthConnectDeletedWeight("old-local", FIRST_DATE.plusDays(3), "com.example.scale")),
            weightReadings = 20, weightAccess = true, bodyFatAccess = true, stepsAccess = true,
        ),
        pastWorkoutEdit = PastWorkoutEdit(
            original = history.first(),
            edited = history.first().copy(name = "Unsaved edit", notes = "Edited $TEXT"),
        ),
        nextSplitId = "split",
        splitPlace = SplitPlace(history.first().id, "split", 2),
        startedPlace = SplitPlace("active", "split", 4),
        templateSplits = listOf(TemplateSplit(id = "split", name = "Weekly · é", days = listOf("routine", null, "routine", null, "routine", null, null))),
    )
}

/** Six exercises times five stored rows, including valid split-side and Myo relationships. */
private fun backupRoundTripWorkout(id: String, index: Int, active: Boolean, dense: Boolean): Workout {
    val start = START + index * 86_400_000L
    val exercises = EXERCISE_IDS.mapIndexed { exercise, exerciseId ->
        val prefix = "$id-e$exercise"
        val sets = List(5) { row ->
            val hasTargets = (dense || row == 1) && exercise != 2
            val base = LoggedSet(
                id = "$prefix-s$row",
                weightKg = if (exercise in listOf(1, 2) || (active && row == 4)) null else 30.123456789 + (index % 100) * 0.125 + row,
                reps = if (exercise == 2 || (active && row == 4)) null else 6 + row,
                partialReps = if (row == 3 && exercise == 0) 2 else null,
                rir = if (row == 4 && exercise != 2) 0 else if (dense && exercise != 2) 2 else null,
                completed = !active || row < 3,
                warmup = row == 0 && exercise != 2,
                targetRepsMin = if (hasTargets) 6 else null,
                targetRepsMax = if (hasTargets) 12 else null,
                targetRir = if (hasTargets) 2 else null,
                assistanceKg = if (exercise == 1 && !(active && row == 4)) 12.123456789 + row else null,
                durationSeconds = if (exercise == 2 && !(active && row == 4)) 60.123456789 + row * 7.25 else null,
                distanceMeters = if (exercise == 2 && !(active && row == 4)) 321.987654321 + row * 10.125 else null,
                kind = if (row == 4 && exercise !in listOf(2, 3)) SetKind.FAILURE else SetKind.STANDARD,
            )
            when {
                exercise == 3 && row > 0 -> base.copy(
                    side = if (row % 2 == 1) SetSide.LEFT else SetSide.RIGHT,
                    pairId = if (row % 2 == 0) "$prefix-s${row - 1}" else null,
                )
                exercise == 4 && row in 1..3 -> base.copy(
                    kind = SetKind.MYO, segmentOf = if (row > 1) "$prefix-s1" else null,
                )
                else -> base
            }
        }
        SessionExercise(
            id = prefix, exerciseId = exerciseId, sets = sets,
            notes = "Exercise $exercise $TEXT", restSeconds = if (exercise == 2) null else 45 + exercise * 15,
            supersetId = if (exercise < 2) "$id-superset" else null,
            reviewedEffortSetIds = if (exercise == 2) emptySet() else setOf(sets[1].id),
            lastNoteDismissed = exercise % 2 == 0,
            exerciseName = if (exercise == 5) "Synced lift · é" else null, fallbackMetrics = if (active && exercise == 5) listOf(SetMetric.REPS) else emptyList(),
            repeatHints = if (active && exercise == 0) listOf(LoggedSet(id = sets.last().id, weightKg = 42.5, reps = 8)) else null,
        ).validateSetLinks()
    }
    return Workout(
        id = id, name = "Session $index · Élan", startedAt = start,
        finishedAt = if (active) null else start + 3_723_456,
        exercises = exercises, notes = "Workout $index $TEXT",
        restUntil = if (active) start + 1_234_567 else 0,
        programId = if (index % 2 == 0) "program" else null,
        selectedExerciseId = exercises[2].id,
        pausedAt = if (active) start + 1_200_000 else null,
        pausedDurationMs = 12_345L + index,
        programDayId = if (index % 2 == 0) "program-day-0" else null,
        programCycle = if (index % 2 == 0) index % 3 else null,
        gymId = "gym", routineId = if (index % 2 == 1) "routine" else null,
        effortPrompts = if (active) listOf(EffortPrompt(exercises[0].id, afterRest = true), EffortPrompt(exercises[1].id)) else emptyList(),
    )
}

private fun backupRoundTripProgram(id: String) = TrainingProgram(
    id = id, name = "Plan $id · 日本語", color = 0xFF1234ABL, cycleCount = 3,
    icon = "rocket", cycleUnit = ProgramCycleUnit.WEEK, deloadPlacement = ProgramDeload.LAST,
    days = List(2) { day ->
        ProgramDay(
            id = "$id-day-$day", name = if (day == 0) "Training" else "Rest", gymId = "gym",
            exercises = if (day == 1) emptyList() else EXERCISE_IDS.take(2).mapIndexed { index, exerciseId ->
                PlannedExercise(
                    id = "$id-planned-$index", exerciseId = exerciseId,
                    cycles = List(3) { cycle ->
                        CycleTarget(
                            sets = List(2) { row -> SetTarget(id = "$id-target-$index-$cycle-$row", repsMin = 5 + cycle, repsMax = 10 + cycle, rir = 2, kind = if (row == 1) SetKind.FAILURE else SetKind.STANDARD) },
                            skip = cycle == 2 && index == 1, restSeconds = 60 + cycle * 15,
                        )
                    },
                    deloadTargets = mapOf(ProgramDeload.LAST to CycleTarget(listOf(SetTarget(id = "$id-deload-$index", repsMin = 5, repsMax = 8, rir = 4)), restSeconds = 90)),
                )
            },
        )
    },
)

private fun backupRoundTripNutrition(entryCount: Int): NutritionLog {
    val dal = Food("own-dal", "Mum's dal · दाल", FoodRecipe(listOf(
        RecipeItem("of:toor", "Toor dal", Nutrients.of(324.0, 21.8, 58.6, 1.9), 100.0),
        RecipeItem("of:ghee", "Ghee", Nutrients.of(878.0, .1, 0.0, 97.6, 0.0), 14.123456789),
    ), 612.5).per100g(), listOf(FoodMeasure("katori", 150.0)), FoodKind.MY_RECIPE, addedFat = CookingFat.GHEE, addedFatPer100g = 2.3, updatedAt = 5,
        recipe = FoodRecipe(listOf(RecipeItem("of:toor", "Dal", Nutrients.of(324.0, 21.8, 58.6, 1.9), 100.0)), 612.5))
    val lassi = Food("own-lassi", "Test lassi", Nutrients.of(72.0, 2.4, 11.0, 2.0), listOf(FoodMeasure("glass", 200.0)), byVolume = true, brand = "Test dairy", barcode = "8901234567894", cite = "pack:1", source = "Pack label", updatedAt = 6)
    val servings = listOf(lassi.serving(), dal.serving(count = 1.5, extraFatGrams = -1.25), FoodServing.quick("Wedding", Nutrients(listOf(900.5) + List(9) { null })))
    return NutritionLog(
        entries = List(entryCount) { FoodEntry("meal-$it", java.time.LocalDate.of(2023, 1, 20).plusDays(it / 10L), Meal.entries[it % 4], servings[it % 3], 1_000L + it, 2_000L + it) },
        foods = listOf(dal, lassi), meals = listOf(SavedMeal("saved", "Tiffin · टिफ़िन", servings, 9)), goals = NutritionGoals(2150, 110, BodyPlan(BodyAim.LOSE, 81.4, 171.5, 1990, DayKind.STANDING, 9500, 4, 74.0, .5), 245, 65),
    )
}

private fun backupRoundTripPreferences() = Preferences(
    foodTracking = true, vibration = false, foodNotes = listOf("My rotis are millet · मिलेट"), videoStreaming = VideoStreaming.entries.first { it != VideoStreaming.DEFAULT },
    pounds = true, restSeconds = 77, autoRest = false, showRir = false, displayName = "Renée · 日本語 🏋️",
    dashboardAllWorkouts = true, showWeeklyWorkouts = false, showInsights = false, showHabits = false,
    exerciseAutoNext = false, keepAlive = true, showWorkoutTimer = false, showBodyweightContribution = false,
    distanceImperial = true, heightInFeet = true, clock24Hour = true,
    dataVisibility = DataVisibility(showPeriod = true).withVisible("sidePhoto", false).withVisible("waist", false),
    dismissedTutorials = setOf("bodyCharts", "workout", "photos"), theme = AppTheme.LIGHT, palette = AppPalette.MOSS,
    shortcuts = ShortcutPreferences(
        order = WorkoutShortcut.entries.filter { it.availableInShortcuts }.reversed(),
        colors = mapOf(WorkoutShortcut.PHOTOS to ShortcutColor.PURPLE, WorkoutShortcut.WEIGHT to ShortcutColor.TEAL),
        showUpNext = false,
    ),
    dashboard = DashboardPreferences(
        focuses = listOf("records", "weekly"), sections = DashboardSection.entries.reversed(),
        insights = listOf("trend", "workouts"), habits = listOf("workouts", "weighIn"),
        bodyMetrics = listOf("waist", "weight", "visualBodyFat"), exerciseIds = EXERCISE_IDS.take(2), showSteps = false, showPhotos = false, muscles = listOf("Chest"),
    ),
    restAfterLastWarmupSet = false, restBetweenExercises = false, supersetAutoNext = false,
    restBetweenSidesPercent = 37, rateEffortAfterExercise = false, effortPromptTiming = EffortPromptTiming.LAST_SET,
    workoutKeypad = false, weeklyWorkoutGoal = 5, stepGoal = 9500,
)

internal fun createBackupRoundTripImage(file: File, index: Int, large: Boolean) {
    val width = if (large) 1024 else 64 + index
    val height = if (large) 1024 else 96 + index
    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    try {
        val random = Random(0x5EEDBACL + index)
        val row = IntArray(width)
        repeat(height) { y ->
            repeat(width) { x -> row[x] = 0xff000000.toInt() or random.nextInt(0x1000000) }
            bitmap.setPixels(row, 0, width, 0, y, width, 1)
        }
        val format = if (large || index % 2 == 0) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG
        file.outputStream().buffered().use { check(bitmap.compress(format, 94, it)) }
    } finally {
        bitmap.recycle()
    }
}

internal fun sha256Hex(file: File): String {
    val digest = MessageDigest.getInstance("SHA-256")
    DigestInputStream(file.inputStream().buffered(), digest).use { input ->
        val buffer = ByteArray(8192)
        while (input.read(buffer) != -1) { /* Hash without allocating the complete original. */ }
    }
    return digest.digest().joinToString("") { "%02x".format(it) }
}

internal data class BackupRoundTripAsset(val reference: String, val original: File)

/** Fresh paths plus unique preferences names; all preference files are deleted on teardown. */
internal class BackupRoundTripSandbox(private val parent: Context, val root: File) : Closeable {
    private val preferencePrefix = "backup_round_trip_${newId().replace('-', '_')}_"
    private val preferenceNames = mutableSetOf<String>()
    private var closed = false

    init { check(root.mkdirs()) }

    fun context(): Context {
        check(!closed)
        return object : ContextWrapper(parent) {
            private fun directory(name: String) = File(root, name).apply { check(isDirectory || mkdirs()) }
            override fun getApplicationContext(): Context = this
            override fun getFilesDir(): File = directory("files")
            override fun getNoBackupFilesDir(): File = directory("no-backup")
            override fun getCacheDir(): File = directory("cache")
            override fun getCodeCacheDir(): File = directory("code-cache")
            override fun getDir(name: String, mode: Int): File {
                require('/' !in name && '\\' !in name && name != "." && name != "..")
                return directory("app_$name")
            }
            override fun getSharedPreferences(name: String, mode: Int): SharedPreferences {
                val isolatedName = preferencePrefix + name
                preferenceNames.add(isolatedName)
                return parent.getSharedPreferences(isolatedName, mode)
            }
        }
    }

    override fun close() {
        if (closed) return
        try {
            preferenceNames.forEach { name ->
                check(parent.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear().commit())
                check(parent.deleteSharedPreferences(name))
            }
            check(root.deleteRecursively()) { "Could not remove sandbox ${root.name}" }
        } finally {
            closed = true
        }
    }
}
