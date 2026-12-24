package io.github.saifullah.nurani.kinelark.sample

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.clickable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.saifullah.nurani.kinelark.ContentType
import io.github.saifullah.nurani.kinelark.KinelarkPlayer
import io.github.saifullah.nurani.kinelark.PlayerConfig
import io.github.saifullah.nurani.kinelark.compose.KinelarkAudio
import io.github.saifullah.nurani.kinelark.compose.KinelarkMiniPlayer
import io.github.saifullah.nurani.kinelark.compose.collectAsState
import io.github.saifullah.nurani.kinelark.compose.rememberKinelarkPlayer
import kotlinx.coroutines.launch

private enum class Tab(val label: String, val icon: ImageVector) {
    Video("Video", SampleIcons.Video),
    Audio("Audio", SampleIcons.Audio),
    Feed("Feed", SampleIcons.Feed),
    Styles("Styles", SampleIcons.Styles),
}

@Composable
fun App() {
    var tab by rememberSaveable { mutableStateOf(Tab.Video) }
    var isPlayerOpen by rememberSaveable { mutableStateOf(false) }
    var hasPlayedMusic by rememberSaveable { mutableStateOf(false) }
    val screens = rememberSaveableStateHolder()
    // How far the player is below the screen: 0 is open and 1 is closed.
    val sheet = remember { Animatable(if (isPlayerOpen) 0f else 1f) }
    val isCovered by remember { derivedStateOf { sheet.value == 0f } }

    // Lives above the tabs, so the music goes on while the user looks around.
    val music = rememberKinelarkPlayer(PlayerConfig(contentType = ContentType.Music, playInBackground = true)) {
        setPlaylist(songs)
    }
    val isMusicOn by music.collectAsState { it.playWhenReady }
    if (isMusicOn) hasPlayedMusic = true

    Box(Modifier.fillMaxSize().background(Ink)) {
        // A screen reader must not find what lies behind the open player.
        Column(if (isPlayerOpen) Modifier.clearAndSetSemantics { } else Modifier) {
            Box(Modifier.weight(1f)) {
                screens.SaveableStateProvider(tab) {
                    when (tab) {
                        Tab.Video -> VideoScreen(music)
                        Tab.Audio -> AudioScreen(music, isCovered = { isCovered })
                        Tab.Feed -> FeedScreen()
                        Tab.Styles -> StylesScreen(music)
                    }
                }
            }
            Column(Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))) {
                if (tab == Tab.Audio || (hasPlayedMusic && tab != Tab.Styles)) {
                    KinelarkMiniPlayer(music, Modifier.padding(horizontal = 8.dp), onClick = { isPlayerOpen = true })
                }
                Tabs(tab, onSelect = { tab = it })
            }
        }
        Sheet(isPlayerOpen, sheet, onClose = { isPlayerOpen = false }) {
            KinelarkAudio(
                player = music,
                modifier = Modifier.fillMaxSize(),
                contentModifier = Modifier.safeDrawingPadding(),
                header = {
                    Box(
                        Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button) { isPlayerOpen = false },
                        contentAlignment = Alignment.Center,
                    ) {
                        Glyph(SampleIcons.Down, Paper, label = "Close")
                    }
                    Label("Goldberg Variations", Paper, 14.sp, FontWeight.SemiBold, Modifier.weight(1f).padding(horizontal = 4.dp))
                },
            )
        }
    }
}

/** Only one of them may be heard. The one that started last wins. When both are on at the start, it is [second]. */
@Composable
internal fun OneAtATime(first: KinelarkPlayer, second: KinelarkPlayer) {
    val isFirstOn by first.collectAsState { it.playWhenReady }
    val isSecondOn by second.collectAsState { it.playWhenReady }
    LaunchedEffect(isSecondOn) { if (isSecondOn) first.pause() }
    // The line above may have paused it a moment ago, so this asks the player itself.
    LaunchedEffect(isFirstOn) { if (first.state.value.playWhenReady) second.pause() }
}

@Composable
private fun Tabs(current: Tab, onSelect: (Tab) -> Unit) = Row(Modifier.fillMaxWidth()) {
    for (tab in Tab.entries) {
        val isSelected = tab == current
        val color = if (isSelected) Accent else Muted
        Column(
            Modifier
                .weight(1f)
                .heightIn(min = 60.dp)
                .selectable(isSelected, role = Role.Tab) { onSelect(tab) }
                .padding(vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Glyph(tab.icon, color)
            Spacer(Modifier.size(4.dp))
            Label(tab.label, color, 12.sp, FontWeight.Medium)
        }
    }
}

/** Slides up over everything. Pulling it down or going back closes it. */
@Composable
private fun Sheet(
    isOpen: Boolean,
    offset: Animatable<Float, AnimationVector1D>,
    onClose: () -> Unit,
    content: @Composable () -> Unit,
) {
    var height by remember { mutableFloatStateOf(1f) }
    val scope = rememberCoroutineScope()
    val isVisible by remember { derivedStateOf { offset.value < 1f } }

    LaunchedEffect(isOpen) { offset.animateTo(if (isOpen) 0f else 1f, tween(300, easing = FastOutSlowInEasing)) }
    if (!isVisible && !isOpen) return
    if (isOpen) OnBack(onClose)

    val drag = rememberDraggableState { delta ->
        scope.launch { offset.snapTo((offset.value + delta / height).coerceIn(0f, 1f)) }
    }
    Box(
        Modifier
            .fillMaxSize()
            .onSizeChanged { height = it.height.coerceAtLeast(1).toFloat() }
            .graphicsLayer { translationY = offset.value * size.height }
            .draggable(drag, Orientation.Vertical, onDragStopped = { velocity ->
                if (offset.value > 0.25f || velocity > 1_500f) onClose() else offset.animateTo(0f, tween(200))
            }),
    ) {
        content()
    }
}

/** Runs [action] for the back button or gesture of Android. */
@Composable
internal expect fun OnBack(action: () -> Unit)
