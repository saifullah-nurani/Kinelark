@file:androidx.annotation.OptIn(UnstableApi::class)

package io.github.saifullah.nurani.kinelark.ffmpeg

import android.os.Handler
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import androidx.media3.decoder.CryptoConfig
import androidx.media3.decoder.DecoderInputBuffer
import androidx.media3.decoder.SimpleDecoder
import androidx.media3.decoder.SimpleDecoderOutputBuffer
import androidx.media3.exoplayer.audio.AudioRendererEventListener
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DecoderAudioRenderer
import java.nio.ByteBuffer

/** Plays the sound that [FfmpegAudioDecoder] decodes. */
internal class FfmpegAudioRenderer(
    eventHandler: Handler,
    eventListener: AudioRendererEventListener,
    audioSink: AudioSink,
) : DecoderAudioRenderer<FfmpegAudioDecoder>(eventHandler, eventListener, audioSink) {

    override fun getName() = "FfmpegAudioRenderer"

    override fun supportsFormatInternal(format: Format): Int {
        val type = checkNotNull(format.sampleMimeType)
        return when {
            !MimeTypes.isAudio(type) || !FfmpegLibrary.supports(format) -> C.FORMAT_UNSUPPORTED_TYPE
            !sinkSupportsFormat(pcm(format.channelCount, format.sampleRate)) -> C.FORMAT_UNSUPPORTED_SUBTYPE
            format.cryptoType != C.CRYPTO_TYPE_NONE -> C.FORMAT_UNSUPPORTED_DRM
            else -> C.FORMAT_HANDLED
        }
    }

    override fun createDecoder(format: Format, cryptoConfig: CryptoConfig?) = FfmpegAudioDecoder(format)

    override fun getOutputFormat(decoder: FfmpegAudioDecoder): Format = pcm(decoder.channels, decoder.sampleRate)

    private fun pcm(channels: Int, sampleRate: Int) = Util.getPcmFormat(
        C.ENCODING_PCM_16BIT,
        if (channels > 0) channels else 2,
        if (sampleRate > 0) sampleRate else 48_000,
    )
}

internal class FfmpegAudioDecoder(format: Format) :
    SimpleDecoder<DecoderInputBuffer, SimpleDecoderOutputBuffer, FfmpegException>(arrayOfNulls(16), arrayOfNulls(16)) {

    private val codec = checkNotNull(FfmpegLibrary.codecName(format))
    private var decoder = Native.open(codec, format.codecConfig(), 1, format.channelCount, format.sampleRate)

    /** Inputs in a row that FFmpeg could not read. */
    private var badInputs = 0

    /** The first decoded sound sets these two. They never change after that, not even when the sound in the file does. */
    @Volatile
    var channels = format.channelCount
        private set

    @Volatile
    var sampleRate = format.sampleRate
        private set

    init {
        if (decoder == 0L) {
            release() // The thread already runs.
            throw FfmpegException("FFmpeg could not start its $codec decoder")
        }
        setInitialInputBufferSize(if (format.maxInputSize > 0) format.maxInputSize else 16 * 1024)
    }

    override fun getName() = "ffmpeg${FfmpegLibrary.version()}-$codec"

    override fun createInputBuffer() = DecoderInputBuffer(DecoderInputBuffer.BUFFER_REPLACEMENT_MODE_DIRECT)

    override fun createOutputBuffer() = SimpleDecoderOutputBuffer(::releaseOutputBuffer)

    override fun createUnexpectedDecodeException(error: Throwable) = FfmpegException("FFmpeg failed", error)

    override fun decode(inputBuffer: DecoderInputBuffer, outputBuffer: SimpleDecoderOutputBuffer, reset: Boolean): FfmpegException? {
        if (reset) Native.flush(decoder)
        val data = checkNotNull(inputBuffer.data)
        var out: ByteBuffer = outputBuffer.init(inputBuffer.timeUs, OUTPUT_SIZE)
        var size = 0
        val sent = Native.send(decoder, data, data.limit(), inputBuffer.timeUs)
        var received = 0
        while (received >= 0) {
            received = Native.receiveSound(decoder)
            if (received <= 0) continue
            if (out.capacity() < size + received) out = outputBuffer.grow(size + received)
            check(Native.copySound(decoder, out, size))
            size += received
        }
        val result = minOf(sent, received)
        if (result < Native.BAD_DATA) return FfmpegException("FFmpeg could not decode the sound")
        if (size == 0) {
            // One damaged place is only silent. Without any sound the player would wait forever, because it follows the sound.
            if (result == Native.BAD_DATA && ++badInputs > MAX_BAD_INPUTS) return FfmpegException("The sound is damaged")
            outputBuffer.shouldBeSkipped = true
            return null
        }
        badInputs = 0
        channels = Native.channels(decoder)
        sampleRate = Native.sampleRate(decoder)
        out.position(0)
        out.limit(size)
        return null
    }

    override fun release() {
        super.release()
        if (decoder != 0L) Native.close(decoder)
        decoder = 0
    }

    private companion object {
        /** Enough for most packets. The buffer grows for the others. */
        const val OUTPUT_SIZE = 32 * 1024
        const val MAX_BAD_INPUTS = 500
    }
}
