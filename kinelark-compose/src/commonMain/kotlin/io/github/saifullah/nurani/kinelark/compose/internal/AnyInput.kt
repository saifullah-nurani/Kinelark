package io.github.saifullah.nurani.kinelark.compose.internal

import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput

/** Calls [action] for every touch and key press, without taking them from the buttons. */
internal fun Modifier.onAnyInput(action: () -> Unit): Modifier = this
    .pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) {
                val type = awaitPointerEvent(PointerEventPass.Initial).type
                if (type == PointerEventType.Press || type == PointerEventType.Release) action()
            }
        }
    }
    .onPreviewKeyEvent {
        action()
        false
    }
