package org.openfactor.app

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.time.LocalDate
import java.time.LocalTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** A day of Indian food in the shipped activity: found by any name, logged in a tap or two, always reversible. */
@RunWith(AndroidJUnit4::class)
class FoodJourneyTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val today = LocalDate.now()
    private val meal = Meal.at(LocalTime.now())
    private val catalog by lazy { FoodCatalog.parse(context.assets.open("foods/catalog.tsv").bufferedReader().use { it.readText() }).associateBy { it.id } }
    private fun food(key: String) = catalog.getValue("of:$key")

    private fun exists(matcher: SemanticsMatcher) =
        runCatching { compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }.getOrDefault(false)
    private fun await(matcher: SemanticsMatcher) = compose.waitUntil(20_000) { exists(matcher) }
    /** An offer such as Undo leaves after some seconds, which the test clock can pass at once. One that stays for half a minute fails. */
    private fun awaitGone(matcher: SemanticsMatcher) {
        val until = compose.mainClock.currentTime + 30_000
        compose.waitUntil(20_000) { !exists(matcher) || false.also { if (compose.mainClock.currentTime < until) compose.mainClock.advanceTimeBy(500) } }
    }
    private fun tap(description: String) { await(hasContentDescription(description)); compose.onAllNodesWithContentDescription(description).onFirst().performClick() }
    private fun tapText(text: String) { await(hasText(text) and hasClickAction()); compose.onNode(hasText(text) and hasClickAction()).performClick() }
    private fun search(text: String) { await(hasContentDescription("Search foods")); compose.onNode(hasSetTextAction()).performTextReplacement(text) }
    private fun reveal(list: String, matcher: SemanticsMatcher) {
        // A row that a change has just added is composed a moment after the change is saved.
        compose.waitUntil(20_000) { runCatching { compose.onNodeWithTag(list).performScrollToNode(matcher) }.isSuccess }
        // That stops as soon as the row is on the page, which can be behind the floating bar. A person scrolls on until it is clear.
        val bar = compose.onAllNodesWithContentDescription("Quick actions").fetchSemanticsNodes().firstOrNull()?.boundsInRoot ?: return
        val covered = compose.onAllNodes(matcher).onFirst().fetchSemanticsNode().boundsInRoot.bottom - bar.top
        if (covered > -24f) compose.onNodeWithTag(list).performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, covered + 48f) }
    }
    /** Buttons whose name follows the amount: "Log · 125 kcal". */
    private fun primary(start: String) = hasText("$start · ", substring = true) and hasClickAction()

    private fun journey(data: AppData, test: (WorkoutStore) -> Unit) {
        val store = WorkoutStore(context)
        val before = store.load()
        try {
            store.save(data.copy(onboarding = OnboardingState(completed = true)))
            ActivityScenario.launch(MainActivity::class.java).use { test(store) }
        } finally { store.save(before) }
    }

    private fun entry(key: String, date: LocalDate, at: Meal, count: Double = 1.0, id: String = "$key-$date") =
        FoodEntry(id, date, at, food(key).serving(count = count), (date.toEpochDay() - 1) * 86_400_000)
    private fun tracking(vararg entries: FoodEntry, change: (NutritionLog) -> NutritionLog = { it }) =
        AppData(preferences = Preferences(foodTracking = true), nutrition = change(NutritionLog(entries.sortedBy { it.date })))
    private fun WorkoutStore.food() = load().nutrition
    private fun awaitSaved(store: WorkoutStore, what: (NutritionLog) -> Boolean) = compose.waitUntil(10_000) { what(store.food()) }

    @Test fun aFirstMealGoesFromThePlusToTheFoodDay() = journey(AppData()) { store ->
        await(hasText("Settings"))
        assertFalse("Nobody is asked to log food", exists(hasText("Food") and hasClickAction()))
        tap("Quick actions")
        await(hasText("Log food"))
        // The sheet opens half way on a small phone; its own scrolling brings the row into view.
        compose.onNodeWithText("Log food").performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
        // Something to tap before typing a letter.
        await(hasText("Common for ${meal.label.lowercase()}"))
        search("chapatti")
        tap("Log 1 roti Roti / chapati, no ghee")
        await(hasText("Added Roti / chapati, no ghee"))
        awaitSaved(store) { it.entries.size == 1 }
        assertTrue("Logging is the opt-in", store.load().preferences.foodTracking)

        // The field is ready for the next dish. This one is not quite as usual: two katori, less ghee.
        search("tadka dal")
        await(hasText("Dal tadka (toor)"))
        compose.onNodeWithText("Dal tadka (toor)").performClick()
        await(primary("Log"))
        tap("More"); tap("More"); tap("Less ghee")
        compose.onNodeWithText("½ tsp less than the recipe").assertExists()
        compose.onNode(primary("Log")).performClick()
        awaitSaved(store) { it.entries.size == 2 }
        val dal = store.food().entries.last().serving
        assertEquals(300.0, dal.grams, 1e-9)
        assertEquals(food("dal-tadka").per100g.kcal * 3 - 2.25 * CookingFat.GHEE.kcal, dal.nutrients.kcal, .01)
        assertEquals("the source travels with the entry", food("dal-tadka").cite, dal.cite)

        // Undo takes back exactly the last tap.
        search("banana"); tap("Log 1 medium Banana")
        awaitSaved(store) { it.entries.size == 3 }
        tapText("Undo")
        awaitSaved(store) { it.entries.size == 2 }
        tapText("Done")

        await(hasTestTag("Food day"))
        reveal("Food day", hasText("Dal tadka (toor)"))
        compose.onNodeWithText("2 katori, ½ tsp less ghee").assertExists()
        compose.onNode(hasText("Food") and isSelectable()).assertIsSelected()
        // Settings gave its place in the bar to Food and moved to the heading, with a way back.
        compose.onNodeWithTag("Food day").performScrollToIndex(0)
        tap("Settings")
        await(hasText("Food log"))
        tap("Back")
        await(hasTestTag("Food day"))
    }

    @Test fun theDayShowsOnlyWhatWasEatenAndSearchKeepsWhatWasRecent() = journey(tracking(
        entry("poha", today.minusDays(1), meal), entry("chai", today.minusDays(1), meal, 2.0),
        entry("chai", today.minusDays(2), meal, 2.0), entry("roti", today.minusDays(2), Meal.entries.first { it != meal }),
    )) { store ->
        val chai = food("chai")
        tapText("Food")
        await(hasText("Log ${meal.label.lowercase()}"))
        // Nothing on the page is a guess about what someone is going to eat.
        assertFalse(exists(hasText("Usual", substring = true)))
        assertFalse(exists(hasText(chai.name)))
        assertFalse(exists(hasContentDescription("Log the same as yesterday")))

        tapText("Log ${meal.label.lowercase()}")
        await(hasText("Recent"))
        reveal("Food results", hasContentDescription("Log ${chai.serving(count = 2.0).amountLabel()} ${chai.name}"))
        tap("Log ${chai.serving(count = 2.0).amountLabel()} ${chai.name}")
        awaitSaved(store) { log -> log.entries.count { it.date == today } == 1 }
        assertEquals(chai.serving(count = 2.0), store.food().entries.last().serving)
        assertEquals(meal, store.food().entries.last().meal)
        await(hasText("Undo"))
        compose.onNodeWithText("Undo").performClick()
        awaitSaved(store) { log -> log.entries.none { it.date == today } }
        assertEquals("yesterday is untouched", 2, store.food().entries.count { it.date == today.minusDays(1) })
    }

    @Test fun anEntryCanBeCorrectedRemovedAndBroughtBack() = journey(tracking(entry("roti", today, meal))) { store ->
        tapText("Food")
        reveal("Food day", hasText("1 roti"))
        compose.onNodeWithText("1 roti").performClick()
        await(primary("Save"))
        // Typed on the app's own keys, no keyboard: 3 rotis.
        compose.onNodeWithContentDescription("Amount: 1 roti. Tap to type", substring = true).performClick()
        await(hasTestTag("Amount keypad"))
        compose.onNode(hasContentDescription("3") and hasClickAction()).performScrollTo().performClick()
        compose.onNode(primary("Save")).performClick()
        awaitSaved(store) { it.entries.single().serving.count == 3.0 }
        await(hasText("3 rotis"))
        // On a small phone the message about the change lies over the row for its few seconds.
        compose.onNodeWithText("3 rotis").performSemanticsAction(SemanticsActions.OnClick)
        tap("Remove")
        awaitSaved(store) { it.entries.isEmpty() }
        await(hasText("Undo"))
        compose.onNodeWithText("Undo").performClick()
        awaitSaved(store) { it.entries.singleOrNull()?.serving?.count == 3.0 }
    }

    @Test fun foundInHindiByBarcodeAndByBrand() = journey(tracking()) { _ ->
        tapText("Food"); tapText("Log ${meal.label.lowercase()}")
        search("राजमा")
        await(hasText("Rajma masala"))
        val packed = FoodCatalog.parsePackaged(context.assets.open("foods/packaged.tsv").bufferedReader().use { it.readText() })
        val pack = packed.first { it.name == "Bourbon" && it.brand == "Britannia" }
        search(pack.cite)
        await(hasText("Bourbon"))
        search("britannia bourbon")
        // The barcode's answer stays until this one is ready.
        reveal("Food results", hasText("New food “britannia bourbon”"))
        reveal("Food results", hasText("Bourbon"))
        compose.onAllNodesWithText("Bourbon").onFirst().performClick()
        tap("About this food")
        await(hasText("Typed from the pack by Open Food Facts volunteers", substring = true))
        search("zzqx")
        await(hasText("Nothing called “zzqx”"))
    }

    @Test fun aNewSearchStartsAtItsBestMatch() = journey(tracking()) { _ ->
        tapText("Food"); tapText("Log ${meal.label.lowercase()}")
        search("rajma chawal")
        await(hasText("Rajma chawal"))
        // It is second now. Holding on to it would leave the better answer above the top of the list.
        search("rajma")
        await(hasText("Rajma, boiled"))
        compose.onNodeWithText("Rajma masala").assertIsDisplayed()
    }

    @Test fun myOwnVersionKeepsTheDishAndChangesTheGhee() = journey(tracking()) { store ->
        tapText("Food"); tapText("Log ${meal.label.lowercase()}")
        search("dal tadka")
        await(hasText("Dal tadka (toor)"))
        compose.onNodeWithText("Dal tadka (toor)").performClick()
        tap("About this food")
        await(hasText("Make my own version"))
        compose.onNodeWithText("The typical recipe").assertExists()
        compose.onNodeWithText("Make my own version").performScrollTo().performClick()
        await(hasText("My version"))
        compose.onNode(hasSetTextAction() and hasText("Name")).performTextReplacement("Mum's dal")
        compose.onNodeWithContentDescription("Remove Ghee").performScrollTo().performClick()
        compose.onNodeWithText("Save recipe").performClick()
        // Straight on to how much of it was eaten.
        await(primary("Log"))
        compose.onNode(primary("Log")).performClick()
        awaitSaved(store) { it.entries.size == 1 }
        val log = store.food()
        assertEquals("Mum's dal", log.foods.single().name)
        assertEquals(FoodKind.MY_RECIPE, log.entries.single().serving.kind)
        assertTrue("without ghee there is less fat", log.foods.single().per100g.fat < 1)
        assertEquals("katori", log.entries.single().serving.measure?.label)
        search("mum")
        await(hasText("Your foods"))
    }

    @Test fun editingAFoodFromTheDayChangesTheDay() {
        val paneer = Food("mine", "Paneer thali", Nutrients.of(100.0, 6.0, 12.0, 3.0), listOf(FoodMeasure("1 tray", 300.0)))
        fun eaten(id: String, date: LocalDate) = FoodEntry(id, date, meal, paneer.serving(), date.toEpochDay() * 86_400_000)
        journey(tracking(eaten("before", today.minusDays(1)), eaten("now", today)) { it.copy(foods = listOf(paneer)) }) { store ->
            tapText("Food")
            // One tray is one tray, however it was typed on the pack page.
            reveal("Food day", hasText("1 tray"))
            fun edit() {
                compose.onNodeWithText("1 tray").performClick()
                tap("About this food")
                compose.onNodeWithText("Edit").performScrollTo().performClick()
                await(hasText("Edit food"))
            }
            fun field(label: String, value: String) = compose.onNode(hasSetTextAction() and (hasText(label) or hasContentDescription("$label, ", substring = true))).performScrollTo().performTextReplacement(value)
            edit()
            field("Calories", "150"); field("Weighs", "200")
            compose.onNodeWithText("Save food").performClick()
            await(hasTestTag("Food day"))
            awaitSaved(store) { log -> log.entries.last().serving.nutrients.kcal == 300.0 }
            assertEquals("yesterday is what was eaten yesterday", 300.0, store.food().entries.first().serving.grams, 0.0)
            assertEquals(200.0, store.food().entries.last().serving.grams, 0.0)
            // The same entry opens on what it is now, not on what the page remembered.
            reveal("Food day", hasText("1 tray"))
            // The Undo bar can lie over the row, so the row itself is pressed.
            compose.onNode(hasText("1 tray") and hasClickAction()).performSemanticsAction(SemanticsActions.OnClick)
            await(hasText("Save · 300 kcal"))
            compose.onNodeWithText("tray · 200 g").assertExists()
            tap("About this food")
            compose.onNodeWithText("Edit").performScrollTo().performClick()
            await(hasText("Edit food"))
            field("Name", "Paneer lunch")
            compose.onNodeWithText("Save food").performClick()
            await(hasText("Paneer lunch changed"))
            compose.onNodeWithText("Undo").performClick()
            awaitSaved(store) { log -> log.foods.single().name == "Paneer thali" && log.entries.all { it.serving.name == "Paneer thali" } }
        }
    }

    @Test fun aFoodCorrectedFromSearchCanBeUndoneRightThere() {
        val paneer = Food("mine", "Paneer thali", Nutrients.of(100.0, 6.0, 12.0, 3.0), listOf(FoodMeasure("tray", 300.0)))
        journey(tracking { it.copy(foods = listOf(paneer)) }) { store ->
            tapText("Food"); tapText("Log ${meal.label.lowercase()}")
            search("paneer thali")
            await(hasText("Paneer thali") and hasClickAction())
            compose.onNode(hasText("Paneer thali") and hasClickAction()).performSemanticsAction(SemanticsActions.OnClick)
            tap("About this food")
            compose.onNodeWithText("Edit").performScrollTo().performClick()
            await(hasText("Edit food"))
            compose.onNode(hasSetTextAction() and hasText("Name")).performScrollTo().performTextReplacement("Paneer lunch")
            compose.onNodeWithText("Save food").performClick()
            await(hasText("Paneer lunch changed"))
            assertFalse("nothing lies over Undo", exists(primary("Log")))
            compose.onNodeWithText("Undo").performClick()
            awaitSaved(store) { it.foods.single().name == "Paneer thali" }
        }
    }

    @Test fun aLabelIsCheckedAndABlankStaysUnknown() = journey(tracking()) { store ->
        tapText("Food"); tapText("Log ${meal.label.lowercase()}")
        search("zzqx bar")
        await(hasText("New food “zzqx bar”"))
        compose.onNodeWithText("New food “zzqx bar”").performScrollTo().performClick()
        await(hasText("Save food"))
        fun field(label: String, value: String) = compose.onNode(hasSetTextAction() and (hasText(label) or hasContentDescription("$label, ", substring = true))).performScrollTo().performTextReplacement(value)
        compose.onNode(hasText("Serving") and hasClickAction()).performScrollTo().performClick()
        field("Weighs", "40"); field("Calories", "180"); field("Protein", "60"); field("Carbs", "20"); field("Fat", "7")
        compose.onNodeWithText("Save food").performClick()
        await(hasText("Protein, carbs and fat come to more than the food weighs", substring = true))
        assertTrue(store.food().foods.isEmpty())
        field("Protein", "6")
        compose.onNodeWithText("Save food").performClick()
        await(primary("Log"))
        val food = store.food().foods.single()
        assertEquals(450.0, food.per100g.kcal, 1e-9)
        assertNull("blank is not zero", food.per100g[Nutrient.FIBRE])
        compose.onNodeWithText("Log · 180 kcal").assertIsDisplayed()
    }

    @Test fun goalsAreOptionalAndNeverAggressive() = journey(tracking(entry("roti", today, meal, 2.0))) { store ->
        tapText("Food")
        // Low on a small phone, where the floating navigation would take a tap at its centre.
        reveal("Food day", hasText("Set a goal"))
        compose.onNodeWithText("Set a goal").performSemanticsAction(SemanticsActions.OnClick)
        // Someone with a number of their own is one touch from typing it.
        tapText("Type my own")
        await(hasText("Save goals"))
        fun kcal(value: String) = compose.onNodeWithContentDescription("Calories a day (kcal)").performTextReplacement(value)
        kcal("800")
        compose.onNodeWithText("Save goals").performScrollTo().performClick()
        await(SemanticsMatcher("points to a doctor") { node -> node.config.getOrElseNullable(SemanticsProperties.Error) { null }?.contains("doctor or dietitian") == true })
        assertNull(store.food().goals.kcal)
        kcal("2000")
        compose.onNodeWithText("Save goals").performScrollTo().performClick()
        awaitSaved(store) { it.goals == NutritionGoals(2000, null) }
        val left = 2000 - Math.round(food("roti").serving(count = 2.0).nutrients.kcal)
        await(SemanticsMatcher("speaks the goal") { node -> node.config.getOrElseNullable(SemanticsProperties.ContentDescription) { null }?.any { it.endsWith("goal 2000") } == true })
        assertTrue(left > 0)
    }

    @Test fun turningFoodOffHidesItAndKeepsTheLog() = journey(tracking(entry("roti", today, meal))) { store ->
        tapText("Food"); tap("Settings")
        await(hasText("Food log"))
        compose.onNodeWithText("Food log").performScrollTo().performClick()
        await(hasText("Show Food"))
        compose.onNodeWithText("Show Food").performClick()
        compose.waitUntil(10_000) { !store.load().preferences.foodTracking }
        tap("Back")
        // The bar has Settings again and the person is still on it.
        await(hasText("Settings") and isSelectable())
        compose.onNode(hasText("Settings") and isSelectable()).assertIsSelected()
        assertFalse(exists(hasText("Food") and isSelectable()))
        assertEquals(1, store.food().entries.size)
        tap("Quick actions")
        await(hasText("Log food"))
        assertFalse(exists(hasText("kcal", substring = true)))
    }

    @Test fun theInvitationIsAskedOnce() = journey(AppData()) { store ->
        await(hasText("Dashboard") and isSelectable())
        compose.onNode(hasText("Dashboard") and isSelectable()).performClick()
        val list = hasScrollToNodeAction()
        await(list)
        compose.onNode(list).performScrollToNode(hasText("Not now"))
        compose.onNodeWithText("Not now").performClick()
        compose.waitUntil(10_000) { "food" in store.load().preferences.dismissedTutorials }
        awaitGone(hasText("Log food too"))
        assertFalse(store.load().preferences.foodTracking)
    }

    @Test fun aChangedLabelIsPreviewedBeforeLoggingASavedMeal() {
        val old = Food("mine", "Bar", Nutrients.of(100.0, 2.0, 10.0, 4.0))
        val current = old.copy(per100g = Nutrients.of(200.0, 4.0, 20.0, 8.0))
        val saved = SavedMeal("saved", "Afternoon bar", listOf(old.serving()), 1L)
        journey(tracking { it.copy(foods = listOf(current), meals = listOf(saved)) }) { store ->
            tapText("Food")
            tapText("Log ${meal.label.lowercase()}")
            reveal("Food results", hasText(saved.name))
            compose.onNodeWithText(saved.name).performClick()
            tapText("Log 1 food · 200 kcal")
            awaitSaved(store) { it.entries.size == 1 }
            assertEquals(200.0, store.food().entries.single().serving.nutrients.kcal, 0.0)
        }
    }

    @Test fun quickAddSavesWhatIsKnownAndASavedMealReturnsWhole() = journey(tracking(entry("roti", today, meal, 2.0), entry("dahi", today, meal))) { store ->
        tapText("Food")
        reveal("Food day", hasContentDescription("${meal.label} options"))
        tap("${meal.label} options"); tapText("Save as a meal")
        await(hasText("Save as a meal") and hasNoClickAction())
        compose.onNodeWithText("Save").performClick()
        awaitSaved(store) { it.meals.size == 1 && it.meals.single().items.size == 2 }
        awaitGone(hasText("Undo")) // The offer sits over the end of the list for a while.
        compose.onNodeWithTag("Food day").performScrollToNode(hasText("Log ${meal.label.lowercase()}"))
        tapText("Log ${meal.label.lowercase()}")
        reveal("Food results", hasText("Quick add"))
        compose.onNodeWithText("Quick add").performClick()
        await(hasContentDescription("Calories (kcal)"))
        compose.onNodeWithContentDescription("Calories (kcal)").performTextReplacement("350")
        compose.onNodeWithText("Log").performClick()
        awaitSaved(store) { it.entries.size == 3 }
        val quick = store.food().entries.last().serving
        assertEquals(350.0, quick.nutrients.kcal, 0.0)
        assertNull("protein was not typed, so it is unknown", quick.nutrients[Nutrient.PROTEIN])
        val name = store.food().meals.single().name
        reveal("Food results", hasContentDescription("Log $name"))
        tap("Log $name")
        awaitSaved(store) { it.entries.size == 5 }
    }
}
