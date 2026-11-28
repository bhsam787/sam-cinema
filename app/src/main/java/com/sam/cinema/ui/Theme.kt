package com.sam.cinema.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.darkColorScheme

object C {
    val bg = Color(0xFF0A0A0D)
    val surface = Color(0xFF17171C)
    val surfaceHi = Color(0xFF24242B)
    val accent = Color(0xFFFF4D5A)
    val accentDeep = Color(0xFFC81E3A)
    val text = Color(0xFFF4F4F6)
    val dim = Color(0xFFA6A6B0)
    val faint = Color(0xFF6B6B75)
}

@Composable
fun SamTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = C.accent,
            onPrimary = Color.White,
            background = C.bg,
            surface = C.surface,
            onSurface = C.text,
            surfaceVariant = C.surfaceHi,
            onSurfaceVariant = C.dim,
            border = C.text,
        ),
        content = content,
    )
}

/** A few small icons not in material-icons-core. */
object Glyphs {
    private fun icon(name: String, block: androidx.compose.ui.graphics.vector.PathBuilder.() -> Unit) =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
            path(
                fill = androidx.compose.ui.graphics.SolidColor(Color.White),
                pathFillType = androidx.compose.ui.graphics.PathFillType.EvenOdd,
                pathBuilder = block,
            )
        }.build()

    val Pause = icon("pause") {
        moveTo(6f, 5f); lineTo(10f, 5f); lineTo(10f, 19f); lineTo(6f, 19f); close()
        moveTo(14f, 5f); lineTo(18f, 5f); lineTo(18f, 19f); lineTo(14f, 19f); close()
    }
    val SkipNext = icon("next") {
        moveTo(6f, 6f); lineTo(14.5f, 12f); lineTo(6f, 18f); close()
        moveTo(16f, 6f); lineTo(18f, 6f); lineTo(18f, 18f); lineTo(16f, 18f); close()
    }
    val Subtitles = icon("subs") {
        moveTo(3f, 5f); lineTo(21f, 5f); lineTo(21f, 19f); lineTo(3f, 19f); close()
        moveTo(5f, 13f); lineTo(5f, 15f); lineTo(11f, 15f); lineTo(11f, 13f); close()
        moveTo(13f, 13f); lineTo(13f, 15f); lineTo(19f, 15f); lineTo(19f, 13f); close()
        moveTo(5f, 9f); lineTo(5f, 11f); lineTo(9f, 11f); lineTo(9f, 9f); close()
        moveTo(11f, 9f); lineTo(11f, 11f); lineTo(19f, 11f); lineTo(19f, 9f); close()
    }
    val Audio = icon("audio") {
        moveTo(12f, 3f); lineTo(12f, 13.5f)
        curveTo(11.4f, 13.2f, 10.7f, 13f, 10f, 13f)
        curveTo(7.8f, 13f, 6f, 14.8f, 6f, 17f)
        curveTo(6f, 19.2f, 7.8f, 21f, 10f, 21f)
        curveTo(12.2f, 21f, 14f, 19.2f, 14f, 17f)
        lineTo(14f, 7f); lineTo(18f, 7f); lineTo(18f, 3f); close()
    }
}
