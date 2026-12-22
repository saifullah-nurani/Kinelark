package io.github.saifullah.nurani.kinelark.internal

import platform.AVFoundation.AVPlayerLayer
import platform.AVKit.AVPictureInPictureController
import platform.AVKit.AVPictureInPictureControllerDelegateProtocol
import platform.Foundation.NSError
import platform.darwin.NSObject

/** Picture-in-picture for one player layer. The system only allows it on some devices. */
internal class PictureInPicture(
    layer: AVPlayerLayer,
    private val onChange: (isActive: Boolean) -> Unit,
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

    fun start() {
        controller?.startPictureInPicture()
    }

    fun stop() {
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
        val isSupported: Boolean get() = AVPictureInPictureController.isPictureInPictureSupported()
    }
}
