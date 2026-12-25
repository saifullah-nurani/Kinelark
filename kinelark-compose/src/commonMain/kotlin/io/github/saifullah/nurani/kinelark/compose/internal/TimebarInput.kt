package io.github.saifullah.nurani.kinelark.compose.internal

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.unit.Dp
import io.github.saifullah.nurani.kinelark.compose.TimebarState
import kotlin.math.abs

/** A finger that rests this long picks the position below it. */
private const val HOLD_MS = 200L

/**
 * Turns touches on the bar into positions. A tap seeks at once, a sideways drag seeks at its end.
 *
 * The bar may be part of a list. So it takes the touch only after the finger has clearly moved sideways, and
 * gives up when a parent starts to scroll.
 */
internal suspend fun PointerInputScope.detectScrubs(
    state: TimebarState,
    inset: Dp,
    durationMs: () -> Long,
    onScrub: (Long?) -> Unit,
    onSeek: (Long) -> Unit,
) = awaitEachGesture {
    val down = awaitFirstDown()
    if (durationMs() <= 0) return@awaitEachGesture
    // Otherwise a card around the video would react to the tap as well.
    down.consume()

    fun positionAt(x: Float): Long {
        val width = (size.width - 2 * inset.toPx()).coerceAtLeast(1f)
        return msAtFraction((x - inset.toPx()) / width, durationMs())
    }

    state.isPressed = true
    try {
        val end = awaitEnd(down, isScrubbing = { state.isScrubbing }) { x ->
            state.scrubTo(positionAt(x))
            onScrub(state.scrubPositionMs)
        }
        // First the seek and then the end of the drag. The other way round, the old position would flash up.
        if (end != null) onSeek(positionAt(end))
    } finally {
        val wasScrubbing = state.isScrubbing
        state.reset()
        if (wasScrubbing) onScrub(null)
    }
}

/** Where the finger was lifted, or null when the touch became something else. */
private suspend fun AwaitPointerEventScope.awaitEnd(
    down: PointerInputChange,
    isScrubbing: () -> Boolean,
    onScrub: (x: Float) -> Unit,
): Float? {
    val slop = viewConfiguration.touchSlop
    var isSideways = false
    var x = down.position.x
    var heldMs = 0L
    while (true) {
        val event = if (isScrubbing()) awaitPointerEvent() else withTimeoutOrNull(HOLD_MS - heldMs) { awaitPointerEvent() }
        if (event == null) {
            onScrub(x)
            continue
        }
        val change = event.changes.firstOrNull { it.id == down.id } ?: return null
        if (change.isConsumed) return null
        val moved = change.position - down.position
        x = change.position.x
        heldMs = change.uptimeMillis - down.uptimeMillis

        if (!change.pressed) {
            val isTap = abs(moved.x) <= slop && abs(moved.y) <= slop
            if (!isScrubbing() && !isTap) return null
            change.consume()
            return x
        }
        if (!isSideways && abs(moved.x) > slop && abs(moved.x) > abs(moved.y)) isSideways = true
        if (isSideways) {
            change.consume()
        } else {
            // Parents see the event after the bar. When one of them scrolls with it, the touch is theirs.
            awaitPointerEvent(PointerEventPass.Final)
            if (change.isConsumed) return null
        }
        if (isSideways || heldMs >= HOLD_MS || isScrubbing()) onScrub(x)
    }
}
