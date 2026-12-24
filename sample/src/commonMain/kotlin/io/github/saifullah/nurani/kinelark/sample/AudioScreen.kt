package io.github.saifullah.nurani.kinelark.sample

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.saifullah.nurani.kinelark.KinelarkPlayer
import io.github.saifullah.nurani.kinelark.compose.Artwork
import io.github.saifullah.nurani.kinelark.compose.KinelarkPlaylist
import io.github.saifullah.nurani.kinelark.compose.ShuffleButton
import io.github.saifullah.nurani.kinelark.compose.collectAsState

/** An album. The mini player below it belongs to the app, so it stays on every tab. */
@Composable
internal fun AudioScreen(music: KinelarkPlayer, isCovered: () -> Boolean) = KinelarkPlaylist(
    player = music,
    modifier = Modifier
        .layout { measurable, constraints ->
            val list = measurable.measure(constraints)
            // Without a place it is not drawn, so the moving bars cost nothing behind the open player.
            layout(list.width, list.height) { if (!isCovered()) list.place(0, 0) }
        }
        .fillMaxSize()
        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)),
    contentPadding = PaddingValues(bottom = 12.dp),
    header = { AlbumHeader(music) },
)

@Composable
private fun AlbumHeader(music: KinelarkPlayer) = Column(Modifier.padding(start = 16.dp, top = 20.dp, end = 16.dp, bottom = 12.dp)) {
    Row(horizontalArrangement = Arrangement.spacedBy(18.dp), verticalAlignment = Alignment.CenterVertically) {
        Artwork(songs.first().metadata.artworkUri, Modifier.size(124.dp))
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Label("Goldberg Variations", Paper, 24.sp, FontWeight.Bold, maxLines = 2)
            Label("Johann Sebastian Bach", Paper, 15.sp)
            Label("Piano: Kimiko Ishizaka", Muted, 14.sp)
        }
    }
    Row(Modifier.padding(top = 16.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        val isOn by music.collectAsState { it.playWhenReady }
        Pill(if (isOn) "Pause" else "Play", isFilled = true, SampleIcons.Play.takeUnless { isOn }) {
            if (isOn) music.pause() else music.play()
        }
        ShuffleButton(music, buttonSize = 48.dp)
    }
}
