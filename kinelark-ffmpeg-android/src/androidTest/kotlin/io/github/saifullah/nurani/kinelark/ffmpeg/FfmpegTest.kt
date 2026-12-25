@file:androidx.annotation.OptIn(UnstableApi::class)

package io.github.saifullah.nurani.kinelark.ffmpeg

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.PixelFormat
import android.media.Image
import android.media.ImageReader
import android.os.Debug
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.Process
import android.view.Surface
import android.view.SurfaceView
import android.view.TextureView
import android.view.View
import android.widget.FrameLayout
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.FileDataSource
import androidx.media3.decoder.Decoder
import androidx.media3.decoder.DecoderInputBuffer
import androidx.media3.decoder.DecoderOutputBuffer
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.RendererCapabilities
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.audio.AudioRendererEventListener
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.TeeAudioProcessor
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.exoplayer.video.VideoRendererEventListener
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.ExtractorsFactory
import androidx.media3.extractor.ForwardingExtractorOutput
import androidx.media3.extractor.TrackOutput
import androidx.media3.extractor.mkv.MatroskaExtractor
import androidx.media3.extractor.text.SubtitleParser
import androidx.test.platform.app.InstrumentationRegistry
import io.github.saifullah.nurani.kinelark.KinelarkPlayer
import io.github.saifullah.nurani.kinelark.PlaybackStatus
import io.github.saifullah.nurani.kinelark.VideoSource
import org.junit.After
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Collections
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.random.Random
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.fail

class FfmpegTest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val screen = Screen()
    private lateinit var player: ExoPlayer

    private lateinit var sound: Sound
    private val decoders = Collections.synchronizedList(mutableListOf<String>())
    private val frameTimes = Collections.synchronizedList(mutableListOf<Long>())

    @Volatile
    private var error: PlaybackException? = null

    @Volatile
    private var size = VideoSize.UNKNOWN

    @After
    fun close() {
        if (::player.isInitialized) onMain { player.release() }
        screen.close()
    }

    @Test
    fun theLibraryLoads() {
        assertTrue(FfmpegLibrary.isAvailable())
        assertEquals("8.1.4", FfmpegLibrary.version())
        val types = listOf(
            MimeTypes.VIDEO_H265, MimeTypes.VIDEO_H264, MimeTypes.VIDEO_VP9, MimeTypes.VIDEO_MP4V, MimeTypes.VIDEO_MPEG2, MimeTypes.VIDEO_MPEG,
            MimeTypes.VIDEO_H263, MimeTypes.VIDEO_VC1, MimeTypes.AUDIO_AC3, MimeTypes.AUDIO_E_AC3, MimeTypes.AUDIO_E_AC3_JOC, MimeTypes.AUDIO_TRUEHD,
            MimeTypes.AUDIO_DTS, MimeTypes.AUDIO_DTS_HD, MimeTypes.AUDIO_MPEG_L1, MimeTypes.AUDIO_MPEG_L2, MimeTypes.AUDIO_ALAC,
        )
        assertEquals(emptyList(), types.filterNot(FfmpegLibrary::supports))
        assertTrue(!FfmpegLibrary.supports(MimeTypes.VIDEO_AV1))
    }

    @Test
    fun showsEveryFrameOf10BitHevcInOrder() {
        start("hevc10.mkv")
        awaitEnd()
        assertEquals(listOf("ffmpeg8.1.4-hevc"), decoders)
        assertEquals((0 until 100).map { it * 40_000L }, frameTimes.toList())
        assertStripes()
        assertEquals(VideoSize(320, 180), size)
    }

    @Test
    fun colorsAreRightForEveryPixelFormat() {
        for (file in listOf("hevc8.mkv", "h264_10.mkv", "h264_444.mkv", "vp9_10.mkv", "mpeg4.mkv", "mpeg1.mp4", "h263.3gp")) {
            start(file)
            awaitEnd()
            assertTrue(decoders.single().startsWith("ffmpeg"), "$file $decoders")
            assertEquals(100, frameTimes.size, file)
            assertStripes(file)
        }
    }

    @Test
    fun widePixelsWidenTheVideo() {
        start("mpeg2_wide.mkv")
        awaitEnd()
        assertEquals(VideoSize(640, 180), size)
        assertStripes()
    }

    @Test
    fun theFileKnowsTheShapeOfModernVideosBest() {
        // The decoders of the phone do not look at the shape that the video itself names either. Here the two differ.
        start("shape.mkv")
        awaitEnd()
        assertEquals(VideoSize(320, 180), size)
    }

    @Test
    fun turnsVideosThatWereRecordedSideways() {
        val stripes = STRIPES
        for ((degrees, isReversed) in listOf(90 to false, 180 to true, 270 to true)) {
            start("rotated$degrees.mp4")
            awaitEnd()
            val isSideways = degrees != 180
            assertEquals(if (isSideways) VideoSize(180, 320) else VideoSize(320, 180), size, "$degrees degrees")
            (if (isReversed) stripes.reversed() else stripes).forEachIndexed { index, expected ->
                val place = 0.125f + 0.25f * index
                val actual = if (isSideways) screen.pixel(0.5f, place)!! else screen.pixel(place)!!
                assertTrue(isClose(expected, actual), "$degrees degrees, stripe $index: expected $expected, was $actual")
            }
        }
    }

    @Test
    fun tenBitColorsHaveNoSteps() {
        // The brightness and the blue part grow evenly from left to right.
        start("ramp.mkv")
        awaitEnd()
        val wrong = (0 until 320).mapNotNull { x ->
            val luma = (64 + 2.6 * x - 64) / 876
            val chroma = (64 + 5.6 * ((x + 0.5) / 2 - 0.5).coerceIn(0.0, 159.0) - 512) / 896
            val expected = listOf(luma, luma - 0.187324 * chroma, luma + 1.8556 * chroma).map { (it.coerceIn(0.0, 1.0) * 255).roundToInt() }
            val actual = screen.pixel((x + 0.5f) / 320)!!
            if (isClose(expected, actual, 2)) null else "$x: $actual instead of $expected"
        }
        assertEquals(emptyList(), wrong)
    }

    @Test
    fun hdrIsNotTooDarkOrTooBright() {
        for (file in listOf("hdr.mkv", "hlg.mkv")) {
            start(file)
            awaitEnd()
            val (red, green, blue) = assertNotNull(screen.pixel(0.5f))
            assertTrue(red in 195..225 && abs(red - green) < 8 && abs(red - blue) < 8, "white of $file became $red $green $blue")
        }
    }

    @Test
    fun wideFilmsHaveTheColorsOfHd() {
        start("film.mkv")
        awaitEnd()
        assertEquals(VideoSize(1280, 536), size)
        assertStripes()
    }

    @Test
    fun seeksToTheRightFrame() {
        start("hevc10.mkv", play = false)
        for (position in listOf(3_500L, 200L, 1_980L, 0L, 2_600L)) {
            frameTimes.clear()
            onMain { player.seekTo(position) }
            await("frame at $position") { frameTimes.isNotEmpty() }
            assertTrue(frameTimes.first() / 1000 in position..position + 40, "asked for $position, got ${frameTimes.first() / 1000}")
        }
        onMain { player.play() }
        awaitEnd()
        assertEquals(3_960_000, frameTimes.last())
    }

    @Test
    fun manyQuickSeeksDoNotBreakIt() {
        start("hevc10.mkv")
        val random = Random(1)
        repeat(60) {
            onMain { player.seekTo(random.nextLong(3_900)) }
            Thread.sleep(random.nextLong(40))
        }
        awaitEnd()
        assertStripes()
    }

    @Test
    fun repeatsAVideo() {
        start("hevc10.mkv") { repeatMode = Player.REPEAT_MODE_ONE }
        await("second round") { frameTimes.size > 130 }
        assertEquals(0, frameTimes[100] % 1_000_000 % 40_000)
        assertNull(error)
    }

    @Test
    fun filesThatOnlyKnowWhenAFrameIsDecodedShowItInOrder() {
        start("bframes.avi")
        awaitEnd()
        assertEquals((0 until 50).map { it * 40_000L }, frameTimes.toList())
        start("bframes.mpg")
        awaitEnd()
        assertEquals(50, frameTimes.size)
        assertEquals(frameTimes.sorted(), frameTimes.toList())
    }

    @Test
    fun aFrameTakesTheNextTimeOnlyWhenTheFileHasNoBetterOne() {
        /** Sends the times in this order, takes the frames in the order of the screen, and returns when they are due. */
        fun due(vararg inputs: Pair<Long, Boolean>, shown: List<Int>) = FrameClock().let { clock ->
            inputs.forEach { clock.onInput(it.first) }
            shown.map { clock.timeOf(inputs[it].first, inputs[it].second) }
        }
        val b = true
        val other = false
        // Decoded as I P B B P B B.
        assertEquals(listOf(0L, 40, 80, 120, 160, 200, 240), due(0L to other, 40L to other, 80L to b, 120L to b, 160L to other, 200L to b, 240L to b, shown = listOf(0, 2, 3, 1, 5, 6, 4)))
        assertEquals(listOf(0L, 40, 80, 120), due(0L to other, 120L to other, 40L to b, 80L to b, shown = listOf(0, 2, 3, 1)))
        // Without B-frames, and one of them got lost. The others keep their times.
        assertEquals(listOf(0L, 80, 120), due(0L to other, 40L to other, 80L to other, 120L to other, shown = listOf(0, 2, 3)))
        // The first B got lost. Only the frames up to the next P come too early.
        assertEquals(listOf(0L, 40, 80, 120, 160, 240), due(0L to other, 40L to other, 80L to b, 120L to b, 160L to other, 200L to b, 240L to other, shown = listOf(0, 3, 1, 5, 4, 6)))
    }

    @Test
    fun noiseEndsWithAnError() {
        val random = Random(3)
        fun <O : DecoderOutputBuffer, D : Decoder<DecoderInputBuffer, O, FfmpegException>> feed(decoder: D) {
            var count = 0
            val end = System.currentTimeMillis() + 10_000
            try {
                while (System.currentTimeMillis() < end) {
                    decoder.dequeueOutputBuffer()?.release()
                    val input = decoder.dequeueInputBuffer() ?: continue
                    input.ensureSpaceForWrite(500)
                    input.data!!.put(random.nextBytes(500))
                    input.flip()
                    input.timeUs = count++ * 40_000L
                    decoder.queueInputBuffer(input)
                }
                fail("${decoder.name} took $count inputs without an error")
            } catch (e: FfmpegException) {
                assertTrue("damaged" in e.message!! && count > 200, "after $count inputs: $e")
            } finally {
                decoder.release()
            }
        }
        feed(FfmpegVideoDecoder(Format.Builder().setSampleMimeType(MimeTypes.VIDEO_H265).build()))
        feed(FfmpegAudioDecoder(Format.Builder().setSampleMimeType(MimeTypes.AUDIO_AC3).build()))
    }

    @Test
    fun onlyTakesWhatThePhoneCannotDecode() {
        val h264 = Format.Builder().setSampleMimeType(MimeTypes.VIDEO_H264).setCodecs("avc1.640028").setWidth(1280).setHeight(720).setFrameRate(30f).build()
        assertEquals("MediaCodecVideoRenderer", rendererFor(h264))
        // Faster than the phone promises, but its decoder is still faster than FFmpeg.
        assertEquals("MediaCodecVideoRenderer", rendererFor(h264.buildUpon().setFrameRate(3_000f).build()))
        assertEquals("FfmpegVideoRenderer", rendererFor(h264.buildUpon().setCodecs("avc1.6E0028").build())) // 10 bits
        assertEquals("FfmpegVideoRenderer", rendererFor(h264.buildUpon().setWidth(16_000).setHeight(9_000).build()))
        assertEquals("FfmpegVideoRenderer", rendererFor(h264, PREFER))
    }

    @Test
    fun dolbyVisionUsesTheNormalPictureInside() {
        val video = Format.Builder().setSampleMimeType(MimeTypes.VIDEO_DOLBY_VISION).setWidth(1920).setHeight(1080).build()
        for (codecs in listOf("dvhe.08.03", "dvh1.08.06", "dvhe.07.06", "dvav.09.02")) {
            assertEquals("FfmpegVideoRenderer", rendererFor(video.buildUpon().setCodecs(codecs).build(), PREFER), codecs)
        }
        // Without the special colors of these the picture would be green and pink.
        for (codecs in listOf("dvhe.05.06", "dvh1.05.03", null)) {
            assertEquals("MediaCodecVideoRenderer", rendererFor(video.buildUpon().setCodecs(codecs).build(), PREFER), "$codecs")
        }
        start("hevc10.mkv") { setMediaSource(asDolbyVision("hevc10.mkv")) }
        awaitEnd()
        assertStripes()
    }

    @Test
    fun decodersOfThePhoneComeFirstAndShareTheSurface() {
        // FFmpeg must let go of the surface, or the decoder of the phone fails with "already connected".
        start("h264_444.mkv", "hevc8.mkv", "h264_444.mkv", mode = ON)
        awaitEnd()
        assertEquals(3, decoders.size, "$decoders")
        assertTrue(decoders[0].startsWith("ffmpeg") && decoders[2].startsWith("ffmpeg"), "$decoders")
        assertTrue(!decoders[1].startsWith("ffmpeg"), "$decoders")
    }

    @Test
    fun aNewSurfaceShowsThePicture() {
        start("hevc10.mkv")
        await("first frames") { frameTimes.size > 5 }
        val second = Screen()
        onMain { player.setVideoSurface(null) }
        onMain { player.setVideoSurface(second.surface) }
        awaitEnd()
        assertStripes(screen = second)
        onMain { player.clearVideoSurface() }
        second.close()
    }

    @Test
    fun startsToDrawWhenTheSurfaceBecomesFree() {
        // Another player has it at first. Only one can draw.
        val other = onMain { ExoPlayer.Builder(context, renderers().setExtensionRendererMode(PREFER)).build() }
        onMain {
            other.setVideoSurface(screen.surface)
            other.setMediaItem(MediaItem.fromUri(asset("hdr.mkv").path))
            other.playWhenReady = true
            other.prepare()
        }
        await("the other video") { screen.pixel(0.5f) != null }
        start("hevc10.mkv")
        await("hidden frames") { frameTimes.size > 10 }
        onMain { other.release() }
        awaitEnd()
        assertStripes()
    }

    @Test
    fun stopsDecodingWhenNobodySeesTheVideo() {
        // Four seconds each. The first one still decodes, because the surface may be back soon.
        start("hevc10.mkv", "h264_444.mkv", "hevc10.mkv") { setVideoSurface(null) }
        awaitEnd()
        assertEquals(0, frameTimes.size)
        val inputs = onMain { player.videoDecoderCounters }!!.apply { ensureUpdated() }.queuedInputBufferCount
        assertTrue(inputs <= 100, "decoded $inputs of 300 frames")
    }

    @Test
    fun aShortTimeWithoutASurfaceLosesNoFrame() {
        start("hevc10.mkv")
        await("frames") { frameTimes.size > 10 }
        onMain { player.clearVideoSurface() }
        Thread.sleep(700)
        frameTimes.clear()
        val position = onMain {
            player.setVideoSurface(screen.surface)
            player.currentPosition
        }
        awaitEnd()
        assertTrue(frameTimes.first() / 1000 in position - 60..position + 60, "it was at $position, the first frame is ${frameTimes.first() / 1000}")
        assertEquals((frameTimes.first()..3_960_000 step 40_000).toList(), frameTimes.toList())
        assertStripes()
    }

    @Test
    fun thePictureIsBackSoonAfterTheSurface() {
        for (isPaused in listOf(false, true)) {
            start("hevc10.mkv", "hevc10.mkv", "hevc10.mkv")
            await("frames") { frameTimes.size > 10 }
            onMain { player.clearVideoSurface() }
            // It is somewhere between two key frames then.
            await("the time without a surface") { onMain { player.currentMediaItemIndex == 1 && player.currentPosition > 2_500 } }
            if (isPaused) onMain { player.pause() }
            frameTimes.clear()
            val position = onMain {
                player.setVideoSurface(screen.surface)
                player.currentPosition
            }
            val start = System.currentTimeMillis()
            await("a frame") { frameTimes.isNotEmpty() }
            val time = System.currentTimeMillis() - start
            assertTrue(time < 400, "it took $time ms")
            // The key frame is half a second older. Nobody should see it.
            assertTrue(frameTimes.first() / 1000 in position - 40..position + time + 40, "it was at $position, the first frame is ${frameTimes.first() / 1000}")
            await("the picture") { screen.pixel(0.5f) != null }
            assertStripes()
            onMain { player.play() }
        }
        awaitEnd()
        assertEquals(3_960_000, frameTimes.last())
    }

    @Test
    fun aSurfaceThatComesAndGoesDoesNotStopTheVideo() {
        val random = Random(4)
        start("hevc10.mkv", "h264_444.mkv")
        while (error == null && state() != Player.STATE_ENDED) {
            onMain { if (random.nextBoolean()) player.setVideoSurface(screen.surface) else player.clearVideoSurface() }
            Thread.sleep(random.nextLong(80))
        }
        awaitEnd()
        val position = onMain { player.currentPosition }
        assertTrue(position in 3_900..4_100, "ended at $position")
    }

    @Test
    fun fillsAViewOfAnotherSize() = assertShows("hevc10.mkv", "h264_444.mkv", create = ::SurfaceView)

    @Test
    fun sharesARealViewWithTheDecodersOfThePhone() {
        for (create in listOf<(Context) -> View>(::SurfaceView, ::TextureView)) {
            assertShows("h264_444.mkv", "hevc8.mkv", mode = ON, create = create)
            assertShows("hevc8.mkv", "h264_444.mkv", mode = ON, create = create)
            assertTrue(decoders.size == 2 && decoders.count { it.startsWith("ffmpeg") } == 1, "$decoders")
        }
    }

    /** Plays [files] in a real view, and checks what the screen shows at the end. */
    private fun assertShows(vararg files: String, mode: Int = PREFER, create: (Context) -> View) {
        val intent = Intent(context, Activity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val activity = instrumentation.startActivitySync(intent)
        try {
            val view = onMain { create(activity).also { activity.setContentView(it, FrameLayout.LayoutParams(500, 400)) } }
            start(*files, mode = mode) {
                setPlaybackSpeed(2f)
                if (view is SurfaceView) setVideoSurfaceView(view) else setVideoTextureView(view as TextureView)
            }
            awaitEnd()
            // Not PixelCopy: it also finds pictures that never reach the screen.
            val picture = instrumentation.uiAutomation.takeScreenshot().copy(Bitmap.Config.ARGB_8888, false)
            val (left, top) = onMain { IntArray(2).also(view::getLocationOnScreen) }
            val colors = listOf(62, 187, 312, 437).map { picture.getPixel(left + it, top + 370) }
                .map { listOf(Color.red(it), Color.green(it), Color.blue(it)) }
            assertTrue(STRIPES.zip(colors).all { (a, b) -> isClose(a, b) }, "${view.javaClass.simpleName} shows $colors after ${files.toList()}")
        } finally {
            onMain { player.release() }
            onMain { activity.finish() }
        }
    }

    @Test
    fun damagedVideosDoNotCrash() {
        val bytes = asset("hevc10.mkv").readBytes()
        val random = Random(2)
        repeat(8) { round ->
            val damaged = bytes.copyOf()
            // The first part holds the header, which the reader of ExoPlayer checks.
            repeat(40) { damaged[random.nextInt(2_500, damaged.size)] = random.nextInt().toByte() }
            val file = File(context.cacheDir, "damaged$round.mkv").apply { writeBytes(damaged) }
            start(file.path)
            await("end or error") { error != null || state() == Player.STATE_ENDED }
            file.delete()
        }
    }

    @Test
    fun playsTheSoundOfFilms() {
        val files = mapOf("dts.mkv" to "dca", "ac3.mkv" to "ac3", "eac3.mkv" to "eac3", "truehd.mkv" to "truehd", "alac.m4a" to "alac", "mp2.mkv" to "mp2float")
        for ((file, codec) in files) {
            start(file)
            awaitEnd()
            assertEquals(listOf("ffmpeg8.1.4-$codec"), decoders, file)
            val position = onMain { player.currentPosition }
            assertTrue(position in 1_900..2_200, "$file ended at $position")
        }
    }

    @Test
    fun everyChannelStaysInItsPlace() {
        for (channels in listOf(4, 6)) {
            start("channels$channels.mkv")
            awaitEnd()
            val loudness = sound.loudness(channels)
            val expected = List(channels) { 0.1 * (it + 1) }
            assertTrue(expected.zip(loudness).all { (a, b) -> abs(a - b) < 0.02 }, "$channels channels: $loudness")
        }
    }

    @Test
    fun theSoundMayChangeItsChannelsLater() {
        for ((file, channels) in listOf("stereo_then_surround.mkv" to 2, "surround_then_stereo.mkv" to 6)) {
            start(file)
            awaitEnd()
            assertEquals(channels, sound.channels, file)
            assertTrue(abs(sound.seconds() - 2.05) < 0.1, "$file has ${sound.seconds()} seconds of sound")
        }
    }

    @Test
    fun aSoundThatCannotStartLeavesNoThreadBehind() {
        val broken = Format.Builder().setSampleMimeType(MimeTypes.AUDIO_ALAC).setInitializationData(listOf(ByteArray(3))).build()
        assertFailsWith<FfmpegException> { FfmpegAudioDecoder(broken) }
        assertEquals(emptyList(), Thread.getAllStackTraces().keys.filter { "SimpleDecoder" in it.name && it.isAlive })
    }

    @Test
    fun leavesTimeForTheApp() {
        // The thread of ExoPlayer has the priority of sound. Threads that it starts would slow down the whole phone.
        start("hevc10.mkv")
        await("frames") { frameTimes.size > 3 }
        val threads = File("/proc/self/task").listFiles()!!.associate { it.name.toInt() to runCatching { File(it, "comm").readText().trim() }.getOrDefault("") }
        val priorities = threads.filterValues { it.startsWith("av:") || it == "Kinelark:Ffmpeg" }.map { (id, name) -> name to Process.getThreadPriority(id) }
        assertTrue(priorities.size > 1 && priorities.all { it.second == Process.THREAD_PRIORITY_DEFAULT }, "$priorities")
        val player = threads.filterValues { it.startsWith("ExoPlayer:Playb") }.keys.map(Process::getThreadPriority)
        assertEquals(listOf(Process.THREAD_PRIORITY_AUDIO), player, "the thread of ExoPlayer itself keeps its priority")
    }

    @Test
    fun stoppedVideosLeaveNoMemoryBehind() {
        fun play() {
            start("hevc10.mkv")
            await("frames") { frameTimes.size > 3 }
            onMain { player.release() }
        }
        repeat(8) { play() }
        val before = Debug.getNativeHeapAllocatedSize()
        repeat(40) { play() }
        val growth = (Debug.getNativeHeapAllocatedSize() - before) / 1024
        assertTrue(growth < 2_000, "$growth KB more after 40 videos") // One frame has 170 KB.
    }

    @Test
    fun kinelarkUsesItByItself() {
        val kinelark = onMain { KinelarkPlayer() }
        try {
            onMain {
                kinelark.setSource(VideoSource(asset("h264_444.mkv").path))
                kinelark.play()
            }
            await("end") { kinelark.state.value.status.let { it == PlaybackStatus.Ended || it == PlaybackStatus.Failed } }
            assertEquals(PlaybackStatus.Ended, kinelark.state.value.status, "${kinelark.state.value.error}")
        } finally {
            onMain { kinelark.release() }
        }
    }

    @Test
    fun aDecoderThatIsReleasedEarlyStops() {
        val format = Format.Builder().setSampleMimeType(MimeTypes.VIDEO_H265).build()
        repeat(30) {
            val decoder = FfmpegVideoDecoder(format)
            decoder.dequeueInputBuffer()!!.apply { data!!.put(ByteArray(100)); flip() }.let(decoder::queueInputBuffer)
            if (it % 2 == 0) decoder.flush()
            decoder.release()
        }
        assertTrue(Thread.getAllStackTraces().keys.none { it.name == "Kinelark:Ffmpeg" && it.isAlive })
    }

    /** The name of the renderer that ExoPlayer chooses: the first one with the best support. */
    private fun rendererFor(format: Format, mode: Int = ON): String = onMain {
        val handler = Handler(Looper.getMainLooper())
        FfmpegRenderersFactory(context).setExtensionRendererMode(mode)
            .createRenderers(handler, object : VideoRendererEventListener {}, object : AudioRendererEventListener {}, {}, {})
            .filter { it.trackType == C.TRACK_TYPE_VIDEO }
            .maxBy { RendererCapabilities.getFormatSupport(it.capabilities.supportsFormat(format)) }.name
    }

    /** The same video, but the file calls it Dolby Vision. */
    private fun asDolbyVision(file: String): MediaSource {
        val extractors = ExtractorsFactory {
            val matroska = MatroskaExtractor(SubtitleParser.Factory.UNSUPPORTED)
            arrayOf(object : Extractor by matroska {
                override fun init(output: ExtractorOutput) = matroska.init(object : ForwardingExtractorOutput(output) {
                    override fun track(id: Int, type: Int): TrackOutput {
                        val track = super.track(id, type)
                        return object : TrackOutput by track {
                            override fun format(format: Format) =
                                track.format(format.buildUpon().setSampleMimeType(MimeTypes.VIDEO_DOLBY_VISION).setCodecs("dvhe.08.03").build())
                        }
                    }
                })
            })
        }
        return ProgressiveMediaSource.Factory(FileDataSource.Factory(), extractors).createMediaSource(MediaItem.fromUri(asset(file).path))
    }

    private fun start(vararg files: String, play: Boolean = true, mode: Int = PREFER, setup: ExoPlayer.() -> Unit = {}) {
        if (::player.isInitialized) onMain { player.release() }
        decoders.clear()
        frameTimes.clear()
        error = null
        size = VideoSize.UNKNOWN
        onMain {
            player = ExoPlayer.Builder(context, renderers().setExtensionRendererMode(mode)).build()
            player.addAnalyticsListener(Listener())
            player.setVideoFrameMetadataListener { timeUs, _, _, _ -> frameTimes += timeUs }
            player.setVideoSurface(screen.surface)
            player.setMediaItems(files.map { MediaItem.fromUri(if (it.startsWith("/")) it else asset(it).path) })
            player.volume = 0f
            player.setup()
            player.playWhenReady = play
            player.prepare()
        }
        if (!play) await("ready") { state() == Player.STATE_READY }
    }

    private fun renderers() = object : FfmpegRenderersFactory(context) {
        override fun buildAudioSink(context: Context, enableFloatOutput: Boolean, enableAudioOutputPlaybackParameters: Boolean): AudioSink {
            sound = Sound()
            return DefaultAudioSink.Builder(context).setAudioProcessors(arrayOf(TeeAudioProcessor(sound))).build()
        }
    }

    private fun assertStripes(what: String = "", screen: Screen = this.screen) {
        await("a picture") { screen.pixel(0.5f) != null }
        STRIPES.forEachIndexed { index, color ->
            val actual = screen.pixel(0.125f + 0.25f * index)!!
            assertTrue(isClose(color, actual), "$what stripe $index: expected $color, was $actual")
        }
    }

    private fun isClose(expected: List<Int>, actual: List<Int>, tolerance: Int = 12) = expected.zip(actual).all { (a, b) -> abs(a - b) <= tolerance }

    private fun awaitEnd() {
        await("end") { error != null || state() == Player.STATE_ENDED }
        assertNull(error, "${error?.cause}")
    }

    private fun state() = onMain { player.playbackState }

    private fun await(what: String, condition: () -> Boolean) {
        val end = System.currentTimeMillis() + 15_000
        while (!condition()) {
            check(System.currentTimeMillis() < end) {
                val place = onMain { "item ${player.currentMediaItemIndex} at ${player.currentPosition} ms in state ${player.playbackState}" }
                "Timed out waiting for: $what. $place decoders=$decoders frames=${frameTimes.size} error=${error?.cause}"
            }
            Thread.sleep(10)
        }
    }

    private fun <T> onMain(block: () -> T): T {
        var result: Result<T>? = null
        instrumentation.runOnMainSync { result = runCatching(block) }
        return result!!.getOrThrow()
    }

    private fun asset(name: String) = File(context.cacheDir, name).apply {
        instrumentation.context.assets.open(name).use { writeBytes(it.readBytes()) }
    }

    private inner class Listener : AnalyticsListener {
        override fun onPlayerError(eventTime: AnalyticsListener.EventTime, error: PlaybackException) {
            this@FfmpegTest.error = error
        }

        override fun onVideoSizeChanged(eventTime: AnalyticsListener.EventTime, videoSize: VideoSize) {
            size = videoSize
        }

        override fun onVideoDecoderInitialized(eventTime: AnalyticsListener.EventTime, name: String, initializedMs: Long, durationMs: Long) {
            decoders += name
        }

        override fun onAudioDecoderInitialized(eventTime: AnalyticsListener.EventTime, name: String, initializedMs: Long, durationMs: Long) {
            decoders += name
        }
    }

    /** Remembers the loudest sample of each channel. */
    private class Sound : TeeAudioProcessor.AudioBufferSink {

        private val bytes = ByteArrayOutputStream()

        @Volatile
        var channels = 0

        override fun flush(sampleRateHz: Int, channelCount: Int, encoding: Int) {
            channels = channelCount
        }

        /** The length at 48 kHz. */
        fun seconds() = synchronized(bytes) { bytes.size() } / 96_000.0 / channels

        override fun handleBuffer(buffer: ByteBuffer) {
            val data = ByteArray(buffer.remaining()).also { buffer.duplicate().get(it) }
            synchronized(bytes) { bytes.write(data) }
        }

        fun loudness(channels: Int): List<Double> {
            val samples = ByteBuffer.wrap(synchronized(bytes) { bytes.toByteArray() }).order(ByteOrder.nativeOrder()).asShortBuffer()
            return List(channels) { c -> (c until samples.limit() step channels).maxOf { abs(samples[it].toInt()) } / 32768.0 }
        }
    }

    /** A surface that remembers the last picture. */
    private class Screen {

        private val thread = HandlerThread("Screen").apply { start() }
        private val reader = ImageReader.newInstance(320, 180, PixelFormat.RGBA_8888, 3)
        private var picture: List<List<List<Int>>>? = null

        val surface: Surface get() = reader.surface

        init {
            reader.setOnImageAvailableListener({
                // A decoder of the phone may send pictures in another format, which this reader refuses.
                runCatching { reader.acquireLatestImage() }.getOrNull()?.use { image ->
                    val pixels = read(image)
                    synchronized(this) { picture = pixels }
                }
            }, Handler(thread.looper))
        }

        /** Red, green and blue at a place in the middle row or in the middle column. [x] and [y] go from 0 to 1. */
        fun pixel(x: Float, y: Float = 0.5f): List<Int>? = synchronized(this) {
            picture?.let { (row, column) -> if (y == 0.5f) row[(x * row.size).toInt()] else column[(y * column.size).toInt()] }
        }

        private fun read(image: Image): List<List<List<Int>>> {
            val plane = image.planes[0]
            fun color(x: Int, y: Int) = List(3) { plane.buffer.get(y * plane.rowStride + x * plane.pixelStride + it).toInt() and 0xFF }
            return listOf(List(image.width) { color(it, image.height / 2) }, List(image.height) { color(image.width / 2, it) })
        }

        fun close() {
            reader.close()
            thread.quitSafely()
        }
    }

    private companion object {
        const val PREFER = DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER
        const val ON = DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON
        val STRIPES = listOf(listOf(255, 0, 0), listOf(0, 255, 0), listOf(0, 0, 255), listOf(255, 255, 255))
    }
}
