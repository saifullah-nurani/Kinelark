@file:OptIn(ExperimentalTestApi::class)

package io.github.saifullah.nurani.kinelark.compose

import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.dp
import io.github.saifullah.nurani.kinelark.AudioTrack
import io.github.saifullah.nurani.kinelark.PlaybackProgress
import io.github.saifullah.nurani.kinelark.PlaybackStatus
import io.github.saifullah.nurani.kinelark.PlayerError
import io.github.saifullah.nurani.kinelark.PlayerErrorCode
import io.github.saifullah.nurani.kinelark.PlayerState
import io.github.saifullah.nurani.kinelark.SubtitleTrack
import io.github.saifullah.nurani.kinelark.Tracks
import io.github.saifullah.nurani.kinelark.VideoMetadata
import io.github.saifullah.nurani.kinelark.VideoQuality
import io.github.saifullah.nurani.kinelark.VideoSource
import io.github.saifullah.nurani.kinelark.VideoTrack
import io.github.saifullah.nurani.kinelark.compose.internal.formatTime
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ControlsTest {

    private fun controls(
        state: PlayerState = FakePlayer.paused(),
        body: ComposeUiTest.(FakePlayer, VideoViewState) -> Unit,
    ) = runComposeUiTest {
        val player = FakePlayer(state)
        val view = VideoViewState()
        setContent { KinelarkControls(player, view, Modifier.size(width = 360.dp, height = 220.dp)) }
        body(player, view)
    }

    private fun ComposeUiTest.click(label: String) = onNodeWithContentDescription(label).performClick()

    @Test
    fun playAndPause() = controls { player, _ ->
        click("Play")
        click("Pause")
        assertEquals(listOf("play", "pause"), player.calls)
        onNodeWithContentDescription("Play").assertIsDisplayed()
    }

    @Test
    fun replayAfterTheEnd() = controls(FakePlayer.playing().copy(status = PlaybackStatus.Ended, isPlaying = false)) { player, _ ->
        click("Play again")
        assertEquals(listOf("play"), player.calls)
    }

    @Test
    fun hideAfterAWhileOnlyWhenPlaying() = controls { player, view ->
        mainClock.advanceTimeBy(10_000)
        assertTrue(view.areControlsVisible)
        player.play()
        mainClock.advanceTimeBy(2_000)
        assertTrue(view.areControlsVisible)
        mainClock.advanceTimeBy(1_500)
        assertFalse(view.areControlsVisible)
        waitForIdle()
        onAllNodesWithContentDescription("Pause").assertCountEquals(0)
    }

    @Test
    fun comeBackAtTheEnd() = controls(FakePlayer.playing()) { player, view ->
        mainClock.advanceTimeBy(4_000)
        assertFalse(view.areControlsVisible)
        player.state.value = player.state.value.copy(status = PlaybackStatus.Ended, isPlaying = false)
        waitForIdle()
        onNodeWithContentDescription("Play again").assertIsDisplayed()
    }

    @Test
    fun tapHidesAndShows() = controls { _, view ->
        onNodeWithContentDescription("Video").performTouchInput { down(topLeft); up() }
        mainClock.advanceTimeBy(500)
        assertFalse(view.areControlsVisible)
        onNodeWithContentDescription("Video").performSemanticsAction(SemanticsActions.OnClick)
        assertTrue(view.areControlsVisible)
    }

    @Test
    fun doubleTapJumps() = controls { player, _ ->
        val video = onNodeWithContentDescription("Video")
        video.performTouchInput { doubleClick(percentOffset(0.1f, 0.3f)) }
        video.performTouchInput { doubleClick(percentOffset(0.9f, 0.3f)) }
        assertEquals(listOf("seekBy -10000", "seekBy 10000"), player.calls)
    }

    @Test
    fun doubleTapDoesNothingWhenSeekingIsImpossible() = controls(FakePlayer.paused().copy(isSeekable = false)) { player, _ ->
        onNodeWithContentDescription("Video").performTouchInput { doubleClick(percentOffset(0.9f, 0.3f)) }
        assertEquals(emptyList(), player.calls)
        onAllNodesWithContentDescription("Position").assertCountEquals(0)
    }

    @Test
    fun dragOnTheSeekBarSeeksOnceAtTheEnd() = controls { player, _ ->
        onNodeWithText("1:05 / 3:20").assertIsDisplayed()
        onNodeWithContentDescription("Position").performTouchInput { down(percentOffset(0.25f, 0.5f)); moveTo(percentOffset(0.5f, 0.5f)) }
        assertEquals(emptyList(), player.calls)
        onNodeWithText("1:40 / 3:20").assertIsDisplayed()
        onNodeWithContentDescription("Position").performTouchInput { moveTo(percentOffset(0.75f, 0.5f)); up() }
        val target = player.calls.single().removePrefix("seekTo ").toLong()
        assertTrue(abs(target - 152_000) < 3_000, "was $target")
    }

    @Test
    fun dragPastTheEdgesStaysInsideTheVideo() = controls { player, _ ->
        val bar = onNodeWithContentDescription("Position")
        bar.performTouchInput { swipe(center, percentOffset(1.4f, 0.5f)) }
        bar.performTouchInput { swipe(center, percentOffset(-0.4f, 0.5f)) }
        assertEquals(listOf("seekTo 200000", "seekTo 0"), player.calls)
    }

    @Test
    fun screenReadersCanSeek() = controls { player, _ ->
        onNodeWithContentDescription("Position").performSemanticsAction(SemanticsActions.SetProgress) { it(30_000f) }
        assertEquals(listOf("seekTo 30000"), player.calls)
    }

    @Test
    fun mute() = controls { player, _ ->
        click("Mute")
        assertTrue(player.state.value.isMuted)
        click("Turn sound on")
        assertFalse(player.state.value.isMuted)
    }

    @Test
    fun playlistButtons() = controls(
        FakePlayer.paused().copy(playlist = listOf(VideoSource("a", metadata = VideoMetadata(title = "First")), VideoSource("b"))),
    ) { player, _ ->
        onNodeWithText("First").assertIsDisplayed()
        onNodeWithContentDescription("Previous video").assertIsNotEnabled()
        click("Next video")
        onNodeWithContentDescription("Next video").assertIsNotEnabled()
        click("Previous video")
        assertEquals(listOf("skipTo 1", "skipTo 0"), player.calls)
    }

    @Test
    fun menuChangesEverySetting() = controls(
        FakePlayer.paused().copy(
            tracks = Tracks(
                video = listOf(VideoTrack("v1", 1280, 720, null), VideoTrack("v0", 640, 360, null)),
                audio = listOf(AudioTrack("a0", "en", "English"), AudioTrack("a1", "hi", "Hindi")),
                subtitles = listOf(SubtitleTrack("s0", "en", "English")),
                selectedAudioId = "a0",
            ),
        ),
    ) { player, _ ->
        fun choose(setting: String, choice: String) {
            click("Settings")
            onNodeWithText(setting).performClick()
            onNodeWithText(choice).performScrollTo().performClick()
            onAllNodesWithText(setting).assertCountEquals(0)
        }
        choose("Quality", "360p")
        choose("Speed", "1.5×")
        choose("Audio", "Hindi")
        choose("Subtitles", "English")
        val state = player.state.value
        assertEquals(VideoQuality.Fixed("v0"), state.tracks.quality)
        assertEquals(1.5f, state.speed)
        assertEquals("a1", state.tracks.selectedAudioId)
        assertEquals("s0", state.tracks.selectedSubtitleId)

        click("Settings")
        onNodeWithText("Subtitles").performClick()
        onNodeWithText("English").assertIsSelected()
        onNodeWithText("Off").performClick()
        assertEquals(null, player.state.value.tracks.selectedSubtitleId)
    }

    @Test
    fun menuKeepsTheControlsOpen() = controls(FakePlayer.playing()) { _, view ->
        click("Settings")
        mainClock.advanceTimeBy(10_000)
        assertTrue(view.areControlsVisible)
        onNodeWithContentDescription("Close").performTouchInput { down(topLeft); up() }
        onAllNodesWithText("Speed").assertCountEquals(0)
    }

    @Test
    fun errorsExplainAndRetry() = controls(
        FakePlayer.paused().copy(status = PlaybackStatus.Failed, error = PlayerError(PlayerErrorCode.Network, "details for the log")),
    ) { player, _ ->
        onNodeWithText("No connection. Check your internet and try again.").assertIsDisplayed()
        onAllNodesWithText("details for the log").assertCountEquals(0)
        onAllNodesWithContentDescription("Play").assertCountEquals(0)
        onNodeWithText("Try again").performClick()
        assertEquals(listOf("play"), player.calls)
    }

    @Test
    fun loadingAppearsOnlyAfterAMoment() = controls(FakePlayer.playing()) { player, _ ->
        mainClock.autoAdvance = false
        fun wait(ms: Long) {
            player.state.value = player.state.value.copy(status = PlaybackStatus.Buffering, isPlaying = false)
            mainClock.advanceTimeBy(ms)
        }
        wait(150)
        onAllNodesWithContentDescription("Loading").assertCountEquals(0)
        wait(400)
        onAllNodesWithContentDescription("Loading").assertCountEquals(1)
        player.state.value = FakePlayer.playing()
        mainClock.advanceTimeBy(100)
        onAllNodesWithContentDescription("Loading").assertCountEquals(0)
    }

    @Test
    fun liveBadgeGoesToTheNewestPoint() = controls(FakePlayer.paused().copy(isLive = true)) { player, _ ->
        onNodeWithText("LIVE").performClick()
        assertEquals(listOf("live"), player.calls)
        player.progress.value = PlaybackProgress(195_000, 200_000, 200_000)
        waitForIdle()
        onNodeWithText("LIVE").assertIsNotEnabled()
        onAllNodesWithText("1:05 / 3:20").assertCountEquals(0)
    }

    @Test
    fun fullscreenButtonChangesTheState() = controls { _, view ->
        click("Fullscreen")
        assertTrue(view.isFullscreen)
        // One in the corner and the arrow at the top.
        onAllNodesWithContentDescription("Exit fullscreen").assertCountEquals(2)
        onAllNodesWithContentDescription("Exit fullscreen")[0].performClick()
        assertFalse(view.isFullscreen)
    }

    @Test
    fun smallViewsStillWork() = runComposeUiTest {
        val player = FakePlayer(FakePlayer.paused())
        var width by mutableStateOf(160.dp)
        setContent { KinelarkControls(player, VideoViewState(), Modifier.size(width, 90.dp)) }
        onNodeWithContentDescription("Play").assertIsDisplayed()
        width = 40.dp
        waitForIdle()
        onNodeWithContentDescription("Play").performClick()
        assertEquals(listOf("play"), player.calls)
    }

    @Test
    fun subtitles() = runComposeUiTest {
        val player = FakePlayer()
        setContent {
            BasicText("behind")
            SubtitleView(player)
        }
        player.cues.value = listOf("First line", "नमस्ते")
        waitForIdle()
        onNodeWithText("First line").assertIsDisplayed()
        onNodeWithText("नमस्ते").assertIsDisplayed()
        player.cues.value = emptyList()
        waitForIdle()
        onAllNodesWithText("First line").assertCountEquals(0)
    }

    @Test
    fun placeIsRestoredInANewPlayer() {
        val sources = listOf(VideoSource("a"), VideoSource("b"))
        val old = FakePlayer(FakePlayer.playing().copy(playlist = sources, currentIndex = 1))
        val saved = SavedPlayback().apply { restoreTo(old) }.current()
        assertEquals(SavedPlayback.Place(1, 65_000, true), saved)

        val new = FakePlayer(PlayerState()).apply { setPlaylist(sources) }
        SavedPlayback(saved).restoreTo(new)
        assertEquals(listOf("skipTo 1", "seekTo 65000", "play"), new.calls)

        // Another playlist: leave the new player alone.
        val shorter = FakePlayer(PlayerState()).apply { setPlaylist(sources.take(1)) }
        SavedPlayback(saved).restoreTo(shorter)
        assertEquals(emptyList(), shorter.calls)
    }

    @Test
    fun timeFormat() {
        assertEquals("0:00", formatTime(-5))
        assertEquals("0:07", formatTime(7_999))
        assertEquals("12:30", formatTime(750_000))
        assertEquals("1:02:03", formatTime(3_723_000))
    }
}
