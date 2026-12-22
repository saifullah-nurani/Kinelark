@file:OptIn(ExperimentalForeignApi::class)

package io.github.saifullah.nurani.kinelark.compose.internal

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.uikit.LocalUIViewController
import androidx.compose.ui.window.ComposeUIViewController
import io.github.saifullah.nurani.kinelark.KinelarkPlayer
import io.github.saifullah.nurani.kinelark.compose.FullscreenOrientation
import io.github.saifullah.nurani.kinelark.compose.VideoViewState
import io.github.saifullah.nurani.kinelark.compose.rotation.KinelarkRotatingScreenProtocol
import io.github.saifullah.nurani.kinelark.compose.rotation.kinelarkTurnScreen
import kotlinx.cinterop.ExperimentalForeignApi
import platform.Foundation.NSSelectorFromString
import platform.UIKit.UIApplication
import platform.UIKit.UIColor
import platform.UIKit.UIInterfaceOrientationMask
import platform.UIKit.UIInterfaceOrientationMaskLandscape
import platform.UIKit.UIInterfaceOrientationMaskPortrait
import platform.UIKit.UIInterfaceOrientationUnknown
import platform.UIKit.UIModalPresentationOverFullScreen
import platform.UIKit.UIModalTransitionStyleCrossDissolve
import platform.UIKit.UIView
import platform.UIKit.UIViewAutoresizingFlexibleHeight
import platform.UIKit.UIViewAutoresizingFlexibleWidth
import platform.UIKit.UIViewController
import platform.UIKit.addChildViewController
import platform.UIKit.didMoveToParentViewController
import platform.UIKit.setNeedsUpdateOfSupportedInterfaceOrientations

/** A screen of its own, because only a view controller can turn the device and hide the status bar. */
@Composable
internal actual fun FullscreenHost(player: KinelarkPlayer, state: VideoViewState, content: @Composable () -> Unit) {
    val parent = LocalUIViewController.current
    val currentContent by rememberUpdatedState(content)
    val playerState by player.state.collectAsState()
    val isPortrait = playerState.videoSize?.run { height > width }
    val orientations = when {
        state.fullscreenOrientation == FullscreenOrientation.Unchanged || isPortrait == null -> null
        isPortrait -> UIInterfaceOrientationMaskPortrait
        else -> UIInterfaceOrientationMaskLandscape
    }
    val screen = remember(parent) { FullscreenController(ComposeUIViewController { currentContent() }, orientations) }

    LaunchedEffect(screen, orientations) { screen.wantedOrientations = orientations }
    DisposableEffect(screen) {
        screen.open(parent.topmost())
        onDispose { screen.close() }
    }
}

private tailrec fun UIViewController.topmost(): UIViewController {
    val next = presentedViewController?.takeUnless { it.isBeingDismissed() } ?: return this
    return next.topmost()
}

private class FullscreenController(
    private val content: UIViewController,
    wantedOrientations: UIInterfaceOrientationMask?,
) : UIViewController(nibName = null, bundle = null), KinelarkRotatingScreenProtocol {

    var wantedOrientations: UIInterfaceOrientationMask? = wantedOrientations
        set(value) {
            if (field == value) return
            field = value
            if (respondsToSelector(NSSelectorFromString("setNeedsUpdateOfSupportedInterfaceOrientations"))) {
                setNeedsUpdateOfSupportedInterfaceOrientations()
            }
        }

    private var orientationBefore: UIInterfaceOrientationMask? = null
    private var isOpen = false
    private var isClosed = false

    init {
        // A plain fullscreen style removes the screen below, which stops its composition. Then nothing
        // there could close this screen again.
        modalPresentationStyle = UIModalPresentationOverFullScreen
        modalPresentationCapturesStatusBarAppearance = true
        modalTransitionStyle = UIModalTransitionStyleCrossDissolve
    }

    fun open(parent: UIViewController) {
        orientationBefore = parent.view.window?.windowScene?.interfaceOrientation
            ?.takeIf { it != UIInterfaceOrientationUnknown }
            ?.let { 1uL shl it.toInt() }
        parent.presentViewController(this, animated = true) {
            isOpen = true
            if (isClosed) dismiss()
        }
    }

    /** UIKit ignores a dismissal while the screen is still opening, so that one waits. */
    fun close() {
        isClosed = true
        if (isOpen) dismiss()
    }

    private fun dismiss() {
        val scene = view.window?.windowScene
        val before = orientationBefore.takeIf { wantedOrientations != null }
        presentingViewController?.dismissViewControllerAnimated(true) {
            // The app usually allows every orientation, so it would stay the way this screen turned it.
            if (scene != null && before != null) kinelarkTurnScreen(scene, before)
        }
    }

    override fun viewDidLoad() {
        super.viewDidLoad()
        view.backgroundColor = UIColor.blackColor
        addChildViewController(content)
        val contentView: UIView = content.view
        contentView.setFrame(view.bounds)
        contentView.autoresizingMask = UIViewAutoresizingFlexibleWidth or UIViewAutoresizingFlexibleHeight
        view.addSubview(contentView)
        content.didMoveToParentViewController(this)
    }

    override fun prefersStatusBarHidden(): Boolean = true

    override fun prefersHomeIndicatorAutoHidden(): Boolean = true

    /** UIKit throws when nothing here is allowed by the app itself. */
    override fun supportedInterfaceOrientations(): UIInterfaceOrientationMask {
        val application = UIApplication.sharedApplication
        val allowed = application.supportedInterfaceOrientationsForWindow(presentingViewController?.view?.window ?: view.window)
        val wanted = wantedOrientations ?: return allowed
        return (wanted and allowed).takeIf { it != 0uL } ?: allowed
    }
}
