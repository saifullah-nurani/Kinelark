package io.github.saifullah.nurani.kinelark.compose

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.saifullah.nurani.kinelark.KinelarkPlayer
import io.github.saifullah.nurani.kinelark.compose.internal.ArtworkCache
import io.github.saifullah.nurani.kinelark.compose.internal.Icons
import io.github.saifullah.nurani.kinelark.compose.internal.ImageLoader
import io.github.saifullah.nurani.kinelark.compose.internal.asBackgroundLike
import io.github.saifullah.nurani.kinelark.compose.internal.mainColor
import io.github.saifullah.nurani.kinelark.compose.internal.rememberImageLoader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The cover of the current item of [player], from `VideoMetadata.artworkUri`.
 *
 * To load covers with your own image library, put its image in the `artwork` slot of [KinelarkAudio],
 * [KinelarkMiniPlayer] or [KinelarkPlaylist] instead.
 *
 * @param placeholder Shown without a cover, and while it loads. By default a music note, so change it for films.
 */
@Composable
public fun Artwork(
    player: KinelarkPlayer,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(12.dp),
    colors: ControlColors = ControlColors(),
    contentDescription: String? = null,
    placeholder: @Composable BoxScope.() -> Unit = { MusicNote(colors) },
) {
    val uri by player.collectAsState { it.currentSource?.metadata?.artworkUri }
    Artwork(uri, modifier, shape, colors, contentDescription, placeholder)
}

/**
 * The cover at [uri], which can be a web address or a file. It also works for the thumbnail of a film.
 *
 * @param placeholder Shown without a cover, and while it loads. By default a music note, so change it for films.
 */
@Composable
public fun Artwork(
    uri: String?,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(12.dp),
    colors: ControlColors = ControlColors(),
    contentDescription: String? = null,
    placeholder: @Composable BoxScope.() -> Unit = { MusicNote(colors) },
) {
    BoxWithConstraints(
        modifier
            .clip(shape)
            .semantics { if (contentDescription != null) this.contentDescription = contentDescription },
        contentAlignment = Alignment.Center,
    ) {
        // Lists get a small copy, so many covers fit into memory.
        val isSmall = maxWidth < 80.dp
        val image by rememberArtwork(uri, if (isSmall) ArtworkCache.SMALL_PX else ArtworkCache.LARGE_PX)
        AnimatedContent(
            targetState = image,
            // A new cover fades in on top of the last one. If both faded, the background would shine through.
            transitionSpec = {
                val exit = if (targetState == null) fadeOut(tween(250)) else ExitTransition.KeepUntilTransitionsFinished
                fadeIn(tween(250)) togetherWith exit using null
            },
            contentAlignment = Alignment.Center,
            label = "artwork",
        ) { cover ->
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                if (cover != null) {
                    Image(cover, contentDescription = null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                } else {
                    placeholder()
                }
            }
        }
    }
}

@Composable
private fun MusicNote(colors: ControlColors) =
    Box(Modifier.fillMaxSize().background(colors.content.copy(alpha = 0.1f)), contentAlignment = Alignment.Center) {
        Image(
            Icons.Note,
            contentDescription = null,
            Modifier.fillMaxSize(0.4f),
            colorFilter = ColorFilter.tint(colors.content.copy(alpha = 0.45f)),
        )
    }

/**
 * A background colour that fits the cover of the current item, or [fallback] while there is none. It is
 * about as dark or light as [fallback], so the same text colour works on both.
 */
@Composable
public fun rememberArtworkColor(player: KinelarkPlayer, fallback: Color = ControlColors().menu): State<Color> {
    val uri by player.collectAsState { it.currentSource?.metadata?.artworkUri }
    val image by rememberArtwork(uri, ArtworkCache.SMALL_PX)
    return produceState(fallback, image, fallback) {
        value = image?.let { withContext(Dispatchers.Default) { it.mainColor().asBackgroundLike(fallback) } } ?: fallback
    }
}

/**
 * Null while it loads, or when it cannot be read. The cover before it stays for a moment, so nothing
 * flashes between two songs, but not for long because it belongs to another song.
 */
@Composable
internal fun rememberArtwork(uri: String?, sizePx: Int, loader: ImageLoader = rememberImageLoader()): State<ImageBitmap?> {
    val image = remember { mutableStateOf(uri?.let { ArtworkCache.find(it, sizePx) }) }
    LaunchedEffect(uri, sizePx, loader) {
        val waiting = launch {
            delay(300)
            image.value = null
        }
        val cover = uri?.let { ArtworkCache.load(it, sizePx, loader) }
        waiting.cancel()
        image.value = cover
    }
    return image
}
