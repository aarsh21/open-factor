package org.openfactor.app

import java.time.LocalDate
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class StorageRecoverySnapshotTest {
    private fun workout(name: String, finishedAt: Long) = Workout(id = name, name = name, startedAt = finishedAt - 3_600_000, finishedAt = finishedAt)

    /** Mirrors the app's internal snapshot: metadata with a reference to a content-addressed history. */
    private fun snapshot(data: AppData): Pair<String, Pair<String, ByteArray>> {
        val bytes = DataCodec.encodeHistory(data.history).toByteArray()
        val key = StorageRecoverySnapshot.digest(bytes)
        val raw = DataCodec.document(data.copy(history = emptyList())).put("storageHistory", key).toString()
        return raw to (key to bytes)
    }

    @Test fun internalSnapshotRestoresOnlyWithItsVerifiedHistory() {
        val data = AppData(history = listOf(workout("Bench day", 2_000_000_000_000)), active = Workout(name = "Live"))
        val (raw, archive) = snapshot(data)
        assertThrows(IllegalArgumentException::class.java) { DataCodec.decode(raw) }
        assertEquals(data, StorageRecoverySnapshot.decode(raw) { if (it == archive.first) archive.second else null })
        assertThrows(IllegalArgumentException::class.java) { StorageRecoverySnapshot.decode(raw) { null } }
        assertThrows(IllegalArgumentException::class.java) { StorageRecoverySnapshot.decode(raw) { "[]".toByteArray() } }
        // A complete inline document needs no archive.
        assertEquals(data, StorageRecoverySnapshot.decode(DataCodec.encode(data)) { null })
    }

    @Test fun choosesTheMostRecentCompleteOriginalAndNeverAnEmptiedHistory() {
        val older = AppData(history = listOf(workout("Older", 1_000_000_000_000)))
        val newer = AppData(history = listOf(workout("Older", 1_000_000_000_000), workout("Newer", 1_100_000_000_000)))
        val (olderRaw, olderArchive) = snapshot(older)
        val (newerRaw, newerArchive) = snapshot(newer)
        val archives = mapOf(olderArchive, newerArchive)
        val newerSchema = JSONObject(DataCodec.encode(AppData())).put("schemaVersion", 2).toString()
        assertEquals(newer, StorageRecoverySnapshot.choose(listOf(newerSchema, olderRaw, newerRaw)) { archives[it] })
        // The newer original's history is missing: restore the complete older one, not an empty history.
        assertEquals(older, StorageRecoverySnapshot.choose(listOf(newerRaw, olderRaw)) { if (it == olderArchive.first) olderArchive.second else null })
        assertThrows(IllegalArgumentException::class.java) {
            StorageRecoverySnapshot.choose(listOf(newerSchema, "not JSON", newerRaw)) { null }
        }
    }

    @Test fun unavailablePhotosAreDroppedWithoutLosingOtherRecords() {
        val kept = "a".repeat(64)
        val missing = "b".repeat(64)
        val date = LocalDate.of(2026, 11, 1)
        val data = AppData(progressPhotos = listOf(
            ProgressPhotoRecord("both", date, mapOf(PhotoPosition.FRONT to kept, PhotoPosition.SIDE to missing)),
            ProgressPhotoRecord("gone", date, mapOf(PhotoPosition.FRONT to missing)),
        ), history = listOf(workout("Keep", 1_000)))
        val restored = StorageRecoverySnapshot.withAvailablePhotos(data) { it == kept }
        assertEquals(listOf(ProgressPhotoRecord("both", date, mapOf(PhotoPosition.FRONT to kept))), restored.progressPhotos)
        assertEquals(data.history, restored.history)
    }

    @Test fun activeOnlyDecodeSkipsHistoryButRejectsUnsupportedVersions() {
        val active = Workout(name = "Resume me", restUntil = 1_234)
        val (raw, _) = snapshot(AppData(active = active, history = listOf(workout("Archived", 1_000))))
        assertEquals(active, DataCodec.decodeActive(raw))
        assertNull(DataCodec.decodeActive(DataCodec.encode(AppData())))
        assertThrows(IllegalArgumentException::class.java) {
            DataCodec.decodeActive(JSONObject(raw).put("schemaVersion", 3).toString())
        }
    }

    @Test fun foodArchivesAreVerifiedAndADamagedMonthCostsOnlyThatMonth() {
        fun entry(id: String, date: LocalDate) = FoodEntry(id, date, Meal.LUNCH,
            FoodServing.quick("Thali", Nutrients.of(700.0, 20.0, 100.0, 22.0)), loggedAt = 1_000)
        val november = listOf(entry("a", LocalDate.of(2026, 11, 30)))
        val december = listOf(entry("b", LocalDate.of(2026, 12, 1)), entry("c", LocalDate.of(2026, 12, 2)))
        val data = AppData(history = listOf(workout("Bench day", 2_000_000_000_000)), nutrition = NutritionLog(november + december))
        val archives = listOf(DataCodec.encodeHistory(data.history), NutritionCodec.encodeEntries(november).toString(),
            NutritionCodec.encodeEntries(december).toString()).map { it.toByteArray() }.associateBy(StorageRecoverySnapshot::digest)
        val (historyKey, novemberKey, decemberKey) = archives.keys.toList()
        val raw = DataCodec.document(data.copy(history = emptyList(), nutrition = NutritionLog())).put("storageHistory", historyKey)
            .put("storageFood", JSONObject().put("2026-12", decemberKey).put("2026-11", novemberKey)).toString()

        assertEquals(data, StorageRecoverySnapshot.decode(raw) { archives[it] })
        assertThrows(IllegalArgumentException::class.java) { DataCodec.decode(raw) }
        val damaged: (String) -> ByteArray? = { if (it == novemberKey) "[]".toByteArray() else archives[it] }
        assertThrows(IllegalArgumentException::class.java) { StorageRecoverySnapshot.decode(raw, damaged) }
        assertEquals(data.copy(nutrition = NutritionLog(december)), StorageRecoverySnapshot.decodeAvailable(raw, damaged))
        assertEquals(data.copy(history = emptyList()), StorageRecoverySnapshot.decodeAvailable(raw) { if (it == historyKey) null else archives[it] })
    }
}
