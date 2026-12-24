@file:OptIn(ExperimentalForeignApi::class)

package io.github.saifullah.nurani.kinelark.internal

import io.github.saifullah.nurani.kinelark.AudioTrack
import io.github.saifullah.nurani.kinelark.BufferConfig
import io.github.saifullah.nurani.kinelark.DrmConfig
import io.github.saifullah.nurani.kinelark.PlayerConfig
import io.github.saifullah.nurani.kinelark.PlayerError
import io.github.saifullah.nurani.kinelark.PlayerErrorCode
import io.github.saifullah.nurani.kinelark.SourceType
import io.github.saifullah.nurani.kinelark.SubtitleTrack
import io.github.saifullah.nurani.kinelark.VideoQuality
import io.github.saifullah.nurani.kinelark.VideoSize
import io.github.saifullah.nurani.kinelark.VideoSource
import io.github.saifullah.nurani.kinelark.VideoTrack
import io.github.saifullah.nurani.kinelark.resolvedType
import kotlinx.cinterop.CValue
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.useContents
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import platform.AVFAudio.AVAudioSessionInterruptionNotification
import platform.AVFAudio.AVAudioSessionInterruptionOptionKey
import platform.AVFAudio.AVAudioSessionInterruptionOptionShouldResume
import platform.AVFAudio.AVAudioSessionInterruptionTypeBegan
import platform.AVFAudio.AVAudioSessionInterruptionTypeKey
import platform.AVFAudio.AVAudioSessionRouteChangeNotification
import platform.AVFAudio.AVAudioSessionRouteChangeReasonKey
import platform.AVFAudio.AVAudioSessionRouteChangeReasonOldDeviceUnavailable
import platform.AVFoundation.AVAssetVariant
import platform.AVFoundation.AVMediaCharacteristicAudible
import platform.AVFoundation.AVMediaCharacteristicContainsOnlyForcedSubtitles
import platform.AVFoundation.AVMediaCharacteristicLegible
import platform.AVFoundation.AVMediaSelectionGroup
import platform.AVFoundation.AVMediaSelectionOption
import platform.AVFoundation.AVMediaTypeAudio
import platform.AVFoundation.AVMediaTypeVideo
import platform.AVFoundation.AVPlayer
import platform.AVFoundation.AVPlayerActionAtItemEndNone
import platform.AVFoundation.AVPlayerAudiovisualBackgroundPlaybackPolicyContinuesIfPossible
import platform.AVFoundation.AVPlayerItem
import platform.AVFoundation.AVPlayerItemDidPlayToEndTimeNotification
import platform.AVFoundation.AVPlayerItemFailedToPlayToEndTimeErrorKey
import platform.AVFoundation.AVPlayerItemFailedToPlayToEndTimeNotification
import platform.AVFoundation.AVPlayerItemLegibleOutput
import platform.AVFoundation.AVPlayerItemLegibleOutputPushDelegateProtocol
import platform.AVFoundation.AVPlayerItemNewAccessLogEntryNotification
import platform.AVFoundation.AVPlayerItemStatusFailed
import platform.AVFoundation.AVPlayerItemStatusReadyToPlay
import platform.AVFoundation.AVPlayerRateDidChangeNotification
import platform.AVFoundation.AVPlayerRateDidChangeReasonAppBackgrounded
import platform.AVFoundation.AVPlayerRateDidChangeReasonAudioSessionInterrupted
import platform.AVFoundation.AVPlayerRateDidChangeReasonKey
import platform.AVFoundation.AVPlayerTimeControlStatusPlaying
import platform.AVFoundation.AVPlayerTimeControlStatusWaitingToPlayAtSpecifiedRate
import platform.AVFoundation.AVURLAsset
import platform.AVFoundation.accessLog
import platform.AVFoundation.actionAtItemEnd
import platform.AVFoundation.addOutput
import platform.AVFoundation.appliesMediaSelectionCriteriaAutomatically
import platform.AVFoundation.asset
import platform.AVFoundation.audiovisualBackgroundPlaybackPolicy
import platform.AVFoundation.currentMediaSelection
import platform.AVFoundation.currentTime
import platform.AVFoundation.defaultRate
import platform.AVFoundation.duration
import platform.AVFoundation.languageCode
import platform.AVFoundation.loadedTimeRanges
import platform.AVFoundation.mediaSelectionGroupForMediaCharacteristic
import platform.AVFoundation.mediaSelectionOptionsFromArray
import platform.AVFoundation.muted
import platform.AVFoundation.naturalSize
import platform.AVFoundation.nominalFrameRate
import platform.AVFoundation.pause
import platform.AVFoundation.preferredForwardBufferDuration
import platform.AVFoundation.preferredMaximumResolution
import platform.AVFoundation.preferredPeakBitRate
import platform.AVFoundation.preferredTransform
import platform.AVFoundation.presentationSize
import platform.AVFoundation.rate
import platform.AVFoundation.replaceCurrentItemWithPlayerItem
import platform.AVFoundation.seekToTime
import platform.AVFoundation.seekableTimeRanges
import platform.AVFoundation.selectMediaOption
import platform.AVFoundation.timeControlStatus
import platform.AVFoundation.tracksWithMediaType
import platform.AVFoundation.variants
import platform.AVFoundation.volume
import platform.CoreGraphics.CGRectApplyAffineTransform
import platform.CoreGraphics.CGRectMake
import platform.CoreGraphics.CGSizeMake
import platform.CoreMedia.CMTime
import platform.CoreMedia.CMTimeGetSeconds
import platform.CoreMedia.CMTimeMake
import platform.AVFoundation.CMTimeRangeValue
import platform.CoreMedia.CMTimeRange
import platform.Foundation.NSAttributedString
import platform.Foundation.NSError
import platform.Foundation.NSFileManager
import platform.Foundation.NSLocale
import platform.Foundation.NSNotification
import platform.Foundation.NSNumber
import platform.Foundation.NSProcessInfo
import platform.Foundation.NSSelectorFromString
import platform.Foundation.NSURL
import platform.Foundation.NSValue
import platform.Foundation.currentLocale
import platform.Foundation.localizedStringForLocaleIdentifier
import platform.darwin.NSObject
import platform.darwin.dispatch_get_main_queue
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.roundToLong

internal class AvEngine(private val config: PlayerConfig) : PlayerEngine {

    val player = AVPlayer()
    private lateinit var listener: EngineListener

    /** Everything that belongs to the current video. */
    private var current: Loaded? = null

    private var playWhenReady = false
    private var isInterrupted = false

    /** The video is already gone when the listener hears about an error, but it still wants to know the position. */
    private var positionAtFailureMs = 0L
    private var errorCheck: Job? = null
    private val scope = MainScope()
    private var speed = 1f
    private var isLooping = false
    private var quality: VideoQuality = VideoQuality.Auto

    private val playerObserver = PropertyObserver(player, listOf("timeControlStatus")) { update() }
    private val systemObservers = NotificationObservers()
    private val nowPlaying = if (config.playInBackground) NowPlaying(this) else null

    override var isInPictureInPicture = false

    init {
        // The end is handled in onReachedEnd, so a pause always means that somebody paused.
        player.actionAtItemEnd = AVPlayerActionAtItemEndNone
        // Otherwise iOS turns subtitles on by itself, based on the accessibility settings.
        player.appliesMediaSelectionCriteriaAutomatically = false
        if (config.playInBackground) {
            player.audiovisualBackgroundPlaybackPolicy = AVPlayerAudiovisualBackgroundPlaybackPolicyContinuesIfPossible
        }
        systemObservers.add(AVPlayerRateDidChangeNotification, player, ::onRateChanged)
        systemObservers.add(AVAudioSessionInterruptionNotification, block = ::onInterruption)
        systemObservers.add(AVAudioSessionRouteChangeNotification, block = ::onRouteChange)
    }

    private inner class Loaded(val source: VideoSource, val item: AVPlayerItem, val isRemote: Boolean, val keepAlive: List<Any>) {
        val observers = NotificationObservers()
        var itemObserver: PropertyObserver? = null
        val cueReader = CueReader { if (current === this) listener.onCues(it) }

        /** Set until the first seek, which can only happen once the item is ready. */
        var startPositionMs = source.startPositionMs
        var isPrepared = false

        /** The view shows a frame. Until [isAtStart] it is the one at 0, wherever the video should start. */
        var hasFrame = false
        var isAtStart = false
        var hasEnded = false
        var isSeeking = false
        var seekCount = 0
        var reported: Reported? = null
        var audioGroup: AVMediaSelectionGroup? = null
        var subtitleGroup: AVMediaSelectionGroup? = null
        var subtitleOptions: List<AVMediaSelectionOption> = emptyList()
        var videoTracks: List<VideoTrack> = emptyList()

        val isLive: Boolean get() = !item.duration.seconds().isFinite()

        fun dispose() {
            itemObserver?.stop()
            observers.removeAll()
            cueReader.stop()
            keepAlive.forEach { (it as? CachingLoader)?.close() }
        }
    }

    private data class Reported(val isBuffering: Boolean, val isLive: Boolean, val isSeekable: Boolean)

    // region PlayerEngine

    override val positionMs: Long
        get() {
            val current = current ?: return positionAtFailureMs
            if (!current.isPrepared) return current.startPositionMs
            return (current.item.currentTime().toMs() - windowStartMs(current)).coerceAtLeast(0)
        }

    override val bufferedMs: Long
        get() {
            val current = current ?: return 0
            val now = current.item.currentTime().toMs()
            val end = current.item.loadedTimeRanges.toRanges().firstOrNull { now >= it.first - 500 && now <= it.last + 500 }?.last ?: now
            return (end - windowStartMs(current)).coerceAtLeast(0)
        }

    override val durationMs: Long
        get() {
            val current = current ?: return 0
            if (!current.isPrepared) return 0
            return if (current.isLive) {
                current.item.seekableTimeRanges.toRanges().lastOrNull()?.let { it.last - it.first } ?: 0
            } else {
                current.item.duration.toMs()
            }
        }

    override fun attach(listener: EngineListener) {
        this.listener = listener
        nowPlaying?.listener = listener
    }

    override fun load(source: VideoSource, startPositionMs: Long, playWhenReady: Boolean) {
        disposeCurrent()
        this.playWhenReady = playWhenReady
        val url = source.uri.toNSURL()
        val unsupported = when {
            url == null -> PlayerError(PlayerErrorCode.UnsupportedSource, "Not a valid address: ${source.uri}")
            source.resolvedType() == SourceType.Dash ->
                PlayerError(PlayerErrorCode.UnsupportedSource, "iOS cannot play DASH. Offer an HLS stream instead.")
            source.drm != null && source.drm !is DrmConfig.FairPlay ->
                PlayerError(PlayerErrorCode.Drm, "iOS only supports FairPlay")
            source.drm != null && isSimulator -> PlayerError(PlayerErrorCode.Drm, "FairPlay does not work in the iOS Simulator")
            else -> null
        }
        if (url == null || unsupported != null) {
            player.replaceCurrentItemWithPlayerItem(null)
            listener.onError(unsupported!!)
            return
        }

        val keepAlive = mutableListOf<Any>()
        val asset = createAsset(source, url, keepAlive)
        val item = AVPlayerItem(asset = asset)
        if (config.buffer != BufferConfig()) {
            item.preferredForwardBufferDuration = config.buffer.maxBufferMs / 1000.0
        }
        val loaded = Loaded(source, item, isRemote = !url.isFileURL(), keepAlive)
        loaded.startPositionMs = startPositionMs
        current = loaded
        item.addOutput(loaded.cueReader.output)
        applyQuality()

        loaded.itemObserver = PropertyObserver(item, OBSERVED_ITEM_KEYS) { key ->
            if (key == "presentationSize") reportVideoSize(loaded) else update()
        }
        loaded.observers.add(AVPlayerItemDidPlayToEndTimeNotification, item) { onReachedEnd(loaded) }
        loaded.observers.add(AVPlayerItemFailedToPlayToEndTimeNotification, item) {
            fail(loaded, it.userInfo?.get(AVPlayerItemFailedToPlayToEndTimeErrorKey) as? NSError)
        }
        loaded.observers.add(AVPlayerItemNewAccessLogEntryNotification, item) { reportBandwidth(loaded) }

        player.replaceCurrentItemWithPlayerItem(item)
        if (playWhenReady) activateAudio()
        nowPlaying?.show(source)
    }

    private fun createAsset(source: VideoSource, url: NSURL, keepAlive: MutableList<Any>): AVURLAsset {
        val scheme = url.scheme?.lowercase()
        val canCache = source.drm == null && source.resolvedType() == SourceType.Progressive && (scheme == "http" || scheme == "https")
        val disguisedUrl = if (config.cache != null && canCache) disguiseForCaching(url) else null
        if (config.cache != null && disguisedUrl != null) {
            val loader = CachingLoader(url, source.headers, config.cache.maxBytes)
            keepAlive += loader
            return AVURLAsset(uRL = disguisedUrl, options = null).also(loader::attachTo)
        }
        val asset = AVURLAsset(
            uRL = url,
            options = if (source.headers.isEmpty()) null else mapOf<Any?, Any>("AVURLAssetHTTPHeaderFieldsKey" to source.headers),
        )
        (source.drm as? DrmConfig.FairPlay)?.let { keepAlive += FairPlaySession(asset, it) }
        return asset
    }

    override fun unload() {
        playWhenReady = false
        player.pause()
        disposeCurrent()
        player.replaceCurrentItemWithPlayerItem(null)
        nowPlaying?.clear()
    }

    private fun disposeCurrent() {
        current?.dispose()
        current = null
        isInterrupted = false
        errorCheck?.cancel()
        errorCheck = null
        positionAtFailureMs = 0
    }

    override fun play() {
        playWhenReady = true
        isInterrupted = false
        activateAudio()
        startIfPossible()
        update()
    }

    private fun activateAudio() = AudioSession.activate(this, config)

    /** Starting before the item is ready would play from 0 instead of the start position. */
    private fun startIfPossible() {
        val current = current ?: return
        if (playWhenReady && !isInterrupted && current.isPrepared && !current.hasEnded) player.rate = speed
    }

    override fun pause() {
        playWhenReady = false
        player.pause()
        update()
    }

    override fun seekTo(positionMs: Long) {
        val current = current ?: return
        if (!current.isPrepared) {
            // Seeking an item that is not ready throws an exception.
            current.startPositionMs = positionMs
            current.isSeeking = true
            return
        }
        seek(current, CMTimeMake(windowStartMs(current) + positionMs, 1000)) { listener.onSeekCompleted() }
    }

    override fun seekToLiveEdge() {
        val current = current?.takeIf { it.isPrepared } ?: return
        val edge = current.item.seekableTimeRanges.toRanges().lastOrNull()?.last ?: return
        seek(current, CMTimeMake(edge, 1000)) {}
    }

    private fun seek(target: Loaded, time: CValue<CMTime>, onDone: () -> Unit) {
        target.hasEnded = false
        target.isSeeking = true
        val number = ++target.seekCount
        listener.onBuffering()
        target.reported = null
        target.item.seekToTime(time, toleranceBefore = zeroTime, toleranceAfter = zeroTime) {
            onMain {
                // A newer seek replaces this one and reports for both.
                if (current !== target || target.seekCount != number) return@onMain
                target.isSeeking = false
                target.isAtStart = true
                reportFirstFrame(target)
                startIfPossible()
                update()
                onDone()
            }
        }
    }

    override fun setSpeed(speed: Float) {
        this.speed = speed
        // The system play button uses this rate. It only exists on iOS 16 and later.
        if (player.respondsToSelector(NSSelectorFromString("setDefaultRate:"))) player.defaultRate = speed
        if (player.rate != 0f) player.rate = speed
    }

    override fun setVolume(volume: Float, muted: Boolean) {
        player.volume = volume
        player.muted = muted
    }

    override fun setLooping(looping: Boolean) {
        isLooping = looping
    }

    override fun setQuality(quality: VideoQuality) {
        this.quality = quality
        applyQuality()
    }

    /** AVPlayer picks the stream itself, so every choice is a limit. */
    private fun applyQuality() {
        val current = current ?: return
        val track = (quality as? VideoQuality.Fixed)?.let { fixed -> current.videoTracks.firstOrNull { it.id == fixed.trackId } }
        val limit = quality as? VideoQuality.Limit
        val height = track?.height ?: limit?.maxHeight
        current.item.preferredPeakBitRate = (track?.bitrate ?: limit?.maxBitrate ?: 0).toDouble()
        current.item.preferredMaximumResolution =
            if (height == null) CGSizeMake(0.0, 0.0) else CGSizeMake((track?.width ?: 100_000).toDouble(), height.toDouble())
    }

    override fun selectAudio(id: String) {
        val current = current ?: return
        val group = current.audioGroup ?: return
        val option = group.options.getOrNull(id.substringAfter(':').toInt()) as? AVMediaSelectionOption ?: return
        current.item.selectMediaOption(option, inMediaSelectionGroup = group)
    }

    override fun selectSubtitle(id: String?) {
        val current = current ?: return
        val group = current.subtitleGroup ?: return
        val option = id?.let { current.subtitleOptions.getOrNull(it.substringAfter(':').toInt()) }
        current.item.selectMediaOption(option, inMediaSelectionGroup = group)
    }

    override fun setPlaylistNavigation(hasNext: Boolean, hasPrevious: Boolean) {
        nowPlaying?.setNavigation(hasNext, hasPrevious)
    }

    override suspend fun readBytes(uri: String, headers: Map<String, String>): ByteArray = fetch(uri, headers)

    override fun release() {
        unload()
        playerObserver.stop()
        systemObservers.removeAll()
        nowPlaying?.release()
        scope.cancel()
        AudioSession.deactivate(this)
    }

    // endregion

    // region State

    /** Called by the view when the first picture is on screen. */
    fun onFirstFrame() {
        val current = current ?: return
        current.hasFrame = true
        reportFirstFrame(current)
    }

    private fun reportFirstFrame(target: Loaded) {
        if (target.hasFrame && target.isAtStart) listener.onFirstFrame()
    }

    /** Compares the player with what was last reported and tells the listener about changes. */
    private fun update() {
        val current = current ?: return
        when (current.item.status) {
            AVPlayerItemStatusFailed -> {
                fail(current, current.item.error)
                return
            }
            AVPlayerItemStatusReadyToPlay -> Unit
            else -> return
        }
        if (!current.isPrepared) {
            prepare(current)
            return
        }
        val isPlaying = player.timeControlStatus == AVPlayerTimeControlStatusPlaying && !current.hasEnded
        listener.onIsPlayingChanged(isPlaying)
        nowPlaying?.update(positionMs, durationMs, if (isPlaying) speed else 0f, current.isLive)
        if (current.isSeeking || current.hasEnded) return

        val seekable = current.item.seekableTimeRanges.toRanges().lastOrNull()
        val state = Reported(
            isBuffering = player.timeControlStatus == AVPlayerTimeControlStatusWaitingToPlayAtSpecifiedRate,
            isLive = current.isLive,
            isSeekable = if (current.isLive) {
                seekable != null && seekable.last - seekable.first >= MIN_LIVE_WINDOW_MS
            } else {
                current.item.duration.toMs() > 0
            },
        )
        if (state == current.reported) return
        current.reported = state
        if (state.isBuffering && !state.isLive) endIfStuck(current)
        if (state.isBuffering) listener.onBuffering() else listener.onReady(state.isLive, state.isSeekable)
    }

    /** Runs once, as soon as the item accepts seeks. */
    private fun prepare(target: Loaded) {
        val seekWasRequested = target.isSeeking
        target.isPrepared = true
        target.isSeeking = false
        loadTracks(target)
        val start = target.startPositionMs
        if (start > 0 || seekWasRequested) {
            seek(target, CMTimeMake(windowStartMs(target) + start, 1000)) {
                if (seekWasRequested) listener.onSeekCompleted()
            }
        } else {
            target.isAtStart = true
            reportFirstFrame(target)
            startIfPossible()
            update()
        }
        reportVideoSize(target)
    }

    private fun onReachedEnd(target: Loaded) {
        if (current !== target || target.hasEnded) return
        if (isLooping) {
            target.item.seekToTime(zeroTime, toleranceBefore = zeroTime, toleranceAfter = zeroTime, completionHandler = null)
            listener.onLooped()
        } else {
            target.hasEnded = true
            target.isSeeking = false
            player.pause()
            listener.onIsPlayingChanged(false)
            listener.onEnded()
        }
    }

    /** AVPlayer sometimes waits forever for the last few milliseconds of an HLS stream. */
    private fun endIfStuck(target: Loaded) {
        fun isAtTheEnd() = current === target && !target.isSeeking && durationMs > 0 && durationMs - positionMs < END_TOLERANCE_MS
        if (!isAtTheEnd()) return
        val position = positionMs
        scope.launch {
            delay(STUCK_AFTER_MS)
            val isWaiting = player.timeControlStatus == AVPlayerTimeControlStatusWaitingToPlayAtSpecifiedRate
            if (isAtTheEnd() && isWaiting && positionMs == position) onReachedEnd(target)
        }
    }

    private fun fail(target: Loaded, error: NSError?) {
        if (current !== target) return
        val path = target.source.uri.toNSURL()?.path
        if (!target.isRemote && path != null && !NSFileManager.defaultManager.fileExistsAtPath(path)) {
            disposeCurrent()
            player.replaceCurrentItemWithPlayerItem(null)
            listener.onError(PlayerError(PlayerErrorCode.SourceNotFound, "No file at $path"))
            return
        }
        val result = error.toPlayerError(target.isRemote)
        val position = positionMs
        disposeCurrent()
        positionAtFailureMs = position
        player.replaceCurrentItemWithPlayerItem(null)
        if (!target.isRemote || result.httpStatus != null || result.code == PlayerErrorCode.Drm) {
            listener.onError(result)
            return
        }
        // AVPlayer often reports a missing web file as "cannot open", so ask the server.
        errorCheck = scope.launch {
            val status = withTimeoutOrNull(STATUS_CHECK_MS) { httpStatus(target.source.uri, target.source.headers) }
            listener.onError(
                if (status != null && status >= 400) PlayerError(PlayerErrorCode.HttpStatus, "HTTP $status. ${result.message}", status) else result,
            )
        }
    }

    private fun reportVideoSize(target: Loaded) {
        if (current !== target) return
        target.item.presentationSize.useContents {
            listener.onVideoSize(VideoSize(width.roundToInt(), height.roundToInt()))
        }
    }

    private fun reportBandwidth(target: Loaded) {
        val event = target.item.accessLog()?.events?.lastOrNull() as? platform.AVFoundation.AVPlayerItemAccessLogEvent ?: return
        val bits = event.observedBitrate
        if (current === target && bits.isFinite() && bits > 0) listener.onBandwidth(bits.roundToLong())
    }

    // endregion

    // region System events

    /** Notices play and pause that did not come from [play] and [pause], such as the picture-in-picture buttons. */
    private fun onRateChanged(notification: NSNotification) {
        val current = current ?: return
        val isPaused = player.rate == 0f
        if (isPaused == !playWhenReady || !current.isPrepared || current.hasEnded) return
        val reason = notification.userInfo?.get(AVPlayerRateDidChangeReasonKey) as? String
        if (reason == AVPlayerRateDidChangeReasonAudioSessionInterrupted) {
            // The interruption notification decides whether playback resumes.
            isInterrupted = true
            return
        }
        if (isInterrupted) return
        playWhenReady = !isPaused
        listener.onPlayWhenReadyChanged(
            playWhenReady,
            if (reason == AVPlayerRateDidChangeReasonAppBackgrounded) PlayWhenReadyReason.AppInBackground else PlayWhenReadyReason.Request,
        )
    }

    private fun onInterruption(notification: NSNotification) {
        if (current == null || !playWhenReady) return
        val type = (notification.userInfo?.get(AVAudioSessionInterruptionTypeKey) as? NSNumber)?.unsignedLongValue
        if (type == AVAudioSessionInterruptionTypeBegan) {
            isInterrupted = true
            player.pause()
            return
        }
        if (!isInterrupted) return
        isInterrupted = false
        val options = (notification.userInfo?.get(AVAudioSessionInterruptionOptionKey) as? NSNumber)?.unsignedLongValue ?: 0uL
        if (options and AVAudioSessionInterruptionOptionShouldResume != 0uL) {
            activateAudio()
            startIfPossible()
        } else {
            playWhenReady = false
            listener.onPlayWhenReadyChanged(false, PlayWhenReadyReason.Interruption)
        }
    }

    private fun onRouteChange(notification: NSNotification) {
        val reason = (notification.userInfo?.get(AVAudioSessionRouteChangeReasonKey) as? NSNumber)?.unsignedLongValue
        if (reason != AVAudioSessionRouteChangeReasonOldDeviceUnavailable || current == null) return
        if (playWhenReady) pause()
        listener.onPlayWhenReadyChanged(false, PlayWhenReadyReason.AudioOutputLost)
    }

    // endregion

    // region Tracks

    private fun loadTracks(target: Loaded) {
        val asset = target.item.asset as AVURLAsset
        val isHls = target.source.resolvedType() == SourceType.Hls
        val keys = buildList {
            add("availableMediaCharacteristicsWithMediaSelectionOptions")
            add(if (isHls) "variants" else "tracks")
        }
        asset.loadValuesAsynchronouslyForKeys(keys) {
            onMain {
                if (current !== target) return@onMain
                target.audioGroup = asset.mediaSelectionGroupForMediaCharacteristic(AVMediaCharacteristicAudible)
                target.subtitleGroup = asset.mediaSelectionGroupForMediaCharacteristic(AVMediaCharacteristicLegible)
                target.subtitleOptions = AVMediaSelectionGroup.mediaSelectionOptionsFromArray(
                    target.subtitleGroup?.options.orEmpty(),
                    withoutMediaCharacteristics = listOf(AVMediaCharacteristicContainsOnlyForcedSubtitles),
                ).filterIsInstance<AVMediaSelectionOption>()
                target.videoTracks = if (isHls) asset.hlsVideoTracks() else asset.fileVideoTracks()
                // A stream can mark a subtitle as default. Subtitles stay off until they are chosen.
                target.subtitleGroup?.let { target.item.selectMediaOption(null, inMediaSelectionGroup = it) }
                reportTracks(target, asset, isHls)
            }
        }
    }

    private fun reportTracks(target: Loaded, asset: AVURLAsset, isHls: Boolean) {
        val group = target.audioGroup
        val options = group?.options?.filterIsInstance<AVMediaSelectionOption>().orEmpty()
        val selected = group?.let { target.item.currentMediaSelection.selectedMediaOptionInMediaSelectionGroup(it) }
        val audioNames = distinctNames(options.map { it.names() })
        val subtitleNames = distinctNames(target.subtitleOptions.map { it.names() })
        val audio = when {
            options.isNotEmpty() -> options.mapIndexed { index, option ->
                AudioTrack("audio:$index", option.extendedLanguageTag, audioNames[index])
            }
            isHls -> emptyList()
            else -> asset.tracksWithMediaType(AVMediaTypeAudio).take(1).map {
                AudioTrack("audio:0", (it as? platform.AVFoundation.AVAssetTrack)?.languageCode?.takeIf { code -> code != "und" }, "Audio 1")
            }
        }
        listener.onTracks(
            EngineTracks(
                video = target.videoTracks,
                audio = audio,
                subtitles = target.subtitleOptions.mapIndexed { index, option ->
                    SubtitleTrack("text:$index", option.extendedLanguageTag, subtitleNames[index])
                },
                selectedAudioId = when {
                    options.isNotEmpty() -> options.indexOf(selected).takeIf { it >= 0 }?.let { "audio:$it" }
                    else -> audio.firstOrNull()?.id
                },
            ),
        )
    }

    /** What a track can be called, the best name first. */
    private fun AVMediaSelectionOption.names(): List<String> {
        val language = extendedLanguageTag?.takeIf { it.isNotBlank() && it != "und" }
        return listOfNotNull(displayName, language?.let { NSLocale.currentLocale.localizedStringForLocaleIdentifier(it) })
    }

    private fun AVURLAsset.hlsVideoTracks(): List<VideoTrack> =
        variants.filterIsInstance<AVAssetVariant>()
            .mapNotNull { variant -> variant.videoAttributes?.let { variant to it } }
            .mapIndexed { index, (variant, video) ->
                val (width, height) = video.presentationSize.useContents { width.roundToInt() to height.roundToInt() }
                VideoTrack(
                    id = "video:$index",
                    width = width.takeIf { it > 0 },
                    height = height.takeIf { it > 0 },
                    bitrate = variant.peakBitRate.takeIf { it > 0 }?.roundToInt(),
                    frameRate = video.nominalFrameRate.takeIf { it > 0 }?.toFloat(),
                )
            }
            .sortedByDescending { it.height ?: 0 }

    private fun AVURLAsset.fileVideoTracks(): List<VideoTrack> =
        tracksWithMediaType(AVMediaTypeVideo).filterIsInstance<platform.AVFoundation.AVAssetTrack>().mapIndexed { index, track ->
            val (width, height) = track.naturalSize.useContents {
                CGRectApplyAffineTransform(CGRectMake(0.0, 0.0, width, height), track.preferredTransform)
            }.useContents { abs(size.width).roundToInt() to abs(size.height).roundToInt() }
            VideoTrack("video:$index", width, height, null, track.nominalFrameRate.takeIf { it > 0 })
        }

    /** Receives the text of the subtitles inside the stream. */
    private class CueReader(private val onCues: (List<String>) -> Unit) : NSObject(), AVPlayerItemLegibleOutputPushDelegateProtocol {

        val output = AVPlayerItemLegibleOutput().apply {
            suppressesPlayerRendering = true
            setDelegate(this@CueReader, queue = dispatch_get_main_queue())
        }

        fun stop() = output.setDelegate(null, queue = null)

        override fun legibleOutput(
            output: AVPlayerItemLegibleOutput,
            didOutputAttributedStrings: List<*>,
            nativeSampleBuffers: List<*>,
            forItemTime: CValue<CMTime>,
        ) = onCues(didOutputAttributedStrings.mapNotNull { (it as? NSAttributedString)?.string })
    }

    // endregion

    /** Live streams count their time from an arbitrary point, so positions are measured from the oldest playable one. */
    private fun windowStartMs(current: Loaded): Long =
        if (current.isLive) current.item.seekableTimeRanges.toRanges().lastOrNull()?.first ?: 0 else 0

    private companion object {
        const val MIN_LIVE_WINDOW_MS = 10_000L
        const val STATUS_CHECK_MS = 5_000L
        const val END_TOLERANCE_MS = 250L
        const val STUCK_AFTER_MS = 1_000L
        val OBSERVED_ITEM_KEYS = listOf("status", "presentationSize", "duration", "seekableTimeRanges")
        val isSimulator = NSProcessInfo.processInfo.environment.containsKey("SIMULATOR_UDID")
        val zeroTime: CValue<CMTime> = CMTimeMake(0, 1000)
    }
}

internal fun CValue<CMTime>.seconds(): Double = CMTimeGetSeconds(this)

/** 0 when the time is unknown or endless. */
internal fun CValue<CMTime>.toMs(): Long = seconds().takeIf { it.isFinite() }?.let { (it * 1000).roundToLong() } ?: 0

private fun List<*>.toRanges(): List<LongRange> = mapNotNull { (it as? NSValue)?.CMTimeRangeValue?.toRange() }

private fun CValue<CMTimeRange>.toRange(): LongRange = useContents {
    val start = CMTimeMake(start.value, start.timescale).toMs()
    start..(start + CMTimeMake(duration.value, duration.timescale).toMs())
}
