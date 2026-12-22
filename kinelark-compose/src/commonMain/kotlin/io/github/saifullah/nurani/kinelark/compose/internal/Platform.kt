package io.github.saifullah.nurani.kinelark.compose.internal

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import io.github.saifullah.nurani.kinelark.KinelarkPlayer
import io.github.saifullah.nurani.kinelark.ResizeMode
import io.github.saifullah.nurani.kinelark.SurfaceType
import io.github.saifullah.nurani.kinelark.compose.VideoViewState

internal interface PictureInPictureControl {
    val isSupported: Boolean
    fun enter()
    fun exit()
}

/** The platform view that shows the picture. [state] is null when it is used without [KinelarkVideo]. */
@Composable
internal expect fun PlatformVideoSurface(
    player: KinelarkPlayer?,
    modifier: Modifier,
    resizeMode: ResizeMode,
    surfaceType: SurfaceType,
    state: VideoViewState?,
)

/** Shows [content] over everything else on the screen until it leaves the composition. */
@Composable
internal expect fun FullscreenHost(
    player: KinelarkPlayer,
    state: VideoViewState,
    content: @Composable () -> Unit,
)

/** Connects [state] to the picture-in-picture of the platform. */
@Composable
internal expect fun PictureInPictureEffect(player: KinelarkPlayer, state: VideoViewState)

/** Android puts the whole activity into the floating window, iOS only the video. */
internal expect val isWholeScreenInPictureInPicture: Boolean
