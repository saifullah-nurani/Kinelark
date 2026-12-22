package io.github.saifullah.nurani.kinelark.compose.internal

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.UIKitInteropProperties
import androidx.compose.ui.viewinterop.UIKitView
import io.github.saifullah.nurani.kinelark.KinelarkPlayer
import io.github.saifullah.nurani.kinelark.KinelarkVideoView
import io.github.saifullah.nurani.kinelark.ResizeMode
import io.github.saifullah.nurani.kinelark.SurfaceType
import io.github.saifullah.nurani.kinelark.compose.VideoViewState

internal actual val isWholeScreenInPictureInPicture: Boolean = false

@Composable
internal actual fun PlatformVideoSurface(
    player: KinelarkPlayer?,
    modifier: Modifier,
    resizeMode: ResizeMode,
    surfaceType: SurfaceType,
    state: VideoViewState?,
) {
    UIKitView(
        factory = { KinelarkVideoView().also { view -> state?.connect(view) } },
        modifier = modifier,
        update = {
            it.player = player
            it.resizeMode = resizeMode
            it.startsPictureInPictureAutomatically = state?.autoPictureInPicture == true
        },
        onRelease = {
            state?.disconnect(it)
            it.dispose()
        },
        // Touches belong to the controls, which are drawn above.
        properties = UIKitInteropProperties(interactionMode = null, isNativeAccessibilityEnabled = false),
    )
}

/** The view does the work on iOS, see [KinelarkVideoView.startPictureInPicture]. */
@Composable
internal actual fun PictureInPictureEffect(player: KinelarkPlayer, state: VideoViewState) = Unit

private class ViewPictureInPicture(val view: KinelarkVideoView) : PictureInPictureControl {
    override val isSupported: Boolean get() = view.isPictureInPictureSupported
    override fun enter() = view.startPictureInPicture()
    override fun exit() = view.stopPictureInPicture()
}

private fun VideoViewState.connect(view: KinelarkVideoView) {
    pictureInPicture = ViewPictureInPicture(view)
    view.onPictureInPictureChange = { isInPictureInPicture = it }
}

private fun VideoViewState.disconnect(view: KinelarkVideoView) {
    // In a change to fullscreen the new view is connected before the old one goes away.
    if ((pictureInPicture as? ViewPictureInPicture)?.view !== view) {
        view.onPictureInPictureChange = null
        return
    }
    pictureInPicture = null
    isInPictureInPicture = false
}
