@file:androidx.annotation.OptIn(UnstableApi::class)

package io.github.saifullah.nurani.kinelark

import android.content.Context
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

public actual object KinelarkCache {

    private const val DEFAULT_MAX_BYTES = 256L * 1024 * 1024
    private var cache: SimpleCache? = null

    /** Only one cache may use the folder at a time, so all players share this one. */
    @Synchronized
    internal fun open(context: Context, maxBytes: Long): SimpleCache = cache ?: SimpleCache(
        File(context.cacheDir, "kinelark"),
        LeastRecentlyUsedCacheEvictor(maxBytes),
        StandaloneDatabaseProvider(context),
    ).also { cache = it }

    public actual suspend fun sizeBytes(): Long = withContext(Dispatchers.IO) {
        open(Kinelark.applicationContext, DEFAULT_MAX_BYTES).cacheSpace
    }

    public actual suspend fun clear(): Unit = withContext(Dispatchers.IO) {
        val cache = open(Kinelark.applicationContext, DEFAULT_MAX_BYTES)
        cache.keys.toList().forEach(cache::removeResource)
    }
}
