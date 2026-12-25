package io.github.saifullah.nurani.kinelark.compose.internal

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.viewinterop.AndroidView
import io.github.saifullah.nurani.kinelark.KinelarkPlayer
import io.github.saifullah.nurani.kinelark.KinelarkVideoView
import io.github.saifullah.nurani.kinelark.ResizeMode
import io.github.saifullah.nurani.kinelark.SurfaceType
import io.github.saifullah.nurani.kinelark.compose.VideoViewState

internal actual val isWholeScreenInPictureInPicture: Boolean = true

internal actual val fadesIntoFullscreen: Boolean = false

@Composable
internal actual fun PlatformVideoSurface(
    player: KinelarkPlayer?,
    modifier: Modifier,
    resizeMode: ResizeMode,
    surfaceType: SurfaceType,
    state: VideoViewState?,
) {
    // The surface type of a view cannot change.
    key(surfaceType) {
        AndroidView(
            factory = { KinelarkVideoView(it, surfaceType) },
            modifier = if (state == null) modifier else modifier.onGloballyPositioned { state.videoViewObserver?.onVideoMoved() },
            onRelease = { it.player = null },
            update = {
                it.player = player
                it.resizeMode = resizeMode
                state?.videoViewObserver?.videoView = it
            },
        )
    }
}

/** What the floating window has to know about the view that shows the video. */
internal interface VideoViewObserver {
    var videoView: KinelarkVideoView?

    /** Called at every step of a scroll. */
    fun onVideoMoved()
}

private val VideoViewState.videoViewObserver get() = pictureInPicture as? VideoViewObserver

@Composable
internal actual fun BackHandler(onBack: () -> Unit) = androidx.activity.compose.BackHandler(onBack = onBack)

internal tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
