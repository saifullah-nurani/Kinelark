package io.github.saifullah.nurani.kinelark.compose.internal

import android.app.PendingIntent
import android.app.PictureInPictureParams
import android.app.RemoteAction
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Rect
import android.graphics.drawable.Icon
import android.os.Build
import android.util.Rational
import androidx.activity.ComponentActivity
import androidx.annotation.RequiresApi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.core.app.PictureInPictureModeChangedInfo
import androidx.core.content.ContextCompat
import androidx.core.util.Consumer
import io.github.saifullah.nurani.kinelark.KinelarkPlayer
import io.github.saifullah.nurani.kinelark.KinelarkVideoView
import io.github.saifullah.nurani.kinelark.compose.VideoViewState

@Composable
internal actual fun PictureInPictureEffect(player: KinelarkPlayer, state: VideoViewState) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
    val activity = LocalContext.current.findActivity() as? ComponentActivity ?: return
    val control = remember(activity, player, state) { ActivityPictureInPicture(activity, player, state) }
    if (!control.isSupported) return

    DisposableEffect(control) {
        control.start()
        onDispose(control::stop)
    }
    val playerState by player.state.collectAsState()
    LaunchedEffect(control, playerState.playWhenReady, playerState.isPlaying, playerState.videoSize, state.autoPictureInPicture) {
        control.update()
    }
}

/** Moves the whole activity into the floating window, where [VideoViewState] then shows only the video. */
@RequiresApi(Build.VERSION_CODES.O)
internal class ActivityPictureInPicture(
    private val activity: ComponentActivity,
    private val player: KinelarkPlayer,
    private val state: VideoViewState,
) : PictureInPictureControl {

    /** Where the video is on screen, for a smooth animation. */
    var videoView: KinelarkVideoView? = null

    override val isSupported: Boolean =
        activity.packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE) && isDeclared()

    private val playAction = "${activity.packageName}.kinelark.PLAY_PAUSE.${System.identityHashCode(this)}"

    /** This video asked for the window. There may be others in the same activity. */
    private var isRequested = false
    private var isAutoEnterSet = false
    private var isReceiverRegistered = false

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (player.state.value.playWhenReady) player.pause() else player.play()
        }
    }
    private val modeListener = Consumer<PictureInPictureModeChangedInfo> { onModeChanged(it.isInPictureInPictureMode) }

    /** From Android 12 on, the system enters by itself when the parameters say so. */
    private val leaveListener = Runnable {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S && shouldAutoEnter()) enter()
    }

    fun start() {
        state.pictureInPicture = this
        activity.addOnPictureInPictureModeChangedListener(modeListener)
        activity.addOnUserLeaveHintListener(leaveListener)
        // The activity was recreated inside the floating window.
        if (activity.isInPictureInPictureMode && player.state.value.playWhenReady) onModeChanged(true)
    }

    fun stop() {
        activity.removeOnPictureInPictureModeChangedListener(modeListener)
        activity.removeOnUserLeaveHintListener(leaveListener)
        if (isAutoEnterSet && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            setParams(PictureInPictureParams.Builder().setAutoEnterEnabled(false).build())
        }
        unregisterReceiver()
        if (state.pictureInPicture === this) state.pictureInPicture = null
        state.isInPictureInPicture = false
        videoView = null
    }

    override fun enter() {
        isRequested = true
        isRequested = try {
            activity.enterPictureInPictureMode(params())
        } catch (_: IllegalStateException) {
            false
        }
    }

    override fun exit() = Unit

    fun update() {
        val autoEnter = shouldAutoEnter()
        if (!state.isInPictureInPicture && !autoEnter && !isAutoEnterSet) return
        isAutoEnterSet = autoEnter
        setParams(params())
    }

    private fun shouldAutoEnter() = state.autoPictureInPicture && player.state.value.playWhenReady && player.state.value.isPlaying

    private fun setParams(params: PictureInPictureParams) {
        try {
            activity.setPictureInPictureParams(params)
        } catch (_: IllegalStateException) {
            // The activity is already going away.
        }
    }

    private fun onModeChanged(isInPictureInPicture: Boolean) {
        val isOurs = isRequested || isAutoEnterSet || player.state.value.playWhenReady
        state.isInPictureInPicture = isInPictureInPicture && isOurs
        if (state.isInPictureInPicture) {
            registerReceiver()
            setParams(params())
        } else {
            isRequested = false
            unregisterReceiver()
        }
    }

    private fun params(): PictureInPictureParams {
        val playerState = player.state.value
        return PictureInPictureParams.Builder().apply {
            playerState.videoSize?.takeIf { it.width > 0 && it.height > 0 }?.let { size ->
                // The system throws for shapes outside of this range.
                val ratio = size.aspectRatio.coerceIn(1 / 2.39f, 2.39f)
                setAspectRatio(Rational((ratio * 1_000).toInt(), 1_000))
            }
            val bounds = Rect()
            if (videoView?.getGlobalVisibleRect(bounds) == true) setSourceRectHint(bounds)
            // With a media session the system already shows its buttons.
            if (!player.config.playInBackground) setActions(listOf(playPauseAction(playerState.playWhenReady)))
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                setAutoEnterEnabled(shouldAutoEnter())
                setSeamlessResizeEnabled(true)
            }
        }.build()
    }

    private fun playPauseAction(isPlaying: Boolean): RemoteAction {
        val label = if (isPlaying) "Pause" else "Play"
        val icon = if (isPlaying) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play
        val intent = Intent(playAction).setPackage(activity.packageName)
        return RemoteAction(
            Icon.createWithResource(activity, icon),
            label,
            label,
            PendingIntent.getBroadcast(activity, 0, intent, PendingIntent.FLAG_IMMUTABLE),
        )
    }

    private fun registerReceiver() {
        if (isReceiverRegistered) return
        isReceiverRegistered = true
        ContextCompat.registerReceiver(activity, receiver, IntentFilter(playAction), ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    private fun unregisterReceiver() {
        if (!isReceiverRegistered) return
        isReceiverRegistered = false
        activity.unregisterReceiver(receiver)
    }

    private fun isDeclared(): Boolean = try {
        activity.packageManager.getActivityInfo(activity.componentName, 0).flags and FLAG_SUPPORTS_PICTURE_IN_PICTURE != 0
    } catch (_: PackageManager.NameNotFoundException) {
        false
    }

    private companion object {
        /** `ActivityInfo.FLAG_SUPPORTS_PICTURE_IN_PICTURE`, which the SDK does not publish. */
        const val FLAG_SUPPORTS_PICTURE_IN_PICTURE = 0x400000
    }
}
