package io.github.saifullah.nurani.kinelark.compose

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import io.github.saifullah.nurani.kinelark.KinelarkPlayer
import io.github.saifullah.nurani.kinelark.compose.internal.SettingsPanelColumn
import io.github.saifullah.nurani.kinelark.compose.internal.playerSettings

/**
 * A ready-made panel of quality, speed, audio and subtitle choices for the current video. Place it in
 * your own sheet, dialog or menu to give players track selection without building the list yourself.
 *
 * It follows the same [options], [colors] and [strings] as [KinelarkControls]. Tapping a choice applies
 * it and calls [onSelected], where you can close your sheet. The panel shows nothing when the video has
 * no quality, audio or subtitle options and no speeds are offered.
 *
 * To build the list completely yourself, read `player.state.value.tracks` instead.
 *
 * @param onSelected Called after the user picks a choice, so you can dismiss the panel.
 */
@Composable
public fun PlayerSettingsPanel(
    player: KinelarkPlayer,
    modifier: Modifier = Modifier,
    options: ControlOptions = ControlOptions(),
    colors: ControlColors = ControlColors(),
    strings: ControlStrings = ControlStrings(),
    onSelected: () -> Unit = {},
) {
    val state by player.state.collectAsState()
    val settings = playerSettings(player, state, options, strings)
    if (settings.isEmpty()) return
    SettingsPanelColumn(settings, colors, strings, onSelected, modifier)
}
