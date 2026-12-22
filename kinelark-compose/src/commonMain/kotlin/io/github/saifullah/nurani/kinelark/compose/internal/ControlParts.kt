package io.github.saifullah.nurani.kinelark.compose.internal

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.saifullah.nurani.kinelark.PlaybackProgress
import io.github.saifullah.nurani.kinelark.compose.ControlColors
import io.github.saifullah.nurani.kinelark.compose.ControlStrings
import kotlin.math.abs

/** `0:07`, `12:30` or `1:02:03`. */
internal fun formatTime(ms: Long): String {
    val total = ms.coerceAtLeast(0) / 1_000
    val seconds = (total % 60).toString().padStart(2, '0')
    val minutes = total / 60 % 60
    val hours = total / 3_600
    return if (hours > 0) "$hours:${minutes.toString().padStart(2, '0')}:$seconds" else "$minutes:$seconds"
}

@Composable
internal fun ControlButton(
    icon: ImageVector,
    label: String,
    color: Color,
    isEnabled: Boolean = true,
    buttonSize: Dp = 44.dp,
    iconSize: Dp = 24.dp,
    onClick: () -> Unit,
) {
    val interactions = remember { MutableInteractionSource() }
    val isPressed by interactions.collectIsPressedAsState()
    val isFocused by interactions.collectIsFocusedAsState()
    Box(
        Modifier
            .size(buttonSize)
            .clip(CircleShape)
            .background(if (isPressed) color.copy(alpha = 0.22f) else Color.Transparent)
            .border(2.dp, if (isFocused) color else Color.Transparent, CircleShape)
            .clickable(interactions, indication = null, enabled = isEnabled, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label }
            .alpha(if (isEnabled) 1f else 0.35f),
        contentAlignment = Alignment.Center,
    ) {
        Image(icon, contentDescription = null, Modifier.size(iconSize), colorFilter = ColorFilter.tint(color))
    }
}

@Composable
internal fun TextButton(text: String, colors: ControlColors, onClick: () -> Unit) {
    Box(
        Modifier
            .heightIn(min = 44.dp)
            .clip(RoundedCornerShape(22.dp))
            .background(colors.content)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 22.dp),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(text, style = TextStyle(color = colors.menu, fontSize = 15.sp, fontWeight = FontWeight.SemiBold))
    }
}

@Composable
internal fun SeekBar(
    progress: PlaybackProgress,
    dragPositionMs: Long?,
    colors: ControlColors,
    label: String,
    onDrag: (Long?) -> Unit,
    onSeek: (Long) -> Unit,
) {
    val durationMs by rememberUpdatedState(progress.durationMs)
    val currentOnDrag by rememberUpdatedState(onDrag)
    val currentOnSeek by rememberUpdatedState(onSeek)
    val shownMs = dragPositionMs ?: progress.positionMs

    Canvas(
        Modifier
            .fillMaxWidth()
            .height(SeekBarHeight)
            .semantics {
                contentDescription = label
                stateDescription = "${formatTime(shownMs)} / ${formatTime(progress.durationMs)}"
                progressBarRangeInfo = ProgressBarRangeInfo(shownMs.toFloat(), 0f..progress.durationMs.toFloat())
                setProgress {
                    onSeek(it.toLong())
                    true
                }
            }
            .pointerInput(Unit) {
                val inset = SeekBarInset.toPx()
                fun positionAt(x: Float): Long {
                    val width = (size.width - 2 * inset).coerceAtLeast(1f)
                    return (((x - inset) / width).coerceIn(0f, 1f) * durationMs).toLong()
                }
                awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume()
                    var position = positionAt(down.position.x)
                    currentOnDrag(position)
                    val isFinished = horizontalDrag(down.id) { change ->
                        change.consume()
                        position = positionAt(change.position.x)
                        currentOnDrag(position)
                    }
                    if (isFinished) currentOnSeek(position) else currentOnDrag(null)
                }
            },
    ) {
        val inset = SeekBarInset.toPx()
        val width = size.width - 2 * inset
        val trackHeight = 4.dp.toPx()
        val top = (size.height - trackHeight) / 2
        fun track(fraction: Float, color: Color) = drawRoundRect(
            color = color,
            topLeft = Offset(inset, top),
            size = Size(width * fraction.coerceIn(0f, 1f), trackHeight),
            cornerRadius = CornerRadius(trackHeight / 2),
        )
        val duration = progress.durationMs.toFloat()
        track(1f, colors.content.copy(alpha = 0.3f))
        track(progress.bufferedMs / duration, colors.content.copy(alpha = 0.45f))
        track(shownMs / duration, colors.accent)
        drawCircle(
            color = colors.accent,
            radius = (if (dragPositionMs != null) 9.dp else 6.dp).toPx(),
            center = Offset(inset + width * (shownMs / duration).coerceIn(0f, 1f), size.height / 2),
        )
    }
}

internal val SeekBarHeight = 32.dp
private val SeekBarInset = 10.dp

@Composable
internal fun LiveBadge(progress: PlaybackProgress, colors: ControlColors, strings: ControlStrings, onClick: () -> Unit) {
    // Players stay a few segments behind the newest one, so this counts as live.
    val isAtEdge = progress.durationMs - progress.positionMs < 20_000
    Row(
        Modifier
            .heightIn(min = 44.dp)
            .clip(RoundedCornerShape(6.dp))
            .clickable(enabled = !isAtEdge, onClickLabel = strings.goToLive, role = Role.Button, onClick = onClick)
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(8.dp).background(if (isAtEdge) colors.live else colors.content.copy(alpha = 0.5f), CircleShape))
        Spacer(Modifier.width(6.dp))
        BasicText(strings.live, style = TextStyle(color = colors.content, fontSize = 13.sp, fontWeight = FontWeight.SemiBold))
    }
}

@Composable
internal fun ProgressRing(color: Color, modifier: Modifier) {
    val angle by rememberInfiniteTransition().animateFloat(0f, 360f, infiniteRepeatable(tween(900, easing = LinearEasing)))
    Canvas(modifier.graphicsLayer { rotationZ = angle }) {
        val stroke = 3.dp.toPx()
        drawArc(
            color = color,
            startAngle = 0f,
            sweepAngle = 100f,
            useCenter = false,
            topLeft = Offset(stroke / 2, stroke / 2),
            size = Size(size.width - stroke, size.height - stroke),
            style = Stroke(stroke, cap = StrokeCap.Round),
        )
    }
}

/** Shows how far a double tap jumped, on the side that was tapped. */
@Composable
internal fun BoxScope.JumpFeedback(jumpMs: Long) {
    val isBack = jumpMs < 0
    Box(
        Modifier
            .align(if (isBack) Alignment.CenterStart else Alignment.CenterEnd)
            .fillMaxHeight()
            .fillMaxWidth(0.3f)
            .background(
                Color.White.copy(alpha = 0.16f),
                if (isBack) {
                    RoundedCornerShape(topEndPercent = 50, bottomEndPercent = 50)
                } else {
                    RoundedCornerShape(topStartPercent = 50, bottomStartPercent = 50)
                },
            ),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Image(if (isBack) Icons.Back10 else Icons.Forward10, contentDescription = null, Modifier.size(28.dp))
            BasicText(
                text = "${if (isBack) "-" else "+"}${abs(jumpMs) / 1_000} s",
                style = TextStyle(color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium),
            )
        }
    }
}
