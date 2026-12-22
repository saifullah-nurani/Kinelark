@file:OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)

package io.github.saifullah.nurani.kinelark

import io.github.saifullah.nurani.kinelark.internal.PropertyObserver
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.ObjCClass
import kotlinx.cinterop.readValue
import platform.AVFoundation.AVLayerVideoGravityResize
import platform.AVFoundation.AVLayerVideoGravityResizeAspect
import platform.AVFoundation.AVLayerVideoGravityResizeAspectFill
import platform.AVFoundation.AVPlayerLayer
import platform.CoreGraphics.CGRectZero
import platform.UIKit.UIColor
import platform.UIKit.UIView
import platform.UIKit.UIViewMeta

/**
 * Shows the picture of a [KinelarkPlayer], without any controls. Compose apps can use `VideoSurface`
 * from `kinelark-compose` instead.
 */
public class KinelarkVideoView : UIView(frame = CGRectZero.readValue()) {

    internal companion object : UIViewMeta() {
        override fun layerClass(): ObjCClass = AVPlayerLayer
    }

    internal val playerLayer: AVPlayerLayer get() = layer as AVPlayerLayer

    private val readyObserver = PropertyObserver(playerLayer, listOf("readyForDisplay")) { reportFirstFrame() }

    /** The player to show. Set it to null when the view is no longer needed. */
    public var player: KinelarkPlayer? = null
        set(value) {
            if (field === value) return
            field = value
            playerLayer.player = value?.avEngine?.player
            reportFirstFrame()
        }

    /** How the video fills this view. */
    public var resizeMode: ResizeMode = ResizeMode.Fit
        set(value) {
            field = value
            playerLayer.videoGravity = when (value) {
                ResizeMode.Fit -> AVLayerVideoGravityResizeAspect
                ResizeMode.Crop -> AVLayerVideoGravityResizeAspectFill
                ResizeMode.Stretch -> AVLayerVideoGravityResize
            }!!
        }

    init {
        backgroundColor = UIColor.blackColor
        clipsToBounds = true
    }

    private fun reportFirstFrame() {
        if (playerLayer.readyForDisplay) player?.avEngine?.onFirstFrame()
    }

    /** Stops watching the player. Call it once, when the view goes away for good. */
    public fun dispose() {
        player = null
        readyObserver.stop()
    }
}
