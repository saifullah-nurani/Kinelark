package io.github.saifullah.nurani.kinelark.compose

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.saifullah.nurani.kinelark.KinelarkPlayer
import io.github.saifullah.nurani.kinelark.ResizeMode
import io.github.saifullah.nurani.kinelark.SurfaceType
import io.github.saifullah.nurani.kinelark.compose.internal.FullscreenHost
import io.github.saifullah.nurani.kinelark.compose.internal.Icon
import io.github.saifullah.nurani.kinelark.compose.internal.Icons
import io.github.saifullah.nurani.kinelark.compose.internal.PictureInPictureEffect
import io.github.saifullah.nurani.kinelark.compose.internal.PlatformVideoSurface
import io.github.saifullah.nurani.kinelark.compose.internal.TextButton
import io.github.saifullah.nurani.kinelark.compose.internal.fadesIntoFullscreen
import io.github.saifullah.nurani.kinelark.compose.internal.isWholeScreenInPictureInPicture

/**
 * A complete video view: picture, poster, subtitles, controls, fullscreen and picture-in-picture.
 *
 * ```kotlin
 * val player = rememberKinelarkPlayer { setSource(VideoSource(url)) }
 * KinelarkVideo(player, Modifier.fillMaxWidth().aspectRatio(16f / 9f))
 * ```
 *
 * On iOS the fullscreen view is a separate screen with its own composition, so [poster] and [controls]
 * do not see composition locals from around this call there. Apply your theme inside them if they need it.
 *
 * @param subtitleStyle How subtitles look, or null to draw them yourself from `player.cues`.
 * @param poster Shown until the video starts to play, for example a thumbnail. Many films begin with a black picture.
 * @param controls Drawn over the video, or null for none. Not shown in picture-in-picture.
 * @param overlay Drawn above the controls and always on top, for example a watermark or custom
 * buttons. Not shown in picture-in-picture.
 * @param surface Replaces the picture, for example to put [VideoSurface] in your own frame. Null shows
 * the normal one. On Android, picture-in-picture animates smoothly only with the normal one.
 * @param pictureInPicturePlaceholder Shown here on iOS, on black, while the video plays in the floating
 * window. Null leaves the text that iOS shows itself. On Android the whole app is in that window, so there
 * is nothing to fill.
 */
@Composable
public fun KinelarkVideo(
    player: KinelarkPlayer,
    modifier: Modifier = Modifier,
    state: VideoViewState = rememberVideoViewState(),
    resizeMode: ResizeMode = ResizeMode.Fit,
    surfaceType: SurfaceType = SurfaceType.Surface,
    subtitleStyle: SubtitleStyle? = SubtitleStyle(),
    poster: (@Composable BoxScope.() -> Unit)? = null,
    controls: (@Composable BoxScope.() -> Unit)? = { KinelarkControls(player, state) },
    overlay: (@Composable BoxScope.() -> Unit)? = null,
    surface: (@Composable BoxScope.() -> Unit)? = null,
    pictureInPicturePlaceholder: (@Composable BoxScope.() -> Unit)? = { PictureInPicturePlaceholder(state) },
) {
    val content: @Composable (onlyPicture: Boolean) -> Unit = { onlyPicture ->
        VideoContent(
            player, state, resizeMode, surfaceType, subtitleStyle.takeUnless { onlyPicture }, poster,
            controls.takeUnless { onlyPicture }, overlay.takeUnless { onlyPicture }, surface, pictureInPicturePlaceholder,
        )
    }
    val coversScreen = state.isFullscreen || (state.isInPictureInPicture && isWholeScreenInPictureInPicture)
    // Without it there would be a black hole in the app while the fullscreen view fades in.
    val keepsPicture = coversScreen && fadesIntoFullscreen && !state.isFullscreenOpen

    PictureInPictureEffect(player, state)
    Box(modifier.clipToBounds().background(Color.Black)) {
        if (!coversScreen || keepsPicture) content(keepsPicture)
    }
    if (coversScreen) FullscreenHost(player, state) { content(false) }
}

@Composable
private fun VideoContent(
    player: KinelarkPlayer,
    state: VideoViewState,
    resizeMode: ResizeMode,
    surfaceType: SurfaceType,
    subtitleStyle: SubtitleStyle?,
    poster: (@Composable BoxScope.() -> Unit)?,
    controls: (@Composable BoxScope.() -> Unit)?,
    overlay: (@Composable BoxScope.() -> Unit)?,
    surface: (@Composable BoxScope.() -> Unit)?,
    pictureInPicturePlaceholder: (@Composable BoxScope.() -> Unit)?,
) {
    val showsPoster by player.collectAsState { !it.hasStarted || !it.hasRenderedFirstFrame }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        if (surface != null) {
            surface()
        } else {
            VideoSurface(player, Modifier.fillMaxSize(), resizeMode, surfaceType, state)
        }
        if (poster != null && showsPoster) poster()
        val isElsewhere = state.isInPictureInPicture && !isWholeScreenInPictureInPicture
        if (subtitleStyle != null && !isElsewhere) {
            val isRaised = controls != null && state.areControlsVisible && !state.showsOnlyPicture
            val controlsHeight = if (isRaised) state.bottomControlsHeight else 0.dp
            SubtitleView(player, Modifier.align(Alignment.BottomCenter), subtitleStyle, controlsHeight)
        }
        state.hasPictureInPicturePlaceholder = pictureInPicturePlaceholder != null
        if (pictureInPicturePlaceholder != null && !isWholeScreenInPictureInPicture) {
            val isReturning = state.isReturningFromPictureInPicture
            // The floating window takes off from here and lands here, so this comes and goes behind it.
            AnimatedVisibility(
                visible = state.isInPictureInPicture && !isReturning,
                modifier = Modifier.fillMaxSize(),
                enter = fadeIn(tween(200, delayMillis = 200)),
                exit = if (isReturning) fadeOut(tween(100)) else ExitTransition.None,
            ) {
                Box(Modifier.fillMaxSize(), content = pictureInPicturePlaceholder)
            }
        }
        if (controls != null && !state.showsOnlyPicture) controls()
        if (overlay != null && !state.showsOnlyPicture) overlay()
    }
}

/**
 * Says that the video is in the floating window, with a button that brings it back.
 *
 * [KinelarkVideo] shows it on iOS. Call it yourself to change the [colors] or [strings].
 */
@Composable
public fun PictureInPicturePlaceholder(
    state: VideoViewState,
    modifier: Modifier = Modifier,
    colors: ControlColors = ControlColors(),
    strings: ControlStrings = ControlStrings(),
) {
    Column(
        modifier.fillMaxSize().padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterVertically),
    ) {
        Icon(Icons.PictureInPicture, colors.content.copy(alpha = 0.7f), 36.dp)
        BasicText(
            text = strings.playingInPictureInPicture,
            style = TextStyle(color = colors.content.copy(alpha = 0.8f), fontSize = 14.sp, textAlign = TextAlign.Center),
        )
        TextButton(strings.exitPictureInPicture, colors, onClick = state::exitPictureInPicture)
    }
}

/**
 * Only the picture, for apps that build everything else themselves. It fills the size of [modifier].
 *
 * A player shows its picture in one place at a time.
 */
@Composable
public fun VideoSurface(
    player: KinelarkPlayer?,
    modifier: Modifier = Modifier,
    resizeMode: ResizeMode = ResizeMode.Fit,
    surfaceType: SurfaceType = SurfaceType.Surface,
) {
    VideoSurface(player, modifier, resizeMode, surfaceType, state = null)
}

@Composable
private fun VideoSurface(
    player: KinelarkPlayer?,
    modifier: Modifier,
    resizeMode: ResizeMode,
    surfaceType: SurfaceType,
    state: VideoViewState?,
) {
    // Previews have no player.
    if (LocalInspectionMode.current) {
        Box(modifier.background(Color.Black))
    } else {
        PlatformVideoSurface(player, modifier, resizeMode, surfaceType, state)
    }
}
