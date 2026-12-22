package org.openfactor.app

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

    private fun journey(test: (WorkoutStore) -> Unit) {
        val store = WorkoutStore(context)
        val before = store.load()
        try {
            store.save(AppData(preferences = Preferences(foodTracking = true), onboarding = OnboardingState(completed = true)))
            ActivityScenario.launch(MainActivity::class.java).use { test(store) }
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
        tap(hasText("Add from the label"))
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
        compose.onNode(hasSetTextAction() and hasText("Barcode")).performTextReplacement("2100001005009")
        tap(hasText("Find food"))
        await(hasText("This is the shop’s own label"))
        assertTrue(exists(hasText("Search by name")))
    }

    @Test fun aNumberTypedIntoSearchLeadsToTheSamePlace() = journey { store ->
        tap(hasText("Food")); tap(hasText("Log ", substring = true))
        await(hasContentDescription("Search foods"))
        compose.onNode(hasSetTextAction()).performTextReplacement(unknown)
        await(hasText("This barcode isn’t in the app yet"))
        tap(hasText("New food with this barcode"))
        await(hasText("Save food"))
        compose.onNode(hasSetTextAction() and hasText(unknown)).assertExists()
        assertNotNull(store.load())
    }
}
