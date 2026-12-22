package org.openfactor.app

import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.records.MealType
import androidx.health.connect.client.records.NutritionRecord
import androidx.health.connect.client.records.metadata.DataOrigin
import androidx.health.connect.client.request.AggregateRequest
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Opt-in proof against Android's own Health Connect, never a fake. Grant only the write permission first:
 * `adb shell pm grant org.openfactor.app android.permission.health.WRITE_NUTRITION`, then pass
 * `-e healthFoodSharing true`. It clears the nutrition this app wrote on that device.
 */
@RunWith(AndroidJUnit4::class)
class FoodSharingProviderTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val client by lazy { HealthConnectClient.getOrCreate(context) }
    private val zone = ZoneId.systemDefault()
    private val today = LocalDate.now()
    private val file by lazy { File(context.cacheDir, "food-sharing-test.json") }
    private fun sharer() = HealthSharers.food(HealthConnectTransfers(context), ShareStore(file), HealthConnectVersions(context)::reserve)

    private val rajma = FoodServing("of:rajma-masala", "Rajma masala", FoodKind.RECIPE, "",
        Nutrients(listOf(120.0, 6.0, 15.0, 4.0, 5.0, null, 0.6, 240.0, null, 1.5)), 150.0, null)
    private fun entry(id: String, serving: FoodServing = rajma, date: LocalDate = today.minusDays(1), meal: Meal = Meal.LUNCH) =
        FoodEntry(id, date, meal, serving, System.currentTimeMillis())

    /** Without read access an app may still read back what it wrote itself, and nothing else. */
    private val own = setOf(DataOrigin(context.packageName))
    private fun written() = runBlocking {
        client.readRecords(ReadRecordsRequest(NutritionRecord::class, TimeRangeFilter.after(today.minusDays(20).atStartOfDay(zone).toInstant()), own))
            .records.associateBy { it.metadata.clientRecordId!!.substringAfterLast(':') }
    }

    @Test fun healthConnectHoldsExactlyWhatTheLogSays() = runBlocking {
        assumeTrue("Needs a real provider and the write permission",
            InstrumentationRegistry.getArguments().getString("healthFoodSharing") == "true")
        file.delete()
        try {
            val sharer = sharer()
            val log = listOf(entry("a"), entry("b", date = today, meal = Meal.SNACKS))
            sharer.turnOn(NutritionLog(entries = log))
            assertNull(sharer.status.value.problem)
            assertEquals("starts today", setOf("b"), written().keys)
            sharer.shareEarlier(NutritionLog(entries = log))
            val record = written().getValue("a")
            assertEquals("Rajma masala", record.name)
            assertEquals(MealType.MEAL_TYPE_LUNCH, record.mealType)
            assertEquals(180.0, record.energy!!.inKilocalories, .001)
            assertEquals(9.0, record.protein!!.inGrams, .001)
            assertEquals(22.5, record.totalCarbohydrate!!.inGrams, .001)
            assertEquals(6.0, record.totalFat!!.inGrams, .001)
            assertEquals(7.5, record.dietaryFiber!!.inGrams, .001)
            assertEquals(360.0, record.sodium!!.inMilligrams, .001)
            assertEquals(2.25, record.iron!!.inMilligrams, .001)
            assertNull("unknown sugars stay unset", record.sugar)
            assertNull("unknown calcium stays unset", record.calcium)
            assertEquals(context.packageName, record.metadata.dataOrigin.packageName)

            // Synced again, edited, moved to dinner, deleted, undone and restarted: always one record each.
            sharer.sync(NutritionLog(entries = log))
            sharer().sync(NutritionLog(entries = log))
            assertEquals(setOf("a", "b"), written().keys)
            val edited = log[0].copy(serving = rajma.copy(grams = 300.0), meal = Meal.DINNER)
            sharer.sync(NutritionLog(entries = listOf(edited, log[1])))
            assertEquals(360.0, written().getValue("a").energy!!.inKilocalories, .001)
            assertEquals(MealType.MEAL_TYPE_DINNER, written().getValue("a").mealType)
            assertEquals(2, written().size)
            sharer.sync(NutritionLog(entries = listOf(log[1])))
            assertEquals(setOf("b"), written().keys)
            sharer.sync(NutritionLog(entries = log))
            assertEquals(180.0, written().getValue("a").energy!!.inKilocalories, .001)

            // Someone deletes Open Factor's record inside Health Connect; our own later delete must not get stuck on it.
            client.deleteRecords(NutritionRecord::class, emptyList(), listOf(SharedFood.recordId("a")))
            val restored = listOf(entry("c"), log[1])
            sharer.sync(NutritionLog(entries = restored))
            assertNull(sharer.status.value.problem)
            assertEquals(setOf("b", "c"), written().keys)
            val energy = client.aggregate(AggregateRequest(setOf(NutritionRecord.ENERGY_TOTAL),
                TimeRangeFilter.between(today.minusDays(1).atStartOfDay(), today.plusDays(1).atStartOfDay()), own))[NutritionRecord.ENERGY_TOTAL]
            assertNotNull(energy)
            assertEquals("nothing is counted twice", 360.0, energy!!.inKilocalories, .001)

            // A fresh installation has no ledger and still leaves no duplicate or stale record.
            file.delete()
            sharer().turnOn(NutritionLog(entries = listOf(log[1])))
            assertEquals(setOf("b"), written().keys)
            // A log of several hundred entries, then a restored empty one.
            val many = List(620) { entry("n$it", date = today.minusDays(it % 10L)) }
            val again = sharer()
            again.shareEarlier(NutritionLog(entries = many))
            assertNull(again.status.value.problem)
            again.sync(NutritionLog())
            assertNull(again.status.value.problem)
            assertEquals(emptySet<String>(), written().keys)
        } finally {
            sharer().removeAll()
            file.delete()
        }
    }
}
