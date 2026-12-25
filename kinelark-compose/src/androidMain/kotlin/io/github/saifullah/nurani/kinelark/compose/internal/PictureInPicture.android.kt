package io.github.saifullah.nurani.kinelark.compose.internal

import android.app.PendingIntent
import android.app.PictureInPictureParams
import android.app.RemoteAction
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Rational
import android.view.Choreographer
import androidx.activity.ComponentActivity
import androidx.annotation.RequiresApi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.VectorPath
import androidx.compose.ui.graphics.vector.toPath
import androidx.compose.ui.platform.LocalContext
import androidx.core.app.PictureInPictureModeChangedInfo
import androidx.core.content.ContextCompat
import androidx.core.graphics.createBitmap
import androidx.core.util.Consumer
import androidx.lifecycle.Lifecycle
import io.github.saifullah.nurani.kinelark.KinelarkPlayer
import io.github.saifullah.nurani.kinelark.KinelarkVideoView
import io.github.saifullah.nurani.kinelark.compose.VideoViewState
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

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
    LaunchedEffect(control) {
        val shown = player.state.map { it.playAction to it.videoSize }.distinctUntilChanged()
        combine(shown, snapshotFlow { state.autoPictureInPicture }) { _, _ -> }.collect { control.update() }
    }
}

/** Moves the whole activity into the floating window, where [VideoViewState] then shows only the video. */
@RequiresApi(Build.VERSION_CODES.O)
internal class ActivityPictureInPicture(
    private val activity: ComponentActivity,
    private val player: KinelarkPlayer,
    private val state: VideoViewState,
) : PictureInPictureControl, VideoViewObserver {

    /** Where the video is on screen, for a smooth animation. */
    override var videoView: KinelarkVideoView? = null

    override val isSupported: Boolean =
        activity.packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE) && isDeclared()

    private val playIntent = "${activity.packageName}.kinelark.PLAY_PAUSE.${System.identityHashCode(this)}"
    private val handler = Handler(Looper.getMainLooper())
    private val icons = mutableMapOf<PlayAction, Icon>()
    private var isReceiverRegistered = false

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = player.togglePlayback()
    }
    private val modeListener = Consumer<PictureInPictureModeChangedInfo> { onModeChanged(it.isInPictureInPictureMode) }
    private val leaveListener = Runnable(::onUserLeaves)
    private val updateLater = Runnable(::update)

    /** For the case that the window never opens. */
    private val showEverythingAgain = Runnable { state.isEnteringPictureInPicture = false }

    /** The user closed the window with its X. The activity then stays stopped, so nothing should play on. */
    private val pauseWhenClosed = Runnable {
        if (!activity.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) player.pause()
    }

    fun start() {
        state.pictureInPicture = this
        activity.addOnPictureInPictureModeChangedListener(modeListener)
        activity.addOnUserLeaveHintListener(leaveListener)
        // The activity was recreated inside the floating window.
        if (activity.isInPictureInPictureMode) onModeChanged(true)
    }

    fun stop() {
        activity.removeOnPictureInPictureModeChangedListener(modeListener)
        activity.removeOnUserLeaveHintListener(leaveListener)
        handler.removeCallbacksAndMessages(null)
        waiting -= this
        if (owner === this) chooseNext()
        unregisterReceiver()
        if (state.pictureInPicture === this) state.pictureInPicture = null
        state.isInPictureInPicture = false
        state.isEnteringPictureInPicture = false
        videoView = null
    }

    override fun enter() {
        if (state.isEnteringPictureInPicture) return
        hideControls()
        // The system animates what is on screen, so the frame without the controls has to be drawn first.
        val choreographer = Choreographer.getInstance()
        choreographer.postFrameCallback {
            choreographer.postFrameCallback {
                // The video may have left the screen meanwhile.
                if (state.pictureInPicture === this) openWindow()
            }
        }
    }

    override fun exit() = Unit

    /** Keeps the window and the animation of the system in line with the player. */
    fun update() {
        if (shouldAutoEnter()) waiting += this else waiting -= this
        when {
            state.isInPictureInPicture -> setParams(params())
            // The window shows another video.
            owner?.state?.isInPictureInPicture == true -> Unit
            else -> chooseNext()
        }
    }

    /** The settings of the window belong to the activity, so all videos in it have to agree on one of them. */
    private fun chooseNext() {
        val last = owner
        val next = waiting.lastOrNull { it.activity === activity }
        owner = next
        if (next != null) {
            next.setParams(next.params())
        } else if (last === this && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            setParams(PictureInPictureParams.Builder().setAutoEnterEnabled(false).build())
        }
    }

    /** The system has to know where the video is, but not at every step of a scroll. */
    override fun onVideoMoved() {
        if (owner !== this) return
        handler.removeCallbacks(updateLater)
        handler.postDelayed(updateLater, 250)
    }

    private fun onUserLeaves() {
        if (owner !== this || state.isInPictureInPicture || !shouldAutoEnter()) return
        hideControls()
        // From Android 12 on, the system opens the window by itself.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) openWindow()
    }

    private fun hideControls() {
        state.isEnteringPictureInPicture = true
        handler.removeCallbacks(showEverythingAgain)
        handler.postDelayed(showEverythingAgain, 1_500)
    }

    private fun openWindow() {
        owner = this
        val isOpening = try {
            activity.enterPictureInPictureMode(params())
        } catch (_: IllegalStateException) {
            false
        }
        if (!isOpening) {
            state.isEnteringPictureInPicture = false
            chooseNext()
        }
    }

    /** Also while a video that already showed a picture waits for more data. */
    private fun shouldAutoEnter() =
        state.autoPictureInPicture && player.state.value.run { playAction == PlayAction.Pause && videoSize != null }

    private fun setParams(params: PictureInPictureParams) {
        try {
            activity.setPictureInPictureParams(params)
        } catch (_: IllegalStateException) {
            // The activity is already going away.
        }
    }

    private fun onModeChanged(isInWindow: Boolean) {
        if (isInWindow) {
            // The app opened the window itself, or was recreated in it. Then it belongs to a video that plays.
            if (owner == null && player.state.value.playWhenReady) owner = this
            if (owner !== this) return
            showInWindow(true)
            registerReceiver()
            setParams(params())
        } else if (state.isInPictureInPicture) {
            showInWindow(false)
            unregisterReceiver()
            chooseNext()
            pauseWhenClosed.run()
            handler.postDelayed(pauseWhenClosed, 400)
        }
    }

    private fun showInWindow(value: Boolean) {
        state.isInPictureInPicture = value
        state.isEnteringPictureInPicture = false
    }

    private fun params(): PictureInPictureParams = PictureInPictureParams.Builder().apply {
        val playerState = player.state.value
        playerState.videoSize?.takeIf { it.width > 0 && it.height > 0 }?.let { size ->
            // The system throws for shapes outside of this range.
            val ratio = size.aspectRatio.coerceIn(1 / 2.39f, 2.39f)
            setAspectRatio(Rational((ratio * 1_000).toInt(), 1_000))
        }
        videoView?.getVisibleVideoBounds()?.let(::setSourceRectHint)
        // With a media session the system already shows its buttons.
        if (!player.config.playInBackground) setActions(listOf(remoteAction(playerState.playAction)))
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            setAutoEnterEnabled(shouldAutoEnter())
            setSeamlessResizeEnabled(true)
        }
    }.build()

    private fun remoteAction(action: PlayAction): RemoteAction {
        val label = action.label(state.strings)
        val intent = Intent(playIntent).setPackage(activity.packageName)
        return RemoteAction(
            icons.getOrPut(action) { Icon.createWithBitmap(action.icon.toBitmap(ICON_SIZE_PX)) },
            label,
            label,
            PendingIntent.getBroadcast(activity, 0, intent, PendingIntent.FLAG_IMMUTABLE),
        )
    }

    private fun registerReceiver() {
        if (isReceiverRegistered) return
        isReceiverRegistered = true
        ContextCompat.registerReceiver(activity, receiver, IntentFilter(playIntent), ContextCompat.RECEIVER_NOT_EXPORTED)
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

        /** Sharp on every screen. The system scales it down. */
        const val ICON_SIZE_PX = 128

        /** The video that has the window or gets it next. There is one window, but an app may show many videos. */
        var owner: ActivityPictureInPicture? = null

        /** The videos that want the window when the user leaves the app. The one that started last comes last. */
        val waiting = LinkedHashSet<ActivityPictureInPicture>()
    }
}

/** The system draws the buttons of the window, and it takes only pictures and resources. */
private fun ImageVector.toBitmap(sizePx: Int): Bitmap {
    val bitmap = createBitmap(sizePx, sizePx)
    val canvas = Canvas(bitmap)
    canvas.scale(sizePx / viewportWidth, sizePx / viewportHeight)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    for (part in root.filterIsInstance<VectorPath>()) {
        paint.style = if (part.stroke == null) Paint.Style.FILL else Paint.Style.STROKE
        paint.strokeWidth = part.strokeLineWidth
        canvas.drawPath(part.pathData.toPath().asAndroidPath(), paint)
    }
    return bitmap
}
