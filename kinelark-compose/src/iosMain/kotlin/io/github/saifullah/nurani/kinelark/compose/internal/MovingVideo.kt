@file:OptIn(ExperimentalForeignApi::class)

package io.github.saifullah.nurani.kinelark.compose.internal

import io.github.saifullah.nurani.kinelark.KinelarkVideoView
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.readValue
import platform.CoreGraphics.CGRectZero
import platform.UIKit.UIView
import platform.UIKit.snapshotViewAfterScreenUpdates

/**
 * The native view of one video, and the places in the app that want to show it.
 *
 * Fullscreen is a second place while the first one is still there. The same view moves to it and back, because
 * a new view would be black until the next frame of the video.
 */
internal class MovingVideo(private val onDispose: () -> Unit) {

    val view = KinelarkVideoView()

    private val places = mutableListOf<VideoPlace>()

    fun add(place: VideoPlace) {
        places += place
        if (view.superview == null) moveTo(place)
    }

    fun remove(place: VideoPlace) {
        places -= place
        when {
            places.isEmpty() -> {
                onDispose()
                view.dispose()
            }
            view.superview === place -> moveTo(places.last())
        }
    }

    /** Returns to the place it came from. When that one is gone, a new one takes the view as it appears. */
    fun goBack() = moveTo(places.first())

    fun moveTo(place: VideoPlace) {
        val before = view.superview as? VideoPlace
        if (before === place) return
        before?.keepStill(view)
        place.take(view)
    }
}

/** One place of a [MovingVideo]. It takes the view when it appears on screen. */
internal class VideoPlace(private val video: MovingVideo) : UIView(frame = CGRectZero.readValue()) {

    /** Applied to the view whenever it is here. */
    var settings: (KinelarkVideoView) -> Unit = {}
        set(value) {
            field = value
            if (video.view.superview === this) value(video.view)
        }

    init {
        video.add(this)
    }

    fun take(view: KinelarkVideoView) {
        clear()
        addSubview(view)
        settings(view)
        setNeedsLayout()
    }

    /** Both places can be seen while one fades into the other, so this one keeps the last picture. */
    fun keepStill(view: KinelarkVideoView) {
        val still = view.snapshotViewAfterScreenUpdates(false) ?: return
        clear()
        addSubview(still)
        setNeedsLayout()
    }

    fun leave() = video.remove(this)

    private fun clear() = subviews.forEach { (it as UIView).removeFromSuperview() }

    override fun didMoveToWindow() {
        super.didMoveToWindow()
        if (window != null) video.moveTo(this)
    }

    override fun layoutSubviews() {
        super.layoutSubviews()
        subviews.forEach { (it as UIView).setFrame(bounds) }
    }
}
