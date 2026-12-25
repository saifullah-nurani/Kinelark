package io.github.saifullah.nurani.kinelark.compose

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.saifullah.nurani.kinelark.KinelarkPlayer
import io.github.saifullah.nurani.kinelark.compose.internal.SideShape
import io.github.saifullah.nurani.kinelark.compose.internal.detectSeekTaps
import io.github.saifullah.nurani.kinelark.compose.internal.drawArrows
import kotlin.math.abs
import kotlin.math.hypot
import kotlinx.coroutines.delay

/** How long the feedback stays after the last tap. */
private const val FEEDBACK_MS = 800L

/** One run of the wave and the arrows. */
private const val WAVE_MS = 650

/** The part of the width that [DoubleTapFeedback] fills. */
private const val FEEDBACK_WIDTH = 0.36f

/**
 * An area over the video where a double tap on the left or right side jumps back or forward. Every further
 * tap on that side jumps again. [KinelarkControls] uses it, and you can place it below your own controls:
 *
 * ```kotlin
 * KinelarkVideo(
 *     player = player,
 *     controls = {
 *         DoubleTapSeek(player, stepMs = 15_000, onTap = { showButtons = !showButtons })
 *         if (showButtons) MyButtons()
 *     },
 * )
 * ```
 *
 * It takes only taps, so a list around the video still scrolls. When the video cannot seek, every tap is a
 * normal tap. Screen readers do not know double taps, so offer them [SeekBackButton] and [SeekForwardButton]
 * or a [Timebar] as well.
 *
 * @param stepMs How far one jump goes. 0 turns the double tap off.
 * @param deadZone The part of the width in the middle, from 0 to 1, where a double tap does not jump.
 * @param colors Colours of the default [feedback].
 * @param onTap A single tap. On the sides it comes after a short wait, because it could become a double tap.
 * @param onSeek Called after each jump, for example to give a short vibration.
 * @param feedback What the user sees during a jump. It fills the whole area, and it fades in and out by
 * itself. Call [DoubleTapFeedback] or draw your own.
 */
@Composable
public fun DoubleTapSeek(
    player: KinelarkPlayer,
    modifier: Modifier = Modifier,
    stepMs: Long = 10_000,
    deadZone: Float = 0.2f,
    colors: ControlColors = ControlColors(),
    onTap: () -> Unit = {},
    onSeek: (SeekJump) -> Unit = {},
    feedback: @Composable BoxScope.(SeekJump) -> Unit = { DoubleTapFeedback(it, colors = colors) },
) {
    val currentOnTap by rememberUpdatedState(onTap)
    val currentOnSeek by rememberUpdatedState(onSeek)
    // The last jump is kept while it fades out.
    var jump by remember(player) { mutableStateOf<SeekJump?>(null) }
    var isShown by remember(player) { mutableStateOf(false) }

    LaunchedEffect(jump) {
        if (jump == null) return@LaunchedEffect
        delay(FEEDBACK_MS)
        isShown = false
    }
    Box(
        modifier.fillMaxSize().pointerInput(player, stepMs, deadZone) {
            detectSeekTaps(
                deadZone = deadZone,
                canSeek = { stepMs > 0 && player.state.value.isSeekable },
                activeSide = { jump?.takeIf { isShown }?.side ?: 0 },
                onTap = { currentOnTap() },
                onSeek = { side, position ->
                    val last = jump?.takeIf { isShown && it.side == side }
                    val next = SeekJump((last?.offsetMs ?: 0L) + side * stepMs, (last?.count ?: 0) + 1, position)
                    jump = next
                    isShown = true
                    player.seekBy(side * stepMs)
                    currentOnSeek(next)
                },
            )
        },
    ) {
        AnimatedVisibility(isShown, Modifier.fillMaxSize(), enter = fadeIn(tween(80)), exit = fadeOut(tween(250))) {
            Box(Modifier.fillMaxSize()) { jump?.let { feedback(it) } }
        }
    }
}

/**
 * The jumps of a [DoubleTapSeek] that belong together, because the user kept tapping on one side.
 *
 * @property offsetMs How far all of them went, for example 30000 after three taps. Negative for a jump back.
 * @property count How many jumps there were.
 * @property position Where the last tap was, in pixels from the top left corner of the area.
 */
@Immutable
public class SeekJump internal constructor(
    public val offsetMs: Long,
    public val count: Int,
    public val position: Offset,
) {
    /** False for a jump back. */
    public val isForward: Boolean get() = offsetMs > 0

    internal val side: Int get() = if (isForward) 1 else -1
}

/**
 * The default look of a [DoubleTapSeek]: a curved area on the side of the tap, a wave that starts below the
 * finger, three arrows and the time.
 *
 * @param label The text for a number of seconds, which is negative for a jump back.
 */
@Composable
public fun BoxScope.DoubleTapFeedback(
    jump: SeekJump,
    modifier: Modifier = Modifier,
    colors: ControlColors = ControlColors(),
    label: (seconds: Long) -> String = { "${if (it < 0) "-" else "+"}${abs(it)} s" },
) {
    val wave = remember { Animatable(0f) }
    LaunchedEffect(jump) {
        wave.snapTo(0f)
        wave.animateTo(1f, tween(WAVE_MS, easing = LinearEasing))
    }
    val isForward = jump.isForward
    Box(
        modifier
            .align(if (isForward) AbsoluteAlignment.CenterRight else AbsoluteAlignment.CenterLeft)
            .fillMaxHeight()
            .fillMaxWidth(FEEDBACK_WIDTH)
            .clip(if (isForward) SideShape.Right else SideShape.Left)
            .drawBehind {
                drawRect(colors.scrim)
                drawRect(colors.content, alpha = 0.12f)
                val start = if (isForward) size.width / FEEDBACK_WIDTH - size.width else 0f
                val radius = hypot(size.width, size.height) * (0.15f + 0.85f * wave.value)
                drawCircle(colors.content, radius, jump.position - Offset(start, 0f), alpha = 0.22f * (1f - wave.value))
            },
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Canvas(Modifier.size(width = 46.dp, height = 16.dp)) { drawArrows(colors.content, isForward, wave.value) }
            BasicText(
                text = label(jump.offsetMs / 1_000),
                style = TextStyle(color = colors.content, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum"),
                maxLines = 1,
            )
        }
    }
}
