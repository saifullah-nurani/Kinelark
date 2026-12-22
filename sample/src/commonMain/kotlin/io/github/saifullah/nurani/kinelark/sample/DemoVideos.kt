package io.github.saifullah.nurani.kinelark.sample

import io.github.saifullah.nurani.kinelark.DrmConfig
import io.github.saifullah.nurani.kinelark.VideoMetadata
import io.github.saifullah.nurani.kinelark.VideoSource

class DemoVideo(val note: String, val source: VideoSource)

private fun demo(title: String, note: String, uri: String, drm: DrmConfig? = null) =
    DemoVideo(note, VideoSource(uri, drm = drm, metadata = VideoMetadata(title = title, artist = "Kinelark sample")))

const val SINTEL = "https://media.w3.org/2010/05/sintel/trailer.mp4"
const val BUNNY = "https://storage.googleapis.com/exoplayer-test-media-0/BigBuckBunny_320x180.mp4"
const val BIPBOP = "https://devstreaming-cdn.apple.com/videos/streaming/examples/bipbop_16x9/bipbop_16x9_variant.m3u8"

/** Public test streams. DASH and Widevine fail on iOS on purpose, to show the error. */
val demoVideos = listOf(
    demo("Sintel trailer", "MP4", SINTEL),
    demo("Tracks and subtitles", "HLS with several qualities, audio and subtitle tracks", BIPBOP),
    demo("Big Buck Bunny", "MP4, ten minutes", BUNNY),
    demo("Live stream", "HLS live", "https://demo.unified-streaming.com/k8s/live/stable/live.isml/.m3u8"),
    demo("Tears of Steel", "DASH, Android only", "https://storage.googleapis.com/wvmedia/clear/h264/tears/tears.mpd"),
    demo(
        "Tears of Steel, protected",
        "DASH with Widevine, Android only",
        "https://storage.googleapis.com/wvmedia/cenc/h264/tears/tears.mpd",
        DrmConfig.Widevine("https://proxy.uat.widevine.com/proxy?video_id=2015_tears&provider=widevine_test"),
    ),
    demo("Broken link", "Shows the error message", "https://media.w3.org/2010/05/sintel/missing.mp4"),
)
