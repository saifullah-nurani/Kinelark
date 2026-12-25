package io.github.saifullah.nurani.kinelark.compose.internal

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/** The icons of the controls, drawn on a 24 x 24 grid with 2 wide lines. Each one is made on first use. */
internal object Icons {
    val Play by icon("Play", fill = "M7.5 5.1v13.8a0.9 0.9 0 0 0 1.4 0.75l10.6 -6.9a0.9 0.9 0 0 0 0 -1.5l-10.6 -6.9a0.9 0.9 0 0 0 -1.4 0.75z")
    val Pause by icon(
        "Pause",
        fill = "M7 5h2a1 1 0 0 1 1 1v12a1 1 0 0 1 -1 1h-2a1 1 0 0 1 -1 -1v-12a1 1 0 0 1 1 -1z " +
            "M15 5h2a1 1 0 0 1 1 1v12a1 1 0 0 1 -1 1h-2a1 1 0 0 1 -1 -1v-12a1 1 0 0 1 1 -1z",
    )
    val Replay by icon("Replay", fill = ARROW_LEFT, stroke = CIRCLE_FROM_TOP)
    val Next by icon("Next", fill = "M6 6.2v11.6a0.8 0.8 0 0 0 1.3 0.6l7.7 -5.8a0.8 0.8 0 0 0 0 -1.2l-7.7 -5.8a0.8 0.8 0 0 0 -1.3 0.6z", stroke = "M18 6.5v11")
    val Previous by icon("Previous", fill = "M18 6.2v11.6a0.8 0.8 0 0 1 -1.3 0.6l-7.7 -5.8a0.8 0.8 0 0 1 0 -1.2l7.7 -5.8a0.8 0.8 0 0 1 1.3 0.6z", stroke = "M6 6.5v11")

    /** The number of seconds goes into the circle. */
    val SeekBack by icon("Seek back", fill = ARROW_LEFT, stroke = CIRCLE_FROM_TOP)
    val SeekForward by icon("Seek forward", fill = "M12 1.6v6.8a0.5 0.5 0 0 0 0.8 0.4l4 -3.4a0.5 0.5 0 0 0 0 -0.8l-4 -3.4a0.5 0.5 0 0 0 -0.8 0.4z", stroke = "M12 5a8 8 0 1 0 8 8")
    val Sound by icon("Sound", fill = SPEAKER, stroke = "M15.5 9a4.2 4.2 0 0 1 0 6 M18.2 6.3a8 8 0 0 1 0 11.4")
    val Muted by icon("Muted", fill = SPEAKER, stroke = "M16 9.5l5 5 M21 9.5l-5 5")
    val Settings by icon(
        "Settings",
        stroke = "M4 7h8 M17 7h3 M4 17h3 M12 17h8 M12.5 7a2.2 2.2 0 1 0 4.4 0a2.2 2.2 0 1 0 -4.4 0 " +
            "M7.3 17a2.2 2.2 0 1 0 4.4 0a2.2 2.2 0 1 0 -4.4 0",
    )
    val PictureInPicture by icon(
        "Picture in picture",
        fill = "M13 12h4a1 1 0 0 1 1 1v2.5a1 1 0 0 1 -1 1h-4a1 1 0 0 1 -1 -1v-2.5a1 1 0 0 1 1 -1z",
        stroke = "M5 5h14a2 2 0 0 1 2 2v10a2 2 0 0 1 -2 2h-14a2 2 0 0 1 -2 -2v-10a2 2 0 0 1 2 -2z",
    )
    val Fullscreen by icon("Fullscreen", stroke = "M4 9v-5h5 M15 4h5v5 M20 15v5h-5 M9 20h-5v-5")
    val ExitFullscreen by icon("Exit fullscreen", stroke = "M9 4v5h-5 M20 9h-5v-5 M15 20v-5h5 M4 15h5v5")
    val ArrowBack by icon("Back", stroke = "M19 12h-14 M11 5.5l-6.5 6.5l6.5 6.5")
    val Check by icon("Check", stroke = "M5 12.5l4.5 4.5l9.5 -10")
    val ChevronRight by icon("Open", stroke = "M9 6l6 6l-6 6")
    val Repeat by icon("Repeat", stroke = LOOP)
    val RepeatOne by icon("Repeat one", stroke = "$LOOP M11.2 10.6l1.3 -0.9v4.8")
    val Shuffle by icon("Shuffle", stroke = "M3 7h2.6a5 5 0 0 1 4.1 2.2l3.6 5.6a5 5 0 0 0 4.1 2.2h3 M3 17h2.6a5 5 0 0 0 3.6 -1.6 M13.9 8.6a5 5 0 0 1 3.5 -1.6h3 M17.6 3.8l3.2 3.2l-3.2 3.2 M17.6 13.8l3.2 3.2l-3.2 3.2")
    val Note by icon(
        "Music",
        fill = "M9 17.5a2.75 2.75 0 1 1 -5.5 0a2.75 2.75 0 1 1 5.5 0z M20 15.5a2.75 2.75 0 1 1 -5.5 0a2.75 2.75 0 1 1 5.5 0z",
        stroke = "M8 17.5v-11.5l11 -2.2v11.7",
    )

    private const val SPEAKER = "M3.5 9.8v4.4a0.8 0.8 0 0 0 0.8 0.8h2.7l4.2 3.6a0.8 0.8 0 0 0 1.3 -0.6v-12a0.8 0.8 0 0 0 -1.3 -0.6l-4.2 3.6h-2.7a0.8 0.8 0 0 0 -0.8 0.8z"
    private const val CIRCLE_FROM_TOP = "M12 5a8 8 0 1 1 -8 8"
    private const val ARROW_LEFT = "M12 1.6v6.8a0.5 0.5 0 0 1 -0.8 0.4l-4 -3.4a0.5 0.5 0 0 1 0 -0.8l4 -3.4a0.5 0.5 0 0 1 0.8 0.4z"
    private const val LOOP = "M17 2.8l3.2 3.2l-3.2 3.2 M3.8 11.5v-1.5a4 4 0 0 1 4 -4h12 M7 21.2l-3.2 -3.2l3.2 -3.2 M20.2 12.5v1.5a4 4 0 0 1 -4 4h-12"

    private fun icon(name: String, fill: String? = null, stroke: String? = null): Lazy<ImageVector> = lazy(LazyThreadSafetyMode.PUBLICATION) {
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
}
