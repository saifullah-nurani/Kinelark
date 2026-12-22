@file:OptIn(ExperimentalForeignApi::class)

package io.github.saifullah.nurani.kinelark.internal

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.ObjCSignatureOverride
import platform.AVFoundation.AVAssetResourceLoader
import platform.AVFoundation.AVAssetResourceLoaderDelegateProtocol
import platform.AVFoundation.AVAssetResourceLoadingRequest
import platform.AVFoundation.AVURLAsset
import platform.AVFoundation.resourceLoader
import platform.Foundation.NSData
import platform.Foundation.NSError
import platform.Foundation.NSHTTPURLResponse
import platform.Foundation.NSLocalizedDescriptionKey
import platform.Foundation.NSMakeRange
import platform.Foundation.NSMutableURLRequest
import platform.Foundation.NSOperationQueue
import platform.Foundation.NSURL
import platform.Foundation.NSURLErrorCancelled
import platform.Foundation.NSURLErrorDomain
import platform.Foundation.NSURLRequestReloadIgnoringLocalCacheData
import platform.Foundation.NSURLResponse
import platform.Foundation.NSURLSession
import platform.Foundation.NSURLSessionConfiguration
import platform.Foundation.NSURLSessionDataDelegateProtocol
import platform.Foundation.NSURLSessionDataTask
import platform.Foundation.NSURLSessionResponseAllow
import platform.Foundation.NSURLSessionResponseCancel
import platform.Foundation.NSURLSessionResponseDisposition
import platform.Foundation.NSURLSessionTask
import platform.Foundation.setValue
import platform.Foundation.subdataWithRange
import platform.UniformTypeIdentifiers.UTType
import platform.UniformTypeIdentifiers.UTTypeMPEG4Movie
import platform.darwin.NSObject
import platform.darwin.dispatch_async

/**
 * Feeds AVPlayer from [DiskCache] and downloads only what is missing.
 *
 * AVPlayer handles normal web addresses by itself and only asks a delegate about schemes it does not
 * know, so the asset must be made with [disguiseForCaching]. The delegate must stay referenced while it is used.
 */
internal class CachingLoader(
    private val url: NSURL,
    private val headers: Map<String, String>,
    private val maxBytes: Long,
) : NSObject(), AVAssetResourceLoaderDelegateProtocol, NSURLSessionDataDelegateProtocol {

    /** One question from AVPlayer, answered in several steps. */
    private class Job(val request: AVAssetResourceLoadingRequest) {
        var task: NSURLSessionDataTask? = null

        /** Position in the file of the next byte from [task]. */
        var networkOffset = 0L
        var receivedFromTask = false
    }

    private val queue = DiskCache.queue
    private var entry: DiskCache.Entry? = null
    private var isClosed = false
    private val jobs = mutableListOf<Job>()

    private val session = NSURLSession.sessionWithConfiguration(
        NSURLSessionConfiguration.ephemeralSessionConfiguration.apply {
            requestCachePolicy = NSURLRequestReloadIgnoringLocalCacheData
        },
        delegate = this,
        delegateQueue = NSOperationQueue().apply { underlyingQueue = queue },
    )

    fun attachTo(asset: AVURLAsset) = asset.resourceLoader.setDelegate(this, queue = queue)

    fun close() = dispatch_async(queue) {
        if (isClosed) return@dispatch_async
        isClosed = true
        session.invalidateAndCancel()
        jobs.clear()
        entry?.let(DiskCache::close)
        entry = null
    }

    // region Questions from AVPlayer

    @ObjCSignatureOverride
    override fun resourceLoader(
        resourceLoader: AVAssetResourceLoader,
        shouldWaitForLoadingOfRequestedResource: AVAssetResourceLoadingRequest,
    ): Boolean {
        if (isClosed) return false
        if (entry == null) entry = DiskCache.open(url.absoluteString.orEmpty(), maxBytes)
        val job = Job(shouldWaitForLoadingOfRequestedResource)
        jobs += job
        continueJob(job)
        return true
    }

    @ObjCSignatureOverride
    override fun resourceLoader(resourceLoader: AVAssetResourceLoader, didCancelLoadingRequest: AVAssetResourceLoadingRequest) {
        val job = jobs.firstOrNull { it.request === didCancelLoadingRequest || it.request.isEqual(didCancelLoadingRequest) } ?: return
        jobs -= job
        job.task?.cancel()
    }

    /** Sends the next piece from the disk, or starts a download for the next missing part. */
    private fun continueJob(job: Job) {
        val entry = entry ?: return
        if (isClosed || job !in jobs) return
        val length = entry.length
        if (length != null) describe(job, entry)

        val data = job.request.dataRequest
        if (data == null) {
            if (length != null) finish(job) else download(job, 0, 2)
            return
        }
        val offset = data.currentOffset
        val wantedEnd = if (data.requestsAllDataToEndOfResource) Long.MAX_VALUE else data.requestedOffset + data.requestedLength
        val end = minOf(wantedEnd, length ?: Long.MAX_VALUE)
        if (offset >= end) {
            finish(job)
            return
        }
        val storedEnd = entry.ranges.endAt(offset)
        if (length != null && storedEnd != null) {
            val piece = entry.read(offset, minOf(storedEnd, end, offset + PIECE_BYTES) - offset)
            if (piece != null) {
                data.respondWithData(piece)
                // Other questions get their turn between the pieces.
                dispatch_async(queue) { continueJob(job) }
                return
            }
            // The file is gone although the list says otherwise.
            entry.ranges.clear()
        }
        download(job, offset, minOf(end, entry.ranges.nextStart(offset) ?: Long.MAX_VALUE))
    }

    private fun describe(job: Job, entry: DiskCache.Entry) {
        val info = job.request.contentInformationRequest ?: return
        info.contentLength = entry.length ?: return
        info.byteRangeAccessSupported = true
        info.contentType = videoType(entry.contentType)
    }

    private fun videoType(mimeType: String?): String {
        val fromServer = mimeType?.takeIf { it.startsWith("video/") || it.startsWith("audio/") }
            ?.let { UTType.typeWithMIMEType(it) }
        val fromName = url.pathExtension?.takeIf { it.isNotEmpty() }?.let { UTType.typeWithFilenameExtension(it) }
        return (fromServer ?: fromName ?: UTTypeMPEG4Movie).identifier
    }

    private fun finish(job: Job, error: NSError? = null) {
        jobs -= job
        job.task?.cancel()
        if (error == null) job.request.finishLoading() else job.request.finishLoadingWithError(error)
    }

    // endregion

    // region Downloads

    private fun download(job: Job, start: Long, end: Long) {
        val request = NSMutableURLRequest(uRL = url)
        headers.forEach { (name, value) -> request.setValue(value, forHTTPHeaderField = name) }
        request.setValue("bytes=$start-${if (end == Long.MAX_VALUE) "" else (end - 1).toString()}", forHTTPHeaderField = "Range")
        job.networkOffset = start
        job.receivedFromTask = false
        job.task = session.dataTaskWithRequest(request).also { it.resume() }
    }

    override fun URLSession(
        session: NSURLSession,
        dataTask: NSURLSessionDataTask,
        didReceiveResponse: NSURLResponse,
        completionHandler: (NSURLSessionResponseDisposition) -> Unit,
    ) {
        val job = jobs.firstOrNull { it.task == dataTask }
        val response = didReceiveResponse as? NSHTTPURLResponse
        val entry = entry
        if (job == null || response == null || entry == null) {
            completionHandler(NSURLSessionResponseCancel)
            return
        }
        val status = response.statusCode.toInt()
        if (status !in 200..299) {
            completionHandler(NSURLSessionResponseCancel)
            finish(job, NSError.errorWithDomain(HTTP_ERROR_DOMAIN, status.toLong(), mapOf<Any?, Any?>(NSLocalizedDescriptionKey to "HTTP $status")))
            return
        }
        // A server without range support answers 200 and starts at the first byte.
        val total = if (status == 206) {
            response.valueForHTTPHeaderField("Content-Range")?.substringAfterLast('/')?.toLongOrNull()
        } else {
            job.networkOffset = 0
            response.expectedContentLength.takeIf { it > 0 }
        }
        if (total == null) {
            completionHandler(NSURLSessionResponseCancel)
            finish(job, NSError.errorWithDomain(NSURLErrorDomain, -1011, null))
            return
        }
        entry.describe(total, response.MIMEType)
        describe(job, entry)
        completionHandler(NSURLSessionResponseAllow)
    }

    override fun URLSession(session: NSURLSession, dataTask: NSURLSessionDataTask, didReceiveData: NSData) {
        val job = jobs.firstOrNull { it.task == dataTask } ?: return
        val size = didReceiveData.length.toLong()
        entry?.write(job.networkOffset, didReceiveData)
        val start = job.networkOffset
        job.networkOffset += size
        job.receivedFromTask = true

        val data = job.request.dataRequest ?: return
        val wantedEnd = if (data.requestsAllDataToEndOfResource) Long.MAX_VALUE else data.requestedOffset + data.requestedLength
        val from = maxOf(data.currentOffset, start)
        val to = minOf(wantedEnd, job.networkOffset)
        if (from in start until to) {
            data.respondWithData(
                if (from == start && to == job.networkOffset) {
                    didReceiveData
                } else {
                    didReceiveData.subdataWithRange(NSMakeRange((from - start).toULong(), (to - from).toULong()))
                },
            )
        }
        if (data.currentOffset >= wantedEnd) finish(job)
    }

    override fun URLSession(session: NSURLSession, task: NSURLSessionTask, didCompleteWithError: NSError?) {
        entry?.save()
        val job = jobs.firstOrNull { it.task == task } ?: return
        job.task = null
        when {
            didCompleteWithError == null && job.receivedFromTask -> continueJob(job)
            didCompleteWithError?.code == NSURLErrorCancelled -> Unit
            else -> finish(job, didCompleteWithError ?: NSError.errorWithDomain(NSURLErrorDomain, -1005, null))
        }
    }

    // endregion
}

private const val PIECE_BYTES = 256L * 1024
private const val SCHEME_PREFIX = "kinelark-"

/** Errors in this domain have the HTTP status as their code. */
internal const val HTTP_ERROR_DOMAIN = "KinelarkHttp"

/** Gives [url] a scheme that AVPlayer does not know, so it asks the [CachingLoader]. */
internal fun disguiseForCaching(url: NSURL): NSURL? = url.absoluteString?.let { NSURL.URLWithString(SCHEME_PREFIX + it) }
