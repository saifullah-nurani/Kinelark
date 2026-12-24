package io.github.saifullah.nurani.kinelark.compose

import androidx.compose.runtime.Immutable
import io.github.saifullah.nurani.kinelark.VideoSource

/**
 * What [KinelarkAudio] offers.
 *
 * The defaults are for music. For podcasts and audio books there is [AudioOptions.Speech].
 *
 * @property showArtwork The cover. Without it the player needs only the height of its buttons.
 * @property showSkipButtons Buttons for the previous and the next item.
 * @property showSeekButtons Rewind and fast-forward buttons beside the play button.
 * @property seekStepMs How far those buttons jump.
 * @property showShuffle A button for the random order of the playlist.
 * @property showRepeat A button that repeats the playlist or one item.
 * @property showSpeed A button for the speed.
 * @property speeds What the speed button goes through, one after the other.
 * @property tintBackground Fills the background with a colour from the cover. Turn it off to see your own
 * background behind the player.
 * @property markers Points drawn on the seek bar. See [TimebarMarker].
 * @property chapterBreaks More positions that split the seek bar. Chapters with a name belong to the item:
 * see [VideoSource.chapters].
 * @property scrubber The shape of the handle on the seek bar.
 * @property timebarAnimation How the seek bar reacts while it is touched.
 * @property timebarColors Colours of the seek bar, or null to follow [ControlColors].
 * @property timebarMetrics Sizes of the parts of the seek bar.
 * @property showChapter The name of the current chapter between the times.
 */
@Immutable
public data class AudioOptions(
    val showArtwork: Boolean = true,
    val showSkipButtons: Boolean = true,
    val showSeekButtons: Boolean = false,
    val seekStepMs: Long = 10_000,
    val showShuffle: Boolean = true,
    val showRepeat: Boolean = true,
    val showSpeed: Boolean = false,
    val speeds: List<Float> = listOf(1f, 1.25f, 1.5f, 2f, 0.75f),
    val tintBackground: Boolean = true,
    val markers: List<TimebarMarker> = emptyList(),
    val chapterBreaks: List<Long> = emptyList(),
    val scrubber: ScrubberShape = ScrubberShape.Circle,
    val timebarAnimation: TimebarAnimation = TimebarAnimation.Grow,
    val timebarColors: TimebarColors? = null,
    val timebarMetrics: TimebarMetrics = TimebarMetrics(),
    val showChapter: Boolean = true,
) {
    public companion object {
        /** Rewind, fast forward and speed, as people expect it for podcasts and audio books. */
        public val Speech: AudioOptions = AudioOptions(
            showSkipButtons = false,
            showSeekButtons = true,
            seekStepMs = 15_000,
            showShuffle = false,
            showRepeat = false,
            showSpeed = true,
        )
    }
}
