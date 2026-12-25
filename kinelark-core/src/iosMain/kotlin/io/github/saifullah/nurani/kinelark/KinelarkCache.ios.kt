package io.github.saifullah.nurani.kinelark

import io.github.saifullah.nurani.kinelark.internal.DiskCache
import kotlinx.coroutines.suspendCancellableCoroutine
import platform.darwin.dispatch_async
import kotlin.coroutines.resume

public actual object KinelarkCache {

    public actual suspend fun sizeBytes(): Long = onCacheQueue(DiskCache::sizeBytes)

    public actual suspend fun clear(): Unit = onCacheQueue(DiskCache::clear)

    private suspend fun <T> onCacheQueue(block: () -> T): T = suspendCancellableCoroutine { continuation ->
        dispatch_async(DiskCache.queue) { continuation.resume(block()) }
    }
}
