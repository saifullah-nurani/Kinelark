package io.github.saifullah.nurani.kinelark.compose

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.saifullah.nurani.kinelark.KinelarkPlayer
import io.github.saifullah.nurani.kinelark.PlaybackProgress
import io.github.saifullah.nurani.kinelark.VideoSource
import io.github.saifullah.nurani.kinelark.compose.internal.detectScrubs
import io.github.saifullah.nurani.kinelark.compose.internal.drawTimebar
import io.github.saifullah.nurani.kinelark.compose.internal.fractionOf
import io.github.saifullah.nurani.kinelark.compose.internal.keyStep
import io.github.saifullah.nurani.kinelark.compose.internal.segmentFractions
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlin.math.roundToInt

/** How long the bar waits for the player after a seek. */
private const val RELEASE_HOLD_MS = 500L

/**
 * A progress and seek bar that reads [player] itself: buffered amount, chapters, ad markers, a handle of
 * any shape and an animation when the user touches it. [KinelarkControls] uses it, and you can place it
 * anywhere to build your own controls.
 *
 * The chapters come from [VideoSource.chapters]. They split the bar, and the one below the finger grows
 * during a drag.
 *
 * ```kotlin
 * Timebar(
 *     player = player,
 *     scrubber = ScrubberShape.Pill,
 *     markers = listOf(TimebarMarker(30_000), TimebarMarker(90_000)),
 * )
 * ```
 *
 * New positions are only drawn. Nothing is recomposed while the video plays or while the user drags.
 *
 * A tap or a sideways drag seeks. A vertical drag is left to the list around the bar. Arrow keys and the
 * arrows of a TV remote move the position when the bar has the focus.
 *
 * @param state Holds the position the user is dragging to. Read it to show that time elsewhere.
 * @param enabled When false the bar still shows progress but does not react to touches.
 * @param scrubber The shape of the drag handle, or [ScrubberShape.None] for a bare bar.
 * @param animation How the bar reacts while it is touched.
 * @param markers Points drawn on the bar, such as ad breaks.
 * @param chapterBreaks More positions that split the bar with a small gap, for parts without a name.
 * @param onScrub Called with the dragged position while the user drags, and null when they stop.
 * @param preview Shown above the handle while the user drags, for example the time or a thumbnail. It
 * gets the position in whole seconds.
 */
@Composable
public fun Timebar(
    player: KinelarkPlayer,
    modifier: Modifier = Modifier,
    state: TimebarState = rememberTimebarState(),
    enabled: Boolean = true,
    colors: TimebarColors = TimebarDefaults.colors(),
    metrics: TimebarMetrics = TimebarDefaults.Metrics,
    scrubber: ScrubberShape = ScrubberShape.Circle,
    animation: TimebarAnimation = TimebarAnimation.Grow,
    markers: List<TimebarMarker> = emptyList(),
    chapterBreaks: List<Long> = emptyList(),
    contentDescription: String = "Position",
    onScrub: (Long?) -> Unit = {},
    preview: (@Composable (positionMs: Long) -> Unit)? = null,
) {
    val progress = player.collectProgressAsState { it }
    val isSeekable by player.collectAsState { it.isSeekable }
    val chapterStarts by player.collectAsState { state -> state.currentSource?.chapters.orEmpty().map { it.startMs } }
    val breaks = remember(chapterStarts, chapterBreaks) { chapterStarts + chapterBreaks }
    TimebarLayout(
        progress = { progress.value },
        onSeek = player::seekTo,
        describe = {
            val chapter = player.state.value.currentSource?.chapterAt(it.positionMs)
            listOfNotNull(it.text(TimeDisplay.PositionAndDuration), chapter?.title).joinToString()
        },
        modifier, state, enabled && isSeekable, colors, metrics, scrubber, animation, markers, breaks,
        contentDescription, onScrub, preview,
    )
}

/**
 * The same bar for a position that you hold yourself. It recomposes with every new [positionMs], so prefer
 * the version that takes a player when you have one.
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
 * @param preview Shown above the handle while the user drags, for example the time or a thumbnail. It
 * gets the position in whole seconds.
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
    preview: (@Composable (positionMs: Long) -> Unit)? = null,
) {
    val progress = rememberUpdatedState(PlaybackProgress(positionMs, bufferedMs, durationMs))
    TimebarLayout(
        progress = { progress.value },
        onSeek = onSeek,
        describe = { stateDescription },
        modifier, state, enabled, colors, metrics, scrubber, animation, markers, chapterBreaks,
        contentDescription, onScrub, preview,
    )
}

/** @param progress Only called while drawing, handling input or describing the bar, never while composing. */
@Composable
private fun TimebarLayout(
    progress: () -> PlaybackProgress,
    onSeek: (Long) -> Unit,
    describe: (PlaybackProgress) -> String?,
    modifier: Modifier,
    state: TimebarState,
    enabled: Boolean,
    colors: TimebarColors,
    metrics: TimebarMetrics,
    scrubber: ScrubberShape,
    animation: TimebarAnimation,
    markers: List<TimebarMarker>,
    chapterBreaks: List<Long>,
    contentDescription: String,
    onScrub: (Long?) -> Unit,
    preview: (@Composable (positionMs: Long) -> Unit)?,
) {
    val currentOnSeek by rememberUpdatedState(onSeek)
    val currentOnScrub by rememberUpdatedState(onScrub)
    val currentProgress by rememberUpdatedState(progress)
    val interactions = remember { MutableInteractionSource() }
    val isFocused by interactions.collectIsFocusedAsState()

    val isActive = state.isPressed || state.isScrubbing || isFocused
    val growsTrack = animation == TimebarAnimation.Grow || animation == TimebarAnimation.Expand
    val growsScrubber = animation == TimebarAnimation.Grow || animation == TimebarAnimation.Pop
    val trackHeight = animateDpAsState(
        if (growsTrack && isActive) metrics.pressedTrackHeight else metrics.trackHeight,
        label = "trackHeight",
    )
    val scrubberRadius = animateDpAsState(
        if (growsScrubber && isActive) metrics.pressedScrubberRadius else metrics.scrubberRadius,
        label = "scrubberRadius",
    )

    fun seek(targetMs: Long) {
        state.release(from = currentProgress().positionMs, to = targetMs)
        currentOnSeek(targetMs)
    }

    LaunchedEffect(state) {
        // The app may ignore a seek. Then the bar goes back to the real position.
        snapshotFlow { state.released }.collectLatest {
            if (it == null) return@collectLatest
            delay(RELEASE_HOLD_MS)
            state.released = null
        }
    }

    val duration = remember { derivedStateOf { currentProgress().durationMs } }
    val seconds = remember(state) { derivedStateOf { currentProgress().run { copy(state.shownPosition(this) / 1_000 * 1_000, bufferedMs = 0) } } }

    Box(modifier.fillMaxWidth().height(metrics.touchHeight)) {
        Spacer(
            Modifier
                .fillMaxSize()
                .semantics {
                    // Whole seconds, so screen readers are not told about every small step.
                    val now = seconds.value
                    this.contentDescription = contentDescription
                    describe(now)?.let { stateDescription = it }
                    if (!enabled) disabled()
                    progressBarRangeInfo = ProgressBarRangeInfo(now.positionMs.toFloat(), 0f..now.durationMs.coerceAtLeast(0L).toFloat())
                    setProgress { target ->
                        if (!enabled || duration.value <= 0) return@setProgress false
                        seek(target.toLong().coerceIn(0L, duration.value))
                        true
                    }
                }
                .onKeyEvent { event ->
                    val steps = when (event.key) {
                        Key.DirectionLeft -> -1
                        Key.DirectionRight -> 1
                        else -> 0
                    }
                    if (steps == 0 || !enabled || duration.value <= 0) return@onKeyEvent false
                    if (event.type == KeyEventType.KeyDown) {
                        val target = state.shownPosition(currentProgress()) + steps * keyStep(duration.value)
                        seek(target.coerceIn(0L, duration.value))
                    }
                    true
                }
                .focusable(enabled, interactions)
                .then(
                    if (enabled) {
                        Modifier.pointerInput(state, metrics.horizontalInset) {
                            detectScrubs(state, metrics.horizontalInset, { duration.value }, { currentOnScrub(it) }, ::seek)
                        }
                    } else {
                        Modifier
                    },
                )
                .drawWithCache {
                    val segments = segmentFractions(chapterBreaks, duration.value)
                    onDrawBehind {
                        drawTimebar(
                            progress = currentProgress(),
                            shownMs = state.shownPosition(currentProgress()),
                            segments, markers, colors, metrics,
                            grownMs = if (growsTrack) state.scrubPositionMs else null,
                            trackHeight = trackHeight.value.toPx(),
                            scrubber = if (enabled) scrubber else ScrubberShape.None,
                            scrubberRadius = scrubberRadius.value.toPx(),
                        )
                    }
                },
        )
        if (preview != null && state.isScrubbing) {
            ScrubPreview(state, metrics.horizontalInset, { duration.value }, preview)
        }
    }
}

/** Follows the handle by moving only. The content is composed again once per second of video at most. */
@Composable
private fun ScrubPreview(state: TimebarState, inset: Dp, durationMs: () -> Long, content: @Composable (positionMs: Long) -> Unit) {
    val second by remember(state) { derivedStateOf { (state.scrubPositionMs ?: 0L) / 1_000 } }
    Box(
        Modifier.layout { measurable, constraints ->
            val placeable = measurable.measure(Constraints())
            layout(constraints.maxWidth, constraints.maxHeight) {
                val usable = constraints.maxWidth - 2 * inset.toPx()
                val center = inset.toPx() + usable * fractionOf(state.scrubPositionMs ?: 0L, durationMs())
                val x = (center - placeable.width / 2f).roundToInt().coerceAtMost(constraints.maxWidth - placeable.width).coerceAtLeast(0)
                placeable.place(x, -placeable.height)
                state.previewStartPx = x
            }
        },
    ) {
        content(second * 1_000)
    }
}

/** The dragging state of a [Timebar]. Create it with [rememberTimebarState]. */
@Stable
public class TimebarState internal constructor() {
    /** The position the user is dragging to, or null when they are not dragging. It changes with every move. */
    public var scrubPositionMs: Long? by mutableStateOf(null)
        private set

    /** True while the user drags the handle. It changes only when a drag starts or ends. */
    public var isScrubbing: Boolean by mutableStateOf(false)
        private set

    /** Where the preview above the handle starts on the bar. Set while it is placed, so only read it to draw. */
    internal var previewStartPx by mutableIntStateOf(Int.MAX_VALUE)

    /** A finger is on the bar. It may still turn out to be the start of a scroll. */
    internal var isPressed by mutableStateOf(false)

    /** The seek that was asked for last, until the position of the player moves. */
    internal var released: Release? by mutableStateOf(null)

    internal class Release(val fromMs: Long, val toMs: Long)

    internal fun scrubTo(positionMs: Long) {
        scrubPositionMs = positionMs
        isScrubbing = true
    }

    /** Keeps showing [to] while the player still reports the old position, so the handle does not jump back. */
    internal fun release(from: Long, to: Long) {
        released = Release(from, to)
    }

    internal fun shownPosition(progress: PlaybackProgress): Long {
        scrubPositionMs?.let { return it }
        return released?.takeIf { it.fromMs == progress.positionMs }?.toMs ?: progress.positionMs
    }

    internal fun reset() {
        scrubPositionMs = null
        isScrubbing = false
        isPressed = false
        previewStartPx = Int.MAX_VALUE
    }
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

/** What a [TimebarMarker] stands for. It decides the shape and the default colour. */
public enum class MarkerKind {
    /** An advertisement break: a short piece of the track in the ad colour, paler once it has passed. */
    Ad,

    /** The start of a chapter: a thin line. */
    Chapter,

    /** A moment worth noticing: a dot. */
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
    val chapterMarker: Color = highlightMarker,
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
    val touchHeight: Dp = 40.dp,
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
        adMarker: Color = Color(0xFFFFE9A8),
        playedAdMarker: Color = adMarker.copy(alpha = 0.55f),
        highlightMarker: Color = Color.White,
        chapterMarker: Color = highlightMarker,
    ): TimebarColors =
        TimebarColors(played, buffered, track, scrubber, adMarker, playedAdMarker, highlightMarker, chapterMarker)
}
