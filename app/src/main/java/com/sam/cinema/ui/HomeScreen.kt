package com.sam.cinema.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import coil.compose.AsyncImage
import com.sam.cinema.Nav
import com.sam.cinema.Route
import com.sam.cinema.data.Catalog
import com.sam.cinema.data.Category
import com.sam.cinema.data.Entry
import com.sam.cinema.data.H5ai
import com.sam.cinema.data.Posters
import com.sam.cinema.data.Store
import com.sam.cinema.data.Titles
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/**
 * Everything the home screen needs to look exactly the same when you come back to it:
 * loaded rows, scroll positions and the card you last opened.
 */
private object HomeCache {
    val rows = mutableStateMapOf<String, List<Entry>>()
    val failed = mutableStateMapOf<String, Boolean>()
    val listState = LazyListState()
    val rowStates = HashMap<String, LazyListState>()
    var lastFocusKey: String? = null
    var heroIndex = mutableIntStateOf(0)
    var preloadStarted = false

    fun rowState(key: String) = rowStates.getOrPut(key) { LazyListState() }

    /** Loads all categories in the background (4 at a time) so the banner can pick from all of them. */
    suspend fun preload() {
        if (preloadStarted) return
        preloadStarted = true
        delay(3000) // let the first screen draw smoothly before loading the rest
        val gate = Semaphore(2)
        kotlinx.coroutines.coroutineScope {
            Catalog.categories.forEach { cat ->
                launch { gate.withPermit { load(cat) } }
            }
        }
    }

    suspend fun load(cat: Category) {
        if (rows[cat.url] != null) return
        runCatching { Catalog.rowItems(cat) }
            .onSuccess { rows[cat.url] = it; failed.remove(cat.url) }
            .onFailure { failed[cat.url] = true }
    }

    /** The 10 newest titles across every category. */
    fun featured(): List<Pair<Entry, Category>> =
        // Ranked lists (IMDb Top 250) start with classics, not new arrivals: keep them out of the banner.
        Catalog.categories.filter { !it.keepOrder }.flatMap { c -> rows[c.url].orEmpty().take(10).map { it to c } }
            .distinctBy { it.first.url }
            .sortedByDescending { it.first.modified }
            .take(10)
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun HomeScreen(nav: Nav) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val ver by Store.version
    val recent = remember(ver) { Store.continueWatching() }
    val favs = remember(ver) { Store.favorites() }
    LaunchedEffect(Unit) { HomeCache.preload() }

    fun open(key: String, e: Entry) {
        HomeCache.lastFocusKey = key
        nav.go(Route.Folder(e.url, e.name))
    }

    // Scroll only as much as needed (the TV default jumps focus to 30% from the top).
    CompositionLocalProvider(LocalBringIntoViewSpec provides MinimalScroll) {
        LazyColumn(Modifier.fillMaxSize(), state = HomeCache.listState, contentPadding = PaddingValues(bottom = 60.dp)) {
            item(key = "hero") { Hero(nav) }
            if (recent.isNotEmpty()) shelf("recent", "Recently Watched") {
                items(recent, key = { it.videoUrl }) { p ->
                    val done = p.duration > 0 && p.fraction >= 0.93f
                    val left = if (!done && p.duration > 0) "${(p.duration - p.position) / 60000} min left" else null
                    val key = "recent:${p.videoUrl}"
                    PosterCard(
                        folderUrl = p.detailUrl.ifEmpty { p.folderUrl },
                        name = p.title,
                        progress = if (done) null else p.fraction,
                        caption = if (done) "✓ Watched" else listOfNotNull(p.label.ifEmpty { null }, left).joinToString(" · "),
                        onClick = {
                            HomeCache.lastFocusKey = key
                            if (done) nav.go(Route.Folder(p.detailUrl.ifEmpty { p.folderUrl }, p.title))
                            else scope.launch { Playback.resume(ctx, p) }
                        },
                        onLongClick = { Store.removeFromContinue(p.detailUrl.ifEmpty { p.folderUrl }) },
                        modifier = restoreFocus(key),
                    )
                }
            }
            if (favs.isNotEmpty()) shelf("fav", "My List") {
                items(favs, key = { it.url }) { f ->
                    val key = "fav:${f.url}"
                    PosterCard(f.url, f.name, onClick = { open(key, Entry(f.url, f.name, true)) }, modifier = restoreFocus(key))
                }
            }
            Catalog.categories.forEach { cat -> item(key = cat.url) { CategoryShelf(cat, nav, ::open) } }
        }
    }
}

/** Puts focus back on the card you opened before pressing Back. */
@Composable
private fun restoreFocus(key: String): Modifier {
    if (HomeCache.lastFocusKey != key) return Modifier
    val fr = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        delay(60)
        runCatching { fr.requestFocus() }
        HomeCache.lastFocusKey = null
    }
    return Modifier.focusRequester(fr)
}

@OptIn(ExperimentalFoundationApi::class)
private object MinimalScroll : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
        val end = offset + size
        return when {
            offset >= 0 && end <= containerSize -> 0f
            offset < 0 || size > containerSize -> offset
            else -> end - containerSize + 24f
        }
    }
}

private fun LazyListScope.shelf(key: String, title: String, content: LazyListScope.() -> Unit) {
    item(key = "shelf_$key") { Shelf(key, title, content) }
}

@Composable
private fun Shelf(key: String, title: String, content: LazyListScope.() -> Unit) {
    Column(Modifier.padding(top = 18.dp)) {
        Text(title, fontSize = 20.sp, fontWeight = FontWeight.Bold, color = C.text, modifier = Modifier.padding(start = 48.dp))
        LazyRow(
            state = HomeCache.rowState(key),
            contentPadding = PaddingValues(horizontal = 48.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(18.dp),
            content = content,
        )
    }
}

@Composable
private fun CategoryShelf(cat: Category, nav: Nav, open: (String, Entry) -> Unit) {
    val items = HomeCache.rows[cat.url]
    LaunchedEffect(cat.url) { HomeCache.load(cat) }
    Shelf(cat.url, cat.title) {
        when {
            items != null -> {
                items(items, key = { it.url }) { e ->
                    val key = "${cat.url}:${e.url}"
                    PosterCard(e.url, e.name, onClick = { open(key, e) }, modifier = restoreFocus(key))
                }
                item {
                    val key = "${cat.url}:all"
                    FolderTile("View all ›", {
                        HomeCache.lastFocusKey = key
                        nav.go(Route.Folder(cat.url, cat.title))
                    }, Modifier.width(138.dp).padding(top = 60.dp).then(restoreFocus(key)))
                }
            }
            HomeCache.failed[cat.url] == true -> item {
                FolderTile("Server offline — open anyway", { nav.go(Route.Folder(cat.url, cat.title)) }, Modifier.width(260.dp))
            }
            else -> items(6) { Box(Modifier.width(138.dp).height(207.dp).background(C.surface)) }
        }
    }
}

/** Big banner: rotates through the 10 newest titles from all categories. */
@Composable
private fun Hero(nav: Nav) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val picks = HomeCache.featured()
    var index by HomeCache.heroIndex
    var nudge by remember { mutableIntStateOf(0) }
    var backdrop by remember { mutableStateOf<String?>(null) }
    var folderItems by remember { mutableStateOf<List<Entry>>(emptyList()) }
    var folderItemsFor by remember { mutableStateOf("") }
    val playFocus = remember { FocusRequester() }
    val pair = picks.getOrNull(index.mod(picks.size.coerceAtLeast(1)))
    val featured = pair?.first
    // What was on screen just before the last rotation, so a press right after a change
    // still opens the title the viewer was looking at.
    var previous by remember { mutableStateOf<Entry?>(null) }
    var rotatedAt by remember { mutableStateOf(0L) }
    fun target(): Entry? =
        if (System.currentTimeMillis() - rotatedAt < 1200 && previous != null) previous else featured

    // Next title after 8 s without any button press on the banner.
    LaunchedEffect(picks.size, nudge) {
        while (picks.size > 1) {
            delay(8000)
            previous = picks.getOrNull(index.mod(picks.size))?.first
            rotatedAt = System.currentTimeMillis()
            index = (index + 1) % picks.size
        }
    }
    LaunchedEffect(featured?.url) {
        val f = featured ?: return@LaunchedEffect
        backdrop = null
        val list = runCatching { H5ai.list(f.url) }.getOrDefault(emptyList())
        folderItems = list; folderItemsFor = f.url
        backdrop = Posters.pickBackdrop(list)?.url
    }
    // Initial focus on Play only on first launch, not when returning from another screen.
    var asked by remember { mutableStateOf(false) }
    LaunchedEffect(featured != null) {
        if (featured != null && !asked && HomeCache.lastFocusKey == null && HomeCache.listState.firstVisibleItemIndex == 0) {
            runCatching { playFocus.requestFocus() }
        }
        if (featured != null) asked = true
    }

    // 400 dp on a TV (540 dp tall); a bit less on a phone held sideways so the rows still show.
    val heroHeight = (androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp * 0.8f).dp.coerceAtMost(400.dp)
    Box(Modifier.fillMaxWidth().height(heroHeight)) {
        if (backdrop != null) AsyncImage(
            model = img(backdrop, ImgSize.WIDE_W, ImgSize.WIDE_H), contentDescription = null, contentScale = ContentScale.Crop,
            modifier = Modifier.align(Alignment.TopEnd).fillMaxWidth(0.68f).fillMaxHeight(),
        )
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0.3f to C.bg, 0.65f to Color(0x880A0A0D), 1f to Color.Transparent)))
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.6f to Color.Transparent, 1f to C.bg)))

        Column(Modifier.padding(start = 48.dp, top = 28.dp).onPreviewKeyEvent { nudge++; false }) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("SAM", fontSize = 28.sp, fontWeight = FontWeight.Black, color = C.accent)
                Text("CINEMA", fontSize = 28.sp, fontWeight = FontWeight.Light, color = C.text)
                Spacer(Modifier.width(24.dp))
                Pill("Search", { HomeCache.lastFocusKey = "pill:search"; nav.go(Route.Search) },
                    icon = Icons.Filled.Search, modifier = restoreFocus("pill:search"))
                Pill("Categories", { HomeCache.lastFocusKey = "pill:categories"; nav.go(Route.Categories) },
                    icon = Icons.Filled.List, modifier = restoreFocus("pill:categories"))
                Pill(if (UpdateUi.checking) "Checking…" else "Updates", { scope.launch { UpdateUi.checkNow(ctx) } },
                    icon = Icons.Filled.Refresh)
            }
            Spacer(Modifier.height(56.dp))
            if (featured != null) {
                Text(
                    "NEW IN ${pair.second.title.uppercase()}", fontSize = 12.sp, color = C.accent,
                    fontWeight = FontWeight.Bold, letterSpacing = 2.sp,
                )
                Text(
                    Titles.clean(featured.name), fontSize = 40.sp, fontWeight = FontWeight.Black, color = C.text,
                    maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 44.sp,
                    modifier = Modifier.padding(top = 6.dp).fillMaxWidth(0.55f),
                )
                Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Titles.year(featured.name)?.let { Text(it, color = C.dim, fontSize = 15.sp) }
                    Titles.badges(featured.name).forEach { Badge(it) }
                }
                Row(
                    Modifier.padding(top = 22.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Pill("Play", {
                        val t = target() ?: return@Pill
                        HomeCache.lastFocusKey = "hero:play"
                        scope.launch {
                            val items = (if (t.url == folderItemsFor) folderItems else emptyList())
                                .ifEmpty { runCatching { H5ai.list(t.url) }.getOrDefault(emptyList()) }
                            // a series (or anything without a single main file) opens its page instead
                            val v = Playback.mainVideo(items)?.takeIf { items.count { e -> e.isVideo } == 1 || items.none { e -> e.isDir } }
                            if (v == null) nav.go(Route.Folder(t.url, t.name))
                            else Playback.play(ctx, listOf(v), 0, Titles.clean(t.name), t.url, folderItems = items)
                        }
                    }, icon = Icons.Filled.PlayArrow, primary = true, modifier = Modifier.focusRequester(playFocus).then(restoreFocus("hero:play")))
                    Pill("More info", {
                        val t = target() ?: return@Pill
                        HomeCache.lastFocusKey = "hero:info"
                        nav.go(Route.Folder(t.url, t.name))
                    }, icon = Icons.Filled.Info, modifier = restoreFocus("hero:info"))
                    Spacer(Modifier.width(18.dp))
                    // position dots
                    picks.indices.forEach { i ->
                        Box(
                            Modifier.size(if (i == index % picks.size) 9.dp else 6.dp).clip(RoundedCornerShape(50))
                                .background(if (i == index % picks.size) Color.White else Color(0x66FFFFFF))
                        )
                    }
                }
            } else {
                Text("Connecting to DhakaFlix…", fontSize = 22.sp, color = C.dim)
            }
        }
    }
}

@Composable
fun CategoriesScreen(nav: Nav) {
    Column(Modifier.fillMaxSize().padding(horizontal = 48.dp, vertical = 32.dp)) {
        Text("Categories", fontSize = 30.sp, fontWeight = FontWeight.Black, color = C.text)
        LazyVerticalGrid(
            columns = GridCells.Fixed(4),
            contentPadding = PaddingValues(vertical = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(18.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            items(Catalog.categories.size) { i ->
                val c = Catalog.categories[i]
                FolderTile(c.title, { nav.go(Route.Folder(c.url, c.title)) })
            }
        }
    }
}
