@file:OptIn(ExperimentalCoroutinesApi::class)

package io.github.saifullah.nurani.kinelark

import io.github.saifullah.nurani.kinelark.internal.DefaultKinelarkPlayer
import io.github.saifullah.nurani.kinelark.internal.EngineTracks
import io.github.saifullah.nurani.kinelark.internal.PlayWhenReadyReason
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PlayerLogicTest {

    private class Setup(val player: DefaultKinelarkPlayer, val engine: FakeEngine, val visibility: FakeVisibility, val events: List<PlayerEvent>) {
        val state get() = player.state.value
        val progress get() = player.progress.value
    }

    private fun test(config: PlayerConfig = PlayerConfig(), body: suspend TestScope.(Setup) -> Unit) = runTest {
        val engine = FakeEngine()
        val visibility = FakeVisibility()
        val player = DefaultKinelarkPlayer(config, engine, visibility, StandardTestDispatcher(testScheduler))
        val events = mutableListOf<PlayerEvent>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { player.events.toList(events) }
        try {
            body(Setup(player, engine, visibility, events))
        } finally {
            // Its timers would keep a failed test running forever.
            player.release()
        }
    }

    private val a = VideoSource("a")
    private val b = VideoSource("b")
    private val c = VideoSource("c")

    private fun Setup.ready(vararg sources: VideoSource, startIndex: Int = 0, durationMs: Long = 60_000) {
        player.setPlaylist(sources.toList(), startIndex)
        player.play()
        engine.becomeReady(durationMs)
        engine.listener.onIsPlayingChanged(true)
    }

    // region Loading and playing

    @Test
    fun startsIdle() = test {
        assertEquals(PlayerState(), it.state)
        assertEquals(PlaybackProgress(), it.progress)
        assertNull(it.state.currentSource)
    }

    @Test
    fun sourceLoadsWithoutPlaying() = test {
        it.player.setSource(a)
        assertEquals(PlaybackStatus.Loading, it.state.status)
        assertFalse(it.state.playWhenReady)
        assertTrue("load a 0 false" in it.engine.calls)

        it.engine.becomeReady(durationMs = 5_000)
        assertEquals(PlaybackStatus.Ready, it.state.status)
        assertEquals(5_000, it.progress.durationMs)
        assertTrue(PlayerEvent.Loaded(a, 5_000) in it.events)
    }

    @Test
    fun lengthIsUnknownUntilTheVideoIsReady() = test {
        it.player.setSource(a)
        // The window of a live stream looks like a length as long as nobody knows that it is live.
        it.engine.positionMs = 590_000
        it.engine.durationMs = 600_000
        advanceTimeBy(1_500)
        assertEquals(0, it.progress.durationMs)

        it.engine.becomeReady(durationMs = 600_000, isLive = true)
        assertTrue(it.state.isLive)
        assertEquals(600_000, it.progress.durationMs)
    }

    @Test
    fun playBeforeSourceIsRemembered() = test {
        it.player.play()
        assertFalse("play" in it.engine.calls)
        it.player.setSource(a)
        assertTrue("load a 0 true" in it.engine.calls)
    }

    @Test
    fun loadedIsSentOncePerVideo() = test {
        it.ready(a)
        it.engine.listener.onBuffering()
        assertEquals(PlaybackStatus.Buffering, it.state.status)
        it.engine.becomeReady()
        assertEquals(1, it.events.count { event -> event is PlayerEvent.Loaded })
    }

    @Test
    fun bufferingBeforeFirstReadyIsLoading() = test {
        it.player.setSource(a)
        it.engine.listener.onBuffering()
        assertEquals(PlaybackStatus.Loading, it.state.status)
    }

    @Test
    fun startPositionIsUsedAndShown() = test {
        it.player.setSource(a.copy(startPositionMs = 7_000))
        assertTrue("load a 7000 false" in it.engine.calls)
        assertEquals(7_000, it.progress.positionMs)
    }

    @Test
    fun newSourceClearsTheOldVideo() = test {
        it.ready(a)
        it.engine.listener.onVideoSize(VideoSize(1920, 1080))
        it.engine.listener.onFirstFrame()
        it.engine.listener.onTracks(EngineTracks(audio = listOf(AudioTrack("1", "en", "English")), selectedAudioId = "1"))
        it.player.setSource(b)
        assertNull(it.state.videoSize)
        assertFalse(it.state.hasRenderedFirstFrame)
        assertFalse(it.state.isPlaying)
        assertFalse(it.state.isSeekable)
        assertTrue(it.state.tracks.audio.isEmpty())
        assertEquals(PlaybackProgress(), it.progress)
    }

    @Test
    fun aVideoHasStartedOncePlayedOrMoved() = test {
        it.player.setPlaylist(listOf(a, b, c.copy(startPositionMs = 7_000)))
        it.engine.becomeReady()
        it.engine.listener.onFirstFrame()
        assertFalse(it.state.hasStarted, "only loaded")
        it.player.seekTo(0)
        it.engine.finishSeek(0)
        assertFalse(it.state.hasStarted, "still at the beginning")
        it.player.seekTo(5_000)
        assertFalse(it.state.hasStarted, "the new picture is not there yet")
        it.engine.finishSeek(5_000)
        assertTrue(it.state.hasStarted)

        it.player.next()
        it.player.play()
        assertFalse(it.state.hasStarted, "the next one still loads")
        it.engine.becomeReady()
        it.engine.listener.onIsPlayingChanged(true)
        it.player.pause()
        it.engine.listener.onIsPlayingChanged(false)
        assertTrue(it.state.hasStarted)

        it.player.next()
        assertTrue(it.state.hasStarted, "begins in the middle")
        it.player.stop()
        assertFalse(it.state.hasStarted)
    }

    @Test
    fun stopUnloadsAndPlayLoadsAgain() = test {
        it.ready(a)
        it.player.stop()
        assertEquals(PlaybackStatus.Idle, it.state.status)
        assertFalse(it.state.playWhenReady)
        assertEquals(a, it.state.currentSource)
        it.player.play()
        assertEquals(listOf("a", "a"), it.engine.loads())
        assertEquals(PlaybackStatus.Loading, it.state.status)
    }

    @Test
    fun lateCallbacksAfterStopAreIgnored() = test {
        it.ready(a)
        it.player.stop()
        it.engine.becomeReady()
        it.engine.listener.onBuffering()
        it.engine.listener.onEnded()
        it.engine.listener.onIsPlayingChanged(true)
        it.engine.listener.onFirstFrame()
        assertEquals(PlaybackStatus.Idle, it.state.status)
        assertFalse(it.state.isPlaying)
        assertFalse(it.state.hasRenderedFirstFrame)
    }

    @Test
    fun progressFollowsTheEngineWhilePlaying() = test(PlayerConfig(progressIntervalMs = 100)) {
        it.ready(a)
        it.engine.positionMs = 1_000
        it.engine.bufferedMs = 9_000
        advanceTimeBy(101)
        assertEquals(PlaybackProgress(1_000, 9_000, 60_000), it.progress)
        assertEquals(1_000f / 60_000f, it.progress.fraction)
    }

    @Test
    fun positionNeverPassesTheDuration() = test {
        it.ready(a, durationMs = 1_000)
        it.engine.positionMs = 1_040
        it.engine.bufferedMs = 1_040
        advanceTimeBy(300)
        assertEquals(1_000, it.progress.positionMs)
        assertEquals(1_000, it.progress.bufferedMs)
    }

    // endregion

    // region End and repeat

    @Test
    fun endsAndPlaysAgainFromTheStart() = test {
        it.ready(a, durationMs = 4_000)
        it.engine.listener.onEnded()
        assertEquals(PlaybackStatus.Ended, it.state.status)
        assertFalse(it.state.isPlaying)
        assertEquals(4_000, it.progress.positionMs)
        assertTrue(PlayerEvent.Finished(a) in it.events)

        it.player.play()
        assertEquals(listOf("seek 0", "play"), it.engine.calls.takeLast(2))
        assertEquals(0, it.progress.positionMs)
        it.engine.finishSeek(0)
        assertEquals(PlaybackStatus.Ready, it.state.status)
    }

    @Test
    fun seekingBackFromTheEndLeavesTheEndedState() = test {
        it.ready(a, durationMs = 4_000)
        it.engine.listener.onEnded()
        it.player.seekTo(1_000)
        assertEquals(PlaybackStatus.Buffering, it.state.status)
        it.engine.finishSeek(1_000)
        assertEquals(PlaybackStatus.Ready, it.state.status)
        assertEquals(1_000, it.player.currentPositionMs)
    }

    @Test
    fun playlistAdvancesAndStopsAtTheEnd() = test {
        it.ready(a, b)
        it.engine.listener.onEnded()
        assertEquals(1, it.state.currentIndex)
        assertEquals("load b 0 true", it.engine.calls.last { call -> call.startsWith("load") })
        it.engine.becomeReady()
        it.engine.listener.onEnded()
        assertEquals(PlaybackStatus.Ended, it.state.status)
        assertEquals(1, it.state.currentIndex)
    }

    @Test
    fun repeatAllWrapsAround() = test {
        it.player.setRepeatMode(RepeatMode.All)
        it.ready(a, b, startIndex = 1)
        assertFalse(it.engine.loops)
        it.engine.listener.onEnded()
        assertEquals(0, it.state.currentIndex)
    }

    @Test
    fun shufflePlaysEverythingOnce() = test {
        val sources = List(6) { index -> VideoSource("$index") }
        it.ready(*sources.toTypedArray(), startIndex = 2)
        it.player.setShuffle(true)
        assertEquals(sources[2], it.state.currentSource, "the current one keeps playing")
        assertTrue(it.state.isShuffled && it.state.hasNext && !it.state.hasPrevious)
        val order = checkNotNull(it.state.playOrder)

        repeat(5) { _ ->
            it.engine.listener.onEnded()
            it.engine.becomeReady()
        }
        assertEquals(order.map { index -> "$index" }, it.engine.loads())
        assertFalse(it.state.hasNext)
        it.engine.listener.onEnded()
        assertEquals(PlaybackStatus.Ended, it.state.status)

        // Back again on the same way. The first call only starts the current one over.
        it.player.previous()
        assertEquals(order[5], it.state.currentIndex)
        it.player.previous()
        assertEquals(order[4], it.state.currentIndex)
        it.player.setShuffle(false)
        assertNull(it.state.playOrder)
        assertEquals(order[4] < 5, it.state.hasNext)
    }

    @Test
    fun shuffleStartsANewRoundOnRepeatAll() = test {
        it.ready(a, b, c)
        it.player.setShuffle(true)
        it.player.setRepeatMode(RepeatMode.All)
        val played = MutableList(1) { _ -> it.state.currentIndex }
        repeat(30) { _ ->
            it.player.next()
            played += it.state.currentIndex
        }
        assertTrue(played.zipWithNext().none { (first, second) -> first == second }, "twice in a row: $played")
        assertTrue(played.take(30).chunked(3).all { round -> round.sorted() == listOf(0, 1, 2) }, "not everything once: $played")
    }

    @Test
    fun shuffleSurvivesPlaylistChanges() = test {
        it.player.setShuffle(true)
        assertTrue(it.state.isShuffled)
        it.player.addSource(a)
        it.player.addSource(b)
        it.player.addSource(c, index = 0)
        assertEquals(a, it.state.currentSource)
        assertEquals(listOf(0, 1, 2), it.state.playOrder?.sorted())

        it.player.skipTo(0)
        assertEquals(c, it.state.currentSource)
        assertTrue(it.state.hasPrevious && it.state.hasNext)
        it.player.next()
        assertEquals(b, it.state.currentSource, "the one that has not played yet")

        // The last one of the order goes away, so the player stays on the new last one.
        it.player.removeSource(2)
        assertEquals(c, it.state.currentSource)
        assertFalse(it.state.hasNext)
        it.player.setPlaylist(listOf(a, b, c), startIndex = 1)
        assertEquals(1, it.state.playOrder?.first())
        it.player.setPlaylist(emptyList())
        assertTrue(it.state.isShuffled)
        assertFalse(it.state.hasNext || it.state.hasPrevious)
    }

    @Test
    fun loopingIsLeftToTheEngine() = test {
        it.ready(a)
        assertFalse(it.engine.loops)
        it.player.setRepeatMode(RepeatMode.All)
        assertTrue(it.engine.loops, "one video on repeat-all loops")
        it.player.addSource(b)
        assertFalse(it.engine.loops, "two videos on repeat-all do not")
        it.player.setRepeatMode(RepeatMode.One)
        assertTrue(it.engine.loops)
        it.engine.listener.onLooped()
        assertEquals(1, it.events.count { event -> event == PlayerEvent.Finished(a) })
        assertEquals(PlaybackStatus.Ready, it.state.status)
    }

    // endregion

    // region Seeking

    @Test
    fun seekIsLimitedToTheVideo() = test {
        it.ready(a, durationMs = 10_000)
        it.player.seekTo(99_000)
        it.player.seekTo(-5)
        assertEquals(listOf("seek 10000", "seek 0"), it.engine.calls.takeLast(2))
    }

    @Test
    fun positionShowsTheTargetUntilTheSeekFinishes() = test {
        it.ready(a)
        it.engine.positionMs = 2_000
        it.player.seekTo(30_000)
        assertEquals(30_000, it.progress.positionMs)
        advanceTimeBy(1_000)
        assertEquals(30_000, it.progress.positionMs, "the old position must not flash back")
        it.engine.finishSeek(29_990)
        assertEquals(29_990, it.progress.positionMs)
        assertTrue(PlayerEvent.SeekCompleted(29_990) in it.events)
    }

    @Test
    fun repeatedSeekByAddsUp() = test {
        it.ready(a)
        it.engine.positionMs = 5_000
        it.player.seekBy(10_000)
        it.player.seekBy(10_000)
        assertEquals("seek 25000", it.engine.calls.last())
    }

    @Test
    fun seekWhileLoadingIsPassedOn() = test {
        it.player.setSource(a)
        it.player.seekTo(8_000)
        assertEquals("seek 8000", it.engine.calls.last())
        assertEquals(8_000, it.progress.positionMs)
    }

    @Test
    fun seekIsIgnoredWhenNotSeekable() = test {
        it.player.setSource(a)
        it.engine.becomeReady(durationMs = 0, isLive = true, isSeekable = false)
        it.player.seekTo(5_000)
        assertFalse(it.engine.calls.any { call -> call.startsWith("seek") })
    }

    @Test
    fun liveEdgeOnlyForLiveStreams() = test {
        it.ready(a)
        it.player.seekToLiveEdge()
        assertFalse("live" in it.engine.calls)
        it.player.setSource(b)
        it.engine.becomeReady(isLive = true)
        it.player.seekToLiveEdge()
        assertTrue("live" in it.engine.calls)
    }

    // endregion

    // region Errors

    @Test
    fun errorKeepsThePositionForRetry() = test {
        it.ready(a)
        it.engine.positionMs = 12_000
        val error = PlayerError(PlayerErrorCode.Network, "offline")
        it.engine.listener.onError(error)
        assertEquals(PlaybackStatus.Failed, it.state.status)
        assertEquals(error, it.state.error)
        assertFalse(it.state.isPlaying)
        assertTrue(PlayerEvent.Failed(error) in it.events)

        it.player.retry()
        assertEquals("load a 12000 true", it.engine.calls.last())
        assertNull(it.state.error)
        assertEquals(PlaybackStatus.Loading, it.state.status)
    }

    @Test
    fun seekAfterErrorMovesTheRetryPosition() = test {
        it.ready(a)
        it.engine.listener.onError(PlayerError(PlayerErrorCode.Network, "offline"))
        it.player.seekTo(20_000)
        it.player.play()
        assertEquals("load a 20000 true", it.engine.calls.last())
    }

    @Test
    fun errorDuringLoadCallIsHandled() = test {
        it.player.setSource(a)
        it.engine.listener.onError(PlayerError(PlayerErrorCode.UnsupportedSource, "no"))
        it.engine.listener.onBuffering()
        it.engine.becomeReady()
        assertEquals(PlaybackStatus.Failed, it.state.status)
    }

    @Test
    fun newSourceClearsTheError() = test {
        it.player.setSource(a)
        it.engine.listener.onError(PlayerError(PlayerErrorCode.HttpStatus, "404", 404))
        it.player.setSource(b)
        assertNull(it.state.error)
        assertEquals(PlaybackStatus.Loading, it.state.status)
    }

    // endregion

    // region Playlist

    @Test
    fun badIndexesThrow() = test {
        assertFailsWith<IndexOutOfBoundsException> { it.player.setPlaylist(listOf(a), 1) }
        it.player.setPlaylist(listOf(a, b))
        assertFailsWith<IndexOutOfBoundsException> { it.player.skipTo(2) }
        assertFailsWith<IndexOutOfBoundsException> { it.player.removeSource(-1) }
        assertFailsWith<IndexOutOfBoundsException> { it.player.moveSource(0, 2) }
        assertFailsWith<IndexOutOfBoundsException> { it.player.addSource(c, 3) }
    }

    @Test
    fun emptyPlaylistUnloads() = test {
        it.ready(a, b)
        it.player.setPlaylist(emptyList())
        assertEquals(PlaybackStatus.Idle, it.state.status)
        assertEquals(-1, it.state.currentIndex)
        assertEquals("unload", it.engine.calls.last())
        it.player.next()
        it.player.previous()
        it.player.seekTo(10)
        it.player.retry()
        assertEquals("unload", it.engine.calls.last())
    }

    @Test
    fun addingToAnEmptyPlaylistLoadsIt() = test {
        it.player.addSource(a)
        assertEquals(0, it.state.currentIndex)
        assertEquals(listOf("a"), it.engine.loads())
    }

    @Test
    fun editsKeepTheCurrentVideo() = test {
        it.ready(a, b, c, startIndex = 1)
        it.player.addSource(VideoSource("x"), index = 0)
        assertEquals(b, it.state.currentSource)
        it.player.removeSource(0)
        assertEquals(b, it.state.currentSource)
        it.player.removeSource(2)
        assertEquals(b, it.state.currentSource)
        it.player.addSource(c)
        it.player.moveSource(1, 2)
        assertEquals(listOf(a, c, b), it.state.playlist)
        assertEquals(b, it.state.currentSource)
        it.player.moveSource(0, 2)
        assertEquals(listOf(c, b, a), it.state.playlist)
        assertEquals(b, it.state.currentSource)
        it.player.moveSource(2, 0)
        assertEquals(listOf(a, c, b), it.state.playlist)
        assertEquals(b, it.state.currentSource)
        assertEquals(listOf("b"), it.engine.loads(), "edits must not reload the video")
    }

    @Test
    fun removingTheCurrentVideoLoadsTheNextOne() = test {
        it.ready(a, b)
        it.player.removeSource(0)
        assertEquals(b, it.state.currentSource)
        assertEquals("load b 0 true", it.engine.calls.last())
        it.player.addSource(a, 0)
        it.player.removeSource(1)
        assertEquals(a, it.state.currentSource)
        assertEquals("load a 0 false", it.engine.calls.last(), "nothing left after it, so it pauses")
        it.player.removeSource(0)
        assertEquals(PlaybackStatus.Idle, it.state.status)
    }

    @Test
    fun nextAndPrevious() = test {
        it.ready(a, b)
        assertEquals(true to false, it.engine.navigation)
        it.player.next()
        assertEquals(1, it.state.currentIndex)
        assertEquals(false to true, it.engine.navigation)
        it.player.next()
        assertEquals(1, it.state.currentIndex)
        it.engine.becomeReady()
        it.engine.positionMs = 3_001
        it.player.previous()
        assertEquals("seek 0", it.engine.calls.last())
        it.engine.finishSeek(0)
        it.player.previous()
        assertEquals(0, it.state.currentIndex)
        it.engine.becomeReady()
        it.player.previous()
        assertEquals("seek 0", it.engine.calls.last())
        assertEquals(0, it.state.currentIndex)
    }

    // endregion

    // region Tracks

    private val tracks = EngineTracks(
        video = listOf(VideoTrack("v1", 640, 360, 500_000), VideoTrack("v2", 1280, 720, 2_000_000)),
        audio = listOf(AudioTrack("a1", "en", "English"), AudioTrack("a2", "hi", "Hindi")),
        subtitles = listOf(SubtitleTrack("s1", "en-US", "English"), SubtitleTrack("s2", "hi", "Hindi")),
        selectedAudioId = "a1",
    )

    @Test
    fun preferredLanguagesAreApplied() = test(PlayerConfig(preferredAudioLanguage = "hi", preferredSubtitleLanguage = "en")) {
        it.ready(a)
        it.engine.listener.onTracks(tracks)
        assertEquals("a2", it.state.tracks.selectedAudioId)
        assertTrue("audio a2" in it.engine.calls)
        assertEquals("s1", it.state.tracks.selectedSubtitleId, "en matches en-US")
        assertTrue("subtitle s1" in it.engine.calls)
    }

    @Test
    fun subtitlesAreOffByDefault() = test {
        it.ready(a)
        it.engine.listener.onTracks(tracks)
        assertNull(it.state.tracks.selectedSubtitleId)
        it.engine.listener.onCues(listOf("stray"))
        assertTrue(it.player.cues.value.isEmpty())
    }

    @Test
    fun subtitleChoiceMovesToTheNextVideo() = test {
        it.ready(a, b)
        it.engine.listener.onTracks(tracks)
        it.player.selectSubtitle("s2")
        it.engine.listener.onCues(listOf("नमस्ते", " "))
        assertEquals(listOf("नमस्ते"), it.player.cues.value)
        it.player.next()
        assertTrue(it.player.cues.value.isEmpty())
        assertNull(it.state.tracks.selectedSubtitleId)
        it.engine.listener.onTracks(tracks.copy(subtitles = listOf(SubtitleTrack("other", "hi", "Hindi"))))
        assertEquals("other", it.state.tracks.selectedSubtitleId)
    }

    @Test
    fun turningSubtitlesOffStaysOff() = test(PlayerConfig(preferredSubtitleLanguage = "en")) {
        it.ready(a, b)
        it.engine.listener.onTracks(tracks)
        it.player.selectSubtitle(null)
        it.engine.listener.onTracks(tracks)
        assertNull(it.state.tracks.selectedSubtitleId)
        it.player.next()
        it.engine.listener.onTracks(tracks)
        assertNull(it.state.tracks.selectedSubtitleId)
    }

    @Test
    fun unknownTrackIdsAreIgnored() = test {
        it.ready(a)
        it.engine.listener.onTracks(tracks)
        val before = it.engine.calls.toList()
        it.player.selectAudioTrack("nope")
        it.player.selectSubtitle("nope")
        it.player.setQuality(VideoQuality.Fixed("nope"))
        assertEquals(before, it.engine.calls)
    }

    @Test
    fun fixedQualityBecomesALimitForTheNextVideo() = test {
        it.ready(a, b)
        it.engine.listener.onTracks(tracks)
        it.player.setQuality(VideoQuality.Fixed("v1"))
        it.player.next()
        assertEquals(VideoQuality.Limit(maxHeight = 360), it.state.tracks.quality)
    }

    @Test
    fun fixedQualitySurvivesRetry() = test {
        it.ready(a)
        it.engine.listener.onTracks(tracks)
        it.player.setQuality(VideoQuality.Fixed("v1"))
        it.engine.listener.onError(PlayerError(PlayerErrorCode.Network, "offline"))
        it.player.retry()
        it.engine.calls.clear()
        it.engine.listener.onTracks(tracks)
        assertEquals(listOf("quality Fixed(trackId=v1)"), it.engine.calls)
    }

    // endregion

    // region Subtitle files

    private val vtt = "WEBVTT\n\n00:01.000 --> 00:02.000\nHello\n\n00:03.000 --> 00:04.000\nBye\n"
    private val withFile = a.copy(subtitles = listOf(SubtitleSource("s.vtt", "en", isDefault = true), SubtitleSource("gone.vtt", "hi")))

    @Test
    fun subtitleFileFollowsThePosition() = test {
        it.engine.files["s.vtt"] = vtt
        it.ready(withFile)
        runCurrent()
        assertEquals("external:0", it.state.tracks.selectedSubtitleId)
        assertTrue(it.player.cues.value.isEmpty())
        it.engine.positionMs = 1_000
        advanceTimeBy(101)
        assertEquals(listOf("Hello"), it.player.cues.value)
        it.engine.positionMs = 2_000
        advanceTimeBy(101)
        assertTrue(it.player.cues.value.isEmpty())
        it.player.seekTo(3_500)
        assertEquals(listOf("Bye"), it.player.cues.value, "a seek updates the subtitle at once")
        it.player.selectSubtitle(null)
        assertTrue(it.player.cues.value.isEmpty())
    }

    @Test
    fun missingSubtitleFileDoesNotStopTheVideo() = test {
        it.engine.files["s.vtt"] = vtt
        it.ready(withFile)
        it.player.selectSubtitle("external:1")
        runCurrent()
        assertNull(it.state.tracks.selectedSubtitleId)
        assertEquals(PlaybackStatus.Ready, it.state.status)
        assertTrue(it.events.any { event -> event is PlayerEvent.SubtitleFailed && event.subtitle.uri == "gone.vtt" })
    }

    @Test
    fun subtitleFileAndStreamSubtitlesAreListedTogether() = test {
        it.engine.files["s.vtt"] = vtt
        it.ready(withFile)
        it.engine.listener.onTracks(tracks)
        assertEquals(listOf("external:0", "external:1", "s1", "s2"), it.state.tracks.subtitles.map { track -> track.id })
        it.player.selectSubtitle("s1")
        it.engine.listener.onCues(listOf("from stream"))
        advanceTimeBy(500)
        assertEquals(listOf("from stream"), it.player.cues.value)
    }

    // endregion

    // region Background and release

    @Test
    fun pausesInBackgroundAndResumes() = test {
        it.ready(a)
        it.visibility.set(false)
        assertFalse(it.state.playWhenReady)
        assertEquals("pause", it.engine.calls.last())
        it.visibility.set(true)
        assertTrue(it.state.playWhenReady)
        assertEquals("play", it.engine.calls.last())
    }

    @Test
    fun userPauseInBackgroundIsKept() = test {
        it.ready(a)
        it.visibility.set(false)
        it.player.pause()
        it.visibility.set(true)
        assertFalse(it.state.playWhenReady)
    }

    @Test
    fun pausedVideoStaysPausedAfterBackground() = test {
        it.player.setSource(a)
        it.engine.becomeReady()
        it.visibility.set(false)
        it.visibility.set(true)
        assertFalse(it.state.playWhenReady)
    }

    @Test
    fun keepsPlayingInBackgroundWhenAsked() = test(PlayerConfig(playInBackground = true)) {
        it.ready(a)
        it.visibility.set(false)
        assertTrue(it.state.playWhenReady)
    }

    @Test
    fun keepsPlayingInPictureInPicture() = test {
        it.ready(a)
        it.engine.isInPictureInPicture = true
        it.visibility.set(false)
        assertTrue(it.state.playWhenReady)
    }

    @Test
    fun resumesWhenTheSystemPausedFirst() = test {
        it.ready(a)
        it.engine.listener.onPlayWhenReadyChanged(false, PlayWhenReadyReason.AppInBackground)
        it.visibility.set(false)
        it.visibility.set(true)
        assertTrue(it.state.playWhenReady)
    }

    @Test
    fun unpluggedHeadphonesPauseAndTellTheApp() = test {
        it.ready(a)
        it.engine.listener.onPlayWhenReadyChanged(false, PlayWhenReadyReason.AudioOutputLost)
        assertFalse(it.state.playWhenReady)
        assertTrue(PlayerEvent.AudioOutputLost in it.events)
    }

    @Test
    fun speedAndVolumeAreLimited() = test {
        it.player.setSpeed(9f)
        it.player.setSpeed(0f)
        it.player.setSpeed(Float.NaN)
        assertEquals(0.25f, it.state.speed)
        it.player.setVolume(3f)
        it.player.setMuted(true)
        assertEquals(listOf("speed 4.0", "speed 0.25", "volume 1.0 false", "volume 1.0 true"), it.engine.calls)
        assertEquals(1f, it.state.volume, "mute keeps the volume")
    }

    @Test
    fun nothingHappensAfterRelease() = test {
        it.ready(a, b)
        it.player.release()
        assertFalse(it.visibility.isObserved)
        assertEquals(PlaybackStatus.Idle, it.state.status)
        val calls = it.engine.calls.toList()
        it.player.play()
        it.player.pause()
        it.player.seekTo(5)
        it.player.next()
        it.player.setSource(c)
        it.player.stop()
        it.player.release()
        it.engine.listener.onError(PlayerError(PlayerErrorCode.Unknown, "late"))
        assertEquals(calls, it.engine.calls)
        assertEquals(PlaybackStatus.Idle, it.state.status)
    }

    // endregion
}
