package io.github.saifullah.nurani.kinelark.compose.internal

import io.github.saifullah.nurani.kinelark.ResizeMode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class MovingVideoTest {

    private var isDisposed = false
    private val video = MovingVideo(onDispose = { isDisposed = true })
    private val normal = VideoPlace(video)

    private fun assertIn(place: VideoPlace) = assertTrue(video.view.superview === place)

    @Test
    fun movesToFullscreenAndToTheNextNormalPlace() {
        assertIn(normal)
        val fullscreen = VideoPlace(video)
        assertIn(normal)
        video.moveTo(fullscreen)
        assertIn(fullscreen)
        normal.leave()

        video.goBack()
        assertIn(fullscreen)
        val next = VideoPlace(video)
        video.moveTo(next)
        fullscreen.leave()
        assertIn(next)
        assertFalse(isDisposed)
        next.leave()
        assertTrue(isDisposed)
    }

    @Test
    fun goesBackWhenFullscreenIsClosedEarly() {
        val fullscreen = VideoPlace(video)
        video.moveTo(fullscreen)
        video.goBack()
        assertIn(normal)
        fullscreen.leave()
        assertIn(normal)
        assertFalse(isDisposed)
    }

    @Test
    fun returnsWhenThePlaceWithTheViewIsRemoved() {
        val fullscreen = VideoPlace(video)
        video.moveTo(fullscreen)
        fullscreen.leave()
        assertIn(normal)
        assertFalse(isDisposed)
    }

    @Test
    fun usesTheSettingsOfThePlaceWhereItIs() {
        val fullscreen = VideoPlace(video)
        normal.settings = { it.resizeMode = ResizeMode.Fit }
        fullscreen.settings = { it.resizeMode = ResizeMode.Crop }
        assertEquals(ResizeMode.Fit, video.view.resizeMode)
        video.moveTo(fullscreen)
        assertEquals(ResizeMode.Crop, video.view.resizeMode)
        normal.settings = { it.resizeMode = ResizeMode.Stretch }
        assertEquals(ResizeMode.Crop, video.view.resizeMode)
    }
}
