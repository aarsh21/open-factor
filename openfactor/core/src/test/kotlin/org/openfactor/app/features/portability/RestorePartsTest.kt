package org.openfactor.app

import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** Parts of a file come back into an app that has data of its own, and nothing that was there is lost. */
class RestorePartsTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    private val today = LocalDate.of(2026, 12, 26)
    private val everything = RestorePart.entries.toSet()
    private val catalog = setOf("row", "press")
    private val roti = Food("own-roti", "Millet roti", Nutrients.of(250.0, 8.0, 50.0, 2.0), listOf(FoodMeasure("roti", 40.0)), recipe = FoodRecipe(listOf(RecipeItem(null, "Millet flour", Nutrients.of(360.0, 11.0, 70.0, 4.0), 100.0)), 150.0), kind = FoodKind.MY_RECIPE)

    private fun workout(id: String, day: Int, kg: Double = 50.0, exercise: String = "row", notes: String = "") =
        Workout(id, "Upper $id", 1_798_000_000_000 + day * 86_400_000L, 1_798_003_600_000 + day * 86_400_000L,
            listOf(SessionExercise("$id-e", exercise, listOf(LoggedSet("$id-s", kg, 8, rir = 1, completed = true)), notes = notes)), notes)

    private val saved = AppData(
        history = listOf(workout("b", 2, exercise = "mine", notes = "Felt strong"), workout("a", 1)),
        routines = listOf(Routine("r", "Upper 1", listOf("row", "mine"))),
        templateSplits = listOf(TemplateSplit("s", "Week", listOf("r", null, null, null, null, null, null))),
        customExercises = listOf(Exercise("mine", "My hold", "Lats", "Machine", custom = true)),
        gyms = listOf(GymProfile("g", "Garage", equipmentIds = setOf("dumbbell"))),
        scaleWeights = listOf(ScaleWeightRecord("w", today, 70.0)),
        bodyMeasurements = listOf(BodyMeasurementRecord("m", today, mapOf(BodyMeasurement.WAIST to 81.5))),
        exerciseDefaults = mapOf("row" to ExerciseDefaults("Elbows in", 90)),
        preferences = Preferences(pounds = true, restSeconds = 75, displayName = "Somebody", weeklyWorkoutGoal = 4, stepGoal = 9000, foodTracking = true),
        onboarding = OnboardingState(completed = true, gender = ProfileGender.WOMAN, heightCm = "172.5"),
        healthConnect = HealthConnectSyncState(1_798_200_000_000, today.minusDays(3), today, List(3) { HealthConnectStepDay(today.minusDays(it.toLong()), 7000L + it) }.sortedBy { it.date }, stepsAccess = true),
        nutrition = NutritionLog(listOf(FoodEntry("f1", today, Meal.LUNCH, roti.serving(count = 2.0), 10), FoodEntry("f2", today, Meal.DINNER, FoodServing.quick("Out", Nutrients(listOf(600.0) + List(Nutrient.entries.size - 1) { null })), 20)),
            listOf(roti), listOf(SavedMeal("sm", "Usual", listOf(roti.serving()), 4)), NutritionGoals(2000, 90, fat = 60)),
    )

    private fun export(data: AppData = saved, categories: Set<ExportCategory> = ExportCategory.entries.toSet()) =
        JSONObject(ScopedDataExport.document(data, emptyList(), ScopedExportRequest(categories = categories), today, zone).toString())
    private fun file(data: AppData = saved, categories: Set<ExportCategory> = ExportCategory.entries.toSet()) = BackupContents.selected(export(data, categories))
    private fun AppData.plus(file: BackupContents, parts: Set<RestorePart> = everything) = restoring(file, parts, catalog)
    private val fresh = AppData(onboarding = OnboardingState(completed = true))

    @Test fun everythingChosenComesBackExactlyOnAnEmptyPhone() {
        val back = fresh.plus(file()).data
        assertEquals(saved.history, back.history)
        assertEquals(saved.nutrition, back.nutrition)
        assertEquals(saved.healthConnect.dailySteps, back.healthConnect.dailySteps)
        back.healthConnect.validate()
        assertEquals(saved.copy(healthConnect = back.healthConnect), back)
        assertEquals(back, DataCodec.decode(DataCodec.encode(back)))
    }

    @Test fun theSameFileTwiceChangesNothing() {
        assertEquals(saved, saved.plus(file()).data)
        assertTrue(saved.restoreChanges(file(), catalog).none { it.any })
        assertTrue(saved.restoreChanges(BackupContents.whole(saved), catalog).none { it.any })
        val once = fresh.plus(file()).data
        assertEquals(once, once.plus(file()).data)
    }

    @Test fun whatIsInTheAppStaysAndOnlyTheSameRecordIsAsInTheFile() {
        val now = AppData(history = listOf(workout("new", 5), workout("a", 1, kg = 999.0)), routines = listOf(Routine("other", "Mine", listOf("press"))),
            scaleWeights = listOf(ScaleWeightRecord("today", today, 68.0)), gyms = listOf(GymProfile("home", "Home")), active = workout("running", 6).copy(finishedAt = null))
        val result = now.plus(file())
        assertEquals(listOf("new", "b", "a"), result.data.history.map { it.id })
        assertEquals(50.0, result.data.history.last().exercises.single().sets.single().weightKg!!, 0.0)
        assertEquals(1 to 1, result.changes.first { it.part == RestorePart.WORKOUTS }.let { it.added to it.replaced })
        assertEquals(listOf("other", "r"), result.data.routines.map { it.id })
        assertEquals(setOf("today", "w"), result.data.scaleWeights.map { it.id }.toSet())
        assertEquals("the gym in use stays first", listOf("home", "g"), result.data.gyms.map { it.id })
        assertEquals(now.active, result.data.active)
    }

    @Test fun onlyWhatIsChosenComesBack() {
        val back = fresh.plus(BackupContents.whole(saved), setOf(RestorePart.WEIGHT)).data
        assertEquals(fresh.copy(scaleWeights = saved.scaleWeights), back)
    }

    @Test fun aWorkoutBringsTheExerciseSomebodyMadeForItOrItsName() {
        assertEquals(saved.customExercises, fresh.plus(BackupContents.whole(saved), setOf(RestorePart.WORKOUTS)).data.customExercises)
        val without = file(categories = setOf(ExportCategory.WORKOUT_LOG))
        val back = fresh.plus(without).data
        assertTrue(back.customExercises.isEmpty())
        assertEquals(listOf("My hold", null), back.history.map { it.exercises.single().exerciseName })
        assertEquals("where the exercise is known, a name is no change", saved.history, saved.plus(without).data.history)
        // Files from before 0.26 name it only among the sets by exercise.
        val old = export(categories = setOf(ExportCategory.WORKOUT_LOG, ExportCategory.EXERCISES))
        old.getJSONObject("data").getJSONArray("workoutLog").getJSONObject(1).getJSONArray("exercises").getJSONObject(0).remove("exerciseName")
        assertEquals("My hold", fresh.plus(BackupContents.selected(old)).data.history.first().exercises.single().exerciseName)
        old.getJSONObject("data").records("exercises").forEach { it.put("exerciseName", it.getString("exerciseId")) }
        // The name can also stand among the sets by muscle, and a file that has it puts right what one without it left.
        val named = export(categories = setOf(ExportCategory.WORKOUT_LOG, ExportCategory.MUSCLE_GROUPS))
        named.getJSONObject("data").getJSONArray("workoutLog").getJSONObject(1).getJSONArray("exercises").getJSONObject(0).remove("exerciseName")
        val nameless = fresh.copy(history = saved.history)
        for (now in listOf(fresh, nameless)) assertEquals("My hold", now.plus(BackupContents.selected(named)).data.history.first().exercises.single().exerciseName)
        assertNull("an id is not a name", fresh.plus(BackupContents.selected(old)).data.history.first().exercises.single().exerciseName)
    }

    @Test fun notesThatWereLeftOutOfTheFileAreNotTakenFromTheApp() {
        val back = saved.plus(file(categories = setOf(ExportCategory.WORKOUT_LOG)))
        assertEquals("Felt strong", back.data.history.first().notes)
        assertFalse(back.changes.single().any)
        assertEquals("", fresh.plus(file(categories = setOf(ExportCategory.WORKOUT_LOG))).data.history.first().notes)
    }

    @Test fun foodFromAnOlderFileComesBackOnceWithItsNumbers() {
        val old = older()
        val back = fresh.plus(BackupContents.selected(old)).data
        assertEquals(saved.nutrition.entries.map { it.serving.nutrients.kcal }, back.nutrition.entries.map { it.serving.nutrients.kcal })
        assertEquals(listOf(Meal.LUNCH, Meal.DINNER), back.nutrition.entries.map { it.meal })
        assertEquals(2.0, back.nutrition.entries.first().serving.count, 1e-9)
        assertNull("not stated stays unknown", back.nutrition.entries.last().serving.nutrients[Nutrient.PROTEIN])
        assertTrue("nobody wrote down where it came from", back.nutrition.entries.first().serving.kind.estimate)
        assertTrue(back.preferences.foodTracking)
        assertEquals("a second time brings nothing", back, back.plus(BackupContents.selected(old)).data)
        assertEquals("what is still here is recognised", saved.nutrition, saved.plus(BackupContents.selected(old)).data.nutrition)
    }

    private fun older(data: AppData = saved) = export(data).also { file ->
        fun JSONObject.plain(key: String) = records(key).forEach { it.remove(ReadableFood.EXACT) }
        file.getJSONObject("data").apply { plain("foodLog"); getJSONObject("ownFoods").apply { plain("foods"); plain("meals") } }
    }

    @Test fun aNewerFileAfterAnOlderOneDoesNotDoubleTheFood() {
        val once = fresh.plus(BackupContents.selected(older())).data
        for (newer in listOf(file(), BackupContents.whole(saved))) {
            val result = once.plus(newer)
            assertEquals("the exact record takes the place of the readable one", saved.nutrition, result.data.nutrition)
            // The quick one says the same in both, so nobody would call it replaced.
            assertEquals(0 to 1, result.changes.single { it.part == RestorePart.FOOD_LOG }.let { it.added to it.replaced })
            assertEquals(result.data, result.data.plus(newer).data)
        }
    }

    @Test fun anAmountPutRightSinceIsTheSameFoodAndNotASecondOne() {
        val entry = saved.nutrition.entries.first()
        fun eaten(count: Double) = saved.copy(nutrition = saved.nutrition.copy(entries = listOf(entry.copy(serving = roti.serving(count = count)))))
        val back = eaten(3.0).plus(BackupContents.selected(older(eaten(2.0)))).data
        assertEquals("one lunch, as the file has it, still made of the same food", eaten(2.0).nutrition, back.nutrition)
        // Two of a kind in one meal, one of them deleted since: the other one is not taken for it.
        val two = saved.nutrition.copy(entries = listOf(entry, entry.copy(id = "f3", serving = roti.serving(count = 3.0))))
        val left = saved.copy(nutrition = two.copy(entries = two.entries.drop(1)))
        assertEquals(listOf(80f, 120f), left.plus(BackupContents.selected(older(saved.copy(nutrition = two)))).data.nutrition.entries.map { it.serving.grams.toFloat() }.sorted())
    }

    @Test fun foodMovedRenamedOrSavedTwiceInOlderFilesIsStillOneFood() {
        val entry = saved.nutrition.entries.first()
        fun day(change: (FoodEntry) -> FoodEntry) = AppData(nutrition = NutritionLog(listOf(change(entry)), listOf(roti)), onboarding = fresh.onboarding)
        val lunch = day { it }
        val dinner = day { it.copy(meal = Meal.DINNER) }
        val renamed = day { it.copy(serving = it.serving.copy(name = "Bajra roti")) }
        val more = day { it.copy(serving = roti.serving(count = 3.0)) }
        val old = BackupContents.selected(older(lunch))
        for (since in listOf(dinner, renamed, more)) {
            assertEquals(1, since.plus(old).data.nutrition.entries.size)
            for (newer in listOf(BackupContents.whole(since), BackupContents.selected(older(since)))) assertEquals(1, fresh.plus(old).data.plus(newer).data.nutrition.entries.size)
        }
        assertEquals("where it was moved to stays", Meal.DINNER, dinner.plus(old).data.nutrition.entries.single().meal)
        assertEquals(120.0, fresh.plus(old).data.plus(BackupContents.selected(older(more))).data.nutrition.entries.single().serving.grams, 1e-6)
    }

    @Test fun twoFoodsOfOneNameAreNotTakenForEachOther() {
        val thin = Food("thin", "Dal", Nutrients.of(100.0, 5.0, 12.0, 2.0)); val rich = Food("rich", "Dal", Nutrients.of(200.0, 9.0, 20.0, 8.0))
        fun of(vararg foods: Food) = fresh.copy(nutrition = NutritionLog(foods = foods.toList()))
        fun AppData.kcal() = nutrition.foods.map { it.per100g.kcal!!.toInt() }.sorted()
        val both = BackupContents.selected(older(of(thin, rich)))
        assertEquals("the deleted one comes back", listOf(100, 200), of(rich).plus(both).data.kcal())
        assertEquals("the one that is only in the app stays", listOf(100, 200), fresh.plus(both).data.plus(BackupContents.whole(of(rich))).data.kcal())
        val app = fresh.plus(BackupContents.selected(older(of(thin)))).data
        for (next in listOf(BackupContents.selected(older(of(rich))), BackupContents.whole(of(rich)))) assertEquals(listOf(100, 200), app.plus(next).data.kcal())
        assertEquals("one of two, as the only one in the next file", listOf(100, 200), fresh.plus(both).data.plus(BackupContents.selected(older(of(rich)))).data.kcal())
        fun tiffin(food: Food) = fresh.copy(nutrition = NutritionLog(meals = listOf(SavedMeal(food.id, "Tiffin", listOf(food.serving()), 1))))
        val meals = fresh.plus(BackupContents.selected(older(tiffin(thin)))).data
        for (next in listOf(BackupContents.selected(older(tiffin(rich))), BackupContents.whole(tiffin(rich)))) assertEquals(2, meals.plus(next).data.nutrition.meals.size)
        assertEquals(1, meals.plus(BackupContents.whole(tiffin(thin))).data.nutrition.meals.size)
    }

    @Test fun aProgramInAnOldFileComesBackAsASplit() {
        val program = TrainingProgram("p", "Old plan", days = listOf(ProgramDay("d", "Push", "Push", listOf(PlannedExercise(id = "x", exerciseId = "row", cycles = listOf(CycleTarget(listOf(SetTarget("t", 8, 10)))))))), cycleCount = 1)
        val whole = fresh.plus(BackupContents.whole(AppData(programs = listOf(program))), setOf(RestorePart.TEMPLATES)).data
        val old = JSONObject().put("format", SCOPED_EXPORT_FORMAT).put("formatVersion", 1).put("data", JSONObject().put("trainingPrograms", org.json.JSONArray().put(ProgramCodec.encode(program))))
        val back = fresh.plus(BackupContents.selected(JSONObject(old.toString()))).data
        assertEquals(1, back.templateSplits.size)
        assertEquals(whole.templateSplits to whole.routines, back.templateSplits to back.routines)
    }

    @Test fun aSettingAnOlderBackupDidNotKnowStaysAsItIs() {
        val now = fresh.copy(preferences = Preferences(foodTracking = true, vibration = false, clock24Hour = true, foodNotes = listOf("My katori is 180 ml")))
        val old = BackupContents.whole(saved, JSONObject().put("pounds", true).put("displayName", "Somebody"))
        assertEquals(now.preferences.copy(pounds = true), now.plus(old, setOf(RestorePart.SETTINGS)).data.preferences)
        val noted = now.plus(BackupContents.whole(saved.copy(preferences = Preferences(foodNotes = listOf("Millet rotis")))), setOf(RestorePart.SETTINGS)).data
        assertEquals(listOf("Millet rotis", "My katori is 180 ml"), noted.preferences.foodNotes)
        val full = now.copy(preferences = now.preferences.copy(foodNotes = List(MAX_FOOD_NOTES) { "Note $it" })).plus(BackupContents.whole(noted), setOf(RestorePart.SETTINGS))
        assertEquals(MAX_FOOD_NOTES to 2, full.data.preferences.foodNotes.size to full.changes.single().left)
        // The same inside a group of settings that has grown since.
        val quiet = now.copy(preferences = now.preferences.copy(dashboard = DashboardPreferences(showPhotos = false)))
        assertFalse(quiet.plus(BackupContents.whole(saved, JSONObject().put("dashboard", JSONObject().put("showSteps", false))), setOf(RestorePart.SETTINGS)).data.preferences.dashboard.showPhotos)
        assertEquals(now.preferences.foodNotes, now.plus(BackupContents.whole(saved), setOf(RestorePart.SETTINGS)).data.preferences.foodNotes)
    }

    @Test fun aWorkoutThatIsBeingCorrectedIsLeftAlone() {
        val now = saved.beginPastWorkoutEdit("a")
        val result = now.plus(file(saved.copy(history = saved.history.map { it.copy(name = "From the file") })))
        assertEquals(listOf("From the file", "Upper a"), result.data.history.map { it.name })
        assertEquals(1, result.changes.single { it.part == RestorePart.WORKOUTS }.left)
        assertEquals(now.pastWorkoutEdit, result.data.pastWorkoutEdit)
    }

    @Test fun aGoalThatIsNotInTheFileIsNotTakenAway() {
        val now = fresh.copy(nutrition = NutritionLog(goals = NutritionGoals(carbs = 220)), preferences = Preferences(displayName = "Me", stepGoal = 5000))
        val back = now.plus(file(saved.copy(preferences = saved.preferences.copy(stepGoal = null)), setOf(ExportCategory.FOOD_GOALS))).data
        assertEquals(NutritionGoals(2000, 90, carbs = 220, fat = 60), back.nutrition.goals)
        assertEquals(5000, back.preferences.stepGoal)
    }

    @Test fun settingsAreOnlyThoseTheFileSpeaksOf() {
        val now = fresh.copy(preferences = Preferences(theme = AppTheme.LIGHT, displayName = "Me", clock24Hour = true))
        val back = now.plus(file(categories = setOf(ExportCategory.WORKOUT_SETTINGS))).data.preferences
        assertEquals(now.preferences.copy(pounds = true, restSeconds = 75, weeklyWorkoutGoal = 4), back)
    }

    @Test fun stepsStayWithinTheMonthAndNeverGoDown() {
        val now = fresh.copy(healthConnect = HealthConnectSyncState(1, today.minusDays(5), today, listOf(HealthConnectStepDay(today, 12_000)), stepsAccess = true))
        val back = now.plus(file()).data.healthConnect
        assertEquals(12_000L, back.dailySteps.last().count)
        assertEquals(3, back.dailySteps.size)
        val later = now.copy(healthConnect = now.healthConnect.copy(firstDate = today.plusDays(60), lastDate = today.plusDays(60), dailySteps = emptyList()))
        val none = later.plus(file())
        assertEquals(later.healthConnect, none.data.healthConnect)
        val future = AppData(healthConnect = HealthConnectSyncState(dailySteps = listOf(HealthConnectStepDay(LocalDate.now().plusYears(3), 5))))
        assertEquals("a damaged day does not push out the real ones", now.healthConnect, now.plus(BackupContents.whole(future), setOf(RestorePart.STEPS)).data.healthConnect)
        none.changes.single { it.part == RestorePart.STEPS }.let { assertEquals("days too old for the app are not called here", it.total, it.left) }
    }

    @Test fun picturesAreAddedAndNeverSwapped() {
        fun record(vararg photos: Pair<PhotoPosition, Char>) = ProgressPhotoRecord("p", today, photos.associate { it.first to it.second.toString().repeat(64) })
        val now = AppData(progressPhotos = listOf(record(PhotoPosition.FRONT to 'a')))
        val back = now.plus(BackupContents.whole(AppData(progressPhotos = listOf(record(PhotoPosition.FRONT to 'b', PhotoPosition.SIDE to 'c')))), setOf(RestorePart.PHOTOS))
        assertEquals(record(PhotoPosition.FRONT to 'a', PhotoPosition.SIDE to 'c'), back.data.progressPhotos.single())
        assertEquals(RestoreChange(RestorePart.PHOTOS, "2 progress photos", 2, added = 1, replaced = 0, left = 1), back.changes.single())
    }

    @Test fun onlyANewAppHasNothingToLose() {
        val all = setOf("dumbbell", "barbell")
        val new = AppData(onboarding = OnboardingState(completed = true), gyms = listOf(GymProfile(name = "Everything gym", equipmentIds = all)), preferences = Preferences(pounds = true))
        assertTrue(AppData().nothingToLose(all) && new.nothingToLose(all))
        val set = listOf(
            new.copy(gyms = new.gyms.map { it.copy(equipmentIds = setOf("dumbbell")) }), new.copy(gyms = new.gyms + GymProfile(name = "Home")),
            new.copy(nutrition = NutritionLog(goals = NutritionGoals(2100, 95))), new.copy(preferences = Preferences(displayName = "Me")), new.copy(preferences = Preferences(stepGoal = 8000)),
            new.copy(onboarding = new.onboarding.copy(heightCm = "172")), new.copy(favorites = setOf("row")), new.copy(exerciseDefaults = mapOf("row" to ExerciseDefaults())),
            new.copy(routines = listOf(Routine("r", "Day", listOf("row")))), new.copy(active = workout("w", 1)),
        )
        set.forEachIndexed { at, app -> assertFalse("$at", app.nothingToLose(all)) }
    }

    @Test fun aProfileWithoutANameIsStillSomebodys() {
        val now = AppData(onboarding = OnboardingState(heightCm = "180"))
        val change = now.plus(BackupContents.whole(AppData(onboarding = OnboardingState(heightCm = "172"))), setOf(RestorePart.PROFILE)).changes.single()
        assertEquals(0 to 1, change.added to change.replaced)
    }

    @Test fun theGymEveryPhoneStartsWithIsNotDoubled() {
        val now = fresh.copy(gyms = listOf(GymProfile("here", "Everything gym", equipmentIds = setOf("dumbbell"))))
        val back = now.plus(file(saved.copy(gyms = listOf(GymProfile("there", "Everything gym", equipmentIds = setOf("dumbbell"))))))
        assertEquals(now.gyms, back.data.gyms)
    }

    @Test fun aFileWithNothingToPutBackSaysWhy() {
        val notes = assertThrows(IllegalArgumentException::class.java) { file(categories = setOf(ExportCategory.WORKOUT_LOG_NOTES)) }
        assertTrue("workout notes" in notes.message!! && "finished workouts" in notes.message!!)
        assertThrows(IllegalArgumentException::class.java) { file(AppData(), setOf(ExportCategory.STEPS)) }
        assertEquals(listOf(ExportCategory.WORKOUT_LOG_NOTES), file(categories = setOf(ExportCategory.WORKOUT_LOG_NOTES, ExportCategory.SCALE_WEIGHT)).stranded)
        assertThrows(IllegalArgumentException::class.java) { BackupContents.selected(export().put("formatVersion", 2)) }
    }

    @Test fun undoPutsBackWhatItTouchedAndLeavesWhatHappenedSince() {
        val before = AppData(history = listOf(workout("a", 1, kg = 60.0)), onboarding = OnboardingState(completed = true))
        val commands = WorkoutCommands(before, CoroutineScope(Dispatchers.Unconfined), write = {})
        val undo = commands.restoreParts(file(), setOf(RestorePart.WORKOUTS), catalog)!!
        assertEquals(2, commands.data.value.history.size)
        commands.settings { it.copy(restSeconds = 45) }
        assertTrue(undo.possible(commands.data.value))
        commands.undoRestore(undo)
        assertEquals(before.copy(preferences = Preferences(restSeconds = 45)), commands.data.value)

        val again = commands.restoreParts(file(), setOf(RestorePart.WORKOUTS), catalog)
        assertNotNull(again)
        commands.deleteWorkout("b")
        val since = commands.data.value
        assertFalse(again!!.possible(since))
        commands.undoRestore(again)
        assertEquals("nothing newer goes with it", since, commands.data.value)
        assertNull(commands.restoreParts(file(categories = setOf(ExportCategory.SCALE_WEIGHT)), emptySet(), catalog))
    }
}
