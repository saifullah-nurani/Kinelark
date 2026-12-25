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
import platform.UIKit.UIViewAnimationOptionCurveLinear
import platform.UIKit.UIViewMeta
import platform.UIKit.snapshotViewAfterScreenUpdates
import platform.darwin.DISPATCH_TIME_NOW
import platform.darwin.dispatch_after
import platform.darwin.dispatch_get_main_queue
import platform.darwin.dispatch_time

/** How long the floating window flies until it covers the view it comes back to. */
private const val LANDING_NANOS = 300_000_000L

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

    /** Lies above everything that iOS draws into the layer while the video is in the floating window. */
    internal val cover: UIView = UIView(frame = CGRectZero.readValue())

    /** The floating window has taken the picture out of this view. */
    private var isPictureAway: Boolean = false
        set(value) {
            field = value
            updateCover()
        }

    /** The floating window flies back to this view. */
    private var isReturning: Boolean = false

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

    /**
     * While the video is in the floating window, iOS shows a symbol and a short text in this view. With false
     * the view is black instead, so you can put something of your own there.
     */
    public var showsPictureInPicturePlaceholder: Boolean = true
        set(value) {
            field = value
            updateCover()
        }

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
            onOpened = { isPictureAway = true },
            onRestore = ::onPictureInPictureReturns,
        ).also { pictureInPicture = it }
    }

    internal fun onPictureInPictureChanged(isActive: Boolean) {
        if (isPictureInPictureActive == isActive) return
        isPictureInPictureActive = isActive
        isReturning = false
        if (isActive) holdPicture() else isPictureAway = false
        cover.hidden = !isActive
        player?.avEngine?.isInPictureInPicture = isActive
        onPictureInPictureChange?.invoke(isActive)
    }

    init {
        backgroundColor = UIColor.blackColor
        clipsToBounds = true
        cover.layer.zPosition = 1.0
        cover.hidden = true
        addSubview(cover)
    }

    private fun updateCover() {
        val hidesPlaceholder = isPictureAway && !showsPictureInPicturePlaceholder
        cover.backgroundColor = if (hidesPlaceholder) UIColor.blackColor else UIColor.clearColor
    }

    override fun layoutSubviews() {
        super.layoutSubviews()
        cover.setFrame(bounds)
        // iOS adds its placeholder to the layer in the moment when the picture moves to the window. A cover
        // that comes earlier would hide the picture, and a later one would let the placeholder flash up.
        if (isPictureInPictureActive && !isReturning) isPictureAway = true
    }

    /** The picture can leave a moment before the window is on screen. A still one fills this gap. */
    private fun holdPicture() {
        if (window == null) return
        val still = snapshotViewAfterScreenUpdates(false) ?: return
        cover.addSubview(still)
        animateWithDuration(
            duration = 0.2,
            delay = 0.2,
            options = UIViewAnimationOptionCurveLinear,
            animations = { still.alpha = 0.0 },
            completion = { still.removeFromSuperview() },
        )
    }

    private fun onPictureInPictureReturns() {
        isReturning = true
        onPictureInPictureRestore?.invoke()
        // A cover that stays until the window is gone would be seen for a moment.
        dispatch_after(dispatch_time(DISPATCH_TIME_NOW, LANDING_NANOS), dispatch_get_main_queue()) {
            if (isReturning) isPictureAway = false
        }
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
