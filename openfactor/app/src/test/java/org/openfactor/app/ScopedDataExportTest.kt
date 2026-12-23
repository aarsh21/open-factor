package org.openfactor.app

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import org.json.JSONArray
import org.junit.Assert.*
import org.junit.Test

class ScopedDataExportTest {
    private val today = LocalDate.of(2024, 3, 1)
    private val zone = ZoneId.of("America/Los_Angeles")
    private fun JSONArray.ids() = (0 until length()).map { getJSONObject(it).getString("id") }

    @Test
    fun advancedExportKeepsRawLinksButCountsLogicalRootsOnly() {
        val entry = SessionExercise(exerciseId = "row", sets = listOf(LoggedSet(id = "root", reps = 7, completed = true)))
            .withSetKind("root", SetKind.MYO).withSplitSides()
        val data = AppData(history = listOf(Workout(name = "Myo", exercises = listOf(entry), finishedAt = 1)))
        val export = ScopedDataExport.document(data, emptyList(), ScopedExportRequest(ExportTimeFrame.ALL_TIME,
            setOf(ExportCategory.MUSCLE_GROUPS, ExportCategory.EXERCISES)), today, zone).getJSONObject("data")
        val roots = export.getJSONArray("muscleGroups").getJSONObject(0).getJSONArray("completedWorkingSetIds")
        assertEquals(1, roots.length())
        assertEquals("root", roots.getString(0))
        val rows = export.getJSONArray("exercises").getJSONObject(0).getJSONArray("sets")
        assertEquals(4, rows.length())
        assertEquals("root", rows.getJSONObject(1).getString("pairId"))
        assertEquals("root", rows.getJSONObject(3).getString("segmentOf"))
        assertEquals("RIGHT", rows.getJSONObject(3).getString("side"))
    }

    @Test
    fun calendarScopesIncludeBothBoundariesLeapDayAndAllTimeFutureWithoutChangingHiddenValues() {
        val dates = listOf("2024-01-31", "2024-02-01", "2024-02-16", "2024-02-17", "2024-02-23", "2024-02-24", "2024-02-29", "2024-03-01", "2024-03-02")
        val data = AppData(
            scaleWeights = dates.mapIndexed { index, date -> ScaleWeightRecord(date, LocalDate.parse(date), 70.125 + index, if (index == 6) 0.0 else null) },
            bodyMeasurements = dates.mapIndexed { index, date -> BodyMeasurementRecord(date, LocalDate.parse(date), mapOf(BodyMeasurement.WAIST to 81.25 + index, BodyMeasurement.HIPS to 93.75 - index)) },
            preferences = Preferences(dataVisibility = DataVisibility().withVisible("waist", false)),
        )
        val expected = mapOf(
            ExportTimeFrame.SEVEN_DAYS to listOf("2024-02-24", "2024-02-29", "2024-03-01"),
            ExportTimeFrame.FOURTEEN_DAYS to listOf("2024-02-17", "2024-02-23", "2024-02-24", "2024-02-29", "2024-03-01"),
            ExportTimeFrame.THIRTY_DAYS to dates.subList(1, 8),
            ExportTimeFrame.THIS_MONTH to listOf("2024-03-01"),
            ExportTimeFrame.LAST_MONTH to dates.subList(1, 7),
            ExportTimeFrame.ALL_TIME to dates,
        )
        for ((frame, ids) in expected) {
            val document = ScopedDataExport.document(data, emptyList(), ScopedExportRequest(frame, setOf(ExportCategory.SCALE_WEIGHT, ExportCategory.BODY_METRICS)), today, zone)
            assertEquals(setOf("scaleWeight", "bodyMetrics"), document.getJSONObject("data").keys().asSequence().toSet())
            assertEquals(ids, document.getJSONObject("data").getJSONArray("scaleWeight").ids())
            assertEquals(ids, document.getJSONObject("data").getJSONArray("bodyMetrics").ids())
            assertFalse(document.has("schemaVersion"))
            assertThrows(IllegalArgumentException::class.java) { DataCodec.decode(document.toString()) }
        }
        val all = ScopedDataExport.document(data, emptyList(), ScopedExportRequest(ExportTimeFrame.ALL_TIME, setOf(ExportCategory.BODY_METRICS)), today, zone)
        assertEquals(81.25, all.getJSONObject("data").getJSONArray("bodyMetrics").getJSONObject(0).getJSONObject("centimeters").getDouble("waist"), 0.0)
        assertEquals(93.75, all.getJSONObject("data").getJSONArray("bodyMetrics").getJSONObject(0).getJSONObject("centimeters").getDouble("hips"), 0.0)
        assertEquals("2024-01-31", data.scaleWeights.first().id)
        assertFalse(data.preferences.dataVisibility.isVisible("waist"))
    }

    @Test
    fun workoutsUseLocalStartDatesNotesAreSeparateAndPhotosAndDraftsAreNeverExported() {
        val entry = SessionExercise("entry", "hold", listOf(
            LoggedSet("working", assistanceKg = 17.25, durationSeconds = 83.5, completed = true),
            LoggedSet("warmup", weightKg = 13.0, reps = 3, completed = true, warmup = true),
            LoggedSet("unfinished", reps = 11),
        ), notes = "PRIVATE entry note")
        fun workout(id: String, time: String) = Workout(id, id, Instant.parse(time).toEpochMilli(), Instant.parse(time).toEpochMilli() + 90000, listOf(entry), "PRIVATE workout note")
        val inside = workout("inside", "2024-02-24T08:00:00Z")
        val data = AppData(
            history = listOf(workout("future", "2024-03-02T08:00:00Z"), inside, workout("utc-is-24-local-is-23", "2024-02-24T07:59:59Z"), workout("end", "2024-03-02T07:59:59Z")),
            programs = listOf(TrainingProgram(id = "inactive", name = "Inactive"), TrainingProgram(id = "active", name = "Active")), activeProgramId = "active",
            active = workout("PRIVATE active", "2024-02-26T10:00:00Z"), workoutDraft = WorkoutDraft("PRIVATE draft"),
            progressPhotos = listOf(ProgressPhotoRecord(photos = mapOf(PhotoPosition.SIDE to "a".repeat(64)))),
            preferences = Preferences(displayName = "PRIVATE name"),
        )
        val catalog = listOf(Exercise("hold", "Supported Hold", "Lats", "Machine", secondary = listOf("Biceps"), frames = listOf("PRIVATE.png"), muscles = listOf("Lats", "Upper Back")))
        val week = ScopedDataExport.document(data, catalog, ScopedExportRequest(ExportTimeFrame.SEVEN_DAYS, setOf(ExportCategory.MUSCLE_GROUPS, ExportCategory.TRAINING_PROGRAMS, ExportCategory.WORKOUT_LOG)), today, zone)
        val payload = week.getJSONObject("data")
        assertEquals(setOf("muscleGroups", "trainingPrograms", "workoutLog"), payload.keys().asSequence().toSet())
        assertEquals(listOf("inactive", "active"), payload.getJSONArray("trainingPrograms").ids())
        assertEquals(listOf("inside", "end"), payload.getJSONArray("workoutLog").ids())
        val group = payload.getJSONArray("muscleGroups").getJSONObject(0)
        assertEquals(listOf("Lats", "Upper Back"), (0..1).map { group.getJSONArray("primaryMuscles").getString(it) })
        assertEquals("Biceps", group.getJSONArray("secondaryMuscles").getString(0))
        assertEquals(1, group.getJSONArray("completedWorkingSetIds").length())
        assertEquals("working", group.getJSONArray("completedWorkingSetIds").getString(0))
        val selected = setOf(ExportCategory.WORKOUT_LOG, ExportCategory.EXERCISES)
        val granular = ScopedDataExport.document(data, catalog, ScopedExportRequest(ExportTimeFrame.SEVEN_DAYS, selected), today, zone)
        val text = granular.toString()
        assertFalse(text.contains("PRIVATE"))
        assertFalse(text.contains("a".repeat(64)))
        val sets = granular.getJSONObject("data").getJSONArray("exercises").getJSONObject(0).getJSONArray("sets")
        assertEquals(17.25, sets.getJSONObject(0).getDouble("assistanceKg"), 0.0)
        assertEquals(83.5, sets.getJSONObject(0).getDouble("durationSeconds"), 0.0)
        assertTrue(sets.getJSONObject(0).isNull("weightKg"))
        assertEquals(3, sets.length())
        val notes = ScopedDataExport.document(data, catalog, ScopedExportRequest(categories = setOf(ExportCategory.WORKOUT_LOG_NOTES)), today, zone).getJSONObject("data")
        assertEquals(setOf("workoutLogNotes"), notes.keys().asSequence().toSet())
        assertEquals("PRIVATE entry note", notes.getJSONArray("workoutLogNotes").getJSONObject(0).getJSONArray("exercises").getJSONObject(0).getString("notes"))
        assertEquals(data, DataCodec.decode(DataCodec.encode(data)))
    }

    @Test
    fun profileExportHasExplicitSavedFieldsAndDoesNotIncludePrivateSetupDrafts() {
        val data = AppData(
            preferences = Preferences(displayName = "Renée", weeklyWorkoutGoal = 4),
            onboarding = OnboardingState(gender = ProfileGender.NON_BINARY, heightCm = "172.25",
                weightKg = "PRIVATE baseline", profileDraft = ProfileSetupDraft(name = "PRIVATE draft")),
        )
        val document = ScopedDataExport.document(data, emptyList(), ScopedExportRequest(ExportTimeFrame.ALL_TIME, setOf(ExportCategory.USER_PROFILE)), today, zone)
        val profile = document.getJSONObject("data").getJSONObject("userProfile")
        assertEquals(setOf("displayName", "gender", "heightCm", "weeklyWorkoutGoal"), profile.keys().asSequence().toSet())
        assertEquals("Renée", profile.getString("displayName"))
        assertEquals("NON_BINARY", profile.getString("gender"))
        assertEquals(172.25, profile.getDouble("heightCm"), 0.0)
        assertEquals(4, profile.getInt("weeklyWorkoutGoal"))
        assertFalse(document.toString().contains("PRIVATE"))
    }

    @Test
    fun categorySnapshotsAreExplicitAndNothingChosenIsRefused() {
        val data = AppData(
            preferences = Preferences(pounds = true, restSeconds = 73, autoRest = false, displayName = "Renée", dismissedTutorials = setOf("bodyCharts"),
                keepAlive = true, showWorkoutTimer = false, showBodyweightContribution = false, distanceImperial = true,
                restAfterLastWarmupSet = false, restBetweenExercises = true, supersetAutoNext = false, restBetweenSidesPercent = 37,
                palette = AppPalette.EMBER),
            routines = listOf(Routine("routine", "Library routine", listOf("custom"))),
            programs = listOf(TrainingProgram(id = "plan", name = "Manual plan")),
            gyms = listOf(GymProfile(id = "gym", name = "Garage")),
            exerciseDefaults = mapOf("custom" to ExerciseDefaults("Global exercise note", 81, true)),
            customExercises = listOf(Exercise("custom", "My Hold", "Lats", "Machine", custom = true)),
        )
        val selected = setOf(ExportCategory.USER_PROFILE, ExportCategory.WORKOUT_SETTINGS, ExportCategory.WORKOUTS, ExportCategory.TRAINING_PROGRAMS, ExportCategory.GYM_PROFILES, ExportCategory.EXERCISE_SETTINGS, ExportCategory.CUSTOM_EXERCISES)
        val payload = ScopedDataExport.document(data, emptyList(), ScopedExportRequest(ExportTimeFrame.LAST_MONTH, selected), today, zone).getJSONObject("data")
        assertEquals(setOf("userProfile", "workoutSettings", "workouts", "trainingPrograms", "gymProfiles", "exerciseSettings", "customExercises"), payload.keys().asSequence().toSet())
        assertEquals("Renée", payload.getJSONObject("userProfile").getString("displayName"))
        assertEquals(setOf("pounds", "restSeconds", "autoRest", "showRir", "exerciseAutoNext", "keepAlive", "showWorkoutTimer", "showBodyweightContribution", "distanceImperial", "restAfterLastWarmupSet", "restBetweenExercises", "supersetAutoNext", "restBetweenSidesPercent", "rateEffortAfterExercise", "effortPromptTiming", "workoutKeypad", "weeklyWorkoutGoal", "palette"), payload.getJSONObject("workoutSettings").keys().asSequence().toSet())
        assertEquals("EMBER", payload.getJSONObject("workoutSettings").getString("palette"))
        assertEquals(73, payload.getJSONObject("workoutSettings").getInt("restSeconds"))
        assertTrue(payload.getJSONObject("workoutSettings").getBoolean("keepAlive"))
        assertFalse(payload.getJSONObject("workoutSettings").getBoolean("showWorkoutTimer"))
        assertFalse(payload.getJSONObject("workoutSettings").getBoolean("showBodyweightContribution"))
        assertTrue(payload.getJSONObject("workoutSettings").getBoolean("distanceImperial"))
        assertFalse(payload.getJSONObject("workoutSettings").getBoolean("restAfterLastWarmupSet"))
        assertTrue(payload.getJSONObject("workoutSettings").getBoolean("restBetweenExercises"))
        assertFalse(payload.getJSONObject("workoutSettings").getBoolean("supersetAutoNext"))
        assertEquals(37, payload.getJSONObject("workoutSettings").getInt("restBetweenSidesPercent"))
        assertEquals(listOf("routine"), payload.getJSONArray("workouts").ids())
        assertEquals(listOf("plan"), payload.getJSONArray("trainingPrograms").ids())
        assertEquals(listOf("gym"), payload.getJSONArray("gymProfiles").ids())
        assertEquals(listOf("custom"), payload.getJSONArray("customExercises").ids())
        assertEquals(81, payload.getJSONObject("exerciseSettings").getJSONObject("custom").getInt("restSeconds"))
        assertThrows(IllegalArgumentException::class.java) { ScopedDataExport.document(data, emptyList(), ScopedExportRequest(), today, zone) }
    }

    @Test
    fun foodAndStepsAreExportedByNameWithTheirDatesAndUnknownIsNotZero() {
        val roti = Food("own", "Millet roti", Nutrients.of(250.0, 8.0, 50.0, 2.0), listOf(FoodMeasure("roti", 40.0)), recipe = FoodRecipe(listOf(RecipeItem(null, "Millet flour", Nutrients.of(360.0, 11.0, 70.0, 4.0), 100.0)), 150.0), kind = FoodKind.MY_RECIPE)
        val quick = FoodServing.quick("Lunch out", Nutrients(listOf(600.0) + List(Nutrient.entries.size - 1) { null }))
        val data = AppData(
            nutrition = NutritionLog(listOf(FoodEntry("old", today.minusDays(9), Meal.DINNER, quick, 1), FoodEntry("a", today, Meal.BREAKFAST, roti.serving(count = 2.0), 2), FoodEntry("b", today, Meal.LUNCH, quick, 3)),
                listOf(roti), listOf(SavedMeal("m", "Usual breakfast", listOf(roti.serving()), 4)), NutritionGoals(2000, 90, fat = 60)),
            healthConnect = HealthConnectSyncState(dailySteps = listOf(HealthConnectStepDay(today, 0), HealthConnectStepDay(today.minusDays(1), 8123), HealthConnectStepDay(today.minusDays(20), 9000))),
        )
        val out = ScopedDataExport.document(data, emptyList(), ScopedExportRequest(ExportTimeFrame.SEVEN_DAYS, setOf(ExportCategory.FOOD_LOG, ExportCategory.OWN_FOODS, ExportCategory.FOOD_GOALS, ExportCategory.STEPS)), today, zone).getJSONObject("data")
        out.getJSONObject("foodGoals").let { assertEquals(listOf(2000, 90, 60), listOf("kcal", "protein", "fat").map(it::getInt)); assertTrue("not set is not zero", it.isNull("carbs")) }
        val log = out.getJSONArray("foodLog")
        assertEquals(2, log.length())
        log.getJSONObject(0).let {
            assertEquals(listOf("2024-03-01", "Breakfast", "Millet roti", "roti"), listOf("date", "meal", "food", "measure").map(it::getString))
            assertEquals(listOf(80.0, 2.0), listOf("amount", "measureCount").map(it::getDouble))
            assertEquals(200.0, it.getJSONObject("nutrients").getDouble("kcal_kcal"), 1e-9)
        }
        log.getJSONObject(1).let { assertTrue(it.isNull("amount") && it.getJSONObject("nutrients").isNull("protein_g")) }
        assertEquals("Millet flour", out.getJSONObject("ownFoods").getJSONArray("foods").getJSONObject(0).getJSONArray("ingredients").getJSONObject(0).getString("name"))
        assertEquals("Usual breakfast", out.getJSONObject("ownFoods").getJSONArray("meals").getJSONObject(0).getString("name"))
        assertEquals(2000, out.getJSONObject("foodGoals").getInt("kcal"))
        assertEquals("a measured zero stays", listOf(8123L, 0L), (0..1).map { out.getJSONArray("steps").getJSONObject(it).getLong("steps") })
        assertEquals("everything can be chosen at once", ExportCategory.entries.size, ScopedDataExport.document(data, emptyList(), ScopedExportRequest(categories = ExportCategory.entries.toSet()), today, zone).getJSONObject("data").length())
    }

    @Test
    fun aPartIsNotTakenForABackupAndSaysWhy() {
        val part = ScopedDataExport.document(AppData(), emptyList(), ScopedExportRequest(categories = setOf(ExportCategory.STEPS)), today, zone)
        assertTrue("only part" in assertThrows(IllegalArgumentException::class.java) { DataCodec.decode(part.toString()) }.message!!)
    }

    @Test
    fun whatIsSavedIsCountedInWords() {
        assertEquals(emptyList<String>(), AppData().whatIsSaved())
        val data = AppData(history = List(2) { Workout(name = "One") }, scaleWeights = listOf(ScaleWeightRecord("w", today, 70.0)), routines = listOf(Routine(name = "A", exerciseIds = emptyList())))
        assertEquals("2 workouts, 1 weigh-in and 1 template", data.whatIsSaved().inWords())
    }
}
