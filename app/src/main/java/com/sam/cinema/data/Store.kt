package com.sam.cinema.data

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.mutableIntStateOf
import org.json.JSONArray
import org.json.JSONObject

/** Watch progress for one video. */
data class Progress(
    val videoUrl: String,
    val title: String,        // movie / show name
    val label: String,        // episode label or ""
    val detailUrl: String,    // folder that represents the title (for poster + details)
    val position: Long,
    val duration: Long,
    val updated: Long,
) {
    val fraction: Float get() = if (duration > 0) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f
    val folderUrl: String get() = videoUrl.substringBeforeLast('/') + "/"
}

data class Favorite(val url: String, val name: String, val added: Long)

/**
 * Tiny key-value store (a few KB). Nothing big is ever saved on the TV:
 * videos stream, posters are only memory-cached, subtitles live in the cache dir.
 */
object Store {
    private lateinit var prefs: SharedPreferences

    /** Bumped on every change so screens can refresh. */
    val version = mutableIntStateOf(0)

    fun init(ctx: Context) {
        prefs = ctx.getSharedPreferences("sam", Context.MODE_PRIVATE)
    }

    // ---------- progress ----------
    private fun progressMap(): MutableMap<String, Progress> {
        val arr = JSONArray(prefs.getString("progress", "[]"))
        val out = LinkedHashMap<String, Progress>()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val p = Progress(
                o.getString("u"), o.getString("t"), o.optString("l"), o.optString("d"),
                o.getLong("p"), o.getLong("n"), o.getLong("w"),
            )
            out[p.videoUrl] = p
        }
        return out
    }

    private fun saveProgressMap(m: Map<String, Progress>) {
        val arr = JSONArray()
        m.values.sortedByDescending { it.updated }.take(300).forEach { p ->
            arr.put(JSONObject().put("u", p.videoUrl).put("t", p.title).put("l", p.label).put("d", p.detailUrl)
                .put("p", p.position).put("n", p.duration).put("w", p.updated))
        }
        prefs.edit().putString("progress", arr.toString()).apply()
        version.intValue++
    }

    fun progress(videoUrl: String): Progress? = progressMap()[videoUrl]

    fun saveProgress(p: Progress) {
        val m = progressMap()
        m[p.videoUrl] = p
        saveProgressMap(m)
    }

    fun markWatched(videoUrl: String) {
        val m = progressMap()
        m[videoUrl]?.let { m[videoUrl] = it.copy(position = it.duration, updated = System.currentTimeMillis()) }
        saveProgressMap(m)
    }

    fun isWatched(videoUrl: String): Boolean = progress(videoUrl)?.let { it.duration > 0 && it.fraction > 0.93f } ?: false

    /** Hides a title from "Recently Watched" (watched marks are kept). It reappears if watched again. */
    fun removeFromContinue(detailUrl: String) {
        val o = JSONObject(prefs.getString("hidden", "{}"))
        o.put(detailUrl, System.currentTimeMillis())
        prefs.edit().putString("hidden", o.toString()).apply()
        version.intValue++
    }

    /** Last 20 titles watched (one card per movie/show), newest first — finished ones included. */
    fun continueWatching(): List<Progress> {
        val hidden = JSONObject(prefs.getString("hidden", "{}"))
        return progressMap().values.sortedByDescending { it.updated }
            .distinctBy { it.detailUrl.ifEmpty { it.folderUrl } }
            .filter { it.position > 0 && it.updated > hidden.optLong(it.detailUrl.ifEmpty { it.folderUrl }, 0L) }
            .take(20)
    }

    /** Latest progress anywhere inside a title (used by a series' "Resume" button). */
    fun latestFor(detailUrl: String): Progress? =
        progressMap().values.filter { it.detailUrl == detailUrl }.maxByOrNull { it.updated }

    // ---------- my list ----------
    fun favorites(): List<Favorite> {
        val arr = JSONArray(prefs.getString("favs", "[]"))
        return (0 until arr.length()).map {
            val o = arr.getJSONObject(it); Favorite(o.getString("u"), o.getString("n"), o.getLong("a"))
        }.sortedByDescending { it.added }
    }

    fun isFavorite(url: String) = favorites().any { it.url == url }

    fun toggleFavorite(url: String, name: String) {
        val list = favorites().toMutableList()
        if (!list.removeAll { it.url == url }) list.add(Favorite(url, name, System.currentTimeMillis()))
        val arr = JSONArray()
        list.forEach { arr.put(JSONObject().put("u", it.url).put("n", it.name).put("a", it.added)) }
        prefs.edit().putString("favs", arr.toString()).apply()
        version.intValue++
    }

    // ---------- settings ----------
    var subtitleLanguages: List<String>
        get() = prefs.getString("subLangs", "eng")!!.split(",").filter { it.isNotBlank() }
        set(v) = prefs.edit().putString("subLangs", v.joinToString(",")).apply()

    var subtitleScale: Int
        get() = prefs.getInt("subScale", 100)
        set(v) = prefs.edit().putInt("subScale", v).apply()

    var audioLanguage: String?
        get() = prefs.getString("audioLang", null)
        set(v) = prefs.edit().putString("audioLang", v).apply()

    var recentSearches: List<String>
        get() = prefs.getString("recent", "")!!.split("\n").filter { it.isNotBlank() }
        set(v) = prefs.edit().putString("recent", v.take(8).joinToString("\n")).apply()
}
