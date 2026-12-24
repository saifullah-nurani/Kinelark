package io.github.saifullah.nurani.kinelark.compose.internal

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color

private val RestingHeights = listOf(0.35f, 0.6f, 0.45f)

/** Three bars that move while the item plays and rest while it is paused. Only drawing, no recomposition. */
@Composable
internal fun PlayingBars(isPlaying: Boolean, color: Color, modifier: Modifier) {
    if (!isPlaying) {
        Bars(color, modifier) { RestingHeights[it] }
        return
    }
    val transition = rememberInfiniteTransition(label = "bars")
    val heights = List(RestingHeights.size) { index ->
        // Different lengths, so the bars never move together.
        val move = tween<Float>(durationMillis = 380 + index * 130, easing = FastOutSlowInEasing)
        transition.animateFloat(0.3f, 1f, infiniteRepeatable(move, RepeatMode.Reverse), label = "bar")
    }
    Bars(color, modifier) { heights[it].value }
}

/** @param heightOf From 0 to 1. Only called while drawing. */
@Composable
private fun Bars(color: Color, modifier: Modifier, heightOf: (index: Int) -> Float) = Canvas(modifier) {
    val width = size.width / 5
    for (index in RestingHeights.indices) {
        val height = size.height * heightOf(index)
        drawRoundRect(color, Offset(index * 2 * width, size.height - height), Size(width, height), CornerRadius(width / 2))
    }
}
