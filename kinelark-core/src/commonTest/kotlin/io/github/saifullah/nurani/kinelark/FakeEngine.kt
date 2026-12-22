package io.github.saifullah.nurani.kinelark

import io.github.saifullah.nurani.kinelark.internal.AppVisibility
import io.github.saifullah.nurani.kinelark.internal.EngineListener
import io.github.saifullah.nurani.kinelark.internal.PlayerEngine

/** Records what the player asks for and lets a test play the part of the platform. */
internal class FakeEngine : PlayerEngine {
    lateinit var listener: EngineListener
    val calls = mutableListOf<String>()
    val files = mutableMapOf<String, String>()

    override var positionMs = 0L
    override var bufferedMs = 0L
    override var durationMs = 0L
    override var isInPictureInPicture = false
    var loops = false
    var navigation = false to false

    override fun attach(listener: EngineListener) {
        this.listener = listener
    }

    override fun load(source: VideoSource, startPositionMs: Long, playWhenReady: Boolean) {
        positionMs = startPositionMs
        bufferedMs = 0
        durationMs = 0
        calls += "load ${source.uri} $startPositionMs $playWhenReady"
    }

    override fun unload() { calls += "unload" }
    override fun play() { calls += "play" }
    override fun pause() { calls += "pause" }
    override fun seekTo(positionMs: Long) { calls += "seek $positionMs" }
    override fun seekToLiveEdge() { calls += "live" }
    override fun setSpeed(speed: Float) { calls += "speed $speed" }
    override fun setVolume(volume: Float, muted: Boolean) { calls += "volume $volume $muted" }
    override fun setLooping(looping: Boolean) { loops = looping }
    override fun setQuality(quality: VideoQuality) { calls += "quality $quality" }
    override fun selectAudio(id: String) { calls += "audio $id" }
    override fun selectSubtitle(id: String?) { calls += "subtitle $id" }
    override fun setPlaylistNavigation(hasNext: Boolean, hasPrevious: Boolean) { navigation = hasNext to hasPrevious }
    override suspend fun readBytes(uri: String, headers: Map<String, String>): ByteArray =
        files[uri]?.encodeToByteArray() ?: error("404 $uri")
    override fun release() { calls += "release" }

    fun becomeReady(durationMs: Long = 60_000, isLive: Boolean = false, isSeekable: Boolean = true) {
        this.durationMs = durationMs
        listener.onReady(isLive, isSeekable)
    }

    fun finishSeek(positionMs: Long) {
        this.positionMs = positionMs
        listener.onReady(isLive = false, isSeekable = true)
        listener.onSeekCompleted()
    }

    fun loads(): List<String> = calls.filter { it.startsWith("load ") }.map { it.split(' ')[1] }
}

internal class FakeVisibility : AppVisibility {
    private var onChange: ((Boolean) -> Unit)? = null
    val isObserved get() = onChange != null

    override fun observe(onChange: (visible: Boolean) -> Unit): () -> Unit {
        this.onChange = onChange
        return { this.onChange = null }
    }

    fun set(visible: Boolean) = onChange?.invoke(visible) ?: Unit
}
