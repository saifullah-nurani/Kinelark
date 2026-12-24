package io.github.saifullah.nurani.kinelark.compose.internal

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.interaction.FocusInteraction
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/**
 * Draws how a button looks while it is pressed or focused. A press redraws the button, but never recomposes it.
 *
 * @param pressedAlpha Lower for wide areas, where the same tone looks much stronger.
 */
internal data class PressIndication(
    private val color: Color,
    private val shape: Shape,
    private val pressedAlpha: Float = 0.22f,
) : IndicationNodeFactory {

    override fun create(interactionSource: InteractionSource): DelegatableNode = Node(interactionSource, color, shape, pressedAlpha)

    private class Node(
        private val interactions: InteractionSource,
        private val color: Color,
        private val shape: Shape,
        private val pressedAlpha: Float,
    ) : Modifier.Node(), DrawModifierNode {

        private val fill = Animatable(0f)
        private var isFocused = false

        override fun onAttach() {
            coroutineScope.launch {
                interactions.interactions.collect { interaction ->
                    when (interaction) {
                        is PressInteraction.Press -> launch { fill.animateTo(pressedAlpha, tween(60)) }
                        is PressInteraction.Release, is PressInteraction.Cancel -> launch { fill.animateTo(0f, tween(220)) }
                        is FocusInteraction.Focus -> isFocused = true
                        is FocusInteraction.Unfocus -> isFocused = false
                    }
                    invalidateDraw()
                }
            }
        }

        override fun ContentDrawScope.draw() {
            if (fill.value > 0f || isFocused) {
                val outline = shape.createOutline(size, layoutDirection, this)
                drawOutline(outline, color, alpha = fill.value)
                // Half of the line is cut off by the shape of the button.
                if (isFocused) drawOutline(outline, color, style = Stroke(4.dp.toPx()))
            }
            drawContent()
        }
    }
}

/** For rows and bars. */
internal const val WIDE_PRESSED_ALPHA = 0.1f
