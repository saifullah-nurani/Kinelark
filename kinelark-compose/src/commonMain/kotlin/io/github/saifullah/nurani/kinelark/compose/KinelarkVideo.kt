package io.github.saifullah.nurani.kinelark.compose

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalInspectionMode
import io.github.saifullah.nurani.kinelark.KinelarkPlayer
import io.github.saifullah.nurani.kinelark.ResizeMode
import io.github.saifullah.nurani.kinelark.SurfaceType
import io.github.saifullah.nurani.kinelark.compose.internal.FullscreenHost
import io.github.saifullah.nurani.kinelark.compose.internal.PictureInPictureEffect
import io.github.saifullah.nurani.kinelark.compose.internal.PlatformVideoSurface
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
 * @param poster Shown until the first frame of each video, for example a thumbnail.
 * @param controls Drawn over the video, or null for none. Not shown in picture-in-picture.
 * @param overlay Drawn above the controls and always on top, for example a watermark or custom
 * buttons. Not shown in picture-in-picture.
 * @param surface Replaces the picture, for example to put [VideoSurface] in your own frame. Null shows
 * the normal one. On Android, picture-in-picture animates smoothly only with the normal one.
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
) {
    val content: @Composable () -> Unit = {
        VideoContent(player, state, resizeMode, surfaceType, subtitleStyle, poster, controls, overlay, surface)
    }
    val coversScreen = state.isFullscreen || (state.isInPictureInPicture && isWholeScreenInPictureInPicture)

    PictureInPictureEffect(player, state)
    Box(modifier.clipToBounds().background(Color.Black)) {
        if (!coversScreen) content()
    }
    if (coversScreen) FullscreenHost(player, state, content)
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
) {
    val playerState by player.state.collectAsState()
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        if (surface != null) {
            surface()
        } else {
            VideoSurface(player, Modifier.fillMaxSize(), resizeMode, surfaceType, state)
        }
        if (poster != null && !playerState.hasRenderedFirstFrame) poster()
        if (subtitleStyle != null) {
            val isRaised = controls != null && state.areControlsVisible && !state.isInPictureInPicture
            SubtitleView(player, Modifier.align(Alignment.BottomCenter), subtitleStyle, isRaised)
        }
        if (controls != null && !state.isInPictureInPicture) controls()
        if (overlay != null && !state.isInPictureInPicture) overlay()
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
