@file:OptIn(ExperimentalForeignApi::class)

package io.github.saifullah.nurani.kinelark

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.useContents
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeout
import platform.CoreGraphics.CGRectMake
import platform.UIKit.UIColor
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class KinelarkVideoViewTest {

    private val KinelarkVideoView.hidesPlaceholder: Boolean
        get() = !cover.hidden && cover.backgroundColor == UIColor.blackColor

    /** iOS adds a layer with its placeholder. */
    private fun KinelarkVideoView.pictureLeaves() {
        setNeedsLayout()
        layoutIfNeeded()
    }

    private fun withView(test: (KinelarkVideoView) -> Unit) = runOnPlayerThread {
        val view = KinelarkVideoView()
        view.setFrame(CGRectMake(0.0, 0.0, 320.0, 180.0))
        view.layoutIfNeeded()
        test(view)
        view.dispose()
    }

    @Test
    fun hidesThePlaceholderOfIosOnlyWhileThePictureIsAway() = withView { view ->
        view.showsPictureInPicturePlaceholder = false
        assertTrue(view.cover.hidden)

        view.onPictureInPictureChanged(true)
        assertFalse(view.hidesPlaceholder, "The picture is still in the view")
        view.pictureLeaves()
        assertTrue(view.hidesPlaceholder)
        assertEquals(320.0, view.cover.frame.useContents { size.width })

        view.onPictureInPictureChanged(false)
        assertTrue(view.cover.hidden)
    }

    @Test
    fun leavesThePlaceholderOfIosAloneByDefault() = withView { view ->
        view.onPictureInPictureChanged(true)
        view.pictureLeaves()
        assertFalse(view.hidesPlaceholder)
        view.showsPictureInPicturePlaceholder = false
        assertTrue(view.hidesPlaceholder)
        view.showsPictureInPicturePlaceholder = true
        assertFalse(view.hidesPlaceholder)
    }

    /** The layer shows the beginning of the video first. A poster must stay until the start position. */
    @Test
    fun aFrameBeforeTheStartPositionDoesNotCount() = runOnPlayerThread {
        val player = KinelarkPlayer()
        player.setSource(VideoSource(testMediaPath("basic.mp4"), startPositionMs = 3_000))
        player.avEngine!!.onFirstFrame()
        assertFalse(player.state.value.hasRenderedFirstFrame)
        withTimeout(10_000) { player.state.first { it.hasRenderedFirstFrame } }
        assertEquals(3_000, player.currentPositionMs)
        player.release()
    }
}
