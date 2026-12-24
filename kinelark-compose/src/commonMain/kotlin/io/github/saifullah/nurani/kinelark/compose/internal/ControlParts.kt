package io.github.saifullah.nurani.kinelark.compose.internal

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.saifullah.nurani.kinelark.KinelarkPlayer
import io.github.saifullah.nurani.kinelark.PlaybackStatus
import io.github.saifullah.nurani.kinelark.PlayerState
import io.github.saifullah.nurani.kinelark.compose.ControlColors
import io.github.saifullah.nurani.kinelark.compose.ControlStrings
import io.github.saifullah.nurani.kinelark.compose.collectAsState
import kotlinx.coroutines.delay

/** `0:07`, `12:30` or `1:02:03`. */
internal fun formatTime(ms: Long): String {
    val total = ms.coerceAtLeast(0) / 1_000
    val seconds = (total % 60).toString().padStart(2, '0')
    val minutes = total / 60 % 60
    val hours = total / 3_600
    return if (hours > 0) "$hours:${minutes.toString().padStart(2, '0')}:$seconds" else "$minutes:$seconds"
}

/** `1×`, `1.5×` or `0.75×`. */
internal fun formatSpeed(speed: Float): String = "${speed.toString().removeSuffix(".0")}×"

/** What the play button does right now. */
internal enum class PlayAction { Play, Pause, Replay }

internal val PlayerState.playAction: PlayAction
    get() = when {
        status == PlaybackStatus.Ended -> PlayAction.Replay
        // After an error, play tries again.
        playWhenReady && status != PlaybackStatus.Failed -> PlayAction.Pause
        else -> PlayAction.Play
    }

/** Does what the play button shows. After the end this starts over. */
internal fun KinelarkPlayer.togglePlayback() = if (state.value.playAction == PlayAction.Pause) pause() else play()

internal fun PlayAction.label(strings: ControlStrings): String = when (this) {
    PlayAction.Play -> strings.play
    PlayAction.Pause -> strings.pause
    PlayAction.Replay -> strings.replay
}

internal val PlayAction.icon: ImageVector
    get() = when (this) {
        PlayAction.Play -> Icons.Play
        PlayAction.Pause -> Icons.Pause
        PlayAction.Replay -> Icons.Replay
    }

/** A tap area with a label for screen readers and the look of a pressed or focused button. */
@Composable
internal fun ControlButton(
    label: String,
    color: Color,
    modifier: Modifier = Modifier,
    isEnabled: Boolean = true,
    buttonSize: Dp = 44.dp,
    shape: Shape = CircleShape,
    background: Color = Color.Transparent,
    status: String? = null,
    onClick: () -> Unit,
    content: @Composable () -> Unit,
) {
    Box(
        modifier
            .size(buttonSize)
            .clip(shape)
            .background(background)
            .clickable(
                interactionSource = null,
                indication = remember(color, shape) { PressIndication(color, shape) },
                enabled = isEnabled,
                role = Role.Button,
                onClick = onClick,
            )
            .semantics {
                contentDescription = label
                if (status != null) stateDescription = status
            }
            .alpha(if (isEnabled) 1f else 0.35f),
        contentAlignment = Alignment.Center,
    ) {
        content()
    }
}

@Composable
internal fun ControlButton(
    icon: ImageVector,
    label: String,
    color: Color,
    modifier: Modifier = Modifier,
    isEnabled: Boolean = true,
    buttonSize: Dp = 44.dp,
    iconSize: Dp = 24.dp,
    status: String? = null,
    onClick: () -> Unit,
) {
    ControlButton(label, color, modifier, isEnabled, buttonSize, status = status, onClick = onClick) {
        Icon(icon, color, iconSize)
    }
}

@Composable
internal fun Icon(icon: ImageVector, color: Color, size: Dp, modifier: Modifier = Modifier) =
    Image(icon, contentDescription = null, modifier.size(size), colorFilter = ColorFilter.tint(color))

/** Play, pause and replay fade into each other. */
@Composable
internal fun PlayIcon(action: PlayAction, color: Color, size: Dp) {
    AnimatedContent(
        targetState = action,
        transitionSpec = {
            (fadeIn(tween(140)) + scaleIn(tween(140), 0.7f)) togetherWith (fadeOut(tween(90)) + scaleOut(tween(90), 0.7f))
        },
        contentAlignment = Alignment.Center,
        label = "play",
    ) {
        Icon(it.icon, color, size)
    }
}

/** A round arrow with the number of seconds inside. */
@Composable
internal fun SeekIcon(isForward: Boolean, stepMs: Long, color: Color, size: Dp) {
    Box(contentAlignment = Alignment.Center) {
        Icon(if (isForward) Icons.SeekForward else Icons.SeekBack, color, size)
        // Part of the icon, so it does not grow with the font size of the phone.
        val fontSize = with(LocalDensity.current) { (size * 0.31f).toSp() }
        BasicText(
            text = "${stepMs / 1_000}",
            // The circle sits a little below the middle, because of the arrow on top.
            modifier = Modifier.offset(y = size / 24),
            style = TextStyle(color = color, fontSize = fontSize, fontWeight = FontWeight.Bold),
            maxLines = 1,
        )
    }
}

@Composable
internal fun TextButton(text: String, colors: ControlColors, onClick: () -> Unit) {
    val shape = RoundedCornerShape(22.dp)
    Box(
        Modifier
            .heightIn(min = 44.dp)
            .clip(shape)
            .background(colors.content)
            .clickable(null, remember(colors, shape) { PressIndication(colors.menu, shape) }, role = Role.Button, onClick = onClick)
            .padding(horizontal = 22.dp),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(text, style = TextStyle(color = colors.menu, fontSize = 15.sp, fontWeight = FontWeight.SemiBold))
    }
}

@Composable
internal fun LiveBadge(
    isAtEdge: Boolean,
    colors: ControlColors,
    strings: ControlStrings,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(6.dp)
    Row(
        modifier
            .heightIn(min = 44.dp)
            .clip(shape)
            .clickable(
                interactionSource = null,
                indication = remember(colors, shape) { PressIndication(colors.content, shape) },
                enabled = !isAtEdge,
                onClickLabel = strings.goToLive,
                role = Role.Button,
                onClick = onClick,
            )
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(8.dp).background(if (isAtEdge) colors.live else colors.content.copy(alpha = 0.5f), CircleShape))
        Spacer(Modifier.width(6.dp))
        BasicText(strings.live, style = TextStyle(color = colors.content, fontSize = 13.sp, fontWeight = FontWeight.SemiBold))
    }
}

/** Appears only after a moment, so short waits do not flash. */
@Composable
internal fun LoadingRing(player: KinelarkPlayer, colors: ControlColors, strings: ControlStrings, modifier: Modifier) {
    val isWaiting by player.collectAsState {
        it.status == PlaybackStatus.Loading || (it.status == PlaybackStatus.Buffering && it.playWhenReady)
    }
    var isShown by remember { mutableStateOf(false) }
    LaunchedEffect(isWaiting) {
        if (isWaiting) delay(300)
        isShown = isWaiting
    }
    if (isShown) ProgressRing(colors.accent, modifier.semantics { contentDescription = strings.loading })
}

@Composable
private fun ProgressRing(color: Color, modifier: Modifier) {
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
