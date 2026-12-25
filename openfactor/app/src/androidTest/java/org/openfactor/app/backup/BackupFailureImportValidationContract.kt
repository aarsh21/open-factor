package org.openfactor.app

import android.graphics.Color
import android.util.JsonReader
import android.util.JsonWriter
import java.io.IOException
import java.io.StringReader
import java.io.StringWriter
import java.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

/** Rejection coverage keeps every prior preference, record, and original photo byte intact. */
abstract class BackupFailureImportValidationContract {

    @Test fun missingCorruptAndUnreferencedPhotoAssetsRejectWithoutTouchingPriorData() = withBackupFailureFixture { f ->
        f.seed()
        val backup = f.backup().toString(Charsets.UTF_8)
        val first = f.vm.data.value.photoReferences().sorted().first()
        val variants: List<(JSONObject) -> Unit> = listOf(
            { it.remove("photoAssets") },
            { it.getJSONObject("photoAssets").remove(first) },
            { it.getJSONObject("photoAssets").put(first, "%%%not-base64%%") },
            { it.getJSONObject("photoAssets").put(first, Base64.getEncoder().encodeToString(backupTestImage(Color.MAGENTA))) },
            { it.getJSONObject("photoAssets").put("../outside", "AA==") },
            { it.getJSONObject("photoAssets").put(first.uppercase(), "AA==") },
            { val bytes = backupTestImage(Color.MAGENTA); it.getJSONObject("photoAssets").put(backupHash(bytes), Base64.getEncoder().encodeToString(bytes)) },
            { it.put("photoAssets", JSONArray()) },
        )
        variants.forEach { mutation -> f.rejected(JSONObject(backup).apply(mutation).toString()) }
        // Matching checksums do not make arbitrary bytes (or a PNG header alone) valid images.
        listOf("not an image".toByteArray(), backupTestImage(Color.MAGENTA).copyOf(24)).forEach { bytes ->
            val reference = backupHash(bytes)
            val document = JSONObject(backup)
            document.getJSONArray("progressPhotos").getJSONObject(0).getJSONObject("photos").put("side", reference)
            document.getJSONObject("photoAssets").put(reference, Base64.getEncoder().encodeToString(bytes))
            f.rejected(document.toString())
        }
    }

    @Test fun truncatedBackupsRejectAndRemoveAlreadyVerifiedStages() = withBackupFailureFixture { f ->
        f.seed()
        val original = f.backup().toString(Charsets.UTF_8)
        // Put assets first so truncations near the tail have already written verified files.
        val assets = JSONObject(original).getJSONObject("photoAssets")
        val metadata = JSONObject(original).apply { remove("photoAssets") }.toString()
        val text = "{\"photoAssets\":$assets," + metadata.drop(1)
        val cuts = (listOf(0, 1, 7, text.length / 2, text.length - 1, text.length - 2) +
            text.indices.filter { text[it] == ',' }.takeLast(6)).distinct()
        cuts.forEach { cut -> f.rejected(text.take(cut)) }
    }

    @Test fun duplicateRootNestedAssetAndPhotoRecordFieldsAreRejected() = withBackupFailureFixture { f ->
        f.seed()
        val reference = f.vm.data.value.photoReferences().first()
        val encoded = Base64.getEncoder().encodeToString(f.store.file(reference).readBytes())
        val metadata = DataCodec.encode(f.vm.data.value, pretty = false)
        val duplicates = listOf(
            "{\"schemaVersion\":1,\"schemaVersion\":1}",
            "{\"schemaVersion\":1,\"preferences\":{\"displayName\":\"one\",\"displayName\":\"two\"}}",
            "{\"photoAssets\":{\"$reference\":\"$encoded\",\"$reference\":\"$encoded\"},\"schemaVersion\":1}",
            "{\"schemaVersion\":1,\"progressPhotos\":[{\"id\":\"p\",\"date\":\"2026-01-01\",\"photos\":{\"front\":\"$reference\",\"front\":\"$reference\"}}]}",
        )
        duplicates.forEach { f.rejected(it) }
        val duplicateRecords = JSONObject(metadata)
        val records = duplicateRecords.getJSONArray("progressPhotos")
        records.put(records.getJSONObject(0))
        f.rejected(duplicateRecords.toString())
    }

    @Test fun invalidVersionsContainersAndInternalSnapshotsCannotReplaceUserData() = withBackupFailureFixture { f ->
        f.seed()
        val mutations: List<(JSONObject) -> Unit> = listOf(
            { it.remove("schemaVersion") },
            { it.put("schemaVersion", 0) },
            { it.put("schemaVersion", 999_999) },
            { it.put("schemaVersion", JSONObject.NULL) },
            { it.put("schemaVersion", JSONObject()) },
            { it.put("storageHistory", "a".repeat(64)) },
            { it.put("storageHistory", JSONArray(listOf("a".repeat(64), "b".repeat(64)))) },
            { it.put("history", JSONObject()) },
            { it.put("active", "not a workout") },
            { it.getJSONObject("preferences").put("dashboard", JSONArray()) },
            { it.getJSONArray("progressPhotos").getJSONObject(0).put("date", "2026-02-30") },
        )
        val backup = f.backup().toString(Charsets.UTF_8)
        mutations.forEach { f.rejected(JSONObject(backup).apply(it).toString()) }
    }

    @Test fun fractionalSchemaVersionCannotSilentlyRestoreAnEmptyDataset() = withBackupFailureFixture { f ->
        f.seed()
        // Regression expectation: 1.5 is not schema version 1. If coerced with optInt(),
        // this otherwise empty document can replace every stored record and original photo.
        f.rejected("{\"schemaVersion\":1.5}")
    }

    @Test fun nonIntegerAndOverflowingVersionsRejectWithoutTouchingPriorData() = withBackupFailureFixture { f ->
        f.seed()
        listOf("1.0", "1e0", "\"1\"", "\"1.5\"", "true", "4294967297", "-4294967295").forEach { version ->
            f.rejected("{\"schemaVersion\":$version}")
        }
    }

    @Test fun trailingDataRejectsEvenAfterAllPhotosHaveBeenStaged() = withBackupFailureFixture { f ->
        f.seed()
        val text = f.backup().toString(Charsets.UTF_8)
        listOf("{}", "[]", "null", "garbage", "\u0000", "\n{\"schemaVersion\":1}").forEach { f.rejected(text + it) }
        // Legal whitespace is not confused with a second JSON document.
        f.store.prepare((text + " \r\n\t").byteInputStream()).use { assertEquals(f.vm.data.value, it.data) }
        f.assertNoStages()
    }

    @Test fun deepMetadataAndOversizedNumericTokensRejectAfterStagingPhotos() = withBackupFailureFixture { f ->
        f.seed()
        val assets = JSONObject(f.backup().toString(Charsets.UTF_8)).getJSONObject("photoAssets")
        val prefix = "{\"photoAssets\":$assets,\"schemaVersion\":1,\"unknown\":"
        val deep = prefix + "[".repeat(65) + "0" + "]".repeat(65) + "}"
        assertTrue(f.rejected(deep).message.orEmpty().contains("nesting is too deep"))
        val token = prefix + "1".repeat(1025) + "}"
        assertTrue(f.rejected(token).message.orEmpty().contains("token is too large"))
    }

    @Test fun oversizedSingleStringIsRejectedWithoutAllocatingALargeFixture() = withBackupFailureFixture { f ->
        f.seed()
        val input = RepeatedStringInput("{\"schemaVersion\":1,\"unknown\":\"", 28 * 1024 * 1024 + 1, "\"}")
        val failure = f.rejected(input, IllegalArgumentException::class.java)
        assertTrue(failure.message.orEmpty().contains("string is too large"))
        assertTrue("Preparation owns and closes its input", input.closed)
    }

    @Test fun metadataReaderAndWriterEnforceSmallNodeAndStringBudgets() {
        // Exercise the production guards with a small budget rather than allocating 64 MiB of nodes.
        listOf("[0,0,0,0,0,0,0,0,0]", "[\"${"x".repeat(513)}\"]").forEach { value ->
            JsonReader(StringReader(value)).use { reader ->
                assertThrows(IllegalArgumentException::class.java) { BackupMetadataReader(reader, maxBudget = 512).value() }
            }
        }
        listOf<Any>(JSONArray(List(9) { 0 }), "x".repeat(513)).forEach { value ->
            val writer = JsonWriter(StringWriter())
            writer.beginObject()
            assertThrows(IllegalArgumentException::class.java) { BackupMetadataWriter(writer, maxBudget = 512).field("value", value) }
            // An exhausted budget leaves an incomplete document. The in-memory writer owns no
            // resource, and close() would throw a second exception for that incomplete document.
        }
    }

    @Test fun providerReadFailuresPreserveAllPicturesAndPersistedRecords() = withBackupFailureFixture { f ->
        f.seed()
        val bytes = f.backup()
        listOf(0, bytes.size / 2, bytes.size - 1, bytes.size).distinct().forEach { failAt ->
            val input = FailingInput(bytes, failAt)
            f.rejected(input, IOException::class.java)
            assertTrue("Failed import must close its provider input", input.closed)
        }
    }
}
