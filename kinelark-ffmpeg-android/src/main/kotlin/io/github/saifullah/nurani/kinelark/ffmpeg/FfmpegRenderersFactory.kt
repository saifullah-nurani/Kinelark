@file:androidx.annotation.OptIn(UnstableApi::class)

package io.github.saifullah.nurani.kinelark.ffmpeg

import android.content.Context
import android.os.Handler
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.audio.AudioRendererEventListener
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.video.VideoRendererEventListener

/**
 * The renderers of ExoPlayer, with FFmpeg for everything that the phone cannot decode.
 *
 * Kinelark uses this class by itself when the app contains it. Your own ExoPlayer takes it like this:
 *
 * ```kotlin
 * val player = ExoPlayer.Builder(context, FfmpegRenderersFactory(context)).build()
 * ```
 *
 * The decoders of the phone always come first, because they are faster and need less battery. Call
 * [setExtensionRendererMode] with [EXTENSION_RENDERER_MODE_PREFER] to use FFmpeg whenever it can, or with
 * [EXTENSION_RENDERER_MODE_OFF] to never use it.
 */
@UnstableApi
public open class FfmpegRenderersFactory(context: Context) : DefaultRenderersFactory(context) {

    init {
        setExtensionRendererMode(EXTENSION_RENDERER_MODE_ON)
        setEnableDecoderFallback(true)
    }

    override fun buildVideoRenderers(
        context: Context,
        extensionRendererMode: Int,
        mediaCodecSelector: MediaCodecSelector,
        enableDecoderFallback: Boolean,
        eventHandler: Handler,
        eventListener: VideoRendererEventListener,
        allowedVideoJoiningTimeMs: Long,
        out: ArrayList<Renderer>,
    ) {
        val start = out.size
        super.buildVideoRenderers(
            context, extensionRendererMode, mediaCodecSelector, enableDecoderFallback, eventHandler, eventListener,
            allowedVideoJoiningTimeMs, out,
        )
        out.addFfmpeg(extensionRendererMode, start) {
            FfmpegVideoRenderer(
                context, mediaCodecSelector.takeIf { extensionRendererMode != EXTENSION_RENDERER_MODE_PREFER },
                allowedVideoJoiningTimeMs, eventHandler, eventListener, MAX_DROPPED_VIDEO_FRAME_COUNT_TO_NOTIFY,
            )
        }
    }

    override fun buildAudioRenderers(
        context: Context,
        extensionRendererMode: Int,
        mediaCodecSelector: MediaCodecSelector,
        enableDecoderFallback: Boolean,
        audioSink: AudioSink,
        eventHandler: Handler,
        eventListener: AudioRendererEventListener,
        out: ArrayList<Renderer>,
    ) {
        val start = out.size
        super.buildAudioRenderers(
            context, extensionRendererMode, mediaCodecSelector, enableDecoderFallback, audioSink, eventHandler, eventListener, out,
        )
        out.addFfmpeg(extensionRendererMode, start) { FfmpegAudioRenderer(eventHandler, eventListener, audioSink) }
    }

    private inline fun ArrayList<Renderer>.addFfmpeg(mode: Int, start: Int, create: () -> Renderer) {
        if (mode == EXTENSION_RENDERER_MODE_OFF) return
        // ExoPlayer takes the first of all renderers that can play a track.
        add(if (mode == EXTENSION_RENDERER_MODE_PREFER) start else size, create())
    }
}
