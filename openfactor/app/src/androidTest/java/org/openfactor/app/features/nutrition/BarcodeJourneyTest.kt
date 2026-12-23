package org.openfactor.app

import android.graphics.Bitmap
import androidx.lifecycle.ViewModelProvider
import java.io.ByteArrayOutputStream
import android.Manifest
import android.os.ParcelFileDescriptor
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Barcodes in the shipped activity. The number is typed on the scanner's own page, which is the way in for anyone
 * whose camera is missing or not allowed; reading pictures is covered by BarcodeDecoderTest.
 */
@RunWith(AndroidJUnit4::class)
class BarcodeJourneyTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val unknown = "8907003120464"

    // The shell command works on every Android the app supports; UiAutomation can only grant from Android 9. Reading to the end waits for it.
    @Before fun allowTheCamera() {
        InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand("pm grant ${context.packageName} ${Manifest.permission.CAMERA}")
            .let { ParcelFileDescriptor.AutoCloseInputStream(it) }.use { it.readBytes() }
    }

    private fun exists(matcher: SemanticsMatcher) = runCatching { compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }.getOrDefault(false)
    private fun await(matcher: SemanticsMatcher) = compose.waitUntil(20_000) { exists(matcher) }
    private fun tap(matcher: SemanticsMatcher) {
        await(matcher and hasClickAction())
        val node = compose.onAllNodes(matcher and hasClickAction()).onFirst()
        runCatching { node.performScrollTo() } // The keyboard may cover it; what is on no list is already in view.
        node.performClick()
    }
    private fun field(label: String, value: String) = compose.onNode(hasSetTextAction() and (hasText(label) or hasContentDescription("$label, ", substring = true)))
        .performScrollTo().performTextReplacement(value)

    private var screen: ActivityScenario<MainActivity>? = null

    private fun journey(test: (WorkoutStore) -> Unit) {
        val store = WorkoutStore(context)
        val before = store.load()
        try {
            store.save(AppData(preferences = Preferences(foodTracking = true), onboarding = OnboardingState(completed = true)))
            ActivityScenario.launch(MainActivity::class.java).use { screen = it; test(store) }
        } finally { store.save(before) }
    }

    /** From the food day: the scanner opens at once, and takes a number by hand. */
    private fun scan(number: String) {
        tap(hasContentDescription("Scan a barcode"))
        tap(hasText("Type the number"))
        await(hasSetTextAction() and hasText("Barcode"))
        compose.onNode(hasSetTextAction() and hasText("Barcode")).performTextReplacement(number)
        tap(hasText("Find food"))
    }

    @Test fun aPackInTheAppOpensItsAmount() = journey { store ->
        tap(hasText("Food"))
        val pack = FoodCatalog.parseProducts(context.assets.open("foods/products.tsv").bufferedReader().use { it.readText() }).first { it.barcode.length == 13 }
        scan(pack.barcode)
        await(hasTestTag("Food amount"))
        await(hasText(pack.name))
        tap(hasText("Log · ", substring = true))
        compose.waitUntil(10_000) { store.load().nutrition.entries.singleOrNull()?.serving?.name == pack.name }
    }

    @Test fun anUnknownPackIsAddedOnceAndFoundByItsBarcodeAfterwards() = journey { store ->
        tap(hasText("Food"))
        scan(unknown)
        await(hasText("Not in the app yet"))
        tap(hasText("Type it in"))
        await(hasText("Save food"))
        compose.onNode(hasSetTextAction() and hasText(unknown)).assertExists("the scanned number is already filled in")
        field("Name", "Roasted makhana")
        field("Calories", "412"); field("Protein", "9.8"); field("Carbs", "70.2"); field("Fat", "10.1")
        field("Called", "bowl"); field("Weighs", "30")
        tap(hasText("Save food"))
        await(hasText("Log · 124 kcal"))
        val saved = store.load().nutrition.foods.single()
        assertEquals(unknown, saved.barcode)
        tap(hasText("Log · 124 kcal"))
        tap(hasText("Done"))
        scan(unknown)
        await(hasText("Log · 124 kcal"))
        // The number survives the phone, not only the visit.
        assertEquals(unknown, DataCodec.decode(DataCodec.encode(store.load())).nutrition.foods.single().barcode)
    }

    /** Test phones have no dependable camera, so the photos are handed over where the shutter hands them over. */
    @Test fun aPhotographedPackFillsTheFormAndIsCheckedBeforeItIsSaved() {
        AiVault(context).clear()
        val fake = FakeProvider()
        AiVault(context).save(AiConnection(AiProvider.CUSTOM, AiModel("plate-1"), fake.address), "sk-journey-0123456789")
        fun row(name: String, amount: Double, unit: String) = """{"nutrient":"$name","amount":$amount,"unit":"$unit"}"""
        fake.answer = { FakeProvider.answer(AiFormat.CHAT, """{"name":"Masala oats","brand":"Morning Bowl","per":"100g","serving_name":"sachet","serving_grams":38,"rows":[""" +
            listOf(row("energy", 389.0, "kcal"), row("protein", 10.5, "g"), row("carbohydrate", 66.0, "g"), row("fibre", 8.1, "g")).joinToString(",") + "]}") }
        val page = Bitmap.createBitmap(300, 400, Bitmap.Config.ARGB_8888).let { pixels -> ByteArrayOutputStream().also { pixels.compress(Bitmap.CompressFormat.JPEG, 90, it) }.toByteArray() }
        try {
            journey { store ->
                tap(hasText("Food"))
                tap(hasContentDescription("Photograph a meal or scan a barcode"))
                tap(hasContentDescription("Type a barcode"))
                await(hasSetTextAction() and hasText("Barcode"))
                compose.onNode(hasSetTextAction() and hasText("Barcode")).performTextReplacement(unknown)
                tap(hasText("Find food"))
                await(hasText("Photograph the pack"))
                tap(hasText("Type it in"))
                await(hasText("Save food"))
                screen!!.onActivity { ViewModelProvider(it)[WorkoutViewModel::class.java].labels.read(page, page) }
                await(hasText("Check the numbers"))
                compose.onNode(hasSetTextAction() and hasText("Morning Bowl")).assertExists()
                assertTrue("reading is not saving", store.load().nutrition.foods.isEmpty())
                // A second table corrects the scan, not a hand-entered value. Missing lines stay blank.
                field("Protein", "11")
                fake.answer = { FakeProvider.answer(AiFormat.CHAT, """{"rows":[${row("energy", 120.0, "kcal")},${row("protein", 5.0, "g")}],"per":"100g","name":"Rolled oats","brand":"Morning Bowl"}""") }
                screen!!.onActivity { ViewModelProvider(it)[WorkoutViewModel::class.java].labels.read(page, page) }
                await(hasSetTextAction() and hasText("Rolled oats"))
                await(hasText("Save food"))
                tap(hasText("Save food"))
                await(hasTestTag("Food amount"))
                val saved = store.load().nutrition.foods.single()
                assertEquals(listOf("Rolled oats", "Morning Bowl", unknown), listOf(saved.name, saved.brand, saved.barcode))
                assertEquals(listOf(120.0, 11.0, null, null, null, null), saved.per100g.values.take(6))
                assertTrue("photo of the pack" in saved.source)
                assertEquals(2, fake.meals.size)
            }
        } finally { fake.close(); AiVault(context).clear() }
    }

    @Test fun closingTheScannerGoesBackToWhereItWasOpened() = journey {
        tap(hasText("Food"))
        tap(hasContentDescription("Scan a barcode"))
        tap(hasContentDescription("Close scanner"))
        await(hasText("Log ", substring = true) and hasClickAction())
        compose.onNode(hasContentDescription("Search foods")).assertDoesNotExist()
        tap(hasText("Log ", substring = true))
        await(hasContentDescription("Search foods"))
        tap(hasContentDescription("Scan a barcode"))
        tap(hasContentDescription("Close scanner"))
        await(hasContentDescription("Search foods"))
    }

    @Test fun aSlipOfTheFingerIsCaughtBeforeItIsLookedUp() = journey {
        tap(hasText("Food"))
        scan("8907003120465")
        await(hasText("One digit looks wrong", substring = true))
        compose.onNode(hasSetTextAction() and hasText("Barcode")).performTextReplacement("2000000000404")
        tap(hasText("Find food"))
        await(hasText("This is the shop’s own label"))
        assertTrue(exists(hasText("Search by name")))
    }

    @Test fun aNumberTypedIntoSearchLeadsToTheSamePlace() = journey { store ->
        tap(hasText("Food")); tap(hasText("Log ", substring = true))
        await(hasContentDescription("Search foods"))
        compose.onNode(hasSetTextAction()).performTextReplacement("2000000000404")
        await(hasText("This is the shop’s own label"))
        compose.onNode(hasSetTextAction()).performTextReplacement(unknown)
        await(hasText("This barcode isn’t in the app yet"))
        tap(hasText("New food with this barcode"))
        await(hasText("Save food"))
        compose.onNode(hasSetTextAction() and hasText(unknown)).assertExists()
        assertNotNull(store.load())
    }
}
