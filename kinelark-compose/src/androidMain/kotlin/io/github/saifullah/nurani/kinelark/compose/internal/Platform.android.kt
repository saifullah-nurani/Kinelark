package io.github.saifullah.nurani.kinelark.compose.internal

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import io.github.saifullah.nurani.kinelark.KinelarkPlayer
import io.github.saifullah.nurani.kinelark.KinelarkVideoView
import io.github.saifullah.nurani.kinelark.ResizeMode
import io.github.saifullah.nurani.kinelark.SurfaceType
import io.github.saifullah.nurani.kinelark.compose.VideoViewState

internal actual val isWholeScreenInPictureInPicture: Boolean = true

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
            modifier = modifier,
            onRelease = { it.player = null },
            update = {
                it.player = player
                it.resizeMode = resizeMode
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    (state?.pictureInPicture as? ActivityPictureInPicture)?.videoView = it
                }
            },
        )
    }
}

internal tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
