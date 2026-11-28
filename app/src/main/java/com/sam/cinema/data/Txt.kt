package com.sam.cinema.data

/**
 * Hand-written text helpers for hot paths (tens of thousands of names).
 * Android's Regex allocates native memory per match that is only freed by GC; on a 1.8 GB TV
 * that piled up to hundreds of MB, so these loops avoid Regex entirely.
 */
object Txt {
    private fun isYearAt(s: String, i: Int): Boolean {
        if (i < 0 || i + 4 > s.length) return false
        val c0 = s[i]; val c1 = s[i + 1]
        if (!((c0 == '1' && c1 == '9') || (c0 == '2' && c1 == '0'))) return false
        if (!s[i + 2].isDigit() || !s[i + 3].isDigit()) return false
        if (i > 0 && s[i - 1].isDigit()) return false
        if (i + 4 < s.length && s[i + 4].isDigit()) return false
        return true
    }

    /** First stand-alone 19xx/20xx in the text. */
    fun yearIn(s: String): String? {
        for (i in 0..s.length - 4) if (isYearAt(s, i)) return s.substring(i, i + 4)
        return null
    }

    private val bucketWords = setOf("1080p", "720p", "4k", "&", "and", "before", "older", "")

    /** "(2026)", "(2026) RAW", "2026", "2000 & Before", "(1995) 1080p & Before", "(1960-1994)" → latest year. */
    fun bucketYear(name: String): Int? {
        val s = name.trim()
        var i = 0
        val paren = s.startsWith("(")
        if (paren) { i = 1; while (i < s.length && s[i] == ' ') i++ }
        if (!isYearAt(s, i) && !(i + 4 <= s.length && (0..3).all { s[i + it].isDigit() })) return null
        var year = s.substring(i, i + 4).toInt()
        i += 4
        var j = i; while (j < s.length && s[j] == ' ') j++
        if (j < s.length && s[j] == '-') {
            j++; while (j < s.length && s[j] == ' ') j++
            if (j + 4 <= s.length && (0..3).all { s[j + it].isDigit() }) { year = s.substring(j, j + 4).toInt(); i = j + 4 }
        }
        if (paren) {
            while (i < s.length && s[i] == ' ') i++
            return if (i < s.length && s[i] == ')') year else null // "(2026) anything" is a group
        }
        // plain "2026 …": only allowed extra words like "& Before", "1080p"
        val rest = s.substring(i).lowercase().split(' ')
        return if (rest.all { it in bucketWords }) year else null
    }

    /** Letters/digits only, lower-case words. "Spider-Man: No Way Home" → [spider, man, no, way, home] */
    fun words(s: String): List<String> {
        val out = ArrayList<String>(6)
        val sb = StringBuilder()
        for (ch in s) {
            if (ch.isLetterOrDigit()) sb.append(ch.lowercaseChar())
            else if (sb.isNotEmpty()) { out += sb.toString(); sb.setLength(0) }
        }
        if (sb.isNotEmpty()) out += sb.toString()
        return out
    }

    /** Title part of a release name: drops "001. ", "(2010) 720p [Dual Audio]" etc. */
    fun cleanTitle(name: String): String {
        var s = name
        // "001. Title"
        var k = 0; while (k < s.length && k < 3 && s[k].isDigit()) k++
        if (k in 1..3 && k + 1 < s.length && s[k] == '.' && s[k + 1] == ' ') s = s.substring(k + 2)
        // cut at the first "(...)" that contains a year
        var p = s.indexOf('(')
        while (p >= 0) {
            val close = s.indexOf(')', p).let { if (it < 0) s.length else it }
            if (yearIn(s.substring(p, close)) != null) return s.substring(0, p).trimEnd(' ', '-', '–').ifEmpty { s }
            p = s.indexOf('(', p + 1)
        }
        val b = s.indexOf('[')
        return (if (b > 0) s.substring(0, b) else s).trimEnd(' ', '-', '–')
    }

    /** "yyyy-MM-dd HH:mm" → sortable 202611271230 */
    fun dateKey(s: String): Long {
        val d = StringBuilder(12)
        for (ch in s) if (ch.isDigit()) d.append(ch)
        return if (d.length >= 12) d.substring(0, 12).toLong() else 0L
    }

    /** Natural order: "Episode 2" < "Episode 10". */
    private fun Char.isAsciiDigit() = this in '0'..'9'

    val natural: Comparator<String> = Comparator { a, b ->
        var i = 0; var j = 0
        while (i < a.length && j < b.length) {
            val ca = a[i]; val cb = b[j]
            if (ca.isAsciiDigit() && cb.isAsciiDigit()) {
                val si = i; while (i < a.length && a[i].isAsciiDigit()) i++
                val sj = j; while (j < b.length && b[j].isAsciiDigit()) j++
                val na = a.substring(si, i).trimStart('0'); val nb = b.substring(sj, j).trimStart('0')
                if (na.length != nb.length) return@Comparator na.length - nb.length
                val c = na.compareTo(nb); if (c != 0) return@Comparator c
            } else {
                val c = ca.lowercaseChar().compareTo(cb.lowercaseChar()); if (c != 0) return@Comparator c
                i++; j++
            }
        }
        (a.length - i) - (b.length - j)
    }

    /** "Season 1", "S01", "Part 2", "Volume 3", "Series 4", "Book 1" — folders that hold episodes. */
    fun isSeasonLike(name: String): Boolean {
        val n = name.trim().lowercase()
        if (n.length >= 2 && n[0] == 's' && n[1].isAsciiDigit()) return true
        return listOf("season", "part", "volume", "vol", "series", "book", "chapter", "episode").any { n.startsWith(it) } ||
            (n.isNotEmpty() && n.all { it.isAsciiDigit() })
    }

    /** Side folders that are not seasons. */
    fun isExtrasLike(name: String): Boolean {
        val n = name.trim().lowercase()
        return listOf("sub", "subs", "subtitle", "subtitles", "extras", "extra", "featurettes", "sample", "samples", "screens", "screenshots", "artwork", "poster", "posters", "covers").any { n == it || n.startsWith("$it ") }
    }

    /** One row of an h5ai fallback table. */
    class Row(val href: String, val name: String, val date: String, val size: String)

    /** Scans the h5ai HTML table without Regex. */
    fun h5aiRows(html: String, dirsOnly: Boolean = false): List<Row> {
        val out = ArrayList<Row>()
        val a = "<td class=\"fb-n\"><a href=\""
        var p = html.indexOf(a)
        while (p >= 0) {
            val hs = p + a.length
            val he = html.indexOf('"', hs); if (he < 0) break
            val ns = html.indexOf('>', he) + 1
            val ne = html.indexOf("</a>", ns); if (ne < 0) break
            val href = html.substring(hs, he)
            val ds = html.indexOf("<td class=\"fb-d\">", ne).let { if (it < 0) -1 else it + 17 }
            val de = if (ds > 0) html.indexOf('<', ds) else -1
            val ss = if (de > 0) html.indexOf("<td class=\"fb-s\">", de).let { if (it < 0) -1 else it + 17 } else -1
            val se = if (ss > 0) html.indexOf('<', ss) else -1
            if (href != ".." && href != "../" && (!dirsOnly || href.endsWith("/"))) {
                out += Row(href, html.substring(ns, ne), if (de > 0) html.substring(ds, de) else "", if (se > 0) html.substring(ss, se) else "")
            }
            p = html.indexOf(a, if (se > 0) se else ne)
        }
        return out
    }
}
