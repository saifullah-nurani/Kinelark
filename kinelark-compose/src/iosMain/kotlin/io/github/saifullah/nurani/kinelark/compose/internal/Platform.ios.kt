package io.github.saifullah.nurani.kinelark.compose.internal

import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.UIKitInteropProperties
import androidx.compose.ui.viewinterop.UIKitView
import io.github.saifullah.nurani.kinelark.KinelarkPlayer
import io.github.saifullah.nurani.kinelark.KinelarkVideoView
import io.github.saifullah.nurani.kinelark.ResizeMode
import io.github.saifullah.nurani.kinelark.SurfaceType
import io.github.saifullah.nurani.kinelark.compose.VideoViewState

internal actual val isWholeScreenInPictureInPicture: Boolean = false

internal actual val fadesIntoFullscreen: Boolean = true

@Composable
internal actual fun PlatformVideoSurface(
    player: KinelarkPlayer?,
    modifier: Modifier,
    resizeMode: ResizeMode,
    surfaceType: SurfaceType,
    state: VideoViewState?,
) = key(state) {
    UIKitView(
        factory = { VideoPlace(state?.movingVideo() ?: MovingVideo(onDispose = {})) },
        modifier = modifier,
        update = {
            val startsPictureInPicture = state?.autoPictureInPicture == true
            val showsPlaceholder = state?.hasPictureInPicturePlaceholder != true
            it.settings = { view ->
                view.player = player
                view.resizeMode = resizeMode
                view.startsPictureInPictureAutomatically = startsPictureInPicture
                view.showsPictureInPicturePlaceholder = showsPlaceholder
            }
        },
        onRelease = { it.leave() },
        // Touches belong to the controls, which are drawn above.
        properties = UIKitInteropProperties(interactionMode = null, isNativeAccessibilityEnabled = false),
    )
}

/** iOS has no back button. */
@Composable
internal actual fun BackHandler(onBack: () -> Unit) = Unit

/** The view does the work on iOS, see [KinelarkVideoView.startPictureInPicture]. */
@Composable
internal actual fun PictureInPictureEffect(player: KinelarkPlayer, state: VideoViewState) = Unit

private class ViewPictureInPicture(
    private val view: KinelarkVideoView,
    private val state: VideoViewState,
) : PictureInPictureControl {
    override val isSupported: Boolean get() = view.isPictureInPictureSupported

    override fun enter() {
        if (state.isFullscreen) {
            // The window takes off from the normal place, see FullscreenHost.
            state.opensPictureInPictureAfterFullscreen = true
            state.isFullscreen = false
        } else {
            view.startPictureInPicture()
        }
    }

    override fun exit() = view.stopPictureInPicture()
}

private fun VideoViewState.movingVideo(): MovingVideo {
    (nativeVideo as? MovingVideo)?.let { return it }
    val video = MovingVideo(onDispose = ::disconnect)
    nativeVideo = video
    pictureInPicture = ViewPictureInPicture(video.view, this)
    video.view.onPictureInPictureChange = {
        isInPictureInPicture = it
        isReturningFromPictureInPicture = false
    }
    video.view.onPictureInPictureRestore = { isReturningFromPictureInPicture = true }
    return video
}

private fun VideoViewState.disconnect() {
    nativeVideo = null
    pictureInPicture = null
    isInPictureInPicture = false
    isReturningFromPictureInPicture = false
}
