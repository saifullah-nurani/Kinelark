@file:OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)

package io.github.saifullah.nurani.kinelark.internal

import io.github.saifullah.nurani.kinelark.DrmConfig
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import platform.AVFoundation.AVContentKeyRecipientProtocol
import platform.AVFoundation.AVContentKeyRequest
import platform.AVFoundation.AVContentKeyResponse
import platform.AVFoundation.AVContentKeySession
import platform.AVFoundation.AVContentKeySessionDelegateProtocol
import platform.AVFoundation.AVContentKeySystemFairPlayStreaming
import platform.AVFoundation.AVURLAsset
import platform.AVFoundation.addContentKeyRecipient
import platform.Foundation.NSData
import platform.Foundation.NSError
import platform.Foundation.NSLocalizedDescriptionKey
import platform.darwin.NSObject
import platform.darwin.dispatch_get_main_queue
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Answers the key requests of one FairPlay stream. Must stay referenced while the stream plays. */
internal class FairPlaySession(asset: AVURLAsset, private val config: DrmConfig.FairPlay) :
    NSObject(), AVContentKeySessionDelegateProtocol {

    private val scope = CoroutineScope(Dispatchers.Main)
    private var certificate: ByteArray? = null
    private val session = AVContentKeySession.contentKeySessionWithKeySystem(AVContentKeySystemFairPlayStreaming)

    init {
        session.setDelegate(this, queue = dispatch_get_main_queue())
        // AVURLAsset gets this protocol from a category, which Kotlin cannot see.
        session.addContentKeyRecipient(asset as AVContentKeyRecipientProtocol)
    }

    override fun contentKeySession(session: AVContentKeySession, didProvideContentKeyRequest: AVContentKeyRequest) {
        val request = didProvideContentKeyRequest
        scope.launch {
            try {
                val contentId = config.contentId ?: request.identifier.toString().substringAfter("skd://")
                val certificate = certificate ?: fetch(config.certificateUrl, config.headers).also { certificate = it }
                val spc = request.makeSpc(certificate.toNSData(), contentId.encodeToByteArray().toNSData())
                val ckc = config.requestLicense?.invoke(spc, contentId) ?: fetch(config.licenseUrl, config.headers, body = spc)
                request.processContentKeyResponse(
                    AVContentKeyResponse.contentKeyResponseWithFairPlayStreamingKeyResponseData(ckc.toNSData()),
                )
            } catch (e: Exception) {
                val info = mapOf<Any?, Any?>(NSLocalizedDescriptionKey to "FairPlay licence failed: ${e.message}")
                request.processContentKeyResponseError(NSError.errorWithDomain(FAIRPLAY_ERROR_DOMAIN, 1, info))
            }
        }
    }

    private suspend fun AVContentKeyRequest.makeSpc(certificate: NSData, contentId: NSData): ByteArray =
        suspendCancellableCoroutine { continuation ->
            makeStreamingContentKeyRequestDataForApp(certificate, contentIdentifier = contentId, options = null) { data, error ->
                if (data != null) {
                    continuation.resume(data.toByteArray())
                } else {
                    continuation.resumeWithException(HttpException(error?.localizedDescription ?: "No key request data"))
                }
            }
        }
}

internal const val FAIRPLAY_ERROR_DOMAIN = "KinelarkFairPlay"
