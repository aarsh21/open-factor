package org.openfactor.app

import androidx.media3.common.util.UnstableApi
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID

@androidx.annotation.OptIn(UnstableApi::class)
@RunWith(AndroidJUnit4::class)
class ExerciseVideoCacheTest {
    @Test fun preloadingNeverOverwritesPlaybackOrClaimsAWholeClip() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val directory = File(context.cacheDir, "prefetch-test-${UUID.randomUUID()}")
        val cache = ExerciseVideoCache.newCache(context, directory, GUIDE_PREFIX_BYTES * 2L)
        val bytes = ByteArray(GUIDE_PREFIX_BYTES) { 42 }
        try {
            val reading = cache.startReadWrite("busy", 0, bytes.size.toLong())
            try {
                storeGuidePrefix(cache, "busy", bytes)
                assertEquals(0L, cache.cacheSpace)
            } finally { cache.releaseHoleSpan(reading) }
            assertEquals(ExerciseVideoCache.LocalBytes.NONE, ExerciseVideoCache.localBytes(cache, "guide"))
            storeGuidePrefix(cache, "guide", bytes)
            assertEquals(ExerciseVideoCache.LocalBytes.PARTIAL, ExerciseVideoCache.localBytes(cache, "guide"))
            storeGuidePrefix(cache, "guide", ByteArray(GUIDE_PREFIX_BYTES))
            assertEquals(bytes.size.toLong(), cache.cacheSpace)
            assertFalse(cache.isCached("guide", 0, bytes.size + 1L))
            assertArrayEquals(bytes, checkNotNull(cache.getCachedSpans("guide").single().file).readBytes())
            val metadata = androidx.media3.datasource.cache.ContentMetadataMutations()
            androidx.media3.datasource.cache.ContentMetadataMutations.setContentLength(metadata, bytes.size.toLong())
            cache.applyContentMetadataMutations("guide", metadata)
            assertEquals(ExerciseVideoCache.LocalBytes.COMPLETE, ExerciseVideoCache.localBytes(cache, "guide"))
        } finally {
            cache.release()
            directory.deleteRecursively()
        }
    }

    @Test
    fun streamingCacheEvictsOldClipsWithinItsByteBudget() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val directory = File(context.cacheDir, "video-cache-test-${UUID.randomUUID()}")
        val limit = 64L * 1024L
        val chunk = 32 * 1024
        val cache = ExerciseVideoCache.newCache(context, directory, limit)
        try {
            repeat(4) { index ->
                val key = "test-clip-$index"
                val hole = cache.startReadWrite(key, 0, chunk.toLong())
                try {
                    val target = cache.startFile(key, 0, chunk.toLong())
                    target.writeBytes(ByteArray(chunk) { index.toByte() })
                    cache.commitFile(target, chunk.toLong())
                } finally { cache.releaseHoleSpan(hole) }
                assertTrue("Cache exceeded its budget", cache.cacheSpace <= limit)
            }
            assertFalse(cache.isCached("test-clip-0", 0, chunk.toLong()))
            assertTrue(cache.isCached("test-clip-3", 0, chunk.toLong()))
            assertEquals(128L * 1024L * 1024L, ExerciseVideoCache.MAX_BYTES)
        } finally {
            cache.release()
            directory.deleteRecursively()
        }
    }
}
