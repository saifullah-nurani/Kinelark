@file:androidx.annotation.OptIn(UnstableApi::class)

package io.github.saifullah.nurani.kinelark

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.Rect
import android.view.SurfaceView
import android.view.TextureView
import android.view.View
import android.view.ViewGroup
import androidx.media3.common.util.UnstableApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * Shows the picture of a [KinelarkPlayer], without any controls. Compose apps can use `VideoSurface`
 * from `kinelark-compose` instead.
 *
 * A player draws into one view at a time: the last view it was given to.
 */
@SuppressLint("ViewConstructor") // Made in code only, because the surface type cannot change later.
public class KinelarkVideoView(
    context: Context,
    surfaceType: SurfaceType = SurfaceType.Surface,
) : ViewGroup(context) {

    private val surface: View = when (surfaceType) {
        SurfaceType.Surface -> SurfaceView(context)
        SurfaceType.Texture -> TextureView(context)
    }

    /** Hides the last frame of the previous video until the current one has a frame. */
    private val shutter = View(context).apply { setBackgroundColor(Color.BLACK) }
    private var stateJob: Job? = null
    private var videoSize: VideoSize? = null

    /** The player to show. Set it to null when the view is no longer needed. */
    public var player: KinelarkPlayer? = null
        set(value) {
            if (field === value) return
            field?.let(::detach)
            field = value
            value?.let(::attach)
            observeState()
        }

    /** How the video fills this view. */
    public var resizeMode: ResizeMode = ResizeMode.Fit
        set(value) {
            if (field == value) return
            field = value
            requestLayout()
        }

    /**
     * The visible part of the picture in the window, without the black bars around it, or null when nothing
     * of it is visible. `PictureInPictureParams.Builder.setSourceRectHint` wants exactly this.
     */
    public fun getVisibleVideoBounds(): Rect? = Rect().takeIf { surface.getGlobalVisibleRect(it) }

    init {
        setBackgroundColor(Color.BLACK)
        addView(surface)
        addView(shutter)
    }

    private fun attach(player: KinelarkPlayer) {
        val exo = player.exoEngine?.exo ?: return
        when (surface) {
            is SurfaceView -> exo.setVideoSurfaceView(surface)
            is TextureView -> exo.setVideoTextureView(surface)
        }
    }

    private fun detach(player: KinelarkPlayer) {
        val exo = player.exoEngine?.exo ?: return
        when (surface) {
            is SurfaceView -> exo.clearVideoSurfaceView(surface)
            is TextureView -> exo.clearVideoTextureView(surface)
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        observeState()
    }

    override fun onDetachedFromWindow() {
        stateJob?.cancel()
        stateJob = null
        super.onDetachedFromWindow()
    }

    private fun observeState() {
        stateJob?.cancel()
        stateJob = null
        val player = player
        if (player == null || !isAttachedToWindow) {
            keepScreenOn = false
            if (player == null) shutter.visibility = VISIBLE
            return
        }
        stateJob = viewScope.launch(Dispatchers.Main.immediate) {
            launch {
                player.state.map { it.videoSize }.distinctUntilChanged().collect {
                    videoSize = it
                    requestLayout()
                }
            }
            launch {
                player.state.map { it.hasRenderedFirstFrame }.distinctUntilChanged().collect {
                    shutter.visibility = if (it) GONE else VISIBLE
                }
            }
            player.state.map { it.isPlaying }.distinctUntilChanged().collect { keepScreenOn = it }
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = getDefaultSize(suggestedMinimumWidth, widthMeasureSpec)
        val height = getDefaultSize(suggestedMinimumHeight, heightMeasureSpec)
        setMeasuredDimension(width, height)
        val (childWidth, childHeight) = surfaceSize(width, height)
        surface.measure(
            MeasureSpec.makeMeasureSpec(childWidth, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(childHeight, MeasureSpec.EXACTLY),
        )
        shutter.measure(
            MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY),
        )
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        val x = (right - left - surface.measuredWidth) / 2
        val y = (bottom - top - surface.measuredHeight) / 2
        surface.layout(x, y, x + surface.measuredWidth, y + surface.measuredHeight)
        shutter.layout(0, 0, right - left, bottom - top)
    }

    private fun surfaceSize(width: Int, height: Int): Pair<Int, Int> {
        val video = videoSize
        if (video == null || width == 0 || height == 0 || resizeMode == ResizeMode.Stretch) return width to height
        val isVideoWider = video.aspectRatio > width.toFloat() / height
        val matchWidth = isVideoWider == (resizeMode == ResizeMode.Fit)
        return if (matchWidth) {
            width to (width / video.aspectRatio).roundToInt()
        } else {
            (height * video.aspectRatio).roundToInt() to height
        }
    }

    private companion object {
        val viewScope = MainScope()
    }
}
