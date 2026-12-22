@file:OptIn(ExperimentalTestApi::class)

package io.github.saifullah.nurani.kinelark.compose

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.dp
import io.github.saifullah.nurani.kinelark.Tracks
import io.github.saifullah.nurani.kinelark.VideoQuality
import io.github.saifullah.nurani.kinelark.VideoSource
import io.github.saifullah.nurani.kinelark.VideoTrack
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

    // ----- the Timebar -----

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
