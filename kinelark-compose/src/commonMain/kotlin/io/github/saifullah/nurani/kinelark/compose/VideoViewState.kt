package io.github.saifullah.nurani.kinelark.compose

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import io.github.saifullah.nurani.kinelark.compose.internal.PictureInPictureControl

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

    /** The controls are on screen. The user changes this by tapping the video. */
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

    /** The orientation Android had before fullscreen. Kept here to survive recreation of the activity. */
    internal var orientationToRestore: Int? = null
    internal var wasPortrait: Boolean = true

    /** What is turning the screen back right now, if anything. Entering fullscreen again replaces it. */
    internal var turnBack: Any? = null

    /** Moves the video into a floating window. Does nothing when it is not supported. */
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
