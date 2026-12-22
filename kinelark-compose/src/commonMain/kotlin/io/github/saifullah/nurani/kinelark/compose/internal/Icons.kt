package io.github.saifullah.nurani.kinelark.compose.internal

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/** The icons of the controls, drawn on a 24 x 24 grid with 2 wide lines. */
internal object Icons {
    val Play = icon("Play", fill = "M7 4.5v15l12.5 -7.5z")
    val Pause = icon("Pause", fill = "M6 5h4v14h-4z M14 5h4v14h-4z")
    val Replay = icon("Replay", stroke = "M5 12a7 7 0 1 0 2.4 -5.3 M7 2.8v4.2h4.2")
    val Next = icon("Next", fill = "M5.5 5v14l9.5 -7z M16.5 5h2.5v14h-2.5z")
    val Previous = icon("Previous", fill = "M18.5 5v14l-9.5 -7z M5 5h2.5v14h-2.5z")
    val Back10 = icon("Back", stroke = "M11 6l-6 6l6 6 M19 6l-6 6l6 6")
    val Forward10 = icon("Forward", stroke = "M5 6l6 6l-6 6 M13 6l6 6l-6 6")
    val Sound = icon("Sound", fill = SPEAKER, stroke = "M15 9.2a4 4 0 0 1 0 5.6 M17.6 6.6a7.6 7.6 0 0 1 0 10.8")
    val Muted = icon("Muted", fill = SPEAKER, stroke = "M15.5 9.5l5 5 M20.5 9.5l-5 5")
    val Settings = icon(
        "Settings",
        stroke = "M4 7h8 M17 7h3 M4 17h3 M12 17h8 M12.5 7a2.2 2.2 0 1 0 4.4 0a2.2 2.2 0 1 0 -4.4 0 " +
            "M7.3 17a2.2 2.2 0 1 0 4.4 0a2.2 2.2 0 1 0 -4.4 0",
    )
    val PictureInPicture = icon("Picture in picture", fill = "M12.5 12h6v4.5h-6z", stroke = "M3.5 5.5h17v13.5h-17z")
    val Fullscreen = icon("Fullscreen", stroke = "M4 9v-5h5 M15 4h5v5 M20 15v5h-5 M9 20h-5v-5")
    val ExitFullscreen = icon("Exit fullscreen", stroke = "M9 4v5h-5 M20 9h-5v-5 M15 20v-5h5 M4 15h5v5")
    val ArrowBack = icon("Back", stroke = "M19 12h-14 M11 5.5l-6.5 6.5l6.5 6.5")
    val Check = icon("Check", stroke = "M5 12.5l4.5 4.5l9.5 -10")
    val ChevronRight = icon("Open", stroke = "M9 6l6 6l-6 6")

    private const val SPEAKER = "M3.5 9.5v5h3.5l5 4.2v-13.4l-5 4.2z"

    private fun icon(name: String, fill: String? = null, stroke: String? = null): ImageVector =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
            if (fill != null) addPath(addPathNodes(fill), fill = SolidColor(Color.White))
            if (stroke != null) {
                addPath(
                    addPathNodes(stroke),
                    stroke = SolidColor(Color.White),
                    strokeLineWidth = 2f,
                    strokeLineCap = StrokeCap.Round,
                    strokeLineJoin = StrokeJoin.Round,
                )
            }
        }.build()
}
