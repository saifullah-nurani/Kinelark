@file:OptIn(ExperimentalTestApi::class)

package io.github.saifullah.nurani.kinelark.compose

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasStateDescription
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.dp
import io.github.saifullah.nurani.kinelark.Chapter
import io.github.saifullah.nurani.kinelark.PlaybackProgress
import io.github.saifullah.nurani.kinelark.Tracks
import io.github.saifullah.nurani.kinelark.VideoQuality
import io.github.saifullah.nurani.kinelark.VideoSource
import io.github.saifullah.nurani.kinelark.VideoTrack
import io.github.saifullah.nurani.kinelark.compose.internal.fractionOf
import io.github.saifullah.nurani.kinelark.compose.internal.keyStep
import io.github.saifullah.nurani.kinelark.compose.internal.msAtFraction
import io.github.saifullah.nurani.kinelark.compose.internal.segmentAt
import io.github.saifullah.nurani.kinelark.compose.internal.segmentFractions
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class TimebarTest {

    // ----- pure helpers -----

    @Test
    fun msAtFractionClampsAndScales() {
        assertEquals(0L, msAtFraction(-1f, 1_000))
        assertEquals(1_000L, msAtFraction(2f, 1_000))
        assertEquals(500L, msAtFraction(0.5f, 1_000))
        assertEquals(0L, msAtFraction(0.5f, 0))
    }

    @Test
    fun fractionOfClamps() {
        assertEquals(0f, fractionOf(100, 0))
        assertEquals(0.5f, fractionOf(500, 1_000))
        assertEquals(1f, fractionOf(2_000, 1_000))
    }

    @Test
    fun segmentFractionsDedupesAndSorts() {
        assertEquals(listOf(0f, 1f), segmentFractions(emptyList(), 1_000))
        assertEquals(listOf(0f, 1f), segmentFractions(listOf(500), 0))
        // 0 and 1000 fall on the ends and are dropped; 500 appears twice.
        assertEquals(listOf(0f, 0.25f, 0.5f, 1f), segmentFractions(listOf(250, 500, 500, 0, 1_000), 1_000))
    }

    @Test
    fun segmentAtFindsTheChapter() {
        val segments = listOf(0f, 0.25f, 0.5f, 1f)
        assertEquals(listOf(0, 1, 1, 2, 2), listOf(0f, 0.25f, 0.4f, 0.5f, 1f).map { segmentAt(segments, it) })
        assertEquals(-1, segmentAt(listOf(0f, 1f), 0.5f))
    }

    @Test
    fun screenReadersHearTheChapter() = runComposeUiTest {
        val source = VideoSource("a.mp4", chapters = listOf(Chapter(0, "The bridge"), Chapter(90_000, "The chase")))
        val player = FakePlayer(FakePlayer.paused().copy(playlist = listOf(source)))
        setContent { Timebar(player) }
        fun state() = onNodeWithContentDescription("Position").fetchSemanticsNode().config[SemanticsProperties.StateDescription]
        player.seekTo(30_000)
        waitForIdle()
        assertEquals("0:30 / 3:20, The bridge", state())
        player.seekTo(100_000)
        waitForIdle()
        assertEquals("1:40 / 3:20, The chase", state())
    }

    @Test
    fun keyStepFitsTheLength() {
        assertEquals(10_000L, keyStep(3_600_000))
        assertEquals(1_000L, keyStep(20_000))
        assertEquals(1L, keyStep(5))
    }

    // ----- the Timebar -----

    @Test
    fun tapSeeks() = runComposeUiTest {
        val seeks = mutableListOf<Long>()
        val scrubs = mutableListOf<Long?>()
        setContent { Timebar(0, 200_000, onSeek = { seeks += it }, onScrub = { scrubs += it }, modifier = Modifier.size(360.dp, 40.dp)) }
        onNodeWithContentDescription("Position").performTouchInput { down(center); up() }
        assertTrue(abs(seeks.single() - 100_000) < 500, "seek was $seeks")
        assertEquals(emptyList(), scrubs)
    }

    @Test
    fun verticalDragScrollsTheListAround() = runComposeUiTest {
        val seeks = mutableListOf<Long>()
        val scroll = ScrollState(0)
        val state = TimebarState()
        setContent {
            Column(Modifier.size(360.dp, 200.dp).verticalScroll(scroll)) {
                Spacer(Modifier.height(100.dp))
                Timebar(0, 200_000, onSeek = { seeks += it }, state = state)
                Spacer(Modifier.height(400.dp))
            }
        }
        // Slanted, as a thumb does it.
        onNodeWithContentDescription("Position").performTouchInput { swipe(center, center + Offset(-30f, -300f), durationMillis = 120) }
        waitForIdle()
        assertTrue(scroll.value > 0, "the list did not scroll")
        assertEquals(emptyList(), seeks)
        assertFalse(state.isScrubbing)
        assertFalse(state.isPressed)
    }

    @Test
    fun sidewaysDragDoesNotScrollTheList() = runComposeUiTest {
        val seeks = mutableListOf<Long>()
        val scroll = ScrollState(0)
        setContent {
            Column(Modifier.size(360.dp, 200.dp).horizontalScroll(scroll)) {
                Timebar(0, 200_000, onSeek = { seeks += it }, modifier = Modifier.size(700.dp, 40.dp))
            }
        }
        onNodeWithContentDescription("Position").performTouchInput { swipe(Offset(300f, centerY), Offset(100f, centerY)) }
        assertEquals(0, scroll.value)
        assertEquals(1, seeks.size)
    }

    @Test
    fun restingFingerPicksThePosition() = runComposeUiTest {
        val state = TimebarState()
        setContent { Timebar(0, 200_000, onSeek = {}, state = state, modifier = Modifier.size(360.dp, 40.dp)) }
        val bar = onNodeWithContentDescription("Position")
        bar.performTouchInput { down(center) }
        assertFalse(state.isScrubbing)
        mainClock.advanceTimeBy(300)
        assertTrue(state.isScrubbing)
        assertTrue(abs(assertNotNull(state.scrubPositionMs) - 100_000) < 500)
        bar.performTouchInput { up() }
        assertFalse(state.isScrubbing)
    }

    @Test
    fun tapDoesNotReachTheCardAround() = runComposeUiTest {
        var opened = 0
        setContent {
            Box(Modifier.clickable { opened++ }) { Timebar(0, 200_000, onSeek = {}, modifier = Modifier.size(360.dp, 40.dp)) }
        }
        onNodeWithContentDescription("Position").performTouchInput { down(center); up() }
        assertEquals(0, opened)
    }

    @Test
    fun handleStaysAfterASeek() = runComposeUiTest {
        val state = TimebarState()
        var position by mutableStateOf(10_000L)
        setContent { Timebar(position, 200_000, onSeek = {}, state = state, modifier = Modifier.size(360.dp, 40.dp)) }
        fun shown() = state.shownPosition(PlaybackProgress(position, 0, 200_000))
        mainClock.autoAdvance = false
        onNodeWithContentDescription("Position").performTouchInput { down(center); up() }
        mainClock.advanceTimeBy(100)
        assertTrue(abs(shown() - 100_000) < 500, "the handle jumped back to ${shown()}")
        // The player has arrived. From here on its position counts.
        position = 99_000
        mainClock.advanceTimeBy(50)
        assertEquals(99_000, shown())
        // An app that ignores the seek gets the real position back.
        onNodeWithContentDescription("Position").performTouchInput { down(center); up() }
        mainClock.advanceTimeBy(700)
        assertEquals(99_000, shown())
    }

    @Test
    fun arrowKeysMoveThePosition() = runComposeUiTest {
        val player = FakePlayer(FakePlayer.playing())
        setContent { Timebar(player, Modifier.size(360.dp, 40.dp)) }
        val bar = onNodeWithContentDescription("Position")
        bar.requestFocus()
        bar.performKeyInput {
            pressKey(Key.DirectionRight)
            pressKey(Key.DirectionRight)
            pressKey(Key.DirectionLeft)
        }
        assertEquals(listOf("seekTo 75000", "seekTo 85000", "seekTo 75000"), player.calls)
    }

    @Test
    fun previewShowsTheDraggedTime() = runComposeUiTest {
        setContent {
            Timebar(
                positionMs = 0,
                durationMs = 200_000,
                onSeek = {},
                modifier = Modifier.size(360.dp, 40.dp),
                preview = { BasicText("at ${it / 1_000} s") },
            )
        }
        val bar = onNodeWithContentDescription("Position")
        bar.performTouchInput { down(center); moveBy(Offset(-60f, 0f)); moveTo(center) }
        onNodeWithText("at 100 s").assertExists()
        bar.performTouchInput { up() }
        onNodeWithText("at 100 s").assertDoesNotExist()
    }

    @Test
    fun followsThePlayer() = runComposeUiTest {
        val player = FakePlayer(FakePlayer.playing())
        setContent { Timebar(player, Modifier.size(360.dp, 40.dp)) }
        val bar = onNodeWithContentDescription("Position")
        bar.assert(hasStateDescription("1:05 / 3:20"))
        player.progress.value = PlaybackProgress(66_100, 90_000, 200_000)
        waitForIdle()
        bar.assert(hasStateDescription("1:06 / 3:20"))
        bar.performTouchInput { down(center); up() }
        assertEquals(1, player.calls.size)
        // A live stream without a past cannot be moved.
        player.state.value = FakePlayer.playing().copy(isSeekable = false)
        waitForIdle()
        bar.assertIsNotEnabled()
        bar.performTouchInput { down(center); up() }
        assertEquals(1, player.calls.size)
    }

    @Test
    fun seeksOnceWhenReleased() = runComposeUiTest {
        val seeks = mutableListOf<Long>()
        val state = TimebarState()
        setContent {
            Timebar(65_000, 200_000, onSeek = { seeks += it }, bufferedMs = 90_000, state = state, modifier = Modifier.size(360.dp, 40.dp))
        }
        val bar = onNodeWithContentDescription("Position")
        bar.performTouchInput { down(percentOffset(0.25f, 0.5f)); moveTo(percentOffset(0.5f, 0.5f)) }
        assertEquals(emptyList(), seeks)
        val scrub = state.scrubPositionMs
        assertNotNull(scrub)
        assertTrue(abs(scrub - 100_000) < 2_000, "scrub was $scrub")
        bar.performTouchInput { moveTo(percentOffset(0.75f, 0.5f)); up() }
        assertEquals(1, seeks.size)
        assertTrue(abs(seeks.single() - 152_000) < 4_000, "seek was ${seeks.single()}")
        assertEquals(null, state.scrubPositionMs)
    }

    @Test
    fun dragPastTheEdgesStaysInside() = runComposeUiTest {
        val seeks = mutableListOf<Long>()
        setContent { Timebar(0, 200_000, onSeek = { seeks += it }, modifier = Modifier.size(360.dp, 40.dp)) }
        val bar = onNodeWithContentDescription("Position")
        bar.performTouchInput { swipe(center, percentOffset(1.4f, 0.5f)) }
        bar.performTouchInput { swipe(center, percentOffset(-0.4f, 0.5f)) }
        assertEquals(listOf(200_000L, 0L), seeks)
    }

    @Test
    fun screenReadersCanSeek() = runComposeUiTest {
        val seeks = mutableListOf<Long>()
        setContent { Timebar(0, 200_000, onSeek = { seeks += it }, modifier = Modifier.size(360.dp, 40.dp)) }
        onNodeWithContentDescription("Position").performSemanticsAction(SemanticsActions.SetProgress) { it(30_000f) }
        assertEquals(listOf(30_000L), seeks)
    }

    @Test
    fun disabledIgnoresTouches() = runComposeUiTest {
        val seeks = mutableListOf<Long>()
        setContent { Timebar(0, 200_000, onSeek = { seeks += it }, enabled = false, modifier = Modifier.size(360.dp, 40.dp)) }
        onNodeWithContentDescription("Position").performTouchInput { swipe(centerLeft, centerRight) }
        assertEquals(emptyList(), seeks)
    }

    @Test
    fun everyScrubberShapeAndAnimationRenders() = runComposeUiTest {
        val shapes = listOf(
            ScrubberShape.Circle,
            ScrubberShape.Pill,
            ScrubberShape.Diamond,
            ScrubberShape.Square,
            ScrubberShape.None,
            ScrubberShape.Custom { color, center, radius -> drawCircle(color, radius, center) },
        )
        val animations = TimebarAnimation.entries
        setContent {
            Column {
                shapes.forEachIndexed { index, shape ->
                    Timebar(
                        positionMs = 50_000,
                        durationMs = 100_000,
                        onSeek = {},
                        bufferedMs = 70_000,
                        scrubber = shape,
                        animation = animations[index % animations.size],
                        markers = listOf(TimebarMarker(20_000, MarkerKind.Ad), TimebarMarker(80_000, MarkerKind.Highlight)),
                        chapterBreaks = listOf(33_000, 66_000),
                        modifier = Modifier.size(300.dp, 32.dp),
                    )
                }
            }
        }
        onAllNodesWithContentDescription("Position").assertCountEquals(shapes.size)
    }

    @Test
    fun removingTheBarDuringADragEndsIt() = runComposeUiTest {
        val seeks = mutableListOf<Long>()
        val state = TimebarState()
        var isShown by mutableStateOf(true)
        setContent {
            Box(Modifier.size(360.dp, 40.dp)) {
                if (isShown) Timebar(0, 200_000, onSeek = { seeks += it }, state = state)
            }
        }
        onNodeWithContentDescription("Position").performTouchInput { down(center); moveBy(Offset(40f, 0f)) }
        assertTrue(state.isScrubbing)
        isShown = false
        waitForIdle()
        assertFalse(state.isScrubbing)
        assertEquals(emptyList(), seeks)
    }

    @Test
    fun everyPartOfTheVideoCanBeReplaced() = runComposeUiTest {
        setContent {
            KinelarkVideo(
                FakePlayer(FakePlayer.paused()),
                Modifier.size(360.dp, 220.dp),
                controls = { BasicText("my controls") },
                overlay = { BasicText("my overlay") },
                surface = { BasicText("my surface") },
            )
        }
        for (part in listOf("my controls", "my overlay", "my surface")) onNodeWithText(part).assertExists()
    }

    // ----- building blocks -----

    @Test
    fun playPauseButtonPlays() = runComposeUiTest {
        val player = FakePlayer(FakePlayer.paused())
        setContent { PlayPauseButton(player) }
        onNodeWithContentDescription("Play").performClick()
        assertEquals(listOf("play"), player.calls)
        onNodeWithContentDescription("Pause").assertIsDisplayed()
    }

    @Test
    fun muteButtonToggles() = runComposeUiTest {
        val player = FakePlayer(FakePlayer.playing())
        setContent { MuteButton(player) }
        onNodeWithContentDescription("Mute").performClick()
        assertTrue(player.state.value.isMuted)
        onNodeWithContentDescription("Turn sound on").performClick()
        assertFalse(player.state.value.isMuted)
    }

    @Test
    fun seekButtonsJump() = runComposeUiTest {
        val player = FakePlayer(FakePlayer.playing())
        setContent {
            Row {
                SeekBackButton(player)
                SeekForwardButton(player)
            }
        }
        onNodeWithContentDescription("Rewind").performClick()
        onNodeWithContentDescription("Fast forward").performClick()
        assertEquals(listOf("seekBy -10000", "seekBy 10000"), player.calls)
    }

    @Test
    fun fullscreenButtonTogglesState() = runComposeUiTest {
        val view = VideoViewState()
        setContent { FullscreenButton(view) }
        onNodeWithContentDescription("Fullscreen").performClick()
        assertTrue(view.isFullscreen)
    }

    @Test
    fun timeLabelShowsPositionAndDuration() = runComposeUiTest {
        val player = FakePlayer(FakePlayer.playing())
        setContent { TimeLabel(player) }
        onNodeWithText("1:05 / 3:20").assertIsDisplayed()
    }

    @Test
    fun liveIndicatorShows() = runComposeUiTest {
        val player = FakePlayer(FakePlayer.paused().copy(isLive = true))
        setContent { LiveIndicator(player) }
        onNodeWithText("LIVE").performClick()
        assertEquals(listOf("live"), player.calls)
    }

    @Test
    fun skipButtonsReflectThePlaylist() = runComposeUiTest {
        val player = FakePlayer(FakePlayer.paused().copy(playlist = listOf(VideoSource("a"), VideoSource("b")), currentIndex = 0))
        setContent {
            Row {
                PreviousButton(player)
                NextButton(player)
            }
        }
        onNodeWithContentDescription("Previous video").assertIsNotEnabled()
        onNodeWithContentDescription("Next video").performClick()
        assertEquals(listOf("skipTo 1"), player.calls)
    }

    @Test
    fun settingsPanelPicksTracks() = runComposeUiTest {
        val player = FakePlayer(
            FakePlayer.paused().copy(
                tracks = Tracks(video = listOf(VideoTrack("v1", 1280, 720, null), VideoTrack("v0", 640, 360, null))),
            ),
        )
        setContent { PlayerSettingsPanel(player) }
        onNodeWithText("Quality").performClick()
        onNodeWithText("360p").performClick()
        assertEquals(VideoQuality.Fixed("v0"), player.state.value.tracks.quality)
    }

    @Test
    fun controlsSeekButtonsAndMarkers() = runComposeUiTest {
        val player = FakePlayer(FakePlayer.paused())
        setContent {
            KinelarkControls(
                player,
                VideoViewState(),
                Modifier.size(360.dp, 220.dp),
                options = ControlOptions(
                    showSeekButtons = true,
                    markers = listOf(TimebarMarker(30_000)),
                    chapterBreaks = listOf(100_000),
                    scrubber = ScrubberShape.Pill,
                    timebarAnimation = TimebarAnimation.Pop,
                ),
            )
        }
        onNodeWithContentDescription("Rewind").performClick()
        onNodeWithContentDescription("Fast forward").performClick()
        assertEquals(listOf("seekBy -10000", "seekBy 10000"), player.calls)
        onNodeWithContentDescription("Position").assertIsDisplayed()
    }
}
