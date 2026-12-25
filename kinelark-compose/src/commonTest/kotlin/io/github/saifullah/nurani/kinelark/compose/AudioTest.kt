@file:OptIn(ExperimentalTestApi::class)

package io.github.saifullah.nurani.kinelark.compose

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasStateDescription
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.percentOffset
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.saifullah.nurani.kinelark.Chapter
import io.github.saifullah.nurani.kinelark.PlaybackStatus
import io.github.saifullah.nurani.kinelark.PlayerError
import io.github.saifullah.nurani.kinelark.PlayerErrorCode
import io.github.saifullah.nurani.kinelark.PlayerState
import io.github.saifullah.nurani.kinelark.RepeatMode
import io.github.saifullah.nurani.kinelark.VideoMetadata
import io.github.saifullah.nurani.kinelark.VideoSource
import io.github.saifullah.nurani.kinelark.compose.internal.ArtworkCache
import io.github.saifullah.nurani.kinelark.compose.internal.ImageLoader
import io.github.saifullah.nurani.kinelark.compose.internal.asBackgroundLike
import io.github.saifullah.nurani.kinelark.compose.internal.mainColor
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.update

class AudioTest {

    private val songs = listOf(
        VideoSource("a.mp3", metadata = VideoMetadata(title = "First song", artist = "Someone")),
        VideoSource("b.mp3", metadata = VideoMetadata(title = "Second song", artist = "Someone else")),
        VideoSource("c.mp3"),
    )

    private fun songPlayer(change: (PlayerState) -> PlayerState = { it }) = FakePlayer(change(FakePlayer.paused().copy(playlist = songs)))

    private fun ComposeUiTest.click(label: String) = onNodeWithContentDescription(label).performClick()

    // ----- the big player -----

    @Test
    fun showsAndControlsTheSong() = runComposeUiTest {
        val player = songPlayer()
        setContent { KinelarkAudio(player, Modifier.size(390.dp, 780.dp)) }
        for (text in listOf("First song", "Someone", "1:05", "-2:15")) onNodeWithText(text).assertIsDisplayed()
        onNodeWithContentDescription("Cover").assertIsDisplayed()
        onNodeWithContentDescription("Previous").assertIsNotEnabled()
        click("Play")
        click("Next")
        onNodeWithText("Second song").assertIsDisplayed()
        click("Pause")
        assertEquals(listOf("play", "skipTo 1", "pause"), player.calls)
    }

    @Test
    fun shuffleAndRepeatSayWhatTheyDo() = runComposeUiTest {
        val player = songPlayer()
        setContent { KinelarkAudio(player, Modifier.size(390.dp, 780.dp)) }
        val repeat = onNodeWithContentDescription("Repeat")
        for ((mode, text) in listOf(RepeatMode.Off to "Off", RepeatMode.All to "All", RepeatMode.One to "One", RepeatMode.Off to "Off")) {
            assertEquals(mode, player.state.value.repeatMode)
            repeat.assert(hasStateDescription(text))
            repeat.performClick()
        }
        val shuffle = onNodeWithContentDescription("Shuffle")
        shuffle.assert(hasStateDescription("Off"))
        shuffle.performClick()
        shuffle.assert(hasStateDescription("On"))
        assertTrue(player.state.value.isShuffled)
    }

    @Test
    fun speechHasItsOwnButtons() = runComposeUiTest {
        val player = songPlayer()
        setContent { KinelarkAudio(player, Modifier.size(390.dp, 780.dp), AudioOptions.Speech) }
        click("Rewind")
        click("Fast forward")
        assertEquals(listOf("seekBy -15000", "seekBy 15000"), player.calls)
        for (speed in listOf(1f, 1.25f, 1.5f, 2f, 0.75f, 1f)) {
            assertEquals(speed, player.state.value.speed)
            click("Speed")
        }
        onNodeWithText("1.25×").assertIsDisplayed()
        onAllNodesWithContentDescription("Next").assertCountEquals(0)
        onAllNodesWithContentDescription("Shuffle").assertCountEquals(0)
    }

    @Test
    fun namesTheChapterBetweenTheTimes() = runComposeUiTest {
        val book = VideoSource("a.mp3", chapters = listOf(Chapter(0, "Prologue"), Chapter(100_000, "The letter")))
        val player = FakePlayer(FakePlayer.paused().copy(playlist = listOf(book)))
        setContent { KinelarkAudio(player, Modifier.size(390.dp, 780.dp), AudioOptions.Speech) }
        onNodeWithText("Prologue").assertIsDisplayed()
        onNodeWithContentDescription("Position").performTouchInput { down(percentOffset(0.2f, 0.5f)); moveTo(percentOffset(0.8f, 0.5f)) }
        waitForIdle()
        onNodeWithText("The letter").assertIsDisplayed()
    }

    @Test
    fun errorsExplainAndPlayTriesAgain() = runComposeUiTest {
        val player = songPlayer {
            it.copy(playWhenReady = true, status = PlaybackStatus.Failed, error = PlayerError(PlayerErrorCode.SourceNotFound, "log"))
        }
        setContent { KinelarkAudio(player, Modifier.size(390.dp, 780.dp)) }
        onNodeWithText("This item is not available.").assertIsDisplayed()
        click("Play")
        assertEquals(listOf("play"), player.calls)
        waitForIdle()
        onNodeWithText("1:05").assertIsDisplayed()
    }

    @Test
    fun liveRadioHasNoSeekBar() = runComposeUiTest {
        val player = songPlayer { it.copy(isLive = true, isSeekable = false) }
        setContent { KinelarkAudio(player, Modifier.size(390.dp, 780.dp)) }
        onNodeWithText("LIVE").assertIsDisplayed()
        onAllNodesWithContentDescription("Position").assertCountEquals(0)
    }

    @Test
    fun everythingFitsInEverySpace() = runComposeUiTest {
        val player = songPlayer()
        var width by mutableStateOf(390.dp)
        var height by mutableStateOf(780.dp)
        var fontScale by mutableStateOf(1f)
        setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f, fontScale)) {
                KinelarkAudio(player, Modifier.size(width, height), AudioOptions(showSpeed = true, showSeekButtons = true))
            }
        }
        val sizes = listOf(390.dp to 780.dp, 320.dp to 480.dp, 320.dp to 300.dp, 800.dp to 360.dp, 600.dp to 330.dp, 1280.dp to 800.dp, 800.dp to 1280.dp)
        for ((w, h) in sizes) for (scale in listOf(1f, 1.3f)) {
            width = w
            height = h
            fontScale = scale
            waitForIdle()
            for (label in listOf("Play", "Next", "Previous", "Rewind", "Fast forward", "Shuffle", "Speed", "Repeat", "Position")) {
                onNodeWithContentDescription(label).assertInside(w, h, "$label in $w x $h at font scale $scale")
            }
        }
    }

    private fun SemanticsNodeInteraction.assertInside(width: Dp, height: Dp, what: String) {
        val bounds = getUnclippedBoundsInRoot()
        assertTrue(bounds.left >= 0.dp && bounds.top >= 0.dp && bounds.right <= width && bounds.bottom <= height, "$what is at $bounds")
        assertTrue(bounds.right - bounds.left >= 40.dp && bounds.bottom - bounds.top >= 40.dp, "$what is too small: $bounds")
    }

    @Test
    fun onATabletTheTextsStayNearTheCover() = runComposeUiTest {
        val player = songPlayer { it.copy(playWhenReady = true, isPlaying = true) }
        setContent { KinelarkAudio(player, Modifier.requiredSize(800.dp, 1150.dp)) }
        val cover = onNodeWithContentDescription("Cover").getUnclippedBoundsInRoot()
        val title = onNodeWithText("First song").getUnclippedBoundsInRoot()
        val gap = title.top - cover.bottom
        assertTrue(gap in 16.dp..80.dp, "$gap between the cover and the title")
    }

    @Test
    fun partsCanBeReplaced() = runComposeUiTest {
        setContent {
            KinelarkAudio(
                songPlayer(),
                Modifier.size(390.dp, 780.dp),
                header = { BasicText("my header") },
                footer = { BasicText("my footer") },
                artwork = { BasicText("my cover") },
            )
        }
        for (part in listOf("my header", "my footer", "my cover")) onNodeWithText(part).assertIsDisplayed()
        onAllNodesWithContentDescription("Cover").assertCountEquals(0)
    }

    // ----- mini player and playlist -----

    @Test
    fun miniPlayerOpensAndPlays() = runComposeUiTest {
        val player = songPlayer()
        var opened = 0
        setContent { KinelarkMiniPlayer(player, Modifier.size(360.dp, 64.dp), onClick = { opened++ }) }
        onNodeWithText("First song").performClick()
        assertEquals(1, opened)
        click("Play")
        click("Next")
        assertEquals(1, opened, "the buttons must not open the player")
        assertEquals(listOf("play", "skipTo 1"), player.calls)
        onNodeWithText("Second song").assertIsDisplayed()
        player.state.update { it.copy(status = PlaybackStatus.Failed, error = PlayerError(PlayerErrorCode.Network, "log")) }
        onNodeWithText("No connection. Check your internet and try again.").assertIsDisplayed()
    }

    @Test
    fun miniPlayerHidesWithoutAnItem() = runComposeUiTest {
        setContent { KinelarkMiniPlayer(FakePlayer(PlayerState())) }
        onAllNodesWithContentDescription("Play").assertCountEquals(0)
    }

    @Test
    fun playlistMarksTheCurrentItem() = runComposeUiTest {
        val player = songPlayer()
        setContent { KinelarkPlaylist(player, Modifier.size(390.dp, 500.dp)) }
        onNodeWithText("First song").assertIsSelected()
        onNodeWithText("Second song").assertIsNotSelected()
        onNodeWithText("Unknown title").performClick()
        assertEquals(listOf("skipTo 2", "play"), player.calls)
        onNodeWithText("Unknown title").assertIsSelected()
        onNodeWithText("First song").assertIsNotSelected()
    }

    @Test
    fun shuffleAndSpeedWorkOnTheirOwn() = runComposeUiTest {
        val player = songPlayer()
        setContent {
            Row {
                ShuffleButton(player)
                SpeedButton(player, speeds = listOf(1f, 3f))
            }
        }
        click("Shuffle")
        assertTrue(player.state.value.isShuffled)
        click("Speed")
        assertEquals(3f, player.state.value.speed)
        // A speed from elsewhere goes to the first one of the list.
        player.setSpeed(0.6f)
        waitForIdle()
        onAllNodesWithText("0.6×").assertCountEquals(1)
        click("Speed")
        assertEquals(1f, player.state.value.speed)
    }

    // ----- colours -----

    /** 4.5 is the limit for small text in the accessibility guidelines. */
    @Test
    fun aCoverInSeveralPlacesLoadsOnce() = runComposeUiTest {
        val gate = CompletableDeferred<Unit>()
        var loads = 0
        val loader = ImageLoader { _, _ ->
            loads++
            gate.await()
            ImageBitmap(1, 1)
        }
        val covers = mutableListOf<ImageBitmap?>()
        var isFirstShown by mutableStateOf(true)
        setContent {
            for (place in 0 until 3) {
                if (place > 0 || isFirstShown) LaunchedEffect(place) { covers += ArtworkCache.load("test://shared", 1, loader) }
            }
        }
        waitForIdle()
        assertEquals(1, loads)

        // The one that loads goes away. The others must not wait forever.
        isFirstShown = false
        waitForIdle()
        assertEquals(2, loads)

        gate.complete(Unit)
        waitUntil { covers.size == 2 }
        assertEquals(2, loads)
        assertSame(covers[0], covers[1])
    }

    @Test
    fun theLastCoverStaysOnlyForAMoment() = runComposeUiTest {
        val gates = mapOf("fast" to CompletableDeferred<Unit>(), "slow" to CompletableDeferred())
        val loader = ImageLoader { uri, _ ->
            gates[uri]?.await()
            if (uri == "broken") error("cannot be read")
            ImageBitmap(uri.length, 1)
        }
        var uri by mutableStateOf<String?>("a")
        var cover: ImageBitmap? = null
        setContent { cover = rememberArtwork(uri, 2, loader).value }
        waitUntil { cover?.width == 1 }

        mainClock.autoAdvance = false
        fun show(next: String?) {
            uri = next
            mainClock.advanceTimeBy(100)
        }
        show("fast")
        assertEquals(1, cover?.width, "no gap while the next one is on its way")
        gates.getValue("fast").complete(Unit)
        mainClock.advanceTimeBy(50)
        assertEquals(4, cover?.width)

        show("slow")
        mainClock.advanceTimeBy(300)
        assertEquals(null, cover, "the cover of another song must not stay")

        show("a")
        assertEquals(1, cover?.width, "is still in the cache")
        show("broken")
        assertEquals(null, cover)
        show("a")
        show(null)
        assertEquals(null, cover)
    }

    @Test
    fun theBackgroundTakesTheStrongestHue() {
        fun cover(base: Color, extra: Color, share: Float): Color {
            val image = ImageBitmap(100, 100)
            val canvas = Canvas(image)
            canvas.drawRect(0f, 0f, 100f, 100f, Paint().apply { color = base })
            canvas.drawRect(0f, 0f, 100f, 100f * share, Paint().apply { color = extra })
            return image.mainColor()
        }

        val green = Color(0xFF1E4B39)
        assertSimilar(green, cover(green, Color(0xFFF2C6B4), 0.3f))
        // Both ends of the colour wheel are red.
        assertSimilar(Color(0xFFCC1111), cover(Color(0xFFCC1112), Color(0xFFCC1110), 0.5f))
        // A spot of colour on a grey cover is enough, a line is not.
        assertSimilar(Color.Blue, cover(Color.Black, Color.Blue, 0.1f))
        assertSimilar(Color.Gray, cover(Color.Gray, Color.Gray, 0.5f))
    }

    private fun assertSimilar(expected: Color, actual: Color) {
        val difference = maxOf(abs(expected.red - actual.red), abs(expected.green - actual.green), abs(expected.blue - actual.blue))
        assertTrue(difference < 0.02f, "expected $expected but was $actual")
    }

    @Test
    fun textIsReadableOnEveryCover() {
        fun contrast(a: Color, b: Color): Float {
            val light = maxOf(a.luminance(), b.luminance())
            val dark = minOf(a.luminance(), b.luminance())
            return (light + 0.05f) / (dark + 0.05f)
        }
        val covers = listOf(Color.Red, Color.Green, Color.Blue, Color.Yellow, Color.Cyan, Color.Magenta, Color.White, Color.Black, Color.Gray, Color(0xFFFF8800))
        for (colors in listOf(ControlColors(), ControlColors.Light)) for (cover in covers) {
            val background = cover.asBackgroundLike(colors.menu)
            val quiet = colors.content.copy(alpha = 0.72f)
            val shown = Color(
                red = quiet.red * 0.72f + background.red * 0.28f,
                green = quiet.green * 0.72f + background.green * 0.28f,
                blue = quiet.blue * 0.72f + background.blue * 0.28f,
            )
            assertTrue(contrast(shown, background) >= 4.5f, "text on $cover: ${contrast(shown, background)}")
            assertTrue(contrast(colors.accent, background) >= 3f, "accent on $cover: ${contrast(colors.accent, background)}")
        }
    }
}
