package io.github.saifullah.nurani.kinelark.internal

import io.github.saifullah.nurani.kinelark.KinelarkPlayer
import io.github.saifullah.nurani.kinelark.PlaybackProgress
import io.github.saifullah.nurani.kinelark.PlaybackStatus
import io.github.saifullah.nurani.kinelark.PlayerConfig
import io.github.saifullah.nurani.kinelark.PlayerError
import io.github.saifullah.nurani.kinelark.PlayerEvent
import io.github.saifullah.nurani.kinelark.PlayerState
import io.github.saifullah.nurani.kinelark.RepeatMode
import io.github.saifullah.nurani.kinelark.SubtitleTrack
import io.github.saifullah.nurani.kinelark.Tracks
import io.github.saifullah.nurani.kinelark.VideoQuality
import io.github.saifullah.nurani.kinelark.VideoSize
import io.github.saifullah.nurani.kinelark.VideoSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** All behaviour that is the same on both platforms. */
internal class DefaultKinelarkPlayer(
    override val config: PlayerConfig,
    internal val engine: PlayerEngine,
    visibility: AppVisibility,
    dispatcher: CoroutineDispatcher = Dispatchers.Main,
) : KinelarkPlayer, EngineListener {

    private val scope = CoroutineScope(SupervisorJob() + dispatcher)

    private val _state = MutableStateFlow(PlayerState())
    override val state: StateFlow<PlayerState> = _state.asStateFlow()

    private val _progress = MutableStateFlow(PlaybackProgress())
    override val progress: StateFlow<PlaybackProgress> = _progress.asStateFlow()

    private val _cues = MutableStateFlow<List<String>>(emptyList())
    override val cues: StateFlow<List<String>> = _cues.asStateFlow()

    private val _events = MutableSharedFlow<PlayerEvent>(
        extraBufferCapacity = 64,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    override val events: SharedFlow<PlayerEvent> = _events.asSharedFlow()

    private var isReleased = false
    private var isLoadedReported = false
    private var hasTracks = false

    /** Shown as the position until the platform finishes the seek, so the seek bar does not jump back. */
    private var pendingSeekMs: Long? = null

    /** Where to continue after an error or a seek on an unloaded player. */
    private var resumePositionMs = 0L
    private var resumeOnForeground = false

    private var progressJob: Job? = null
    private var cueJob: Job? = null
    private var subtitleJob: Job? = null
    private var externalCues: List<TimedCue>? = null

    private var audioLanguage: String? = config.preferredAudioLanguage
    private var subtitleChoice: SubtitleChoice = SubtitleChoice.Automatic

    private sealed interface SubtitleChoice {
        data object Automatic : SubtitleChoice
        data object Off : SubtitleChoice
        data class Language(val language: String) : SubtitleChoice
    }

    private val stopObservingVisibility: () -> Unit

    init {
        engine.attach(this)
        stopObservingVisibility = visibility.observe(::onAppVisibilityChanged)
    }

    override val currentPositionMs: Long
        get() {
            pendingSeekMs?.let { return it }
            return when (_state.value.status) {
                PlaybackStatus.Idle, PlaybackStatus.Failed, PlaybackStatus.Ended -> _progress.value.positionMs
                else -> limitToDuration(engine.positionMs)
            }
        }

    // region Playlist

    override fun setPlaylist(sources: List<VideoSource>, startIndex: Int) {
        if (isReleased) return
        if (sources.isNotEmpty() && startIndex !in sources.indices) {
            throw IndexOutOfBoundsException("startIndex $startIndex is not in a playlist of ${sources.size}")
        }
        resumeOnForeground = false
        if (sources.isEmpty()) {
            unload()
            _state.update { it.copy(playlist = emptyList(), currentIndex = -1, playOrder = it.playOrder?.let { emptyList() }) }
            onPlaylistChanged()
        } else {
            _state.update {
                it.copy(playlist = sources.toList(), playOrder = it.playOrder?.let { shuffledOrder(sources.size, startIndex) })
            }
            goTo(startIndex)
        }
    }

    override fun addSource(source: VideoSource, index: Int?) {
        if (isReleased) return
        val current = _state.value
        val at = index ?: current.playlist.size
        if (at !in 0..current.playlist.size) {
            throw IndexOutOfBoundsException("index $at is not in 0..${current.playlist.size}")
        }
        val playlist = current.playlist.toMutableList().apply { add(at, source) }
        val order = current.playOrder?.withAdded(at, current.currentIndex)
        if (current.playlist.isEmpty()) {
            _state.update { it.copy(playlist = playlist, playOrder = order) }
            goTo(0)
        } else {
            val newIndex = if (at <= current.currentIndex) current.currentIndex + 1 else current.currentIndex
            _state.update { it.copy(playlist = playlist, currentIndex = newIndex, playOrder = order) }
            onPlaylistChanged()
        }
    }

    override fun removeSource(index: Int) {
        if (isReleased) return
        val current = _state.value
        requireIndex(index)
        val playlist = current.playlist.toMutableList().apply { removeAt(index) }
        val order = current.playOrder?.withRemoved(index)
        when {
            playlist.isEmpty() -> setPlaylist(emptyList())

            index == current.currentIndex -> {
                val place = current.placeInOrder
                if (place > playlist.lastIndex) pause()
                _state.update { it.copy(playlist = playlist, playOrder = order) }
                goTo(_state.value.indexAt(place.coerceAtMost(playlist.lastIndex)))
            }

            else -> {
                val newIndex = if (index < current.currentIndex) current.currentIndex - 1 else current.currentIndex
                _state.update { it.copy(playlist = playlist, currentIndex = newIndex, playOrder = order) }
                onPlaylistChanged()
            }
        }
    }

    override fun moveSource(fromIndex: Int, toIndex: Int) {
        if (isReleased) return
        requireIndex(fromIndex)
        requireIndex(toIndex)
        if (fromIndex == toIndex) return
        _state.update { current ->
            current.copy(
                playlist = current.playlist.toMutableList().apply { add(toIndex, removeAt(fromIndex)) },
                currentIndex = movedIndex(current.currentIndex, fromIndex, toIndex),
                playOrder = current.playOrder?.withMoved(fromIndex, toIndex),
            )
        }
        onPlaylistChanged()
    }

    override fun next() {
        if (isReleased) return
        goToNext()
    }

    override fun previous() {
        if (isReleased) return
        val current = _state.value
        if (current.currentSource == null) return
        val place = when {
            currentPositionMs > RESTART_THRESHOLD_MS && current.isSeekable -> null
            current.placeInOrder > 0 -> current.placeInOrder - 1
            current.hasPrevious -> current.playlist.lastIndex
            else -> null
        }
        if (place == null) seekTo(0) else goTo(current.indexAt(place))
    }

    override fun skipTo(index: Int) {
        if (isReleased) return
        requireIndex(index)
        _state.update { it.copy(playOrder = it.playOrder?.withChosen(index, it.currentIndex)) }
        goTo(index)
    }

    private fun requireIndex(index: Int) {
        val size = _state.value.playlist.size
        if (index !in 0 until size) throw IndexOutOfBoundsException("index $index is not in a playlist of $size")
    }

    /** Returns false at the end of the playlist. */
    private fun goToNext(): Boolean {
        val current = _state.value
        if (!current.hasNext) return false
        val place = current.placeInOrder
        if (place < current.playlist.lastIndex) {
            goTo(current.indexAt(place + 1))
        } else {
            _state.update { it.copy(playOrder = it.playOrder?.let { _ -> nextRound(it.playlist.size, it.currentIndex) }) }
            goTo(_state.value.indexAt(0))
        }
        return true
    }

    private fun goTo(index: Int) {
        val previousTracks = _state.value.tracks
        _state.update { it.copy(currentIndex = index, tracks = Tracks(quality = previousTracks.qualityForNextVideo())) }
        onPlaylistChanged()
        val source = _state.value.playlist[index]
        _events.tryEmit(PlayerEvent.SourceChanged(index, source))
        load(source.startPositionMs.coerceAtLeast(0))
    }

    private fun onPlaylistChanged() {
        val current = _state.value
        engine.setLooping(
            current.repeatMode == RepeatMode.One || (current.repeatMode == RepeatMode.All && current.playlist.size == 1),
        )
        engine.setPlaylistNavigation(hasNext = current.hasNext, hasPrevious = current.hasPrevious)
    }

    // endregion

    // region Playback

    override fun play() {
        if (isReleased) return
        resumeOnForeground = false
        _state.update { it.copy(playWhenReady = true) }
        if (_state.value.currentSource == null) return
        when (_state.value.status) {
            PlaybackStatus.Idle, PlaybackStatus.Failed -> load(resumePositionMs)
            PlaybackStatus.Ended -> {
                startSeek(0)
                engine.play()
            }
            else -> engine.play()
        }
    }

    override fun pause() {
        if (isReleased) return
        resumeOnForeground = false
        pauseEngine()
    }

    private fun pauseEngine() {
        _state.update { it.copy(playWhenReady = false) }
        if (_state.value.isLoaded) engine.pause()
    }

    override fun stop() {
        if (isReleased) return
        resumeOnForeground = false
        unload()
    }

    override fun retry() {
        if (isReleased || _state.value.currentSource == null) return
        val position = when {
            _state.value.isLive || _state.value.status == PlaybackStatus.Ended -> 0L
            _state.value.isLoaded -> currentPositionMs
            else -> resumePositionMs
        }
        load(position)
    }

    override fun seekTo(positionMs: Long) {
        if (isReleased) return
        val current = _state.value
        if (current.currentSource == null) return
        val target = limitToDuration(positionMs)
        when (current.status) {
            PlaybackStatus.Idle, PlaybackStatus.Failed -> {
                resumePositionMs = target
                _progress.update { it.copy(positionMs = target) }
            }
            PlaybackStatus.Loading -> startSeek(target)
            else -> if (current.isSeekable) startSeek(target)
        }
    }

    override fun seekBy(offsetMs: Long) {
        if (isReleased) return
        seekTo(currentPositionMs + offsetMs)
    }

    override fun seekToLiveEdge() {
        if (isReleased || !_state.value.isLive || !_state.value.isLoaded) return
        engine.seekToLiveEdge()
    }

    private fun startSeek(target: Long) {
        pendingSeekMs = target
        if (_state.value.status == PlaybackStatus.Ended) {
            _state.update { it.copy(status = PlaybackStatus.Buffering) }
        }
        engine.seekTo(target)
        updateProgress()
        updateExternalCues()
        updateJobs()
    }

    override fun setSpeed(speed: Float) {
        if (isReleased || speed.isNaN()) return
        val value = speed.coerceIn(MIN_SPEED, MAX_SPEED)
        _state.update { it.copy(speed = value) }
        engine.setSpeed(value)
    }

    override fun setVolume(volume: Float) {
        if (isReleased || volume.isNaN()) return
        _state.update { it.copy(volume = volume.coerceIn(0f, 1f)) }
        engine.setVolume(_state.value.volume, _state.value.isMuted)
    }

    override fun setMuted(muted: Boolean) {
        if (isReleased) return
        _state.update { it.copy(isMuted = muted) }
        engine.setVolume(_state.value.volume, muted)
    }

    override fun setRepeatMode(mode: RepeatMode) {
        if (isReleased) return
        _state.update { it.copy(repeatMode = mode) }
        onPlaylistChanged()
    }

    override fun setShuffle(enabled: Boolean) {
        if (isReleased || _state.value.isShuffled == enabled) return
        _state.update { it.copy(playOrder = if (enabled) shuffledOrder(it.playlist.size, first = it.currentIndex) else null) }
        onPlaylistChanged()
    }

    override fun release() {
        if (isReleased) return
        isReleased = true
        stopObservingVisibility()
        scope.cancel()
        engine.release()
        pendingSeekMs = null
        _cues.value = emptyList()
        _state.update { it.copy(status = PlaybackStatus.Idle, playWhenReady = false, isPlaying = false) }
    }

    private fun load(startPositionMs: Long) {
        val source = _state.value.currentSource ?: return
        resetVideo()
        resumePositionMs = startPositionMs
        _state.update {
            it.copy(
                status = PlaybackStatus.Loading,
                hasStarted = startPositionMs > 0,
                tracks = Tracks(quality = it.tracks.quality, subtitles = source.externalSubtitles()),
            )
        }
        _progress.value = PlaybackProgress(positionMs = startPositionMs, bufferedMs = startPositionMs)
        engine.setQuality(_state.value.tracks.quality)
        engine.load(source, startPositionMs, _state.value.playWhenReady)
        if (_state.value.isLoaded) {
            chooseSubtitleAutomatically()
            updateJobs()
        }
    }

    private fun unload() {
        engine.unload()
        resetVideo()
        resumePositionMs = 0L
        _state.update { it.copy(status = PlaybackStatus.Idle, playWhenReady = false) }
        _progress.value = PlaybackProgress()
        updateJobs()
    }

    /** Clears everything that belongs to one video. */
    private fun resetVideo() {
        subtitleJob?.cancel()
        subtitleJob = null
        externalCues = null
        _cues.value = emptyList()
        pendingSeekMs = null
        isLoadedReported = false
        hasTracks = false
        _state.update {
            it.copy(
                isPlaying = false,
                videoSize = null,
                isLive = false,
                isSeekable = false,
                hasRenderedFirstFrame = false,
                hasStarted = false,
                tracks = Tracks(quality = it.tracks.quality),
                error = null,
            )
        }
    }

    private fun onAppVisibilityChanged(visible: Boolean) {
        if (isReleased || config.playInBackground) return
        if (visible) {
            if (resumeOnForeground) play()
        } else if (_state.value.playWhenReady && _state.value.isLoaded && !engine.isInPictureInPicture) {
            pauseEngine()
            resumeOnForeground = true
        }
    }

    // endregion

    // region Tracks

    override fun setQuality(quality: VideoQuality) {
        if (isReleased) return
        if (quality is VideoQuality.Fixed && _state.value.tracks.video.none { it.id == quality.trackId }) return
        _state.update { it.copy(tracks = it.tracks.copy(quality = quality)) }
        engine.setQuality(quality)
    }

    override fun selectAudioTrack(id: String) {
        if (isReleased) return
        val track = _state.value.tracks.audio.firstOrNull { it.id == id } ?: return
        audioLanguage = track.language
        _state.update { it.copy(tracks = it.tracks.copy(selectedAudioId = id)) }
        engine.selectAudio(id)
    }

    override fun selectSubtitle(id: String?) {
        if (isReleased) return
        if (id == null) {
            subtitleChoice = SubtitleChoice.Off
            showSubtitle(null)
            return
        }
        val track = _state.value.tracks.subtitles.firstOrNull { it.id == id } ?: return
        subtitleChoice = track.language?.let(SubtitleChoice::Language) ?: SubtitleChoice.Automatic
        showSubtitle(track)
    }

    private fun showSubtitle(track: SubtitleTrack?) {
        subtitleJob?.cancel()
        subtitleJob = null
        externalCues = null
        _cues.value = emptyList()
        _state.update { it.copy(tracks = it.tracks.copy(selectedSubtitleId = track?.id)) }
        engine.selectSubtitle(track?.id?.takeUnless { track.isExternal })
        if (track != null && track.isExternal) loadExternalSubtitle(track)
        updateJobs()
    }

    private fun loadExternalSubtitle(track: SubtitleTrack) {
        val source = _state.value.currentSource ?: return
        val index = source.externalSubtitles().indexOfFirst { it.id == track.id }
        val subtitle = source.subtitles.getOrNull(index) ?: return
        subtitleJob = scope.launch {
            try {
                externalCues = SubtitleParser.parse(engine.readBytes(subtitle.uri, source.headers))
                updateExternalCues()
                updateJobs()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(tracks = it.tracks.copy(selectedSubtitleId = null)) }
                _events.tryEmit(PlayerEvent.SubtitleFailed(subtitle, e.message ?: e.toString()))
            }
        }
    }

    /** Applies the language settings and [io.github.saifullah.nurani.kinelark.SubtitleSource.isDefault]. */
    private fun chooseSubtitleAutomatically() {
        val current = _state.value
        val subtitles = current.tracks.subtitles
        if (current.tracks.selectedSubtitleId != null || subtitles.isEmpty()) return
        val track = when (val choice = subtitleChoice) {
            SubtitleChoice.Off -> null
            is SubtitleChoice.Language -> subtitles.withLanguage(choice.language) { it.language }
            SubtitleChoice.Automatic -> {
                val defaultIndex = current.currentSource?.subtitles?.indexOfFirst { it.isDefault } ?: -1
                config.preferredSubtitleLanguage?.let { language -> subtitles.withLanguage(language) { it.language } }
                    ?: subtitles.filter { it.isExternal }.getOrNull(defaultIndex)
            }
        }
        if (track != null) showSubtitle(track)
    }

    private fun VideoSource.externalSubtitles(): List<SubtitleTrack> = subtitles.mapIndexed { index, subtitle ->
        SubtitleTrack(
            id = "external:$index",
            language = subtitle.language,
            label = subtitle.label ?: subtitle.language ?: "Subtitle ${index + 1}",
            isExternal = true,
        )
    }

    /** Track ids only make sense for one video, so a fixed choice carries over as a limit. */
    private fun Tracks.qualityForNextVideo(): VideoQuality {
        val fixed = quality as? VideoQuality.Fixed ?: return quality
        val track = video.firstOrNull { it.id == fixed.trackId } ?: return VideoQuality.Auto
        return when {
            track.height != null -> VideoQuality.Limit(maxHeight = track.height)
            track.bitrate != null -> VideoQuality.Limit(maxBitrate = track.bitrate)
            else -> VideoQuality.Auto
        }
    }

    // endregion

    // region Engine callbacks

    override fun onBuffering() {
        if (isReleased || !_state.value.isLoaded) return
        if (_state.value.status != PlaybackStatus.Loading) {
            _state.update { it.copy(status = PlaybackStatus.Buffering) }
        }
        updateJobs()
    }

    override fun onReady(isLive: Boolean, isSeekable: Boolean) {
        if (isReleased || !_state.value.isLoaded) return
        _state.update { it.copy(status = PlaybackStatus.Ready, isLive = isLive, isSeekable = isSeekable) }
        updateProgress()
        updateJobs()
        val source = _state.value.currentSource
        if (!isLoadedReported && source != null) {
            isLoadedReported = true
            _events.tryEmit(PlayerEvent.Loaded(source, _progress.value.durationMs))
        }
    }

    override fun onEnded() {
        if (isReleased || !_state.value.isLoaded) return
        val source = _state.value.currentSource ?: return
        _events.tryEmit(PlayerEvent.Finished(source))
        if (goToNext()) return
        pendingSeekMs = null
        _state.update { it.copy(status = PlaybackStatus.Ended, isPlaying = false) }
        _progress.update {
            val end = maxOf(it.durationMs, engine.durationMs)
            PlaybackProgress(positionMs = end, bufferedMs = end, durationMs = end)
        }
        _cues.value = emptyList()
        updateJobs()
    }

    override fun onLooped() {
        if (isReleased) return
        _state.value.currentSource?.let { _events.tryEmit(PlayerEvent.Finished(it)) }
        updateProgress()
    }

    override fun onIsPlayingChanged(isPlaying: Boolean) {
        if (isReleased || (isPlaying && !_state.value.isLoaded)) return
        _state.update { it.copy(isPlaying = isPlaying, hasStarted = it.hasStarted || isPlaying) }
        updateProgress()
        updateJobs()
    }

    override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: PlayWhenReadyReason) {
        if (isReleased) return
        // iOS may report the pause before it says that the headphones are gone.
        if (reason == PlayWhenReadyReason.AudioOutputLost) _events.tryEmit(PlayerEvent.AudioOutputLost)
        if (_state.value.playWhenReady == playWhenReady) return
        _state.update { it.copy(playWhenReady = playWhenReady) }
        if (reason == PlayWhenReadyReason.AppInBackground) resumeOnForeground = !config.playInBackground
    }

    override fun onPlayRequested(): Unit = play()

    override fun onPauseRequested(): Unit = pause()

    override fun onVideoSize(size: VideoSize?) {
        if (isReleased) return
        _state.update { it.copy(videoSize = size?.takeIf { size.width > 0 && size.height > 0 }) }
    }

    override fun onFirstFrame() {
        if (isReleased || _state.value.status == PlaybackStatus.Idle) return
        _state.update { it.copy(hasRenderedFirstFrame = true) }
    }

    override fun onTracks(tracks: EngineTracks) {
        if (isReleased) return
        val source = _state.value.currentSource ?: return
        _state.update {
            it.copy(
                tracks = it.tracks.copy(
                    video = tracks.video,
                    audio = tracks.audio,
                    subtitles = source.externalSubtitles() + tracks.subtitles,
                    selectedAudioId = tracks.selectedAudioId ?: it.tracks.selectedAudioId,
                ),
            )
        }
        if (!hasTracks && (tracks.video.isNotEmpty() || tracks.audio.isNotEmpty())) {
            hasTracks = true
            applyPreferencesToNewTracks(tracks)
        }
        chooseSubtitleAutomatically()
    }

    private fun applyPreferencesToNewTracks(tracks: EngineTracks) {
        val quality = _state.value.tracks.quality
        if (quality is VideoQuality.Fixed) engine.setQuality(quality)
        val language = audioLanguage ?: return
        val preferred = tracks.audio.withLanguage(language) { it.language } ?: return
        if (preferred.id != tracks.selectedAudioId) {
            _state.update { it.copy(tracks = it.tracks.copy(selectedAudioId = preferred.id)) }
            engine.selectAudio(preferred.id)
        }
    }

    override fun onCues(lines: List<String>) {
        if (isReleased) return
        val selected = _state.value.tracks.run { subtitles.firstOrNull { it.id == selectedSubtitleId } }
        if (selected != null && !selected.isExternal) _cues.value = lines.filter { it.isNotBlank() }
    }

    override fun onSeekCompleted() {
        if (isReleased || pendingSeekMs == null) return
        pendingSeekMs = null
        if (currentPositionMs > 0) _state.update { it.copy(hasStarted = true) }
        updateProgress()
        updateExternalCues()
        _events.tryEmit(PlayerEvent.SeekCompleted(currentPositionMs))
    }

    override fun onError(error: PlayerError) {
        if (isReleased || !_state.value.isLoaded) return
        resumePositionMs = if (_state.value.isLive) 0L else currentPositionMs
        pendingSeekMs = null
        _state.update { it.copy(status = PlaybackStatus.Failed, isPlaying = false, error = error) }
        _cues.value = emptyList()
        updateJobs()
        _events.tryEmit(PlayerEvent.Failed(error))
    }

    override fun onBandwidth(bitsPerSecond: Long) {
        if (!isReleased) _events.tryEmit(PlayerEvent.BandwidthEstimate(bitsPerSecond))
    }

    override fun onNextRequested(): Unit = next()

    override fun onPreviousRequested(): Unit = previous()

    override fun onSeekRequested(positionMs: Long): Unit = seekTo(positionMs)

    // endregion

    // region Clock

    private fun updateProgress() {
        if (!_state.value.isLoaded) return
        val position = currentPositionMs
        // Until the video is ready, nobody knows whether this is its length or the window of a live stream.
        val duration = if (_state.value.status == PlaybackStatus.Loading) 0L else engine.durationMs.coerceAtLeast(0)
        _progress.value = PlaybackProgress(
            positionMs = position,
            bufferedMs = limitToDuration(engine.bufferedMs, duration).coerceAtLeast(position),
            durationMs = duration,
        )
    }

    private fun updateExternalCues() {
        val cues = externalCues ?: return
        _cues.value = cues.linesAt(currentPositionMs)
    }

    /** Runs the timers only while something can change. */
    private fun updateJobs() {
        val current = _state.value
        progressJob?.cancel()
        progressJob = null
        cueJob?.cancel()
        cueJob = null
        if (!current.isLoaded || current.status == PlaybackStatus.Ended) return

        val interval = if (current.isPlaying) config.progressIntervalMs else maxOf(config.progressIntervalMs, PAUSED_INTERVAL_MS)
        progressJob = scope.launch {
            while (isActive) {
                delay(interval)
                updateProgress()
            }
        }
        if (current.isPlaying && externalCues != null) {
            cueJob = scope.launch {
                while (isActive) {
                    delay(CUE_INTERVAL_MS)
                    updateExternalCues()
                }
            }
        }
    }

    private fun limitToDuration(positionMs: Long, durationMs: Long = _progress.value.durationMs): Long {
        val position = positionMs.coerceAtLeast(0)
        return if (durationMs > 0) position.coerceAtMost(durationMs) else position
    }

    // endregion

    private companion object {
        const val RESTART_THRESHOLD_MS = 3_000L
        const val PAUSED_INTERVAL_MS = 1_000L
        const val CUE_INTERVAL_MS = 100L
        const val MIN_SPEED = 0.25f
        const val MAX_SPEED = 4f
    }
}

/** The engine holds a video, playable or not yet. */
private val PlayerState.isLoaded: Boolean
    get() = status != PlaybackStatus.Idle && status != PlaybackStatus.Failed

/** Exact language first, then the same language from another region. */
private inline fun <T> List<T>.withLanguage(language: String, of: (T) -> String?): T? =
    firstOrNull { of(it).equals(language, ignoreCase = true) }
        ?: firstOrNull { of(it)?.primaryLanguage() == language.primaryLanguage() }

private fun String.primaryLanguage(): String = substringBefore('-').substringBefore('_').lowercase()
