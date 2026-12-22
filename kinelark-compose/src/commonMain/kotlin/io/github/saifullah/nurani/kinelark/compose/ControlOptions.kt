package io.github.saifullah.nurani.kinelark.compose

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color

/**
 * What the built-in controls offer.
 *
 * @property seekStepMs How far a double tap jumps. 0 turns the double tap off.
 * @property hideAfterMs How long the controls stay without a touch while the video plays.
 * @property speeds Speeds in the settings menu. Empty hides that entry.
 * @property markers Points drawn on the seek bar, such as ad breaks. See [TimebarMarker].
 * @property chapterBreaks Positions that split the seek bar into chapters.
 * @property scrubber The shape of the handle on the seek bar.
 * @property timebarAnimation How the seek bar reacts while it is touched.
 * @property timebarColors Colours of the seek bar, or null to follow [ControlColors].
 * @property timebarMetrics Sizes of the parts of the seek bar.
 * @property showSeekButtons Rewind and fast-forward buttons beside the play button.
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
)

/** Colours of the built-in controls. */
@Immutable
public data class ControlColors(
    val accent: Color = Color(0xFFFFB020),
    val content: Color = Color.White,
    val scrim: Color = Color.Black.copy(alpha = 0.55f),
    val menu: Color = Color(0xFF1C1C1F),
    val live: Color = Color(0xFFE5372B),
)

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
)
