package org.openfactor.app

import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.PermissionController
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.MealType
import androidx.health.connect.client.records.NutritionRecord
import java.io.File
import java.io.IOException
import java.lang.reflect.Proxy
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class FoodSharerTest {
    @get:Rule val folder = TemporaryFolder()
    private val zone = ZoneId.of("Asia/Kolkata")
    private val today = LocalDate.of(2026, 12, 22)
    private val now = today.atTime(21, 0).atZone(zone).toInstant()
    private val provider = Provider()
    private var version = 0L
    private val file by lazy { File(folder.root, "food-sharing.json") }
    private var recovery: String? = null
    private fun sharer() = HealthSharers.food(HealthConnectTransfers({ HealthConnectAvailability.AVAILABLE }, { provider.client }),
        ShareStore(file) { recovery }, { ++version }, { now }, { zone })

    private val roti = FoodServing("of:roti", "Roti", FoodKind.RECIPE, "",
        Nutrients(List(Nutrient.entries.size) { if (it == Nutrient.IRON.ordinal) null else 10.0 }), 80.0, null)
    private fun entry(id: String, date: LocalDate = today, serving: FoodServing = roti) =
        FoodEntry(id, date, Meal.LUNCH, serving, date.atTime(13, 0).atZone(zone).toInstant().toEpochMilli())
    private fun log(vararg entries: FoodEntry) = NutritionLog(entries = entries.toList())

    @Test fun incompleteSnapshotsDoNotReconcileMissingRecordsUntilReplacement() = runBlocking {
        sharer().turnOn(log(entry("lost"), entry("kept")))
        recovery = "fallback"
        sharer().sync(log(entry("kept")))
        sharer().sync(log())
        assertEquals(setOf("open-factor:food:lost"), provider.records.keys)
        recovery = null
        sharer().sync(log())
        assertTrue(provider.records.isEmpty())
    }

    @Test fun onlyCompleteDaysContributeToTheProteinAverage() {
        val known = FoodServing.quick("Soup", Nutrients(listOf(300.0, 20.0) + List(8) { null }))
        val unknown = FoodServing.quick("Rice", Nutrients(listOf(100.0) + List(9) { null }))
        val week = listOf(NutrientTotals(listOf(known)), NutrientTotals(listOf(unknown)), NutrientTotals(listOf(known, unknown)))
        assertTrue("Protein: 20 g over 1 day" in week.averages())
        assertTrue("Protein" !in week.drop(1).averages())
    }

    @Test fun readingAccessAloneNeverShares() = runBlocking {
        provider.grants = healthConnectReadPermissions
        val sharer = sharer()
        sharer.sync(log(entry("a")))
        assertFalse(sharer.status.value.ledger.enabled)
        assertEquals(0, provider.calls)
        sharer.turnOn(log(entry("a")))
        assertEquals(ShareProblem.ACCESS_OFF, sharer.status.value.problem)
        assertTrue(provider.records.isEmpty())
        assertEquals(setOf("android.permission.health.WRITE_NUTRITION"), HealthConnectAction.SHARE_FOOD.permissions)
    }

    @Test fun aRecordSaysWhatTheLogSays() = runBlocking {
        sharer().turnOn(log(entry("a")))
        val record = provider.records.getValue("open-factor:food:a")
        assertEquals("Roti", record.name)
        assertEquals(MealType.MEAL_TYPE_LUNCH, record.mealType)
        assertEquals(8.0, record.energy!!.inKilocalories, 1e-9)
        assertEquals(8.0, record.protein!!.inGrams, 1e-9)
        assertEquals(8.0, record.totalCarbohydrate!!.inGrams, 1e-9)
        assertEquals(8.0, record.totalFat!!.inGrams, 1e-9)
        assertEquals(8.0, record.sodium!!.inMilligrams, 1e-9)
        assertNull("unknown is not zero", record.iron)
        assertNull(record.potassium)
        assertEquals(today.atTime(13, 0).atZone(zone).toInstant(), record.startTime)
        assertEquals(60, record.endTime.epochSecond - record.startTime.epochSecond)
    }

    @Test fun editingRemovingAndSyncingTwiceLeaveExactlyTheLog() = runBlocking {
        val sharer = sharer()
        sharer.turnOn(log(entry("a"), entry("b")))
        val writes = provider.writes
        sharer.sync(log(entry("a"), entry("b")))
        sharer().sync(log(entry("a"), entry("b")))
        assertEquals("the same log is not written again, even after a restart", writes, provider.writes)
        sharer.sync(log(entry("a", serving = roti.copy(grams = 200.0)), entry("c")))
        assertEquals(setOf("a", "c"), provider.ids())
        assertEquals(20.0, provider.records.getValue("open-factor:food:a").energy!!.inKilocalories, 1e-9)
        sharer.sync(NutritionLog())
        assertTrue(provider.records.isEmpty())
    }

    @Test fun failuresAreMadeGoodLater() = runBlocking {
        val sharer = sharer()
        provider.failure = IOException("provider went away")
        sharer.turnOn(log(entry("a")))
        assertEquals(ShareProblem.FAILED, sharer.status.value.problem)
        provider.failure = null
        provider.insertFailure = IOException("stopped half way")
        sharer.sync(log(entry("a")))
        assertEquals(ShareProblem.FAILED, sharer.status.value.problem)
        // Restarted, and the food was deleted meanwhile: what may have been written is still taken back.
        provider.insertFailure = null
        provider.records["open-factor:food:a"] = entry("a").record(now, zone, 1)
        val restarted = sharer()
        restarted.sync(log(entry("b")))
        assertEquals(setOf("b"), provider.ids())
        assertNull(restarted.status.value.problem)
        provider.failure = SecurityException("revoked")
        restarted.sync(log(entry("b"), entry("c")))
        assertEquals(ShareProblem.ACCESS_OFF, restarted.status.value.problem)
    }

    @Test fun turningOffStopsAndRemovingClears() = runBlocking {
        val sharer = sharer()
        sharer.turnOn(log(entry("a")))
        sharer.turnOff()
        sharer.sync(log(entry("a"), entry("b")))
        assertEquals("nothing new, nothing lost", setOf("a"), provider.ids())
        sharer.removeAll()
        assertTrue(provider.records.isEmpty())
        assertTrue(sharer.status.value.ledger.shared.isEmpty())
    }

    @Test fun aNewInstallationClearsWhatAnOlderOneLeft() = runBlocking {
        sharer().turnOn(log(entry("gone"), entry("kept")))
        assertTrue(file.delete())
        val reinstalled = sharer()
        assertFalse("a restored backup does not turn sharing on", reinstalled.status.value.ledger.enabled)
        reinstalled.turnOn(log(entry("kept")))
        assertEquals(setOf("kept"), provider.ids())
    }

    @Test fun earlierFoodIsSharedOnlyWhenAsked() = runBlocking {
        val sharer = sharer()
        val log = log(entry("old", today.minusDays(400)), entry("a"))
        sharer.turnOn(log)
        assertEquals(setOf("a"), provider.ids())
        sharer.shareEarlier(log)
        assertEquals(setOf("old", "a"), provider.ids())
        sharer.turnOff()
        sharer.turnOn(log)
        assertEquals(setOf("old", "a"), provider.ids())
    }

    @Test fun aLongLogGoesInBatches() = runBlocking {
        val sharer = sharer()
        sharer.turnOn(log(*Array(1_201) { entry("n$it") }))
        assertEquals(1_201, provider.records.size)
        assertTrue(provider.largest <= 1_000)
        sharer.sync(NutritionLog())
        assertTrue(provider.records.isEmpty())
    }

    @Test fun aDamagedFileMeansOff() {
        file.writeText("{\"enabled\":tr")
        assertEquals(ShareLedger(), ShareStore(file).load())
    }

    /** Health Connect's own rules: a client ID is one record, and a newer version replaces it. */
    private class Provider {
        val records = LinkedHashMap<String, NutritionRecord>()
        var grants = setOf(HealthPermission.getWritePermission(NutritionRecord::class))
        var failure: Exception? = null
        var insertFailure: Exception? = null
        var calls = 0
        var writes = 0
        var largest = 0
        fun ids() = records.keys.map { it.substringAfterLast(':') }.toSet()
        private val permissions = object : PermissionController {
            override suspend fun getGrantedPermissions() = grants
            override suspend fun revokeAllPermissions() = error("Not used")
        }
        val client = Proxy.newProxyInstance(HealthConnectClient::class.java.classLoader, arrayOf(HealthConnectClient::class.java)) { _, method, args ->
            if (method.name == "getPermissionController") return@newProxyInstance permissions
            calls++
            failure?.let { throw it }
            when (method.name) {
                "insertRecords" -> {
                    insertFailure?.let { throw it }
                    val batch = (args!![0] as List<*>).map { it as NutritionRecord }
                    largest = maxOf(largest, batch.size)
                    for (record in batch) {
                        val id = record.metadata.clientRecordId!!
                        if ((records[id]?.metadata?.clientRecordVersion ?: -1) < record.metadata.clientRecordVersion) records[id] = record
                        writes++
                    }
                    null
                }
                "deleteRecords" -> {
                    assertEquals("only nutrition is ever deleted", NutritionRecord::class, args!![0])
                    if (args[1] is List<*>) (args[2] as List<*>).forEach { records.remove(it) } else records.clear()
                    Unit
                }
                else -> error("Unexpected provider operation: ${method.name}")
            }
        } as HealthConnectClient
    }
}
