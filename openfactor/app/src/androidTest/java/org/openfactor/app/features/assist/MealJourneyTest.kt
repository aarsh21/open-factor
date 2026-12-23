package org.openfactor.app

import android.graphics.Bitmap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.LocalDate
import java.time.LocalTime
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/** Meals read by a pretend provider, in the shipped activity: connected, looked at, put right, logged and taken back. */
class MealJourneyTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val fake = FakeProvider()
    private val key = "sk-journey-0123456789"
    private val mine get() = AiConnection(AiProvider.CUSTOM, AiModel("plate-1"), fake.address)

    @Before fun empty() { AiVault(context).clear(); MealKeep(context).clear() }
    @After fun close() { fake.close(); empty() }

    private fun exists(matcher: SemanticsMatcher) = runCatching { compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }.getOrDefault(false)
    private fun await(matcher: SemanticsMatcher) = compose.waitUntil(20_000) { exists(matcher) }
    private fun await(text: String) = await(hasText(text))
    private fun tap(matcher: SemanticsMatcher) {
        await(matcher and hasClickAction())
        val node = compose.onAllNodes(matcher and hasClickAction()).onFirst()
        runCatching { node.performScrollTo() }
        // A floating bar may lie over a row that is on the page; pressing the row itself is what is meant here.
        node.performSemanticsAction(SemanticsActions.OnClick)
    }
    private fun tap(text: String) = tap(hasText(text) or hasContentDescription(text))
    private fun row(food: String) = hasText(food) and hasClickAction()
    private fun reveal(matcher: SemanticsMatcher) = compose.waitUntil(20_000) { runCatching { compose.onNodeWithTag("Meal").performScrollToNode(matcher) }.isSuccess }
    private fun type(field: String, value: String) { await(hasSetTextAction() and hasText(field)); compose.onNode(hasSetTextAction() and hasText(field)).performTextReplacement(value) }
    private val log = hasText("Log ", substring = true) and (hasText(" kcal", substring = true) or hasText(" of ", substring = true)) and hasClickAction()

    private fun journey(data: AppData = AppData(preferences = Preferences(foodTracking = true)), test: (WorkoutStore, ActivityScenario<MainActivity>) -> Unit) {
        val store = WorkoutStore(context)
        val before = store.load()
        try {
            store.save(data.copy(onboarding = OnboardingState(completed = true)))
            ActivityScenario.launch(MainActivity::class.java).use { test(store, it) }
        } finally { store.save(before) }
    }
    private fun WorkoutStore.awaitFoods(count: Int) = compose.waitUntil(10_000) { load().nutrition.entries.size == count }
    private fun say(words: String) {
        tap(hasText("Food") and isSelectable())
        tap("Log ${Meal.at(LocalTime.now()).label.lowercase()}")
        await(hasContentDescription("Search foods") or hasContentDescription("Search, or write the whole meal"))
        compose.onNode(hasSetTextAction()).performTextReplacement(words)
    }

    @Test fun aKeyIsPastedOnceAndAMealIsReadPutRightLoggedAndTakenBack() = journey { store, activity ->
        tap(hasText("Food") and isSelectable())
        tap("Settings")
        tap("Log with AI")
        await("OpenCode Go")
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText(AiProvider.CUSTOM.label))
        tap(AiProvider.CUSTOM.label)
        type("Address", fake.address)
        type("Key", key)
        await(hasText("Photos and words you log go to", substring = true))
        tap("Connect")
        await("Connected")
        assertTrue("a list of models costs nothing and no meal was sent", fake.meals.isEmpty())
        tap("Back"); tap("Back")

        say("2 rotis and dal")
        tap(hasText("Read this meal"))
        await(log)
        assertTrue("nothing is logged by being read", store.load().nutrition.entries.isEmpty())
        val names = MealKeepNames(context)
        val (roti, dal) = names.foods
        // What it was unsure of is open to a swap, and an amount is a touch away.
        reveal(row(dal)); compose.onNode(row(dal)).assertTextContains("Not sure")
        tap(row(dal))
        await(hasTestTag("Food amount"))
        tap("More")
        tap(hasText("Save", substring = true))
        compose.waitUntil(10_000) { !exists(hasTestTag("Food amount")) }
        reveal(row(dal)); compose.onNode(row(dal)).assertTextContains("1½ katori", substring = true)
        assertFalse(exists(hasText("Not sure")))
        // One touch too many is taken back.
        reveal(row(roti)); tap(row(roti))
        tap("Remove"); await("$roti removed")
        tap("Undo")
        reveal(row(roti))
        activity.recreate()
        await(log)
        tap(log)
        store.awaitFoods(2)
        val eaten = store.load().nutrition.entries
        assertEquals(listOf(2.0, 1.5), eaten.map { it.serving.count })
        assertEquals(LocalDate.now(), eaten[0].date)
        await(hasTestTag("Food day"))
        tap("Undo")
        store.awaitFoods(0)
        assertEquals("one meal, one request", 1, fake.meals.size)
        // The key is in none of the places anything else is written to, and so in no backup of them.
        context.dataDir.walkTopDown().filter { it.isFile && it.length() < 5_000_000 && "cache" !in it.path }.forEach { assertFalse(it.path, key in String(it.readBytes(), Charsets.ISO_8859_1)) }
        assertFalse(key in Runtime.getRuntime().exec(arrayOf("logcat", "-d", "-t", "5000")).inputStream.bufferedReader().use { it.readText() })
    }

    @Test fun withoutAKeyNothingIsSentAndSearchIsAsItWas() = journey { store, _ ->
        say("roti")
        tap(hasContentDescription("Log 1 roti", substring = true))
        store.awaitFoods(1)
        assertFalse(exists(hasText("Read this meal")))
        assertTrue(fake.asked.isEmpty())
    }

    @Test fun aRefusalKeepsTheWordsAndNeverStandsInTheWayOfSearch() {
        AiVault(context).save(mine, key)
        fake.answer = { FakeProvider.Reply(402) }
        journey { store, _ ->
            say("2 rotis and dal")
            tap(hasText("Read this meal"))
            await("Try again")
            assertEquals(1, fake.meals.size)
            compose.onNode(hasText("2 rotis and dal")).assertExists()
            fake.answer = { FakeProvider.Reply(401) }
            tap("Try again")
            await("Change the key")
            assertEquals(2, fake.meals.size)
            tap("Back")
            // The sentence is back in the field, to be read later or searched one food at a time.
            await(hasSetTextAction() and hasText("2 rotis and dal"))
            compose.onNode(hasSetTextAction()).performTextReplacement("roti")
            tap(hasContentDescription("Log 1 roti", substring = true))
            store.awaitFoods(1)
            assertEquals(2, fake.meals.size)
        }
    }

    @Test fun anEstimateSaysSoWhereverItIsShownAndAnUnknownFoodIsNotCounted() {
        AiVault(context).save(mine, key)
        fake.answer = { FakeProvider.chat(FakeProvider.food("Zorbian moon stew", 1.0, "bowl", 200, 310), FakeProvider.food("Glimmer paste", 1.0, "spoon", 15, null), FakeProvider.ROTI) }
        journey { store, _ ->
            say("moon stew, glimmer paste and 2 rotis")
            tap(hasText("Read this meal"))
            await(hasText("Log 2 of 3", substring = true))
            reveal(row("Glimmer paste")); compose.onNode(row("Glimmer paste")).assertTextContains("Choose the food")
            reveal(row("Zorbian moon stew")); compose.onNode(row("Zorbian moon stew")).assertTextContains("AI estimate", substring = true)
            tap(log)
            store.awaitFoods(2)
            val stew = store.load().nutrition.entries.first { it.serving.name == "Zorbian moon stew" }.serving
            assertEquals(FoodKind.AI, stew.kind)
            assertNull("what was not said is not zero", stew.nutrients[Nutrient.FIBRE])
            compose.onNodeWithTag("Food day").performScrollToNode(hasText("Zorbian moon stew"))
            compose.onNode(hasText("Zorbian moon stew") and hasText("AI estimate", substring = true)).assertExists()
        }
    }

    /** The answer gives the everyday roti at an everyday weight, as if the note had not been there. */
    @Test fun theKindAndTheWeightInANoteAreWhatIsLogged() {
        AiVault(context).save(mine, key)
        fake.answer = { FakeProvider.chat(FakeProvider.ROTI, FakeProvider.food("Chilla", 1.0, "piece", 90, 180, said = "zorbo chilla")) }
        journey { store, activity ->
            await(hasText("Food") and isSelectable())
            lateinit var meals: MealAssistant
            activity.onActivity { meals = ViewModelProvider(it)[WorkoutViewModel::class.java].meals }
            compose.waitUntil(10_000) { meals.state.value is AiState.On }
            val plate = Bitmap.createBitmap(300, 400, Bitmap.Config.ARGB_8888).let { pixels -> ByteArrayOutputStream().also { pixels.compress(Bitmap.CompressFormat.JPEG, 90, it) }.toByteArray() }
            activity.onActivity { meals.read(LocalDate.now().toEpochDay(), Meal.LUNCH, "not normal roti, milld atta wali roti, each about 20 g. And a zorbo chilla", mealPhoto(plate)) }
            tap(hasText("Food") and isSelectable())
            tap("Log ${Meal.at(LocalTime.now()).label.lowercase()}")
            tap("Not logged yet")
            await(hasText("Log 1 of 2", substring = true))
            val roti = row("Milld atta wali roti")
            reveal(roti); compose.onNode(roti).assertTextContains("2 rotis (20 g)", substring = true).assertTextContains("Not sure")
            assertFalse(exists(row("Roti / chapati, no ghee")))
            // Nobody here knows what "zorbo" is, so the app asks. Their own words can stay, as an estimate.
            val chilla = row("Zorbo chilla")
            reveal(chilla); compose.onNode(chilla).assertTextContains("Choose the food")
            tap(chilla)
            await("Closest to “Zorbo chilla”")
            val estimate = hasContentDescription("Use ", substring = true) and hasContentDescription("Zorbo chilla", substring = true)
            compose.waitUntil(20_000) { runCatching { compose.onNode(hasScrollToNodeAction()).performScrollToNode(estimate) }.isSuccess }
            tap(estimate)
            reveal(chilla); compose.onNode(chilla).assertTextContains("AI estimate", substring = true)
            tap(log)
            store.awaitFoods(2)
            val (first, second) = store.load().nutrition.entries.map { it.serving }
            assertEquals("Milld atta wali roti" to 40.0, first.name to first.grams)
            assertEquals("Zorbo chilla" to FoodKind.AI, second.name to second.kind)
        }
    }

    @Test fun aMealLeftUnfinishedWaitsInTheSearchAndIsNotSentAgain() {
        AiVault(context).save(mine, key)
        val keep = MealKeep(context)
        keep.save(MealDraft("m", LocalDate.now().toEpochDay(), Meal.LUNCH, "poha and chai", false, startedAt = System.currentTimeMillis()))
        journey { _, _ ->
            tap(hasText("Food") and isSelectable())
            tap("Log ${Meal.at(LocalTime.now()).label.lowercase()}")
            tap("Not logged yet")
            await("Try again")
            compose.onNode(hasText("poha and chai")).assertExists()
            assertTrue(fake.asked.isEmpty())
            tap("Try again")
            await(log)
            assertEquals(1, fake.meals.size)
        }
    }

    /** Test phones have no dependable camera, so the photo is handed over where the shutter hands it over. */
    @Test fun aPhotoOfThePlateIsReadAndThenDeleted() {
        AiVault(context).save(mine, key)
        val plate = Bitmap.createBitmap(300, 400, Bitmap.Config.ARGB_8888).let { pixels -> ByteArrayOutputStream().also { pixels.compress(Bitmap.CompressFormat.JPEG, 90, it) }.toByteArray() }
        val kept = File(context.noBackupFilesDir, "meal-draft")
        journey { store, activity ->
            await(hasText("Food") and isSelectable())
            // The shutter is offered only once the destination has loaded.
            lateinit var meals: MealAssistant
            activity.onActivity { meals = ViewModelProvider(it)[WorkoutViewModel::class.java].meals }
            compose.waitUntil(10_000) { meals.state.value is AiState.On }
            activity.onActivity { meals.read(LocalDate.now().toEpochDay(), Meal.DINNER, "", mealPhoto(plate)) }
            tap(hasText("Food") and isSelectable())
            tap("Log ${Meal.at(LocalTime.now()).label.lowercase()}")
            tap("Not logged yet")
            await(log)
            compose.onNode(hasContentDescription("Your photo")).assertExists()
            await(hasText("Amounts are estimated from your photo"))
            assertTrue("data:image/jpeg;base64," in fake.meals.single().body.replace("\\/", "/"))
            compose.waitUntil(5_000) { File(kept, "photo.jpg").exists() }
            // What the photo cannot show is said once, and remembered for the next meal.
            reveal(hasText("Add a note")); tap("Add a note")
            type("Note", "My rotis are millet")
            tap("Remember for every meal")
            tap("Read again")
            compose.waitUntil(10_000) { fake.meals.size == 2 && exists(log) }
            assertTrue("- My rotis are millet" in fake.meals.last().body)
            // The answer still says "Roti". What they wrote is what counts.
            reveal(row("Bajra roti")); compose.onNode(row("Bajra roti")).assertTextContains("Not sure")
            assertEquals(listOf("My rotis are millet"), store.load().preferences.foodNotes)
            await(hasText("“My rotis are millet”"))
            tap(log)
            store.awaitFoods(2)
            assertEquals(listOf(Meal.DINNER, Meal.DINNER), store.load().nutrition.entries.map { it.meal })
            assertTrue(store.load().nutrition.entries.any { it.serving.foodId == "of:bajra-roti" })
            compose.waitUntil(5_000) { !kept.exists() }
        }
    }

    /** The names the app gave to what was recognised, in order. */
    private class MealKeepNames(context: android.content.Context) {
        val foods = MealKeep(context).let { keep ->
            generateSequence { Thread.sleep(50); keep.load(System.currentTimeMillis())?.draft }.first { it.phase == MealPhase.DONE }.ready.map { it.name }
        }
    }
}
