package io.github.saifullah.nurani.kinelark.compose

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.structuralEqualityPolicy
import io.github.saifullah.nurani.kinelark.Chapter
import io.github.saifullah.nurani.kinelark.KinelarkPlayer
import io.github.saifullah.nurani.kinelark.PlaybackProgress
import io.github.saifullah.nurani.kinelark.PlayerState
import kotlinx.coroutines.flow.StateFlow

/**
 * One part of [KinelarkPlayer.state] as Compose state.
 *
 * `player.state.collectAsState()` recomposes the caller on every change of anything. This recomposes it
 * only when the selected part is different:
 *
 * ```kotlin
 * val isPlaying by player.collectAsState { it.isPlaying }
 * ```
 */
@Composable
public fun <T> KinelarkPlayer.collectAsState(select: (PlayerState) -> T): State<T> = state.collectPart(select)

/**
 * One part of [KinelarkPlayer.progress] as Compose state. The position changes several times a second, so
 * select what is really on screen:
 *
 * ```kotlin
 * val seconds by player.collectProgressAsState { it.positionMs / 1_000 }
 * ```
 */
@Composable
public fun <T> KinelarkPlayer.collectProgressAsState(select: (PlaybackProgress) -> T): State<T> =
    progress.collectPart(select)

/**
 * The chapter that plays now, or null when the video has none or still loads. It changes only when the next chapter begins.
 *
 * @param timebar Gives the chapter below the finger while the user drags on a [Timebar] with this state.
 */
@Composable
public fun KinelarkPlayer.collectChapterAsState(timebar: TimebarState? = null): State<Chapter?> {
    val source = collectAsState { it.currentSource }
    return collectProgressAsState { progress ->
        val position = timebar?.shownPosition(progress) ?: progress.positionMs
        // Together with the time. Before that, the position may still belong to the last video.
        source.value?.takeIf { progress.durationMs > 0 }?.chapterAt(position)
    }
}

@Composable
private fun <S, T> StateFlow<S>.collectPart(select: (S) -> T): State<T> {
    val flow = this
    val whole = remember(flow) { mutableStateOf(flow.value) }
    LaunchedEffect(flow) { flow.collect { whole.value = it } }
    val currentSelect by rememberUpdatedState(select)
    // Without the policy, lists and other derived states that read this one would start again for equal values.
    return remember(flow) { derivedStateOf(structuralEqualityPolicy()) { currentSelect(whole.value) } }
}
