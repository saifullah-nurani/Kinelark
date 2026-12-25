@file:androidx.annotation.OptIn(UnstableApi::class)

package io.github.saifullah.nurani.kinelark.ffmpeg

import android.os.Process
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.decoder.Decoder
import androidx.media3.decoder.DecoderException
import androidx.media3.decoder.DecoderInputBuffer
import androidx.media3.decoder.VideoDecoderOutputBuffer
import java.util.concurrent.Executor
import kotlin.math.roundToInt

/** FFmpeg failed to decode a video or a sound. */
@UnstableApi
public class FfmpegException internal constructor(message: String, cause: Throwable? = null) : DecoderException(message, cause)

/**
 * Decodes on a thread of its own.
 *
 * It does not use the SimpleDecoder of Media3, because that expects one frame for each input. FFmpeg works on several
 * frames at once: the first ones come late and the last ones only after the end.
 */
internal class FfmpegVideoDecoder(private val format: Format) : Decoder<DecoderInputBuffer, VideoDecoderOutputBuffer, FfmpegException> {

    @Suppress("PLATFORM_CLASS_MAPPED_TO_KOTLIN") // Only this one has wait() and notifyAll().
    private val lock = Object()

    // All of these need the lock.
    private val freeInputs = ArrayDeque<DecoderInputBuffer>()
    private val queuedInputs = ArrayDeque<DecoderInputBuffer>()
    private val outputs = ArrayDeque<VideoDecoderOutputBuffer>()

    /** Frames that the renderer has. It forgets one of them when it releases the decoder, so [release] frees them. */
    private val lentOutputs = ArrayList<VideoDecoderOutputBuffer>()
    private var dequeuedInput: DecoderInputBuffer? = null
    private var freeFrames = if (format.width * format.height > FULL_HD) MAX_BIG_FRAMES else MAX_FRAMES
    private var startTimeUs = C.TIME_UNSET
    private var skippedFrames = 0
    private var mustFlush = false
    private var isReleased = false
    private var error: FfmpegException? = null
    private var callback: Pair<Decoder.Callback, Executor>? = null

    /** A phone that was held upright turns the video instead of the picture. The renderer turns it back. */
    private val isSideways = format.rotationDegrees % 180 != 0

    // Only the thread uses these.
    private val clock = FrameClock()

    /** Inputs in a row that FFmpeg could not read. */
    private var badInputs = 0

    private val codec = checkNotNull(FfmpegLibrary.codecName(format))
    private val decoder: Long
    private val thread = Thread(::run, "Kinelark:Ffmpeg")

    init {
        repeat(INPUTS) {
            // They grow when a frame needs more.
            val size = if (format.maxInputSize in 1..INPUT_SIZE) format.maxInputSize else INPUT_SIZE
            freeInputs += DecoderInputBuffer(DecoderInputBuffer.BUFFER_REPLACEMENT_MODE_DIRECT).apply { ensureSpaceForWrite(size) }
        }
        decoder = withNormalPriority { Native.open(codec, format.codecConfig(), threadCount(), 0, 0) }
        if (decoder == 0L) throw FfmpegException("FFmpeg could not start its $codec decoder")
        format.colorInfo?.let { Native.setColors(decoder, it.colorSpace, it.colorTransfer, it.colorRange) }
        try {
            thread.start()
        } catch (e: OutOfMemoryError) {
            Native.close(decoder)
            throw e
        }
    }

    override fun getName() = "ffmpeg${FfmpegLibrary.version()}-$codec"

    override fun setCallback(callback: Decoder.Callback, executor: Executor): Unit = synchronized(lock) {
        this.callback = callback to executor
    }

    override fun setOutputStartTimeUs(outputStartTimeUs: Long): Unit = synchronized(lock) { startTimeUs = outputStartTimeUs }

    override fun dequeueInputBuffer(): DecoderInputBuffer? = synchronized(lock) {
        error?.let { throw it }
        check(dequeuedInput == null)
        freeInputs.removeFirstOrNull().also { dequeuedInput = it }
    }

    override fun queueInputBuffer(inputBuffer: DecoderInputBuffer): Unit = synchronized(lock) {
        error?.let { throw it }
        require(inputBuffer === dequeuedInput)
        dequeuedInput = null
        queuedInputs += inputBuffer
        lock.notifyAll()
    }

    override fun dequeueOutputBuffer(): VideoDecoderOutputBuffer? = synchronized(lock) {
        error?.let { throw it }
        outputs.removeFirstOrNull()?.also { if (!it.isEndOfStream) lentOutputs += it }
    }

    override fun flush(): Unit = synchronized(lock) {
        mustFlush = true
        skippedFrames = 0
        dequeuedInput?.let(::recycle)
        dequeuedInput = null
        queuedInputs.forEach(::recycle)
        queuedInputs.clear()
        freeOutputs()
        lock.notifyAll()
    }

    override fun release() {
        synchronized(lock) {
            isReleased = true
            freeOutputs()
            lentOutputs.forEach(::free)
            lentOutputs.clear()
            lock.notifyAll()
        }
        try {
            thread.join()
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt() // The thread still ends by itself.
        }
    }

    private fun recycle(input: DecoderInputBuffer) {
        input.clear()
        freeInputs += input
    }

    private fun freeOutputs() {
        for (output in outputs) if (!output.isEndOfStream) free(output)
        outputs.clear()
    }

    private fun free(output: VideoDecoderOutputBuffer) {
        Native.freeFrame(output.decoderPrivate)
        output.decoderPrivate = 0
        freeFrames++
    }

    private fun run() {
        try {
            while (true) {
                val input = synchronized(lock) {
                    while (!isReleased && !mustFlush && queuedInputs.isEmpty()) lock.wait()
                    if (isReleased) return
                    if (mustFlush) {
                        mustFlush = false
                        null
                    } else {
                        queuedInputs.removeFirst()
                    }
                }
                if (input == null) {
                    reset()
                    continue
                }
                decode(input)
                synchronized(lock) { recycle(input) }
                notify { it.onInputBufferAvailable() }
            }
        } catch (e: FfmpegException) {
            fail(e)
        } catch (e: RuntimeException) {
            fail(FfmpegException("FFmpeg failed", e))
        } catch (e: OutOfMemoryError) {
            fail(FfmpegException("No memory for this video", e))
        } finally {
            Native.close(decoder)
        }
    }

    private fun reset() {
        Native.flush(decoder)
        clock.reset()
    }

    private fun decode(input: DecoderInputBuffer) {
        val isEnd = input.isEndOfStream
        val data = if (isEnd) null else checkNotNull(input.data)
        do {
            val result = Native.send(decoder, data, data?.limit() ?: 0, input.timeUs)
            if (result < Native.BAD_DATA) throw FfmpegException("FFmpeg could not read the video")
            if (result == Native.BAD_DATA) onBadInput()
            if (result == Native.OK && !isEnd) clock.onInput(input.timeUs)
            if (!receiveFrames()) return
        } while (result == Native.AGAIN)
        if (isEnd) {
            reset() // Otherwise it takes nothing more, for example when the video repeats.
            val end = VideoDecoderOutputBuffer(::releaseOutput).apply { addFlag(C.BUFFER_FLAG_END_OF_STREAM) }
            synchronized(lock) { if (!mustFlush) outputs += end }
            notify { it.onOutputBufferAvailable() }
        }
    }

    /** One damaged place only costs a few frames. A video that never recovers should not stay black forever. */
    private fun onBadInput() {
        if (++badInputs > MAX_BAD_INPUTS) throw FfmpegException("The video is damaged")
    }

    /** Takes all frames that are ready. Returns false when a flush or the release makes them useless. */
    private fun receiveFrames(): Boolean {
        val frame = LongArray(6)
        while (true) {
            synchronized(lock) {
                while (freeFrames == 0 && !isReleased && !mustFlush) lock.wait()
                if (isReleased || mustFlush) return false
            }
            when (val result = Native.receiveFrame(decoder, frame)) {
                Native.OK -> badInputs = 0
                Native.AGAIN, Native.END -> return true
                Native.BAD_DATA -> {
                    onBadInput()
                    continue
                }
                else -> throw FfmpegException("FFmpeg could not decode the video ($result)")
            }
            val (handle, inputTimeUs, width, height, widthInVideo) = frame
            val timeUs = clock.timeOf(inputTimeUs, isShownEarly = frame[5] != 0L)
            // Media3 does not read the shape of the pixels in videos with old codecs.
            val useVideo = format.pixelWidthHeightRatio == 1f && codec !in MODERN_CODECS
            val shownWidth = if (useVideo) widthInVideo.toInt() else (width * format.pixelWidthHeightRatio).roundToInt()
            val isNew = synchronized(lock) {
                val isTooEarly = startTimeUs != C.TIME_UNSET && timeUs < startTimeUs
                if (isReleased || mustFlush || isTooEarly) {
                    if (isTooEarly) skippedFrames++
                    Native.freeFrame(handle)
                    return@synchronized false
                }
                val output = VideoDecoderOutputBuffer(::releaseOutput)
                output.init(timeUs, C.VIDEO_OUTPUT_MODE_SURFACE_YUV, null)
                if (isSideways) output.initForPrivateFrame(height.toInt(), shownWidth) else output.initForPrivateFrame(shownWidth, height.toInt())
                output.format = format
                output.decoderPrivate = handle
                output.skippedOutputBufferCount = skippedFrames
                outputs += output
                skippedFrames = 0
                freeFrames--
                true
            }
            if (isNew) notify { it.onOutputBufferAvailable() }
        }
    }

    private fun releaseOutput(output: VideoDecoderOutputBuffer): Unit = synchronized(lock) {
        if (!lentOutputs.remove(output)) return
        free(output)
        lock.notifyAll()
    }

    private fun fail(e: FfmpegException) {
        synchronized(lock) { error = e }
        notify { it.onOutputBufferAvailable() }
    }

    private fun notify(event: (Decoder.Callback) -> Unit) {
        val (callback, executor) = synchronized(lock) { callback } ?: return
        executor.execute { event(callback) }
    }

    private companion object {
        const val INPUTS = 8
        const val INPUT_SIZE = 512 * 1024

        /** Frames that wait for their time on the screen. One of 1080p with 10 bits has 6 MB. */
        const val MAX_FRAMES = 6

        /** One of 4K has 25 MB. */
        const val MAX_BIG_FRAMES = 3
        const val FULL_HD = 1920 * 1088
        const val MAX_BAD_INPUTS = 250
        val MODERN_CODECS = setOf("hevc", "h264", "vp9")

        fun threadCount() = Runtime.getRuntime().availableProcessors().coerceIn(1, 8)

        /** FFmpeg gives its threads the priority of the caller. ExoPlayer has that of sound, which would slow down the whole phone. */
        inline fun <T> withNormalPriority(block: () -> T): T {
            val priority = Process.getThreadPriority(Process.myTid())
            Process.setThreadPriority(Process.THREAD_PRIORITY_DEFAULT)
            try {
                return block()
            } finally {
                Process.setThreadPriority(priority)
            }
        }
    }
}

/**
 * Tells when a frame is due.
 *
 * AVI and some MPEG files only know when a frame is decoded. That is not the order on the screen: a B-frame comes before
 * others that were decoded first. The times of such files never go back, although those of the B-frames should. FFmpeg
 * gives the frames in the right order, so then each of them takes the next of these times.
 */
internal class FrameClock {

    /** The times of the inputs without a frame. Null when the file has the right times. */
    private var waiting: ArrayDeque<Long>? = ArrayDeque()

    fun onInput(timeUs: Long) {
        val times = waiting ?: return
        if (times.isNotEmpty() && timeUs < times.last()) waiting = null else times += timeUs
    }

    /** @param isShownEarly Whether it is a B-frame. All others only follow when everything decoded before them was shown. */
    fun timeOf(inputTimeUs: Long, isShownEarly: Boolean): Long {
        val times = waiting ?: return inputTimeUs
        // An input can stay without a frame, for example when it is damaged.
        if (!isShownEarly) while (times.isNotEmpty() && times.first() < inputTimeUs) times.removeFirst()
        return times.removeFirstOrNull() ?: inputTimeUs
    }

    /** What it learned about the file stays true after a jump to another place. */
    fun reset() {
        waiting?.clear()
    }
}

/** The setup data of a codec, in the form that FFmpeg expects. */
internal fun Format.codecConfig(): ByteArray? {
    if (initializationData.isEmpty()) return null
    val data = initializationData.fold(ByteArray(0), ByteArray::plus)
    if (sampleMimeType != MimeTypes.AUDIO_ALAC) return data
    // FFmpeg wants the whole "alac" box of an MP4 file.
    val size = data.size + 12
    return byteArrayOf(0, 0, (size shr 8).toByte(), size.toByte()) + "alac".toByteArray() + ByteArray(4) + data
}
