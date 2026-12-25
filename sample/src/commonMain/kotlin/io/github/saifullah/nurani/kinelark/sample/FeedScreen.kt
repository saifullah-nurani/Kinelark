package io.github.saifullah.nurani.kinelark.sample

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.saifullah.nurani.kinelark.CacheConfig
import io.github.saifullah.nurani.kinelark.PlayerConfig
import io.github.saifullah.nurani.kinelark.RepeatMode
import io.github.saifullah.nurani.kinelark.VideoSource
import io.github.saifullah.nurani.kinelark.compose.KinelarkVideo
import io.github.saifullah.nurani.kinelark.compose.MuteButton
import io.github.saifullah.nurani.kinelark.compose.rememberKinelarkPlayer

private class Post(val film: VideoSource, val startMs: Long, val text: String)

private val posts = listOf(
    Post(films.first { it.uri == SINTEL }, 14_000L, "A girl looks for her dragon"),
    Post(films.first { it.uri == BUNNY }, 60_000L, "One rabbit against three bullies"),
    Post(films.first { it.uri == STEEL }, 95_000L, "Amsterdam, the future, robots"),
)

/** Many players in a list, each with only a sound button. A player is released when it scrolls away. */
@Composable
internal fun FeedScreen() = LazyColumn(
    Modifier
        .fillMaxSize()
        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)),
    contentPadding = PaddingValues(16.dp),
    verticalArrangement = Arrangement.spacedBy(16.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
) {
    items(30) { index ->
        val post = posts[index % posts.size]
        val player = rememberKinelarkPlayer(PlayerConfig(mixWithOthers = true, cache = CacheConfig())) {
            setSource(VideoSource(post.film.uri, startPositionMs = post.startMs))
            setMuted(true)
            setRepeatMode(RepeatMode.One)
            play()
        }
        Column(Modifier.widthIn(max = 640.dp).clip(RoundedCornerShape(16.dp)).background(Raised)) {
            KinelarkVideo(
                player = player,
                modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f),
                poster = { Poster(post.film) },
                controls = null,
            )
            Row(Modifier.padding(start = 16.dp, top = 4.dp, end = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { Label(post.text, Paper, 15.sp, FontWeight.Medium, maxLines = 2) }
                MuteButton(player)
            }
        }
    }
}
