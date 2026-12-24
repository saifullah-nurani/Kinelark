package io.github.saifullah.nurani.kinelark.compose

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.saifullah.nurani.kinelark.compose.internal.PictureInPictureControl
import io.github.saifullah.nurani.kinelark.compose.internal.fadesIntoFullscreen

/** How the screen turns while a video is fullscreen. */
public enum class FullscreenOrientation {
    /** Landscape for wide videos and portrait for tall ones. */
    MatchVideo,

    /** Leave the orientation alone. */
    Unchanged,
}

/**
 * Fullscreen, picture-in-picture and visibility of the controls of one [KinelarkVideo].
 *
 * @property fullscreenOrientation How the screen turns in fullscreen.
 * @property autoPictureInPicture Open picture-in-picture when the user leaves the app while the video
 * plays. Android needs version 8 or newer.
 */
@Stable
public class VideoViewState(
    initialFullscreen: Boolean = false,
    fullscreenOrientation: FullscreenOrientation = FullscreenOrientation.MatchVideo,
    autoPictureInPicture: Boolean = false,
) {
    public var fullscreenOrientation: FullscreenOrientation by mutableStateOf(fullscreenOrientation)
    public var autoPictureInPicture: Boolean by mutableStateOf(autoPictureInPicture)

    /** The video covers the whole screen. */
    public var isFullscreen: Boolean by mutableStateOf(initialFullscreen)

    /**
     * The controls are on screen. The user changes this by tapping the video. [KinelarkControls] also hide a
     * while after the last touch, and come back when the video stops.
     */
    public var areControlsVisible: Boolean by mutableStateOf(true)

    /** The video is in a floating window. */
    public var isInPictureInPicture: Boolean by mutableStateOf(false)
        internal set

    /**
     * Picture-in-picture is possible on this device and in this app. See the setup section of the
     * README for what the app must declare.
     */
    public val isPictureInPictureSupported: Boolean get() = pictureInPicture?.isSupported == true

    internal var pictureInPicture: PictureInPictureControl? by mutableStateOf(null)

    /** The native view of iOS. It moves between its normal place and fullscreen, so both look for it here. */
    internal var nativeVideo: Any? = null

    /** The floating window is about to open, so everything except the picture is already gone. */
    internal var isEnteringPictureInPicture: Boolean by mutableStateOf(false)

    /** The floating window flies back into the app. Only iOS has this moment. */
    internal var isReturningFromPictureInPicture: Boolean by mutableStateOf(false)

    /** The fullscreen view has faded in and hides the app. See [fadesIntoFullscreen]. */
    internal var isFullscreenOpen: Boolean by mutableStateOf(false)

    /** The floating window opens as soon as fullscreen is closed. Only iOS takes this detour. */
    internal var opensPictureInPictureAfterFullscreen: Boolean = false

    /** [KinelarkVideo] fills the place of the picture itself, so iOS must not write there. */
    internal var hasPictureInPicturePlaceholder: Boolean by mutableStateOf(false)

    /** What the buttons of the floating window are called. The controls hand over their own texts. */
    internal var strings: ControlStrings = ControlStrings()

    /** The video was on when the controls saw it last. The floating window of Android has no controls. */
    internal var wasOn: Boolean = false

    /** Only the picture may be on screen. */
    internal val showsOnlyPicture: Boolean get() = isInPictureInPicture || isEnteringPictureInPicture

    /** How much of the video the controls cover at the bottom. Subtitles stay above it. */
    internal var bottomControlsHeight: Dp by mutableStateOf(64.dp)

    /** Where the window buttons of an iPad cover the top of the fullscreen view. */
    internal var windowButtons: WindowInsets by mutableStateOf(WindowInsets(0.dp))

    /** The orientation Android had before fullscreen. Kept here to survive recreation of the activity. */
    internal var orientationToRestore: Int? = null
    internal var wasPortrait: Boolean = true

    /** What is turning the screen back right now, if anything. Entering fullscreen again replaces it. */
    internal var turnBack: Any? = null

    /**
     * Moves the video into a floating window. Does nothing when it is not supported.
     *
     * On iOS this leaves fullscreen first. Otherwise a black screen would hide the app behind the window.
     */
    public fun enterPictureInPicture() {
        if (isPictureInPictureSupported) pictureInPicture?.enter()
    }

    /** Brings the video back from the floating window. On Android only the user can do that. */
    public fun exitPictureInPicture() {
        pictureInPicture?.exit()
    }

    internal companion object {
        fun saver(orientation: FullscreenOrientation, autoPictureInPicture: Boolean): Saver<VideoViewState, Any> = Saver(
            save = { listOf(it.isFullscreen, it.orientationToRestore, it.wasPortrait) },
            restore = { value ->
                val (isFullscreen, orientationToRestore, wasPortrait) = value as List<*>
                VideoViewState(isFullscreen as Boolean, orientation, autoPictureInPicture).also {
                    it.orientationToRestore = orientationToRestore as Int?
                    it.wasPortrait = wasPortrait as Boolean
                }
            },
        )
    }
}

/** Creates a [VideoViewState] that survives when Android recreates the activity. */
@Composable
public fun rememberVideoViewState(
    fullscreenOrientation: FullscreenOrientation = FullscreenOrientation.MatchVideo,
    autoPictureInPicture: Boolean = false,
): VideoViewState {
    val state = rememberSaveable(saver = VideoViewState.saver(fullscreenOrientation, autoPictureInPicture)) {
        VideoViewState(false, fullscreenOrientation, autoPictureInPicture)
    }
    state.fullscreenOrientation = fullscreenOrientation
    state.autoPictureInPicture = autoPictureInPicture
    return state
}
