package io.github.saifullah.nurani.kinelark.internal

import io.github.saifullah.nurani.kinelark.AudioTrack
import io.github.saifullah.nurani.kinelark.PlayerError
import io.github.saifullah.nurani.kinelark.SubtitleTrack
import io.github.saifullah.nurani.kinelark.VideoQuality
import io.github.saifullah.nurani.kinelark.VideoSize
import io.github.saifullah.nurani.kinelark.VideoSource
import io.github.saifullah.nurani.kinelark.VideoTrack

/**
 * Plays one video at a time on a platform player. Playlists, retries, subtitle files and state all
 * live in [DefaultKinelarkPlayer], so an engine only reports what the platform does.
 *
 * Called on the main thread, and calls its listener on the main thread.
 */
internal interface PlayerEngine {
    val positionMs: Long
    val bufferedMs: Long

    /** 0 while unknown. The seekable window for live streams. */
    val durationMs: Long

    /** The video is in a floating window, so it stays visible while the app is not. */
    val isInPictureInPicture: Boolean

    fun attach(listener: EngineListener)

    /** Drops the current video and loads [source]. A start of 0 means the default start, which is the live edge for live streams. */
    fun load(source: VideoSource, startPositionMs: Long, playWhenReady: Boolean)

    fun unload()
    fun play()
    fun pause()

    /** Must be followed by [EngineListener.onSeekCompleted] unless the video fails or is replaced. */
    fun seekTo(positionMs: Long)
    fun seekToLiveEdge()
    fun setSpeed(speed: Float)
    fun setVolume(volume: Float, muted: Boolean)
    fun setLooping(looping: Boolean)
    fun setQuality(quality: VideoQuality)
    fun selectAudio(id: String)
    fun selectSubtitle(id: String?)

    /** Tells the system controls whether to offer next and previous. */
    fun setPlaylistNavigation(hasNext: Boolean, hasPrevious: Boolean)

    /** Reads a small file such as a subtitle. Throws when it cannot be read. */
    suspend fun readBytes(uri: String, headers: Map<String, String>): ByteArray

    fun release()
}

internal data class EngineTracks(
    val video: List<VideoTrack> = emptyList(),
    val audio: List<AudioTrack> = emptyList(),
    val subtitles: List<SubtitleTrack> = emptyList(),
    val selectedAudioId: String? = null,
)

internal enum class PlayWhenReadyReason { Request, AudioOutputLost, Interruption, AppInBackground }

internal interface EngineListener {
    fun onBuffering()
    fun onReady(isLive: Boolean, isSeekable: Boolean)
    fun onEnded()
    fun onLooped()
    fun onIsPlayingChanged(isPlaying: Boolean)

    /** The system or a remote control started or paused playback. */
    fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: PlayWhenReadyReason)
    fun onVideoSize(size: VideoSize?)
    fun onFirstFrame()
    fun onTracks(tracks: EngineTracks)
    fun onCues(lines: List<String>)
    fun onSeekCompleted()
    fun onError(error: PlayerError)
    fun onBandwidth(bitsPerSecond: Long)

    /** System controls asked for this. */
    fun onPlayRequested()
    fun onPauseRequested()
    fun onNextRequested()
    fun onPreviousRequested()
    fun onSeekRequested(positionMs: Long)
}

/** Reports when the whole app becomes visible or hidden. */
internal interface AppVisibility {
    /** Calls [onChange] on each change until the returned function runs. */
    fun observe(onChange: (visible: Boolean) -> Unit): () -> Unit
}
