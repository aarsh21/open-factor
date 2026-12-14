package org.openfactor.app

import android.content.ContextWrapper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.ByteArrayOutputStream
import java.io.File
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ProgressPhotoStagingSweepTest {
    @Test fun constructionSweepsStaleStagingAndImportTemporariesButNotThisProcessesInFlightRestore() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val root = File(context.cacheDir, "photo-staging-test-${newId()}").apply { check(mkdirs()) }
        val isolated = object : ContextWrapper(context) {
            override fun getNoBackupFilesDir() = root
        }
        try {
            val first = ProgressPhotoStore(isolated)
            val staging = File(root, "photo-restore")
            val photos = File(root, "progress-photos")
            // Left behind by a process that died mid-restore or mid-attach.
            val staleRestore = File(staging, "stale-restore").apply { check(mkdirs()) }
            File(staleRestore, "a".repeat(64)).writeText("partial photo")
            val staleImport = File(photos, "import-123456.tmp").apply { writeText("partial import") }
            val kept = File(photos, "b".repeat(64)).apply { writeText("stored original") }
            val backup = ByteArrayOutputStream().also { first.export(AppData(), it) }.toByteArray()
            first.prepare(backup.inputStream()).use { pending ->
                val inFlight = staging.listFiles()!!.single { it != staleRestore }
                ProgressPhotoStore(isolated)
                assertFalse(staleRestore.exists())
                assertFalse(staleImport.exists())
                assertTrue(kept.isFile)
                assertTrue("A restore awaiting confirmation keeps its staging", inFlight.isDirectory)
                pending.install()
            }
            assertTrue(staging.listFiles()!!.isEmpty())
        } finally { root.deleteRecursively() }
    }
}
