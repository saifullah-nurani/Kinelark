package io.github.saifullah.nurani.kinelark.compose

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import io.github.saifullah.nurani.kinelark.VideoSource

/**
 * What the built-in controls offer.
 *
 * @property seekStepMs How far a double tap jumps. 0 turns the double tap off.
 * @property seekDeadZone The part of the width in the middle where a double tap does not jump. See [DoubleTapSeek].
 * @property hideAfterMs How long the controls stay without a touch while the video plays.
 * @property speeds Speeds in the settings menu. Empty hides that entry.
 * @property markers Points drawn on the seek bar, such as ad breaks. See [TimebarMarker].
 * @property chapterBreaks More positions that split the seek bar. Chapters with a name belong to the video:
 * see [VideoSource.chapters].
 * @property scrubber The shape of the handle on the seek bar.
 * @property timebarAnimation How the seek bar reacts while it is touched.
 * @property timebarColors Colours of the seek bar, or null to follow [ControlColors].
 * @property timebarMetrics Sizes of the parts of the seek bar.
 * @property showSeekButtons Rewind and fast-forward buttons beside the play button.
 * @property showChapter The name of the current chapter beside the time. A tap opens the list of chapters.
 */
@Immutable
public data class ControlOptions(
    val seekStepMs: Long = 10_000,
    val hideAfterMs: Long = 3_000,
    val speeds: List<Float> = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f),
    val showTitle: Boolean = true,
    val showSettings: Boolean = true,
    val showMute: Boolean = true,
    val showPictureInPicture: Boolean = true,
    val showFullscreen: Boolean = true,
    val showSeekButtons: Boolean = false,
    val markers: List<TimebarMarker> = emptyList(),
    val chapterBreaks: List<Long> = emptyList(),
    val scrubber: ScrubberShape = ScrubberShape.Circle,
    val timebarAnimation: TimebarAnimation = TimebarAnimation.Grow,
    val timebarColors: TimebarColors? = null,
    val timebarMetrics: TimebarMetrics = TimebarMetrics(),
    val seekDeadZone: Float = 0.2f,
    val showChapter: Boolean = true,
)

/**
 * Colours of the built-in controls.
 *
 * @property accent The played part of the seek bar, the current choice and the main button.
 * @property content Text and icons.
 * @property scrim Darkens the video behind the controls.
 * @property menu The background of the menu, the mini player and the audio player.
 */
@Immutable
public data class ControlColors(
    val accent: Color = Color(0xFFFFB020),
    val content: Color = Color.White,
    val scrim: Color = Color.Black.copy(alpha = 0.55f),
    val menu: Color = Color(0xFF1C1C1F),
    val live: Color = Color(0xFFE5372B),
) {
    public companion object {
        /** Dark text and icons, for an audio player in a light app. */
        public val Light: ControlColors = ControlColors(
            accent = Color(0xFFA85A00),
            content = Color(0xFF1A1A1D),
            scrim = Color.White.copy(alpha = 0.6f),
            menu = Color(0xFFF7F5F1),
            live = Color(0xFFC4281D),
        )
    }
}

/** Every text of the built-in controls, including those that only screen readers use. */
@Immutable
public data class ControlStrings(
    val video: String = "Video",
    val toggleControls: String = "Show or hide the controls",
    val play: String = "Play",
    val pause: String = "Pause",
    val replay: String = "Play again",
    val next: String = "Next video",
    val previous: String = "Previous video",
    val seekBack: String = "Rewind",
    val seekForward: String = "Fast forward",
    val seekBar: String = "Position",
    val loading: String = "Loading",
    val mute: String = "Mute",
    val unmute: String = "Turn sound on",
    val settings: String = "Settings",
    val back: String = "Back",
    val close: String = "Close",
    val enterFullscreen: String = "Fullscreen",
    val exitFullscreen: String = "Exit fullscreen",
    val pictureInPicture: String = "Picture in picture",
    val live: String = "LIVE",
    val goToLive: String = "Go to live",
    val quality: String = "Quality",
    val auto: String = "Auto",
    val speed: String = "Speed",
    val normalSpeed: String = "Normal",
    val audio: String = "Audio",
    val subtitles: String = "Subtitles",
    val off: String = "Off",
    val retry: String = "Try again",
    val networkError: String = "No connection. Check your internet and try again.",
    val notFoundError: String = "This video is not available.",
    val playbackError: String = "This video cannot be played.",
    val repeat: String = "Repeat",
    val repeatOne: String = "One",
    val repeatAll: String = "All",
    val playingInPictureInPicture: String = "Playing in picture in picture",
    val exitPictureInPicture: String = "Bring it back",
    val artwork: String = "Cover",
    val unknownTitle: String = "Unknown title",
    val shuffle: String = "Shuffle",
    val on: String = "On",
    val openPlayer: String = "Open the player",
    val chapters: String = "Chapters",
) {
    public companion object {
        /** The same texts without the word video. */
        public val Audio: ControlStrings = ControlStrings(
            next = "Next",
            previous = "Previous",
            notFoundError = "This item is not available.",
            playbackError = "This item cannot be played.",
        )
    }
}
