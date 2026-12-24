package io.github.saifullah.nurani.kinelark

import android.net.Uri
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import java.io.File
import java.util.Locale

class AndroidOnlyTest {

    private fun KinelarkPlayer.status() = state.value.status

    @Test
    fun playsDash() = runOnPlayerThread {
        val server = TestServer()
        val player = KinelarkPlayer()
        player.setSource(VideoSource("${server.url}/media/dash/manifest.mpd"))
        player.play()
        withTimeout(15_000) { player.state.first { it.isPlaying && it.tracks.video.size == 2 } }
        assertEquals(listOf("360p", "180p"), player.state.value.tracks.video.map { it.label })
        player.setQuality(VideoQuality.Fixed(player.state.value.tracks.video.last().id))
        player.seekTo(4_500)
        withTimeout(15_000) { player.state.first { it.videoSize == VideoSize(320, 180) } }
        withTimeout(15_000) { player.state.first { it.status == PlaybackStatus.Ended } }
        player.release()
        server.close()
    }

    @Test
    fun hlsPlaysFromTheCacheExceptItsPlaylists() = runOnPlayerThread {
        val server = TestServer()
        val player = KinelarkPlayer(PlayerConfig(cache = CacheConfig()))
        KinelarkCache.clear()
        repeat(2) { round ->
            server.clearLog()
            player.setQuality(VideoQuality.Limit(maxHeight = 200))
            player.setSource(VideoSource("${server.url}/media/hls/master.m3u8"))
            player.play()
            withTimeout(20_000) { player.state.first { it.status == PlaybackStatus.Ready } }
            withTimeout(20_000) { player.state.first { it.status == PlaybackStatus.Ended } }
            val paths = server.requests.map { it.path }
            assertTrue(paths.any { it.endsWith("master.m3u8") })
            assertEquals(round == 0, paths.any { it.endsWith(".ts") }, "round $round: $paths")
        }
        player.release()
        server.close()
    }

    @Test
    fun playsFileUris() = runOnPlayerThread {
        val player = KinelarkPlayer()
        player.setSource(VideoSource(Uri.fromFile(File(testMediaPath("silent.mp4"))).toString()))
        player.play()
        withTimeout(15_000) { player.state.first { it.status == PlaybackStatus.Ended } }
        player.release()
    }

    @Test
    fun playsWhatIsMoreThanThePhonePromises() = runOnPlayerThread {
        val player = KinelarkPlayer()
        player.setSource(VideoSource(testMediaPath("fast.mp4")))
        player.play()
        withTimeout(15_000) { player.state.first { it.status == PlaybackStatus.Ended || it.status == PlaybackStatus.Failed } }
        assertEquals(null, player.state.value.error)
        assertEquals(listOf("180p"), player.state.value.tracks.video.map { it.label })
        player.release()
    }

    @Test
    fun playsOrSaysThatTheDecoderIsTheProblem() = runOnPlayerThread {
        val player = KinelarkPlayer()
        player.setSource(VideoSource(testMediaPath("tenbit.mp4")))
        player.play()
        val end = withTimeout(15_000) { player.state.first { it.status == PlaybackStatus.Ended || it.status == PlaybackStatus.Failed } }
        if (end.status == PlaybackStatus.Failed) assertEquals(PlayerErrorCode.Decoder, end.error?.code) else assertTrue(end.hasRenderedFirstFrame)
        player.release()
    }

    @Test
    fun languagesWithTheSameTitleCanBeToldApart() = runOnPlayerThread {
        val player = KinelarkPlayer()
        player.setSource(VideoSource(testMediaPath("titles.mkv")))
        val tracks = withTimeout(15_000) { player.state.first { it.tracks.audio.isNotEmpty() } }.tracks
        assertEquals(listOf("hi", "te").map { Locale.forLanguageTag(it).displayName }, tracks.audio.map { it.label })
        player.release()
    }

    @Test
    fun fairPlayIsRefused() = runOnPlayerThread {
        val player = KinelarkPlayer()
        player.setSource(VideoSource("https://example.com/a.m3u8", drm = DrmConfig.FairPlay("https://example.com/c", "https://example.com/l")))
        assertEquals(PlaybackStatus.Failed, player.status())
        assertEquals(PlayerErrorCode.Drm, player.state.value.error?.code)
        player.release()
    }

    @Test
    fun backgroundPlaybackWithoutTheServiceExplainsItself() = runOnPlayerThread {
        // The test app does not declare the service.
        val error = assertFailsWith<IllegalStateException> { KinelarkPlayer(PlayerConfig(playInBackground = true)) }
        assertTrue("AndroidManifest.xml" in error.message.orEmpty())
    }

    @Test
    fun contextComesFromStartup() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext
        assertEquals(context, Kinelark.applicationContext)
    }
}
