package io.github.saifullah.nurani.kinelark.compose

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.text.BasicText
import io.github.saifullah.nurani.kinelark.KinelarkPlayer
import io.github.saifullah.nurani.kinelark.PlaybackStatus
import io.github.saifullah.nurani.kinelark.compose.internal.ControlButton
import io.github.saifullah.nurani.kinelark.compose.internal.Icons
import io.github.saifullah.nurani.kinelark.compose.internal.LiveBadge
import io.github.saifullah.nurani.kinelark.compose.internal.formatTime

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
 * the built-in one.
 */

/** Plays, pauses, or replays after the end. */
@Composable
public fun PlayPauseButton(
    player: KinelarkPlayer,
    modifier: Modifier = Modifier,
    colors: ControlColors = ControlColors(),
    strings: ControlStrings = ControlStrings(),
    buttonSize: Dp = 44.dp,
    iconSize: Dp = 24.dp,
) {
    val state by player.state.collectAsState()
    val isEnded = state.status == PlaybackStatus.Ended
    val wantsPlayback = state.playWhenReady && !isEnded
    ControlButton(
        icon = when {
            isEnded -> Icons.Replay
            wantsPlayback -> Icons.Pause
            else -> Icons.Play
        },
        label = when {
            isEnded -> strings.replay
            wantsPlayback -> strings.pause
            else -> strings.play
        },
        color = colors.content,
        buttonSize = buttonSize,
        iconSize = iconSize,
        modifier = modifier,
    ) {
        if (wantsPlayback) player.pause() else player.play()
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
    val state by player.state.collectAsState()
    val isSilent = state.isMuted
    ControlButton(
        icon = if (isSilent) Icons.Muted else Icons.Sound,
        label = if (isSilent) strings.unmute else strings.mute,
        color = colors.content,
        buttonSize = buttonSize,
        iconSize = iconSize,
        modifier = modifier,
    ) {
        player.setMuted(!isSilent)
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
    val state by player.state.collectAsState()
    ControlButton(Icons.Previous, strings.previous, colors.content, modifier, isEnabled = state.hasPrevious, buttonSize, iconSize) {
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
    val state by player.state.collectAsState()
    ControlButton(Icons.Next, strings.next, colors.content, modifier, isEnabled = state.hasNext, buttonSize, iconSize) {
        player.next()
    }
}

/** Jumps back by [stepMs]. */
@Composable
public fun SeekBackButton(
    player: KinelarkPlayer,
    modifier: Modifier = Modifier,
    stepMs: Long = 10_000,
    colors: ControlColors = ControlColors(),
    strings: ControlStrings = ControlStrings(),
    buttonSize: Dp = 44.dp,
    iconSize: Dp = 24.dp,
) {
    ControlButton(Icons.Back10, strings.seekBack, colors.content, modifier, isEnabled = true, buttonSize, iconSize) {
        player.seekBy(-stepMs)
    }
}

/** Jumps forward by [stepMs]. */
@Composable
public fun SeekForwardButton(
    player: KinelarkPlayer,
    modifier: Modifier = Modifier,
    stepMs: Long = 10_000,
    colors: ControlColors = ControlColors(),
    strings: ControlStrings = ControlStrings(),
    buttonSize: Dp = 44.dp,
    iconSize: Dp = 24.dp,
) {
    ControlButton(Icons.Forward10, strings.seekForward, colors.content, modifier, isEnabled = true, buttonSize, iconSize) {
        player.seekBy(stepMs)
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
        buttonSize = buttonSize,
        iconSize = iconSize,
        modifier = modifier,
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
    ControlButton(Icons.PictureInPicture, strings.pictureInPicture, colors.content, modifier, isEnabled = true, buttonSize, iconSize) {
        state.enterPictureInPicture()
    }
}

/** A gear that opens your own settings. */
@Composable
public fun SettingsButton(
    modifier: Modifier = Modifier,
    colors: ControlColors = ControlColors(),
    strings: ControlStrings = ControlStrings(),
    buttonSize: Dp = 44.dp,
    iconSize: Dp = 24.dp,
    onClick: () -> Unit,
) {
    ControlButton(Icons.Settings, strings.settings, colors.content, modifier, isEnabled = true, buttonSize, iconSize, onClick)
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
    val progress by player.progress.collectAsState()
    if (progress.durationMs <= 0) return
    val position = scrubPositionMs ?: progress.positionMs
    BasicText(
        text = if (showDuration) "${formatTime(position)} / ${formatTime(progress.durationMs)}" else formatTime(position),
        modifier = modifier.padding(horizontal = 4.dp),
        // Digits of equal width keep the text from shaking.
        style = TextStyle(color = colors.content, fontSize = 13.sp, fontFeatureSettings = "tnum"),
        maxLines = 1,
    )
}

/** The LIVE badge. A tap jumps to the newest point, unless it is already there. */
@Composable
public fun LiveIndicator(
    player: KinelarkPlayer,
    modifier: Modifier = Modifier,
    colors: ControlColors = ControlColors(),
    strings: ControlStrings = ControlStrings(),
) {
    val progress by player.progress.collectAsState()
    LiveBadge(progress, colors, strings, modifier) { player.seekToLiveEdge() }
}
