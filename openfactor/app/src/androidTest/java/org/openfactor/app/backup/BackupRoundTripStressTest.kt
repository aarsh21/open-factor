package org.openfactor.app

import android.content.Context
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/**
 * End-to-end coverage of the existing local backup foundation, not a cloud protocol.
 *
 * Exercise ProgressPhotoStore's production export/prepare/install and WorkoutStore's durable
 * save/reopen directly. Deliberately do not construct the real application's WorkoutViewModel:
 * its library initialization and notification synchronization have process-wide side effects,
 * especially for an active-workout fixture. These tests never open the user's preference names,
 * history archives, photo directories, or notification state.
 *
 * Images and backup documents live on disk. Only one bitmap/original image is generated, attached,
 * or byte-compared at a time. The stress fixture uses realistic sparse measurements and set
 * actuals, rather than filling every optional metric on every set and exhausting the intentional
 * 64 MiB metadata-node budget. The smaller fixture additionally covers dense body measurements.
 */
@RunWith(AndroidJUnit4::class)
class BackupRoundTripStressTest {
    @Test
    fun richAppDataAndSharedOriginalsSurviveEmptyStoreRestoreAndAnotherExport() {
        roundTrip(
            workoutCount = 12,
            bodyCount = 32,
            imageCount = 12,
            photoRecordCount = 24,
            largeImageCount = 1,
            dense = true,
            secondHop = true,
        )
    }

    @Test
    fun twoThousandWorkoutsAndTenYearsOfBodyDataRestoreTogetherWithOriginalPhotos() {
        roundTrip(
            workoutCount = 2_000,
            bodyCount = 3_650,
            imageCount = 48,
            photoRecordCount = 72,
            largeImageCount = 3,
            dense = false,
            secondHop = false,
        )
    }

    private fun roundTrip(
        workoutCount: Int,
        bodyCount: Int,
        imageCount: Int,
        photoRecordCount: Int,
        largeImageCount: Int,
        dense: Boolean,
        secondHop: Boolean,
    ) {
        val parent = InstrumentationRegistry.getInstrumentation().targetContext
        val root = File(parent.cacheDir, "backup-round-trip-${newId()}")
        check(root.mkdirs())
        val source = BackupRoundTripSandbox(parent, File(root, "source"))
        val destination = BackupRoundTripSandbox(parent, File(root, "destination"))
        val nextDestination = BackupRoundTripSandbox(parent, File(root, "next-destination"))
        try {
            val sourcePhotos = ProgressPhotoStore(source.context())
            val originals = File(root, "golden-originals").apply { check(mkdirs()) }
            val assets = List(imageCount) { index ->
                val original = File(originals, "original-$index")
                createBackupRoundTripImage(original, index, large = index < largeImageCount)
                if (index < largeImageCount) {
                    assertTrue("Large PNG $index must contain at least 1 MiB of actual image data", original.length() >= 1024 * 1024)
                }
                val reference = original.inputStream().use { sourcePhotos.attach(it) }
                assertEquals("Original checksum is the attachment identity", sha256Hex(original), reference)
                BackupRoundTripAsset(reference, original)
            }
            assertEquals("Each generated image must be unique", imageCount, assets.map { it.reference }.toSet().size)
            val expected = backupRoundTripFixture(workoutCount, bodyCount, photoRecordCount, assets, dense)
            assertEquals(workoutCount * 30, expected.history.sumOf { workout -> workout.exercises.sumOf { it.sets.size } })
            assertEquals(imageCount, expected.photoReferences().size)
            assertEquals(photoRecordCount * 2, expected.progressPhotos.sumOf { it.photos.size })
            assertEquals(bodyCount, expected.scaleWeights.size)
            assertEquals(bodyCount, expected.bodyMeasurements.size)
            assertTrue("The calendar fixture includes leap day", expected.scaleWeights.any { it.date == LocalDate.of(2016, 2, 29) })
            assertTrue("Photo identities must be shared across records", expected.progressPhotos.flatMap { it.photos.values }.size > imageCount)

            val backup = File(root, "export.json")
            backup.outputStream().buffered().use { sourcePhotos.export(expected, it) }
            assertTrue(backup.length() > 0)
            // Destroy the entire source store, not merely its metadata or selected records. The
            // golden files are independent oracles; the destination never receives their paths.
            source.close()
            assertFalse(source.root.exists())

            restoreIntoEmptyStore(backup, destination, expected, assets, abandonPreparation = dense)
            if (secondHop) {
                val reopenedContext = destination.context()
                val reopenedData = WorkoutStore(reopenedContext).load()
                assertDataEquals("Before second export", expected, reopenedData)
                val secondBackup = File(root, "reexport.json")
                secondBackup.outputStream().buffered().use {
                    ProgressPhotoStore(reopenedContext).export(reopenedData, it)
                }
                // A second independent destination also proves re-export includes all original
                // assets, rather than relying on anything retained from the first preparation.
                destination.close()
                assertFalse(destination.root.exists())
                restoreIntoEmptyStore(secondBackup, nextDestination, expected, assets, abandonPreparation = false)
            }
            Log.i(
                TAG,
                "history=$workoutCount historySets=${workoutCount * 30} extraSets=120 " +
                    "weights=$bodyCount measurements=$bodyCount " +
                    "measurementValues=${expected.bodyMeasurements.sumOf { it.centimeters.size }} " +
                    "photoRecords=$photoRecordCount references=${photoRecordCount * 2} " +
                    "uniqueImages=$imageCount large1024x1024Png=$largeImageCount " +
                    "originalBytes=${assets.sumOf { it.original.length() }} backupBytes=${backup.length()} " +
                    "firstDate=${expected.scaleWeights.first().date} lastDate=${expected.scaleWeights.last().date}",
            )
        } finally {
            try {
                source.close()
            } finally {
                try {
                    destination.close()
                } finally {
                    try {
                        nextDestination.close()
                    } finally {
                        check(root.deleteRecursively()) { "Could not remove isolated backup fixtures" }
                    }
                }
            }
        }
    }

    private fun restoreIntoEmptyStore(
        backup: File,
        sandbox: BackupRoundTripSandbox,
        expected: AppData,
        assets: List<BackupRoundTripAsset>,
        abandonPreparation: Boolean,
    ) {
        assertTrue("Destination has no persisted files", sandbox.root.walkTopDown().none { it.isFile })
        val context = sandbox.context()
        assertTrue(context.getSharedPreferences("open_factor", Context.MODE_PRIVATE).all.isEmpty())
        assertTrue(context.getSharedPreferences("open_factor_recovery", Context.MODE_PRIVATE).all.isEmpty())
        val store = WorkoutStore(context)
        assertDataEquals("Destination really starts empty", AppData(), store.load())
        val photos = ProgressPhotoStore(context)
        assertTrue(assets.none { photos.file(it.reference).exists() })
        if (abandonPreparation) {
            backup.inputStream().buffered().use { input ->
                photos.prepare(input).use { prepared ->
                    assertDataEquals("Abandoned preparation decodes the complete fixture", expected, prepared.data)
                    assertTrue("Preparation alone must not install originals", assets.none { photos.file(it.reference).exists() })
                    assertDataEquals("Preparation alone must not save metadata", AppData(), store.load())
                }
            }
            assertStagingEmpty(context)
            assertTrue("Closing an uninstalled preparation leaves no originals", assets.none { photos.file(it.reference).exists() })
        }
        backup.inputStream().buffered().use { input ->
            photos.prepare(input).use { prepared ->
                assertNotSame(expected, prepared.data)
                assertDataEquals("Prepared backup", expected, prepared.data)
                assertTrue("Fresh destination still has no installed originals", assets.none { photos.file(it.reference).exists() })
                prepared.install()
                // Same foundation/order used by WorkoutViewModel.restore, without notifications
                // or default-gym enrichment. The fixture already has valid gyms.
                store.save(prepared.data)
            }
        }
        assertStagingEmpty(context)
        assertOriginals(photos, assets)

        // New ContextWrapper and new store instances: this must read preferences plus the durable
        // history archive, not the previous WorkoutStore's in-memory archive/identity caches.
        val reopenedContext = sandbox.context()
        val reopened = WorkoutStore(reopenedContext)
        val actual = reopened.load()
        assertNotSame(expected, actual)
        assertDataEquals("Reopened persistent store", expected, actual)
        assertNull("A normal round trip must not enter storage recovery", reopened.recovery())
        assertFalse(reopened.hasRecoveryPayloads())
        val reopenedPhotos = ProgressPhotoStore(reopenedContext)
        reopenedPhotos.requireFiles(actual)
        assertOriginals(reopenedPhotos, assets)
        assertEquals(
            "The empty destination contains exactly the referenced originals, once per checksum",
            expected.photoReferences(),
            File(reopenedContext.noBackupFilesDir, "progress-photos").listFiles().orEmpty().map { it.name }.toSet(),
        )
        assertTrue(
            "Nonempty history must actually reach the persistent history archive",
            File(reopenedContext.filesDir, "workout-history").walkTopDown().any { it.isFile && it.extension == "json" },
        )
    }

    private fun assertDataEquals(message: String, expected: AppData, actual: AppData) {
        assertEquals("$message: workout count", expected.history.size, actual.history.size)
        assertEquals("$message: weight count", expected.scaleWeights.size, actual.scaleWeights.size)
        assertEquals("$message: measurement count", expected.bodyMeasurements.size, actual.bodyMeasurements.size)
        assertEquals("$message: photo records", expected.progressPhotos, actual.progressPhotos)
        // Do not dump 60,000 sets into instrumentation output on failure. This is structural
        // equality of ALL AppData fields, not a count/sample-based substitute.
        val lost = AppData::class.java.declaredFields.filter { !java.lang.reflect.Modifier.isStatic(it.modifiers) }.onEach { it.isAccessible = true }
            .filter { it.get(expected) != it.get(actual) }.map { "${it.name}: ${it.get(expected).toString().take(1500)}\nbecame ${it.get(actual).toString().take(1500)}" }
        assertTrue("$message: complete AppData structural equality\n$lost", expected == actual)
    }

    private fun assertOriginals(store: ProgressPhotoStore, assets: List<BackupRoundTripAsset>) {
        assets.forEach { asset ->
            val restored = store.file(asset.reference)
            assertTrue("Missing original ${asset.reference}", restored.isFile)
            assertEquals("Original byte length ${asset.reference}", asset.original.length(), restored.length())
            assertEquals("Restored SHA-256 ${asset.reference}", asset.reference, sha256Hex(restored))
            // Bounded by one image pair, never all image bytes or the full JSON backup at once.
            assertArrayEquals("Every original byte ${asset.reference}", asset.original.readBytes(), restored.readBytes())
        }
    }

    private fun assertStagingEmpty(context: Context) {
        assertTrue("Prepared staging directories must be removed on close", File(context.noBackupFilesDir, "photo-restore").listFiles().orEmpty().isEmpty())
    }

    companion object {
        private const val TAG = "BackupRoundTripStress"
    }
}
