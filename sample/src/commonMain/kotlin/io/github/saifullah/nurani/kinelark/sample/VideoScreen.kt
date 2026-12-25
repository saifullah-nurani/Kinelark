package io.github.saifullah.nurani.kinelark.sample

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.selectable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.saifullah.nurani.kinelark.KinelarkPlayer
import io.github.saifullah.nurani.kinelark.PlayerConfig
import io.github.saifullah.nurani.kinelark.ResizeMode
import io.github.saifullah.nurani.kinelark.compose.ControlOptions
import io.github.saifullah.nurani.kinelark.compose.KinelarkControls
import io.github.saifullah.nurani.kinelark.compose.KinelarkVideo
import io.github.saifullah.nurani.kinelark.compose.collectAsState
import io.github.saifullah.nurani.kinelark.compose.rememberKinelarkPlayer
import io.github.saifullah.nurani.kinelark.compose.rememberVideoViewState

/** One player with a playlist and every feature. */
@Composable
internal fun VideoScreen(music: KinelarkPlayer) {
    var playsInBackground by rememberSaveable { mutableStateOf(false) }
    var resizeMode by rememberSaveable { mutableStateOf(ResizeMode.Fit) }
    val player = rememberKinelarkPlayer(PlayerConfig(playInBackground = playsInBackground)) { setPlaylist(films) }
    val view = rememberVideoViewState(autoPictureInPicture = !playsInBackground)
    OneAtATime(player, music)

    // Turning the phone moves the video to another place without loading it again.
    val video = remember(player) {
        movableContentOf<Modifier> { modifier ->
            KinelarkVideo(
                player = player,
                modifier = modifier.aspectRatio(16f / 9f),
                state = view,
                resizeMode = resizeMode,
                poster = {
                    val film by player.collectAsState { it.currentSource }
                    Poster(film)
                },
                controls = { KinelarkControls(player, view, options = ControlOptions(showSeekButtons = true)) },
            )
        }
    }
    val list: @Composable (Modifier) -> Unit = { modifier ->
        LazyColumn(modifier, contentPadding = PaddingValues(bottom = 12.dp)) {
            item {
                Row(Modifier.padding(horizontal = 16.dp, vertical = 14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Pill("Picture: ${resizeMode.name}", isFilled = false) {
                        resizeMode = ResizeMode.entries[(resizeMode.ordinal + 1) % ResizeMode.entries.size]
                    }
                    Pill("Background play", isFilled = playsInBackground) { playsInBackground = !playsInBackground }
                }
            }
            films(player)
        }
    }
    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)),
    ) {
        if (maxWidth > maxHeight) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                video(Modifier.weight(1.4f))
                list(Modifier.weight(1f).background(Ink))
            }
        } else {
            Column {
                video(Modifier.fillMaxWidth())
                list(Modifier.weight(1f).background(Ink))
            }
        }
    }
}

private fun LazyListScope.films(player: KinelarkPlayer) = itemsIndexed(films) { index, film ->
    val isCurrent by player.collectAsState { it.currentIndex == index }
    Row(
        Modifier
            .fillMaxWidth()
            .selectable(isCurrent, role = Role.Button) {
                player.skipTo(index)
                player.play()
            }
            .padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Thumbnail(film, Modifier.size(width = 120.dp, height = 68.dp))
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Label(film.metadata.title.orEmpty(), if (isCurrent) Accent else Paper, 16.sp, FontWeight.Medium, maxLines = 2)
            Label(film.metadata.artist.orEmpty(), Muted, 13.sp)
        }
    }
}
