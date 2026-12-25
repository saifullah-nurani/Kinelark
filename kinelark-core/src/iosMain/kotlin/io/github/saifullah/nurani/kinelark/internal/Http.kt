@file:OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)

package io.github.saifullah.nurani.kinelark.internal

import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.allocArrayOf
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.usePinned
import kotlinx.coroutines.suspendCancellableCoroutine
import platform.Foundation.NSData
import platform.Foundation.NSHTTPURLResponse
import platform.Foundation.NSMutableURLRequest
import platform.Foundation.NSString
import platform.Foundation.NSURL
import platform.Foundation.NSURLSession
import platform.Foundation.create
import platform.Foundation.dataTaskWithRequest
import platform.Foundation.dataWithContentsOfURL
import platform.Foundation.setHTTPBody
import platform.Foundation.setHTTPMethod
import platform.Foundation.setValue
import platform.Foundation.stringByAddingPercentEncodingWithAllowedCharacters
import platform.Foundation.NSCharacterSet
import platform.Foundation.URLQueryAllowedCharacterSet
import platform.posix.memcpy
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

internal class HttpException(message: String) : Exception(message)

/** Accepts plain file paths next to URLs, and URLs with characters that should have been encoded. */
internal fun String.toNSURL(): NSURL? {
    if (startsWith("/")) return NSURL.fileURLWithPath(this)
    NSURL.URLWithString(this)?.let { return it }
    val encoded = NSString.create(string = this)
        .stringByAddingPercentEncodingWithAllowedCharacters(NSCharacterSet.URLQueryAllowedCharacterSet)
    return encoded?.let { NSURL.URLWithString(it) }
}

/** Reads a whole file or web address. A [body] turns the request into a POST. */
internal suspend fun fetch(uri: String, headers: Map<String, String>, body: ByteArray? = null): ByteArray {
    val url = uri.toNSURL() ?: throw HttpException("Not a valid address: $uri")
    if (url.isFileURL()) {
        return NSData.dataWithContentsOfURL(url)?.toByteArray() ?: throw HttpException("Cannot read $uri")
    }
    return suspendCancellableCoroutine { continuation ->
        val request = NSMutableURLRequest(uRL = url)
        headers.forEach { (name, value) -> request.setValue(value, forHTTPHeaderField = name) }
        if (body != null) {
            request.setHTTPMethod("POST")
            request.setHTTPBody(body.toNSData())
        }
        val task = NSURLSession.sharedSession.dataTaskWithRequest(request) { data, response, error ->
            val status = (response as? NSHTTPURLResponse)?.statusCode ?: 200L
            when {
                error != null -> continuation.resumeWithException(HttpException(error.localizedDescription))
                status !in 200L..299L -> continuation.resumeWithException(HttpException("HTTP $status for $uri"))
                else -> continuation.resume(data?.toByteArray() ?: ByteArray(0))
            }
        }
        continuation.invokeOnCancellation { task.cancel() }
        task.resume()
    }
}

/** The status the server gives for [uri], or null when it cannot be reached. */
internal suspend fun httpStatus(uri: String, headers: Map<String, String>): Int? {
    val url = uri.toNSURL() ?: return null
    return suspendCancellableCoroutine { continuation ->
        val request = NSMutableURLRequest(uRL = url)
        headers.forEach { (name, value) -> request.setValue(value, forHTTPHeaderField = name) }
        request.setValue("bytes=0-1", forHTTPHeaderField = "Range")
        val task = NSURLSession.sharedSession.dataTaskWithRequest(request) { _, response, _ ->
            continuation.resume((response as? NSHTTPURLResponse)?.statusCode?.toInt())
        }
        continuation.invokeOnCancellation { task.cancel() }
        task.resume()
    }
}

internal fun NSData.toByteArray(): ByteArray {
    val size = length.toInt()
    if (size == 0) return ByteArray(0)
    return ByteArray(size).apply { usePinned { memcpy(it.addressOf(0), bytes, length) } }
}

internal fun ByteArray.toNSData(): NSData = memScoped {
    NSData.create(bytes = allocArrayOf(this@toNSData), length = size.toULong())
}
