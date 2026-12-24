package io.github.saifullah.nurani.kinelark.compose

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.isSpecified
import androidx.compose.ui.unit.sp
import io.github.saifullah.nurani.kinelark.KinelarkPlayer

/**
 * How subtitles look.
 *
 * @property fontSize Fixed size, or unspecified to follow the width of the video.
 */
@Immutable
public data class SubtitleStyle(
    val color: Color = Color.White,
    val background: Color = Color.Black.copy(alpha = 0.7f),
    val fontSize: TextUnit = TextUnit.Unspecified,
    val fontWeight: FontWeight = FontWeight.Medium,
)

/** Shows the current subtitle lines of [player]. [KinelarkVideo] already contains it. */
@Composable
public fun SubtitleView(
    player: KinelarkPlayer,
    modifier: Modifier = Modifier,
    style: SubtitleStyle = SubtitleStyle(),
) {
    SubtitleView(player, modifier, style, controlsHeight = 0.dp)
}

/** @param controlsHeight Room for the controls below. */
@Composable
internal fun SubtitleView(player: KinelarkPlayer, modifier: Modifier, style: SubtitleStyle, controlsHeight: Dp) {
    val lines by player.cues.collectAsState()
    val bottom = animateDpAsState(controlsHeight.coerceAtLeast(12.dp), label = "subtitles")
    if (lines.isEmpty()) return
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val fontSize = if (style.fontSize.isSpecified) style.fontSize else (maxWidth.value / 28).coerceIn(13f, 26f).sp
        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .padding(horizontal = 16.dp)
                .offset { IntOffset(0, -bottom.value.roundToPx()) },
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            for (line in lines) {
                BasicText(
                    text = line,
                    modifier = Modifier
                        .background(style.background, RoundedCornerShape(3.dp))
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                    style = TextStyle(
                        color = style.color,
                        fontSize = fontSize,
                        lineHeight = fontSize * 1.3f,
                        fontWeight = style.fontWeight,
                        textAlign = TextAlign.Center,
                    ),
                )
            }
        }
    }
}
