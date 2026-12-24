package org.openfactor.app

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.ContentMetadata
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import java.io.File

/** Visible guide playback opens a data source. The least-used bytes are evicted at 128 MiB. */
@UnstableApi
object ExerciseVideoCache {
    const val MAX_BYTES = 128L * 1024L * 1024L
    @Volatile private var instance: SimpleCache? = null

    @Synchronized
    internal fun cache(context: Context): SimpleCache = instance ?: newCache(
        context, File(context.applicationContext.cacheDir, "exercise-stream-cache-v1"), MAX_BYTES,
    ).also { instance = it }

    internal fun newCache(context: Context, directory: File, maxBytes: Long): SimpleCache = SimpleCache(
        directory, LeastRecentlyUsedCacheEvictor(maxBytes), StandaloneDatabaseProvider(context.applicationContext),
    )

    internal enum class LocalBytes { NONE, PARTIAL, COMPLETE }

    internal fun localBytes(cache: SimpleCache, key: String): LocalBytes {
        val length = ContentMetadata.getContentLength(cache.getContentMetadata(key))
        return when {
            length > 0 && cache.isCached(key, 0, length) -> LocalBytes.COMPLETE
            cache.getCachedSpans(key).isEmpty() -> LocalBytes.NONE
            else -> LocalBytes.PARTIAL
        }
    }

    /** Bundled, or every byte already in the stream cache. Call off the main thread. */
    fun isAvailableOffline(context: Context, location: ExerciseVideoLocation): Boolean = location.bundled ||
        runCatching { localBytes(cache(context), location.cacheKey) == LocalBytes.COMPLETE }.getOrDefault(false)

    /** False when offline or the active network is metered (or its state is unknown). */
    fun onUnmeteredNetwork(context: Context): Boolean = runCatching {
        val connectivity = context.getSystemService(ConnectivityManager::class.java) ?: return false
        val capabilities = connectivity.getNetworkCapabilities(connectivity.activeNetwork) ?: return false
        capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) ||
            (android.os.Build.VERSION.SDK_INT >= 30 &&
                capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_TEMPORARILY_NOT_METERED))
    }.getOrDefault(false)

    fun dataSourceFactory(context: Context, location: ExerciseVideoLocation): DataSource.Factory {
        if (location.bundled) return DefaultDataSource.Factory(context.applicationContext)
        val upstream = DefaultHttpDataSource.Factory()
            .setUserAgent("OpenFactor/${BuildConfig.VERSION_NAME}")
            .setConnectTimeoutMs(15_000).setReadTimeoutMs(15_000)
            .setAllowCrossProtocolRedirects(false)
        // Removed/full cache storage must not prevent otherwise playable streaming.
        return runCatching<DataSource.Factory> {
            CacheDataSource.Factory().setCache(cache(context))
                .setUpstreamDataSourceFactory(DefaultDataSource.Factory(context.applicationContext, upstream))
                .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
        }.getOrElse { DefaultDataSource.Factory(context.applicationContext, upstream) }
    }
}
