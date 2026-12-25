package io.github.saifullah.nurani.kinelark.compose

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.saifullah.nurani.kinelark.KinelarkPlayer
import io.github.saifullah.nurani.kinelark.compose.internal.PressIndication
import io.github.saifullah.nurani.kinelark.compose.internal.WIDE_PRESSED_ALPHA
import io.github.saifullah.nurani.kinelark.compose.internal.fractionOf

/**
 * A small bar for the bottom of the screen: cover, title, play button and a thin line that shows the
 * progress. A tap on it usually opens [KinelarkAudio].
 *
 * It shows nothing while the player has no item. New positions are only drawn, nothing recomposes.
 *
 * @param onClick Called for a tap outside the buttons. Null makes only the buttons react.
 * @param showNext Shows the button for the next item when the playlist has more than one.
 * @param artwork Replaces the cover, for example to load it with your own image library.
 */
@Composable
public fun KinelarkMiniPlayer(
    player: KinelarkPlayer,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    showNext: Boolean = true,
    shape: Shape = RoundedCornerShape(14.dp),
    colors: ControlColors = ControlColors(),
    strings: ControlStrings = ControlStrings.Audio,
    artwork: @Composable () -> Unit = { Artwork(player, Modifier.fillMaxSize(), RoundedCornerShape(8.dp), colors) },
) {
    val source by player.collectAsState { it.currentSource }
    val metadata = source?.metadata ?: return
    val error by player.collectAsState { it.error }
    val hasNext by player.collectAsState { showNext && it.playlist.size > 1 }
    val indication = remember(colors, shape) { PressIndication(colors.content, shape, WIDE_PRESSED_ALPHA) }

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Row(
            modifier
                .fillMaxWidth()
                .heightIn(min = 64.dp)
                .clip(shape)
                .background(colors.menu)
                .progressLine(player, colors)
                .then(
                    if (onClick == null) {
                        Modifier
                    } else {
                        Modifier.clickable(null, indication, onClickLabel = strings.openPlayer, role = Role.Button, onClick = onClick)
                    },
                )
                .padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(44.dp)) { artwork() }
            Column(Modifier.weight(1f).padding(start = 12.dp, end = 4.dp)) {
                BasicText(
                    text = metadata.title ?: strings.unknownTitle,
                    style = TextStyle(color = colors.content, fontSize = 15.sp, fontWeight = FontWeight.SemiBold),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val second = error?.message(strings) ?: metadata.artist
                if (second != null) {
                    BasicText(
                        text = second,
                        style = TextStyle(color = colors.content.copy(alpha = 0.72f), fontSize = 13.sp),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            PlayPauseButton(player, Modifier, colors, strings, 48.dp, 28.dp)
            if (hasNext) NextButton(player, Modifier, colors, strings, 48.dp, 26.dp)
        }
    }
}

/** The played part along the lower edge. */
@Composable
private fun Modifier.progressLine(player: KinelarkPlayer, colors: ControlColors): Modifier {
    val fraction = player.collectProgressAsState { fractionOf(it.positionMs, it.durationMs) }
    return drawWithContent {
        drawContent()
        val height = 2.dp.toPx()
        val top = Offset(0f, size.height - height)
        drawRect(colors.content.copy(alpha = 0.16f), top, Size(size.width, height))
        drawRect(colors.accent, top, Size(size.width * fraction.value, height))
    }
}
