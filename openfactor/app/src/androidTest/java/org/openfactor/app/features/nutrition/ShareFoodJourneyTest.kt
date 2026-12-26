package org.openfactor.app

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.core.content.IntentCompat
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.time.LocalDate
import java.util.concurrent.atomic.AtomicReference
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** From the Food tab to the actual file handed to Android. The monitor keeps it on this phone. */
@RunWith(AndroidJUnit4::class)
class ShareFoodJourneyTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private val context get() = instrumentation.targetContext
    private val day = LocalDate.now().minusDays(1)

    private fun diary(): NutritionLog {
        fun dish(name: String, calories: Double, protein: Double, carbs: Double, fat: Double, fibre: Double, ai: Boolean = false) =
            Food("private-$name", name, Nutrients.of(calories, protein, carbs, fat, fibre), kind = if (ai) FoodKind.AI else FoodKind.CUSTOM).serving()
        val meals = listOf(
            Meal.BREAKFAST to dish("Masala dosa", 328.0, 7.0, 48.0, 12.0, 3.0),
            Meal.BREAKFAST to dish("Coconut chutney", 92.0, 2.0, 3.0, 8.0, 2.0),
            Meal.LUNCH to dish("Rajma chawal", 590.0, 23.0, 95.0, 13.0, 10.0, ai = true),
            Meal.SNACKS to FoodServing.quick("Cutting chai", Nutrients(listOf(84.0) + List(9) { null })),
            Meal.DINNER to dish("Paneer bhurji", 424.0, 28.0, 11.0, 30.0, 3.0),
            Meal.DINNER to dish("Roti", 238.0, 8.0, 48.0, 2.0, 6.0),
        )
        return NutritionLog(meals.mapIndexed { i, (meal, serving) -> FoodEntry("private-id-$i", day, meal, serving, i + 1L) }, goals = NutritionGoals(kcal = 2432))
    }

    private fun await(matcher: SemanticsMatcher) = compose.waitUntil(20_000) {
        runCatching { compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }.getOrDefault(false)
    }

    @Test fun onlyALoggedDayCanBeSharedAndBackLeavesItOpen() {
        val store = WorkoutStore(context)
        val before = store.load()
        val log = diary()
        try {
            store.save(AppData(preferences = Preferences(foodTracking = true), onboarding = OnboardingState(completed = true), nutrition = log))
            ActivityScenario.launch(MainActivity::class.java).use {
                val food = hasText("Food") and isSelectable()
                await(food)
                compose.onNode(food).performClick()
                await(hasTestTag("Food day"))
                val list = compose.onNodeWithTag("Food day")
                list.performScrollToNode(hasTestTag("Meal Dinner"))
                list.performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, 2000f) }
                compose.onNodeWithText("Share day").assertDoesNotExist()
                list.performScrollToIndex(0)
                compose.onNodeWithContentDescription("Previous day").performClick()
                await(hasText("Yesterday"))
                list.performScrollToNode(hasText("Share day"))
                list.performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, 2000f) }
                compose.onNodeWithText("Share day").performClick()
                val posted = log.day(day).posted()!!
                await(hasTestTag("share-picture"))
                fun check(style: FoodStyle, height: Int) {
                    val description = "${style.label} picture: ${posted.spoken(style)}"
                    val preview = hasTestTag("share-picture") and hasContentDescription(description)
                    compose.onNode(preview).assertIsDisplayed()
                    // A crowded slip once cut through the last line even though the full words were still spoken.
                    val layouts = mutableListOf<TextLayoutResult>()
                    compose.onNode(hasText(posted.estimate!!) and hasAnyAncestor(preview), useUnmergedTree = true)
                        .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
                    val layout = layouts.single()
                    picture(style, height)
                    val details = "$style disclosure ${layout.size} in ${layout.layoutInput.constraints}, " +
                        "line ${layout.getLineRight(0)} × ${layout.getLineBottom(0)}"
                    assertEquals(details, 1, layout.lineCount)
                    assertFalse(details, layout.isLineEllipsized(0))
                    // The text bounds are fractional pixels. The measured box is whole pixels.
                    assertTrue(details, layout.getLineBottom(0) <= layout.size.height + 1 && layout.getLineRight(0) <= layout.size.width + 1)
                    assertFalse("2,432" in description)
                    assertEquals(style == FoodStyle.RECEIPT, "Rajma chawal" in description)
                }
                check(FoodStyle.CITRUS, 1920)
                compose.onNodeWithText("Post").performClick()
                for (style in posted.styles) {
                    val tab = compose.onNode(hasContentDescription(style.label) and hasAnyAncestor(hasTestTag("share-styles")))
                    tab.performClick()
                    tab.assertIsSelected()
                    check(style, 1350)
                }
                compose.onNodeWithContentDescription("Back").performClick()
                compose.waitUntil(5_000) { compose.onAllNodesWithTag("share-picture").fetchSemanticsNodes().isEmpty() }
                compose.onNodeWithText("Share day").assertIsDisplayed()
                assertEquals(log, store.load().nutrition)
            }
        } finally {
            store.save(before)
        }
    }

    private fun picture(style: FoodStyle, height: Int) {
        val caught = AtomicReference<Intent>()
        val monitor = object : Instrumentation.ActivityMonitor() {
            override fun onStartActivity(intent: Intent): Instrumentation.ActivityResult? {
                if (intent.action != Intent.ACTION_CHOOSER) return null
                caught.set(intent)
                return Instrumentation.ActivityResult(Activity.RESULT_CANCELED, null)
            }
        }
        instrumentation.addMonitor(monitor)
        try {
            compose.onNodeWithText("Share").performClick()
            compose.waitUntil(15_000) { caught.get() != null }
        } finally {
            instrumentation.removeMonitor(monitor)
        }
        val send = IntentCompat.getParcelableExtra(caught.get(), Intent.EXTRA_INTENT, Intent::class.java)!!
        assertEquals(Intent.ACTION_SEND, send.action)
        assertEquals("image/png", send.type)
        assertTrue(send.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
        assertFalse(send.hasExtra(Intent.EXTRA_TEXT))
        val uri = IntentCompat.getParcelableExtra(send, Intent.EXTRA_STREAM, Uri::class.java)!!
        assertEquals("content", uri.scheme)
        assertFalse("private" in uri.toString())
        val bytes = context.contentResolver.openInputStream(uri)!!.use { it.readBytes() }
        val picture = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        assertEquals(1080 to height, picture.width to picture.height)
        val corner = picture.getPixel(0, 0)
        assertTrue((0 until height step 13).any { y -> (0 until 1080 step 11).any { x -> picture.getPixel(x, y) != corner } })
        picture.recycle()
        if (InstrumentationRegistry.getArguments().getString("gallery") == "true") {
            val folder = File(context.getExternalFilesDir(null), "food-share").apply { mkdirs() }
            File(folder, "${style.label}-$height.png").writeBytes(bytes)
        }
    }
}
