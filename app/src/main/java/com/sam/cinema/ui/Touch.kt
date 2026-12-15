package com.sam.cinema.ui

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.input.pointer.pointerInput

/**
 * Touch support (phones / tablets). The TV Surfaces from androidx.tv only react to the remote's
 * OK button, so every clickable Surface also gets this: a tap = OK, a long press = holding OK.
 * The remote keeps working exactly as before; on a TV this code never runs.
 * A finger that starts scrolling a row doesn't count as a tap (the list takes the gesture).
 */
fun Modifier.onTap(onClick: () -> Unit, onLongClick: (() -> Unit)? = null): Modifier = composed {
    val click by rememberUpdatedState(onClick)
    val longClick by rememberUpdatedState(onLongClick)
    pointerInput(onLongClick != null) {
        detectTapGestures(
            onLongPress = if (onLongClick != null) { _ -> longClick?.invoke() } else null,
            onTap = { click() },
        )
    }
}
