@file:OptIn(ExperimentalTestApi::class, InternalComposeTracingApi::class)

package io.github.saifullah.nurani.kinelark.compose

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Composer
import androidx.compose.runtime.CompositionTracer
import androidx.compose.runtime.InternalComposeTracingApi
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import io.github.saifullah.nurani.kinelark.Chapter
import io.github.saifullah.nurani.kinelark.VideoSource
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.flow.update

/** Counts which composables run again. A phone has to do all of this while it also decodes a video. */
class RecompositionTest {

    /** Counts how often each composable of this library runs. */
    private class Counter : CompositionTracer {
        val runs = mutableMapOf<String, Int>()

        override fun isTraceInProgress() = true

        override fun traceEventStart(key: Int, dirty1: Int, dirty2: Int, info: String) {
            // The content of a list row is inlined into the function of Compose that adds the rows.
            val name = if ("itemsIndexed" in info) "row" else info.substringBefore(" (").substringAfter(PACKAGE, missingDelimiterValue = "")
            // The collect functions run as a part of the composable that calls them.
            if (name.isEmpty() || "Test" in name || name.startsWith("collect")) return
            runs[name] = (runs[name] ?: 0) + 1
        }

        override fun traceEventEnd() = Unit

        private companion object {
            const val PACKAGE = "nurani.kinelark.compose."
        }
    }

    private fun check(
        content: @Composable (FakePlayer) -> Unit,
        player: FakePlayer = FakePlayer(),
        body: ComposeUiTest.(FakePlayer, () -> Map<String, Int>) -> Unit,
    ) = runComposeUiTest {
        setContent { content(player) }
        waitForIdle()
        val counter = Counter()
        Composer.setTracer(counter)
        try {
            body(player) { counter.runs }
        } finally {
            Composer.setTracer(null)
        }
    }

    /** Four new positions per second, as the player reports them. */
    private fun ComposeUiTest.playFor(player: FakePlayer, seconds: Int) = repeat(seconds * 4) {
        player.progress.update { it.copy(positionMs = it.positionMs + 250, bufferedMs = it.bufferedMs + 250) }
        waitForIdle()
    }

    private val controls: @Composable (FakePlayer) -> Unit = {
        KinelarkControls(
            player = it,
            state = rememberVideoViewState(),
            modifier = Modifier.size(360.dp, 220.dp),
            options = ControlOptions(hideAfterMs = 10_000_000, showSeekButtons = true),
        )
    }

    @Test
    fun playingChangesOnlyTheTime() = check(controls) { player, runs ->
        playFor(player, seconds = 10)
        assertEquals(mapOf("TimeText" to 10), runs())
    }

    @Test
    fun chaptersChangeOnlyWhenTheNextOneBegins() {
        val source = VideoSource("a.mp4", chapters = listOf(Chapter(0, "One"), Chapter(5_000, "Two")))
        check(controls, FakePlayer(FakePlayer.playing().copy(playlist = listOf(source))).apply { seekTo(0) }) { player, runs ->
            playFor(player, seconds = 10)
            onNodeWithText("Two").assertIsDisplayed()
            assertEquals(1, runs()["ChapterText"], "ran: ${runs()}")
            assertEquals(10, runs()["TimeText"])
            val others = runs() - "TimeText"
            assertTrue(others.values.all { it == 1 }, "ran: $others")
            val names = others.keys.map { it.substringBefore(".<anonymous>") }.toSet()
            assertEquals(emptySet(), names - setOf("TimeAndChapter", "ChapterText", "TimeLabel", "internal.Icon"))
        }
    }

    @Test
    fun songsChangeOnlyTheTimes() = check({ KinelarkAudio(it, Modifier.size(390.dp, 780.dp)) }) { player, runs ->
        playFor(player, seconds = 10)
        assertEquals(mapOf("TimeText" to 20), runs(), "the elapsed and the remaining time")
    }

    @Test
    fun miniPlayerOnlyDraws() = check({ KinelarkMiniPlayer(it) }) { player, runs ->
        playFor(player, seconds = 10)
        assertEquals(emptyMap(), runs())
    }

    @Test
    fun playlistFollowsOnlyItsItems() = check({ KinelarkPlaylist(it, Modifier.size(390.dp, 500.dp)) }) { player, runs ->
        playFor(player, seconds = 10)
        player.setVolume(0.5f)
        waitForIdle()
        assertEquals(emptyMap(), runs())
    }

    @Test
    fun nextSongChangesOnlyTwoRows() {
        val album = FakePlayer(FakePlayer.playing().copy(playlist = List(6) { VideoSource("$it.mp3") }))
        check({ KinelarkPlaylist(it, Modifier.size(390.dp, 500.dp)) }, album) { player, runs ->
            player.next()
            waitForIdle()
            assertEquals(2, runs()["row"], "ran: ${runs()}")
        }
    }

    @Test
    fun draggingChangesOnlyTheTimes() = check(controls) { _, runs ->
        val bar = onNodeWithContentDescription("Position")
        bar.performTouchInput { down(percentOffset(0.2f, 0.5f)) }
        repeat(60) { step ->
            bar.performTouchInput { moveTo(percentOffset(0.2f + step * 0.01f, 0.5f)) }
            waitForIdle()
        }
        bar.performTouchInput { up() }
        waitForIdle()
        val texts = setOf("TimeText", "ScrubBubble", "ScrubPreview", "KinelarkControls.<anonymous>")
        val others = runs().filterKeys { it !in texts }
        // The start and the end change a few parts. The moves in between change none.
        assertTrue(others.values.all { it <= 6 }, "ran too often: $others")
        assertTrue(runs().filterKeys { it in texts }.values.all { it <= 62 }, "ran too often: ${runs()}")
    }

    @Test
    fun hiddenChangesRunNothing() = check(controls) { player, runs ->
        repeat(10) { step ->
            player.state.update { it.copy(volume = step / 10f) }
            waitForIdle()
        }
        assertEquals(emptyMap(), runs())
    }

    /** Apps like to build a list right in the call, which makes a new one with the same content every time. */
    @Test
    fun equalListsRunNothing() {
        fun ads() = listOf(TimebarMarker(30_000))
        fun chapters() = listOf(60_000L)
        fun speeds() = listOf(1f, 2f)
        var count by mutableIntStateOf(0)
        check({ player ->
            Column {
                BasicText("Seen $count times")
                Timebar(player, Modifier.width(300.dp), markers = ads(), chapterBreaks = chapters())
                SpeedButton(player, speeds = speeds())
            }
        }) { _, runs ->
            count = 5
            waitForIdle()
            onNodeWithText("Seen 5 times").assertIsDisplayed()
            assertEquals(emptyMap(), runs())
        }
    }

    @Test
    fun pausingChangesOnlyThePlayButton() = check(controls) { player, runs ->
        player.pause()
        waitForIdle()
        val changed = runs().keys.map { it.substringBefore(".<anonymous>") }.toSet()
        assertEquals(emptySet(), changed - setOf("PlayPauseButton", "HideControlsLater", "internal.ControlButton", "internal.PlayIcon", "internal.Icon"))
    }
}
