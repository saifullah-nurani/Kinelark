@file:OptIn(ExperimentalForeignApi::class)

package io.github.saifullah.nurani.kinelark.compose.internal

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.toComposeImageBitmap
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.jetbrains.skia.FilterMipmap
import org.jetbrains.skia.FilterMode
import org.jetbrains.skia.Image
import org.jetbrains.skia.MipmapMode
import org.jetbrains.skia.Paint
import org.jetbrains.skia.Rect
import org.jetbrains.skia.Surface
import platform.Foundation.NSData
import platform.Foundation.NSHTTPURLResponse
import platform.Foundation.NSURL
import platform.Foundation.NSURLSession
import platform.Foundation.dataTaskWithURL
import platform.posix.memcpy
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.roundToInt

private val Loader = ImageLoader { uri, maxSizePx ->
    val data = read(uri)
    withContext(Dispatchers.Default) { Image.makeFromEncoded(data.toByteArray()).limitedTo(maxSizePx).toComposeImageBitmap() }
}

@Composable
internal actual fun rememberImageLoader(): ImageLoader = Loader

/** The shorter side gets at most [maxSizePx], because covers are cropped to a square. */
private fun Image.limitedTo(maxSizePx: Int): Image {
    val scale = maxSizePx.toFloat() / minOf(width, height)
    if (scale >= 1f) return this
    val target = Rect.makeWH((width * scale).roundToInt().toFloat(), (height * scale).roundToInt().toFloat())
    val surface = Surface.makeRasterN32Premul(target.width.toInt(), target.height.toInt())
    val whole = Rect.makeWH(width.toFloat(), height.toFloat())
    surface.canvas.drawImageRect(this, whole, target, FilterMipmap(FilterMode.LINEAR, MipmapMode.LINEAR), Paint(), strict = true)
    return surface.makeImageSnapshot()
}

/** Works for web addresses and files. The session of the system keeps its own cache. */
private suspend fun read(uri: String): NSData = suspendCancellableCoroutine { continuation ->
    val url = if (uri.startsWith("/")) NSURL.fileURLWithPath(uri) else NSURL.URLWithString(uri)
    if (url == null) {
        continuation.resumeWithException(IllegalArgumentException("Not a valid address: $uri"))
        return@suspendCancellableCoroutine
    }
    val task = NSURLSession.sharedSession.dataTaskWithURL(url) { data, response, error ->
        val status = (response as? NSHTTPURLResponse)?.statusCode ?: 200L
        if (data == null || status !in 200L..299L) {
            continuation.resumeWithException(IllegalStateException(error?.localizedDescription ?: "HTTP $status for $uri"))
        } else {
            continuation.resume(data)
        }
    }
    continuation.invokeOnCancellation { task.cancel() }
    task.resume()
}

private fun NSData.toByteArray(): ByteArray {
    val size = length.toInt()
    if (size == 0) return ByteArray(0)
    return ByteArray(size).apply { usePinned { memcpy(it.addressOf(0), bytes, length) } }
}
