package io.github.saifullah.nurani.kinelark

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeSource

/** Real playback on a real platform player. The same tests run on Android and on iOS. */
class PlaybackTest {

    private class Session(val player: KinelarkPlayer, val server: TestServer, val events: List<PlayerEvent>) {
        val state get() = player.state.value

        suspend fun await(what: String, timeoutMs: Long = 10_000, condition: (PlayerState) -> Boolean): PlayerState = try {
            withTimeout(timeoutMs.milliseconds) {
                player.state.first { condition(it) || it.status == PlaybackStatus.Failed }
                    .also { if (!condition(it)) throw AssertionError("Failed while waiting for: $what. ${it.error}") }
            }
        } catch (_: TimeoutCancellationException) {
            throw AssertionError("Timed out waiting for: $what. ${summary()}")
        }

        suspend fun awaitThat(what: String, timeoutMs: Long = 10_000, condition: () -> Boolean) {
            val start = TimeSource.Monotonic.markNow()
            while (!condition()) {
                if (state.status == PlaybackStatus.Failed) throw AssertionError("Failed while waiting for: $what. ${state.error}")
                if (start.elapsedNow() > timeoutMs.milliseconds) {
                    throw AssertionError("Timed out waiting for: $what. ${summary()}")
                }
                delay(20)
            }
        }

        suspend fun awaitReady() = await("ready or failed") { it.status == PlaybackStatus.Ready || it.status == PlaybackStatus.Failed }
            .also { assertEquals(PlaybackStatus.Ready, it.status, "error: ${it.error}") }

        suspend fun awaitEnd() = await("end") { it.status == PlaybackStatus.Ended || it.status == PlaybackStatus.Failed }
            .also { assertEquals(PlaybackStatus.Ended, it.status, "error: ${it.error}") }

        suspend fun awaitError(): PlayerError = await("error") { it.status == PlaybackStatus.Failed }.error!!

        private fun summary() = state.run {
            "at ${player.currentPositionMs} status=$status ${player.progress.value} playWhenReady=$playWhenReady isPlaying=$isPlaying size=$videoSize live=$isLive seekable=$isSeekable " +
                "tracks=$tracks cues=${player.cues.value}"
        }

        fun media(name: String) = VideoSource("${server.url}/media/$name")
    }

    private fun play(config: PlayerConfig = PlayerConfig(progressIntervalMs = 50), body: suspend CoroutineScope.(Session) -> Unit) = runOnPlayerThread {
        val server = TestServer()
        val player = KinelarkPlayer(config)
        try {
            coroutineScope {
                val events = mutableListOf<PlayerEvent>()
                val collector = launch(Dispatchers.Unconfined) { player.events.toList(events) }
                body(Session(player, server, events))
                collector.cancel()
            }
        } finally {
            player.release()
            server.close()
        }
    }

    private fun file(name: String) = VideoSource(testMediaPath(name))

    private fun assertNear(expected: Long, actual: Long, tolerance: Long, what: String) =
        assertTrue(abs(expected - actual) <= tolerance, "$what: expected $expected ± $tolerance, was $actual")

    // region Plain files

    @Test
    fun playsAFileToTheEnd() = play {
        it.player.setSource(file("basic.mp4"))
        val ready = it.awaitReady()
        assertFalse(ready.isPlaying)
        assertFalse(ready.isLive)
        assertTrue(ready.isSeekable)
        assertNear(6_000, it.player.progress.value.durationMs, 100, "duration")
        it.await("size") { state -> state.videoSize == VideoSize(640, 360) }
        it.await("audio track") { state -> state.tracks.audio.size == 1 }

        it.player.play()
        it.await("playing") { state -> state.isPlaying }
        it.awaitThat("progress") { it.player.progress.value.positionMs > 500 }
        it.player.seekTo(5_200)
        it.awaitEnd()
        assertFalse(it.state.isPlaying)
        assertEquals(it.player.progress.value.durationMs, it.player.progress.value.positionMs)
        assertEquals(1, it.events.count { event -> event is PlayerEvent.Loaded })
        assertEquals(1, it.events.count { event -> event is PlayerEvent.Finished })
    }

    @Test
    fun playsAgainAfterTheEnd() = play {
        it.player.setSource(file("short.mp4"))
        it.player.play()
        it.awaitEnd()
        it.player.play()
        it.await("left the end") { state -> state.status != PlaybackStatus.Ended }
        it.awaitEnd()
        assertEquals(2, it.events.count { event -> event is PlayerEvent.Finished })
    }

    @Test
    fun playsOverHttpWithHeaders() = play {
        val source = VideoSource("${it.server.url}/private/basic.mp4", headers = mapOf("X-Token" to "secret"))
        it.player.setSource(source)
        it.player.play()
        it.await("playing") { state -> state.isPlaying }
        assertTrue(it.server.requests.isNotEmpty())
        assertTrue(it.server.requests.all { request -> request.headers["x-token"] == "secret" })
    }

    @Test
    fun videoWithoutSound() = play {
        it.player.setSource(file("silent.mp4"))
        it.player.play()
        it.awaitEnd()
        assertEquals(VideoSize(320, 240), it.state.videoSize)
        assertTrue(it.state.tracks.audio.isEmpty())
        assertNear(2_000, it.player.progress.value.durationMs, 100, "duration")
    }

    @Test
    fun soundWithoutVideo() = play {
        it.player.setSource(file("audio.m4a"))
        it.player.play()
        it.await("playing") { state -> state.isPlaying }
        it.awaitThat("tracks") { it.state.tracks.audio.isNotEmpty() }
        assertNull(it.state.videoSize)
        assertTrue(it.state.tracks.video.isEmpty())
    }

    @Test
    fun rotatedVideoReportsItsDisplaySize() = play {
        it.player.setSource(file("rotated.mp4"))
        it.awaitReady()
        it.await("portrait size") { state -> state.videoSize == VideoSize(360, 640) }
    }

    @Test
    fun veryShortClip() = play {
        it.player.setSource(file("short.mp4"))
        it.player.play()
        it.awaitEnd()
        assertNear(300, it.player.progress.value.durationMs, 100, "duration")
    }

    // endregion

    // region Controls

    @Test
    fun pauseHoldsThePosition() = play {
        it.player.setSource(file("basic.mp4"))
        it.player.play()
        it.awaitThat("progress") { it.player.currentPositionMs > 300 }
        it.player.pause()
        it.await("paused") { state -> !state.isPlaying }
        delay(200)
        val position = it.player.currentPositionMs
        delay(500)
        assertNear(position, it.player.currentPositionMs, 20, "paused position")
        assertEquals(PlaybackStatus.Ready, it.state.status)
    }

    @Test
    fun seeksExactly() = play {
        it.player.setSource(file("basic.mp4"))
        it.awaitReady()
        it.player.seekTo(4_000)
        assertEquals(4_000, it.player.currentPositionMs)
        it.awaitThat("seek event") { it.events.any { event -> event is PlayerEvent.SeekCompleted } }
        assertNear(4_000, it.player.currentPositionMs, 50, "position after the seek")
        assertEquals(PlaybackStatus.Ready, it.state.status)
    }

    @Test
    fun manySeeksEndAtTheLastOne() = play {
        it.player.setSource(file("basic.mp4"))
        it.player.play()
        it.awaitReady()
        for (position in listOf(1_000L, 5_000L, 2_000L, 4_500L, 3_000L)) {
            it.player.seekTo(position)
            delay(15)
        }
        it.awaitThat("seek event") { it.events.any { event -> event is PlayerEvent.SeekCompleted } }
        it.await("playing") { state -> state.isPlaying }
        assertTrue(it.player.currentPositionMs in 2_900..4_200, "was ${it.player.currentPositionMs}")
    }

    @Test
    fun startsAtTheStartPosition() = play {
        it.player.setSource(file("basic.mp4").copy(startPositionMs = 3_000))
        assertEquals(3_000, it.player.currentPositionMs)
        it.player.play()
        it.await("playing") { state -> state.isPlaying }
        assertTrue(it.player.currentPositionMs in 2_950..3_800, "was ${it.player.currentPositionMs}")
    }

    @Test
    fun seekBeforeLoadingFinished() = play {
        it.player.setSource(file("basic.mp4"))
        it.player.seekTo(2_500)
        it.awaitReady()
        it.awaitThat("seek event") { it.events.any { event -> event is PlayerEvent.SeekCompleted } }
        assertNear(2_500, it.player.currentPositionMs, 50, "position")
    }

    @Test
    fun doubleSpeedIsTwiceAsFast() = play {
        it.player.setSpeed(2f)
        it.player.setSource(file("basic.mp4"))
        it.player.play()
        it.await("playing") { state -> state.isPlaying }
        it.awaitThat("progress") { it.player.currentPositionMs > 400 }
        val start = TimeSource.Monotonic.markNow()
        val from = it.player.currentPositionMs
        delay(1_500)
        val measured = (it.player.currentPositionMs - from).toFloat() / start.elapsedNow().inWholeMilliseconds
        assertTrue(measured in 1.7f..2.3f, "speed was $measured")
    }

    @Test
    fun repeatsOneVideo() = play {
        it.player.setRepeatMode(RepeatMode.One)
        it.player.setSource(file("short.mp4"))
        it.player.play()
        it.awaitThat("three rounds") { it.events.count { event -> event is PlayerEvent.Finished } >= 3 }
        assertTrue(it.state.playWhenReady)
        assertTrue(it.state.status != PlaybackStatus.Ended)
        it.player.setRepeatMode(RepeatMode.Off)
        it.awaitEnd()
    }

    @Test
    fun playlistWithDifferentVideos() = play {
        it.player.setPlaylist(listOf(file("short.mp4"), file("silent.mp4"), file("rotated.mp4")))
        it.player.play()
        it.await("second video") { state -> state.currentIndex == 1 && state.videoSize == VideoSize(320, 240) }
        it.await("third video") { state -> state.currentIndex == 2 && state.videoSize == VideoSize(360, 640) }
        it.awaitEnd()
        assertEquals(listOf(0, 1, 2), it.events.filterIsInstance<PlayerEvent.SourceChanged>().map { event -> event.index })
        assertEquals(3, it.events.count { event -> event is PlayerEvent.Finished })
    }

    @Test
    fun fastSourceChangesAreSafe() = play {
        val names = listOf("basic.mp4", "broken.mp4", "silent.mp4", "short.mp4", "missing.mp4")
        repeat(20) { round ->
            it.player.setSource(file(names[round % names.size]))
            it.player.play()
            if (round % 3 == 0) it.player.seekTo(1_000)
            if (round % 4 == 0) it.player.stop()
            delay((round % 5) * 12L)
        }
        it.player.setSource(file("silent.mp4"))
        it.player.play()
        it.awaitEnd()
        assertEquals(VideoSize(320, 240), it.state.videoSize)
    }

    @Test
    fun releaseWhileLoading() = play {
        it.player.setSource(it.media("hls/master.m3u8"))
        it.player.play()
        it.player.release()
        delay(500)
        assertEquals(PlaybackStatus.Idle, it.state.status)
    }

    @Test
    fun twoPlayersAtOnce() = play(PlayerConfig(mixWithOthers = true)) { first ->
        val second = KinelarkPlayer(PlayerConfig(mixWithOthers = true))
        try {
            first.player.setSource(file("silent.mp4"))
            second.setSource(file("basic.mp4"))
            first.player.play()
            second.play()
            first.await("both playing") { it.isPlaying }
            first.awaitThat("both playing") { second.state.value.isPlaying }
            first.awaitEnd()
            assertTrue(second.state.value.isPlaying)
        } finally {
            second.release()
        }
    }

    // endregion

    // region Errors

    @Test
    fun missingFile() = play {
        it.player.setSource(file("missing.mp4"))
        it.awaitError().let { error -> assertEquals(PlayerErrorCode.SourceNotFound, error.code, error.message) }
    }

    @Test
    fun notAVideo() = play {
        it.player.setSource(file("broken.mp4"))
        it.player.play()
        assertEquals(PlayerErrorCode.InvalidMedia, it.awaitError().code)
        assertFalse(it.state.isPlaying)
    }

    @Test
    fun cutOffFile() = play {
        it.player.setSource(file("truncated.mp4"))
        it.player.play()
        assertEquals(PlayerErrorCode.InvalidMedia, it.awaitError().code)
    }

    @Test
    fun httpErrors() = play {
        for (status in listOf(404, 403)) {
            it.player.setSource(VideoSource("${it.server.url}/status/$status"))
            val error = it.awaitError()
            assertEquals(PlayerErrorCode.HttpStatus, error.code, error.message)
            assertEquals(status, error.httpStatus, error.message)
        }
    }

    @Test
    fun hlsPlaylistNotFound() = play {
        it.player.setSource(it.media("hls/nothing.m3u8"))
        val error = it.awaitError()
        assertEquals(404, error.httpStatus, error.message)
    }

    @Test
    fun noServer() = play {
        val url = it.server.url
        it.server.close()
        it.player.setSource(VideoSource("$url/media/basic.mp4"))
        assertEquals(PlayerErrorCode.Network, it.awaitError().code)
    }

    @Test
    fun unknownAddress() = play {
        it.player.setSource(VideoSource("nonsense://video"))
        val code = it.awaitError().code
        assertEquals(PlayerErrorCode.UnsupportedSource, code)
    }

    @Test
    fun retryAfterTheServerComesBack() = play {
        it.server.isOnline = false
        it.player.setSource(it.media("basic.mp4").copy(startPositionMs = 2_000))
        it.player.play()
        it.awaitError()
        it.server.isOnline = true
        it.player.retry()
        it.await("playing") { state -> state.isPlaying }
        assertNull(it.state.error)
        assertTrue(it.player.currentPositionMs >= 1_950, "was ${it.player.currentPositionMs}")
    }

    // endregion

    // region Streams and tracks

    @Test
    fun hlsTracks() = play {
        it.player.setSource(it.media("hls/master.m3u8"))
        it.player.play()
        it.await("playing") { state -> state.isPlaying }
        it.awaitThat("tracks") { it.state.tracks.video.size == 2 }
        val tracks = it.state.tracks
        assertEquals(listOf("360p", "180p"), tracks.video.map { track -> track.label })
        assertEquals(listOf("en", "hi"), tracks.audio.map { track -> track.language })
        assertEquals(listOf("en"), tracks.subtitles.map { track -> track.language })
        assertEquals(tracks.audio.first().id, tracks.selectedAudioId)
        assertNull(tracks.selectedSubtitleId)
        assertNear(6_000, it.player.progress.value.durationMs, 200, "duration")
        assertTrue(it.player.cues.value.isEmpty(), "subtitles start off")

        it.player.selectSubtitle(tracks.subtitles.single().id)
        it.awaitThat("subtitle text") { it.player.cues.value == listOf("Hello from the stream") }
        it.player.selectSubtitle(null)
        assertTrue(it.player.cues.value.isEmpty())

        it.player.selectAudioTrack(tracks.audio.last().id)
        assertEquals(tracks.audio.last().id, it.state.tracks.selectedAudioId)
        it.awaitThat("the other audio is loaded") { it.server.requests.any { request -> "/hls/hi_" in request.path } }
        it.player.seekTo(5_000)
        it.awaitEnd()
    }

    @Test
    fun hlsQualityLimit() = play {
        it.player.setQuality(VideoQuality.Limit(maxHeight = 200))
        it.player.setSource(it.media("hls/master.m3u8"))
        it.player.play()
        it.await("small video") { state -> state.videoSize == VideoSize(320, 180) }
        it.player.seekTo(5_000)
        it.awaitEnd()
        assertFalse(it.server.requests.any { request -> "/hls/v360_" in request.path }, "the large video must not load")
    }

    @Test
    fun hlsFixedQuality() = play {
        it.player.setSource(it.media("hls/master.m3u8"))
        it.awaitThat("tracks") { it.state.tracks.video.size == 2 }
        it.player.setQuality(VideoQuality.Fixed(it.state.tracks.video.last().id))
        it.player.play()
        it.player.seekTo(4_500)
        it.await("small video") { state -> state.videoSize == VideoSize(320, 180) }
    }

    @Test
    fun hlsPreferredLanguages() = play(PlayerConfig(preferredAudioLanguage = "hi", preferredSubtitleLanguage = "en")) {
        it.player.setSource(it.media("hls/master.m3u8"))
        it.player.play()
        it.awaitThat("subtitle text") { it.player.cues.value == listOf("Hello from the stream") }
        val tracks = it.state.tracks
        assertEquals("hi", tracks.audio.single { track -> track.id == tracks.selectedAudioId }.language)
    }

    @Test
    fun subtitlesInsideAFile() = play {
        it.player.setSource(file("tracks.mp4"))
        it.player.play()
        it.awaitThat("tracks") { it.state.tracks.subtitles.size == 2 && it.state.tracks.audio.size == 2 }
        assertEquals(listOf("en", "hi"), it.state.tracks.audio.map { track -> track.language })
        it.player.selectSubtitle(it.state.tracks.subtitles.single { track -> track.language == "hi" }.id)
        it.awaitThat("subtitle text") { it.player.cues.value == listOf("नमस्ते") }
    }

    @Test
    fun subtitleFiles() = play {
        it.player.setSource(
            it.media("basic.mp4").copy(
                subtitles = listOf(
                    SubtitleSource("${it.server.url}/media/en.vtt", "en", isDefault = true),
                    SubtitleSource(testMediaPath("hi.srt"), "hi"),
                    SubtitleSource("${it.server.url}/status/404", "fr"),
                ),
            ),
        )
        it.player.play()
        it.awaitThat("vtt") { it.player.cues.value == listOf("Hello from the file") }
        it.player.selectSubtitle("external:1")
        it.awaitThat("srt") { it.player.cues.value == listOf("नमस्ते") }
        it.player.selectSubtitle("external:2")
        it.awaitThat("failure event") { it.events.any { event -> event is PlayerEvent.SubtitleFailed } }
        assertNull(it.state.tracks.selectedSubtitleId)
        assertTrue(it.state.status != PlaybackStatus.Failed)
    }

    @Test
    fun liveStream() = play {
        it.player.setSource(VideoSource("${it.server.url}/live.m3u8"))
        it.player.play()
        it.await("playing", timeoutMs = 25_000) { state -> state.isPlaying }
        it.await("live") { state -> state.isLive && state.isSeekable }
        val progress = it.player.progress.value
        assertTrue(progress.durationMs in 10_000..25_000, "window was ${progress.durationMs}")
        assertTrue(progress.positionMs in 5_000..progress.durationMs, "starts near the live edge, was ${progress.positionMs}")
        it.player.seekTo(2_000)
        it.awaitThat("seek event") { it.events.any { event -> event is PlayerEvent.SeekCompleted } }
        assertTrue(it.player.currentPositionMs < 6_000, "was ${it.player.currentPositionMs}")
        it.player.seekToLiveEdge()
        it.awaitThat("live edge") { it.player.progress.value.positionMs > 7_000 }
    }

    // endregion

    // region Cache

    @Test
    fun cachedVideoPlaysWithoutTheServer() = play(PlayerConfig(progressIntervalMs = 50, cache = CacheConfig())) {
        KinelarkCache.clear()
        assertEquals(0, KinelarkCache.sizeBytes())
        // The query makes the address new for each run.
        val source = VideoSource("${it.server.url}/media/basic.mp4?run=1")
        it.player.setSource(source)
        it.player.play()
        it.awaitThat("fully buffered") { it.player.progress.value.run { durationMs > 0 && bufferedMs >= durationMs - 100 } }
        it.player.seekTo(5_500)
        it.awaitEnd()
        assertTrue(KinelarkCache.sizeBytes() > 50_000, "cache holds ${KinelarkCache.sizeBytes()}")

        it.server.isOnline = false
        it.player.setSource(source)
        it.await("playing from the cache") { state -> state.isPlaying }
        it.player.seekTo(5_500)
        it.awaitEnd()
        assertNotNull(it.state.videoSize)

        it.player.stop()
        delay(200)
        KinelarkCache.clear()
        assertEquals(0, KinelarkCache.sizeBytes())
    }

    // endregion
}
