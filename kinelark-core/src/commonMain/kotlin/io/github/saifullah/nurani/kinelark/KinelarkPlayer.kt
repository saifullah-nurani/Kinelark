package io.github.saifullah.nurani.kinelark

import androidx.compose.runtime.Stable
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Plays videos with ExoPlayer on Android and AVPlayer on iOS.
 *
 * ```kotlin
 * val player = KinelarkPlayer()
 * player.setSource(VideoSource("https://example.com/video.m3u8"))
 * player.play()
 * // later
 * player.release()
 * ```
 *
 * Use it from the main thread only. Call [release] when you are done; calls after that do nothing.
 */
@Stable
public interface KinelarkPlayer {

    /** The settings this player was created with. */
    public val config: PlayerConfig

    /** Status, playlist, tracks and settings. */
    public val state: StateFlow<PlayerState>

    /** Position, buffered position and duration. */
    public val progress: StateFlow<PlaybackProgress>

    /** Subtitle lines to show right now. Empty when there are none. */
    public val cues: StateFlow<List<String>>

    /** One-time events. Nothing is replayed to late collectors. */
    public val events: SharedFlow<PlayerEvent>

    /** The position at this moment, more exact than the last [progress] update. */
    public val currentPositionMs: Long

    /** Replaces the playlist with one video. Playback continues only if it was already wanted. */
    public fun setSource(source: VideoSource): Unit = setPlaylist(listOf(source))

    /**
     * Replaces the playlist and loads the video at [startIndex]. An empty list unloads the player.
     *
     * @throws IndexOutOfBoundsException if [startIndex] is not in [sources].
     */
    public fun setPlaylist(sources: List<VideoSource>, startIndex: Int = 0)

    /** Adds a video at [index], or at the end when null. */
    public fun addSource(source: VideoSource, index: Int? = null)

    /**
     * Removes the video at [index]. If it is the current one, the video after it loads. If there is
     * none after it, the new last video loads and playback pauses.
     */
    public fun removeSource(index: Int)

    /** Moves a video inside the playlist. The current video keeps playing. */
    public fun moveSource(fromIndex: Int, toIndex: Int)

    /** Starts or resumes. After the end it starts over; after an error it tries again. */
    public fun play()

    /** Pauses and keeps the video loaded. */
    public fun pause()

    /** Stops and unloads the video. The playlist stays, and [play] loads the current video again. */
    public fun stop()

    /** Loads the current video again at the last position, for example after an error. */
    public fun retry()

    /** Moves to [positionMs], limited to the length of the video. */
    public fun seekTo(positionMs: Long)

    /** Moves by [offsetMs] from the current position. Negative values go back. */
    public fun seekBy(offsetMs: Long)

    /** Jumps to the newest point of a live stream. Does nothing for other videos. */
    public fun seekToLiveEdge()

    /** Goes to the next video. Does nothing when [PlayerState.hasNext] is false. */
    public fun next()

    /** Goes to the previous video, or back to the start when more than 3 seconds have played. */
    public fun previous()

    /** Loads the video at [index] of the playlist. */
    public fun skipTo(index: Int)

    /** Playback speed from 0.25 to 4. Values outside are limited. */
    public fun setSpeed(speed: Float)

    /** Volume of this player from 0 to 1. Values outside are limited. */
    public fun setVolume(volume: Float)

    /** Mutes without changing the volume. */
    public fun setMuted(muted: Boolean)

    /** What to do when a video ends. */
    public fun setRepeatMode(mode: RepeatMode)

    /**
     * Plays the playlist in random order. The current video keeps playing, and every other one follows
     * once. The playlist itself does not change.
     */
    public fun setShuffle(enabled: Boolean)

    /** Chooses the video quality. A fixed choice becomes a height limit for the next playlist item. */
    public fun setQuality(quality: VideoQuality)

    /** Chooses an audio track by its id from [Tracks.audio]. Unknown ids are ignored. */
    public fun selectAudioTrack(id: String)

    /**
     * Chooses a subtitle by its id from [Tracks.subtitles], or turns subtitles off with null. The
     * language is kept for the next playlist item.
     */
    public fun selectSubtitle(id: String?)

    /** Frees the decoder and all other resources. The player cannot be used afterwards. */
    public fun release()
}

/**
 * Creates a player.
 *
 * On Android the application context is found automatically. Apps that turn off AndroidX Startup must
 * call `Kinelark.initialize(context)` first.
 */
public fun KinelarkPlayer(config: PlayerConfig = PlayerConfig()): KinelarkPlayer = createPlayer(config)

internal expect fun createPlayer(config: PlayerConfig): KinelarkPlayer

/** The disk cache shared by all players that use [CacheConfig]. */
public expect object KinelarkCache {
    /** Bytes used on disk. */
    public suspend fun sizeBytes(): Long

    /** Deletes all cached video. Call it while nothing is playing. */
    public suspend fun clear()
}
