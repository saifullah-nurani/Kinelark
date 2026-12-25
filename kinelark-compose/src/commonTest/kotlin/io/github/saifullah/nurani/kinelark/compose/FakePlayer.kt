package io.github.saifullah.nurani.kinelark.compose

import io.github.saifullah.nurani.kinelark.KinelarkPlayer
import io.github.saifullah.nurani.kinelark.PlaybackProgress
import io.github.saifullah.nurani.kinelark.PlaybackStatus
import io.github.saifullah.nurani.kinelark.PlayerConfig
import io.github.saifullah.nurani.kinelark.PlayerEvent
import io.github.saifullah.nurani.kinelark.PlayerState
import io.github.saifullah.nurani.kinelark.RepeatMode
import io.github.saifullah.nurani.kinelark.VideoQuality
import io.github.saifullah.nurani.kinelark.VideoSource
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

/** Writes down what the controls ask for. */
internal class FakePlayer(initial: PlayerState = playing()) : KinelarkPlayer {
    val calls = mutableListOf<String>()

    override val config = PlayerConfig()
    override val state = MutableStateFlow(initial)
    override val progress = MutableStateFlow(PlaybackProgress(positionMs = 65_000, bufferedMs = 90_000, durationMs = 200_000))
    override val cues = MutableStateFlow(emptyList<String>())
    override val events = MutableSharedFlow<PlayerEvent>()
    override val currentPositionMs get() = progress.value.positionMs

    override fun setPlaylist(sources: List<VideoSource>, startIndex: Int) =
        state.update { it.copy(playlist = sources, currentIndex = if (sources.isEmpty()) -1 else startIndex) }

    override fun play() {
        calls += "play"
        state.update { it.copy(playWhenReady = true, isPlaying = true, status = PlaybackStatus.Ready, error = null) }
    }

    override fun pause() {
        calls += "pause"
        state.update { it.copy(playWhenReady = false, isPlaying = false) }
    }

    override fun setMuted(muted: Boolean) = state.update { it.copy(isMuted = muted) }
    override fun setSpeed(speed: Float) = state.update { it.copy(speed = speed) }
    override fun setQuality(quality: VideoQuality) = state.update { it.copy(tracks = it.tracks.copy(quality = quality)) }
    override fun selectAudioTrack(id: String) = state.update { it.copy(tracks = it.tracks.copy(selectedAudioId = id)) }
    override fun selectSubtitle(id: String?) = state.update { it.copy(tracks = it.tracks.copy(selectedSubtitleId = id)) }
    override fun setVolume(volume: Float) = state.update { it.copy(volume = volume) }
    override fun setRepeatMode(mode: RepeatMode) = state.update { it.copy(repeatMode = mode) }
    override fun setShuffle(enabled: Boolean) = state.update { it.copy(playOrder = if (enabled) it.playlist.indices.toList() else null) }

    override fun seekTo(positionMs: Long) {
        calls += "seekTo $positionMs"
        progress.update { it.copy(positionMs = positionMs) }
    }

    override fun seekBy(offsetMs: Long) {
        calls += "seekBy $offsetMs"
    }

    override fun skipTo(index: Int) {
        calls += "skipTo $index"
        state.update { it.copy(currentIndex = index) }
    }

    override fun next() = skipTo(state.value.currentIndex + 1)
    override fun previous() = skipTo(state.value.currentIndex - 1)
    override fun seekToLiveEdge() { calls += "live" }
    override fun stop() { calls += "stop" }
    override fun retry() { calls += "retry" }
    override fun release() { calls += "release" }
    override fun addSource(source: VideoSource, index: Int?) = Unit
    override fun removeSource(index: Int) = Unit
    override fun moveSource(fromIndex: Int, toIndex: Int) = Unit

    companion object {
        fun playing() = PlayerState(
            status = PlaybackStatus.Ready,
            playWhenReady = true,
            isPlaying = true,
            playlist = listOf(VideoSource("a.mp4")),
            currentIndex = 0,
            isSeekable = true,
            hasRenderedFirstFrame = true,
            hasStarted = true,
        )

        fun paused() = playing().copy(playWhenReady = false, isPlaying = false)
    }
}
