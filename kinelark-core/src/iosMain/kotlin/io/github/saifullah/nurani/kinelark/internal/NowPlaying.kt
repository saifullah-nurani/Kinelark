@file:OptIn(ExperimentalForeignApi::class)

package io.github.saifullah.nurani.kinelark.internal

import io.github.saifullah.nurani.kinelark.VideoSource
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import platform.AVFoundation.rate
import platform.MediaPlayer.MPChangePlaybackPositionCommandEvent
import platform.MediaPlayer.MPMediaItemArtwork
import platform.MediaPlayer.MPMediaItemPropertyArtist
import platform.MediaPlayer.MPMediaItemPropertyArtwork
import platform.MediaPlayer.MPMediaItemPropertyPlaybackDuration
import platform.MediaPlayer.MPMediaItemPropertyTitle
import platform.MediaPlayer.MPNowPlayingInfoCenter
import platform.MediaPlayer.MPNowPlayingInfoPropertyElapsedPlaybackTime
import platform.MediaPlayer.MPNowPlayingInfoPropertyIsLiveStream
import platform.MediaPlayer.MPNowPlayingInfoPropertyPlaybackRate
import platform.MediaPlayer.MPRemoteCommand
import platform.MediaPlayer.MPRemoteCommandCenter
import platform.MediaPlayer.MPRemoteCommandEvent
import platform.MediaPlayer.MPRemoteCommandHandlerStatusSuccess
import platform.UIKit.UIImage
import kotlin.math.roundToLong

/** Shows the video on the lock screen and in Control Center, and answers the buttons there. */
internal class NowPlaying(private val owner: AvEngine) {

    var listener: EngineListener? = null
    private val scope = MainScope()
    private var artworkJob: Job? = null
    private val info = mutableMapOf<Any?, Any?>()
    private val targets = mutableListOf<Pair<MPRemoteCommand, Any>>()
    private var hasNext = false
    private var hasPrevious = false

    fun show(source: VideoSource) {
        artworkJob?.cancel()
        info.clear()
        source.metadata.title?.let { info[MPMediaItemPropertyTitle] = it }
        source.metadata.artist?.let { info[MPMediaItemPropertyArtist] = it }
        publish()
        val artwork = source.metadata.artworkUri ?: return
        artworkJob = scope.launch {
            try {
                val image = UIImage(data = fetch(artwork, emptyMap()).toNSData())
                info[MPMediaItemPropertyArtwork] = MPMediaItemArtwork(boundsSize = image.size) { image }
                publish()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // The artwork is decoration. Playback goes on without it.
            }
        }
    }

    fun update(positionMs: Long, durationMs: Long, rate: Float, isLive: Boolean) {
        if (rate > 0f) becomeActive()
        info[MPNowPlayingInfoPropertyElapsedPlaybackTime] = positionMs / 1000.0
        info[MPNowPlayingInfoPropertyPlaybackRate] = rate.toDouble()
        info[MPNowPlayingInfoPropertyIsLiveStream] = isLive
        if (!isLive) info[MPMediaItemPropertyPlaybackDuration] = durationMs / 1000.0
        publish()
    }

    fun setNavigation(hasNext: Boolean, hasPrevious: Boolean) {
        this.hasNext = hasNext
        this.hasPrevious = hasPrevious
        if (active !== this) return
        val center = MPRemoteCommandCenter.sharedCommandCenter()
        center.nextTrackCommand.enabled = hasNext
        center.previousTrackCommand.enabled = hasPrevious
    }

    fun clear() {
        artworkJob?.cancel()
        info.clear()
        if (active !== this) return
        active = null
        removeTargets()
        MPNowPlayingInfoCenter.defaultCenter().nowPlayingInfo = null
    }

    fun release() {
        clear()
        scope.cancel()
    }

    /** The system shows one video at a time: the one that started last. */
    private fun becomeActive() {
        if (active === this) return
        active?.removeTargets()
        active = this
        val center = MPRemoteCommandCenter.sharedCommandCenter()
        on(center.playCommand) { listener?.onPlayRequested() }
        on(center.pauseCommand) { listener?.onPauseRequested() }
        on(center.togglePlayPauseCommand) {
            if (owner.player.rate == 0f) listener?.onPlayRequested() else listener?.onPauseRequested()
        }
        on(center.nextTrackCommand) { listener?.onNextRequested() }
        on(center.previousTrackCommand) { listener?.onPreviousRequested() }
        on(center.changePlaybackPositionCommand) { event ->
            val seconds = (event as? MPChangePlaybackPositionCommandEvent)?.positionTime ?: return@on
            listener?.onSeekRequested((seconds * 1000).roundToLong())
        }
        setNavigation(hasNext, hasPrevious)
    }

    private fun on(command: MPRemoteCommand, action: (MPRemoteCommandEvent?) -> Unit) {
        val target = command.addTargetWithHandler { event ->
            onMain { action(event) }
            MPRemoteCommandHandlerStatusSuccess
        }
        targets += command to target
    }

    private fun removeTargets() {
        targets.forEach { (command, target) -> command.removeTarget(target) }
        targets.clear()
    }

    private fun publish() {
        if (active === this) MPNowPlayingInfoCenter.defaultCenter().nowPlayingInfo = info.toMap()
    }

    private companion object {
        var active: NowPlaying? = null
    }
}
