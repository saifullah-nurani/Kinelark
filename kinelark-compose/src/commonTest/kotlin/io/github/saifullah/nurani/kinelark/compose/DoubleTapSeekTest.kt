package io.github.saifullah.nurani.kinelark.compose

import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import io.github.saifullah.nurani.kinelark.compose.internal.sideOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class DoubleTapSeekTest {

    private fun ComposeUiTest.tap(x: Float) {
        onNodeWithTag("area").performTouchInput { down(percentOffset(x, 0.5f)); up() }
        mainClock.advanceTimeBy(100)
    }

    @Test
    fun sides() {
        assertEquals(listOf(-1, -1, 0, 0, 1, 1), listOf(0f, 39f, 41f, 59f, 61f, 99f).map { sideOf(it, 100, 0.2f) })
        assertEquals(listOf(-1, 1), listOf(49f, 50f).map { sideOf(it, 100, 0f) })
        assertEquals(listOf(0, 0), listOf(1f, 99f).map { sideOf(it, 100, 5f) })
        assertEquals(0, sideOf(0f, 0, 0.2f))
    }

    @Test
    fun worksOnItsOwn() = runComposeUiTest {
        val player = FakePlayer()
        val jumps = mutableListOf<SeekJump>()
        var taps = 0
        mainClock.autoAdvance = false
        setContent {
            DoubleTapSeek(
                player, Modifier.size(400.dp, 200.dp).testTag("area"),
                stepMs = 5_000,
                onTap = { taps++ },
                onSeek = { jumps += it },
                feedback = { BasicText("${it.count} jumps, ${it.offsetMs} ms") },
            )
        }
        repeat(3) { tap(0.9f) }
        assertEquals(listOf("seekBy 5000", "seekBy 5000"), player.calls)
        assertEquals(listOf(5_000L, 10_000L), jumps.map { it.offsetMs })
        assertTrue(jumps.all { it.isForward })
        onNodeWithText("2 jumps, 10000 ms").assertExists()
        assertEquals(0, taps)

        repeat(2) { tap(0.1f) }
        assertEquals("seekBy -5000", player.calls.last())
        assertFalse(jumps.last().isForward)
        mainClock.advanceTimeBy(1_500)
        onAllNodesWithText("1 jumps, -5000 ms").assertCountEquals(0)

        tap(0.1f)
        mainClock.advanceTimeBy(500)
        assertEquals(1, taps)
        assertEquals(3, player.calls.size)
    }

    @Test
    fun tapsOnBothSidesAreNoJump() = runComposeUiTest {
        val player = FakePlayer()
        var taps = 0
        mainClock.autoAdvance = false
        setContent { DoubleTapSeek(player, Modifier.size(400.dp, 200.dp).testTag("area"), onTap = { taps++ }) }
        tap(0.1f)
        tap(0.9f)
        assertEquals(emptyList(), player.calls)
        assertEquals(2, taps)
    }

    /** Forward stays on the right, like the seek bar. */
    @Test
    fun rightToLeftKeepsTheSides() = runComposeUiTest {
        val player = FakePlayer()
        mainClock.autoAdvance = false
        setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                DoubleTapSeek(player, Modifier.size(400.dp, 200.dp).testTag("area"))
            }
        }
        repeat(2) { tap(0.9f) }
        assertEquals(listOf("seekBy 10000"), player.calls)
        assertTrue(onNodeWithText("+10 s").getUnclippedBoundsInRoot().left > 200.dp)
    }
}
