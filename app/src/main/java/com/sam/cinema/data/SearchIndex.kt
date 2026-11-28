package com.sam.cinema.data

import android.os.Process
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.asCoroutineDispatcher
import okhttp3.HttpUrl.Companion.toHttpUrl
import java.net.URLDecoder
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * In-memory index of every title on DhakaFlix (~40,000 names, a few MB of RAM, nothing on disk).
 * Lets search answer instantly and forgive spelling mistakes ("avangers" → Avengers).
 */
object SearchIndex {
    /** One low-priority thread of its own: building never competes with the UI or playback. */
    private val buildThread = java.util.concurrent.Executors.newSingleThreadExecutor { r ->
        Thread({ Process.setThreadPriority(Process.THREAD_PRIORITY_LOWEST); r.run() }, "search-index")
    }.asCoroutineDispatcher()
    private val scope = CoroutineScope(SupervisorJob() + buildThread)
    private var job: Job? = null
    private var builtAt = 0L
    /** Some folders couldn't be read (e.g. network not up yet): results may be missing, rebuild soon. */
    @Volatile private var incomplete = false

    val ready = mutableStateOf(false)
    val progress = mutableIntStateOf(0)          // categories finished
    val total get() = Catalog.categories.size

    private class Data(
        val parents: Array<String>,
        val parentIdx: IntArray,
        val segs: Array<String>,                 // encoded last path segment ("Inception%20%282010%29/")
        val tokens: Array<Array<String>>,        // normalised words of the clean title (+ year)
        val modified: LongArray,
        val cat: ByteArray,
    ) { val size get() = segs.size }

    @Volatile private var data: Data? = null

    /** Start building (once per 6 h). Safe to call often. */
    fun ensure(delayMs: Long = 0) {
        val maxAge = if (incomplete) 3 * 60_000L else 6 * 3600_000L
        val fresh = data != null && System.currentTimeMillis() - builtAt < maxAge
        if (fresh || job?.isActive == true) return
        job = scope.launch {
            if (delayMs > 0) kotlinx.coroutines.delay(delayMs)
            runCatching { build() }
        }
    }

    // ------------------------------------------------------------------ building


    private suspend fun build() {
        progress.intValue = 0
        val parents = ArrayList<String>()
        val pIdx = ArrayList<Int>(); val segs = ArrayList<String>(); val toks = ArrayList<Array<String>>()
        val mods = ArrayList<Long>(); val cats = ArrayList<Byte>()
        val lock = Any()
        val gate = Semaphore(2)
        var failures = 0
        parents += "" // index 0: entry stores a full URL

        fun add(url: String, abs: String, name: String, date: String, ci: Int, parentNoIn: Int): Int {
            var parentNo = parentNoIn
            val words = Txt.words(Txt.cleanTitle(name).ifEmpty { name }) + listOfNotNull(Txt.yearIn(name))
            synchronized(lock) {
                val p: Int; val seg: String
                if (abs.startsWith(url)) {
                    if (parentNo < 0) { parents += url; parentNo = parents.lastIndex }
                    p = parentNo; seg = abs.substring(url.length)
                } else { p = 0; seg = abs }
                pIdx += p; segs += seg; toks += words.toTypedArray()
                mods += Txt.dateKey(date); cats += ci.toByte()
            }
            return parentNo
        }

        suspend fun crawl(url: String, depth: Int, ci: Int) {
            val html = gate.withPermit { runCatching { Net.fetch(url) }.getOrNull() }
            if (html == null) { failures++; return }
            val base = url.toHttpUrl()
            val children = ArrayList<String>()
            var parentNo = -1
            for (r in Txt.h5aiRows(html, dirsOnly = true)) {
                val name = decode(r.name).trim()
                val abs = base.resolve(r.href)?.toString() ?: continue
                if (Catalog.isBucket(name)) {
                    if (depth < 3) children += abs
                    // named groups ("BBC Planet Earth Collection", "WWE Wrestling") are searchable too
                    if (Catalog.bucketYear(name) == null && !name.contains('—') && !Txt.isSeasonLike(name))
                        parentNo = add(url, abs, name, r.date, ci, parentNo)
                    continue
                }
                parentNo = add(url, abs, name, r.date, ci, parentNo)
            }
            for (c in children) crawl(c, depth + 1, ci)
        }

        coroutineScope {
            Catalog.categories.forEachIndexed { ci, c ->
                launch { crawl(c.url, 0, ci); withContext(Dispatchers.Main) { progress.intValue++ } }
            }
        }
        incomplete = failures > 0
        data = Data(parents.toTypedArray(), pIdx.toIntArray(), segs.toTypedArray(), toks.toTypedArray(), mods.toLongArray(), cats.toByteArray())
        builtAt = System.currentTimeMillis()
        withContext(Dispatchers.Main) { ready.value = true }
    }

    @Suppress("DEPRECATION")
    private fun decode(s: String) = if (s.contains('&')) android.text.Html.fromHtml(s).toString() else s

    // ------------------------------------------------------------------ searching

    private val stop = setOf("the", "a", "an", "of", "and", "in", "on")

    fun words(s: String): List<String> = Txt.words(s)

    /** Results best-first. Returns null while the index isn't built yet. */
    suspend fun search(query: String, limit: Int = 150): List<Pair<Entry, Category>>? = withContext(Dispatchers.Default) {
        val d = data ?: return@withContext null
        val all = words(query)
        val q = all.filter { it !in stop }.ifEmpty { all }
        if (q.isEmpty()) return@withContext emptyList()
        val glued = if (q.size > 1) listOf(q.joinToString("")) else null
        val full = all.joinToString("")

        val scores = IntArray(d.size)
        for (i in 0 until d.size) {
            if (i and 1023 == 0) ensureActive() // a newer keystroke cancels this scan
            val t = d.tokens[i]
            var s = score(q, t, full, all.size)
            if (glued != null) s = max(s, score(glued, t, full, all.size) - 5)
            scores[i] = s
        }
        if (incomplete && scores.none { it > 0 }) return@withContext null // let the servers answer instead
        (0 until d.size).filter { scores[it] > 0 }
            .sortedWith(compareByDescending<Int> { scores[it] }.thenByDescending { d.modified[it] })
            .take(limit)
            .map { i ->
                val url = d.parents[d.parentIdx[i]] + d.segs[i]
                val name = URLDecoder.decode(d.segs[i].trimEnd('/').substringAfterLast('/').replace("+", "%2B"), "UTF-8")
                Entry(url, name, true, 0, d.modified[i]) to Catalog.categories[d.cat[i].toInt()]
            }
    }

    /** 0 = no match. Every query word must match some title word (exactly, as a prefix, or with a typo). */
    private fun score(q: List<String>, t: Array<String>, full: String, nq: Int): Int {
        var total = 0
        for ((qi, w) in q.withIndex()) {
            var best = 0
            for ((ti, tw) in t.withIndex()) {
                val v = when {
                    tw == w -> 100
                    w.length >= 2 && tw.startsWith(w) -> 85
                    w.length >= 4 && tw.contains(w) -> 60
                    else -> {
                        val maxD = when { w.length >= 7 -> 2; w.length >= 4 -> 1; else -> 0 }
                        if (maxD == 0 || abs(tw.length - w.length) > maxD) 0
                        else if (tw[0] != w[0] && w.length < 6) 0
                        else {
                            val dist = osa(w, tw, maxD)
                            if (dist <= maxD) 75 - 12 * dist + (if (tw.length > w.length) 3 else 0) else {
                                // typo inside a prefix: "avengr" vs "avengers"
                                if (w.length >= 5 && tw.length > w.length && osa(w, tw.substring(0, w.length), 1) <= 1) 55 else 0
                            }
                        }
                    }
                }
                // words in the same order as the title score a bit more
                val bonus = if (v > 0 && ti == qi) 5 else 0
                best = max(best, v + bonus)
            }
            if (best == 0 && w.length >= 3) {
                // "spiderman" ↔ "spider man", "kgf" ↔ "K.G.F" — must start at a word
                if (t.indices.any { i -> gluedFrom(t, i).startsWith(w) }) best = 70
            }
            if (best == 0) return 0
            total += best
        }
        // whole title typed ("the godfather") beats titles that merely contain the words
        val g = gluedFrom(t, 0)
        if (g == full || (g.startsWith(full) && g.substring(full.length).all { it.isDigit() })) total += 60
        else if (full.length >= 4 && g.startsWith(full)) total += 25
        // prefer titles that are about as long as the query
        return total + max(0, 20 - 5 * abs(t.size - nq))
    }

    private fun gluedFrom(t: Array<String>, from: Int): String {
        val sb = StringBuilder()
        for (i in from until t.size) sb.append(t[i])
        return sb.toString()
    }

    /** Optimal-string-alignment distance (handles swapped letters), stops early above [max]. */
    private fun osa(a: String, b: String, maxD: Int): Int {
        val n = a.length; val m = b.length
        if (abs(n - m) > maxD) return maxD + 1
        var p2 = IntArray(m + 1); var p1 = IntArray(m + 1) { it }; var cur = IntArray(m + 1)
        for (i in 1..n) {
            cur[0] = i
            var rowMin = cur[0]
            for (j in 1..m) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                var v = min(min(p1[j] + 1, cur[j - 1] + 1), p1[j - 1] + cost)
                if (i > 1 && j > 1 && a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1]) v = min(v, p2[j - 2] + 1)
                cur[j] = v
                if (v < rowMin) rowMin = v
            }
            if (rowMin > maxD) return maxD + 1
            val t = p2; p2 = p1; p1 = cur; cur = t
        }
        return p1[m]
    }
}
