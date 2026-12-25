package io.github.saifullah.nurani.kinelark.sample

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.saifullah.nurani.kinelark.KinelarkPlayer
import io.github.saifullah.nurani.kinelark.compose.AudioOptions
import io.github.saifullah.nurani.kinelark.compose.ControlColors
import io.github.saifullah.nurani.kinelark.compose.KinelarkAudio
import io.github.saifullah.nurani.kinelark.compose.MarkerKind
import io.github.saifullah.nurani.kinelark.compose.MuteButton
import io.github.saifullah.nurani.kinelark.compose.NextButton
import io.github.saifullah.nurani.kinelark.compose.PlayPauseButton
import io.github.saifullah.nurani.kinelark.compose.RepeatButton
import io.github.saifullah.nurani.kinelark.compose.ScrubberShape
import io.github.saifullah.nurani.kinelark.compose.SpeedButton
import io.github.saifullah.nurani.kinelark.compose.TimeLabel
import io.github.saifullah.nurani.kinelark.compose.Timebar
import io.github.saifullah.nurani.kinelark.compose.TimebarAnimation
import io.github.saifullah.nurani.kinelark.compose.TimebarDefaults
import io.github.saifullah.nurani.kinelark.compose.TimebarMarker
import io.github.saifullah.nurani.kinelark.compose.collectProgressAsState

private val Coral = Color(0xFFF0806A)
private val Mint = Color(0xFF7CC8A2)
private val Sky = Color(0xFF8EA2E8)

private val Ring = ScrubberShape.Custom { color, center, radius ->
    drawCircle(Raised, radius, center)
    drawCircle(color, radius * 0.8f, center, style = Stroke(radius * 0.4f))
}

/** Parts of the library on their own, each in another style. All of them control the same song. */
@Composable
internal fun StylesScreen(music: KinelarkPlayer) = Column(
    Modifier
        .fillMaxSize()
        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
        .verticalScroll(rememberScrollState())
        .padding(16.dp),
    verticalArrangement = Arrangement.spacedBy(16.dp),
) {
    Label("Styles", Paper, 28.sp, FontWeight.Bold)

    // At the same places in every song, whether it is long or short.
    val durationMs by music.collectProgressAsState { it.durationMs }
    val adBreaks = remember(durationMs) { places(durationMs, 0.2, 0.5, 0.8).map { TimebarMarker(it) } }
    val highlights = remember(durationMs) { places(durationMs, 0.12, 0.37, 0.7).map { TimebarMarker(it, MarkerKind.Highlight) } }
    val chapters = remember(durationMs) { places(durationMs, 0.17, 0.4, 0.63, 0.83) }

    Column(Modifier.clip(RoundedCornerShape(20.dp)).background(Raised).padding(horizontal = 10.dp, vertical = 14.dp)) {
        Bar("Circle") { Timebar(music) }
        Bar("Pill with ad breaks") {
            Timebar(music, scrubber = ScrubberShape.Pill, markers = adBreaks, colors = TimebarDefaults.colors(played = Coral))
        }
        Bar("Diamond with chapters") {
            Timebar(music, scrubber = ScrubberShape.Diamond, chapterBreaks = chapters, colors = TimebarDefaults.colors(played = Mint))
        }
        Bar("Square with highlights") {
            Timebar(music, scrubber = ScrubberShape.Square, markers = highlights, animation = TimebarAnimation.Pop)
        }
        Bar("Drawn by the app") { Timebar(music, scrubber = Ring, colors = TimebarDefaults.colors(played = Sky)) }
        Bar("Without a handle") { Timebar(music, scrubber = ScrubberShape.None, animation = TimebarAnimation.Expand) }
    }

    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Raised).padding(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PlayPauseButton(music, buttonSize = 52.dp, iconSize = 28.dp)
        NextButton(music)
        TimeLabel(music, Modifier.padding(start = 6.dp))
        Spacer(Modifier.weight(1f))
        SpeedButton(music)
        RepeatButton(music)
        MuteButton(music)
    }

    KinelarkAudio(
        player = music,
        modifier = Modifier.fillMaxWidth().height(252.dp).clip(RoundedCornerShape(20.dp)),
        options = AudioOptions.Speech.copy(showArtwork = false),
        colors = ControlColors.Light,
        contentModifier = Modifier.padding(top = 14.dp),
    )
}

private fun places(durationMs: Long, vararg fractions: Double): List<Long> =
    if (durationMs <= 0L) emptyList() else fractions.map { (it * durationMs).toLong() }

@Composable
private fun Bar(title: String, content: @Composable () -> Unit) = Column {
    Label(title, Muted, 13.sp, modifier = Modifier.padding(horizontal = 10.dp))
    content()
}
