package io.github.saifullah.nurani.kinelark.compose

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.coerceAtLeast
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.saifullah.nurani.kinelark.KinelarkPlayer
import io.github.saifullah.nurani.kinelark.compose.internal.LoadingRing
import io.github.saifullah.nurani.kinelark.compose.internal.PlayAction
import io.github.saifullah.nurani.kinelark.compose.internal.playAction

/**
 * A complete audio player: cover, title, artist, seek bar, times and buttons.
 *
 * ```kotlin
 * val player = rememberKinelarkPlayer(PlayerConfig(contentType = ContentType.Music, playInBackground = true)) {
 *     setPlaylist(songs)
 * }
 * KinelarkAudio(player, Modifier.fillMaxSize())
 * ```
 *
 * The texts and the cover come from `VideoSource.metadata`. In a wide space the cover moves to the left of
 * the buttons. While a song plays, only the two times recompose, once a second.
 *
 * It fills its whole space with the background, so add the window insets with [contentModifier].
 *
 * @param header Shown at the top, for example a button that closes the player.
 * @param footer Shown at the bottom, for example a button that opens the playlist.
 * @param artwork Replaces the cover, for example to load it with your own image library.
 * @param contentModifier Applied inside the background, for example `Modifier.safeDrawingPadding()`.
 */
@Composable
public fun KinelarkAudio(
    player: KinelarkPlayer,
    modifier: Modifier = Modifier,
    options: AudioOptions = AudioOptions(),
    colors: ControlColors = ControlColors(),
    strings: ControlStrings = ControlStrings.Audio,
    contentModifier: Modifier = Modifier,
    header: (@Composable RowScope.() -> Unit)? = null,
    footer: (@Composable RowScope.() -> Unit)? = null,
    artwork: @Composable () -> Unit = {
        Artwork(player, Modifier.fillMaxSize(), RoundedCornerShape(14.dp), colors, strings.artwork)
    },
) {
    val background = if (options.tintBackground) Modifier.artworkBackground(player, colors.menu) else Modifier
    // Time runs from left to right in every language.
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        BoxWithConstraints(modifier.then(background).then(contentModifier), contentAlignment = Alignment.Center) {
            if (maxWidth > maxHeight && maxWidth >= 540.dp) {
                // The buttons need 340 dp beside it.
                val coverSize = minOf(maxHeight - 48.dp, maxWidth - 404.dp, 520.dp).coerceAtLeast(0.dp)
                Row(
                    Modifier.padding(horizontal = 24.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (options.showArtwork) Cover(player, Modifier.size(coverSize), artwork)
                    Column(Modifier.widthIn(max = 520.dp)) {
                        Bar(header)
                        Details(player, options, colors, strings)
                        Bar(footer)
                    }
                }
            } else {
                // Below this height the buttons need all of the space.
                val hasCover = options.showArtwork && maxHeight >= 360.dp
                Column(
                    Modifier.widthIn(max = 520.dp).then(if (hasCover) Modifier.fillMaxHeight() else Modifier),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Bar(header)
                    Column(if (hasCover) Modifier.weight(1f) else Modifier, Arrangement.Center) {
                        if (hasCover) {
                            // On a tablet the texts stay near the cover, and the free space goes around both.
                            val maxCoverHeight = minOf(this@BoxWithConstraints.maxWidth, 520.dp) + 96.dp
                            Box(
                                Modifier
                                    .weight(1f, fill = false)
                                    .height(maxCoverHeight)
                                    .padding(horizontal = 24.dp, vertical = 16.dp),
                                Alignment.Center,
                            ) {
                                Cover(player, Modifier.aspectRatio(1f), artwork)
                            }
                        }
                        Details(player, options, colors, strings)
                    }
                    Bar(footer)
                }
            }
        }
    }
}

@Composable
private fun Bar(content: (@Composable RowScope.() -> Unit)?) {
    if (content == null) return
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}

/** The cover steps back a little while the player is paused. */
@Composable
private fun Cover(player: KinelarkPlayer, modifier: Modifier, artwork: @Composable () -> Unit) {
    val isOn by player.collectAsState { it.playAction == PlayAction.Pause }
    val scale = animateFloatAsState(
        targetValue = if (isOn) 1f else 0.92f,
        animationSpec = spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMediumLow),
        label = "cover",
    )
    Box(
        modifier.graphicsLayer {
            scaleX = scale.value
            scaleY = scale.value
        },
    ) {
        artwork()
    }
}

/** Everything below the cover. The texts, the seek bar and the icons start at the same line on the left. */
@Composable
private fun Details(player: KinelarkPlayer, options: AudioOptions, colors: ControlColors, strings: ControlStrings) {
    Column {
        Titles(player, colors, strings, Modifier.padding(horizontal = 24.dp))
        Position(player, options, colors, strings)
        Buttons(player, options, colors, strings)
    }
}

@Composable
private fun Titles(player: KinelarkPlayer, colors: ControlColors, strings: ControlStrings, modifier: Modifier) {
    val metadata by player.collectAsState { it.currentSource?.metadata }
    Column(modifier) {
        BasicText(
            text = metadata?.title ?: strings.unknownTitle,
            modifier = Modifier.basicMarquee(),
            style = TextStyle(color = colors.content, fontSize = 22.sp, fontWeight = FontWeight.Bold),
            maxLines = 1,
        )
        BasicText(
            // An empty line keeps the buttons in place when only some items have an artist.
            text = metadata?.artist.orEmpty(),
            modifier = Modifier.padding(top = 2.dp),
            style = TextStyle(color = colors.content.copy(alpha = 0.72f), fontSize = 16.sp),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** The seek bar with the times, a live badge, or what went wrong. */
@Composable
private fun Position(player: KinelarkPlayer, options: AudioOptions, colors: ControlColors, strings: ControlStrings) {
    val error by player.collectAsState { it.error }
    val isLive by player.collectAsState { it.isLive }
    val inset = options.timebarMetrics.horizontalInset
    Column(Modifier.heightIn(min = options.timebarMetrics.touchHeight + 30.dp), verticalArrangement = Arrangement.Center) {
        val currentError = error
        when {
            currentError != null -> BasicText(
                text = currentError.message(strings),
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
                style = TextStyle(color = colors.content, fontSize = 15.sp),
            )
            isLive -> LiveIndicator(player, Modifier.padding(horizontal = 14.dp), colors, strings)
            else -> {
                val timebar = rememberTimebarState()
                Timebar(
                    player = player,
                    modifier = Modifier.padding(horizontal = (24.dp - inset).coerceAtLeast(0.dp)),
                    state = timebar,
                    colors = options.timebarColors ?: remember(colors) { timebarColorsFrom(colors) },
                    metrics = options.timebarMetrics,
                    scrubber = options.scrubber,
                    animation = options.timebarAnimation,
                    markers = options.markers,
                    chapterBreaks = options.chapterBreaks,
                    contentDescription = strings.seekBar,
                )
                val quiet = remember(colors) { colors.copy(content = colors.content.copy(alpha = 0.72f)) }
                Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp)) {
                    TimeLabel(player, TimeDisplay.Position, colors = quiet, timebar = timebar)
                    Box(Modifier.weight(1f).padding(horizontal = 12.dp), contentAlignment = Alignment.Center) {
                        if (options.showChapter) ChapterLabel(player, colors = quiet, timebar = timebar)
                    }
                    TimeLabel(player, TimeDisplay.Remaining, colors = quiet, timebar = timebar)
                }
            }
        }
    }
}

@Composable
private fun Buttons(player: KinelarkPlayer, options: AudioOptions, colors: ControlColors, strings: ControlStrings) {
    val extras = buildList<@Composable () -> Unit> {
        if (options.showShuffle) add { ShuffleButton(player, Modifier, colors, strings, 48.dp) }
        if (options.showSpeed && options.speeds.isNotEmpty()) add { SpeedButton(player, Modifier, options.speeds, colors, strings, 48.dp) }
        if (options.showRepeat) add { RepeatButton(player, Modifier, colors, strings, 48.dp) }
    }
    val hasAllButtons = options.showSkipButtons && options.showSeekButtons
    // Up to two of them fit beside the other buttons on a phone. More get their own row.
    val isOneRow = extras.size <= 2 && !hasAllButtons
    val side = if (hasAllButtons) 48.dp else 56.dp

    Column(Modifier.padding(horizontal = 12.dp, vertical = 12.dp)) {
        ButtonRow {
            if (isOneRow && extras.isNotEmpty()) extras.first()()
            if (options.showSkipButtons) PreviousButton(player, Modifier, colors, strings, side, 32.dp)
            if (options.showSeekButtons) SeekBackButton(player, Modifier, options.seekStepMs, colors, strings, side, 34.dp)
            Box(contentAlignment = Alignment.Center) {
                LoadingRing(player, colors, strings, Modifier.size(84.dp))
                PlayPauseButton(
                    player, Modifier.padding(6.dp), remember(colors) { colors.copy(content = colors.menu) }, strings,
                    buttonSize = 72.dp,
                    iconSize = 36.dp,
                    background = colors.accent,
                )
            }
            if (options.showSeekButtons) SeekForwardButton(player, Modifier, options.seekStepMs, colors, strings, side, 34.dp)
            if (options.showSkipButtons) NextButton(player, Modifier, colors, strings, side, 32.dp)
            // The play button stays in the middle.
            if (isOneRow && extras.isNotEmpty()) extras.getOrNull(1)?.invoke() ?: Spacer(Modifier.size(48.dp))
        }
        if (!isOneRow && extras.isNotEmpty()) {
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceEvenly) { extras.forEach { it() } }
        }
    }
}

@Composable
private fun ButtonRow(content: @Composable RowScope.() -> Unit) = Row(
    Modifier.fillMaxWidth(),
    horizontalArrangement = Arrangement.SpaceBetween,
    verticalAlignment = Alignment.CenterVertically,
    content = content,
)

/** Fades from the colour of the cover to [base]. The colour changes slowly from one item to the next. */
@Composable
private fun Modifier.artworkBackground(player: KinelarkPlayer, base: Color): Modifier {
    val target by rememberArtworkColor(player, base)
    val tone: State<Color> = animateColorAsState(target, tween(600), label = "background")
    val end by rememberUpdatedState(base)
    return drawBehind { drawRect(Brush.verticalGradient(listOf(tone.value, lerp(tone.value, end, 0.7f)))) }
}
