@file:OptIn(ExperimentalForeignApi::class)

package io.github.saifullah.nurani.kinelark.compose.internal

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.uikit.LocalUIViewController
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.ComposeUIViewController
import io.github.saifullah.nurani.kinelark.KinelarkPlayer
import io.github.saifullah.nurani.kinelark.compose.FullscreenOrientation
import io.github.saifullah.nurani.kinelark.compose.VideoViewState
import io.github.saifullah.nurani.kinelark.compose.collectAsState
import io.github.saifullah.nurani.kinelark.compose.rotation.KinelarkRotatingScreenProtocol
import io.github.saifullah.nurani.kinelark.compose.rotation.kinelarkTopBarInsets
import io.github.saifullah.nurani.kinelark.compose.rotation.kinelarkTurnScreen
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.useContents
import platform.Foundation.NSBundle
import platform.Foundation.NSSelectorFromString
import platform.UIKit.UIApplication
import platform.UIKit.UIColor
import platform.UIKit.UIDevice
import platform.UIKit.UIInterfaceOrientation
import platform.UIKit.UIInterfaceOrientationLandscapeLeft
import platform.UIKit.UIInterfaceOrientationLandscapeRight
import platform.UIKit.UIInterfaceOrientationMask
import platform.UIKit.UIInterfaceOrientationMaskLandscape
import platform.UIKit.UIInterfaceOrientationMaskPortrait
import platform.UIKit.UIInterfaceOrientationUnknown
import platform.UIKit.UIModalPresentationOverFullScreen
import platform.UIKit.UIModalTransitionStyleCrossDissolve
import platform.UIKit.UIUserInterfaceIdiomPhone
import platform.UIKit.UIView
import platform.UIKit.UIViewAutoresizingFlexibleHeight
import platform.UIKit.UIViewAutoresizingFlexibleWidth
import platform.UIKit.UIViewController
import platform.UIKit.UIWindow
import platform.UIKit.addChildViewController
import platform.UIKit.didMoveToParentViewController
import platform.UIKit.setNeedsUpdateOfSupportedInterfaceOrientations
import platform.UIKit.snapshotViewAfterScreenUpdates
import platform.darwin.DISPATCH_TIME_NOW
import platform.darwin.dispatch_after
import platform.darwin.dispatch_get_main_queue
import platform.darwin.dispatch_time

/** A screen of its own, because only a view controller can turn the device and hide the status bar. */
@Composable
internal actual fun FullscreenHost(player: KinelarkPlayer, state: VideoViewState, content: @Composable () -> Unit) {
    val parent = LocalUIViewController.current
    val currentContent by rememberUpdatedState(content)
    val isPortrait by player.collectAsState { player -> player.videoSize?.run { height > width } }
    val matchesVideo = state.fullscreenOrientation == FullscreenOrientation.MatchVideo
    val orientations = when (isPortrait.takeIf { matchesVideo }) {
        null -> null
        true -> UIInterfaceOrientationMaskPortrait
        false -> UIInterfaceOrientationMaskLandscape
    }
    val screen = remember(parent) {
        FullscreenController(ComposeUIViewController { currentContent() }, orientations, state)
    }

    LaunchedEffect(screen, orientations, matchesVideo) {
        // The next video of a playlist has no size until it is loaded. The screen stays as it is until then.
        if (orientations != null || !matchesVideo) screen.wantedOrientations = orientations
    }
    DisposableEffect(screen) {
        state.opensPictureInPictureAfterFullscreen = false
        screen.open(parent, onOpened = { state.isFullscreenOpen = true })
        onDispose {
            state.isFullscreenOpen = false
            (state.nativeVideo as? MovingVideo)?.goBack()
            screen.close(onClosed = state::openWaitingPictureInPicture)
        }
    }
}

private fun VideoViewState.openWaitingPictureInPicture() {
    val isWaiting = opensPictureInPictureAfterFullscreen
    opensPictureInPictureAfterFullscreen = false
    if (isWaiting && !isFullscreen) enterPictureInPicture()
}

private tailrec fun UIViewController.topmost(): UIViewController {
    val next = presentedViewController?.takeUnless { it.isBeingDismissed() } ?: return this
    return next.topmost()
}

/** The time to fade to black, and the same to come back from it. */
private const val FADE_SECONDS = 0.18

/** After a turn without an animation, the app still needs some frames to lay itself out again. */
private const val SETTLE_NANOS = 100_000_000L

/** UIKit has no callback for the end of an animated turn. This is a little more than it takes. */
private const val TURN_NANOS = 350_000_000L

/** Longer than UIKit takes to fade one screen into another. */
private const val TRANSITION_NANOS = 600_000_000L

/** How long a new screen waits before it asks again if it can open. */
private const val RETRY_NANOS = 50_000_000L

/** An iPad app that can share the screen with others keeps its orientation, whatever its view controllers want. */
private val canTurnScreen: Boolean
    get() = UIDevice.currentDevice.userInterfaceIdiom == UIUserInterfaceIdiomPhone ||
        NSBundle.mainBundle.objectForInfoDictionaryKey("UIRequiresFullScreen") == true

/** Both sides of landscape count as one. The user may turn the phone around while the video covers the screen. */
private fun UIInterfaceOrientation.toMask(): UIInterfaceOrientationMask = when (this) {
    UIInterfaceOrientationLandscapeLeft, UIInterfaceOrientationLandscapeRight -> UIInterfaceOrientationMaskLandscape
    else -> 1uL shl toInt()
}

private fun after(nanos: Long, block: () -> Unit) =
    dispatch_after(dispatch_time(DISPATCH_TIME_NOW, nanos), dispatch_get_main_queue(), block)

/**
 * Freezes this view for a moment. Its controls change as soon as fullscreen begins or ends, and that must not be
 * seen while it still fades.
 */
private fun UIView.addStill(): UIView? = snapshotViewAfterScreenUpdates(false)?.also(::addSubview)

/** Hides everything in this window behind black and gives that to [onHidden], which must call [fadeAway] on it. */
private fun UIWindow.fadeToBlack(onHidden: (cover: UIView) -> Unit) {
    val still = addStill()
    val cover = UIView(frame = bounds)
    cover.backgroundColor = UIColor.blackColor
    cover.autoresizingMask = UIViewAutoresizingFlexibleWidth or UIViewAutoresizingFlexibleHeight
    // Above the fullscreen view, which is added to the window later.
    cover.layer.zPosition = 1.0
    cover.alpha = 0.0
    addSubview(cover)
    UIView.animateWithDuration(FADE_SECONDS, animations = { cover.alpha = 1.0 }) {
        still?.removeFromSuperview()
        onHidden(cover)
    }
}

private fun UIView.fadeAway(onDone: () -> Unit = {}) =
    UIView.animateWithDuration(FADE_SECONDS, animations = { alpha = 0.0 }) {
        removeFromSuperview()
        onDone()
    }

/** The screen that closes right now. A new one has to wait until the app looks as before. */
private var closing: FullscreenController? = null

/**
 * Covers the app with [content] and turns the screen for it.
 *
 * Without a turn, both fade into each other. With one, everything fades to black first and the screen turns behind
 * that. The app below turns as well, and for some frames it would look broken.
 */
private class FullscreenController(
    private val content: UIViewController,
    wantedOrientations: UIInterfaceOrientationMask?,
    private val state: VideoViewState,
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
    private var turnsScreen = false
    private var isOpen = false
    private var isClosed = false
    private var onClosed: () -> Unit = {}

    init {
        // A plain fullscreen style removes the screen below, which stops its composition. Then nothing
        // there could close this screen again.
        modalPresentationStyle = UIModalPresentationOverFullScreen
        modalPresentationCapturesStatusBarAppearance = true
        modalTransitionStyle = UIModalTransitionStyleCrossDissolve
    }

    /** UIKit ignores a new screen while another one opens or closes, so this one waits for that. */
    fun open(parent: UIViewController, onOpened: () -> Unit) {
        val top = parent.topmost()
        when {
            isClosed -> onClosed()
            closing == null && top.canPresent() -> present(top, onOpened)
            else -> after(RETRY_NANOS) { open(parent, onOpened) }
        }
    }

    private fun UIViewController.canPresent(): Boolean =
        view.window != null && presentedViewController == null && !isBeingPresented() &&
            (this as? FullscreenController)?.isClosed != true

    private fun present(parent: UIViewController, onOpened: () -> Unit) {
        val window = parent.view.window ?: return
        val before = window.windowScene?.interfaceOrientation?.takeIf { it != UIInterfaceOrientationUnknown }?.toMask()
        orientationBefore = before
        turnsScreen = canTurnScreen && before != null && (orientationsIn(window) and before) == 0uL
        val onPresented = {
            isOpen = true
            if (isClosed) dismiss() else onOpened()
        }
        if (turnsScreen) {
            window.fadeToBlack { cover ->
                if (isClosed) {
                    closing = this
                    cover.fadeAway(::finish)
                } else {
                    parent.presentViewController(this, animated = false, onPresented)
                    after(SETTLE_NANOS) { cover.fadeAway() }
                }
            }
        } else {
            val still = window.addStill()
            parent.presentViewController(this, animated = true, onPresented)
            after(TRANSITION_NANOS) { still?.removeFromSuperview() }
        }
    }

    /** UIKit ignores a dismissal while the screen is still opening, so that one waits. */
    fun close(onClosed: () -> Unit) {
        this.onClosed = onClosed
        isClosed = true
        if (isOpen) dismiss()
    }

    private fun dismiss() {
        closing = this
        val window = view.window
        val scene = window?.windowScene
        val before = orientationBefore.takeIf { canTurnScreen && wantedOrientations != null }
        // Right after opening, UIKit still reports the orientation from before.
        val turnsBack = turnsScreen || scene?.interfaceOrientation?.toMask() != before
        if (window != null && scene != null && before != null && turnsBack) {
            window.fadeToBlack { cover ->
                presentingViewController?.dismissViewControllerAnimated(false) {
                    // The app usually allows every orientation, so it can stay the way this screen turned it.
                    if (scene.interfaceOrientation.toMask() != before) kinelarkTurnScreen(scene, before)
                }
                after(TURN_NANOS) { cover.fadeAway(::finish) }
            }
        } else {
            view.addStill()
            presentingViewController?.dismissViewControllerAnimated(true, ::finish)
            // UIKit is silent when someone else has already closed this screen.
            after(TRANSITION_NANOS, ::finish)
        }
    }

    private fun finish() {
        if (closing !== this) return
        closing = null
        onClosed()
    }

    override fun viewDidLoad() {
        super.viewDidLoad()
        view.backgroundColor = UIColor.blackColor
        addChildViewController(content)
        val contentView: UIView = content.view
        // It is white by default, and that shows for some frames whenever the screen turns.
        contentView.backgroundColor = UIColor.blackColor
        contentView.setFrame(view.bounds)
        contentView.autoresizingMask = UIViewAutoresizingFlexibleWidth or UIViewAutoresizingFlexibleHeight
        view.addSubview(contentView)
        content.didMoveToParentViewController(this)
    }

    override fun viewDidLayoutSubviews() {
        super.viewDidLayoutSubviews()
        // Rounded corners take the same space on both sides. Only the side with more has the buttons.
        state.windowButtons = kinelarkTopBarInsets(view).useContents {
            WindowInsets(left = if (left > right) left.dp else 0.dp, right = if (right > left) right.dp else 0.dp)
        }
    }

    override fun prefersStatusBarHidden(): Boolean = true

    override fun prefersHomeIndicatorAutoHidden(): Boolean = true

    override fun supportedInterfaceOrientations(): UIInterfaceOrientationMask =
        orientationsIn(presentingViewController?.view?.window ?: view.window)

    /** UIKit throws when nothing here is allowed by the app itself. */
    private fun orientationsIn(window: UIWindow?): UIInterfaceOrientationMask {
        val allowed = UIApplication.sharedApplication.supportedInterfaceOrientationsForWindow(window)
        val wanted = wantedOrientations ?: return allowed
        return (wanted and allowed).takeIf { it != 0uL } ?: allowed
    }
}
