package com.sam.cinema.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController

/** On a TV remote, ▼ / ▲ should move out of a text box, not open the keyboard. */
@Composable
fun Modifier.remoteFriendlyTextField(): Modifier {
    val fm = LocalFocusManager.current
    val kb = LocalSoftwareKeyboardController.current
    return onPreviewKeyEvent { e ->
        if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
        when (e.key) {
            Key.DirectionDown -> { kb?.hide(); fm.moveFocus(FocusDirection.Down); true }
            Key.DirectionUp -> { kb?.hide(); fm.moveFocus(FocusDirection.Up); true }
            else -> false
        }
    }
}
