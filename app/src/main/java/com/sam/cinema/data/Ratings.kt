package com.sam.cinema.data

import android.util.LruCache
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.URLEncoder
import kotlin.math.abs

/** IMDb rating ("8.7") and Rotten Tomatoes Tomatometer (73) for a title. Either may be missing. */
data class Rating(val imdb: String?, val rt: Int?) {
    val isEmpty get() = imdb == null && rt == null
}

/**
 * Looks up ratings without any account:
 *  - IMDb: IMDb's title suggestions → id, then the public Cinemeta service → rating.
 *  - Rotten Tomatoes: the score shown on its search page.
 * Results live in memory only (no storage), at most 2 lookups run at once, so browsing stays smooth.
 */
object Ratings {
    private const val UA = "Mozilla/5.0 (Linux; Android 14; TV) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120 Safari/537.36"
    private val cache = LruCache<String, Rating>(800)
    private val inflight = HashMap<String, CompletableDeferred<Rating>>()
    private val gate = Semaphore(2)

    fun cached(key: String): Rating? = cache.get(key)

    /** Same title requested by several cards at once → one lookup. */
    suspend fun get(key: String, folderName: String): Rating {
        cache.get(key)?.let { return it }
        var owner = false
        val d = synchronized(inflight) {
            inflight[key] ?: CompletableDeferred<Rating>().also { inflight[key] = it; owner = true }
        }
        if (!owner) return d.await()
        try {
            val (r, complete) = gate.withPermit { lookup(folderName) }
            if (complete) cache.put(key, r) // a network hiccup is retried later, not remembered as "no rating"
            d.complete(r)
            return r
        } catch (e: Throwable) {
            d.completeExceptionally(e); throw e
        } finally {
            synchronized(inflight) { inflight.remove(key) }
        }
    }

    private suspend fun lookup(folderName: String): Pair<Rating, Boolean> = withContext(Dispatchers.IO) {
        val title = Txt.cleanTitle(folderName).ifEmpty { folderName }.replace('-', ' ').trim()
        val year = Titles.year(folderName)?.toIntOrNull()
        val series = folderName.contains("Series", true) || folderName.contains("TV ", true)
        var ok = true
        suspend fun <T> safe(block: suspend () -> T?): T? = try { block() }
            catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: java.io.IOException) { ok = false; null }   // offline: try again later
            catch (e: Exception) { null }                          // not found / page changed: no badge
        val imdb = safe { imdb(title, year, series) }
        val rt = safe { rottenTomatoes(title, year) }
        Rating(imdb, rt) to ok
    }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8").replace("+", "%20")

    private fun same(a: String, b: String) = Txt.words(a).joinToString("") == Txt.words(b).joinToString("")

    private suspend fun imdb(title: String, year: Int?, series: Boolean): String? {
        val q = if (year != null) "$title $year" else title
        val first = Txt.words(q).firstOrNull()?.firstOrNull() ?: 'x'
        val json = JSONObject(Net.fetch("https://v3.sg.media-imdb.com/suggestion/$first/${enc(q.lowercase())}.json", UA))
        val d = json.optJSONArray("d") ?: return null
        var id: String? = null
        for (i in 0 until d.length()) {
            val o = d.getJSONObject(i)
            val tt = o.optString("id"); if (!tt.startsWith("tt")) continue
            val y = o.optInt("y", 0)
            if (year != null && y != 0 && abs(y - year) > 1) continue
            if (!same(o.optString("l"), title) && i > 0) continue
            id = tt; break
        }
        id ?: return null
        val type = if (series) "series" else "movie"
        val meta = JSONObject(Net.fetch("https://v3-cinemeta.strem.io/meta/$type/$id.json", UA)).optJSONObject("meta")
            ?: JSONObject(Net.fetch("https://v3-cinemeta.strem.io/meta/${if (series) "movie" else "series"}/$id.json", UA)).optJSONObject("meta")
        return meta?.optString("imdbRating")?.takeIf { it.isNotBlank() && it != "null" }
    }

    /** Reads `<search-page-media-row … release-year="2014" tomatometer-score="73">…alt="Interstellar"` without Regex. */
    private suspend fun rottenTomatoes(title: String, year: Int?): Int? {
        val html = Net.fetch("https://www.rottentomatoes.com/search?search=${enc(title)}", UA)
        var p = html.indexOf("<search-page-media-row")
        while (p >= 0) {
            val end = html.indexOf('>', p).takeIf { it > 0 } ?: break
            val tag = html.substring(p, end)
            val next = html.indexOf("<search-page-media-row", end)
            val block = html.substring(end, if (next > 0) next else minOf(html.length, end + 3000))
            val name = attr(block, "alt") ?: ""
            val y = (attr(tag, "release-year") ?: "").ifEmpty { attr(tag, "start-year") ?: "" }.toIntOrNull()
            val score = attr(tag, "tomatometer-score")?.toIntOrNull()
            if (score != null && same(name, title) && (year == null || y == null || abs(y - year) <= 1)) return score
            p = next
        }
        return null
    }

    private fun attr(s: String, name: String): String? {
        val k = s.indexOf("$name=\"").takeIf { it >= 0 } ?: return null
        val start = k + name.length + 2
        val e = s.indexOf('"', start).takeIf { it >= 0 } ?: return null
        return s.substring(start, e)
    }
}
