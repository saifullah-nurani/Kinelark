@file:androidx.annotation.OptIn(UnstableApi::class)

package io.github.saifullah.nurani.kinelark.ffmpeg

import android.app.ActivityManager
import android.content.Context
import android.os.Handler
import android.os.SystemClock
import android.view.Surface
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.TraceUtil
import androidx.media3.common.util.UnstableApi
import androidx.media3.decoder.CryptoConfig
import androidx.media3.decoder.DecoderInputBuffer
import androidx.media3.decoder.VideoDecoderOutputBuffer
import androidx.media3.exoplayer.RendererCapabilities
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.mediacodec.MediaCodecUtil
import androidx.media3.exoplayer.source.SampleStream
import androidx.media3.exoplayer.video.DecoderVideoRenderer
import androidx.media3.exoplayer.video.VideoRendererEventListener

/**
 * Shows the video that [FfmpegVideoDecoder] decodes.
 *
 * @param phoneDecoders The decoders that come first when they can play a video, or null when FFmpeg comes first.
 */
internal class FfmpegVideoRenderer(
    private val context: Context,
    private val phoneDecoders: MediaCodecSelector?,
    allowedJoiningTimeMs: Long,
    eventHandler: Handler,
    eventListener: VideoRendererEventListener,
    maxDroppedFramesToNotify: Int,
) : DecoderVideoRenderer(allowedJoiningTimeMs, eventHandler, eventListener, maxDroppedFramesToNotify) {

    /** The surface that [output] draws on. */
    private var surface: Surface? = null
    private var output = 0L
    private var hasSurface = false
    private var hiddenSinceMs = SystemClock.elapsedRealtime()

    /** Whether the video goes on without decoding. */
    private var isSkipping = false
    private var skippedToUs = C.TIME_UNSET
    private val noFrame = DecoderInputBuffer.newNoDataInstance()
    private var decoder: FfmpegVideoDecoder? = null

    /** A few old phones only have OpenGL ES 2. */
    private val canDraw: Boolean by lazy {
        val activities = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        activities.deviceConfigurationInfo.reqGlEsVersion >= 0x30000
    }

    override fun getName() = "FfmpegVideoRenderer"

    override fun supportsFormat(format: Format): Int {
        val type = format.sampleMimeType
        return RendererCapabilities.create(
            when {
                type == null || !MimeTypes.isVideo(type) || !canDraw || FfmpegLibrary.codecName(format) == null -> C.FORMAT_UNSUPPORTED_TYPE
                format.cryptoType != C.CRYPTO_TYPE_NONE -> C.FORMAT_UNSUPPORTED_DRM
                // ExoPlayer takes the best answer, and the first of them when some are the same.
                isForThePhone(format) -> C.FORMAT_EXCEEDS_CAPABILITIES
                !FfmpegLibrary.supports(format) -> C.FORMAT_UNSUPPORTED_TYPE
                else -> C.FORMAT_HANDLED
            },
            ADAPTIVE_NOT_SEAMLESS,
            TUNNELING_NOT_SUPPORTED,
        )
    }

    /**
     * Whether a decoder of the phone knows this kind of video in this size.
     *
     * It may promise fewer frames per second than the video has, or a lower level. It still is the faster one.
     */
    private fun isForThePhone(format: Format): Boolean {
        if (phoneDecoders == null) return false
        val decoders = try {
            MediaCodecUtil.getDecoderInfosSoftMatch(phoneDecoders, format, false, false)
        } catch (_: MediaCodecUtil.DecoderQueryException) {
            return false
        }
        val hasSize = format.width > 0 && format.height > 0
        return decoders.any {
            it.isFormatFunctionallySupported(context, format) &&
                (!hasSize || it.isVideoSizeAndRateSupported(format.width, format.height, Format.NO_VALUE.toDouble()))
        }
    }

    override fun createDecoder(format: Format, cryptoConfig: CryptoConfig?): FfmpegVideoDecoder {
        TraceUtil.beginSection("createFfmpegVideoDecoder")
        try {
            return FfmpegVideoDecoder(format).also { decoder = it }
        } finally {
            TraceUtil.endSection()
        }
    }

    override fun render(positionUs: Long, elapsedRealtimeUs: Long) {
        isSkipping = !hasSurface && (isSkipping || canStopDecoding())
        // The end always goes through a decoder, because only super can finish the video.
        val isAtEnd = hasReadStreamToEnd() && isCurrentStreamFinal
        if (isSkipping && !isAtEnd) skip(positionUs) else super.render(positionUs, elapsedRealtimeUs)
    }

    /**
     * Without a surface nobody sees the video, for example while the app plays in the background. Decoding it would only
     * cost battery.
     *
     * It still goes on for a moment, because most surfaces are soon back: the app may only turn the screen. And it stops at
     * a key frame, because that is where another decoder can start.
     */
    private fun canStopDecoding(): Boolean =
        state == STATE_STARTED && SystemClock.elapsedRealtime() - hiddenSinceMs > HIDDEN_MS &&
            peek() == C.RESULT_BUFFER_READ && noFrame.isKeyFrame

    /** The source waits at the last key frame before [positionUs], so the picture is back soon after the surface. */
    private fun skip(positionUs: Long) {
        onProcessedOutputBuffer(positionUs) // This tells super when the next video of a playlist begins.
        releaseDecoder()
        skipSource(positionUs)
        skippedToUs = positionUs
        peek()
        // The player only goes on to the next video when this one was really read to its end.
        if (noFrame.isEndOfStream) readSource(formatHolder, noFrame, SampleStream.FLAG_OMIT_SAMPLE_DATA)
    }

    /** Looks at the next frame of the source without taking it. */
    private fun peek(): Int {
        val holder = formatHolder
        noFrame.clear()
        val result = readSource(holder, noFrame, SampleStream.FLAG_PEEK or SampleStream.FLAG_OMIT_SAMPLE_DATA)
        if (result == C.RESULT_FORMAT_READ) onInputFormatChanged(holder)
        return result
    }

    override fun onPositionReset(positionUs: Long, joining: Boolean, sampleStreamIsResetToKeyFrame: Boolean) {
        skippedToUs = C.TIME_UNSET
        super.onPositionReset(positionUs, joining, sampleStreamIsResetToKeyFrame)
    }

    /** Every new decoder comes here first. After a while without a surface it starts at an old frame that nobody should see. */
    override fun setDecoderOutputMode(outputMode: Int) {
        if (skippedToUs != C.TIME_UNSET) decoder?.setOutputStartTimeUs(maxOf(skippedToUs, lastResetPositionUs))
    }

    override fun releaseDecoder() {
        super.releaseDecoder()
        decoder = null
    }

    override fun renderOutputBufferToSurface(outputBuffer: VideoDecoderOutputBuffer, surface: Surface) {
        try {
            if (output == 0L || this.surface !== surface) {
                releaseOutput()
                output = Native.createOutput(surface)
                this.surface = surface
            }
            val quarters = (outputBuffer.format?.rotationDegrees ?: 0) / 90
            // Another player may still have the surface, or the app is about to take it away. The next frame tries again.
            if (output != 0L && !Native.draw(output, outputBuffer.decoderPrivate, quarters)) releaseOutput()
        } finally {
            outputBuffer.release()
        }
    }

    override fun handleMessage(messageType: Int, message: Any?) {
        if (messageType == MSG_SET_VIDEO_OUTPUT) {
            if (hasSurface && message !is Surface) hiddenSinceMs = SystemClock.elapsedRealtime()
            hasSurface = message is Surface
            if (message !== surface) releaseOutput()
        }
        super.handleMessage(messageType, message)
    }

    override fun onDisabled() {
        // The next video may need a decoder of the phone, and only one can hold the surface.
        releaseOutput()
        super.onDisabled()
    }

    private fun releaseOutput() {
        if (output != 0L) Native.destroyOutput(output)
        output = 0
        surface = null
    }

    private companion object {
        const val HIDDEN_MS = 3_000
    }
}
