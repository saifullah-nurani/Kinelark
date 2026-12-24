@file:OptIn(ExperimentalTestApi::class)

package io.github.saifullah.nurani.kinelark.compose

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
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
import io.github.saifullah.nurani.kinelark.Chapter
import io.github.saifullah.nurani.kinelark.KinelarkPlayer
import io.github.saifullah.nurani.kinelark.PlaybackProgress
import io.github.saifullah.nurani.kinelark.PlaybackStatus
import io.github.saifullah.nurani.kinelark.PlayerConfig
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
import io.github.saifullah.nurani.kinelark.compose.internal.isWholeScreenInPictureInPicture
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotSame
import kotlin.test.assertTrue
import kotlinx.coroutines.flow.update

class ControlsTest {

    private fun controls(
        state: PlayerState = FakePlayer.paused(),
        options: ControlOptions = ControlOptions(),
        body: ComposeUiTest.(FakePlayer, VideoViewState) -> Unit,
    ) = runComposeUiTest {
        val player = FakePlayer(state)
        val view = VideoViewState()
        setContent { KinelarkControls(player, view, Modifier.size(width = 360.dp, height = 220.dp), options) }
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
    fun comeBackWhenSomethingElsePauses() = controls(FakePlayer.playing()) { player, view ->
        mainClock.advanceTimeBy(4_000)
        assertFalse(view.areControlsVisible)
        // For example headphones that are pulled out.
        player.pause()
        waitForIdle()
        onNodeWithContentDescription("Play").assertIsDisplayed()
    }

    @Test
    fun comeBackWhenTheFloatingWindowWasClosed() = runComposeUiTest {
        val player = FakePlayer()
        val view = VideoViewState()
        var isInWindow by mutableStateOf(false)
        // The window of Android has no controls.
        setContent { if (!isInWindow) KinelarkControls(player, view, Modifier.size(width = 360.dp, height = 220.dp)) }
        mainClock.advanceTimeBy(4_000)
        assertFalse(view.areControlsVisible)

        isInWindow = true
        waitForIdle()
        player.pause()
        waitForIdle()
        isInWindow = false
        waitForIdle()
        onNodeWithContentDescription("Play").assertIsDisplayed()
    }

    @Test
    fun aPausedVideoCanBeginWithoutControls() = runComposeUiTest {
        val view = VideoViewState().apply { areControlsVisible = false }
        setContent { KinelarkControls(FakePlayer(FakePlayer.paused()), view, Modifier.size(width = 360.dp, height = 220.dp)) }
        waitForIdle()
        assertFalse(view.areControlsVisible)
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
    fun everyFurtherTapJumpsAgain() = controls { player, view ->
        mainClock.autoAdvance = false
        val video = onNodeWithContentDescription("Video")
        fun tap(x: Float) {
            video.performTouchInput { down(percentOffset(x, 0.3f)); up() }
            mainClock.advanceTimeBy(100)
        }
        repeat(4) { tap(0.9f) }
        assertEquals(List(3) { "seekBy 10000" }, player.calls)
        onNodeWithText("+30 s").assertExists()
        // They would cover the time in a narrow video.
        onAllNodesWithContentDescription("Play").assertCountEquals(0)
        onNodeWithContentDescription("Mute").assertIsDisplayed()
        // The other side starts again from zero.
        repeat(2) { tap(0.1f) }
        assertEquals("seekBy -10000", player.calls.last())
        onNodeWithText("-10 s").assertExists()
        assertTrue(view.areControlsVisible)
        mainClock.advanceTimeBy(1_500)
        onAllNodesWithText("-10 s").assertCountEquals(0)
        onNodeWithContentDescription("Play").assertIsDisplayed()
    }

    @Test
    fun theMiddleDoesNotJump() = controls { player, view ->
        mainClock.autoAdvance = false
        val video = onNodeWithContentDescription("Video")
        fun tap(x: Float) = video.performTouchInput { down(percentOffset(x, 0.3f)); up() }
        tap(0.5f)
        // Nothing to wait for there.
        assertFalse(view.areControlsVisible)
        tap(0.5f)
        assertTrue(view.areControlsVisible)
        assertEquals(emptyList(), player.calls)
    }

    @Test
    fun chapterOpensItsList() = controls(film()) { player, _ ->
        onNodeWithText("The bridge").performClick()
        onNode(row("The bridge")).assertIsSelected()
        onNodeWithText("1:30").assertIsDisplayed()
        onNodeWithText("The chase").performClick()
        assertEquals(listOf("seekTo 90000"), player.calls)
        waitForIdle()
        onAllNodesWithText("The bridge").assertCountEquals(0)
        onNodeWithText("The chase").assertIsDisplayed()

        click("Settings")
        onNodeWithText("Chapters").assertIsDisplayed()
        onNodeWithText("Speed").assertIsDisplayed()
    }

    @Test
    fun aNarrowVideoHasRoomForTheWholeName() = controls(film()) { _, _ ->
        val name = onNodeWithText("The bridge", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val time = onNodeWithText("1:05 / 3:20", useUnmergedTree = true).getUnclippedBoundsInRoot()
        assertTrue(name.bottom <= time.top, "the name ends at ${name.bottom}, the time starts at ${time.top}")
    }

    @Test
    fun aLongListOpensAtTheCurrentChapter() {
        val chapters = List(40) { Chapter(it * 5_000L, "Part $it") }
        controls(FakePlayer.paused().copy(playlist = listOf(VideoSource("a.mp4", chapters = chapters)))) { player, _ ->
            player.seekTo(180_000)
            waitForIdle()
            onNodeWithText("Part 36").performClick()
            onNode(row("Part 36")).assertIsDisplayed().assertIsSelected()
        }
    }

    @Test
    fun draggingNamesTheChapterBelowTheFinger() = controls(film()) { _, _ ->
        val bar = onNodeWithContentDescription("Position")
        bar.performTouchInput { down(percentOffset(0.2f, 0.5f)); moveTo(percentOffset(0.8f, 0.5f)) }
        waitForIdle()
        onNodeWithText("The chase").assertIsDisplayed()
        // The label beside the time makes room like the buttons.
        onAllNodesWithText("The bridge").assertCountEquals(0)
        bar.performTouchInput { moveTo(percentOffset(0.2f, 0.5f)) }
        waitForIdle()
        onNodeWithText("The bridge").assertIsDisplayed()
        bar.performTouchInput { up() }
    }

    @Test
    fun chapterAppearsTogetherWithTheTime() = controls(film()) { player, _ ->
        player.progress.value = PlaybackProgress(0, 0, 0)
        waitForIdle()
        onAllNodesWithText("The bridge").assertCountEquals(0)
        player.progress.value = PlaybackProgress(0, 0, 200_000)
        waitForIdle()
        onNodeWithText("The bridge").assertIsDisplayed()
    }

    @Test
    fun chapterCanBeHidden() = runComposeUiTest {
        setContent {
            KinelarkControls(FakePlayer(film()), VideoViewState(), Modifier.size(360.dp, 220.dp), ControlOptions(showChapter = false))
        }
        onAllNodesWithText("The bridge").assertCountEquals(0)
    }

    /** In the open list. The label beside the time has the same text. */
    private fun row(chapter: String) = hasText(chapter) and isSelectable()

    private fun film() = FakePlayer.paused().copy(
        playlist = listOf(VideoSource("a.mp4", chapters = listOf(Chapter(90_000, "The chase"), Chapter(0, "The bridge")))),
    )

    @Test
    fun tapWorksAtOnceWithoutSeeking() = controls(FakePlayer.paused().copy(isSeekable = false)) { _, view ->
        mainClock.autoAdvance = false
        onNodeWithContentDescription("Video").performTouchInput { down(topLeft); up() }
        assertFalse(view.areControlsVisible)
    }

    @Test
    fun touchingAButtonKeepsTheControls() = controls(FakePlayer.playing()) { _, view ->
        mainClock.advanceTimeBy(2_000)
        click("Mute")
        mainClock.advanceTimeBy(2_000)
        assertTrue(view.areControlsVisible)
        mainClock.advanceTimeBy(1_500)
        assertFalse(view.areControlsVisible)
    }

    @Test
    fun buttonsMakeRoomWhileDragging() = controls { _, _ ->
        val bar = onNodeWithContentDescription("Position")
        bar.performTouchInput { down(percentOffset(0.75f, 0.5f)); moveTo(center) }
        waitForIdle()
        // Otherwise the bubble above the handle would cover half of an icon.
        for (label in listOf("Play", "Mute", "Fullscreen")) onAllNodesWithContentDescription(label).assertCountEquals(0)
        // The time has to stay: a preview may be just a picture.
        onNodeWithText("1:40 / 3:20").assertIsDisplayed()
        bar.performTouchInput { up() }
        waitForIdle()
        for (label in listOf("Play", "Mute", "Fullscreen")) onNodeWithContentDescription(label).assertIsDisplayed()
    }

    @Test
    fun subtitlesStayAboveTheControls() = runComposeUiTest {
        val player = FakePlayer(FakePlayer.paused())
        player.cues.value = listOf("Hello")
        val view = VideoViewState()
        setContent { KinelarkVideo(player, Modifier.size(360.dp, 220.dp), view, surface = {}) }
        waitForIdle()
        val buttons = onNodeWithContentDescription("Mute").getUnclippedBoundsInRoot()
        val raised = onNodeWithText("Hello").getUnclippedBoundsInRoot()
        assertTrue(raised.bottom <= buttons.top, "text ends at ${raised.bottom}, buttons start at ${buttons.top}")
        view.areControlsVisible = false
        waitForIdle()
        assertTrue(onNodeWithText("Hello").getUnclippedBoundsInRoot().bottom > raised.bottom)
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
    fun buttonsKeepTheirPlaceWhileTheNextVideoLoads() = controls(
        FakePlayer.paused().copy(playlist = listOf(VideoSource("a"), VideoSource("b"), VideoSource("c"))),
        ControlOptions(showSeekButtons = true),
    ) { player, _ ->
        fun place(label: String) = onNodeWithContentDescription(label).getUnclippedBoundsInRoot()
        val places = listOf("Next video", "Rewind").associateWith(::place)
        player.state.update {
            it.copy(currentIndex = 1, status = PlaybackStatus.Loading, isSeekable = false, hasRenderedFirstFrame = false)
        }
        waitForIdle()
        // Otherwise a second tap on "Next" would hit another button.
        for ((label, before) in places) assertEquals(before, place(label), label)

        // Now it is known that this one cannot be seeked, for example a live stream.
        player.state.update { it.copy(status = PlaybackStatus.Ready, isLive = true) }
        waitForIdle()
        onAllNodesWithContentDescription("Rewind").assertCountEquals(0)
        player.state.update { it.copy(status = PlaybackStatus.Buffering) }
        waitForIdle()
        onAllNodesWithContentDescription("Rewind").assertCountEquals(0)
    }

    @Test
    fun anEmptyPlayerHasNoSeekButtons() = controls(PlayerState(), ControlOptions(showSeekButtons = true)) { _, _ ->
        onNodeWithContentDescription("Play").assertIsDisplayed()
        onAllNodesWithContentDescription("Rewind").assertCountEquals(0)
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
    fun topBarStartsBesideTheWindowButtons() = controls { _, view ->
        fun places() = List(2) { onAllNodesWithContentDescription("Exit fullscreen")[it].getUnclippedBoundsInRoot().left }
        click("Fullscreen")
        val (arrow, corner) = places()
        view.windowButtons = WindowInsets(left = 66.dp)
        waitForIdle()
        assertEquals(listOf(arrow + 66.dp, corner), places())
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
    fun verySmallVideosShowOnlyTheTitle() = runComposeUiTest {
        val film = VideoSource("a.mp4", metadata = VideoMetadata(title = "Film", artist = "Studio"))
        val player = FakePlayer(FakePlayer.paused().copy(playlist = listOf(film)))
        val view = VideoViewState()
        var width by mutableStateOf(320.dp)
        setContent { KinelarkControls(player, view, Modifier.size(width, width * 9 / 16)) }
        onNodeWithText("Studio").assertIsDisplayed()

        width = 200.dp
        waitForIdle()
        onNodeWithText("Film").assertIsDisplayed()
        onAllNodesWithText("Studio").assertCountEquals(0)
    }

    @Test
    fun posterStaysUntilTheVideoStarts() = runComposeUiTest {
        val player = FakePlayer(FakePlayer.paused().copy(hasRenderedFirstFrame = false, hasStarted = false))
        setContent {
            KinelarkVideo(player, Modifier.size(320.dp, 180.dp), poster = { BasicText("poster") }, controls = null, surface = {})
        }
        val poster = onAllNodesWithText("poster")
        poster.assertCountEquals(1)

        // It can be black, so it is not better than the poster.
        player.state.update { it.copy(hasRenderedFirstFrame = true) }
        waitForIdle()
        poster.assertCountEquals(1)

        player.state.update { it.copy(hasStarted = true) }
        waitForIdle()
        poster.assertCountEquals(0)

        // The next one begins in the middle and still loads.
        player.state.update { it.copy(hasRenderedFirstFrame = false) }
        waitForIdle()
        poster.assertCountEquals(1)
    }

    @Test
    fun placeholderComesAndGoesBehindTheWindow() = runComposeUiTest {
        // On Android the whole app is in the floating window.
        if (isWholeScreenInPictureInPicture) return@runComposeUiTest
        val view = VideoViewState()
        var hasPlaceholder by mutableStateOf(true)
        setContent {
            KinelarkVideo(
                FakePlayer(), Modifier.size(320.dp, 180.dp), view, controls = null, surface = {},
                pictureInPicturePlaceholder = if (hasPlaceholder) { { PictureInPicturePlaceholder(view) } } else null,
            )
        }
        val button = onAllNodesWithText("Bring it back")
        button.assertCountEquals(0)

        view.isInPictureInPicture = true
        waitForIdle()
        button.assertCountEquals(1)
        assertTrue(view.hasPictureInPicturePlaceholder)

        // The window flies back and covers it.
        view.isReturningFromPictureInPicture = true
        waitForIdle()
        button.assertCountEquals(0)

        // Without one, iOS shows its own text.
        view.isReturningFromPictureInPicture = false
        hasPlaceholder = false
        waitForIdle()
        button.assertCountEquals(0)
        assertFalse(view.hasPictureInPicturePlaceholder)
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
    fun aNewConfigKeepsThePlace() = runComposeUiTest {
        var config by mutableStateOf(PlayerConfig())
        lateinit var player: KinelarkPlayer
        setContent {
            player = rememberKinelarkPlayer(config) { setPlaylist(listOf(VideoSource("a"), VideoSource("b"))) }
        }
        val old = runOnIdle {
            player.skipTo(1)
            player.seekTo(5_000)
            player
        }
        config = PlayerConfig(mixWithOthers = true)
        runOnIdle {
            assertNotSame(old, player)
            assertEquals(1, player.state.value.currentIndex)
            assertEquals(5_000, player.currentPositionMs)
        }
    }

    @Test
    fun aNewConfigWithOtherVideosStartsWithThose() {
        val sources = listOf(VideoSource("a"), VideoSource("b"))
        val old = FakePlayer(FakePlayer.playing().copy(playlist = sources, currentIndex = 1))
        val new = FakePlayer(PlayerState()).apply { setPlaylist(sources.reversed()) }
        SavedPlayback().apply {
            restoreTo(old)
            restoreTo(new)
        }
        assertEquals(emptyList(), new.calls)
    }

    @Test
    fun timeFormat() {
        assertEquals("0:00", formatTime(-5))
        assertEquals("0:07", formatTime(7_999))
        assertEquals("12:30", formatTime(750_000))
        assertEquals("1:02:03", formatTime(3_723_000))
    }
}
