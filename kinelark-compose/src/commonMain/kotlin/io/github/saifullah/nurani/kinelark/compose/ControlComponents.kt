package io.github.saifullah.nurani.kinelark.compose

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.saifullah.nurani.kinelark.KinelarkPlayer
import io.github.saifullah.nurani.kinelark.PlaybackProgress
import io.github.saifullah.nurani.kinelark.RepeatMode
import io.github.saifullah.nurani.kinelark.compose.internal.ControlButton
import io.github.saifullah.nurani.kinelark.compose.internal.Icon
import io.github.saifullah.nurani.kinelark.compose.internal.Icons
import io.github.saifullah.nurani.kinelark.compose.internal.LiveBadge
import io.github.saifullah.nurani.kinelark.compose.internal.PlayIcon
import io.github.saifullah.nurani.kinelark.compose.internal.PressIndication
import io.github.saifullah.nurani.kinelark.compose.internal.SeekIcon
import io.github.saifullah.nurani.kinelark.compose.internal.formatSpeed
import io.github.saifullah.nurani.kinelark.compose.internal.formatTime
import io.github.saifullah.nurani.kinelark.compose.internal.label
import io.github.saifullah.nurani.kinelark.compose.internal.playAction
import io.github.saifullah.nurani.kinelark.compose.internal.togglePlayback

/**
 * Ready-made buttons and labels for building your own controls.
 *
 * Each one reads the player itself, so you only place it:
 *
 * ```kotlin
 * Row {
 *     PlayPauseButton(player)
 *     MuteButton(player)
 *     Spacer(Modifier.weight(1f))
 *     FullscreenButton(state)
 * }
 * ```
 *
 * Every button takes the same [colors] and [strings] as [KinelarkControls], so a custom bar matches
 * the built-in one. A button recomposes only when its own icon or label changes.
 */

/**
 * Plays, pauses, or replays after the end.
 *
 * @param background Fills the circle behind the icon.
 */
@Composable
public fun PlayPauseButton(
    player: KinelarkPlayer,
    modifier: Modifier = Modifier,
    colors: ControlColors = ControlColors(),
    strings: ControlStrings = ControlStrings(),
    buttonSize: Dp = 44.dp,
    iconSize: Dp = 24.dp,
    background: Color = Color.Transparent,
) {
    val action by player.collectAsState { it.playAction }
    ControlButton(
        label = action.label(strings),
        color = colors.content,
        modifier = modifier,
        buttonSize = buttonSize,
        background = background,
        onClick = player::togglePlayback,
    ) {
        PlayIcon(action, colors.content, iconSize)
    }
}

/** Turns the sound off and on. */
@Composable
public fun MuteButton(
    player: KinelarkPlayer,
    modifier: Modifier = Modifier,
    colors: ControlColors = ControlColors(),
    strings: ControlStrings = ControlStrings(),
    buttonSize: Dp = 44.dp,
    iconSize: Dp = 24.dp,
) {
    val isMuted by player.collectAsState { it.isMuted }
    ControlButton(
        icon = if (isMuted) Icons.Muted else Icons.Sound,
        label = if (isMuted) strings.unmute else strings.mute,
        color = colors.content,
        modifier = modifier,
        buttonSize = buttonSize,
        iconSize = iconSize,
    ) {
        player.setMuted(!player.state.value.isMuted)
    }
}

/** Goes to the previous video. Disabled when there is none. */
@Composable
public fun PreviousButton(
    player: KinelarkPlayer,
    modifier: Modifier = Modifier,
    colors: ControlColors = ControlColors(),
    strings: ControlStrings = ControlStrings(),
    buttonSize: Dp = 44.dp,
    iconSize: Dp = 24.dp,
) {
    val hasPrevious by player.collectAsState { it.hasPrevious }
    ControlButton(Icons.Previous, strings.previous, colors.content, modifier, hasPrevious, buttonSize, iconSize) {
        player.previous()
    }
}

/** Goes to the next video. Disabled when there is none. */
@Composable
public fun NextButton(
    player: KinelarkPlayer,
    modifier: Modifier = Modifier,
    colors: ControlColors = ControlColors(),
    strings: ControlStrings = ControlStrings(),
    buttonSize: Dp = 44.dp,
    iconSize: Dp = 24.dp,
) {
    val hasNext by player.collectAsState { it.hasNext }
    ControlButton(Icons.Next, strings.next, colors.content, modifier, hasNext, buttonSize, iconSize) {
        player.next()
    }
}

/** Jumps back by [stepMs]. The icon shows the seconds. */
@Composable
public fun SeekBackButton(
    player: KinelarkPlayer,
    modifier: Modifier = Modifier,
    stepMs: Long = 10_000,
    colors: ControlColors = ControlColors(),
    strings: ControlStrings = ControlStrings(),
    buttonSize: Dp = 44.dp,
    iconSize: Dp = 28.dp,
) {
    ControlButton(strings.seekBack, colors.content, modifier, buttonSize = buttonSize, onClick = { player.seekBy(-stepMs) }) {
        SeekIcon(isForward = false, stepMs, colors.content, iconSize)
    }
}

/** Jumps forward by [stepMs]. The icon shows the seconds. */
@Composable
public fun SeekForwardButton(
    player: KinelarkPlayer,
    modifier: Modifier = Modifier,
    stepMs: Long = 10_000,
    colors: ControlColors = ControlColors(),
    strings: ControlStrings = ControlStrings(),
    buttonSize: Dp = 44.dp,
    iconSize: Dp = 28.dp,
) {
    ControlButton(strings.seekForward, colors.content, modifier, buttonSize = buttonSize, onClick = { player.seekBy(stepMs) }) {
        SeekIcon(isForward = true, stepMs, colors.content, iconSize)
    }
}

/** Switches between no repeat, the whole playlist and one item. */
@Composable
public fun RepeatButton(
    player: KinelarkPlayer,
    modifier: Modifier = Modifier,
    colors: ControlColors = ControlColors(),
    strings: ControlStrings = ControlStrings(),
    buttonSize: Dp = 44.dp,
    iconSize: Dp = 24.dp,
) {
    val mode by player.collectAsState { it.repeatMode }
    ControlButton(
        icon = if (mode == RepeatMode.One) Icons.RepeatOne else Icons.Repeat,
        label = strings.repeat,
        color = if (mode == RepeatMode.Off) colors.content else colors.accent,
        modifier = modifier,
        buttonSize = buttonSize,
        iconSize = iconSize,
        status = when (mode) {
            RepeatMode.Off -> strings.off
            RepeatMode.All -> strings.repeatAll
            RepeatMode.One -> strings.repeatOne
        },
    ) {
        player.setRepeatMode(
            when (player.state.value.repeatMode) {
                RepeatMode.Off -> RepeatMode.All
                RepeatMode.All -> RepeatMode.One
                RepeatMode.One -> RepeatMode.Off
            },
        )
    }
}

/** Turns the random order of the playlist on and off. */
@Composable
public fun ShuffleButton(
    player: KinelarkPlayer,
    modifier: Modifier = Modifier,
    colors: ControlColors = ControlColors(),
    strings: ControlStrings = ControlStrings(),
    buttonSize: Dp = 44.dp,
    iconSize: Dp = 24.dp,
) {
    val isShuffled by player.collectAsState { it.isShuffled }
    ControlButton(
        icon = Icons.Shuffle,
        label = strings.shuffle,
        color = if (isShuffled) colors.accent else colors.content,
        modifier = modifier,
        buttonSize = buttonSize,
        iconSize = iconSize,
        status = if (isShuffled) strings.on else strings.off,
    ) {
        player.setShuffle(!player.state.value.isShuffled)
    }
}

/** Shows the speed and goes to the next one of [speeds] on a tap. */
@Composable
public fun SpeedButton(
    player: KinelarkPlayer,
    modifier: Modifier = Modifier,
    speeds: List<Float> = listOf(1f, 1.25f, 1.5f, 2f, 0.75f),
    colors: ControlColors = ControlColors(),
    strings: ControlStrings = ControlStrings(),
    buttonSize: Dp = 44.dp,
) {
    val speed by player.collectAsState { it.speed }
    val color = if (speed == 1f) colors.content else colors.accent
    ControlButton(
        label = strings.speed,
        color = color,
        modifier = modifier,
        buttonSize = buttonSize,
        status = formatSpeed(speed),
        onClick = {
            // A speed that is not in the list goes to the first one.
            if (speeds.isNotEmpty()) player.setSpeed(speeds[(speeds.indexOf(player.state.value.speed) + 1) % speeds.size])
        },
    ) {
        BasicText(formatSpeed(speed), style = TextStyle(color = color, fontSize = 14.sp, fontWeight = FontWeight.SemiBold), maxLines = 1)
    }
}

/** Enters and leaves fullscreen. */
@Composable
public fun FullscreenButton(
    state: VideoViewState,
    modifier: Modifier = Modifier,
    colors: ControlColors = ControlColors(),
    strings: ControlStrings = ControlStrings(),
    buttonSize: Dp = 44.dp,
    iconSize: Dp = 24.dp,
) {
    ControlButton(
        icon = if (state.isFullscreen) Icons.ExitFullscreen else Icons.Fullscreen,
        label = if (state.isFullscreen) strings.exitFullscreen else strings.enterFullscreen,
        color = colors.content,
        modifier = modifier,
        buttonSize = buttonSize,
        iconSize = iconSize,
    ) {
        state.isFullscreen = !state.isFullscreen
    }
}

/** Opens picture-in-picture. Shows nothing when the device does not support it. */
@Composable
public fun PictureInPictureButton(
    state: VideoViewState,
    modifier: Modifier = Modifier,
    colors: ControlColors = ControlColors(),
    strings: ControlStrings = ControlStrings(),
    buttonSize: Dp = 44.dp,
    iconSize: Dp = 24.dp,
) {
    if (!state.isPictureInPictureSupported) return
    ControlButton(
        Icons.PictureInPicture, strings.pictureInPicture, colors.content, modifier,
        buttonSize = buttonSize,
        iconSize = iconSize,
        onClick = state::enterPictureInPicture,
    )
}

/** Opens your own settings. */
@Composable
public fun SettingsButton(
    modifier: Modifier = Modifier,
    colors: ControlColors = ControlColors(),
    strings: ControlStrings = ControlStrings(),
    buttonSize: Dp = 44.dp,
    iconSize: Dp = 24.dp,
    onClick: () -> Unit,
) {
    ControlButton(
        Icons.Settings, strings.settings, colors.content, modifier,
        buttonSize = buttonSize,
        iconSize = iconSize,
        onClick = onClick,
    )
}

/** What a [TimeLabel] shows. */
public enum class TimeDisplay {
    /** `1:05 / 3:20` */
    PositionAndDuration,

    /** `1:05` */
    Position,

    /** `-2:15` */
    Remaining,

    /** `3:20` */
    Duration,
}

/**
 * The time of the current video. It recomposes once a second, when the text changes.
 *
 * @param timebar Shows the dragged position while the user drags on a [Timebar] with this state.
 */
@Composable
public fun TimeLabel(
    player: KinelarkPlayer,
    display: TimeDisplay,
    modifier: Modifier = Modifier,
    colors: ControlColors = ControlColors(),
    fontSize: TextUnit = 13.sp,
    timebar: TimebarState? = null,
) {
    TimeText(player, modifier, colors.content, fontSize) { it.text(display, timebar?.scrubPositionMs) }
}

/** The current time, as `1:05 / 3:20`. */
@Composable
public fun TimeLabel(
    player: KinelarkPlayer,
    modifier: Modifier = Modifier,
    colors: ControlColors = ControlColors(),
    showDuration: Boolean = true,
    scrubPositionMs: Long? = null,
) {
    val display = if (showDuration) TimeDisplay.PositionAndDuration else TimeDisplay.Position
    TimeText(player, modifier.padding(horizontal = 4.dp), colors.content, 13.sp) { it.text(display, scrubPositionMs) }
}

@Composable
private fun TimeText(
    player: KinelarkPlayer,
    modifier: Modifier,
    color: Color,
    fontSize: TextUnit,
    text: (PlaybackProgress) -> String,
) {
    val shown by player.collectProgressAsState(text)
    if (shown.isEmpty()) return
    // Digits of equal width keep the text from shaking.
    BasicText(shown, modifier, TextStyle(color = color, fontSize = fontSize, fontFeatureSettings = "tnum"), maxLines = 1)
}

/** Empty while the length is unknown. */
internal fun PlaybackProgress.text(display: TimeDisplay, scrubPositionMs: Long? = null): String {
    if (durationMs <= 0) return ""
    val position = scrubPositionMs ?: positionMs
    return when (display) {
        TimeDisplay.PositionAndDuration -> "${formatTime(position)} / ${formatTime(durationMs)}"
        TimeDisplay.Position -> formatTime(position)
        // From whole seconds, so it changes together with the position and both add up to the length.
        TimeDisplay.Remaining -> "-${formatTime((durationMs / 1_000 - position / 1_000) * 1_000)}"
        TimeDisplay.Duration -> formatTime(durationMs)
    }
}

/**
 * The name of the current chapter. It shows nothing when the video has no chapters, and recomposes only when
 * the next one begins.
 *
 * @param timebar Shows the chapter below the finger while the user drags on a [Timebar] with this state.
 * @param onClick Usually opens the list of chapters, see [PlayerSettingsPanel]. Null for text that does
 * nothing.
 */
@Composable
public fun ChapterLabel(
    player: KinelarkPlayer,
    modifier: Modifier = Modifier,
    colors: ControlColors = ControlColors(),
    strings: ControlStrings = ControlStrings(),
    fontSize: TextUnit = 13.sp,
    timebar: TimebarState? = null,
    onClick: (() -> Unit)? = null,
) {
    val chapter by player.collectChapterAsState(timebar)
    // Some files have chapters without a name.
    val title = chapter?.title?.takeIf { it.isNotBlank() } ?: return
    val shape = RoundedCornerShape(6.dp)
    val button = if (onClick == null) {
        Modifier
    } else {
        Modifier
            .clip(shape)
            .clickable(
                interactionSource = null,
                indication = remember(colors) { PressIndication(colors.content, shape) },
                onClickLabel = strings.chapters,
                role = Role.Button,
                onClick = onClick,
            )
            // As high as the buttons beside it, so it is easy to hit.
            .heightIn(min = 44.dp)
            .padding(horizontal = 6.dp)
    }
    ChapterText(title, colors, modifier.then(button), fontSize, showArrow = onClick != null)
}

@Composable
internal fun ChapterText(title: String, colors: ControlColors, modifier: Modifier = Modifier, fontSize: TextUnit = 13.sp, showArrow: Boolean = true) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        BasicText(
            text = title,
            modifier = Modifier.weight(1f, fill = false),
            style = TextStyle(color = colors.content, fontSize = fontSize),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (showArrow) Icon(Icons.ChevronRight, colors.content.copy(alpha = 0.7f), 16.dp)
    }
}

/** The LIVE badge. A tap jumps to the newest point, unless it is already there. */
@Composable
public fun LiveIndicator(
    player: KinelarkPlayer,
    modifier: Modifier = Modifier,
    colors: ControlColors = ControlColors(),
    strings: ControlStrings = ControlStrings(),
) {
    // Players stay a few segments behind the newest one, so this counts as live.
    val isAtEdge by player.collectProgressAsState { it.durationMs - it.positionMs < 20_000 }
    LiveBadge(isAtEdge, colors, strings, modifier, onClick = player::seekToLiveEdge)
}
