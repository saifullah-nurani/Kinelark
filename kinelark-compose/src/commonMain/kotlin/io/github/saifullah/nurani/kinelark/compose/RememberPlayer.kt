package io.github.saifullah.nurani.kinelark.compose

import androidx.compose.runtime.Composable
import androidx.compose.runtime.RememberObserver
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import io.github.saifullah.nurani.kinelark.KinelarkPlayer
import io.github.saifullah.nurani.kinelark.PlayerConfig

/**
 * Creates a [KinelarkPlayer] that is released when it leaves the composition.
 *
 * ```kotlin
 * val player = rememberKinelarkPlayer {
 *     setSource(VideoSource("https://example.com/video.mp4"))
 *     play()
 * }
 * ```
 *
 * When Android recreates the activity, the new player continues where the old one was, as long as
 * [setup] sets the same playlist. To keep one player across screens, create it yourself with
 * `KinelarkPlayer()`, for example in a view model.
 *
 * @param setup Runs once on the new player.
 */
@Composable
public fun rememberKinelarkPlayer(
    config: PlayerConfig = PlayerConfig(),
    setup: KinelarkPlayer.() -> Unit = {},
): KinelarkPlayer {
    val saved = rememberSaveable(config, saver = SavedPlayback.Saver) { SavedPlayback() }
    return remember(config) {
        val player = KinelarkPlayer(config).apply(setup)
        saved.restoreTo(player)
        PlayerHolder(player)
    }.player
}

private class PlayerHolder(val player: KinelarkPlayer) : RememberObserver {
    override fun onRemembered() = Unit
    override fun onForgotten() = player.release()
    override fun onAbandoned() = player.release()
}

/** Remembers the place in the playlist while the activity is recreated. */
internal class SavedPlayback(private var place: Place? = null) {

    data class Place(val index: Int, val positionMs: Long, val playWhenReady: Boolean)

    private var player: KinelarkPlayer? = null

    fun restoreTo(player: KinelarkPlayer) {
        this.player = player
        val place = place ?: return
        this.place = null
        val state = player.state.value
        if (place.index !in state.playlist.indices) return
        if (place.index != state.currentIndex) player.skipTo(place.index)
        if (place.positionMs > 0) player.seekTo(place.positionMs)
        if (place.playWhenReady) player.play() else player.pause()
    }

    fun current(): Place? {
        val player = player ?: return place
        val state = player.state.value
        if (state.currentIndex < 0) return null
        return Place(state.currentIndex, if (state.isLive) 0 else player.currentPositionMs, state.playWhenReady)
    }

    companion object {
        val Saver: Saver<SavedPlayback, Any> = Saver(
            save = { saved -> saved.current()?.run { listOf(index, positionMs, playWhenReady) } },
            restore = { value ->
                val (index, positionMs, playWhenReady) = value as List<*>
                SavedPlayback(Place(index as Int, positionMs as Long, playWhenReady as Boolean))
            },
        )
    }
}
