package com.sam.cinema.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import com.sam.cinema.Nav
import com.sam.cinema.Route
import com.sam.cinema.data.Catalog
import com.sam.cinema.data.Category
import com.sam.cinema.data.Entry
import com.sam.cinema.data.SearchIndex
import com.sam.cinema.data.Store
import com.sam.cinema.data.Titles
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay

/** Kept while the app runs, so Back from a result returns to the same results and position. */
private object SearchCache {
    var query by mutableStateOf("")
    var results by mutableStateOf<List<Pair<Entry, Category>>?>(null)
    var resultsFor = ""
    var filter by mutableStateOf<String?>(null)
    val grid = LazyGridState()
    var lastFocus: String? = null
}

@Composable
fun SearchScreen(nav: Nav) {
    val s = SearchCache
    var loading by remember { mutableStateOf(false) }
    var done by remember { mutableIntStateOf(0) }
    var fieldFocused by remember { mutableStateOf(false) }
    var submitted by remember { mutableIntStateOf(0) }
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(Unit) { if (s.lastFocus == null) runCatching { focus.requestFocus() } }
    LaunchedEffect(Unit) { SearchIndex.ensure() }
    val indexReady by SearchIndex.ready

    LaunchedEffect(s.query, submitted, indexReady) {
        val q = s.query.trim()
        if (q.length < 2) { s.results = null; s.resultsFor = ""; loading = false; return@LaunchedEffect }
        val key = q + "|" + indexReady
        if (key == s.resultsFor && submitted == 0) return@LaunchedEffect // already showing these
        // Smart index ready: instant, typo-tolerant results from memory.
        if (indexReady) {
            delay(if (submitted > 0) 0 else 250)
            val r = SearchIndex.search(q)
            if (r != null) {
                if (r.map { it.first.url } != s.results?.map { it.first.url }) s.filter = null
                s.results = r; s.resultsFor = key; loading = false
                if (r.isNotEmpty()) Store.recentSearches = (listOf(q) + Store.recentSearches.filter { !it.equals(q, true) })
                return@LaunchedEffect
            }
        }
        // Fallback while the index is still building: ask the servers (exact words only).
        delay(if (submitted > 0) 0 else 600)
        loading = true; done = 0
        s.results = emptyList(); s.filter = null
        // Ask every category at once; show results as each server answers.
        coroutineScope {
            Catalog.categories.map { c ->
                async {
                    val hits = Catalog.searchCategory(c, q)
                    val merged = (s.results.orEmpty() + hits.map { it to c }).distinctBy { it.first.url }
                    s.results = merged.sortedWith(
                        compareByDescending<Pair<Entry, Category>> { Catalog.score(it.first.name, q) }.thenByDescending { it.first.modified }
                    )
                    done++
                }
            }.awaitAll()
        }
        s.resultsFor = key
        loading = false
        Store.recentSearches = (listOf(q) + Store.recentSearches.filter { !it.equals(q, true) })
    }

    val all = s.results.orEmpty()
    val cats = all.map { it.second }.distinct()
    val shown = s.filter?.let { f -> all.filter { it.second.url == f } } ?: all

    LazyVerticalGrid(
        columns = GridCells.Adaptive(150.dp),
        state = s.grid,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 48.dp, vertical = 28.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text("Search", fontSize = 30.sp, fontWeight = FontWeight.Black, color = C.text)
                Box(
                    Modifier.fillMaxWidth(0.7f).clip(RoundedCornerShape(12.dp)).background(C.surface)
                        .border(2.dp, if (fieldFocused) Color.White else Color.Transparent, RoundedCornerShape(12.dp))
                        .padding(horizontal = 20.dp, vertical = 14.dp)
                ) {
                    BasicTextField(
                        value = s.query,
                        onValueChange = { s.query = it },
                        singleLine = true,
                        textStyle = TextStyle(color = C.text, fontSize = 22.sp),
                        cursorBrush = SolidColor(C.accent),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { submitted++; keyboard?.hide() }),
                        modifier = Modifier.fillMaxWidth().focusRequester(focus).onFocusChanged { fieldFocused = it.isFocused }.remoteFriendlyTextField(),
                        decorationBox = { inner ->
                            if (s.query.isEmpty()) Text("Movie or series name — e.g. spider man, pushpa", color = C.faint, fontSize = 22.sp)
                            inner()
                        },
                    )
                }
                val recent = Store.recentSearches
                if (s.query.isBlank() && recent.isNotEmpty()) {
                    Text("Recent searches", color = C.dim, fontSize = 14.sp)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        items(recent.take(8)) { r -> Pill(r, { s.query = r; submitted++ }) }
                    }
                }
                if (!indexReady) Text(
                    "Preparing smart search (finds titles even with spelling mistakes)…  ${SearchIndex.progress.intValue} / ${SearchIndex.total}",
                    color = C.faint, fontSize = 13.sp,
                )
                when {
                    loading -> Text("Searching all DhakaFlix servers…  $done / ${Catalog.categories.size}", color = C.dim)
                    s.results?.isEmpty() == true && s.query.trim().length >= 2 -> Text("No results for “${s.query.trim()}”. Try fewer words.", color = C.dim)
                }
                // Filter results by category
                if (cats.size > 1) LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(vertical = 4.dp)) {
                    item { Pill("All ${all.size}", { s.filter = null }, selected = s.filter == null) }
                    items(cats, key = { it.url }) { c ->
                        Pill("${c.title} ${all.count { it.second == c }}", { s.filter = c.url }, selected = s.filter == c.url)
                    }
                }
            }
        }
        items(shown, key = { it.first.url }) { (e, c) ->
            val m = if (s.lastFocus == e.url) searchRestore() else Modifier
            Box(contentAlignment = Alignment.TopCenter) {
                PosterCard(
                    e.url, e.name,
                    caption = listOfNotNull(Titles.year(e.name), c.title).joinToString(" · "),
                    onClick = { s.lastFocus = e.url; nav.go(Route.Folder(e.url, e.name)) },
                    modifier = m,
                )
            }
        }
    }
}

@Composable
private fun searchRestore(): Modifier {
    val fr = remember { FocusRequester() }
    LaunchedEffect(Unit) { delay(60); runCatching { fr.requestFocus() }; SearchCache.lastFocus = null }
    return Modifier.focusRequester(fr)
}
