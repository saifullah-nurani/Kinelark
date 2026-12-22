package io.github.saifullah.nurani.kinelark.sample

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.saifullah.nurani.kinelark.CacheConfig
import io.github.saifullah.nurani.kinelark.PlayerConfig
import io.github.saifullah.nurani.kinelark.RepeatMode
import io.github.saifullah.nurani.kinelark.ResizeMode
import io.github.saifullah.nurani.kinelark.VideoSource
import io.github.saifullah.nurani.kinelark.compose.ControlOptions
import io.github.saifullah.nurani.kinelark.compose.KinelarkControls
import io.github.saifullah.nurani.kinelark.compose.KinelarkVideo
import io.github.saifullah.nurani.kinelark.compose.ScrubberShape
import io.github.saifullah.nurani.kinelark.compose.TimebarMarker
import io.github.saifullah.nurani.kinelark.compose.rememberKinelarkPlayer
import io.github.saifullah.nurani.kinelark.compose.rememberVideoViewState

private val Ink = Color(0xFF131316)
private val Raised = Color(0xFF232328)
private val Paper = Color(0xFFF3F1EC)
private val Muted = Color(0xFFA5A3A0)
private val Accent = Color(0xFFFFB020)

@Composable
fun App() {
    var screen by rememberSaveable { mutableIntStateOf(0) }
    Column(Modifier.fillMaxSize().background(Ink).windowInsetsPadding(WindowInsets.safeDrawing)) {
        Row(Modifier.padding(8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Chip("Player", screen == 0) { screen = 0 }
            Chip("Feed", screen == 1) { screen = 1 }
        }
        if (screen == 0) PlayerScreen() else FeedScreen()
    }
}

/** One player with a playlist and every feature. */
@Composable
private fun PlayerScreen() {
    var playInBackground by rememberSaveable { mutableStateOf(false) }
    var resizeMode by rememberSaveable { mutableStateOf(ResizeMode.Fit) }

    val player = rememberKinelarkPlayer(PlayerConfig(playInBackground = playInBackground)) {
        setPlaylist(demoVideos.map { it.source })
    }
    val state by player.state.collectAsState()
    val view = rememberVideoViewState(autoPictureInPicture = !playInBackground)

    KinelarkVideo(
        player = player,
        modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f),
        state = view,
        resizeMode = resizeMode,
        controls = {
            // Showing the customizable seek bar: ad markers, chapters, a diamond handle and seek buttons.
            KinelarkControls(
                player = player,
                state = view,
                options = ControlOptions(
                    showSeekButtons = true,
                    scrubber = ScrubberShape.Diamond,
                    markers = listOf(TimebarMarker(30_000), TimebarMarker(120_000)),
                    chapterBreaks = listOf(60_000, 180_000),
                ),
            )
        },
    )
    Row(Modifier.padding(8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Chip(resizeMode.name, isSelected = false) {
            resizeMode = ResizeMode.entries[(resizeMode.ordinal + 1) % ResizeMode.entries.size]
        }
        Chip("Repeat ${state.repeatMode.name.lowercase()}", state.repeatMode != RepeatMode.Off) {
            player.setRepeatMode(RepeatMode.entries[(state.repeatMode.ordinal + 1) % RepeatMode.entries.size])
        }
        Chip("Background", playInBackground) { playInBackground = !playInBackground }
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp)) {
        itemsIndexed(demoVideos) { index, video ->
            Column(
                Modifier
                    .fillMaxWidth()
                    .clickable {
                        player.skipTo(index)
                        player.play()
                    }
                    .padding(horizontal = 16.dp, vertical = 11.dp),
            ) {
                val isCurrent = index == state.currentIndex
                Label(video.source.metadata.title.orEmpty(), if (isCurrent) Accent else Paper, 16.sp, FontWeight.Medium)
                Label(if (isCurrent) "${video.note} · ${state.status}" else video.note, Muted, 13.sp)
            }
        }
    }
}

/** Many players in a list. Each one is released when it scrolls away. */
@Composable
private fun FeedScreen() {
    val videos = listOf(SINTEL, BUNNY, BIPBOP)
    LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(20.dp)) {
        items(30) { index ->
            Column {
                val player = rememberKinelarkPlayer(PlayerConfig(mixWithOthers = true, cache = CacheConfig())) {
                    setSource(VideoSource(videos[index % videos.size], startPositionMs = 5_000))
                    setMuted(true)
                    setRepeatMode(RepeatMode.One)
                    play()
                }
                KinelarkVideo(player, Modifier.fillMaxWidth().aspectRatio(16f / 9f))
                Box(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) { Label("Post ${index + 1}", Paper, 15.sp) }
            }
        }
    }
}

@Composable
private fun Chip(text: String, isSelected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .heightIn(min = 40.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(if (isSelected) Accent else Raised)
            .selectable(isSelected, role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center,
    ) {
        Label(text, if (isSelected) Ink else Paper, 14.sp, FontWeight.Medium)
    }
}

@Composable
private fun Label(text: String, color: Color, size: TextUnit, weight: FontWeight = FontWeight.Normal) =
    BasicText(text, style = TextStyle(color = color, fontSize = size, fontWeight = weight))
