package io.github.saifullah.nurani.kinelark.compose.internal

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.unit.dp
import io.github.saifullah.nurani.kinelark.PlaybackProgress
import io.github.saifullah.nurani.kinelark.compose.MarkerKind
import io.github.saifullah.nurani.kinelark.compose.ScrubberShape
import io.github.saifullah.nurani.kinelark.compose.TimebarColors
import io.github.saifullah.nurani.kinelark.compose.TimebarMarker
import io.github.saifullah.nurani.kinelark.compose.TimebarMetrics

// Pure helpers, kept apart so they can be tested without a screen.

internal fun msAtFraction(fraction: Float, durationMs: Long): Long =
    (fraction.coerceIn(0f, 1f) * durationMs.coerceAtLeast(0L).toDouble()).toLong()

internal fun fractionOf(ms: Long, durationMs: Long): Float =
    if (durationMs <= 0L) 0f else (ms.toDouble() / durationMs).toFloat().coerceIn(0f, 1f)

/** Chapter boundaries as fractions from 0 to 1, always starting at 0 and ending at 1. */
internal fun segmentFractions(chapterBreaks: List<Long>, durationMs: Long): List<Float> {
    if (durationMs <= 0L || chapterBreaks.isEmpty()) return listOf(0f, 1f)
    val inner = chapterBreaks.map { fractionOf(it, durationMs) }.filter { it > 0f && it < 1f }
    return (inner + 0f + 1f).distinct().sorted()
}

/** The chapter that contains [fraction], or -1 for a bar with only one part. */
internal fun segmentAt(segments: List<Float>, fraction: Float): Int =
    if (segments.size <= 2) -1 else segments.indexOfLast { it <= fraction }.coerceIn(0, segments.size - 2)

/** One press of an arrow key: a twentieth of the video, but at most ten seconds. */
internal fun keyStep(durationMs: Long): Long = (durationMs / 20).coerceIn(1L, 10_000L)

/** @param grownMs The chapter with this position is drawn higher, or null for none. */
internal fun DrawScope.drawTimebar(
    progress: PlaybackProgress,
    shownMs: Long,
    segments: List<Float>,
    markers: List<TimebarMarker>,
    colors: TimebarColors,
    metrics: TimebarMetrics,
    grownMs: Long?,
    trackHeight: Float,
    scrubber: ScrubberShape,
    scrubberRadius: Float,
) {
    val left = metrics.horizontalInset.toPx()
    val width = (size.width - 2 * left).coerceAtLeast(1f)
    val duration = progress.durationMs
    val played = fractionOf(shownMs, duration)
    val gap = metrics.chapterGap.toPx()

    val grown = if (grownMs == null) -1 else segmentAt(segments, fractionOf(grownMs, duration))

    fun fill(upTo: Float, color: Color) = drawSegments(segments, upTo, left, width, gap, trackHeight, grown, color)
    fill(1f, colors.track)
    fill(fractionOf(progress.bufferedMs, duration), colors.buffered)
    fill(played, colors.played)

    if (duration > 0) {
        for (marker in markers) {
            val center = Offset(left + width * fractionOf(marker.positionMs, duration), size.height / 2)
            drawMarker(marker, center, marker.positionMs <= shownMs, colors, metrics.adMarkerRadius.toPx(), trackHeight)
        }
    }
    drawScrubber(scrubber, Offset(left + width * played, size.height / 2), scrubberRadius, colors.scrubber)
}

/** Fills the track from its start up to [upTo], with a gap between chapters. */
private fun DrawScope.drawSegments(
    segments: List<Float>,
    upTo: Float,
    left: Float,
    width: Float,
    gap: Float,
    trackHeight: Float,
    grown: Int,
    color: Color,
) {
    for (i in 0 until segments.lastIndex) {
        val from = segments[i]
        val to = segments[i + 1]
        if (upTo <= from) return
        val height = if (i == grown) trackHeight * 1.7f else trackHeight
        val x = left + width * from + if (from > 0f) gap / 2 else 0f
        val segmentEnd = left + width * to - if (to < 1f) gap / 2 else 0f
        // At least as wide as it is high, otherwise the round ends of a short part become a thin sliver.
        val end = maxOf(left + width * upTo, x + height).coerceAtMost(segmentEnd)
        if (end <= x) continue
        drawRoundRect(color, Offset(x, (size.height - height) / 2), Size(end - x, height), CornerRadius(height / 2))
    }
}

/** Each kind has its own shape, because not everyone can tell the colours apart. */
private fun DrawScope.drawMarker(
    marker: TimebarMarker,
    center: Offset,
    isPlayed: Boolean,
    colors: TimebarColors,
    radius: Float,
    trackHeight: Float,
) {
    fun bar(color: Color, width: Float, height: Float) = drawRoundRect(
        color = color,
        topLeft = Offset(center.x - width / 2, center.y - height / 2),
        size = Size(width, height),
        cornerRadius = CornerRadius(minOf(width, height) / 2),
    )
    when (marker.kind) {
        MarkerKind.Ad -> bar(marker.color ?: if (isPlayed) colors.playedAdMarker else colors.adMarker, radius * 2, trackHeight)
        MarkerKind.Chapter -> bar(marker.color ?: colors.chapterMarker, 2.dp.toPx(), trackHeight + radius)
        MarkerKind.Highlight -> drawCircle(marker.color ?: colors.highlightMarker, radius, center)
    }
}

private fun DrawScope.drawScrubber(shape: ScrubberShape, center: Offset, radius: Float, color: Color) {
    if (radius <= 0f) return

    fun box(halfWidth: Float, halfHeight: Float, corner: Float) = drawRoundRect(
        color = color,
        topLeft = Offset(center.x - halfWidth, center.y - halfHeight),
        size = Size(halfWidth * 2, halfHeight * 2),
        cornerRadius = CornerRadius(corner),
    )
    when (shape) {
        ScrubberShape.None -> Unit
        ScrubberShape.Circle -> drawCircle(color, radius, center)
        ScrubberShape.Pill -> box(radius * 0.5f, radius * 1.4f, corner = radius * 0.5f)
        ScrubberShape.Square -> box(radius * 0.9f, radius * 0.9f, corner = radius * 0.35f)
        ScrubberShape.Diamond -> rotate(45f, center) { box(radius * 0.82f, radius * 0.82f, corner = radius * 0.18f) }
        is ScrubberShape.Custom -> shape.draw(this, color, center, radius)
    }
}
