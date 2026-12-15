package com.sam.cinema.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import coil.compose.AsyncImage
import com.sam.cinema.Nav
import com.sam.cinema.Route
import com.sam.cinema.data.Catalog
import com.sam.cinema.data.Entry
import com.sam.cinema.data.H5ai
import com.sam.cinema.data.Posters
import com.sam.cinema.data.Store
import com.sam.cinema.data.Titles
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Opens any server folder: shows a poster grid for collections or a detail page for a title. */
@Composable
fun FolderScreen(route: Route.Folder, nav: Nav) {
    val url = route.url; val name = route.name
    var items by remember { mutableStateOf<List<Entry>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var attempt by remember { mutableIntStateOf(0) }
    LaunchedEffect(url, attempt) {
        error = null
        runCatching { H5ai.list(url, fresh = attempt > 0) }
            .onSuccess { items = it }
            .onFailure { error = "Couldn't reach the server.\nCheck that the TV is connected to the ISP network." }
    }
    val list = items
    when {
        error != null -> CenterMessage(error!!) { Pill("Retry", { attempt++ }, icon = Icons.Filled.Refresh) }
        list == null -> LoadingDots()
        isTitleFolder(list) -> DetailScreen(url, name, list)
        else -> BrowseGrid(route, list, nav)
    }
}

private fun isTitleFolder(items: List<Entry>): Boolean {
    val dirs = items.filter { it.isDir }
    return items.any { it.isVideo } ||
        (items.any { it.isImage } && dirs.size <= 40) ||
        dirs.any { com.sam.cinema.data.Txt.isSeasonLike(it.name) }
}

private const val LATEST = "__latest__"

/**
 * A category or group folder. If it is split into years / letters / languages you get chips:
 * "Latest" (everything, newest first) plus one chip per group. Titles are always newest first.
 */
@Composable
private fun BrowseGrid(route: Route.Folder, items: List<Entry>, nav: Nav) {
    val dirs = items.filter { it.isDir }
    val buckets = remember(items) {
        dirs.filter { Catalog.isBucket(it.name) }.let { b ->
            if (b.any { Catalog.bucketYear(it.name) != null }) b.sortedByDescending { Catalog.bucketYear(it.name) ?: 0 }
            else b.sortedWith(compareBy(Titles.natural) { it.name })
        }
    }
    val ownTitles = remember(items) {
        val titles = dirs.filter { !Catalog.isBucket(it.name) }
        if (Catalog.categoryOf(route.url)?.keepOrder == true) Catalog.inRankOrder(titles) // IMDb Top 250: #1, #2, #3…
        else titles.sortedByDescending { it.modified }
    }
    val grouped = buckets.isNotEmpty() && buckets.size * 2 >= dirs.size
    var chip by remember { mutableStateOf(route.chip ?: if (grouped) LATEST else null) }
    var shown by remember { mutableStateOf<List<Entry>?>(if (grouped) null else ownTitles) }

    LaunchedEffect(chip) {
        route.chip = chip
        if (!grouped) return@LaunchedEffect
        shown = null
        shown = runCatching {
            if (chip == LATEST) Catalog.latestUnder(route.url, 150)
            else buckets.firstOrNull { it.url == chip }?.let { Catalog.latestUnder(it.url, 400) }.orEmpty()
        }.getOrDefault(emptyList())
    }

    val firstFocus = remember { FocusRequester() }
    val restoreKey = route.lastFocus
    LaunchedEffect(Unit) { if (restoreKey == null) runCatching { firstFocus.requestFocus() } }

    LazyVerticalGrid(
        columns = GridCells.Adaptive(150.dp),
        state = route.gridState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 48.dp, vertical = 28.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Text(
                        Titles.clean(route.name).ifEmpty { route.name }, fontSize = 30.sp, fontWeight = FontWeight.Black, color = C.text,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false),
                    )
                    shown?.let { Text("${it.size} titles · newest first", color = C.faint, fontSize = 14.sp) }
                }
                if (grouped) LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(vertical = 6.dp)) {
                    item(key = LATEST) {
                        Pill("Latest", { chip = LATEST }, selected = chip == LATEST,
                            modifier = if (chip == LATEST && restoreKey == null) Modifier.focusRequester(firstFocus) else Modifier)
                    }
                    items(buckets, key = { it.url }) { b ->
                        Pill(b.name.split(' ').filter { it.isNotEmpty() }.joinToString(" "), { chip = b.url }, selected = chip == b.url,
                            modifier = if (chip == b.url && restoreKey == null) Modifier.focusRequester(firstFocus) else Modifier)
                    }
                }
            }
        }
        if (!grouped && buckets.isNotEmpty()) items(buckets, key = { "b:" + it.url }) { b ->
            FolderTile(b.name, { route.lastFocus = b.url; nav.go(Route.Folder(b.url, b.name)) },
                if (restoreKey == b.url) gridRestore(route) else Modifier)
        }
        val list = shown
        if (list == null) item(span = { GridItemSpan(maxLineSpan) }) { Text("Loading…", color = C.dim, modifier = Modifier.padding(top = 30.dp)) }
        else {
            items(list, key = { it.url }) { e ->
                val m = when {
                    restoreKey == e.url -> gridRestore(route)
                    !grouped && e == list.first() && restoreKey == null -> Modifier.focusRequester(firstFocus)
                    else -> Modifier
                }
                Box(contentAlignment = Alignment.TopCenter) {
                    PosterCard(e.url, e.name, onClick = { route.lastFocus = e.url; nav.go(Route.Folder(e.url, e.name)) }, modifier = m)
                }
            }
            if (list.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) {
                Text("Nothing here yet.", color = C.dim, modifier = Modifier.padding(top = 40.dp))
            }
        }
    }
}

@Composable
private fun gridRestore(route: Route.Folder): Modifier {
    val fr = remember { FocusRequester() }
    LaunchedEffect(Unit) { delay(60); runCatching { fr.requestFocus() }; route.lastFocus = null }
    return Modifier.focusRequester(fr)
}

@Composable
private fun DetailScreen(url: String, name: String, items: List<Entry>) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val ver by Store.version
    val title = remember(name) { Titles.clean(name).ifEmpty { name } }
    val backdrop = remember(items) { Posters.pickBackdrop(items)?.url }
    val poster = remember(items) { Posters.pickPoster(items)?.url }
    val seasons = remember(items) {
        val dirs = items.filter { it.isDir && !com.sam.cinema.data.Txt.isExtrasLike(it.name) }
        // Folders that look like seasons; if a title has only other folders (and no videos), treat those as seasons too.
        val seasonLike = dirs.filter { com.sam.cinema.data.Txt.isSeasonLike(it.name) }
        (if (seasonLike.isNotEmpty() || items.any { it.isVideo }) seasonLike else dirs).sortedWith(compareBy(Titles.natural) { it.name })
    }
    val direct = remember(items) { Playback.videos(items) }
    val latest = remember(ver) { Store.latestFor(url) }
    val fav = remember(ver) { Store.isFavorite(url) }
    var detailRating by remember { mutableStateOf(com.sam.cinema.data.Ratings.cached(url)) }
    LaunchedEffect(url) {
        if (detailRating == null && com.sam.cinema.data.Txt.yearIn(name) != null)
            detailRating = runCatching { com.sam.cinema.data.Ratings.get(url, name) }.getOrNull()
    }

    // Open the season the user was last watching.
    var season by remember {
        mutableStateOf(
            if (direct.isNotEmpty() && seasons.isEmpty()) null
            else seasons.firstOrNull { latest != null && latest.videoUrl.startsWith(it.url) } ?: seasons.firstOrNull().takeIf { direct.isEmpty() }
        )
    }
    var seasonItems by remember { mutableStateOf<List<Entry>?>(null) }
    LaunchedEffect(season) {
        seasonItems = null
        season?.let { s -> seasonItems = runCatching { H5ai.list(s.url) }.getOrDefault(emptyList()) }
    }
    val episodeFolderItems = if (season == null) items else seasonItems.orEmpty()
    val episodes = if (season == null) direct else Playback.videos(seasonItems.orEmpty())
    val isSeries = seasons.isNotEmpty() || direct.count { Titles.episode(it.name) != null } >= 2
    val mainVideo = remember(items) { Playback.mainVideo(items) }
    val resumable = latest?.takeIf { it.position > 0 && it.fraction < 0.93f }
    val playFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { playFocus.requestFocus() } }

    fun playEpisodes(index: Int, fromStart: Boolean = false) =
        Playback.play(ctx, episodes, index, title, url, fromStart, episodeFolderItems)

    fun playMain(fromStart: Boolean) {
        when {
            resumable != null && !fromStart -> scope.launch { Playback.resume(ctx, resumable) }
            resumable != null -> scope.launch { Playback.resume(ctx, resumable, fromStart = true) }
            isSeries && episodes.isNotEmpty() -> playEpisodes(0)
            isSeries && seasons.isNotEmpty() -> scope.launch {
                val first = runCatching { H5ai.list(seasons.first().url) }.getOrDefault(emptyList())
                Playback.play(ctx, Playback.videos(first), 0, title, url, folderItems = first)
            }
            mainVideo != null -> Playback.play(ctx, listOf(mainVideo), 0, title, url, fromStart, items)
            else -> Playback.play(ctx, emptyList(), 0, title, url)
        }
    }

    Box(Modifier.fillMaxSize()) {
        (backdrop ?: poster)?.let {
            AsyncImage(
                model = img(it, ImgSize.WIDE_W, ImgSize.WIDE_H), contentDescription = null, contentScale = ContentScale.Crop, alpha = 0.55f,
                modifier = Modifier.align(Alignment.TopEnd).fillMaxWidth(0.7f).fillMaxHeight(),
            )
        }
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0.25f to C.bg, 0.7f to Color(0xAA0A0A0D), 1f to Color(0x330A0A0D))))
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.5f to Color.Transparent, 1f to C.bg)))

        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 48.dp, end = 48.dp, top = 40.dp, bottom = 60.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(28.dp)) {
                    if (poster != null) AsyncImage(
                        model = img(poster, ImgSize.BIG_W, ImgSize.BIG_H), contentDescription = null, contentScale = ContentScale.Crop,
                        modifier = Modifier.width(170.dp).height(255.dp).clip(RoundedCornerShape(12.dp)),
                    )
                    Column(Modifier.widthIn(max = 620.dp)) {
                        Text(title, fontSize = 38.sp, fontWeight = FontWeight.Black, color = C.text, lineHeight = 42.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
                        Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Titles.year(name)?.let { Text(it, color = C.dim, fontSize = 15.sp) }
                            detailRating?.imdb?.let { ImdbBadge(it, big = true) }
                            detailRating?.rt?.let { RtBadge(it, big = true) }
                            Titles.badges(name).forEach { Badge(it) }
                            if (!isSeries && mainVideo != null) Text(Titles.formatSize(mainVideo.size), color = C.dim, fontSize = 14.sp)
                            if (isSeries && seasons.isNotEmpty()) Text("${seasons.size} season${if (seasons.size > 1) "s" else ""}", color = C.dim, fontSize = 14.sp)
                        }
                        if (resumable != null) {
                            val left = (resumable.duration - resumable.position).coerceAtLeast(0)
                            Row(Modifier.padding(top = 14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Box(Modifier.width(180.dp).height(4.dp).clip(RoundedCornerShape(2.dp)).background(Color(0x44FFFFFF))) {
                                    Box(Modifier.fillMaxWidth(resumable.fraction).height(4.dp).background(C.accent))
                                }
                                Text(listOfNotNull(resumable.label.ifEmpty { null }, "${Titles.formatTime(left)} left").joinToString(" · "), color = C.dim, fontSize = 13.sp)
                            }
                        }
                        Row(Modifier.padding(top = 22.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                            Pill(
                                if (resumable != null) "Resume" else "Play", { playMain(false) },
                                icon = Icons.Filled.PlayArrow, primary = true, modifier = Modifier.focusRequester(playFocus),
                            )
                            if (resumable != null) Pill("Start over", { playMain(true) })
                            Pill(if (fav) "In My List" else "My List", { Store.toggleFavorite(url, name) }, icon = if (fav) Icons.Filled.Check else Icons.Filled.Add)
                        }
                        val subsHere = items.count { it.isSubtitle }
                        Text(
                            buildString {
                                append("Streams directly from DhakaFlix — nothing is downloaded to your TV.")
                                if (subsHere > 0) append(" Includes $subsHere subtitle file(s).")
                            },
                            color = C.faint, fontSize = 12.sp, modifier = Modifier.padding(top = 18.dp),
                        )
                    }
                }
            }
            if (seasons.isNotEmpty()) item {
                LazyRow(
                    contentPadding = PaddingValues(vertical = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (direct.isNotEmpty()) item { Pill("Files", { season = null }, selected = season == null) }
                    items(seasons, key = { it.url }) { s ->
                        Pill(s.name, { season = s }, selected = season == s)
                    }
                }
            }
            if (season != null && seasonItems == null) item { Text("Loading episodes…", color = C.dim) }
            if (isSeries || episodes.size > 1) {
                if (season != null && seasonItems != null && episodes.isEmpty()) item {
                    Text("No videos in this folder.", color = C.dim)
                }
                itemsIndexed(episodes, key = { _, e -> e.url }) { i, e ->
                    EpisodeRow(i, e, ver) { playEpisodes(i) }
                }
            }
        }
    }
}

@Composable
private fun EpisodeRow(index: Int, e: Entry, ver: Int, onClick: () -> Unit) {
    val p = remember(ver, e.url) { Store.progress(e.url) }
    val shape = RoundedCornerShape(10.dp)
    Surface(
        onClick = onClick,
        modifier = Modifier.widthIn(max = 900.dp).fillMaxWidth().onTap(onClick),
        shape = ClickableSurfaceDefaults.shape(shape),
        colors = ClickableSurfaceDefaults.colors(containerColor = Color(0x22FFFFFF), focusedContainerColor = C.surfaceHi),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.02f),
        border = ClickableSurfaceDefaults.border(focusedBorder = Border(BorderStroke(2.dp, Color.White), shape = shape)),
    ) {
        Row(Modifier.padding(horizontal = 20.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("${index + 1}", fontSize = 22.sp, fontWeight = FontWeight.Black, color = C.faint, modifier = Modifier.width(48.dp))
            Column(Modifier.weight(1f)) {
                Text(Titles.episodeLabel(e.name), fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = C.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(e.name, fontSize = 11.sp, color = C.faint, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (p != null && p.position > 0 && p.fraction < 0.93f) {
                    Box(Modifier.padding(top = 6.dp).width(220.dp).height(3.dp).background(Color(0x44FFFFFF))) {
                        Box(Modifier.fillMaxWidth(p.fraction).height(3.dp).background(C.accent))
                    }
                }
            }
            Spacer(Modifier.width(16.dp))
            if (p != null && p.fraction >= 0.93f) Icon(Icons.Filled.CheckCircle, "Watched", tint = C.accent, modifier = Modifier.size(22.dp))
            else Text(Titles.formatSize(e.size), fontSize = 13.sp, color = C.dim)
        }
    }
}
