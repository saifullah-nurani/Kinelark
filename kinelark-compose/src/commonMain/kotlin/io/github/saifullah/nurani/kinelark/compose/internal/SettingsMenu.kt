package io.github.saifullah.nurani.kinelark.compose.internal

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.saifullah.nurani.kinelark.Chapter
import io.github.saifullah.nurani.kinelark.KinelarkPlayer
import io.github.saifullah.nurani.kinelark.PlayerState
import io.github.saifullah.nurani.kinelark.VideoQuality
import io.github.saifullah.nurani.kinelark.compose.ControlColors
import io.github.saifullah.nurani.kinelark.compose.ControlOptions
import io.github.saifullah.nurani.kinelark.compose.ControlStrings
import io.github.saifullah.nurani.kinelark.compose.PlayerSettingsPanel

/** @property detail Short text at the end of the row, such as the time of a chapter. */
internal class Choice(val label: String, val isSelected: Boolean, val detail: String? = null, val select: () -> Unit)

internal class Setting(val title: String, val value: String, val choices: List<Choice>)

internal fun hasSettings(state: PlayerState, options: ControlOptions): Boolean =
    options.speeds.isNotEmpty() || state.currentSource?.chapters.orEmpty().isNotEmpty() || state.tracks.run { video.size > 1 || audio.size > 1 || subtitles.isNotEmpty() }

internal fun playerSettings(
    player: KinelarkPlayer,
    state: PlayerState,
    chapters: List<Chapter>,
    chapter: Chapter?,
    options: ControlOptions,
    strings: ControlStrings,
): List<Setting> = buildList {
    fun add(title: String, choices: List<Choice>, value: String = choices.firstOrNull { it.isSelected }?.label.orEmpty()) {
        this += Setting(title, value, choices)
    }
    if (chapters.isNotEmpty()) {
        val choices = chapters.sortedBy { it.startMs }.map { Choice(it.title, it == chapter, formatTime(it.startMs)) { player.seekTo(it.startMs) } }
        add(strings.chapters, choices)
    }
    val tracks = state.tracks
    if (tracks.video.size > 1) {
        val quality = tracks.quality
        val auto = Choice(strings.auto, quality is VideoQuality.Auto) { player.setQuality(VideoQuality.Auto) }
        val fixed = tracks.video.distinctBy { it.label }.map { track ->
            Choice(track.label, quality is VideoQuality.Fixed && tracks.video.firstOrNull { it.id == quality.trackId }?.label == track.label) {
                player.setQuality(VideoQuality.Fixed(track.id))
            }
        }
        val limit = (quality as? VideoQuality.Limit)?.maxHeight?.let { "≤ ${it}p" }
        val choices = listOf(auto) + fixed
        add(strings.quality, choices, limit ?: choices.firstOrNull { it.isSelected }?.label.orEmpty())
    }
    if (options.speeds.isNotEmpty()) {
        fun label(speed: Float) = if (speed == 1f) strings.normalSpeed else formatSpeed(speed)
        add(strings.speed, options.speeds.map { Choice(label(it), it == state.speed) { player.setSpeed(it) } }, label(state.speed))
    }
    if (tracks.audio.size > 1) {
        add(strings.audio, tracks.audio.map { Choice(it.label, it.id == tracks.selectedAudioId) { player.selectAudioTrack(it.id) } })
    }
    if (tracks.subtitles.isNotEmpty()) {
        val off = Choice(strings.off, tracks.selectedSubtitleId == null) { player.selectSubtitle(null) }
        add(strings.subtitles, listOf(off) + tracks.subtitles.map { Choice(it.label, it.id == tracks.selectedSubtitleId) { player.selectSubtitle(it.id) } })
    }
}

/** The menu over the video. [modifier] keeps it away from the edges of the screen. */
@Composable
internal fun SettingsMenu(
    player: KinelarkPlayer,
    options: ControlOptions,
    colors: ControlColors,
    strings: ControlStrings,
    modifier: Modifier,
    startsWithChapters: Boolean,
    onClose: () -> Unit,
) {
    BackHandler(onClose)
    // A tap outside closes the menu.
    Box(
        Modifier
            .fillMaxSize()
            .semantics {
                contentDescription = strings.close
                onClick {
                    onClose()
                    true
                }
            }
            .pointerInput(Unit) { detectTapGestures { onClose() } },
    )
    Box(modifier.fillMaxSize().padding(8.dp), contentAlignment = Alignment.BottomEnd) {
        PlayerSettingsPanel(player, Modifier, options, colors, strings, startsWithChapters, onSelected = onClose)
    }
}

/** The card that lists the settings and their choices. Shared by the built-in menu and the public panel. */
@Composable
internal fun SettingsPanelColumn(
    settings: List<Setting>,
    colors: ControlColors,
    strings: ControlStrings,
    onSelected: () -> Unit,
    modifier: Modifier = Modifier,
    firstOpen: String? = null,
) {
    var openTitle by remember(firstOpen) { mutableStateOf(firstOpen) }
    val open = settings.firstOrNull { it.title == openTitle }
    val indication = remember(colors) { PressIndication(colors.content, RectangleShape, WIDE_PRESSED_ALPHA) }
    if (open != null) BackHandler { openTitle = null }
    // A long list opens with the current choice in view.
    val rowHeight = with(LocalDensity.current) { 44.dp.roundToPx() }
    val scroll = remember(openTitle) {
        val selected = open?.choices?.indexOfFirst { it.isSelected } ?: 0
        ScrollState(((selected - 1) * rowHeight).coerceAtLeast(0))
    }

    Column(
        modifier
            .widthIn(max = 260.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(colors.menu)
            .pointerInput(Unit) { detectTapGestures { } }
            .verticalScroll(scroll)
            .padding(vertical = 4.dp),
    ) {
        if (open == null) {
            for (setting in settings) {
                val row = Modifier.clickable(null, indication, role = Role.Button) { openTitle = setting.title }
                MenuRow(setting.title, colors, value = setting.value, row)
            }
        } else {
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 44.dp)
                    .clickable(null, indication, onClickLabel = strings.back, role = Role.Button) { openTitle = null }
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.ArrowBack, colors.content, 20.dp)
                Spacer(Modifier.width(12.dp))
                BasicText(open.title, style = TextStyle(color = colors.content, fontSize = 15.sp, fontWeight = FontWeight.SemiBold))
            }
            for (choice in open.choices) {
                val row = Modifier.selectable(choice.isSelected, null, indication, role = Role.RadioButton) {
                    choice.select()
                    openTitle = null
                    onSelected()
                }
                MenuRow(choice.label, colors, value = null, row, isSelected = choice.isSelected, detail = choice.detail)
            }
        }
    }
}

@Composable
private fun MenuRow(text: String, colors: ControlColors, value: String?, modifier: Modifier, isSelected: Boolean = false, detail: String? = null) {
    Row(modifier.fillMaxWidth().heightIn(min = 44.dp).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        if (value == null) {
            Box(Modifier.size(20.dp)) {
                if (isSelected) Icon(Icons.Check, colors.accent, 20.dp)
            }
            Spacer(Modifier.width(12.dp))
        }
        BasicText(text, Modifier.weight(1f), style = TextStyle(color = colors.content, fontSize = 15.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (detail != null) {
            BasicText(
                text = detail,
                modifier = Modifier.padding(start = 12.dp),
                style = TextStyle(color = colors.content.copy(alpha = 0.7f), fontSize = 14.sp, fontFeatureSettings = "tnum"),
                maxLines = 1,
            )
        }
        if (value != null) {
            BasicText(
                text = value,
                modifier = Modifier.padding(start = 12.dp, end = 4.dp).widthIn(max = 110.dp),
                style = TextStyle(color = colors.content.copy(alpha = 0.7f), fontSize = 14.sp),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Icon(Icons.ChevronRight, colors.content.copy(alpha = 0.7f), 16.dp)
        }
    }
}
