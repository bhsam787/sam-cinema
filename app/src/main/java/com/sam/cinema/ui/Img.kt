package com.sam.cinema.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import coil.request.ImageRequest
import coil.size.Precision

/**
 * Images are always decoded at the size they are shown — never the server's full 2000×3000 file.
 * This keeps each poster around 0.4 MB of memory instead of 20+ MB on a low-RAM TV.
 */
object ImgSize {
    const val CARD_W = 280; const val CARD_H = 420       // poster cards
    const val BIG_W = 340; const val BIG_H = 510         // poster on the detail page
    const val WIDE_W = 1280; const val WIDE_H = 720      // banners / backgrounds
}

@Composable
fun img(url: String?, w: Int, h: Int): ImageRequest? {
    val ctx = LocalContext.current
    return remember(url, w, h) {
        url?.let { ImageRequest.Builder(ctx).data(it).size(w, h).precision(Precision.INEXACT).build() }
    }
}
