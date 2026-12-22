package io.github.saifullah.nurani.kinelark

/**
 * One video to play.
 *
 * @property uri Where the video is. `https://` and `http://` URLs, `file://` URLs and absolute file
 * paths work on both platforms. Android also accepts `content://`, `asset:///` and
 * `android.resource://` URIs.
 * @property type The streaming format. [SourceType.Auto] looks at the file extension; set the type
 * yourself when the URL has none.
 * @property headers HTTP headers sent with every request for this video, for example `Authorization`.
 * @property subtitles Subtitle files (WebVTT or SRT) that are not part of the stream.
 * @property drm How to get a licence for protected content, or null for clear content.
 * @property metadata Title and artwork for the lock screen and the media notification.
 * @property startPositionMs Where playback starts, in milliseconds.
 */
public data class VideoSource(
    val uri: String,
    val type: SourceType = SourceType.Auto,
    val headers: Map<String, String> = emptyMap(),
    val subtitles: List<SubtitleSource> = emptyList(),
    val drm: DrmConfig? = null,
    val metadata: VideoMetadata = VideoMetadata(),
    val startPositionMs: Long = 0L,
)

/** The streaming format of a [VideoSource]. */
public enum class SourceType {
    /** Decide from the file extension: `.m3u8` is HLS, `.mpd` is DASH, anything else is a plain file. */
    Auto,

    /** A plain media file such as MP4. */
    Progressive,

    /** HTTP Live Streaming. */
    Hls,

    /** MPEG-DASH. Android only: iOS has no DASH support and reports [PlayerErrorCode.UnsupportedSource]. */
    Dash,
}

/** Title and artwork shown by the system while the video plays in the background. */
public data class VideoMetadata(
    val title: String? = null,
    val artist: String? = null,
    val artworkUri: String? = null,
)

/**
 * A subtitle file that sits next to the video.
 *
 * @property uri Address of the file. The same schemes as [VideoSource.uri] work.
 * @property language BCP 47 language tag, for example `en` or `hi`.
 * @property label Name shown to the viewer. Falls back to [language].
 * @property isDefault Show this subtitle as soon as the video loads.
 */
public data class SubtitleSource(
    val uri: String,
    val language: String? = null,
    val label: String? = null,
    val isDefault: Boolean = false,
)

/** How to unlock protected content. */
public sealed interface DrmConfig {

    /** Google Widevine. Android only. */
    public data class Widevine(
        val licenseUrl: String,
        val headers: Map<String, String> = emptyMap(),
        /** Set to true when the stream changes keys while it plays. */
        val multiSession: Boolean = false,
    ) : DrmConfig

    /** W3C ClearKey, meant for testing. Android only. */
    public data class ClearKey(
        val licenseUrl: String,
        val headers: Map<String, String> = emptyMap(),
    ) : DrmConfig

    /**
     * Apple FairPlay Streaming. iOS devices only; the iOS Simulator cannot play FairPlay content.
     *
     * @property certificateUrl Where to download the application certificate.
     * @property licenseUrl The key server. It receives the raw request (SPC) as a POST body and must
     * answer with the raw key (CKC). Servers that wrap these need [requestLicense].
     * @property headers HTTP headers for the certificate and licence requests.
     * @property contentId The asset id used in the key request. By default it is the part of the
     * stream's `skd://` key URL after the scheme.
     * @property requestLicense Replaces the default POST. Receives the SPC and the content id, and
     * returns the CKC.
     */
    public class FairPlay(
        public val certificateUrl: String,
        public val licenseUrl: String,
        public val headers: Map<String, String> = emptyMap(),
        public val contentId: String? = null,
        public val requestLicense: (suspend (spc: ByteArray, contentId: String) -> ByteArray)? = null,
    ) : DrmConfig
}

/** Resolves [SourceType.Auto] from the address. Query strings and fragments are ignored. */
internal fun VideoSource.resolvedType(): SourceType {
    if (type != SourceType.Auto) return type
    val path = uri.substringBefore('#').substringBefore('?').lowercase()
    return when {
        path.endsWith(".m3u8") -> SourceType.Hls
        path.endsWith(".mpd") -> SourceType.Dash
        else -> SourceType.Progressive
    }
}
