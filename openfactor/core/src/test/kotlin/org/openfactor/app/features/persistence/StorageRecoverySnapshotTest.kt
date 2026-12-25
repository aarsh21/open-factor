package org.openfactor.app

import java.time.LocalDate
import org.json.JSONArray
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

    /** Every archive proves its own contents. A list that lost, repeats or mixes up some must not pass for a shorter history. */
    @Test fun aDamagedListOfArchivesIsNotAShorterHistory() {
        val f = Divided()
        assertEquals(f.all, StorageRecoverySnapshot.decode(f.raw(f.a, f.b, f.c, f.d).toString(), f.read).history)
        fun good() = f.raw(f.a, f.b, f.c, f.d)
        val damaged = listOf(f.raw(), f.raw(f.a), f.raw(f.a, f.b), f.raw(f.a, f.b, f.c), f.raw(f.b, f.c, f.d), f.raw(f.a, f.a, f.c, f.d), f.raw(f.a, f.c, f.b, f.d),
            f.raw(f.a, f.b, f.c, f.d, f.d), f.raw(f.a, "gone", f.c, f.d), good().apply { remove("storageHistory") }, good().put("storageHistory", f.a),
            good().apply { remove("storageHistoryChecksum") }, good().put("storageHistoryChecksum", f.a),
            f.raw().put("storageHistoryChecksum", StorageRecoverySnapshot.checksum(emptyList())))
        damaged.forEach { json ->
            assertThrows(json.toString(), IllegalArgumentException::class.java) { StorageRecoverySnapshot.References(json) }
            assertThrows(json.toString(), IllegalArgumentException::class.java) { StorageRecoverySnapshot.decode(json.toString(), f.read) }
        }
    }

    /** A snapshot of four workouts, each in an archive of its own, and food in January and February. */
    private inner class Divided {
        val all = List(4) { workout("Day $it", 2_000_000_000_000 - it * 86_400_000L) }
        fun eaten(id: String, month: Int) = FoodEntry(id, LocalDate.of(2026, month, 3), Meal.LUNCH, FoodServing.quick("Thali", Nutrients.of(700.0, 20.0, 100.0, 22.0)), loggedAt = 1_000)
        val january = listOf(eaten("jan", 1))
        val february = listOf(eaten("feb", 2))
        private fun archived(text: String) = text.toByteArray().let { StorageRecoverySnapshot.digest(it) to it }
        private val workouts = all.map { archived(DataCodec.encodeHistory(listOf(it))) }
        private val months = listOf(january, february).map { archived(NutritionCodec.encodeEntries(it).toString()) }
        val archives = (workouts + months).toMap()
        val a = workouts[0].first
        val b = workouts[1].first
        val c = workouts[2].first
        val d = workouts[3].first
        val jan = months[0].first
        val feb = months[1].first
        val read: (String) -> ByteArray? = { archives[it] }
        fun without(vararg lost: String): (String) -> ByteArray? = { if (it in lost) null else archives[it] }

        /** Names [keys], with the checksum of the undamaged list. */
        fun raw(vararg keys: String, pounds: Boolean = true): JSONObject = DataCodec.document(AppData(preferences = Preferences(pounds = pounds)))
            .put("storageHistory", JSONArray(keys)).put("storageHistoryChecksum", StorageRecoverySnapshot.checksum(listOf(a, b, c, d)))
            .put("storageFood", JSONObject().put("2026-01", jan).put("2026-02", feb))
        fun older(vararg keys: String): JSONObject = raw(*keys, pounds = false).put("storageHistoryChecksum", StorageRecoverySnapshot.checksum(keys.toList()))
    }

    /** With nothing complete left, nothing that can still be read may stay hidden behind the order they are tried in. */
    @Test fun whatIsLeftOfTwoSnapshotsIsPutTogether() {
        val f = Divided()
        val food = f.january + f.february
        fun left(newer: JSONObject?, older: JSONObject?, read: (String) -> ByteArray? = f.read) =
            StorageRecoverySnapshot.salvage(newer?.toString(), older?.toString(), archive = read)!!
        // One alone: what it still names, and nothing twice.
        assertEquals(listOf(f.all[0], f.all[2]), left(f.raw(f.a, "gone", f.c), null).history)
        assertEquals(listOf(f.all[0], f.all[2], f.all[3]), left(null, f.raw(f.a, f.a, f.c, f.d, f.c)).history)
        assertEquals(AppData(preferences = Preferences(pounds = true)), left(f.raw().put("storageFood", JSONObject()), null))
        // The newer one lost its list and both lost February: the older one still knows the workouts.
        left(f.raw(), f.older(f.b, f.c, f.d), f.without(f.feb)).let {
            assertEquals(f.all.drop(1), it.history)
            assertEquals(f.january, it.nutrition.entries)
            assertTrue("the newest settings", it.preferences.pounds)
        }
        val single = f.raw().put("storageHistory", "not a digest").apply { remove("storageHistoryChecksum") }
        assertEquals(f.all.drop(1), left(single, f.older(f.b, f.c, f.d), f.without(f.feb)).history)
        // The newer one names a February that is gone. Its newest workout is not given up for the older list.
        val lostMonth = f.raw(f.a, f.b, f.c, f.d).apply { getJSONObject("storageFood").put("2026-02", "0".repeat(64)) }
        assertEquals(f.all, left(lostMonth, f.older(f.b, f.c, f.d), f.without(f.feb)).history)
        // The older one has that month, and one lost workout, but what was deleted since stays deleted.
        left(lostMonth, f.older(f.b, f.c, f.d)).let {
            assertEquals(f.all, it.history)
            assertEquals(food, it.nutrition.entries)
        }
        assertEquals(f.all.take(3), left(f.older(f.a, f.b, f.c).apply { getJSONObject("storageFood").put("2026-02", "not a digest") }, f.older(f.b, f.c, f.d)).history)
        assertEquals(f.february, left(f.raw(f.a).put("storageFood", JSONObject().put("2026-02", f.feb)), f.older(f.b)).nutrition.entries)
        // A list of food that names no month, or cannot be read, is a lost list. So is a damaged snapshot with nothing left.
        for (list in listOf(JSONObject(), "not a list", JSONObject().put("not a month", "not a digest"))) {
            val lost = f.raw(f.a, f.b, f.c, f.d).put("storageFood", list)
            assertThrows(Exception::class.java) { StorageRecoverySnapshot.decode(lost.toString(), f.read) }
            left(lost, f.older(f.b)).let {
                assertEquals(f.all, it.history)
                assertEquals(food, it.nutrition.entries)
            }
        }
        // The entries know their month, whatever they are filed under. If those cannot be read either, the older one has them.
        val misfiled = f.raw(f.a, f.b, f.c, f.d).put("storageFood", JSONObject().put("2026-02", f.feb).put("2026-0x", f.jan))
        assertEquals(food, left(misfiled, null).nutrition.entries)
        assertEquals(f.february, left(misfiled, null, f.without(f.jan)).nutrition.entries)
        misfiled.getJSONObject("storageFood").put("2026-0x", "0".repeat(64))
        assertEquals(food, left(misfiled, f.older(f.b)).nutrition.entries)
        // A workout that is still going never comes back as a finished one as well, nor the other way round.
        fun going(json: JSONObject, workout: Workout) = json.put("active", DataCodec.document(AppData(active = workout.copy(finishedAt = null))).getJSONObject("active"))
        left(going(f.raw(), f.all[1]), f.older(f.b, f.c)).let {
            assertEquals(f.all[1].id, it.active?.id)
            assertEquals(listOf(f.all[2]), it.history)
        }
        assertNull(left(f.raw(f.a, "gone"), going(f.older(f.b), f.all[0])).active)
        assertEquals(f.all[2].id, left(f.raw(f.a, "gone"), going(f.older(f.b), f.all[2])).active?.id)
        val noWorkouts = f.raw().apply { remove("storageHistory"); remove("storageHistoryChecksum"); getJSONObject("storageFood").put("2026-02", "0".repeat(64)) }
        assertEquals(f.all.drop(1), left(noWorkouts, f.older(f.b, f.c, f.d)).history)
        assertEquals("taken whole, they stay in their order", f.all.drop(1).reversed(), left(f.raw(), f.older(f.d, f.c, f.b)).history)
        // Neither can be read at all.
        assertNull(StorageRecoverySnapshot.salvage("{", null, archive = f.read))
        assertEquals(f.all.drop(1), StorageRecoverySnapshot.salvage("{", f.older(f.b, f.c, f.d).toString(), archive = f.read)!!.history)
    }

    @Test fun anArchiveOfWorkoutsThatIsDamagedOrMissingIsReadFromItsCopy() {
        val data = AppData(history = listOf(workout("Bench day", 2_000_000_000_000)))
        val (raw, archive) = snapshot(data)
        val good: (String) -> ByteArray? = { archive.second.takeIf { _ -> it == archive.first } }
        val bad: (String) -> ByteArray? = { "[]".toByteArray() }
        for (first in listOf(bad) + listOf<(String) -> ByteArray?> { null }) {
            assertEquals(data, StorageRecoverySnapshot.read(raw, copy = good, archive = first).data)
            assertEquals(data, StorageRecoverySnapshot.salvage(raw, null, copy = good, archive = first))
            assertThrows(IllegalArgumentException::class.java) { StorageRecoverySnapshot.read(raw, copy = bad, archive = first) }
        }
        StorageRecoverySnapshot.read(raw, copy = { throw AssertionError("Not needed") }, archive = good)
    }

    /** Versions up to 0.22.1 name one archive and write no checksum. They never wrote a key without an archive. */
    @Test fun snapshotsOfEarlierVersionsNeedNoChecksum() {
        val data = AppData(history = listOf(workout("Bench day", 2_000_000_000_000)))
        val (raw, archive) = snapshot(data)
        val read: (String) -> ByteArray? = { if (it == archive.first) archive.second else null }
        assertEquals(data, StorageRecoverySnapshot.decode(raw, read))
        listOf(JSONObject(raw).put("storageHistory", JSONArray()), JSONObject(raw).put("storageFood", JSONObject())).forEach { damaged ->
            assertThrows(IllegalArgumentException::class.java) { StorageRecoverySnapshot.decode(damaged.toString(), read) }
        }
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
        assertEquals(data.copy(nutrition = NutritionLog(december)), StorageRecoverySnapshot.salvage(raw, null, archive = damaged))
        assertEquals(data.copy(history = emptyList()), StorageRecoverySnapshot.salvage(raw, null) { if (it == historyKey) null else archives[it] })
    }
}
