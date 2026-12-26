package org.openfactor.app

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.LocalDate
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Everything goes out in one file and comes back from it, the way a person moves to a new phone. */
@RunWith(AndroidJUnit4::class)
class BackupExportJourneyTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val store = WorkoutStore(context)
    private val photos = ProgressPhotoStore(context)
    private lateinit var before: AppData
    private val file = File(context.cacheDir, "backup-journey.json")
    private val picker = StandInFiles(file)
    private val today = LocalDate.now()

    @Before fun ready() {
        before = store.load()
        check(before.progressPhotos.isEmpty()) { "Run this on a phone without progress photos" }
        file.delete()
        instrumentation.addMonitor(picker)
    }
    @After fun putBack() { instrumentation.removeMonitor(picker); file.delete(); store.save(before) }

    private fun exists(matcher: SemanticsMatcher) = runCatching { compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }.getOrDefault(false)
    private fun await(text: String) = await(text, hasText(text, substring = true))
    private fun await(what: String, matcher: SemanticsMatcher) {
        runCatching { compose.waitUntil(20_000) { exists(matcher) } }.onFailure { throw AssertionError("Waiting for $what\n${compose.onAllNodes(isRoot()).printToString(Int.MAX_VALUE)}", it) }
    }
    private fun tap(text: String) {
        val button = (hasText(text) or hasContentDescription(text)) and hasClickAction()
        await(text, button)
        compose.onAllNodes(button).onFirst().performSemanticsAction(SemanticsActions.OnClick)
    }

    private fun picture(colour: Int): Pair<String, ByteArray> {
        val bytes = ByteArrayOutputStream().also { out -> Bitmap.createBitmap(90, 120, Bitmap.Config.ARGB_8888).apply { eraseColor(colour) }.compress(Bitmap.CompressFormat.JPEG, 90, out) }.toByteArray()
        return photos.attach(bytes.inputStream()) to bytes
    }

    private fun someone(front: String, side: String): AppData {
        val roti = Food("own-roti", "Test millet roti", Nutrients.of(250.0, 8.0, 50.0, 2.0), listOf(FoodMeasure("roti", 40.0)))
        val gym = GymProfile(id = "gym", name = "Test gym", equipmentIds = setOf("dumbbell"))
        return AppData(
            onboarding = OnboardingState(completed = true, heightCm = "172", gender = ProfileGender.WOMAN), gyms = listOf(gym),
            preferences = Preferences(foodTracking = true, stepGoal = 9000, displayName = "Test person", foodNotes = listOf("My rotis are millet")),
            history = List(3) { Workout("w$it", "Test session $it", 1_700_000_000_000 + it * 86_400_000L, 1_700_000_360_000 + it * 86_400_000L,
                listOf(SessionExercise("e$it", "row", listOf(LoggedSet("s$it", 40.0 + it, 8, completed = true)))), notes = "Felt fine") },
            routines = listOf(Routine("r", "Test day", listOf("row"))),
            scaleWeights = List(4) { ScaleWeightRecord("kg$it", today.minusDays(it.toLong()), 70.0 - it) },
            bodyMeasurements = listOf(BodyMeasurementRecord("tape", today, mapOf(BodyMeasurement.WAIST to 81.5))),
            progressPhotos = listOf(ProgressPhotoRecord("p", today, mapOf(PhotoPosition.FRONT to front, PhotoPosition.SIDE to side), "Morning")),
            healthConnect = HealthConnectSyncState(lastSyncedAtMillis = 1_700_000_000_000, firstDate = today.minusDays(6), lastDate = today, stepsAccess = true, dailySteps = List(5) { HealthConnectStepDay(today.minusDays(it.toLong()), 7000L + it) }),
            nutrition = NutritionLog(List(6) { FoodEntry("f$it", today.minusDays(it / 2L), Meal.entries[it % 4], roti.serving(count = 1.0 + it), 10L + it) }, listOf(roti),
                listOf(SavedMeal("m", "Test breakfast", listOf(roti.serving()), 5)), NutritionGoals(2100, 95)),
        )
    }

    @Test fun everythingIsSavedToAFileAndComesBackOnAnEmptyPhone() {
        val (front, frontBytes) = picture(0xFF557799.toInt()); val (side, sideBytes) = picture(0xFF995577.toInt())
        store.save(someone(front, side))
        var saved = AppData()
        ActivityScenario.launch(MainActivity::class.java).use { activity ->
            tap("Settings"); tap("Back up and export")
            await("Everything")
            for (line in listOf("3 workouts", "6 foods eaten", "2 foods and meals of your own", "4 weigh-ins", "1 day of measurements", "2 progress photos", "5 days of steps", "1 template", "Goals and settings"))
                compose.onNodeWithText(line).performScrollTo().assertIsDisplayed()
            compose.onNodeWithText("not encrypted", substring = true).assertIsDisplayed()
            // Changing one's mind in the file picker leaves everything as it was.
            picker.answers = false
            tap("Save to a file"); compose.waitUntil(10_000) { picker.opened == 1 }
            activity.recreate()
            await("Everything")
            assertFalse(file.exists())
            picker.answers = true
            tap("Save to a file"); await("Everything is saved in the file")
            saved = store.load()
        }
        assertEquals(6, saved.nutrition.entries.size)

        // Another phone: nothing in it, not even the pictures.
        store.save(AppData(onboarding = OnboardingState(completed = true)))
        photos.clean(emptySet())
        assertFalse(photos.file(front).exists())
        ActivityScenario.launch(MainActivity::class.java).use {
            tap("Settings")
            picker.answers = false
            val opened = picker.opened
            tap("Restore backup")
            compose.waitUntil(10_000) { picker.opened == opened + 1 }
            compose.waitForIdle()
            assertTrue(store.load().history.isEmpty())
            picker.answers = true
            tap("Restore backup")
            await("Everything"); await("6 foods eaten")
            compose.onNodeWithText("replaces everything", substring = true).assertDoesNotExist()
            assertTrue("nothing is replaced before it is confirmed", store.load().history.isEmpty())
            tap("Restore"); await("Backup restored")
            compose.waitUntil(10_000) { store.load().history.size == 3 }
            // Food came with the backup, and with it its own tab.
            tap("Back"); tap("Food")
            await("Test millet roti")
        }
        val back = store.load()
        assertEquals(saved.nutrition, back.nutrition)
        assertEquals(saved, back)
        assertArrayEquals(frontBytes, photos.file(front).readBytes())
        assertArrayEquals(sideBytes, photos.file(side).readBytes())
    }

    @Test fun aPartIsChosenByNameAndIsAddedToTheApp() {
        val someone = someone("", "").copy(progressPhotos = emptyList())
        store.save(someone)
        ActivityScenario.launch(MainActivity::class.java).use {
            tap("Settings"); tap("Back up and export"); tap("Choose what to include")
            await("Food log")
            for (group in 0..3) compose.onAllNodesWithText("None").onFirst().performScrollTo().performClick()
            compose.onNodeWithText("Save to a file").assertIsNotEnabled()
            for (kind in listOf("Finished workouts", "Workout notes", "Food log", "Weight")) compose.onNodeWithText(kind).performScrollTo().performClick()
            tap("Save to a file"); await("Saved")
            assertEquals(setOf("workoutLog", "workoutLogNotes", "foodLog", "scaleWeight"), JSONObject(file.readText()).getJSONObject("data").keys().asSequence().toSet())
            // One step back is the page before, not out of it.
            tap("Back"); await("Everything"); tap("Back")
            tap("Restore backup"); await("All here")
            compose.onNodeWithText("Restore", useUnmergedTree = false).assert(hasClickAction().not())
            tap("Done"); await("Restore backup")
        }
        // Another phone, with a workout and a weigh-in of its own and an older copy of one in the file.
        val own = Workout("own", "Mine", 1_700_900_000_000, 1_700_900_360_000, listOf(SessionExercise("own-e", "row", listOf(LoggedSet("own-s", 60.0, 5, completed = true)))))
        val phone = AppData(onboarding = OnboardingState(completed = true), gyms = someone.gyms, preferences = Preferences(displayName = "Me", restSeconds = 45),
            history = listOf(own, someone.history[1].copy(name = "Renamed since")), scaleWeights = listOf(ScaleWeightRecord("mine", today, 66.0)))
        store.save(phone)
        ActivityScenario.launch(MainActivity::class.java).use {
            tap("Settings"); tap("Restore backup")
            await("3 workouts"); await("2 new, 1 replaced")
            compose.onNode(hasText("6 foods eaten") and isToggleable()).assertIsOn().performClick().assertIsOff()
            assertEquals("nothing is added before it is confirmed", phone.history, store.load().history)
            tap("Restore"); await("Restored 3 workouts and 4 weigh-ins")
            val added = store.load()
            assertEquals((someone.history + own).toSet(), added.history.toSet())
            assertEquals(5, added.scaleWeights.size)
            assertTrue(added.nutrition.entries.isEmpty())
            assertEquals(phone.preferences, added.preferences)
            tap("Undo")
            compose.waitUntil(10_000) { store.load().history.size == 2 }
            store.load().let { assertEquals(phone.history to phone.scaleWeights, it.history to it.scaleWeights) }
        }
    }

    @Test fun oneThingIsTakenOutOfAWholeBackup() {
        val (front, bytes) = picture(0xFF557799.toInt()); val (side, _) = picture(0xFF995577.toInt())
        val someone = someone(front, side)
        file.outputStream().use { photos.export(someone, it) }
        val phone = AppData(onboarding = OnboardingState(completed = true), gyms = someone.gyms, scaleWeights = listOf(ScaleWeightRecord("mine", today, 66.0)))
        store.save(phone)
        photos.clean(emptySet())
        ActivityScenario.launch(MainActivity::class.java).use {
            tap("Settings"); tap("Restore backup")
            await("This replaces everything in the app now"); await("Replace everything")
            tap("Choose what to restore"); await("2 progress photos")
            compose.onNode(hasText("Restore") and hasClickAction()).assertDoesNotExist()
            // Back is one page, not out of the file.
            tap("Back"); await("Replace everything"); tap("Choose what to restore")
            compose.onNode(hasText("2 progress photos") and isToggleable()).performScrollTo().assertIsOff().performClick()
            tap("Restore"); await("Restored 2 progress photos")
        }
        val back = store.load()
        assertEquals(someone.progressPhotos, back.progressPhotos)
        assertArrayEquals(bytes, photos.file(front).readBytes())
        assertEquals(phone.scaleWeights to phone.history, back.scaleWeights to back.history)
    }

    @Test fun turningThePhoneDoesNotGiveTheNextFileTheChoicesOfTheLast() {
        val someone = someone("", "").copy(progressPhotos = emptyList())
        file.outputStream().use { photos.export(someone, it) }
        // Goals are something to lose too, even before anything is logged.
        store.save(AppData(onboarding = OnboardingState(completed = true), nutrition = NutritionLog(goals = NutritionGoals(1800))))
        ActivityScenario.launch(MainActivity::class.java).use { activity ->
            tap("Settings"); tap("Restore backup")
            await("Replace everything")
            activity.recreate()
            await("Restore backup")
            file.writeText("""{"format":"open-factor-scoped-export","formatVersion":1,"timeFrame":"ALL_TIME","data":{"workouts":[{"id":"r2","name":"Lower","exerciseIds":["row"],"prescriptions":[]}]}}""")
            tap("Restore backup")
            await("1 template")
            compose.onNode(hasText("1 template") and isToggleable()).assertIsOn()
            tap("Restore"); await("Restored 1 template")
        }
        assertEquals("Lower", store.load().routines.single().name)
        assertEquals(1800, store.load().nutrition.goals.kcal)
    }

    /** What a file saved by 0.21 to 0.25 looks like, trimmed to one workout. */
    @Test fun aFileFromBeforeItCouldBeRestoredIsRead() {
        file.writeText("""{"format":"open-factor-scoped-export","formatVersion":1,"timeFrame":"ALL_TIME","policy":"Not a restorable backup.","data":{
            "workoutLog":[{"id":"w","name":"Upper 1","startedAt":1798204057226,"finishedAt":1798208921457,"restUntil":1798209021474,"gymId":"g","exercises":[
              {"id":"e","exerciseId":"row","sets":[{"id":"s","weightKg":65,"reps":8,"rir":1,"completed":true,"warmup":false,"kind":"STANDARD"}],"notes":"","reviewedEffortSetIds":["s"]}],"notes":""}],
            "exercises":[{"workoutId":"w","entryId":"e","date":"2026-12-25","exerciseId":"row","exerciseName":"Cable row","sets":[]}],
            "muscleGroups":[{"workoutId":"w","entryId":"e","primaryMuscles":["Lats"]}],
            "workouts":[{"id":"r","name":"Upper 1","exerciseIds":["row"],"prescriptions":[]}]}}""")
        store.save(AppData(onboarding = OnboardingState(completed = true)))
        ActivityScenario.launch(MainActivity::class.java).use {
            tap("Settings"); tap("Restore backup")
            await("1 workout"); await("1 template")
            tap("Restore"); await("Restored 1 workout and 1 template")
        }
        val back = store.load()
        assertEquals(LoggedSet("s", 65.0, 8, rir = 1, completed = true), back.history.single().exercises.single().sets.single())
        assertEquals("Upper 1", back.routines.single().name)
    }
}

/** Android's file picker, answered at once with the same private file. */
private class StandInFiles(private val file: File) : Instrumentation.ActivityMonitor() {
    @Volatile var opened = 0
    @Volatile var answers = true

    override fun onStartActivity(intent: Intent): Instrumentation.ActivityResult? {
        if (intent.action != Intent.ACTION_CREATE_DOCUMENT && intent.action != Intent.ACTION_OPEN_DOCUMENT) return null
        opened++
        return Instrumentation.ActivityResult(if (answers) Activity.RESULT_OK else Activity.RESULT_CANCELED, if (answers) Intent().setData(Uri.fromFile(file)) else null)
    }
}
