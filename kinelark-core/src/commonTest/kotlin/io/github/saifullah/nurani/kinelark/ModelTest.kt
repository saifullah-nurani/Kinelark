package io.github.saifullah.nurani.kinelark

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class ModelTest {

    @Test
    fun typeComesFromTheExtension() {
        fun type(uri: String) = VideoSource(uri).resolvedType()
        assertEquals(SourceType.Hls, type("https://a.b/master.M3U8?token=x.mpd"))
        assertEquals(SourceType.Dash, type("https://a.b/manifest.mpd#t=1"))
        assertEquals(SourceType.Progressive, type("https://a.b/video.mp4"))
        assertEquals(SourceType.Progressive, type("https://a.b/watch?file=x.m3u8"))
        assertEquals(SourceType.Hls, VideoSource("https://a.b/stream", SourceType.Hls).resolvedType())
    }

    @Test
    fun trackLabels() {
        assertEquals("720p", VideoTrack("1", 1280, 720, 1).label)
        assertEquals("720p", VideoTrack("1", 720, 1280, 1).label, "portrait")
        assertEquals("480p", VideoTrack("1", null, 480, 1).label)
        assertEquals("1500 kbps", VideoTrack("1", null, null, 1_500_000).label)
        assertEquals("1", VideoTrack("1", null, null, null).label)
    }

    @Test
    fun chapterAtAPosition() {
        // The order does not matter.
        val source = VideoSource("a.mp4", chapters = listOf(Chapter(60_000, "Two"), Chapter(5_000, "One")))
        assertEquals(null, source.chapterAt(4_999))
        assertEquals("One", source.chapterAt(5_000)?.title)
        assertEquals("One", source.chapterAt(59_999)?.title)
        assertEquals("Two", source.chapterAt(900_000)?.title)
        assertEquals(null, VideoSource("b.mp4").chapterAt(0))
    }

    @Test
    fun fractions() {
        assertEquals(0f, PlaybackProgress(500, 0, 0).fraction)
        assertEquals(0.5f, PlaybackProgress(500, 0, 1_000).fraction)
        assertEquals(1f, PlaybackProgress(1_500, 0, 1_000).fraction)
    }

    @Test
    fun badSettingsThrow() {
        assertFailsWith<IllegalArgumentException> { PlayerConfig(progressIntervalMs = 0) }
        assertFailsWith<IllegalArgumentException> { BufferConfig(minBufferMs = 100) }
        assertFailsWith<IllegalArgumentException> { BufferConfig(maxBufferMs = 100) }
        assertFailsWith<IllegalArgumentException> { CacheConfig(maxBytes = 0) }
    }
}
