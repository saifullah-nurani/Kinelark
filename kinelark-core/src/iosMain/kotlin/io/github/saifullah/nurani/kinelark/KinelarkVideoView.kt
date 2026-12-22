@file:OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)

package io.github.saifullah.nurani.kinelark

import io.github.saifullah.nurani.kinelark.internal.PictureInPicture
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

    private var pictureInPicture: PictureInPicture? = null

    /** The player to show. Set it to null when the view is no longer needed. */
    public var player: KinelarkPlayer? = null
        set(value) {
            if (field === value) return
            if (isPictureInPictureActive) {
                field?.avEngine?.isInPictureInPicture = false
                value?.avEngine?.isInPictureInPicture = true
            }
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

    /**
     * This device can show videos in a floating window. The app also needs the `audio` background
     * mode, or the system refuses to start it.
     */
    public val isPictureInPictureSupported: Boolean get() = PictureInPicture.isSupported

    /** The video is in the floating window now. */
    public var isPictureInPictureActive: Boolean = false
        private set

    /** Called when the floating window opens or closes. */
    public var onPictureInPictureChange: ((isActive: Boolean) -> Unit)? = null

    /** Called when the user asks to go back from the floating window to the app. */
    public var onPictureInPictureRestore: (() -> Unit)? = null

    /** Open the floating window when the user leaves the app while the video plays. */
    public var startsPictureInPictureAutomatically: Boolean = false
        set(value) {
            field = value
            if (value || pictureInPicture != null) preparePictureInPicture()?.startsAutomatically = value
        }

    /** Opens the floating window. Does nothing when it is not supported. */
    public fun startPictureInPicture() {
        preparePictureInPicture()?.start()
    }

    /** Brings the video back into this view. */
    public fun stopPictureInPicture() {
        pictureInPicture?.stop()
    }

    private fun preparePictureInPicture(): PictureInPicture? {
        if (!isPictureInPictureSupported) return null
        return pictureInPicture ?: PictureInPicture(
            layer = playerLayer,
            onChange = ::onPictureInPictureChanged,
            onRestore = { onPictureInPictureRestore?.invoke() },
        ).also { pictureInPicture = it }
    }

    private fun onPictureInPictureChanged(isActive: Boolean) {
        if (isPictureInPictureActive == isActive) return
        isPictureInPictureActive = isActive
        player?.avEngine?.isInPictureInPicture = isActive
        onPictureInPictureChange?.invoke(isActive)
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
        pictureInPicture?.dispose()
        pictureInPicture = null
        onPictureInPictureChanged(false)
        player = null
        readyObserver.stop()
    }
}
