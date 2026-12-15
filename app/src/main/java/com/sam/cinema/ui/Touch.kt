package com.sam.cinema.ui

import android.app.Activity
import android.os.Build
import android.view.WindowManager
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged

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

/**
 * Phones: hide the status / navigation bars (swipe from the edge brings them back for a moment).
 * [intoCutout] also lets the picture use the camera notch strip, for the video player.
 * A TV has neither, so this changes nothing there.
 */
fun Activity.fullScreen(intoCutout: Boolean = false) {
    if (intoCutout && Build.VERSION.SDK_INT >= 28) {
        window.attributes = window.attributes.apply {
            layoutInDisplayCutoutMode = if (Build.VERSION.SDK_INT >= 30)
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            else WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
    }
    WindowCompat.setDecorFitsSystemWindows(window, !intoCutout)
    WindowInsetsControllerCompat(window, window.decorView).apply {
        hide(WindowInsetsCompat.Type.systemBars())
        systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
    }
}

/** Two-finger pinch: [onPinch] gets true for spread (zoom in), false for pinch together. One finger is ignored. */
fun Modifier.onPinch(onPinch: (Boolean) -> Unit): Modifier = composed {
    val cb by rememberUpdatedState(onPinch)
    pointerInput(Unit) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false)
            var zoom = 1f
            var twoFingers = false
            do {
                val e = awaitPointerEvent()
                if (e.changes.count { it.pressed } >= 2) {
                    twoFingers = true
                    zoom *= e.calculateZoom()
                    e.changes.forEach { if (it.positionChanged()) it.consume() }
                }
            } while (e.changes.any { it.pressed })
            if (twoFingers && zoom > 1.15f) cb(true) else if (twoFingers && zoom < 0.87f) cb(false)
        }
    }
}
