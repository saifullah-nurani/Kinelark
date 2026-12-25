package io.github.saifullah.nurani.kinelark.compose.internal

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import kotlin.math.PI
import kotlin.math.sin

/** The side of a tap: -1 for left, 1 for right, 0 for the [deadZone] in the middle. */
internal fun sideOf(x: Float, width: Int, deadZone: Float): Int {
    val half = deadZone.coerceIn(0f, 1f) / 2
    val place = if (width > 0) x / width else 0.5f
    return when {
        place < 0.5f - half -> -1
        place >= 0.5f + half -> 1
        else -> 0
    }
}

/**
 * Tells single taps from jumps.
 *
 * @param activeSide The side of the jump that is still shown, or 0. One more tap there jumps again.
 * @param onSeek Gets -1 for the left side and 1 for the right side.
 */
internal suspend fun PointerInputScope.detectSeekTaps(
    deadZone: Float,
    canSeek: () -> Boolean,
    activeSide: () -> Int,
    onTap: () -> Unit,
    onSeek: (side: Int, position: Offset) -> Unit,
) = awaitEachGesture {
    awaitFirstDown()
    val first = waitForUpOrCancellation() ?: return@awaitEachGesture
    first.consume()
    val side = sideOf(first.position.x, size.width, deadZone)
    when {
        // Without a double tap there is nothing to wait for.
        side == 0 || !canSeek() -> onTap()
        side == activeSide() -> onSeek(side, first.position)
        else -> {
            val second = withTimeoutOrNull(viewConfiguration.doubleTapTimeoutMillis) { awaitFirstDown() }
            if (second == null) {
                onTap()
                return@awaitEachGesture
            }
            val up = waitForUpOrCancellation() ?: return@awaitEachGesture
            up.consume()
            // Two quick taps on different sides are two taps, not a jump.
            if (sideOf(up.position.x, size.width, deadZone) == side) {
                onSeek(side, up.position)
            } else {
                onTap()
                onTap()
            }
        }
    }
}

/** One side of the video with a curved inner edge. The same in every reading direction. */
internal enum class SideShape : Shape {
    Left,
    Right;

    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val left = if (this == Left) -size.width else 0f
        val oval = Rect(left, -size.height * 0.2f, left + size.width * 2, size.height * 1.2f)
        return Outline.Generic(Path().apply { addOval(oval) })
    }
}

/** Three triangles that light up one after the other in the direction of the jump. */
internal fun DrawScope.drawArrows(color: Color, isForward: Boolean, progress: Float) {
    val gap = size.width * 0.06f
    val width = (size.width - 2 * gap) / 3
    val arrow = Path()
    for (i in 0..2) {
        val lit = sin(PI.toFloat() * ((progress - i * 0.2f) / 0.6f).coerceIn(0f, 1f))
        val base = i * (width + gap)
        fun x(value: Float) = if (isForward) value else size.width - value
        arrow.rewind()
        arrow.moveTo(x(base), 0f)
        arrow.lineTo(x(base + width), size.height / 2)
        arrow.lineTo(x(base), size.height)
        arrow.close()
        drawPath(arrow, color, alpha = 0.4f + 0.6f * lit)
    }
}
