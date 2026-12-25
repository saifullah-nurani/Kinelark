package io.github.saifullah.nurani.kinelark

import androidx.compose.runtime.Immutable

/** What the player is doing with the current video. */
public enum class PlaybackStatus {
    /** Nothing is loaded. */
    Idle,

    /** The video is loading for the first time. */
    Loading,

    /** Playback ran out of data, or is waiting for data after a seek. */
    Buffering,

    /** The video can play. */
    Ready,

    /** The last video in the playlist finished. */
    Ended,

    /** Playback stopped because of [PlayerState.error]. */
    Failed,
}

/** What happens when a video finishes. */
public enum class RepeatMode {
    /** Play the next video in the playlist, then stop. */
    Off,

    /** Repeat the current video. */
    One,

    /** Repeat the whole playlist. */
    All,
}

/** Display size of the video in pixels, after rotation and pixel shape are applied. */
@Immutable
public data class VideoSize(val width: Int, val height: Int) {
    /** Width divided by height. */
    public val aspectRatio: Float get() = if (height == 0) 0f else width.toFloat() / height
}

/**
 * Everything about the player except the position, which changes far more often and lives in
 * [KinelarkPlayer.progress].
 *
 * @property playWhenReady True when the user wants playback, even if it is still loading.
 * @property isPlaying True only while the video is really moving.
 * @property currentIndex Position of the current video in [playlist], or -1 when it is empty.
 * @property isLive The current video is a live stream.
 * @property isSeekable The current video accepts [KinelarkPlayer.seekTo].
 * @property hasRenderedFirstFrame A frame of the current video is on screen.
 * @property playOrder The order in which the playlist plays while shuffle is on, as indices of [playlist].
 * Null while shuffle is off.
 * @property hasStarted The current video has played, or it is no longer at its beginning. Until then a poster looks
 * better than the picture, because many films begin with a black one.
 */
@Immutable
public data class PlayerState(
    val status: PlaybackStatus = PlaybackStatus.Idle,
    val playWhenReady: Boolean = false,
    val isPlaying: Boolean = false,
    val playlist: List<VideoSource> = emptyList(),
    val currentIndex: Int = -1,
    val videoSize: VideoSize? = null,
    val isLive: Boolean = false,
    val isSeekable: Boolean = false,
    val hasRenderedFirstFrame: Boolean = false,
    val speed: Float = 1f,
    val volume: Float = 1f,
    val isMuted: Boolean = false,
    val repeatMode: RepeatMode = RepeatMode.Off,
    val tracks: Tracks = Tracks(),
    val error: PlayerError? = null,
    val playOrder: List<Int>? = null,
    val hasStarted: Boolean = false,
) {
    /** The current video, or null when the playlist is empty. */
    public val currentSource: VideoSource? get() = playlist.getOrNull(currentIndex)

    /** The playlist plays in random order. See [KinelarkPlayer.setShuffle]. */
    public val isShuffled: Boolean get() = playOrder != null

    /** [KinelarkPlayer.next] would change the video. */
    public val hasNext: Boolean
        get() = placeInOrder < playlist.lastIndex || (repeatMode == RepeatMode.All && playlist.size > 1)

    /** There is a video before the current one. */
    public val hasPrevious: Boolean
        get() = placeInOrder > 0 || (repeatMode == RepeatMode.All && playlist.size > 1)

    /** How many videos play before the current one. */
    internal val placeInOrder: Int get() = playOrder?.indexOf(currentIndex) ?: currentIndex

    /** The index in [playlist] of the video at [place]. */
    internal fun indexAt(place: Int): Int = playOrder?.get(place) ?: place
}

/**
 * Where playback is.
 *
 * @property positionMs Current position. For live streams it counts from the start of the window
 * that can still be played.
 * @property bufferedMs Position up to which the video is loaded.
 * @property durationMs Length of the video, or 0 while unknown. For live streams it is the length of
 * the window that can still be played.
 */
@Immutable
public data class PlaybackProgress(
    val positionMs: Long = 0L,
    val bufferedMs: Long = 0L,
    val durationMs: Long = 0L,
) {
    /** Position from 0 to 1, or 0 while the duration is unknown. */
    public val fraction: Float
        get() = if (durationMs <= 0) 0f else (positionMs.toFloat() / durationMs).coerceIn(0f, 1f)
}

/** The tracks of the current video and which of them are in use. */
@Immutable
public data class Tracks(
    val video: List<VideoTrack> = emptyList(),
    val audio: List<AudioTrack> = emptyList(),
    val subtitles: List<SubtitleTrack> = emptyList(),
    val selectedAudioId: String? = null,
    val selectedSubtitleId: String? = null,
    val quality: VideoQuality = VideoQuality.Auto,
)

/** One quality level of the video. */
@Immutable
public data class VideoTrack(
    val id: String,
    val width: Int?,
    val height: Int?,
    val bitrate: Int?,
    val frameRate: Float? = null,
) {
    /** Short name such as `720p`. Uses the short side, so portrait video is named the same way. */
    public val label: String
        get() {
            val side = if (width != null && height != null) minOf(width, height) else height
            return when {
                side != null && side > 0 -> "${side}p"
                bitrate != null && bitrate > 0 -> "${bitrate / 1000} kbps"
                else -> id
            }
        }
}

/** One audio track. */
@Immutable
public data class AudioTrack(
    val id: String,
    val language: String? = null,
    val label: String,
)

/** One subtitle track. [isExternal] is true when it came from [VideoSource.subtitles]. */
@Immutable
public data class SubtitleTrack(
    val id: String,
    val language: String? = null,
    val label: String,
    val isExternal: Boolean = false,
)

/** Which quality level to play. */
@Immutable
public sealed interface VideoQuality {
    /** Adapt to the network speed. */
    public data object Auto : VideoQuality

    /** Adapt to the network speed, but never go above these limits. */
    public data class Limit(val maxHeight: Int? = null, val maxBitrate: Int? = null) : VideoQuality

    /**
     * Play the track with this id from [Tracks.video]. iOS can only cap the quality, so there it
     * means "at most this one" and a slow network can still lower it.
     */
    public data class Fixed(val trackId: String) : VideoQuality
}

/** Why playback failed. */
public enum class PlayerErrorCode {
    /** No connection, or it broke. */
    Network,

    /** The server answered with an error status. See [PlayerError.httpStatus]. */
    HttpStatus,

    /** The file does not exist or cannot be opened. */
    SourceNotFound,

    /** The address or the format cannot be played on this platform, for example DASH on iOS. */
    UnsupportedSource,

    /** The data is damaged or is not a video. */
    InvalidMedia,

    /** The device cannot decode this video. */
    Decoder,

    /** The licence was refused or could not be fetched. */
    Drm,

    /** Anything else. */
    Unknown,
}

/**
 * A playback error.
 *
 * @property message Technical description for logs. It is not translated.
 * @property httpStatus Status code when [code] is [PlayerErrorCode.HttpStatus].
 */
@Immutable
public data class PlayerError(
    val code: PlayerErrorCode,
    val message: String,
    val httpStatus: Int? = null,
)

/** Things that happen once, for analytics or one-time reactions. */
@Immutable
public sealed interface PlayerEvent {
    /** The video can play. Sent once for each loaded video. */
    public data class Loaded(val source: VideoSource, val durationMs: Long) : PlayerEvent

    /** Another video became the current one. */
    public data class SourceChanged(val index: Int, val source: VideoSource) : PlayerEvent

    /** A video reached its end. Also sent before the next playlist item starts and on each repeat. */
    public data class Finished(val source: VideoSource) : PlayerEvent

    /** A seek finished and the player is at [positionMs]. */
    public data class SeekCompleted(val positionMs: Long) : PlayerEvent

    /** Playback failed. */
    public data class Failed(val error: PlayerError) : PlayerEvent

    /** A subtitle file could not be loaded. The video keeps playing. */
    public data class SubtitleFailed(val subtitle: SubtitleSource, val message: String) : PlayerEvent

    /** Playback paused because headphones were unplugged or a Bluetooth device disconnected. */
    public data object AudioOutputLost : PlayerEvent

    /** A new estimate of the network speed. */
    public data class BandwidthEstimate(val bitsPerSecond: Long) : PlayerEvent
}
