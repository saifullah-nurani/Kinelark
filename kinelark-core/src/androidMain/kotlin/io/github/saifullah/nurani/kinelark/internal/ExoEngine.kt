@file:androidx.annotation.OptIn(UnstableApi::class)

package io.github.saifullah.nurani.kinelark.internal

import android.content.Context
import android.os.Looper
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.common.text.CueGroup
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSourceUtil
import androidx.media3.datasource.DataSpec
import androidx.media3.exoplayer.DecoderReuseEvaluation
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import io.github.saifullah.nurani.kinelark.AudioTrack
import io.github.saifullah.nurani.kinelark.ContentType
import io.github.saifullah.nurani.kinelark.DrmConfig
import io.github.saifullah.nurani.kinelark.PlayerConfig
import io.github.saifullah.nurani.kinelark.PlayerError
import io.github.saifullah.nurani.kinelark.PlayerErrorCode
import io.github.saifullah.nurani.kinelark.SubtitleTrack
import io.github.saifullah.nurani.kinelark.VideoQuality
import io.github.saifullah.nurani.kinelark.VideoSize
import io.github.saifullah.nurani.kinelark.VideoSource
import io.github.saifullah.nurani.kinelark.VideoTrack
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.roundToInt
import androidx.media3.common.Tracks as ExoTracks
import androidx.media3.common.VideoSize as ExoVideoSize

internal class ExoEngine(context: Context, config: PlayerConfig) : PlayerEngine {

    private val mediaSources = MediaSources(context, config.cache)
    private val background = if (config.playInBackground) BackgroundPlayback(context) else null
    private lateinit var listener: EngineListener

    /** Where each public track id points inside ExoPlayer. */
    private var trackGroups: Map<String, Pair<ExoTracks.Group, List<Int>>> = emptyMap()
    private var isSeekPending = false
    private var isSizeFromDecoder = false

    val exo: ExoPlayer = ExoPlayer.Builder(context, renderersFactory(context))
        .setLooper(Looper.getMainLooper())
        .setLoadControl(
            DefaultLoadControl.Builder()
                .setBufferDurationsMs(
                    config.buffer.minBufferMs,
                    config.buffer.maxBufferMs,
                    config.buffer.playbackBufferMs,
                    config.buffer.rebufferMs,
                )
                .build(),
        )
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(
                    when (config.contentType) {
                        ContentType.Movie -> C.AUDIO_CONTENT_TYPE_MOVIE
                        ContentType.Music -> C.AUDIO_CONTENT_TYPE_MUSIC
                        ContentType.Speech -> C.AUDIO_CONTENT_TYPE_SPEECH
                    },
                )
                .build(),
            /* handleAudioFocus = */ !config.mixWithOthers,
        )
        .setHandleAudioBecomingNoisy(true)
        .setWakeMode(if (config.playInBackground) C.WAKE_MODE_NETWORK else C.WAKE_MODE_NONE)
        .build()

    override val positionMs: Long get() = exo.currentPosition
    override val bufferedMs: Long get() = exo.bufferedPosition
    override val durationMs: Long get() = exo.duration.takeIf { it != C.TIME_UNSET } ?: 0L

    /** The activity stays started in picture-in-picture, so [ProcessVisibility] already covers it. */
    override val isInPictureInPicture: Boolean get() = false

    override fun attach(listener: EngineListener) {
        this.listener = listener
        updateTrackSelection { setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true) }
        exo.addListener(PlayerListener())
        exo.addAnalyticsListener(DetailsListener())
    }

    override fun load(source: VideoSource, startPositionMs: Long, playWhenReady: Boolean) {
        isSeekPending = false
        isSizeFromDecoder = false
        trackGroups = emptyMap()
        updateTrackSelection {
            clearOverridesOfType(C.TRACK_TYPE_AUDIO)
            clearOverridesOfType(C.TRACK_TYPE_TEXT)
            setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
        }
        if (source.drm is DrmConfig.FairPlay) {
            unload()
            listener.onError(PlayerError(PlayerErrorCode.Drm, "FairPlay is not available on Android"))
            return
        }
        // The last video may have failed a moment ago without this thread knowing yet. Then prepare() would
        // do nothing and the new video would get the old error. After stop() it always prepares.
        exo.stop()
        exo.setMediaSource(mediaSources.create(source), if (startPositionMs > 0) startPositionMs else C.TIME_UNSET)
        exo.playWhenReady = playWhenReady
        exo.prepare()
        if (playWhenReady) background?.start(exo, listener)
    }

    override fun unload() {
        isSeekPending = false
        exo.playWhenReady = false
        exo.stop()
        exo.clearMediaItems()
    }

    override fun play() {
        exo.play()
        background?.start(exo, listener)
    }

    override fun pause() = exo.pause()

    override fun seekTo(positionMs: Long) {
        isSeekPending = true
        exo.seekTo(positionMs)
    }

    override fun seekToLiveEdge() = exo.seekToDefaultPosition()

    override fun setSpeed(speed: Float) = exo.setPlaybackSpeed(speed)

    override fun setVolume(volume: Float, muted: Boolean) {
        exo.volume = if (muted) 0f else volume
    }

    override fun setLooping(looping: Boolean) {
        exo.repeatMode = if (looping) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
    }

    override fun setQuality(quality: VideoQuality) = updateTrackSelection {
        clearOverridesOfType(C.TRACK_TYPE_VIDEO)
        clearVideoSizeConstraints()
        setMaxVideoBitrate(Int.MAX_VALUE)
        when (quality) {
            VideoQuality.Auto -> Unit
            is VideoQuality.Limit -> {
                quality.maxHeight?.let { setMaxVideoSize(Int.MAX_VALUE, it) }
                quality.maxBitrate?.let { setMaxVideoBitrate(it) }
            }
            is VideoQuality.Fixed -> trackGroups[quality.trackId]?.let { (group, indices) ->
                addOverride(TrackSelectionOverride(group.mediaTrackGroup, indices))
            }
        }
    }

    override fun selectAudio(id: String) {
        val (group, indices) = trackGroups[id] ?: return
        updateTrackSelection { setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, indices)) }
    }

    override fun selectSubtitle(id: String?) = updateTrackSelection {
        val target = id?.let(trackGroups::get)
        clearOverridesOfType(C.TRACK_TYPE_TEXT)
        setTrackTypeDisabled(C.TRACK_TYPE_TEXT, target == null)
        if (target != null) addOverride(TrackSelectionOverride(target.first.mediaTrackGroup, target.second))
    }

    override fun setPlaylistNavigation(hasNext: Boolean, hasPrevious: Boolean) {
        background?.setNavigation(hasNext, hasPrevious)
    }

    override suspend fun readBytes(uri: String, headers: Map<String, String>): ByteArray = withContext(Dispatchers.IO) {
        val dataSource = mediaSources.dataSourceFactory(headers).createDataSource()
        try {
            dataSource.open(DataSpec(uri.toMediaUri()))
            DataSourceUtil.readToEnd(dataSource)
        } finally {
            DataSourceUtil.closeQuietly(dataSource)
        }
    }

    override fun release() {
        background?.release()
        exo.release()
    }

    private inline fun updateTrackSelection(change: TrackSelectionParameters.Builder.() -> Unit) {
        exo.trackSelectionParameters = exo.trackSelectionParameters.buildUpon().apply(change).build()
    }

    private inner class PlayerListener : Player.Listener {

        override fun onPlaybackStateChanged(playbackState: Int) {
            when (playbackState) {
                Player.STATE_BUFFERING -> listener.onBuffering()
                Player.STATE_READY -> {
                    listener.onReady(exo.isCurrentMediaItemLive, exo.isCurrentMediaItemSeekable)
                    finishSeek()
                }
                Player.STATE_ENDED -> {
                    finishSeek()
                    listener.onEnded()
                }
                Player.STATE_IDLE -> Unit
            }
        }

        private fun finishSeek() {
            if (!isSeekPending) return
            isSeekPending = false
            listener.onSeekCompleted()
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) = listener.onIsPlayingChanged(isPlaying)

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) = listener.onPlayWhenReadyChanged(
            playWhenReady,
            when (reason) {
                Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY -> PlayWhenReadyReason.AudioOutputLost
                Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS -> PlayWhenReadyReason.Interruption
                else -> PlayWhenReadyReason.Request
            },
        )

        override fun onMediaItemTransition(mediaItem: androidx.media3.common.MediaItem?, reason: Int) {
            if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT) listener.onLooped()
        }

        override fun onVideoSizeChanged(videoSize: ExoVideoSize) {
            if (videoSize.width == 0 || videoSize.height == 0) return
            isSizeFromDecoder = true
            listener.onVideoSize(
                VideoSize((videoSize.width * videoSize.pixelWidthHeightRatio).roundToInt(), videoSize.height),
            )
        }

        override fun onRenderedFirstFrame() = listener.onFirstFrame()

        override fun onCues(cueGroup: CueGroup) =
            listener.onCues(cueGroup.cues.mapNotNull { it.text?.toString() })

        override fun onTracksChanged(tracks: ExoTracks) {
            if (tracks.isEmpty) return
            val isPlayable = tracks.groups.any {
                (it.type == C.TRACK_TYPE_VIDEO || it.type == C.TRACK_TYPE_AUDIO) && it.isSupported(/* allowExceedsCapabilities = */ true)
            }
            if (isPlayable) {
                listener.onTracks(readTracks(tracks))
            } else {
                val formats = tracks.groups.map { it.getTrackFormat(0).sampleMimeType }
                unload()
                listener.onError(PlayerError(PlayerErrorCode.Decoder, "This device cannot play $formats"))
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            isSeekPending = false
            if (error.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW) {
                // The stream moved on while playback was paused. Continue from the live edge.
                exo.seekToDefaultPosition()
                exo.prepare()
            } else {
                listener.onError(error.toPlayerError())
            }
        }
    }

    private inner class DetailsListener : AnalyticsListener {

        /** Without a view there is no decoder to report a size, so take it from the stream. */
        override fun onVideoInputFormatChanged(
            eventTime: AnalyticsListener.EventTime,
            format: Format,
            decoderReuseEvaluation: DecoderReuseEvaluation?,
        ) {
            if (isSizeFromDecoder || format.width <= 0 || format.height <= 0) return
            val width = (format.width * format.pixelWidthHeightRatio).roundToInt()
            val isSideways = format.rotationDegrees == 90 || format.rotationDegrees == 270
            listener.onVideoSize(if (isSideways) VideoSize(format.height, width) else VideoSize(width, format.height))
        }

        override fun onBandwidthEstimate(
            eventTime: AnalyticsListener.EventTime,
            totalLoadTimeMs: Int,
            totalBytesLoaded: Long,
            bitrateEstimate: Long,
        ) = listener.onBandwidth(bitrateEstimate)
    }

    private fun readTracks(tracks: ExoTracks): EngineTracks {
        val refs = mutableMapOf<String, Pair<ExoTracks.Group, List<Int>>>()
        val video = mutableListOf<VideoTrack>()
        val audio = mutableListOf<AudioTrack>()
        val audioNames = mutableListOf<List<String>>()
        val subtitles = mutableListOf<SubtitleTrack>()
        val subtitleNames = mutableListOf<List<String>>()
        var selectedAudio: String? = null

        tracks.groups.forEachIndexed { groupIndex, group ->
            val supported = group.playableTracks()
            if (supported.isEmpty()) return@forEachIndexed
            when (group.type) {
                C.TRACK_TYPE_VIDEO -> supported.forEach { index ->
                    val format = group.getTrackFormat(index)
                    val id = "video:$groupIndex:$index"
                    refs[id] = group to listOf(index)
                    video += VideoTrack(
                        id = id,
                        width = format.width.orNull(),
                        height = format.height.orNull(),
                        bitrate = format.bitrate.orNull(),
                        frameRate = format.frameRate.takeIf { it > 0 },
                    )
                }

                // Tracks in one audio group are the same sound at different bitrates.
                C.TRACK_TYPE_AUDIO -> {
                    val format = group.getTrackFormat(supported.first())
                    val id = "audio:$groupIndex"
                    refs[id] = group to supported
                    if (group.isSelected) selectedAudio = id
                    audioNames += format.names("Audio ${audio.size + 1}")
                    audio += AudioTrack(id, format.language, audioNames.last().first())
                }

                C.TRACK_TYPE_TEXT -> supported.forEach { index ->
                    val format = group.getTrackFormat(index)
                    if (format.isImageSubtitle) return@forEach
                    val id = "text:$groupIndex:$index"
                    refs[id] = group to listOf(index)
                    subtitleNames += format.names("Subtitle ${subtitles.size + 1}")
                    subtitles += SubtitleTrack(id, format.language, subtitleNames.last().first())
                }
            }
        }
        trackGroups = refs
        return EngineTracks(
            video = video.sortedByDescending { it.height ?: 0 },
            audio = audio.zip(distinctNames(audioNames)) { track, name -> track.copy(label = name) },
            subtitles = subtitles.zip(distinctNames(subtitleNames)) { track, name -> track.copy(label = name) },
            selectedAudioId = selectedAudio,
        )
    }

    /**
     * The tracks that the phone can play. Some videos are more than it promises, for example 60 frames per second in 4K.
     * They often play anyway, so ExoPlayer tries them when there is nothing else.
     */
    private fun ExoTracks.Group.playableTracks(): List<Int> {
        val tracks = 0 until length
        return tracks.filter(::isTrackSupported).ifEmpty { tracks.filter { isTrackSupported(it, true) } }
    }

    private fun Int.orNull(): Int? = takeIf { it != Format.NO_VALUE && it > 0 }

    /** What a track can be called, the best name first. */
    private fun Format.names(fallback: String): List<String> {
        val title = label?.takeIf { it.isNotBlank() }
        val tag = language?.takeIf { it.isNotBlank() && it != C.LANGUAGE_UNDETERMINED } ?: return listOfNotNull(title, fallback)
        val language = Locale.forLanguageTag(tag).displayName.ifBlank { tag }
        val channels = when (channelCount) {
            1 -> "Mono"
            2 -> "Stereo"
            6 -> "5.1"
            8 -> "7.1"
            else -> null
        }
        return listOfNotNull(title, language, channels?.let { "$language $it" })
    }

    /** These subtitles are pictures, so they have no text to show. */
    private val Format.isImageSubtitle: Boolean
        get() = listOf(sampleMimeType, codecs).any {
            it == MimeTypes.APPLICATION_PGS || it == MimeTypes.APPLICATION_VOBSUB || it == MimeTypes.APPLICATION_DVBSUBS
        }
}

/** Uses the decoders of kinelark-ffmpeg-android when the app contains that module. */
private fun renderersFactory(context: Context): DefaultRenderersFactory {
    val factory = try {
        Class.forName("io.github.saifullah.nurani.kinelark.ffmpeg.FfmpegRenderersFactory")
            .getConstructor(Context::class.java).newInstance(context) as DefaultRenderersFactory
    } catch (_: ClassNotFoundException) {
        DefaultRenderersFactory(context)
    }
    return factory.setEnableDecoderFallback(true)
}
