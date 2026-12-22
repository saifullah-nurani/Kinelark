package io.github.saifullah.nurani.kinelark.compose

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * A fully customizable progress and seek bar: buffered amount, chapters, ad markers, a handle of any
 * shape and an animation when the user touches it. [KinelarkControls] uses it, and you can place it
 * anywhere to build your own controls.
 *
 * ```kotlin
 * val progress by player.progress.collectAsState()
 * Timebar(
 *     positionMs = progress.positionMs,
 *     durationMs = progress.durationMs,
 *     bufferedMs = progress.bufferedMs,
 *     onSeek = player::seekTo,
 *     scrubber = ScrubberShape.Pill,
 *     markers = listOf(TimebarMarker(30_000), TimebarMarker(90_000)),
 * )
 * ```
 *
 * @param positionMs Where playback is now.
 * @param durationMs Length of the video. The bar is empty while this is 0.
 * @param onSeek Called once with the chosen position when the user lets go.
 * @param bufferedMs How far the video is loaded, drawn behind the played part.
 * @param state Holds the position the user is dragging to. Read it to show that time elsewhere.
 * @param enabled When false the bar still shows progress but does not react to touches.
 * @param scrubber The shape of the drag handle, or [ScrubberShape.None] for a bare bar.
 * @param animation How the bar reacts while it is touched.
 * @param markers Points drawn on the bar, such as ad breaks.
 * @param chapterBreaks Positions that split the bar into chapters with a small gap.
 * @param stateDescription What a screen reader reads for the position, for example `0:30 / 2:00`.
 * @param onScrub Called with the dragged position while the user drags, and null when they stop.
 */
@Composable
public fun Timebar(
    positionMs: Long,
    durationMs: Long,
    onSeek: (Long) -> Unit,
    modifier: Modifier = Modifier,
    bufferedMs: Long = 0L,
    state: TimebarState = rememberTimebarState(),
    enabled: Boolean = true,
    colors: TimebarColors = TimebarDefaults.colors(),
    metrics: TimebarMetrics = TimebarDefaults.Metrics,
    scrubber: ScrubberShape = ScrubberShape.Circle,
    animation: TimebarAnimation = TimebarAnimation.Grow,
    markers: List<TimebarMarker> = emptyList(),
    chapterBreaks: List<Long> = emptyList(),
    contentDescription: String = "Position",
    stateDescription: String? = null,
    onScrub: (Long?) -> Unit = {},
) {
    val duration by rememberUpdatedState(durationMs)
    val latestOnSeek by rememberUpdatedState(onSeek)
    val latestOnScrub by rememberUpdatedState(onScrub)
    val shownMs = state.scrubPositionMs ?: positionMs
    val active = state.isScrubbing

    val growsTrack = animation == TimebarAnimation.Grow || animation == TimebarAnimation.Expand
    val growsScrubber = animation == TimebarAnimation.Grow || animation == TimebarAnimation.Pop
    val trackHeight by animateDpAsState(
        if (growsTrack && active) metrics.pressedTrackHeight else metrics.trackHeight,
        label = "trackHeight",
    )
    val scrubberRadius by animateDpAsState(
        if (growsScrubber && active) metrics.pressedScrubberRadius else metrics.scrubberRadius,
        label = "scrubberRadius",
    )

    val gesture = if (enabled && durationMs > 0) {
        Modifier.pointerInput(state, metrics) {
            val insetPx = metrics.horizontalInset.toPx()
            fun positionAt(x: Float): Long {
                val usable = (size.width - 2 * insetPx).coerceAtLeast(1f)
                return msAtFraction((x - insetPx) / usable, duration)
            }
            awaitEachGesture {
                val down = awaitFirstDown()
                down.consume()
                var position = positionAt(down.position.x)
                state.scrubPositionMs = position
                latestOnScrub(position)
                val finished = try {
                    horizontalDrag(down.id) { change ->
                        change.consume()
                        position = positionAt(change.position.x)
                        state.scrubPositionMs = position
                        latestOnScrub(position)
                    }
                } finally {
                    // Also when the bar disappears during a drag.
                    state.scrubPositionMs = null
                    latestOnScrub(null)
                }
                if (finished) latestOnSeek(position)
            }
        }
    } else {
        Modifier
    }

    Canvas(
        modifier
            .fillMaxWidth()
            .height(metrics.touchHeight)
            .semantics {
                this.contentDescription = contentDescription
                if (stateDescription != null) this.stateDescription = stateDescription
                if (!enabled) disabled()
                progressBarRangeInfo = ProgressBarRangeInfo(shownMs.toFloat(), 0f..durationMs.coerceAtLeast(0L).toFloat())
                setProgress {
                    if (!enabled || durationMs <= 0) return@setProgress false
                    onSeek(it.toLong().coerceIn(0L, durationMs))
                    true
                }
            }
            .then(gesture),
    ) {
        val insetPx = metrics.horizontalInset.toPx()
        val usable = (size.width - 2 * insetPx).coerceAtLeast(1f)
        val trackPx = trackHeight.toPx()
        val top = (size.height - trackPx) / 2
        val gap = metrics.chapterGap.toPx()
        val midY = size.height / 2

        fun x(fraction: Float): Float = insetPx + usable * fraction.coerceIn(0f, 1f)

        val boundaries = segmentFractions(chapterBreaks, duration)
        fun drawBar(upTo: Float, color: Color) {
            for (i in 0 until boundaries.size - 1) {
                val start = boundaries[i]
                val stop = boundaries[i + 1]
                val end = minOf(stop, upTo)
                if (end <= start) continue
                val leftGap = if (start > 0f) gap / 2 else 0f
                val rightGap = if (stop < 1f && end >= stop) gap / 2 else 0f
                val left = x(start) + leftGap
                val right = x(end) - rightGap
                if (right <= left) continue
                drawRoundRect(
                    color = color,
                    topLeft = Offset(left, top),
                    size = Size(right - left, trackPx),
                    cornerRadius = CornerRadius(trackPx / 2),
                )
            }
        }

        drawBar(1f, colors.track)
        if (bufferedMs > 0) drawBar(fractionOf(bufferedMs, duration), colors.buffered)
        val playedFraction = fractionOf(shownMs, duration)
        drawBar(playedFraction, colors.played)

        for (marker in markers) {
            val isPlayed = marker.positionMs <= shownMs
            drawCircle(
                color = markerColor(marker, isPlayed, colors),
                radius = metrics.adMarkerRadius.toPx(),
                center = Offset(x(fractionOf(marker.positionMs, duration)), midY),
            )
        }

        drawScrubber(scrubber, Offset(x(playedFraction), midY), scrubberRadius.toPx(), colors.scrubber)
    }
}

/** The dragging state of a [Timebar]. Create it with [rememberTimebarState]. */
@Stable
public class TimebarState internal constructor() {
    /** The position the user is dragging to, or null when they are not dragging. */
    public var scrubPositionMs: Long? by mutableStateOf(null)
        internal set

    /** True while the user drags the handle. */
    public val isScrubbing: Boolean get() = scrubPositionMs != null
}

/** Remembers a [TimebarState] across recompositions. */
@Composable
public fun rememberTimebarState(): TimebarState = remember { TimebarState() }

/** A point drawn on a [Timebar], such as an ad break or a chapter start. */
@Immutable
public data class TimebarMarker(
    val positionMs: Long,
    val kind: MarkerKind = MarkerKind.Ad,
    val color: Color? = null,
)

/** What a [TimebarMarker] stands for. It decides the default colour. */
public enum class MarkerKind {
    /** An advertisement break. Drawn in the ad colour. */
    Ad,

    /** The start of a chapter. */
    Chapter,

    /** A moment worth noticing. */
    Highlight,
}

/** The shape of the handle the user drags on a [Timebar]. */
@Immutable
public sealed interface ScrubberShape {
    /** A round handle. The default. */
    public data object Circle : ScrubberShape

    /** A tall rounded bar, like a text cursor. */
    public data object Pill : ScrubberShape

    /** A square turned on its corner. */
    public data object Diamond : ScrubberShape

    /** A square with slightly rounded corners. */
    public data object Square : ScrubberShape

    /** No handle. Only the filled track shows the position. */
    public data object None : ScrubberShape

    /**
     * A handle you draw yourself.
     *
     * @property draw Receives the scrubber colour, its centre on the bar and its radius in pixels.
     */
    public data class Custom(
        val draw: DrawScope.(color: Color, center: Offset, radius: Float) -> Unit,
    ) : ScrubberShape
}

/** How a [Timebar] reacts while the user touches it. */
public enum class TimebarAnimation {
    /** No change. */
    None,

    /** The track thickens and the handle grows, like many video apps. */
    Grow,

    /** Only the handle grows. */
    Pop,

    /** Only the track thickens. */
    Expand,
}

/** The colours of a [Timebar]. */
@Immutable
public data class TimebarColors(
    val played: Color,
    val buffered: Color,
    val track: Color,
    val scrubber: Color,
    val adMarker: Color,
    val playedAdMarker: Color,
    val highlightMarker: Color,
)

/** The sizes of the parts of a [Timebar]. */
@Immutable
public data class TimebarMetrics(
    val trackHeight: Dp = 4.dp,
    val pressedTrackHeight: Dp = 6.dp,
    val scrubberRadius: Dp = 7.dp,
    val pressedScrubberRadius: Dp = 10.dp,
    val adMarkerRadius: Dp = 4.dp,
    val chapterGap: Dp = 2.dp,
    val touchHeight: Dp = 32.dp,
    val horizontalInset: Dp = 10.dp,
)

/** Ready-made colours and sizes for a [Timebar]. */
public object TimebarDefaults {

    /** The standard sizes. */
    public val Metrics: TimebarMetrics = TimebarMetrics()

    /** A thin bar with no handle and no animation, for small previews. */
    public val MinimalMetrics: TimebarMetrics = TimebarMetrics(
        trackHeight = 3.dp,
        pressedTrackHeight = 3.dp,
        scrubberRadius = 0.dp,
        pressedScrubberRadius = 0.dp,
        touchHeight = 20.dp,
    )

    /** Builds [TimebarColors], overriding only what you pass. */
    public fun colors(
        played: Color = Color(0xFFFFB020),
        buffered: Color = Color.White.copy(alpha = 0.45f),
        track: Color = Color.White.copy(alpha = 0.3f),
        scrubber: Color = played,
        adMarker: Color = Color(0xFFFFD54A),
        playedAdMarker: Color = adMarker.copy(alpha = 0.45f),
        highlightMarker: Color = Color.White,
    ): TimebarColors = TimebarColors(played, buffered, track, scrubber, adMarker, playedAdMarker, highlightMarker)
}

// Pure helpers, kept apart so they can be tested without a screen.

internal fun msAtFraction(fraction: Float, durationMs: Long): Long =
    (fraction.coerceIn(0f, 1f) * durationMs.coerceAtLeast(0L)).toLong()

internal fun fractionOf(ms: Long, durationMs: Long): Float =
    if (durationMs <= 0L) 0f else (ms.toFloat() / durationMs).coerceIn(0f, 1f)

/** Chapter boundaries as fractions from 0 to 1, always starting at 0 and ending at 1. */
internal fun segmentFractions(chapterBreaks: List<Long>, durationMs: Long): List<Float> {
    if (durationMs <= 0L || chapterBreaks.isEmpty()) return listOf(0f, 1f)
    val inner = chapterBreaks.asSequence()
        .map { fractionOf(it, durationMs) }
        .filter { it > 0f && it < 1f }
    return (sequenceOf(0f) + inner + sequenceOf(1f)).distinct().sorted().toList()
}

private fun markerColor(marker: TimebarMarker, isPlayed: Boolean, colors: TimebarColors): Color {
    marker.color?.let { return it }
    return when (marker.kind) {
        MarkerKind.Ad -> if (isPlayed) colors.playedAdMarker else colors.adMarker
        MarkerKind.Chapter -> if (isPlayed) colors.played else colors.track
        MarkerKind.Highlight -> colors.highlightMarker
    }
}

private fun DrawScope.drawScrubber(shape: ScrubberShape, center: Offset, radius: Float, color: Color) {
    if (radius <= 0f) return
    when (shape) {
        ScrubberShape.None -> Unit
        ScrubberShape.Circle -> drawCircle(color, radius, center)
        ScrubberShape.Pill -> {
            val halfWidth = radius * 0.7f
            val halfHeight = radius * 1.4f
            drawRoundRect(
                color = color,
                topLeft = Offset(center.x - halfWidth, center.y - halfHeight),
                size = Size(halfWidth * 2, halfHeight * 2),
                cornerRadius = CornerRadius(halfWidth),
            )
        }
        ScrubberShape.Square -> {
            val half = radius * 0.9f
            drawRoundRect(
                color = color,
                topLeft = Offset(center.x - half, center.y - half),
                size = Size(half * 2, half * 2),
                cornerRadius = CornerRadius(radius * 0.35f),
            )
        }
        ScrubberShape.Diamond -> rotate(45f, center) {
            val half = radius * 0.82f
            drawRoundRect(
                color = color,
                topLeft = Offset(center.x - half, center.y - half),
                size = Size(half * 2, half * 2),
                cornerRadius = CornerRadius(radius * 0.18f),
            )
        }
        is ScrubberShape.Custom -> shape.draw(this, color, center, radius)
    }
}
