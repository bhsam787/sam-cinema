package com.sam.cinema.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONArray
import java.io.File
import java.net.URLEncoder
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.Charset
import java.util.zip.GZIPInputStream

data class SubResult(
    val id: String,
    val fileName: String,
    val language: String,
    val format: String,
    val downloads: Int,
    val encoding: String,
    val downloadUrl: String,
    val exactMatch: Boolean,
)

/**
 * Online subtitles from OpenSubtitles (no account / key needed).
 * Files go to the app cache folder and are deleted when the player closes,
 * so they never pile up on the TV.
 */
object Subtitles {
    private const val API = "https://rest.opensubtitles.org/search"
    private const val UA = "TemporaryUserAgent"

    val languages = listOf(
        "eng" to "English", "ben" to "Bangla", "hin" to "Hindi", "ara" to "Arabic",
        "spa" to "Spanish", "fre" to "French", "ind" to "Indonesian", "may" to "Malay",
        "urd" to "Urdu", "tam" to "Tamil", "kor" to "Korean", "chi" to "Chinese",
        "jpn" to "Japanese", "tur" to "Turkish", "por" to "Portuguese", "ger" to "German",
    )

    fun dir(ctx: Context) = File(ctx.cacheDir, "subs").apply { mkdirs() }

    fun clearCache(ctx: Context) {
        dir(ctx).listFiles()?.forEach { it.delete() }
    }

    /**
     * Searches by file fingerprint first (perfectly synced results), then by name.
     * [videoUrl] is used to compute the OpenSubtitles hash from 128 KB of the stream.
     */
    suspend fun search(query: String, langs: List<String>, videoUrl: String?, season: Int?, episode: Int?): List<SubResult> =
        withContext(Dispatchers.IO) {
            val lang = langs.ifEmpty { listOf("eng") }.joinToString(",")
            val out = LinkedHashMap<String, SubResult>()
            if (videoUrl != null) {
                runCatching {
                    val (size, hash) = movieHash(videoUrl)
                    parse(Net.get("$API/moviebytesize-$size/moviehash-$hash/sublanguageid-$lang", UA), true)
                        .forEach { out[it.id] = it }
                }
            }
            val q = URLEncoder.encode(query.trim().lowercase(), "UTF-8").replace("+", "%20")
            val path = buildString {
                if (episode != null) append("/episode-$episode")
                append("/query-$q")
                if (season != null) append("/season-$season")
                append("/sublanguageid-$lang")
            }
            runCatching { parse(Net.get(API + path, UA), false) }.getOrDefault(emptyList())
                .sortedByDescending { it.downloads }
                .forEach { if (it.id !in out) out[it.id] = it }
            out.values.toList().take(60)
        }

    /** Downloads, unzips and converts to UTF-8. Returns the local file. */
    suspend fun download(ctx: Context, r: SubResult): File = withContext(Dispatchers.IO) {
        val req = Request.Builder().url(r.downloadUrl).header("User-Agent", UA).build()
        val bytes = Net.client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) error("Download failed (${resp.code})")
            GZIPInputStream(resp.body!!.byteStream()).readBytes()
        }
        val text = decode(bytes, r.encoding)
        val ext = r.format.lowercase().ifEmpty { "srt" }
        File(dir(ctx), "${r.id}.$ext").apply { writeText(text, Charsets.UTF_8) }
    }

    /** Copies a subtitle that sits next to the video on the server into the cache. */
    suspend fun fetchServerSub(ctx: Context, url: String): File = withContext(Dispatchers.IO) {
        val bytes = Net.client.newCall(Request.Builder().url(url).build()).execute().use { it.body!!.bytes() }
        val ext = url.substringAfterLast('.').lowercase()
        File(dir(ctx), "server_${url.hashCode()}.$ext").apply { writeText(decode(bytes, ""), Charsets.UTF_8) }
    }

    private fun decode(bytes: ByteArray, declared: String): String {
        // BOM / valid UTF-8 first, then the encoding OpenSubtitles reported, then Windows-1252.
        if (bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte())
            return String(bytes, 3, bytes.size - 3, Charsets.UTF_8)
        if (bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()) return String(bytes, Charsets.UTF_16LE)
        if (bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte()) return String(bytes, Charsets.UTF_16BE)
        val utf8 = Charsets.UTF_8.newDecoder()
        runCatching { return utf8.decode(ByteBuffer.wrap(bytes)).toString() }
        val cs = runCatching { Charset.forName(declared.ifBlank { "windows-1252" }) }.getOrDefault(Charset.forName("windows-1252"))
        return String(bytes, cs)
    }

    private fun parse(json: String, exact: Boolean): List<SubResult> {
        val arr = runCatching { JSONArray(json) }.getOrNull() ?: return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.getJSONObject(i)
            val fmt = o.optString("SubFormat").lowercase()
            if (fmt !in setOf("srt", "ass", "ssa", "vtt", "sub", "")) return@mapNotNull null
            SubResult(
                id = o.optString("IDSubtitleFile"),
                fileName = o.optString("SubFileName"),
                language = o.optString("LanguageName"),
                format = fmt.ifEmpty { "srt" },
                downloads = o.optString("SubDownloadsCnt").toIntOrNull() ?: 0,
                encoding = o.optString("SubEncoding"),
                downloadUrl = o.optString("SubDownloadLink"),
                exactMatch = exact,
            )
        }.filter { it.downloadUrl.isNotEmpty() }
    }

    /** OpenSubtitles hash: size + 64-bit sums of the first and last 64 KB. */
    private fun movieHash(url: String): Pair<Long, String> {
        val chunk = 65536L
        val size = Net.client.newCall(Request.Builder().url(url).head().build()).execute()
            .use { it.header("Content-Length")?.toLong() } ?: error("no size")
        fun range(from: Long): ByteArray =
            Net.client.newCall(Request.Builder().url(url).header("Range", "bytes=$from-${from + chunk - 1}").build())
                .execute().use { it.body!!.bytes() }
        var hash = size
        for (b in listOf(range(0), range(maxOf(0, size - chunk)))) {
            val buf = ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN)
            while (buf.remaining() >= 8) hash += buf.long
        }
        return size to "%016x".format(hash)
    }
}
