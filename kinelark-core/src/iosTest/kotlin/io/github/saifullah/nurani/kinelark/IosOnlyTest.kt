package io.github.saifullah.nurani.kinelark

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals

/** Things that iOS cannot do must fail with a clear error. */
class IosOnlyTest {

    private fun errorOf(source: VideoSource): PlayerErrorCode? {
        var code: PlayerErrorCode? = null
        runOnPlayerThread {
            val player = KinelarkPlayer()
            player.setSource(source)
            code = withTimeout(10_000) { player.state.first { it.status == PlaybackStatus.Failed } }.error?.code
            player.release()
        }
        return code
    }

    @Test
    fun dashIsRefused() = assertEquals(PlayerErrorCode.UnsupportedSource, errorOf(VideoSource("https://example.com/a.mpd")))

    @Test
    fun widevineIsRefused() = assertEquals(
        PlayerErrorCode.Drm,
        errorOf(VideoSource("https://example.com/a.m3u8", drm = DrmConfig.Widevine("https://example.com/license"))),
    )

    @Test
    fun fairPlayIsRefusedInTheSimulator() = assertEquals(
        PlayerErrorCode.Drm,
        errorOf(VideoSource("https://example.com/a.m3u8", drm = DrmConfig.FairPlay("https://example.com/c", "https://example.com/l"))),
    )
}
