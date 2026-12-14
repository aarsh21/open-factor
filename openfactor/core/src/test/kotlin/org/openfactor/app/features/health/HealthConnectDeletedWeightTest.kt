package org.openfactor.app

import java.time.LocalDate
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class HealthConnectDeletedWeightTest {
    private val today = LocalDate.of(2026, 11, 20)

    private fun reading(provider: String, date: LocalDate = today, kg: Double = 72.4, origin: String = "scale.app") =
        ScaleWeightRecord(healthConnectRecordId(provider), date, kg, healthConnectOrigin = origin)

    private fun sync(vararg weights: ScaleWeightRecord) = HealthConnectSyncData(
        weights.toList(),
        HealthConnectSyncState(lastSyncedAtMillis = 100, firstDate = today.minusDays(29), lastDate = today,
            weightReadings = weights.size, weightAccess = true),
    )

    @Test fun deletedImportStaysDeletedAcrossSyncsAndBackupWhileOtherReadingsStillImport() {
        val first = reading("a")
        val other = reading("b", today.minusDays(1), 71.9)
        val synced = AppData().withHealthConnectSync(sync(first, other))
        val deleted = synced.withoutScaleWeight(first.id)
        assertEquals(listOf(other), deleted.scaleWeights)
        assertEquals(listOf(HealthConnectDeletedWeight(first.id, today, "scale.app")), deleted.healthConnect.deletedWeights)
        val resynced = deleted.withHealthConnectSync(sync(first, other))
        assertEquals(listOf(other), resynced.scaleWeights)
        assertEquals(deleted.healthConnect.deletedWeights, resynced.healthConnect.deletedWeights)
        assertEquals(resynced, DataCodec.decode(DataCodec.encode(resynced)))
        // A new provider reading on the same date is a different reading and still imports.
        val newer = reading("c", today, 72.0)
        assertEquals(listOf(other, newer), resynced.withHealthConnectSync(sync(first, newer, other)).scaleWeights.sortedBy { it.id })
    }

    @Test fun commandDeletionIsSavedDurablyAndRejectsAnInFlightSync() {
        val imported = reading("a")
        val saved = mutableListOf<AppData>()
        val commands = WorkoutCommands(AppData(scaleWeights = listOf(imported)), kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Unconfined), { saved += it })
        val generation = commands.healthSyncGeneration()
        commands.deleteScaleWeight(imported.id)
        assertEquals(listOf(HealthConnectDeletedWeight(imported.id, today, "scale.app")), saved.last().healthConnect.deletedWeights)
        assertFalse(commands.importHealthConnectSyncIfCurrent(sync(imported), generation))
        assertTrue(commands.importHealthConnectSyncIfCurrent(sync(imported), commands.healthSyncGeneration()))
        assertTrue(commands.data.value.scaleWeights.isEmpty())
    }

    @Test fun manualDeletionKeepsCurrentBehaviourWithoutATombstone() {
        val manual = ScaleWeightRecord("manual", today, 80.0)
        val data = AppData(scaleWeights = listOf(manual))
        val deleted = data.withoutScaleWeight("manual")
        assertTrue(deleted.scaleWeights.isEmpty())
        assertEquals(HealthConnectSyncState(), deleted.healthConnect)
        assertSame(deleted, deleted.withoutScaleWeight("missing"))
    }

    @Test fun legacyImportTombstoneSuppressesThatSourceOnThatDateOnly() {
        val legacy = ScaleWeightRecord("random-local-id", today, 70.1, healthConnectOrigin = "scale.app")
        val deleted = AppData(scaleWeights = listOf(legacy)).withoutScaleWeight(legacy.id)
        val merged = deleted.withHealthConnectWeights(listOf(
            reading("same-day"), reading("other-source", today, 69.0, "other.app").copy(id = healthConnectRecordId("x")),
            reading("next-day", today.minusDays(1)),
        ))
        assertEquals(setOf(healthConnectRecordId("x"), healthConnectRecordId("next-day")), merged.scaleWeights.map { it.id }.toSet())
    }

    @Test fun editedImportThatWasDeletedDoesNotReturn() {
        val imported = reading("edited")
        val edited = ScaleWeightRecord(imported.id, today, 75.0) // The body editor drops the source marker.
        val deleted = AppData(scaleWeights = listOf(edited)).withoutScaleWeight(imported.id)
        assertEquals(listOf(HealthConnectDeletedWeight(imported.id, today, null)), deleted.healthConnect.deletedWeights)
        assertTrue(deleted.withHealthConnectWeights(listOf(imported)).scaleWeights.isEmpty())
        // While the edited copy exists, the provider reading neither duplicates its ID nor replaces it.
        assertEquals(listOf(edited), AppData(scaleWeights = listOf(edited)).withHealthConnectWeights(listOf(imported)).scaleWeights)
    }

    @Test fun reimportedProviderReadingOnAnotherDateReplacesTheEarlierCopy() {
        // An older version filed this reading under the device zone's date.
        val misdated = reading("zone", today.minusDays(1))
        val manual = ScaleWeightRecord("manual", today.minusDays(3), 80.0)
        val merged = AppData(scaleWeights = listOf(misdated, manual)).withHealthConnectWeights(listOf(reading("zone")))
        assertEquals(listOf(manual, reading("zone")), merged.scaleWeights)
        assertEquals(merged, merged.withHealthConnectWeights(listOf(reading("zone"))))
        // Manual dates keep priority.
        val manualDay = ScaleWeightRecord("manual-today", today, 81.0)
        assertEquals(listOf(misdated, manualDay),
            AppData(scaleWeights = listOf(misdated, manualDay)).withHealthConnectWeights(listOf(reading("zone"))).scaleWeights)
    }

    @Test fun tombstonesOutsideAnySyncWindowArePrunedAndOlderBackupsDecodeWithoutThem() {
        val old = HealthConnectDeletedWeight(healthConnectRecordId("old"), today.minusDays(40), "scale.app")
        val edge = HealthConnectDeletedWeight(healthConnectRecordId("edge"), today.minusDays(31), "scale.app")
        val data = AppData(healthConnect = HealthConnectSyncState(deletedWeights = listOf(old, edge)))
        assertEquals(listOf(edge), data.withHealthConnectSync(sync()).healthConnect.deletedWeights)
        val legacyBackup = HealthConnectSyncCodec.encode(sync().state).apply { remove("deletedWeights") }
        assertEquals(sync().state, HealthConnectSyncCodec.decode(legacyBackup))
        assertEquals(data.healthConnect, HealthConnectSyncCodec.decode(HealthConnectSyncCodec.encode(data.healthConnect)))
        assertThrows(IllegalArgumentException::class.java) {
            HealthConnectSyncCodec.decode(JSONObject(HealthConnectSyncCodec.encode(data.healthConnect).toString()).apply {
                getJSONArray("deletedWeights").getJSONObject(0).put("id", "legacy").put("origin", JSONObject.NULL)
            })
        }
    }
}
