package io.github.saifullah.nurani.kinelark.compose

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.saifullah.nurani.kinelark.KinelarkPlayer
import io.github.saifullah.nurani.kinelark.VideoSource
import io.github.saifullah.nurani.kinelark.compose.internal.PlayingBars
import io.github.saifullah.nurani.kinelark.compose.internal.PressIndication
import io.github.saifullah.nurani.kinelark.compose.internal.WIDE_PRESSED_ALPHA

/**
 * The playlist of [player] with covers. The current item has moving bars on its cover, and a tap plays an
 * item.
 *
 * It draws no background. On a light one, pass [ControlColors.Light].
 *
 * @param header Shown above the first item. It scrolls with the list, for example the title of the album.
 * @param onItemClick Called with the index of the tapped item. By default that item starts to play.
 * @param trailing Shown at the end of every row, for example a menu button.
 * @param artwork Replaces the covers, for example to load them with your own image library.
 */
@Composable
public fun KinelarkPlaylist(
    player: KinelarkPlayer,
    modifier: Modifier = Modifier,
    state: LazyListState = rememberLazyListState(),
    contentPadding: PaddingValues = PaddingValues(vertical = 8.dp),
    colors: ControlColors = ControlColors(),
    strings: ControlStrings = ControlStrings.Audio,
    header: (@Composable () -> Unit)? = null,
    onItemClick: (index: Int) -> Unit = { index ->
        player.skipTo(index)
        player.play()
    },
    trailing: (@Composable RowScope.(index: Int, source: VideoSource) -> Unit)? = null,
    artwork: @Composable (source: VideoSource) -> Unit = {
        Artwork(it.metadata.artworkUri, Modifier.fillMaxSize(), RoundedCornerShape(8.dp), colors)
    },
) {
    val playlist by player.collectAsState { it.playlist }
    val currentIndex = player.collectAsState { it.currentIndex }
    val indication = remember(colors) { PressIndication(colors.content, RectangleShape, WIDE_PRESSED_ALPHA) }

    LazyColumn(modifier, state, contentPadding) {
        if (header != null) item(contentType = "header") { header() }
        itemsIndexed(playlist) { index, source ->
            // The next item changes two rows. The others do not run again.
            val isCurrent by remember(currentIndex, index) { derivedStateOf { currentIndex.value == index } }
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 64.dp)
                    .selectable(isCurrent, null, indication, role = Role.Button) { onItemClick(index) }
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(48.dp)) {
                    artwork(source)
                    if (isCurrent) CurrentMark(player, colors)
                }
                Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                    BasicText(
                        text = source.metadata.title ?: strings.unknownTitle,
                        style = TextStyle(
                            color = if (isCurrent) colors.accent else colors.content,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Medium,
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    source.metadata.artist?.let {
                        BasicText(
                            text = it,
                            modifier = Modifier.padding(top = 2.dp),
                            style = TextStyle(color = colors.content.copy(alpha = 0.68f), fontSize = 14.sp),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                trailing?.invoke(this, index, source)
            }
        }
    }
}

@Composable
private fun CurrentMark(player: KinelarkPlayer, colors: ControlColors) {
    val isPlaying by player.collectAsState { it.isPlaying }
    Box(
        Modifier.fillMaxSize().background(colors.menu.copy(alpha = 0.62f), RoundedCornerShape(8.dp)),
        contentAlignment = Alignment.Center,
    ) {
        PlayingBars(isPlaying, colors.accent, Modifier.size(20.dp))
    }
}
