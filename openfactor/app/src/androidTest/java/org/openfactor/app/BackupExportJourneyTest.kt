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
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Everything goes out in one file and comes back from it, the way a person moves to a new phone. */
@RunWith(AndroidJUnit4::class)
@OptIn(ExperimentalTestApi::class, ExperimentalCoroutinesApi::class)
class BackupExportJourneyTest {
    // Left to itself the rule carries on after a file is written on the thread that wrote it, and the message saying so
    // can be lost. Queued, that work returns to the main thread, as it does in the app.
    @get:Rule val compose = createEmptyComposeRule(effectContext = StandardTestDispatcher())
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
            await("Restore backup?"); await("6 foods eaten")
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

    @Test fun aPartIsChosenByNameAndCannotReplaceTheApp() {
        store.save(someone("", "").copy(progressPhotos = emptyList()))
        ActivityScenario.launch(MainActivity::class.java).use {
            tap("Settings"); tap("Back up and export"); tap("Choose what to include")
            await("Food log")
            for (group in 0..3) compose.onAllNodesWithText("None").onFirst().performScrollTo().performClick()
            compose.onNodeWithText("Save to a file").assertIsNotEnabled()
            compose.onNodeWithText("Food log").performScrollTo().performClick()
            compose.onNodeWithText("Steps").performScrollTo().performClick()
            tap("Save to a file"); await("Saved")
            val part = JSONObject(file.readText()).getJSONObject("data")
            assertEquals(setOf("foodLog", "steps"), part.keys().asSequence().toSet())
            assertEquals(6 to 5, part.getJSONArray("foodLog").length() to part.getJSONArray("steps").length())
            // One step back is the page before, not out of it.
            tap("Back"); await("Everything"); tap("Back")
            val now = store.load()
            tap("Restore backup"); await("only part of your data")
            assertEquals(now, store.load())
        }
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
