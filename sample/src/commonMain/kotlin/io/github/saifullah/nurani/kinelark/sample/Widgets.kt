package io.github.saifullah.nurani.kinelark.sample

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.saifullah.nurani.kinelark.VideoSource
import io.github.saifullah.nurani.kinelark.compose.Artwork

internal val Ink = Color(0xFF131316)
internal val Raised = Color(0xFF232328)
internal val Paper = Color(0xFFF3F1EC)
internal val Muted = Color(0xFFA5A3A0)
internal val Accent = Color(0xFFFFB020)

@Composable
internal fun Label(
    text: String,
    color: Color = Paper,
    size: TextUnit = 14.sp,
    weight: FontWeight = FontWeight.Normal,
    modifier: Modifier = Modifier,
    maxLines: Int = 1,
) = BasicText(
    text = text,
    modifier = modifier,
    style = TextStyle(color = color, fontSize = size, fontWeight = weight),
    maxLines = maxLines,
    overflow = TextOverflow.Ellipsis,
)

@Composable
internal fun Pill(text: String, isFilled: Boolean, icon: ImageVector? = null, onClick: () -> Unit) {
    val color = if (isFilled) Ink else Paper
    Row(
        Modifier
            .heightIn(min = 44.dp)
            .clip(RoundedCornerShape(22.dp))
            .background(if (isFilled) Accent else Raised)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 18.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) Glyph(icon, color, 20.dp)
        Label(text, color, 15.sp, FontWeight.SemiBold)
    }
}

/** The picture of a film until it starts. It has the shape of the films, so in fullscreen nothing is cut off. */
@Composable
internal fun BoxScope.Poster(film: VideoSource?) = Artwork(
    uri = film?.metadata?.artworkUri,
    modifier = Modifier.align(Alignment.Center).aspectRatio(16f / 9f),
    shape = RectangleShape,
    placeholder = {},
)

@Composable
internal fun Thumbnail(film: VideoSource, modifier: Modifier) = Artwork(
    uri = film.metadata.artworkUri,
    modifier = modifier,
    shape = RoundedCornerShape(8.dp),
    placeholder = { Box(Modifier.fillMaxSize().background(Raised)) },
)

@Composable
internal fun Glyph(icon: ImageVector, color: Color, size: Dp = 24.dp, label: String? = null) =
    Image(icon, label, Modifier.size(size), colorFilter = ColorFilter.tint(color))

internal object SampleIcons {
    val Video = icon("M5 5h14a2 2 0 0 1 2 2v10a2 2 0 0 1 -2 2h-14a2 2 0 0 1 -2 -2v-10a2 2 0 0 1 2 -2z M10.2 9.2v5.6l4.8 -2.8z")
    val Audio = icon("M9 17.5a2.5 2.5 0 1 1 -5 0a2.5 2.5 0 1 1 5 0v-11l11 -2.5v11 M20 15a2.5 2.5 0 1 1 -5 0a2.5 2.5 0 1 1 5 0")
    val Feed = icon("M5 4h14a1.5 1.5 0 0 1 1.5 1.5v4a1.5 1.5 0 0 1 -1.5 1.5h-14a1.5 1.5 0 0 1 -1.5 -1.5v-4a1.5 1.5 0 0 1 1.5 -1.5z M5 14.5h14 M5 19h9")
    val Styles = icon("M4 7h9 M19 7h1 M4 17h1 M11 17h9 M13.5 7a2.5 2.5 0 1 0 5 0a2.5 2.5 0 1 0 -5 0 M5.5 17a2.5 2.5 0 1 0 5 0a2.5 2.5 0 1 0 -5 0")
    val Down = icon("M5.5 9l6.5 6.5l6.5 -6.5")
    val Play = icon("M7.5 5.2v13.6l11 -6.8z", isFilled = true)

    private fun icon(path: String, isFilled: Boolean = false) = ImageVector.Builder(defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f).addPath(
        pathData = addPathNodes(path),
        fill = if (isFilled) SolidColor(Color.White) else null,
        stroke = SolidColor(Color.White),
        strokeLineWidth = 2f,
        strokeLineCap = StrokeCap.Round,
        strokeLineJoin = StrokeJoin.Round,
    ).build()
}
