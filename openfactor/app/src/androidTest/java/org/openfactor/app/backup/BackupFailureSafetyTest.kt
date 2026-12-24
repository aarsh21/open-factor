package org.openfactor.app

import android.content.Context
import android.graphics.Color
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.time.LocalDate
import java.util.Base64
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** No app preferences, original attachments, or camera captures are shared with the real user. */
@RunWith(AndroidJUnit4::class)
class BackupFailureSafetyTest : BackupFailureImportValidationContract() {

    @Test fun checkpointPicturesSurviveDeletionAndAreCleanedAfterCheckpointAdvances() = withBackupFailureFixture { f ->
        val prior = f.seed()
        val originals = prior.photoReferences().associateWith { f.store.file(it).readBytes() }
        prior.progressPhotos.forEach { f.vm.commands.deleteProgressPhotos(it.id) }
        assertTrue(f.vm.data.value.progressPhotos.isEmpty())
        originals.forEach { (reference, bytes) -> assertArrayEquals(bytes, f.store.file(reference).readBytes()) }
        // Once a new startup checkpoint no longer references these pictures, they may be pruned.
        assertEquals(f.vm.data.value, WorkoutStore(f.context).load())
        f.vm.cleanPhotos()
        assertTrue(f.pictures().isEmpty())
    }

    @Test fun unreadableCheckpointsPreventDestructivePhotoCleanup() = withBackupFailureFixture { f ->
        val prior = f.seed()
        val originals = f.pictures()
        val replacement = AppData(gyms = prior.gyms)
        val recovery = f.context.getSharedPreferences("open_factor_recovery", Context.MODE_PRIVATE)
        listOf("{damaged checkpoint", "{\"schemaVersion\":999999}",
            "{\"schemaVersion\":1,\"progressPhotos\":{}}").forEach { checkpoint ->
            assertTrue(recovery.edit().putString("data_last_good", checkpoint).commit())
            f.vm.restore(DataCodec.encode(replacement))
            assertEquals(originals.keys, f.pictures().keys)
            originals.forEach { (reference, bytes) -> assertArrayEquals(bytes, f.store.file(reference).readBytes()) }
        }
        assertEquals(replacement, WorkoutStore(f.context).load())
        f.vm.cleanPhotos()
        assertTrue(f.pictures().isEmpty())
    }

    @Test fun preservedRecoveryPayloadsProtectPicturesEvenAfterCheckpointRefreshAndDismissal() = withBackupFailureFixture { f ->
        val prior = f.seed()
        val originals = f.pictures()
        assertTrue(f.context.getSharedPreferences("open_factor", Context.MODE_PRIVATE)
            .edit().putString("data", "{damaged primary").commit())
        val recovering = WorkoutStore(f.context)
        assertEquals(prior, recovering.load())
        assertTrue(recovering.hasRecoveryPayloads())
        val replacement = AppData(gyms = prior.gyms)
        f.vm.restore(DataCodec.encode(replacement))
        assertEquals(replacement, WorkoutStore(f.context).load())
        assertTrue(recovering.dismissRecovery())
        f.vm.cleanPhotos()
        assertEquals(originals.keys, f.pictures().keys)
        originals.forEach { (reference, bytes) -> assertArrayEquals(bytes, f.store.file(reference).readBytes()) }
    }

    @Test fun startupRecoveryCheckpointRemainsPhotoCompleteAfterAReplacingRestore() = withBackupFailureFixture { f ->
        val prior = f.seed() // Also establishes the startup recovery checkpoint.
        val replacement = AppData(gyms = prior.gyms, preferences = prior.preferences.copy(displayName = "Replacement"))
        f.vm.restore(DataCodec.encode(replacement))
        assertEquals(replacement, f.vm.data.value)
        // Reproduce a subsequent interrupted/damaged primary write without touching real prefs.
        assertTrue(f.context.getSharedPreferences("open_factor", Context.MODE_PRIVATE)
            .edit().putString("data", "{interrupted primary").commit())
        val recovered = WorkoutStore(f.context).load()
        assertEquals("Startup checkpoint should recover the prior dataset", prior, recovered)
        // Recovery metadata alone is insufficient if restore cleanup deleted its original photos.
        f.store.requireFiles(recovered)
        f.assertNoStages()
    }

    /** Unchanged records normally keep their files. A restore is what someone reaches for when one of those is damaged. */
    @Test fun restoringTheSameRecordsReplacesFilesDamagedSinceTheyWereRead() = withBackupFailureFixture { f ->
        val prior = f.seed()
        val day = 86_400_000L
        val meals = List(60) { FoodEntry("food-$it", LocalDate.of(2026, 1, 1).plusDays(it.toLong()), Meal.LUNCH,
            FoodServing.quick("Thali", Nutrients.of(700.0, 20.0, 100.0, 22.0)), loggedAt = 1_767_225_600_000L + it * day) }
        val workouts = List(100) { Workout(id = "w-$it", name = "Day $it", startedAt = 1_767_225_600_000L - it * day, finishedAt = 1_767_229_200_000L - it * day) }
        val data = prior.copy(history = workouts, nutrition = prior.nutrition.copy(entries = meals))
        val backup = f.backup(data)
        f.store.prepare(backup.inputStream()).use(f.vm::restore)
        val files = File(f.context.filesDir, "workout-history").walk().filter { it.extension == "json" }.toList()
        assertTrue("workouts and food are in several files", files.size >= 6)
        files.forEach { it.writeText("damaged") }
        f.store.prepare(backup.inputStream()).use(f.vm::restore)
        val reopened = WorkoutStore(f.context)
        assertEquals(data, reopened.load())
        assertNull("nothing left to repair", reopened.recovery())
    }

    /** Android keeps what it could not write in memory, where the next reader would take the refused backup for the saved data. */
    @Test fun aRestoreThatThePhoneCannotWriteIsNotWhatIsOpenedNext() = withBackupFailureFixture { f ->
        val prior = f.seed()
        whileUnwritable(f.base, "${f.prefix}-open_factor") {
            assertThrows(PersistenceWriteException::class.java) { f.vm.restore(DataCodec.encode(AppData(gyms = prior.gyms))) }
            assertEquals(prior, f.vm.data.value)
            assertEquals(prior, WorkoutStore(f.context).load())
        }
        val changed = prior.copy(preferences = prior.preferences.copy(displayName = "Changed afterwards"))
        WorkoutStore(f.context).run { load(); save(changed) }
        assertEquals(changed, WorkoutStore(f.context).load())
    }

    @Test fun providerWriteFailuresAreReportedWithoutClosingOutputOrChangingSourceData() = withBackupFailureFixture { f ->
        val prior = f.seed()
        val complete = f.backup()
        val assets = complete.toString(Charsets.UTF_8).indexOf("\"photoAssets\"")
        listOf(0, 32, assets + 100, complete.size - 1).distinct().forEach { failAt ->
            val preferences = f.preferences()
            val originals = f.pictures()
            val output = FailingOutput(failAt)
            assertThrows(IOException::class.java) { f.vm.export(output) }
            assertFalse("Export output belongs to the caller", output.closed)
            assertEquals(prior, f.vm.data.value)
            assertEquals(preferences, f.preferences())
            assertEquals(originals.keys, f.pictures().keys)
            originals.forEach { (reference, bytes) -> assertArrayEquals(bytes, f.store.file(reference).readBytes()) }
            f.assertNoStages()
        }
        val output = FailingOutput(Int.MAX_VALUE, failFlush = true)
        assertThrows(IOException::class.java) { f.vm.export(output) }
        assertFalse(output.closed)
        f.store.prepare(f.backup().inputStream()).use { assertEquals(prior, it.data) }
    }

    @Test fun failedPhotoInstallationPreservesPriorStateAndCleansItsStagingDirectory() = withBackupFailureFixture { f ->
        val prior = f.seed()
        val originals = f.pictures()
        val preferences = f.preferences()
        val bytes = backupTestImage(Color.MAGENTA)
        val reference = backupHash(bytes)
        val replacement = prior.copy(progressPhotos = listOf(ProgressPhotoRecord(
            id = "new-photo", date = LocalDate.of(2026, 2, 3), photos = mapOf(PhotoPosition.FRONT to reference),
        )))
        val document = JSONObject(DataCodec.encode(replacement)).put("photoAssets",
            JSONObject().put(reference, Base64.getEncoder().encodeToString(bytes)))
        // A file cannot be renamed over a directory. Unlike permissions/free-space tricks,
        // this deterministically fails installation even on emulators running as root.
        val blocker = f.store.file(reference)
        assertTrue(blocker.mkdir())
        try {
            assertThrows(IllegalStateException::class.java) {
                f.store.prepare(document.toString().byteInputStream()).use(f.vm::restore)
            }
            assertEquals(prior, f.vm.data.value)
            assertEquals(preferences, f.preferences())
            assertEquals(prior, WorkoutStore(f.context).load())
            originals.forEach { (oldReference, oldBytes) -> assertArrayEquals(oldBytes, f.store.file(oldReference).readBytes()) }
            f.assertNoStages()
        } finally { assertTrue(blocker.delete()) }
        assertEquals(originals.keys, f.pictures().keys)
    }

    @Test fun failedMetadataCommitAfterPhotoInstallKeepsPriorDataAndOriginals() = withBackupFailureFixture { f ->
        f.seed()
        val prior = f.vm.data.value
        // Reuse identical assets: installation may rewrite a hash, but must not damage prior bytes.
        val replacement = prior.copy(history = emptyList(), preferences = prior.preferences.copy(displayName = "Must not publish"))
        val bytes = f.backup(replacement)
        f.failPrimaryCommit = true
        try {
            val failure = f.rejected(bytes.inputStream(), PersistenceWriteException::class.java)
            assertTrue("The normalized write error retains the injected I/O cause", failure.cause is IOException)
        } finally { f.failPrimaryCommit = false }
    }

    @Test fun missingAndEmptyOriginalsAbortExportWithoutMutatingRemainingFiles() = withBackupFailureFixture { f ->
        f.seed()
        val reference = f.vm.data.value.photoReferences().first()
        val file = f.store.file(reference)
        val original = file.readBytes()
        try {
            assertTrue(file.delete())
            assertThrows(IllegalArgumentException::class.java) { f.vm.export(ByteArrayOutputStream()) }
            assertFalse(file.exists())
            file.writeBytes(byteArrayOf())
            assertThrows(IllegalArgumentException::class.java) { f.vm.export(ByteArrayOutputStream()) }
            assertEquals(0L, file.length())
            file.writeBytes(original + byteArrayOf(0))
            assertThrows(IllegalArgumentException::class.java) { f.vm.export(ByteArrayOutputStream()) }
            assertArrayEquals(original + byteArrayOf(0), file.readBytes())
        } finally { file.writeBytes(original) }
        f.store.prepare(f.backup().inputStream()).use { assertEquals(f.vm.data.value, it.data) }
        f.assertNoStages()
    }
}
