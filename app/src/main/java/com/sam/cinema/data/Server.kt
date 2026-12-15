package com.sam.cinema.data

import android.text.Html
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.URLDecoder
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/** One file or folder on a DhakaFlix (h5ai) server. */
data class Entry(
    val url: String,
    val name: String,
    val isDir: Boolean,
    val size: Long = 0,
    val modified: Long = 0,
) {
    val ext: String get() = name.substringAfterLast('.', "").lowercase()
    val isVideo: Boolean get() = !isDir && ext in VIDEO_EXT
    val isImage: Boolean get() = !isDir && ext in IMAGE_EXT
    val isSubtitle: Boolean get() = !isDir && ext in SUB_EXT
    val parentUrl: String get() = url.trimEnd('/').substringBeforeLast('/') + "/"

    companion object {
        val VIDEO_EXT = setOf("mkv", "mp4", "avi", "m4v", "webm", "ts", "m2ts", "mov", "wmv", "flv", "mpg", "mpeg", "3gp", "vob")
        val IMAGE_EXT = setOf("jpg", "jpeg", "png", "webp")
        val SUB_EXT = setOf("srt", "ass", "ssa", "vtt")
    }
}

object Net {
    val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    /** Like [get] but cancelled together with the coroutine (screen closed, query changed…). */
    suspend fun fetch(url: String, ua: String? = null): String =
        kotlinx.coroutines.suspendCancellableCoroutine { cont ->
            val req = Request.Builder().url(url).apply { if (ua != null) header("User-Agent", ua) }.build()
            val call = client.newCall(req)
            cont.invokeOnCancellation { call.cancel() }
            call.enqueue(object : okhttp3.Callback {
                override fun onFailure(call: okhttp3.Call, e: java.io.IOException) { if (cont.isActive) cont.resumeWith(Result.failure(e)) }
                override fun onResponse(call: okhttp3.Call, response: okhttp3.Response) {
                    val r = runCatching { response.use { if (!it.isSuccessful) error("HTTP ${it.code}"); it.body!!.string() } }
                    if (cont.isActive) cont.resumeWith(r)
                }
            })
        }

    fun get(url: String, ua: String? = null): String {
        val req = Request.Builder().url(url).apply { if (ua != null) header("User-Agent", ua) }.build()
        client.newCall(req).execute().use { r ->
            if (!r.isSuccessful) error("HTTP ${r.code}")
            return r.body!!.string()
        }
    }
}

/** Reads h5ai directory listings and uses its built-in search. */
object H5ai {
    private val dateFmt = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US)
    /** Last 60 folder listings, 15 min each — bounded so a low-RAM TV never fills up. */
    private val cache = java.util.Collections.synchronizedMap(
        object : LinkedHashMap<String, Pair<Long, List<Entry>>>(64, 0.75f, true) {
            override fun removeEldestEntry(e: MutableMap.MutableEntry<String, Pair<Long, List<Entry>>>?) = size > 60
        }
    )
    private const val TTL = 15 * 60 * 1000L

    /** [remember] = false for one-off peeks (poster lookups) so they don't push real listings out of the cache. */
    suspend fun list(url: String, fresh: Boolean = false, remember: Boolean = true): List<Entry> = withContext(Dispatchers.IO) {
        val hit = cache[url]
        if (!fresh && hit != null && System.currentTimeMillis() - hit.first < TTL) return@withContext hit.second
        val html = Net.fetch(url)
        val base = url.toHttpUrl()
        val out = Txt.h5aiRows(html).mapNotNull { r ->
            if (r.href.startsWith("?")) return@mapNotNull null
            val abs = base.resolve(r.href)?.toString() ?: return@mapNotNull null
            val name = decodeHtml(r.name).trim()
            val date = runCatching { synchronized(dateFmt) { dateFmt.parse(r.date)?.time } }.getOrNull() ?: 0L
            Entry(abs, name, r.href.endsWith("/"), parseSize(r.size), date)
        }
        if (remember) cache[url] = System.currentTimeMillis() to out
        out
    }

    /** Server-side search below [rootUrl]. Returns matching files & folders. */
    suspend fun search(rootUrl: String, pattern: String): List<Entry> = withContext(Dispatchers.IO) {
        val base = rootUrl.toHttpUrl()
        val path = "/" + base.pathSegments.filter { it.isNotEmpty() }.joinToString("/") + "/"
        val body = FormBody.Builder()
            .add("action", "get")
            .add("search[href]", path)
            .add("search[pattern]", pattern)
            .add("search[ignorecase]", "1")
            .build()
        val req = Request.Builder().url(rootUrl).post(body).build()
        val json = Net.client.newBuilder().callTimeout(40, TimeUnit.SECONDS).build()
            .newCall(req).execute().use { it.body!!.string() }
        val arr = JSONObject(json).optJSONArray("search") ?: return@withContext emptyList()
        (0 until arr.length()).mapNotNull { i ->
            val o = arr.getJSONObject(i)
            val href = o.getString("href")
            val abs = base.resolve(href)?.toString() ?: return@mapNotNull null
            val isDir = href.endsWith("/")
            val name = URLDecoder.decode(href.trimEnd('/').substringAfterLast('/').replace("+", "%2B"), "UTF-8")
            Entry(abs, name, isDir, o.optLong("size", 0), o.optLong("time", 0))
        }
    }

    private fun parseSize(s: String): Long {
        val p = s.trim().split(" ")
        val n = p.getOrNull(0)?.toDoubleOrNull() ?: return 0
        val mul = when (p.getOrNull(1)?.uppercase()) {
            "KB" -> 1024L; "MB" -> 1024L * 1024; "GB" -> 1024L * 1024 * 1024; else -> 1L
        }
        return (n * mul).toLong()
    }

    @Suppress("DEPRECATION")
    private fun decodeHtml(s: String): String =
        if (s.contains('&')) Html.fromHtml(s).toString() else s
}

/** Finds a poster image inside a title folder (cached, limited concurrency). */
object Posters {
    private val cache = ConcurrentHashMap<String, String>()
    private val gate = Semaphore(6)

    fun cached(folderUrl: String): String? = cache[folderUrl]?.ifEmpty { null }

    suspend fun posterFor(folderUrl: String): String? {
        cache[folderUrl]?.let { return it.ifEmpty { null } }
        val items = gate.withPermit { runCatching { H5ai.list(folderUrl, remember = false) }.getOrNull() } ?: return null
        val pick = pickPoster(items)
        cache[folderUrl] = pick?.url ?: ""
        return pick?.url
    }

    fun pickPoster(items: List<Entry>): Entry? {
        val imgs = items.filter { it.isImage }
        if (imgs.isEmpty()) return null
        return imgs.firstOrNull { it.name.contains("poster", true) }
            ?: imgs.firstOrNull { !it.name.contains("backdrop", true) && !it.name.contains("fanart", true) }
            ?: imgs.first()
    }

    /** Wide image for the detail page background: the largest picture. */
    fun pickBackdrop(items: List<Entry>): Entry? =
        items.filter { it.isImage }.let { imgs ->
            imgs.firstOrNull { it.name.contains("backdrop", true) || it.name.contains("fanart", true) }
                ?: imgs.maxByOrNull { it.size }
        }
}

/** [keepOrder]: a ranked list ("001. …", "002. …"): shown in rank order with #1, #2… badges, not newest first. */
data class Category(val title: String, val url: String, val series: Boolean = false, val keepOrder: Boolean = false)

object Catalog {
    const val HOME = "http://172.16.50.4/"
    val categories = listOf(
        Category("New English Movies", "http://172.16.50.7/DHAKA-FLIX-7/English%20Movies/"),
        Category("English Movies 1080p", "http://172.16.50.14/DHAKA-FLIX-14/English%20Movies%20%281080p%29/"),
        Category("TV & Web Series", "http://172.16.50.12/DHAKA-FLIX-12/TV-WEB-Series/", series = true),
        Category("Hindi Movies", "http://172.16.50.14/DHAKA-FLIX-14/Hindi%20Movies/"),
        Category("IMDb Top 250", "http://172.16.50.14/DHAKA-FLIX-14/IMDb%20Top-250%20Movies/", keepOrder = true),
        Category("Korean Series", "http://172.16.50.14/DHAKA-FLIX-14/KOREAN%20TV%20%26%20WEB%20Series/", series = true),
        Category("South Indian Movies", "http://172.16.50.14/DHAKA-FLIX-14/SOUTH%20INDIAN%20MOVIES/South%20Movies/"),
        Category("South Hindi Dubbed", "http://172.16.50.14/DHAKA-FLIX-14/SOUTH%20INDIAN%20MOVIES/Hindi%20Dubbed/"),
        Category("Kolkata Bangla Movies", "http://172.16.50.7/DHAKA-FLIX-7/Kolkata%20Bangla%20Movies/"),
        Category("Animation Movies", "http://172.16.50.14/DHAKA-FLIX-14/Animation%20Movies/"),
        Category("Animation 1080p", "http://172.16.50.14/DHAKA-FLIX-14/Animation%20Movies%20%281080p%29/"),
        Category("Anime & Cartoon Series", "http://172.16.50.10/DHAKA-FLIX-10/Anime%20%26%20Cartoon%20TV%20Series/", series = true),
        Category("Foreign Language Movies", "http://172.16.50.7/DHAKA-FLIX-7/Foreign%20Language%20Movies/"),
        Category("Documentary", "http://172.16.50.10/DHAKA-FLIX-10/Documentary/"),
        Category("3D Movies", "http://172.16.50.7/DHAKA-FLIX-7/3D%20Movies/"),
        Category("WWE & AEW Wrestling", "http://172.16.50.10/DHAKA-FLIX-10/WWE%20%26%20AEW%20Wrestling/"),
        Category("Awards & TV Shows", "http://172.16.50.10/DHAKA-FLIX-10/Awards%20%26%20TV%20Shows/"),
    )

    fun bucketYear(name: String): Int? = Txt.bucketYear(name)

    /**
     * Folders that only group titles: years ("2026", "(2025)", "(2026) RAW"), alphabet ranges,
     * languages ("Chinese Language"), "WWE Wrestling"… Real titles always carry a year, groups don't.
     */
    fun isBucket(name: String): Boolean = Txt.bucketYear(name) != null || Txt.yearIn(name) == null

    /** Newest titles under a category (or the top of a ranked list): looks inside the most recently updated group folders. */
    suspend fun rowItems(cat: Category, limit: Int = 40): List<Entry> =
        if (cat.keepOrder) inRankOrder(H5ai.list(cat.url).filter { it.isDir && !isBucket(it.name) }).take(limit)
        else latestUnder(cat.url, limit)

    /** Rank of a title folder in a ranked list (IMDb Top 250), from its own URL; null elsewhere. */
    fun rankOf(folderUrl: String): Int? {
        if (categoryOf(folderUrl)?.keepOrder != true) return null
        val name = URLDecoder.decode(folderUrl.trimEnd('/').substringAfterLast('/').replace("+", "%2B"), "UTF-8")
        return Titles.rank(name)
    }

    /** Ranked titles first (1, 2, 3…), anything without a rank after them, A–Z. */
    fun inRankOrder(titles: List<Entry>): List<Entry> =
        titles.sortedWith(compareBy<Entry>({ Titles.rank(it.name) ?: Int.MAX_VALUE }, { Titles.clean(it.name).lowercase() }))

    suspend fun latestUnder(url: String, limit: Int, depth: Int = 0): List<Entry> = coroutineScope {
        val dirs = H5ai.list(url).filter { it.isDir }
        val (buckets, titles) = dirs.partition { isBucket(it.name) }
        val fromBuckets = if (buckets.isNotEmpty() && depth < 2)
            buckets.sortedByDescending { it.modified }.take(4)
                .map { b -> async { runCatching { latestUnder(b.url, limit, depth + 1) }.getOrDefault(emptyList()) } }
                .awaitAll().flatten()
        else emptyList()
        (titles + fromBuckets).distinctBy { it.url }.sortedByDescending { it.modified }.take(limit)
    }

    /** Which category a server URL belongs to (for labels like "Hindi Movies"). */
    fun categoryOf(url: String): Category? = categories.filter { url.startsWith(it.url) }.maxByOrNull { it.url.length }

    // ---------------------------------------------------------------- search

    private fun norm(s: String) = Txt.words(s).joinToString(" ")

    /** Does a folder name match every word of the query? ("spider man" ↔ "Spider-Man", "spiderman") */
    fun matches(name: String, query: String): Boolean {
        val n = norm(Txt.cleanTitle(name).ifEmpty { name })
        val words = norm(query).split(" ").filter { it.isNotEmpty() }
        if (words.isEmpty()) return false
        val glued = n.replace(" ", "")
        return words.all { n.contains(it) } || glued.contains(words.joinToString(""))
    }

    /** Higher = better: exact title, title starts with query, all words at word starts. */
    fun score(name: String, query: String): Int {
        val t = norm(Txt.cleanTitle(name).ifEmpty { name }); val q = norm(query)
        return when {
            t == q -> 4
            t.startsWith(q) -> 3
            q.split(" ").all { w -> t.split(" ").any { it.startsWith(w) } } -> 2
            else -> 1
        }
    }

    /**
     * Searches one category. The server only does plain substring matching, so we ask it for the
     * longest word and filter the rest here — that makes "spider man" find "Spider-Man".
     */
    suspend fun searchCategory(cat: Category, query: String): List<Entry> {
        val words = norm(query).split(" ").filter { it.length >= 2 }
        val key = words.maxByOrNull { it.length } ?: return emptyList()
        return runCatching { H5ai.search(cat.url, key) }.getOrDefault(emptyList())
            .map { e ->
                if (e.isDir) e
                else Entry(e.parentUrl, URLDecoder.decode(e.parentUrl.trimEnd('/').substringAfterLast('/').replace("+", "%2B"), "UTF-8"), true, 0, e.modified)
            }
            .filter { it.isDir && !isBucket(it.name) && matches(it.name, query) }
            .distinctBy { it.url }
    }
}
