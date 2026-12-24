package io.github.saifullah.nurani.kinelark.compose

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.saifullah.nurani.kinelark.KinelarkPlayer
import io.github.saifullah.nurani.kinelark.PlaybackStatus
import io.github.saifullah.nurani.kinelark.PlayerError
import io.github.saifullah.nurani.kinelark.PlayerErrorCode
import io.github.saifullah.nurani.kinelark.PlayerState
import io.github.saifullah.nurani.kinelark.compose.internal.ControlButton
import io.github.saifullah.nurani.kinelark.compose.internal.Icons
import io.github.saifullah.nurani.kinelark.compose.internal.LoadingRing
import io.github.saifullah.nurani.kinelark.compose.internal.PressIndication
import io.github.saifullah.nurani.kinelark.compose.internal.SettingsMenu
import io.github.saifullah.nurani.kinelark.compose.internal.TextButton
import io.github.saifullah.nurani.kinelark.compose.internal.formatTime
import io.github.saifullah.nurani.kinelark.compose.internal.hasSettings
import io.github.saifullah.nurani.kinelark.compose.internal.onAnyInput
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.onStart

/**
 * The built-in controls: play, seek bar, time, chapters, sound, settings (quality, speed, audio, subtitles),
 * picture-in-picture, fullscreen, live badge, loading and errors.
 *
 * A tap shows or hides them. A double tap on the left or right side jumps back or forward, and every
 * further tap there jumps again. That part is also available on its own as [DoubleTapSeek].
 *
 * Each part reads only what it shows. While the video plays, the text of the time is the only thing that
 * recomposes, once a second.
 *
 * @param scrubPreview Shown above the seek bar while the user drags, or null for nothing. Replace it to
 * show a thumbnail for that position.
 * @param seekFeedback Shown during the jumps of a double tap. It fills the video, and it fades in and out by
 * itself. See [DoubleTapSeek].
 */
@Composable
public fun KinelarkControls(
    player: KinelarkPlayer,
    state: VideoViewState,
    modifier: Modifier = Modifier,
    options: ControlOptions = ControlOptions(),
    colors: ControlColors = ControlColors(),
    strings: ControlStrings = ControlStrings(),
    scrubPreview: (@Composable (positionMs: Long) -> Unit)? = { ScrubBubble(player, it, colors) },
    seekFeedback: @Composable BoxScope.(SeekJump) -> Unit = { DoubleTapFeedback(it, colors = colors) },
) {
    val timebar = rememberTimebarState()
    var isMenuOpen by remember { mutableStateOf(false) }
    var isMenuForChapters by remember { mutableStateOf(false) }
    var isJumping by remember { mutableStateOf(false) }
    val touches = remember { MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST) }
    val error by player.collectAsState { it.error }

    SideEffect { state.strings = strings }
    HideControlsLater(player, state, options.hideAfterMs, timebar, isMenuOpen, touches)

    // Time runs from left to right in every language.
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        BoxWithConstraints(modifier.fillMaxSize().onAnyInput { touches.tryEmit(Unit) }) {
            val sizes = when {
                maxWidth < 280.dp || maxHeight < 150.dp -> ControlSizes.Small
                maxWidth >= 600.dp && maxHeight >= 300.dp -> ControlSizes.Large
                else -> ControlSizes.Normal
            }
            val currentError = error
            fun toggle() {
                state.areControlsVisible = !state.areControlsVisible
            }
            DoubleTapSeek(
                player = player,
                modifier = Modifier.semantics {
                    contentDescription = strings.video
                    onClick(strings.toggleControls) {
                        toggle()
                        true
                    }
                },
                stepMs = options.seekStepMs,
                deadZone = options.seekDeadZone,
                onTap = ::toggle,
                feedback = { jump ->
                    // It is only there while it is shown.
                    DisposableEffect(Unit) {
                        isJumping = true
                        onDispose { isJumping = false }
                    }
                    seekFeedback(jump)
                },
            )

            if (currentError != null) {
                // The message has to be readable on a bright poster too.
                Box(Modifier.fillMaxSize().background(colors.scrim))
            } else {
                // Below the buttons, so it does not cover them for screen readers.
                LoadingRing(player, colors, strings, Modifier.align(Alignment.Center).size(sizes.play + 10.dp))
            }
            AnimatedVisibility(
                visible = state.areControlsVisible,
                modifier = Modifier.fillMaxSize(),
                enter = fadeIn(tween(150)),
                exit = fadeOut(tween(220)),
            ) {
                Box(Modifier.fillMaxSize().background(remember(colors) { scrim(colors.scrim) })) {
                    TopBar(player, state, options, colors, strings, sizes, Modifier.align(Alignment.TopStart))
                    if (currentError == null) {
                        // In a very small video they overlap. Then the play button wins.
                        BottomBar(player, state, options, colors, strings, sizes, timebar, scrubPreview) { forChapters ->
                            isMenuForChapters = forChapters
                            isMenuOpen = true
                        }
                        CenterButtons(player, options, colors, strings, sizes, isVisible = { !timebar.isScrubbing && !isJumping })
                    }
                }
            }
            if (currentError != null) ErrorMessage(currentError, colors, strings, onRetry = player::play)
            AnimatedVisibility(isMenuOpen, Modifier.fillMaxSize(), enter = fadeIn(tween(120)), exit = fadeOut(tween(120))) {
                SettingsMenu(player, options, colors, strings, Modifier.safeArea(state), isMenuForChapters, onClose = { isMenuOpen = false })
            }
        }
    }
}

/** The buttons grow with the video. */
private enum class ControlSizes(val play: Dp, val playIcon: Dp, val side: Dp, val sideIcon: Dp, val gap: Dp) {
    Small(play = 48.dp, playIcon = 28.dp, side = 44.dp, sideIcon = 26.dp, gap = 4.dp),
    Normal(play = 60.dp, playIcon = 34.dp, side = 48.dp, sideIcon = 30.dp, gap = 18.dp),
    Large(play = 76.dp, playIcon = 42.dp, side = 60.dp, sideIcon = 38.dp, gap = 40.dp),
}

/** Darker at the top and bottom, where the text is. */
private fun scrim(color: Color): Brush = Brush.verticalGradient(
    0f to color,
    0.4f to color.copy(alpha = color.alpha * 0.4f),
    0.6f to color.copy(alpha = color.alpha * 0.4f),
    1f to color,
)

/** Only fullscreen reaches the notch and the rounded corners. */
@Composable
private fun Modifier.safeArea(
    state: VideoViewState,
    sides: WindowInsetsSides? = null,
    insets: WindowInsets = WindowInsets.safeDrawing,
): Modifier {
    if (!state.isFullscreen) return this
    return windowInsetsPadding(if (sides == null) insets else insets.only(sides))
}

@Composable
private fun HideControlsLater(
    player: KinelarkPlayer,
    state: VideoViewState,
    hideAfterMs: Long,
    timebar: TimebarState,
    isMenuOpen: Boolean,
    touches: Flow<Unit>,
) {
    val isPlaying by player.collectAsState { it.isPlaying }
    val isOn by player.collectAsState { it.playWhenReady }
    val status by player.collectAsState { it.status }
    // Android users can ask for more time.
    val timeoutMs = LocalAccessibilityManager.current?.calculateRecommendedTimeoutMillis(hideAfterMs, true, true, true) ?: hideAfterMs
    val canHide = state.areControlsVisible && isPlaying && !isMenuOpen && !timebar.isScrubbing

    LaunchedEffect(canHide, timeoutMs) {
        if (!canHide) return@LaunchedEffect
        // Every touch starts the time again.
        touches.onStart { emit(Unit) }.collectLatest {
            delay(timeoutMs)
            state.areControlsVisible = false
        }
    }
    LaunchedEffect(status) {
        if (status == PlaybackStatus.Ended || status == PlaybackStatus.Failed) state.areControlsVisible = true
    }
    // The floating window, a call or headphones that are pulled out can pause the video too. Without controls,
    // people would only see a picture that stands still.
    LaunchedEffect(isOn) {
        if (state.wasOn && !isOn) state.areControlsVisible = true
        state.wasOn = isOn
    }
}

@Composable
private fun TopBar(
    player: KinelarkPlayer,
    state: VideoViewState,
    options: ControlOptions,
    colors: ControlColors,
    strings: ControlStrings,
    sizes: ControlSizes,
    modifier: Modifier,
) {
    if (!options.showTitle && !state.isFullscreen) return
    val metadata by player.collectAsState { it.currentSource?.metadata }
    Row(
        modifier
            .fillMaxWidth()
            .safeArea(
                state,
                WindowInsetsSides.Top + WindowInsetsSides.Horizontal,
                WindowInsets.safeDrawing.union(state.windowButtons),
            )
            .padding(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (state.isFullscreen) {
            ControlButton(Icons.ArrowBack, strings.exitFullscreen, colors.content) { state.isFullscreen = false }
        }
        val title = metadata?.title
        if (options.showTitle && title != null) {
            Column(Modifier.weight(1f).padding(horizontal = 10.dp, vertical = 6.dp)) {
                BasicText(
                    text = title,
                    style = TextStyle(color = colors.content, fontSize = 16.sp, fontWeight = FontWeight.SemiBold),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                // In a very small video the play button needs this space.
                metadata?.artist?.takeIf { sizes != ControlSizes.Small }?.let { artist ->
                    BasicText(
                        text = artist,
                        style = TextStyle(color = colors.content.copy(alpha = 0.8f), fontSize = 13.sp),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun BoxScope.CenterButtons(
    player: KinelarkPlayer,
    options: ControlOptions,
    colors: ControlColors,
    strings: ControlStrings,
    sizes: ControlSizes,
    isVisible: () -> Boolean,
) {
    // Out of the way while the user looks for a place in the video. In a narrow one, the time of a double tap needs the space.
    AnimatedVisibility(isVisible(), Modifier.align(Alignment.Center), fadeIn(tween(150)), fadeOut(tween(150))) {
        val isSmall = sizes == ControlSizes.Small
        val hasPlaylist by player.collectAsState { it.playlist.size > 1 }
        val mayBeSeekable by player.collectAsState { it.mayBeSeekable }
        val hasSeekButtons = options.showSeekButtons && mayBeSeekable && options.seekStepMs > 0 && !isSmall
        Row(horizontalArrangement = Arrangement.spacedBy(sizes.gap), verticalAlignment = Alignment.CenterVertically) {
            if (hasPlaylist) PreviousButton(player, Modifier, colors, strings, sizes.side, sizes.sideIcon)
            if (hasSeekButtons) SeekBackButton(player, Modifier, options.seekStepMs, colors, strings, sizes.side, sizes.sideIcon)
            PlayPauseButton(
                player, Modifier, colors, strings, sizes.play, sizes.playIcon,
                background = colors.scrim.copy(alpha = 0.4f),
            )
            if (hasSeekButtons) SeekForwardButton(player, Modifier, options.seekStepMs, colors, strings, sizes.side, sizes.sideIcon)
            if (hasPlaylist) NextButton(player, Modifier, colors, strings, sizes.side, sizes.sideIcon)
        }
    }
}

/** Also true as long as it is not known, so the other buttons keep their place while the next video loads. */
private val PlayerState.mayBeSeekable: Boolean
    get() = isSeekable || status == PlaybackStatus.Loading || (status == PlaybackStatus.Idle && currentSource != null)

@Composable
private fun BoxScope.BottomBar(
    player: KinelarkPlayer,
    state: VideoViewState,
    options: ControlOptions,
    colors: ControlColors,
    strings: ControlStrings,
    sizes: ControlSizes,
    timebar: TimebarState,
    scrubPreview: (@Composable (positionMs: Long) -> Unit)?,
    onOpenMenu: (forChapters: Boolean) -> Unit,
) {
    val density = LocalDensity.current
    val isLive by player.collectAsState { it.isLive }
    Column(
        Modifier
            .align(Alignment.BottomCenter)
            .fillMaxWidth()
            .onSizeChanged { state.bottomControlsHeight = with(density) { it.height.toDp() } }
            .safeArea(state, WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)
            .padding(horizontal = 6.dp),
        // Buttons and seek bar have room for fingers around them. Without the overlap they look far apart.
        verticalArrangement = Arrangement.spacedBy((-8).dp),
    ) {
        if (sizes == ControlSizes.Small) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) {
                    if (isLive) LiveIndicator(player, Modifier, colors, strings) else SeekBar(player, options, colors, strings, timebar, scrubPreview)
                }
                if (options.showFullscreen) FullscreenButton(state, Modifier, colors, strings)
            }
            return@Column
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            val showsSettings by player.collectAsState { options.showSettings && hasSettings(it, options) }
            // Out of the way like the big buttons, but they keep their place.
            val isHidden = timebar.isScrubbing
            val buttonsAlpha = animateFloatAsState(if (isHidden) 0f else 1f, tween(150), label = "buttons")
            val hides = (if (isHidden) Modifier.clearAndSetSemantics { } else Modifier).graphicsLayer { alpha = buttonsAlpha.value }
            Box(Modifier.weight(1f)) {
                if (isLive) {
                    LiveIndicator(player, Modifier.makeRoomFor(timebar), colors, strings)
                } else {
                    TimeAndChapter(player, options, colors, strings, timebar, isNarrow = sizes != ControlSizes.Large, hides) { onOpenMenu(true) }
                }
            }
            Row(hides) {
                if (options.showMute) MuteButton(player, Modifier, colors, strings)
                if (showsSettings) SettingsButton(Modifier, colors, strings, onClick = { onOpenMenu(false) })
                if (options.showPictureInPicture) PictureInPictureButton(state, Modifier, colors, strings)
                if (options.showFullscreen) FullscreenButton(state, Modifier, colors, strings)
            }
        }
        SeekBar(player, options, colors, strings, timebar, scrubPreview)
    }
}

/** In a narrow video the chapter is above the time, because beside it there is no room for a name. */
@Composable
private fun TimeAndChapter(
    player: KinelarkPlayer,
    options: ControlOptions,
    colors: ControlColors,
    strings: ControlStrings,
    timebar: TimebarState,
    isNarrow: Boolean,
    chapterModifier: Modifier,
    onOpenChapters: () -> Unit,
) {
    val chapter by player.collectChapterAsState()
    val title = chapter?.title?.takeIf { options.showChapter && it.isNotBlank() }
    val time: @Composable (Modifier) -> Unit = {
        TimeLabel(player, TimeDisplay.PositionAndDuration, it.makeRoomFor(timebar), colors, timebar = timebar)
    }
    val shape = RoundedCornerShape(6.dp)
    val button = Modifier.clip(shape).clickable(
        interactionSource = null,
        indication = remember(colors) { PressIndication(colors.content, shape) },
        onClickLabel = strings.chapters,
        role = Role.Button,
        onClick = onOpenChapters,
    ).heightIn(min = 44.dp).padding(horizontal = 6.dp)
    when {
        title == null -> time(Modifier.padding(start = 10.dp))
        isNarrow -> Column(Modifier.padding(start = 4.dp).then(button), Arrangement.spacedBy(1.dp, Alignment.CenterVertically)) {
            ChapterText(title, colors, chapterModifier)
            time(Modifier)
        }
        else -> Row(verticalAlignment = Alignment.CenterVertically) {
            time(Modifier.padding(start = 10.dp, end = 4.dp))
            ChapterText(title, colors, chapterModifier.then(button))
        }
    }
}

/** Fades out something at the start of the row as soon as the preview above the handle comes close to it. */
private fun Modifier.makeRoomFor(timebar: TimebarState) = graphicsLayer {
    alpha = if (timebar.isScrubbing) ((timebar.previewStartPx - size.width) / 12.dp.toPx()).coerceIn(0f, 1f) else 1f
}

@Composable
private fun SeekBar(
    player: KinelarkPlayer,
    options: ControlOptions,
    colors: ControlColors,
    strings: ControlStrings,
    timebar: TimebarState,
    scrubPreview: (@Composable (positionMs: Long) -> Unit)?,
) {
    val isSeekable by player.collectAsState { it.isSeekable }
    val hasDuration by player.collectProgressAsState { it.durationMs > 0 }
    if (!isSeekable || !hasDuration) {
        // The buttons above must not move when the video is loaded.
        Spacer(Modifier.height(options.timebarMetrics.touchHeight))
        return
    }
    Timebar(
        player = player,
        state = timebar,
        colors = options.timebarColors ?: remember(colors) { timebarColorsFrom(colors) },
        metrics = options.timebarMetrics,
        scrubber = options.scrubber,
        animation = options.timebarAnimation,
        markers = options.markers,
        chapterBreaks = options.chapterBreaks,
        contentDescription = strings.seekBar,
        preview = scrubPreview,
    )
}

/** The seek bar follows the control colours unless [ControlOptions.timebarColors] overrides it. */
internal fun timebarColorsFrom(colors: ControlColors): TimebarColors = TimebarDefaults.colors(
    played = colors.accent,
    scrubber = colors.accent,
    buffered = colors.content.copy(alpha = 0.4f),
    track = colors.content.copy(alpha = 0.28f),
    highlightMarker = colors.content,
)

/** The time and the chapter at the dragged position. */
@Composable
private fun ScrubBubble(player: KinelarkPlayer, positionMs: Long, colors: ControlColors) {
    val chapter by player.collectAsState { it.currentSource?.chapterAt(positionMs) }
    Column(
        Modifier.background(colors.menu, RoundedCornerShape(6.dp)).padding(horizontal = 8.dp, vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        chapter?.title?.takeIf { it.isNotBlank() }?.let { title ->
            BasicText(
                text = title,
                modifier = Modifier.widthIn(max = 200.dp),
                style = TextStyle(color = colors.content, fontSize = 13.sp),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        BasicText(
            text = formatTime(positionMs),
            style = TextStyle(color = colors.content, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum"),
            maxLines = 1,
        )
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
            text = error.message(strings),
            style = TextStyle(color = colors.content, fontSize = 15.sp, textAlign = TextAlign.Center),
        )
        TextButton(strings.retry, colors, onRetry)
    }
}

internal fun PlayerError.message(strings: ControlStrings): String = when (code) {
    PlayerErrorCode.Network -> strings.networkError
    PlayerErrorCode.SourceNotFound, PlayerErrorCode.HttpStatus -> strings.notFoundError
    else -> strings.playbackError
}
