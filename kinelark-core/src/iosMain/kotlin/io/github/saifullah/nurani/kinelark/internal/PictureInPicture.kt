package io.github.saifullah.nurani.kinelark.internal

import platform.AVFoundation.AVPlayerLayer
import platform.AVKit.AVPictureInPictureController
import platform.AVKit.AVPictureInPictureControllerDelegateProtocol
import platform.Foundation.NSError
import platform.darwin.DISPATCH_TIME_NOW
import platform.darwin.NSObject
import platform.darwin.dispatch_after
import platform.darwin.dispatch_get_main_queue
import platform.darwin.dispatch_time

/** Picture-in-picture for one player layer. The system only allows it on some devices. */
internal class PictureInPicture(
    layer: AVPlayerLayer,
    private val onChange: (isActive: Boolean) -> Unit,
    private val onOpened: () -> Unit,
    private val onRestore: () -> Unit,
) {
    // The controller keeps only a weak reference to its delegate.
    private val delegate = Delegate(this)
    private val controller: AVPictureInPictureController? =
        if (isSupported) AVPictureInPictureController(playerLayer = layer) else null

    init {
        controller?.delegate = delegate
    }

    var startsAutomatically: Boolean
        get() = controller?.canStartPictureInPictureAutomaticallyFromInline ?: false
        set(value) {
            controller?.canStartPictureInPictureAutomaticallyFromInline = value
        }

    /** Set while a request waits for the system. */
    private var possibleObserver: PropertyObserver? = null

    /** A new controller, or a video that has just started, needs a moment before the window is possible. */
    fun start() {
        val controller = controller ?: return
        if (controller.pictureInPicturePossible) {
            controller.startPictureInPicture()
            return
        }
        if (possibleObserver != null) return
        val observer = PropertyObserver(controller, listOf("pictureInPicturePossible")) {
            if (possibleObserver == null || !controller.pictureInPicturePossible) return@PropertyObserver
            stopWaiting()
            controller.startPictureInPicture()
        }
        possibleObserver = observer
        // After this time the window would come as a surprise.
        dispatch_after(dispatch_time(DISPATCH_TIME_NOW, WAIT_NANOS), dispatch_get_main_queue()) {
            if (possibleObserver === observer) stopWaiting()
        }
    }

    private fun stopWaiting() {
        possibleObserver?.stop()
        possibleObserver = null
    }

    fun stop() {
        stopWaiting()
        controller?.stopPictureInPicture()
    }

    fun dispose() {
        stop()
        controller?.delegate = null
    }

    private class Delegate(private val owner: PictureInPicture) : NSObject(), AVPictureInPictureControllerDelegateProtocol {

        // Before the app goes to the background, so the player knows that it must not pause.
        override fun pictureInPictureControllerWillStartPictureInPicture(
            pictureInPictureController: AVPictureInPictureController,
        ) = owner.onChange(true)

        override fun pictureInPictureControllerDidStartPictureInPicture(
            pictureInPictureController: AVPictureInPictureController,
        ) = owner.onOpened()

        override fun pictureInPictureController(
            pictureInPictureController: AVPictureInPictureController,
            failedToStartPictureInPictureWithError: NSError,
        ) = owner.onChange(false)

        override fun pictureInPictureControllerDidStopPictureInPicture(
            pictureInPictureController: AVPictureInPictureController,
        ) = owner.onChange(false)

        override fun pictureInPictureController(
            pictureInPictureController: AVPictureInPictureController,
            restoreUserInterfaceForPictureInPictureStopWithCompletionHandler: (Boolean) -> Unit,
        ) {
            owner.onRestore()
            restoreUserInterfaceForPictureInPictureStopWithCompletionHandler(true)
        }
    }

    companion object {
        private const val WAIT_NANOS = 2_000_000_000L

        val isSupported: Boolean get() = AVPictureInPictureController.isPictureInPictureSupported()
    }
}
