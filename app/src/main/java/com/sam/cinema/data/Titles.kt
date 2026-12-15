package com.sam.cinema.data

import java.util.Locale

/** Turns release-style folder/file names into clean display text. */
object Titles {
    private val rankPrefix = Regex("""^\d{1,3}\.\s+""")
    private val yearParen = Regex("""\((?:TV\s+(?:Mini\s+)?Series\s+|Web\s+Series\s+)?((?:19|20)\d{2})[^)]*\)""", RegexOption.IGNORE_CASE)
    private val anyYear = Regex("""(?<!\d)((?:19|20)\d{2})(?!\d)""")
    private val quality = Regex("""(2160p|1080p|720p|576p|480p|4K|UHD)""", RegexOption.IGNORE_CASE)
    private val episodeRx = Regex("""[Ss](\d{1,2})[ ._-]?[Ee](\d{1,3})""")
    private val altEpisode = Regex("""(?<![A-Za-z])(?:Episode|Ep|E)[ ._-]?(\d{1,3})(?!\d)""", RegexOption.IGNORE_CASE)

    fun clean(name: String): String {
        if (name.contains('(') && Txt.yearIn(name) != null) Txt.cleanTitle(name.trim()).let { if (it.isNotEmpty() && it != name.trim()) return it }
        var n = name.trim()
        if (n.substringAfterLast('.', "").lowercase() in Entry.VIDEO_EXT) n = n.substringBeforeLast('.')
        n = n.replace(rankPrefix, "")
        yearParen.find(n)?.let { return n.substring(0, it.range.first).trim().trimEnd('-', '–', ' ').ifEmpty { n } }
        // release-style names: Title.2010.1080p.BluRay...
        val dotted = n.replace('.', ' ').replace('_', ' ')
        val cut = listOfNotNull(anyYear.find(dotted)?.range?.first, quality.find(dotted)?.range?.first, dotted.indexOf('[').takeIf { it > 0 })
            .filter { it > 0 }.minOrNull()
        return (if (cut != null) dotted.substring(0, cut) else dotted).trim().trimEnd('-', '(', ' ').ifEmpty { n }
    }

    /**
     * Position in a ranked list from names like "001. The Shawshank Redemption (1994)…"
     * (a few folders lack the dot: "083 Good Will Hunting"). Only used inside ranked categories.
     */
    fun rank(name: String): Int? = rankRx.find(name.trim())?.groupValues?.get(1)?.toIntOrNull()?.takeIf { it > 0 }
    fun withoutRank(name: String): String = name.trim().replaceFirst(rankRx, "")
    private val rankRx = Regex("""^(\d{1,3})\.?\s+""")

    /** Year inside the first "(…)" ("2012 (2009)" → 2009), else the first year anywhere. */
    fun year(name: String): String? = Txt.yearIn(name.substring(name.indexOf('(').coerceAtLeast(0))) ?: Txt.yearIn(name)

    fun quality(name: String): String? = quality.find(name)?.value?.lowercase(Locale.US)?.let {
        if (it == "4k" || it == "uhd" || it == "2160p") "4K" else it
    }

    fun badges(name: String): List<String> {
        val out = mutableListOf<String>()
        quality(name)?.let { out += it.uppercase() }
        if (name.contains("Dual Audio", true)) out += "Dual Audio"
        if (name.contains("Hindi", true) && name.contains("Dubbed", true)) out += "Hindi Dubbed"
        if (name.contains("HDR", false)) out += "HDR"
        if (name.contains("ESub", true)) out += "Subtitles"
        if (name.contains("TV Series", true) || name.contains("Mini Series", true)) out += "Series"
        return out
    }

    /** Season/episode numbers from a file name, if any. */
    fun episode(name: String): Pair<Int, Int>? =
        episodeRx.find(name)?.let { it.groupValues[1].toInt() to it.groupValues[2].toInt() }

    fun episodeLabel(fileName: String): String {
        episode(fileName)?.let { (s, e) -> return "S%02d · Episode %d".format(s, e) }
        altEpisode.find(fileName)?.let { return "Episode ${it.groupValues[1].toInt()}" }
        return clean(fileName)
    }

    /** Natural sort so "Episode 2" comes before "Episode 10". */
    val natural: Comparator<String> = Txt.natural

    fun formatSize(bytes: Long): String = when {
        bytes <= 0 -> ""
        bytes >= 1L shl 30 -> "%.1f GB".format(bytes / (1L shl 30).toDouble())
        else -> "%d MB".format(bytes / (1L shl 20))
    }

    fun formatTime(ms: Long): String {
        val s = (ms / 1000).coerceAtLeast(0)
        val h = s / 3600; val m = (s % 3600) / 60; val sec = s % 60
        return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%d:%02d".format(m, sec)
    }
}
