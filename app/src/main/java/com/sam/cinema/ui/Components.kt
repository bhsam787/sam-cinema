package com.sam.cinema.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import coil.compose.AsyncImage
import com.sam.cinema.data.Posters
import com.sam.cinema.data.Titles

private val cardShape = RoundedCornerShape(10.dp)

/** Poster tile used in rows and grids. Loads its poster lazily from the title folder. */
@Composable
fun PosterCard(
    folderUrl: String,
    name: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    width: Dp = 138.dp,
    progress: Float? = null,
    caption: String? = null,
    onLongClick: (() -> Unit)? = null,
) {
    var poster by remember(folderUrl) { mutableStateOf(Posters.cached(folderUrl)) }
    var focused by remember { mutableStateOf(false) }
    var rating by remember(folderUrl) { mutableStateOf(com.sam.cinema.data.Ratings.cached(folderUrl)) }
    LaunchedEffect(folderUrl) {
        if (rating == null && com.sam.cinema.data.Txt.yearIn(name) != null) {
            kotlinx.coroutines.delay(500) // only cards that stay on screen; fast scrolling cancels this
            rating = runCatching { com.sam.cinema.data.Ratings.get(folderUrl, name) }.getOrNull()
        }
    }
    LaunchedEffect(folderUrl) { if (poster == null) poster = Posters.posterFor(folderUrl) }
    val rank = remember(folderUrl) { com.sam.cinema.data.Catalog.rankOf(folderUrl) }
    val title = remember(name, rank) { Titles.clean(if (rank != null) Titles.withoutRank(name) else name) }
    val year = remember(name) { Titles.year(name) }

    Column(modifier.width(width)) {
        Surface(
            onClick = onClick,
            onLongClick = onLongClick,
            modifier = Modifier.fillMaxWidth().aspectRatio(2f / 3f).onFocusChanged { focused = it.isFocused }.onTap(onClick, onLongClick),
            shape = ClickableSurfaceDefaults.shape(cardShape),
            colors = ClickableSurfaceDefaults.colors(containerColor = C.surface, focusedContainerColor = C.surface),
            scale = ClickableSurfaceDefaults.scale(focusedScale = 1.08f),
            border = ClickableSurfaceDefaults.border(
                focusedBorder = Border(BorderStroke(3.dp, Color.White), shape = cardShape)
            ),
        ) {
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(C.surfaceHi, C.surface)))) {
                Text(
                    title, color = C.dim, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center, maxLines = 4, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.align(Alignment.Center).padding(10.dp),
                )
                if (poster != null) AsyncImage(
                    model = img(poster, ImgSize.CARD_W, ImgSize.CARD_H), contentDescription = title, contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
                rating?.takeIf { !it.isEmpty }?.let { r ->
                    Row(Modifier.align(Alignment.TopStart).padding(6.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        r.imdb?.let { ImdbBadge(it) }
                        r.rt?.let { RtBadge(it) }
                    }
                }
                if (rank != null) RankBadge(rank, Modifier.align(Alignment.TopEnd).padding(6.dp))
                if (progress != null) Box(
                    Modifier.align(Alignment.BottomStart).fillMaxWidth().height(4.dp).background(Color(0x99000000))
                ) {
                    Box(Modifier.fillMaxWidth(progress.coerceIn(0.02f, 1f)).height(4.dp).background(C.accent))
                }
            }
        }
        Text(
            title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 13.sp,
            color = if (focused) C.text else C.dim, fontWeight = if (focused) FontWeight.SemiBold else FontWeight.Normal,
            modifier = Modifier.padding(top = 8.dp, start = 2.dp),
        )
        Text(
            caption ?: year ?: "", maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 11.sp, color = C.faint,
            modifier = Modifier.padding(start = 2.dp),
        )
    }
}

/** Text-only tile for grouping folders like "(2026)" or "TV Series A — L". */
@Composable
fun FolderTile(label: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Surface(
        onClick = onClick,
        modifier = modifier.height(90.dp).onTap(onClick),
        shape = ClickableSurfaceDefaults.shape(cardShape),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = C.surface, focusedContainerColor = C.accent,
            contentColor = C.text, focusedContentColor = Color.White,
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.05f),
    ) {
        Text(
            label, fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center, modifier = Modifier.align(Alignment.Center).padding(12.dp),
        )
    }
}

/** Rounded pill button: white when focused (Netflix-like), translucent otherwise. */
@Composable
fun Pill(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    primary: Boolean = false,
    selected: Boolean = false,
    content: (@Composable RowScope.() -> Unit)? = null,
) {
    val shape = RoundedCornerShape(50)
    Surface(
        onClick = onClick,
        modifier = modifier.onTap(onClick),
        shape = ClickableSurfaceDefaults.shape(shape),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = when { primary -> C.accent; selected -> C.surfaceHi; else -> Color(0x33FFFFFF) },
            contentColor = Color.White,
            focusedContainerColor = Color.White,
            focusedContentColor = Color.Black,
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.06f),
    ) {
        Row(
            Modifier.padding(horizontal = 20.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (icon != null) Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp))
            Text(text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            if (selected) Box(Modifier.size(6.dp).clip(RoundedCornerShape(50)).background(C.accent))
            content?.invoke(this)
        }
    }
}

@Composable
fun Badge(text: String) {
    Box(
        Modifier.clip(RoundedCornerShape(4.dp)).background(Color(0x33FFFFFF)).padding(horizontal = 7.dp, vertical = 2.dp)
    ) { Text(text, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = C.text) }
}

@Composable
fun CenterMessage(text: String, modifier: Modifier = Modifier, action: (@Composable () -> Unit)? = null) {
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text(text, color = C.dim, fontSize = 16.sp, textAlign = TextAlign.Center)
            action?.invoke()
        }
    }
}

@Composable
fun LoadingDots(modifier: Modifier = Modifier) {
    CenterMessage("Loading…", modifier)
}

/** "#1" corner badge on titles from a ranked list (IMDb Top 250). */
@Composable
fun RankBadge(rank: Int, modifier: Modifier = Modifier) {
    Box(
        modifier.clip(RoundedCornerShape(6.dp)).background(C.accent).padding(horizontal = 7.dp, vertical = 2.dp)
    ) { Text("#$rank", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Black) }
}

/** Small yellow "IMDb 8.7" badge. */
@Composable
fun ImdbBadge(score: String, big: Boolean = false) {
    Row(
        Modifier.clip(RoundedCornerShape(4.dp)).background(Color(0xFFF5C518))
            .padding(horizontal = if (big) 7.dp else 4.dp, vertical = 1.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Text("IMDb", color = Color.Black, fontSize = if (big) 13.sp else 11.sp, fontWeight = FontWeight.Black)
        Text(score, color = Color.Black, fontSize = if (big) 14.sp else 12.sp, fontWeight = FontWeight.Bold)
    }
}

/** Rotten Tomatoes Tomatometer: red tomato = Fresh (60%+, good), green tomato = Rotten (below 60%). */
@Composable
fun RtBadge(score: Int, big: Boolean = false) {
    val fresh = score >= 60
    Row(
        Modifier.clip(RoundedCornerShape(4.dp)).background(Color(0xE6101014))
            .padding(horizontal = if (big) 7.dp else 4.dp, vertical = 1.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        androidx.compose.foundation.Image(
            if (fresh) Tomato.fresh else Tomato.rotten, contentDescription = if (fresh) "Fresh" else "Rotten",
            modifier = Modifier.size(if (big) 17.dp else 14.dp),
        )
        Text("$score%", color = Color.White, fontSize = if (big) 14.sp else 12.sp, fontWeight = FontWeight.Bold)
    }
}

/** Small tomato drawings (two colours each, so they are drawn as images, not tinted icons). */
object Tomato {
    private fun build(body: Color, shine: Color, leaf: Color) =
        androidx.compose.ui.graphics.vector.ImageVector.Builder("tomato", 24.dp, 24.dp, 24f, 24f).apply {
            // round body
            addPath(androidx.compose.ui.graphics.vector.PathParser().parsePathString(
                "M12,5.5C6.8,5.5 3,9 3,14C3,18.4 7,21.5 12,21.5C17,21.5 21,18.4 21,14C21,9 17.2,5.5 12,5.5Z").toNodes(),
                fill = androidx.compose.ui.graphics.SolidColor(body))
            // highlight
            addPath(androidx.compose.ui.graphics.vector.PathParser().parsePathString(
                "M7.5,10.5C8.3,9.3 9.6,8.6 10.8,8.4C10.2,9.5 9.2,10.8 7.8,11.6Z").toNodes(),
                fill = androidx.compose.ui.graphics.SolidColor(shine))
            // leaves on top
            addPath(androidx.compose.ui.graphics.vector.PathParser().parsePathString(
                "M12,2.5L13,5.6L16.5,4.6L14.3,7.2L17.4,8.6L13.6,8.4L12,10.6L10.4,8.4L6.6,8.6L9.7,7.2L7.5,4.6L11,5.6Z").toNodes(),
                fill = androidx.compose.ui.graphics.SolidColor(leaf))
        }.build()

    val fresh = build(Color(0xFFFA320A), Color(0x80FFFFFF), Color(0xFF2E9E3A))
    val rotten = build(Color(0xFF7BC043), Color(0x40FFFFFF), Color(0xFF3B5E1F))
}
