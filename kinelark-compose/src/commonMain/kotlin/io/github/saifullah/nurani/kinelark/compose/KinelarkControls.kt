package io.github.saifullah.nurani.kinelark.compose

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.saifullah.nurani.kinelark.KinelarkPlayer
import io.github.saifullah.nurani.kinelark.PlaybackProgress
import io.github.saifullah.nurani.kinelark.PlaybackStatus
import io.github.saifullah.nurani.kinelark.PlayerError
import io.github.saifullah.nurani.kinelark.PlayerErrorCode
import io.github.saifullah.nurani.kinelark.PlayerState
import io.github.saifullah.nurani.kinelark.compose.internal.ControlButton
import io.github.saifullah.nurani.kinelark.compose.internal.Icons
import io.github.saifullah.nurani.kinelark.compose.internal.JumpFeedback
import io.github.saifullah.nurani.kinelark.compose.internal.LiveBadge
import io.github.saifullah.nurani.kinelark.compose.internal.ProgressRing
import io.github.saifullah.nurani.kinelark.compose.internal.SettingsMenu
import io.github.saifullah.nurani.kinelark.compose.internal.TextButton
import io.github.saifullah.nurani.kinelark.compose.internal.formatTime
import io.github.saifullah.nurani.kinelark.compose.internal.hasSettings
import kotlinx.coroutines.delay

/**
 * The built-in controls: play, seek bar, time, sound, settings (quality, speed, audio, subtitles),
 * picture-in-picture, fullscreen, live badge, loading and errors.
 *
 * A tap shows or hides them, and a double tap on the left or right side jumps back or forward.
 */
@Composable
public fun KinelarkControls(
    player: KinelarkPlayer,
    state: VideoViewState,
    modifier: Modifier = Modifier,
    options: ControlOptions = ControlOptions(),
    colors: ControlColors = ControlColors(),
    strings: ControlStrings = ControlStrings(),
) {
    val playerState by player.state.collectAsState()
    var isMenuOpen by remember { mutableStateOf(false) }
    val timebar = rememberTimebarState()
    var touches by remember { mutableIntStateOf(0) }

    HideControlsLater(state, playerState, options, isBusy = isMenuOpen || timebar.isScrubbing, touches)

    // Time runs from left to right in every language.
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        BoxWithConstraints(modifier.fillMaxSize()) {
            val isSmall = maxWidth < 280.dp || maxHeight < 150.dp
            TouchLayer(player, state, playerState.isSeekable, options, strings, onTouch = { touches++ })

            val safeArea = if (state.isFullscreen) Modifier.windowInsetsPadding(WindowInsets.safeDrawing) else Modifier
            val error = playerState.error
            // Below the buttons, so it does not cover them for screen readers.
            if (error == null) LoadingRing(playerState, colors, strings)
            AnimatedVisibility(state.areControlsVisible, Modifier.fillMaxSize(), enter = fadeIn(), exit = fadeOut()) {
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(scrim(colors.scrim))).then(safeArea)) {
                    if (options.showTitle || state.isFullscreen) {
                        TopRow(playerState, state, options, colors, strings, Modifier.align(Alignment.TopStart))
                    }
                    if (error == null) {
                        CenterButtons(player, playerState, options, colors, strings, isSmall) { touches++ }
                        BottomRow(
                            player, playerState, state, options, colors, strings,
                            timebar = timebar,
                            onOpenMenu = { isMenuOpen = true },
                            onTouch = { touches++ },
                            modifier = Modifier.align(Alignment.BottomCenter),
                        )
                    }
                }
            }
            if (error != null) ErrorMessage(error, colors, strings, onRetry = player::play)
            if (isMenuOpen) {
                SettingsMenu(player, playerState, options, colors, strings, safeArea, onClose = { isMenuOpen = false })
            }
        }
    }
}

private fun scrim(color: Color) = listOf(color, color.copy(alpha = color.alpha * 0.45f), color)

@Composable
private fun HideControlsLater(
    state: VideoViewState,
    playerState: PlayerState,
    options: ControlOptions,
    isBusy: Boolean,
    touches: Int,
) {
    val accessibility = LocalAccessibilityManager.current
    LaunchedEffect(state.areControlsVisible, playerState.isPlaying, isBusy, touches, options.hideAfterMs) {
        if (!state.areControlsVisible || !playerState.isPlaying || isBusy) return@LaunchedEffect
        // Android users can ask for more time.
        delay(
            accessibility?.calculateRecommendedTimeoutMillis(options.hideAfterMs, true, true, true) ?: options.hideAfterMs,
        )
        state.areControlsVisible = false
    }
    LaunchedEffect(playerState.status) {
        if (playerState.status == PlaybackStatus.Ended || playerState.status == PlaybackStatus.Failed) {
            state.areControlsVisible = true
        }
    }
}

@Composable
private fun BoxScope.TouchLayer(
    player: KinelarkPlayer,
    state: VideoViewState,
    isSeekable: Boolean,
    options: ControlOptions,
    strings: ControlStrings,
    onTouch: () -> Unit,
) {
    var jumpMs by remember { mutableLongStateOf(0L) }
    var jumps by remember { mutableIntStateOf(0) }
    val canJump by rememberUpdatedState(isSeekable && options.seekStepMs > 0)

    LaunchedEffect(jumps) {
        delay(800)
        jumpMs = 0
    }
    Box(
        Modifier
            .fillMaxSize()
            .semantics {
                contentDescription = strings.video
                onClick(strings.toggleControls) {
                    state.areControlsVisible = !state.areControlsVisible
                    true
                }
            }
            .pointerInput(player, state, options.seekStepMs) {
                detectTapGestures(
                    onDoubleTap = { offset ->
                        if (!canJump) return@detectTapGestures
                        val step = if (offset.x < size.width / 2) -options.seekStepMs else options.seekStepMs
                        // Taps in the same direction add up in the message.
                        jumpMs = if (jumpMs * step > 0) jumpMs + step else step
                        jumps++
                        player.seekBy(step)
                        onTouch()
                    },
                    onTap = { state.areControlsVisible = !state.areControlsVisible },
                )
            },
    )
    if (jumpMs != 0L) JumpFeedback(jumpMs)
}

@Composable
private fun TopRow(
    playerState: PlayerState,
    state: VideoViewState,
    options: ControlOptions,
    colors: ControlColors,
    strings: ControlStrings,
    modifier: Modifier,
) {
    Row(modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
        if (state.isFullscreen) {
            ControlButton(Icons.ArrowBack, strings.exitFullscreen, colors.content) { state.isFullscreen = false }
        }
        val title = playerState.currentSource?.metadata?.title
        if (options.showTitle && title != null) {
            BasicText(
                text = title,
                modifier = Modifier.weight(1f).padding(horizontal = 10.dp, vertical = 8.dp),
                style = TextStyle(color = colors.content, fontSize = 15.sp, fontWeight = FontWeight.Medium),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun BoxScope.CenterButtons(
    player: KinelarkPlayer,
    playerState: PlayerState,
    options: ControlOptions,
    colors: ControlColors,
    strings: ControlStrings,
    isSmall: Boolean,
    onTouch: () -> Unit,
) {
    Row(
        Modifier.align(Alignment.Center),
        horizontalArrangement = Arrangement.spacedBy(if (isSmall) 8.dp else 28.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val hasPlaylist = playerState.playlist.size > 1
        val canSeek = playerState.isSeekable && options.seekStepMs > 0
        if (hasPlaylist) {
            ControlButton(Icons.Previous, strings.previous, colors.content, isEnabled = playerState.hasPrevious) {
                onTouch()
                player.previous()
            }
        }
        if (options.showSeekButtons && canSeek) {
            ControlButton(Icons.Back10, strings.seekBack, colors.content) {
                onTouch()
                player.seekBy(-options.seekStepMs)
            }
        }
        val isEnded = playerState.status == PlaybackStatus.Ended
        val wantsPlayback = playerState.playWhenReady && !isEnded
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
            buttonSize = if (isSmall) 48.dp else 64.dp,
            iconSize = if (isSmall) 30.dp else 42.dp,
        ) {
            onTouch()
            if (wantsPlayback) player.pause() else player.play()
        }
        if (options.showSeekButtons && canSeek) {
            ControlButton(Icons.Forward10, strings.seekForward, colors.content) {
                onTouch()
                player.seekBy(options.seekStepMs)
            }
        }
        if (hasPlaylist) {
            ControlButton(Icons.Next, strings.next, colors.content, isEnabled = playerState.hasNext) {
                onTouch()
                player.next()
            }
        }
    }
}

@Composable
private fun BottomRow(
    player: KinelarkPlayer,
    playerState: PlayerState,
    state: VideoViewState,
    options: ControlOptions,
    colors: ControlColors,
    strings: ControlStrings,
    timebar: TimebarState,
    onOpenMenu: () -> Unit,
    onTouch: () -> Unit,
    modifier: Modifier,
) {
    val progress by player.progress.collectAsState()
    Column(modifier.fillMaxWidth().padding(horizontal = 6.dp).padding(bottom = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (playerState.isLive) {
                LiveBadge(progress, colors, strings) {
                    onTouch()
                    player.seekToLiveEdge()
                }
            } else {
                TimeText(progress, timebar.scrubPositionMs, colors)
            }
            Spacer(Modifier.weight(1f))
            if (options.showMute) {
                val isSilent = playerState.isMuted
                ControlButton(
                    icon = if (isSilent) Icons.Muted else Icons.Sound,
                    label = if (isSilent) strings.unmute else strings.mute,
                    color = colors.content,
                ) {
                    onTouch()
                    player.setMuted(!isSilent)
                }
            }
            if (options.showSettings && hasSettings(playerState, options)) {
                ControlButton(Icons.Settings, strings.settings, colors.content, onClick = onOpenMenu)
            }
            if (options.showPictureInPicture && state.isPictureInPictureSupported) {
                ControlButton(Icons.PictureInPicture, strings.pictureInPicture, colors.content) {
                    state.enterPictureInPicture()
                }
            }
            if (options.showFullscreen) {
                ControlButton(
                    icon = if (state.isFullscreen) Icons.ExitFullscreen else Icons.Fullscreen,
                    label = if (state.isFullscreen) strings.exitFullscreen else strings.enterFullscreen,
                    color = colors.content,
                ) { state.isFullscreen = !state.isFullscreen }
            }
        }
        if (playerState.isSeekable && progress.durationMs > 0) {
            Timebar(
                positionMs = progress.positionMs,
                durationMs = progress.durationMs,
                onSeek = {
                    onTouch()
                    player.seekTo(it)
                },
                bufferedMs = progress.bufferedMs,
                state = timebar,
                colors = options.timebarColors ?: timebarColorsFrom(colors),
                metrics = options.timebarMetrics,
                scrubber = options.scrubber,
                animation = options.timebarAnimation,
                markers = options.markers,
                chapterBreaks = options.chapterBreaks,
                contentDescription = strings.seekBar,
                stateDescription = "${formatTime(timebar.scrubPositionMs ?: progress.positionMs)} / ${formatTime(progress.durationMs)}",
            )
        } else {
            // The buttons above must not move when the video is loaded.
            Spacer(Modifier.height(options.timebarMetrics.touchHeight))
        }
    }
}

/** The seek bar follows the control colours unless [ControlOptions.timebarColors] overrides it. */
private fun timebarColorsFrom(colors: ControlColors): TimebarColors = TimebarDefaults.colors(
    played = colors.accent,
    scrubber = colors.accent,
    buffered = colors.content.copy(alpha = 0.45f),
    track = colors.content.copy(alpha = 0.3f),
)

@Composable
private fun TimeText(progress: PlaybackProgress, dragPositionMs: Long?, colors: ControlColors) {
    if (progress.durationMs <= 0) return
    BasicText(
        text = "${formatTime(dragPositionMs ?: progress.positionMs)} / ${formatTime(progress.durationMs)}",
        modifier = Modifier.padding(start = 10.dp),
        // Digits of equal width keep the text from shaking.
        style = TextStyle(color = colors.content, fontSize = 13.sp, fontFeatureSettings = "tnum"),
        maxLines = 1,
    )
}

/** Appears only after a moment, so short waits do not flash. */
@Composable
private fun BoxScope.LoadingRing(playerState: PlayerState, colors: ControlColors, strings: ControlStrings) {
    val isWaiting = playerState.status == PlaybackStatus.Loading ||
        (playerState.status == PlaybackStatus.Buffering && playerState.playWhenReady)
    var isShown by remember { mutableStateOf(false) }
    LaunchedEffect(isWaiting) {
        if (isWaiting) delay(300)
        isShown = isWaiting
    }
    if (isShown) {
        ProgressRing(colors.accent, Modifier.align(Alignment.Center).size(72.dp).semantics { contentDescription = strings.loading })
    }
}

@Composable
private fun BoxScope.ErrorMessage(error: PlayerError, colors: ControlColors, strings: ControlStrings, onRetry: () -> Unit) {
    Column(
        Modifier.align(Alignment.Center).padding(horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        BasicText(
            text = when (error.code) {
                PlayerErrorCode.Network -> strings.networkError
                PlayerErrorCode.SourceNotFound, PlayerErrorCode.HttpStatus -> strings.notFoundError
                else -> strings.playbackError
            },
            style = TextStyle(color = colors.content, fontSize = 15.sp, textAlign = TextAlign.Center),
        )
        TextButton(strings.retry, colors, onRetry)
    }
}
