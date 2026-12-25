package io.github.saifullah.nurani.kinelark.sample

import io.github.saifullah.nurani.kinelark.Chapter
import io.github.saifullah.nurani.kinelark.DrmConfig
import io.github.saifullah.nurani.kinelark.SubtitleSource
import io.github.saifullah.nurani.kinelark.VideoMetadata
import io.github.saifullah.nurani.kinelark.VideoSource
import io.github.saifullah.nurani.kinelark.sample.resources.Res

const val SINTEL = "https://download.blender.org/durian/trailer/sintel_trailer-1080p.mp4"
const val STEEL = "https://download.blender.org/demo/movies/ToS/tears_of_steel_720p.mov"
const val BUNNY = "https://test-streams.mux.dev/x36xhzz/x36xhzz.m3u8"

private fun steelSubtitles(file: String, language: String, label: String) =
    SubtitleSource("https://download.blender.org/demo/movies/ToS/subtitles/TOS-$file.srt", language, label)

private const val BLENDER = "Blender Foundation · CC BY 3.0"

private fun video(
    title: String,
    by: String,
    poster: String,
    uri: String,
    drm: DrmConfig? = null,
    subtitles: List<SubtitleSource> = emptyList(),
    chapters: List<Chapter> = emptyList(),
) = VideoSource(
    uri = uri,
    subtitles = subtitles,
    drm = drm,
    metadata = VideoMetadata(title, artist = by, artworkUri = Res.getUri("files/posters/$poster.jpg")),
    chapters = chapters,
)

/** Free films and public test streams. DASH and Widevine fail on iOS on purpose, to show the error. */
val films: List<VideoSource> = listOf(
    video("Sintel, the trailer", BLENDER, "sintel", SINTEL),
    video(
        "Tears of Steel", BLENDER, "steel", STEEL,
        subtitles = listOf(
            steelSubtitles("en", "en", "English"),
            steelSubtitles("es", "es", "Español"),
            steelSubtitles("de", "de", "Deutsch"),
            steelSubtitles("fr-orig", "fr", "Français"),
            steelSubtitles("Indonesian", "id", "Bahasa Indonesia"),
        ),
        chapters = listOf(
            Chapter(0, "On the bridge"),
            Chapter(42_000, "Forty years later"),
            Chapter(191_000, "All systems go"),
            Chapter(292_000, "And action"),
            Chapter(428_000, "Out of time"),
            Chapter(538_000, "Memory overwrite complete"),
        ),
    ),
    video("Big Buck Bunny", BLENDER, "bunny", BUNNY),
    video(
        "Tracks and subtitles", "HLS test by Apple", "tracks",
        "https://devstreaming-cdn.apple.com/videos/streaming/examples/bipbop_16x9/bipbop_16x9_variant.m3u8",
    ),
    video("Live stream", "HLS test by Unified Streaming", "live", "https://demo.unified-streaming.com/k8s/live/stable/live.isml/.m3u8"),
    video("DASH", "Android only", "dash", "https://storage.googleapis.com/wvmedia/clear/h264/tears/tears.mpd"),
    video(
        "DASH with Widevine", "Android only", "protected",
        "https://storage.googleapis.com/wvmedia/cenc/h264/tears/tears.mpd",
        DrmConfig.Widevine("https://proxy.uat.widevine.com/proxy?video_id=2015_tears&provider=widevine_test"),
    ),
    video("Broken link", "Shows the error message", "broken", "https://media.w3.org/2010/05/sintel/missing.mp4"),
)

private fun song(title: String, cover: String, file: String) = VideoSource(
    uri = "https://archive.org/download/The_Open_Goldberg_Variations-11823/Kimiko_Ishizaka_-_$file.mp3",
    metadata = VideoMetadata(title, artist = "Kimiko Ishizaka", artworkUri = Res.getUri("files/covers/$cover.png")),
)

/** From the Open Goldberg Variations, a recording that everyone may use freely (CC0). */
val songs: List<VideoSource> = listOf(
    song("Aria", "aria", "01_-_Aria"),
    song("Variatio 1", "variatio-1", "02_-_Variatio_1_a_1_Clav"),
    song("Variatio 5", "variatio-5", "06_-_Variatio_5_a_1_ovvero_2_Clav"),
    song("Variatio 7", "variatio-7", "08_-_Variatio_7_a_1_ovvero_2_Clav"),
    song("Variatio 13", "variatio-13", "14_-_Variatio_13_a_2_Clav"),
    song("Variatio 19", "variatio-19", "20_-_Variatio_19_a_1_Clav"),
    song("Variatio 25", "variatio-25", "26_-_Variatio_25_a_2_Clav"),
    song("Variatio 30, Quodlibet", "quodlibet", "31_-_Variatio_30_a_1_Clav_Quodlibet"),
)
