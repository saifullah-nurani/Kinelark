package io.github.saifullah.nurani.kinelark

import androidx.compose.runtime.Immutable

/**
 * Settings that stay the same for the whole life of a [KinelarkPlayer].
 *
 * @property playInBackground Keep playing when the app leaves the screen, with controls on the lock
 * screen and in the notification area. Needs setup in the app: a service entry in the Android
 * manifest and the `audio` background mode on iOS. See the README. When false, playback pauses in
 * the background and resumes when the app comes back.
 * @property mixWithOthers Play along with sound from other apps instead of taking over the audio.
 * @property progressIntervalMs How often [KinelarkPlayer.progress] updates while playing.
 * @property preferredAudioLanguage Language tag of the audio track to pick when a video has several.
 * @property preferredSubtitleLanguage Language tag of the subtitle to show when a video has it.
 * @property buffer How much video to load ahead.
 * @property cache Keeps downloaded video on disk so replays use no network. Null turns it off.
 * @property contentType What the player plays, so the system can treat its sound the right way.
 */
@Immutable
public data class PlayerConfig(
    val playInBackground: Boolean = false,
    val mixWithOthers: Boolean = false,
    val progressIntervalMs: Long = 250L,
    val preferredAudioLanguage: String? = null,
    val preferredSubtitleLanguage: String? = null,
    val buffer: BufferConfig = BufferConfig(),
    val cache: CacheConfig? = null,
    val contentType: ContentType = ContentType.Movie,
) {
    init {
        require(progressIntervalMs > 0) { "progressIntervalMs must be positive, was $progressIntervalMs" }
    }
}

/** The kind of sound a player makes. */
public enum class ContentType {
    /** Films, clips and everything else with a picture. */
    Movie,

    /** Songs. */
    Music,

    /** Podcasts and audio books. Playback pauses for spoken directions instead of only getting quieter. */
    Speech,
}

/**
 * How much video to load ahead. iOS decides most of this itself and only uses [maxBufferMs].
 *
 * @property minBufferMs Start loading again when less than this is buffered.
 * @property maxBufferMs Stop loading when this much is buffered.
 * @property playbackBufferMs How much must be buffered before playback starts.
 * @property rebufferMs How much must be buffered before playback resumes after running dry.
 */
@Immutable
public data class BufferConfig(
    val minBufferMs: Int = 50_000,
    val maxBufferMs: Int = 50_000,
    val playbackBufferMs: Int = 1_000,
    val rebufferMs: Int = 2_000,
) {
    init {
        require(playbackBufferMs >= 0 && rebufferMs >= 0) { "Buffer sizes must not be negative" }
        require(minBufferMs >= playbackBufferMs && minBufferMs >= rebufferMs) {
            "minBufferMs ($minBufferMs) must be at least playbackBufferMs ($playbackBufferMs) and rebufferMs ($rebufferMs)"
        }
        require(maxBufferMs >= minBufferMs) { "maxBufferMs ($maxBufferMs) must be at least minBufferMs ($minBufferMs)" }
    }
}

/**
 * Disk cache settings. The cache is shared by every player in the app, and the first player that
 * turns it on decides its size.
 *
 * On Android it covers plain files, HLS and DASH. On iOS it covers plain files only.
 *
 * @property maxBytes The oldest videos are removed when the cache grows past this.
 */
@Immutable
public data class CacheConfig(val maxBytes: Long = 256L * 1024 * 1024) {
    init {
        require(maxBytes > 0) { "maxBytes must be positive, was $maxBytes" }
    }
}
