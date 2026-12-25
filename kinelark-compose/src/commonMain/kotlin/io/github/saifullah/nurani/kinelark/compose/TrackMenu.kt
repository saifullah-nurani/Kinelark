package io.github.saifullah.nurani.kinelark.compose

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import io.github.saifullah.nurani.kinelark.KinelarkPlayer
import io.github.saifullah.nurani.kinelark.PlayerState
import io.github.saifullah.nurani.kinelark.compose.internal.SettingsPanelColumn
import io.github.saifullah.nurani.kinelark.compose.internal.playerSettings

/**
 * A ready-made panel of chapters, quality, speed, audio and subtitles for the current video. Place it in
 * your own sheet, dialog or menu to give players track selection without building the list yourself.
 *
 * It follows the same [options], [colors] and [strings] as [KinelarkControls]. Tapping a choice applies
 * it and calls [onSelected], where you can close your sheet. The panel shows nothing when the video has
 * no chapters, no quality, audio or subtitle options and no speeds are offered.
 *
 * To build the list completely yourself, read `player.state.value.tracks` instead.
 *
 * @param startsWithChapters Opens the list of chapters at once, for example from a [ChapterLabel].
 * @param onSelected Called after the user picks a choice, so you can dismiss the panel.
 */
@Composable
public fun PlayerSettingsPanel(
    player: KinelarkPlayer,
    modifier: Modifier = Modifier,
    options: ControlOptions = ControlOptions(),
    colors: ControlColors = ControlColors(),
    strings: ControlStrings = ControlStrings(),
    startsWithChapters: Boolean = false,
    onSelected: () -> Unit = {},
) {
    // Only what the panel shows. Pausing or changing the volume does not touch it.
    val state by player.collectAsState { PlayerState(tracks = it.tracks, speed = it.speed) }
    val source by player.collectAsState { it.currentSource }
    val chapter by player.collectChapterAsState()
    val settings = playerSettings(player, state, source?.chapters.orEmpty(), chapter, options, strings)
    if (settings.isEmpty()) return
    SettingsPanelColumn(settings, colors, strings, onSelected, modifier, firstOpen = strings.chapters.takeIf { startsWithChapters })
}
