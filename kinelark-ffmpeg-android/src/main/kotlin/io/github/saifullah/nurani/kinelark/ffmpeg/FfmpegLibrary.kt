@file:androidx.annotation.OptIn(UnstableApi::class)

package io.github.saifullah.nurani.kinelark.ffmpeg

import android.util.Log
import android.view.Surface
import androidx.media3.common.Format
import androidx.media3.common.MediaLibraryInfo
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer

/** Tells what the FFmpeg decoders can do. */
public object FfmpegLibrary {

    init {
        MediaLibraryInfo.registerModule("kinelark.ffmpeg")
    }

    private val isLoaded: Boolean by lazy {
        try {
            System.loadLibrary("kinelark_ffmpeg")
            true
        } catch (e: UnsatisfiedLinkError) {
            Log.w("KinelarkFfmpeg", "No FFmpeg for this phone", e)
            false
        }
    }

    /** False when the app does not contain the native library for the CPU of this phone. */
    @JvmStatic
    public fun isAvailable(): Boolean = isLoaded

    /** The version of FFmpeg, or null when it is not [available][isAvailable]. */
    @JvmStatic
    public fun version(): String? = if (isLoaded) Native.version() else null

    /** Whether FFmpeg decodes a type like [MimeTypes.VIDEO_H265] or [MimeTypes.AUDIO_DTS]. */
    @JvmStatic
    public fun supports(mimeType: String): Boolean = hasCodec(codecName(mimeType))

    internal fun supports(format: Format): Boolean = hasCodec(codecName(format))

    /** Most videos need no FFmpeg, so it only loads for those that do. */
    private fun hasCodec(name: String?) = name != null && isLoaded && Native.hasDecoder(name)

    internal fun codecName(format: Format): String? = when (val type = format.sampleMimeType) {
        null -> null
        MimeTypes.VIDEO_DOLBY_VISION -> dolbyVisionCodecName(format.codecs)
        else -> codecName(type)
    }

    /**
     * Most kinds of Dolby Vision contain a normal picture, and FFmpeg ignores the rest. The number after the first dot
     * tells the kind. In kind 5 even the colors are special, so it would look green and pink.
     */
    private fun dolbyVisionCodecName(codecs: String?): String? {
        val (name, kind) = codecs?.split('.').orEmpty().takeIf { it.size > 1 } ?: return null
        return when (kind.toIntOrNull()) {
            4, 7, 8 -> if (name.startsWith("dvh")) "hevc" else null
            9 -> if (name.startsWith("dva")) "h264" else null
            else -> null
        }
    }

    private fun codecName(mimeType: String): String? = when (mimeType) {
        MimeTypes.VIDEO_H265 -> "hevc"
        MimeTypes.VIDEO_H264 -> "h264"
        MimeTypes.VIDEO_VP9 -> "vp9"
        MimeTypes.VIDEO_MP4V -> "mpeg4"
        MimeTypes.VIDEO_MPEG2 -> "mpeg2video"
        MimeTypes.VIDEO_MPEG -> "mpeg1video"
        MimeTypes.VIDEO_H263 -> "h263"
        MimeTypes.VIDEO_VC1 -> "vc1"
        MimeTypes.AUDIO_AC3 -> "ac3"
        MimeTypes.AUDIO_E_AC3, MimeTypes.AUDIO_E_AC3_JOC -> "eac3"
        MimeTypes.AUDIO_TRUEHD -> "truehd"
        MimeTypes.AUDIO_DTS, MimeTypes.AUDIO_DTS_HD -> "dca"
        MimeTypes.AUDIO_MPEG_L1 -> "mp1float"
        MimeTypes.AUDIO_MPEG_L2 -> "mp2float"
        MimeTypes.AUDIO_ALAC -> "alac"
        else -> null
    }
}

/** The functions of kinelark_ffmpeg.c. Only call them when [FfmpegLibrary.isAvailable]. */
internal object Native {

    const val OK = 0
    const val AGAIN = -1
    const val END = -2
    const val BAD_DATA = -3

    external fun version(): String
    external fun hasDecoder(name: String): Boolean
    external fun open(name: String, extra: ByteArray?, threads: Int, channels: Int, sampleRate: Int): Long
    external fun setColors(decoder: Long, space: Int, transfer: Int, range: Int)
    external fun send(decoder: Long, data: ByteBuffer?, size: Int, timeUs: Long): Int
    external fun receiveFrame(decoder: Long, out: LongArray): Int
    external fun freeFrame(frame: Long)
    external fun receiveSound(decoder: Long): Int
    external fun copySound(decoder: Long, out: ByteBuffer, offset: Int): Boolean
    external fun channels(decoder: Long): Int
    external fun sampleRate(decoder: Long): Int
    external fun flush(decoder: Long)
    external fun close(decoder: Long)
    external fun createOutput(surface: Surface): Long
    external fun draw(output: Long, frame: Long, quarters: Int): Boolean
    external fun destroyOutput(output: Long)
}
