package com.ganesh.livetv

import android.content.Context
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.BufferedInputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPInputStream

/**
 * XMLTV timestamp parse: strict (no lenient rollover of out-of-range fields,
 * which previously produced wrong programme times), with fallbacks for
 * offset-less timestamps (interpreted in the default timezone). 0 = invalid.
 */
private val XMLTV_DATE_FORMATS = listOf(
    "yyyyMMddHHmmss Z", "yyyyMMddHHmm Z", "yyyyMMddHHmmss", "yyyyMMddHHmm",
)

/** Per-thread formatters: SimpleDateFormat construction dominated EPG parse time. */
private val xmltvFormatters = ThreadLocal.withInitial {
    XMLTV_DATE_FORMATS.map { pattern ->
        java.text.SimpleDateFormat(pattern, Locale.US).apply { isLenient = false }
    }
}

internal fun parseXmltvDate(s: String?): Long {
    if (s.isNullOrBlank()) return 0L
    val t = s.trim()
    for (fmt in xmltvFormatters.get()) {
        try {
            fmt.parse(t)?.let { return it.time }
        } catch (_: Exception) {
            // try next pattern
        }
    }
    return 0L
}

/** InputStream that aborts once more than [maxBytes] bytes have been read. */
private class CountingInputStream(
    input: java.io.InputStream,
    private val maxBytes: Long,
) : java.io.FilterInputStream(input) {
    private var total = 0L

    private fun count(n: Int) {
        if (n > 0) {
            total += n
            if (total > maxBytes) throw java.io.IOException("EPG stream exceeds $maxBytes bytes")
        }
    }

    override fun read(): Int {
        val b = super.read()
        if (b >= 0) count(1)
        return b
    }

    override fun read(b: ByteArray, off: Int, len: Int): Int {
        val n = super.read(b, off, len)
        count(n)
        return n
    }
}

/** One programme entry from an XMLTV guide. */
data class Programme(
    val title: String,
    val startMs: Long,
    val endMs: Long,
)

/**
 * EPG loading/caching/matching.
 *
 * Guides are fetched at runtime (they change daily), parsed once with a
 * streaming XmlPullParser keeping only programmes for our channels, and
 * cached on-device in a compact TSV. Cache is reused for [MAX_AGE_MS];
 * on refresh failure the stale cache is used if present.
 * Result is keyed by our playlist [Channel.id].
 */
object Epg {

    private val SOURCES = listOf(
        "https://open-epg.com/files/india.xml.gz",
        "https://iptv-epg.org/files/epg-in.xml.gz",
    )
    private val MAX_AGE_MS = TimeUnit.HOURS.toMillis(20)
    private const val CACHE_FILE = "epg_cache.tsv"

    // Must exceed anything writeCache can legitimately produce: a cap below
    // the written size made the cache unreadable every launch (full
    // re-download forever) for large matched channel sets.
    private const val MAX_TSV_BYTES = 16 * 1024 * 1024

    /** Serializes load(): concurrent downloads raced on one cache temp file. */
    private val loadLock = Any()
    // Decompressed-size and wall-clock budgets for guide downloads: a
    // compromised/redirected source serving a gzip bomb or a slow-drip
    // stream must not OOM/hang a weak TV box (readTimeout is per-read only).
    private const val MAX_DECOMPRESSED_BYTES = 256L * 1024 * 1024
    private const val MAX_PARSE_MS = 180_000L
    private const val MAX_DISPLAY_NAMES = 20_000

    /** Known spelling variants between our playlist ids and guide ids. */
    private val ALIASES: Map<String, String> = mapOf(
        "abnandhrajyoti.in" to "abnandhrajyothy.in",
    )

    /**
     * Loads EPG for [channels]: fresh cache if available, otherwise downloads
     * the first source that parses. Returns an empty map on any failure
     * (guide UI simply shows no programme info then).
     */
    /**
     * Parsed cache entry for callers that already peeked ([peekCache]) for
     * instant display, so the same TSV is not read/parsed twice per launch.
     */
    fun peekCache(context: Context): Triple<Long, String?, Map<String, List<Programme>>>? =
        readCache(File(context.filesDir, CACHE_FILE))

    fun load(
        context: Context,
        channels: List<Channel>,
        cachedEntry: Triple<Long, String?, Map<String, List<Programme>>>? = null,
    ): Map<String, List<Programme>> = synchronized(loadLock) {
        val cacheFile = File(context.filesDir, CACHE_FILE)
        val cached = cachedEntry ?: readCache(cacheFile)
        val cachedAt = cached?.first ?: 0L
        // Freshness is tied to the exact channel set the cache was built for:
        // any-overlap freshness served a stale guide (missing the new
        // playlist's channels) for up to MAX_AGE_MS after a playlist switch.
        val channelTag = channels.map { it.id }.toSortedSet().joinToString(",").hashCode().toString()
        val fresh = cached != null &&
            System.currentTimeMillis() - cachedAt < MAX_AGE_MS &&
            cached.second == channelTag
        if (fresh) return cached!!.third

        for (url in SOURCES) {
            try {
                val parsed = downloadAndParse(url, channels) ?: continue
                if (parsed.values.any { it.isNotEmpty() }) {
                    writeCache(cacheFile, parsed, channelTag)
                    return parsed
                }
            } catch (_: Exception) {
                // try next source
            }
        }
        return cached?.third ?: emptyMap()
    }

    /** Per-thread formatter (was a fresh SimpleDateFormat per call). */
    private val timeFormatter = ThreadLocal.withInitial {
        SimpleDateFormat("h:mm a", Locale.getDefault())
    }

    /** Locale time like "7:30 PM" for programme boundary labels. */
    fun formatTime(ms: Long): String =
        timeFormatter.get().format(java.util.Date(ms))

    /** Instant cached programmes (any age), empty if no cache yet. */
    fun loadCached(context: Context): Map<String, List<Programme>> {
        val cached = readCache(File(context.filesDir, CACHE_FILE)) ?: return emptyMap()
        return cached.third
    }

    /**
     * (now, next) programme pair at [nowMs], either may be null.
     * Single-pass O(n) with no copy/sort, result-identical to the previous
     * sorted implementation for any input order (ties keep the earliest
     * entry in list order, mirroring the stable sort).
     */
    fun nowAndNext(programmes: List<Programme>, nowMs: Long): Pair<Programme?, Programme?> {
        if (programmes.isEmpty()) return null to null
        var now: Programme? = null
        for (p in programmes) {
            if (nowMs in p.startMs until p.endMs) {
                val cur = now
                if (cur == null || p.startMs < cur.startMs) now = p
            }
        }
        var next: Programme? = null
        val cur = now
        for (p in programmes) {
            val qualifies = if (cur != null) p.startMs >= cur.endMs else p.startMs > nowMs
            if (qualifies) {
                val best = next
                if (best == null || p.startMs < best.startMs) next = p
            }
        }
        return now to next
    }

    // ---- download + parse -------------------------------------------------

    private fun downloadAndParse(url: String, channels: List<Channel>): Map<String, List<Programme>>? {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 20_000
            readTimeout = 60_000
            instanceFollowRedirects = true
            setRequestProperty(
                "User-Agent",
                "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/120 Mobile Safari/537.36",
            )
        }
        if (conn.responseCode !in 200..299) {
            conn.disconnect()
            return null
        }
        val raw = BufferedInputStream(conn.inputStream)
        val head = ByteArray(2)
        raw.mark(2)
        val n = raw.read(head)
        raw.reset()
        val input = if (n == 2 && head[0] == 0x1f.toByte() && head[1] == 0x8b.toByte()) {
            GZIPInputStream(raw)
        } else {
            raw
        }
        return CountingInputStream(input, MAX_DECOMPRESSED_BYTES).use { parseXmltv(it, channels) }
    }

    /**
     * Streaming parse: first collect guide channel ids -> display names,
     * match them to our channels, then keep only their programmes.
     * Two passes over the same stream are not possible, so channel/programme
     * events are handled in one pass: channels precede programmes in XMLTV,
     * and the matcher is built from ids alone first via a lightweight
     * pre-scan is avoided by matching on the fly using id keys (display-name
     * matching uses a second in-memory pass over collected name map built
     * during the same pass — programmes arrive after channels in XMLTV).
     */
    private fun parseXmltv(input: java.io.InputStream, channels: List<Channel>): Map<String, List<Programme>> {
        val wantedByGuideId = HashMap<String, String>() // guide channel id (lowercase) -> our Channel.id
        val wantedByName = HashMap<String, String>()    // normalized display name -> our Channel.id
        for (ch in channels) {
            wantedByGuideId[ch.id.lowercase()] = ch.id
            val base = ch.id.substringBefore('@')
            if (base.isNotBlank() && !base.first().isDigit()) {
                wantedByGuideId[base.lowercase()] = ch.id
                ALIASES[base.lowercase()]?.let { wantedByGuideId[it] = ch.id }
            }
            wantedByName[normalizeName(ch.name)] = ch.id
        }

        val displayNames = HashMap<String, String>() // guide id -> display name
        val guideToOurs = HashMap<String, String>()  // guide id -> our Channel.id
        // Negative verdicts are cached too, but only once the guide channel
        // definition has been seen (its display name is then final for this
        // parse). Unmatched guides are the overwhelming majority; without
        // this every programme re-runs name matching and date parsing.
        val guideMiss = HashSet<String>()
        val seenGuideChannels = HashSet<String>()
        val result = HashMap<String, MutableList<Programme>>()
        val parseDeadlineMs = System.currentTimeMillis() + MAX_PARSE_MS
        // Trim window computed up front so out-of-window programmes are
        // never retained in memory (previously trimmed after the parse).
        val dayAgo = System.currentTimeMillis() - TimeUnit.DAYS.toMillis(1)
        val dayAhead = System.currentTimeMillis() + TimeUnit.DAYS.toMillis(3)
        var eventCount = 0L

        val parser: XmlPullParser = XmlPullParserFactory.newInstance().apply {
            isNamespaceAware = false
        }.newPullParser()
        parser.setInput(input, null)

        var event = parser.eventType
        var currentChannelId: String? = null
        var inChannel = false
        var progChannel: String? = null
        var progStart = 0L
        var progEnd = 0L
        var progTitle: String? = null
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    when (parser.name) {
                        "channel" -> {
                            inChannel = true
                            currentChannelId = parser.getAttributeValue(null, "id")
                            currentChannelId?.let { seenGuideChannels.add(it) }
                        }
                        "display-name" -> {
                            if (inChannel && currentChannelId != null) {
                                val name = parser.nextText()
                                // Bound retention: names of unmatched guide
                                // channels are only needed for name matching.
                                if (displayNames.size < MAX_DISPLAY_NAMES) {
                                    displayNames[currentChannelId!!] = name
                                }
                            }
                        }
                        "programme" -> {
                            val gid = parser.getAttributeValue(null, "channel")
                            if (gid != null && gid in guideMiss) {
                                // Known-unmatched guide channel: skip date
                                // parsing and the title read entirely.
                                // progChannel=null also disables the title branch.
                                progChannel = null
                            } else {
                                progChannel = gid
                                progStart = parseXmltvDate(parser.getAttributeValue(null, "start"))
                                progEnd = parseXmltvDate(parser.getAttributeValue(null, "stop"))
                            }
                            progTitle = null
                        }
                        "title" -> {
                            if (progChannel != null) {
                                progTitle = parser.nextText()
                            }
                        }
                    }
                }
                XmlPullParser.END_TAG -> {
                    when (parser.name) {
                        "channel" -> {
                            inChannel = false
                            currentChannelId = null
                        }
                        "programme" -> {
                            val gid = progChannel
                            if (gid != null && progStart > 0 && !progTitle.isNullOrBlank()) {
                                val ours = guideToOurs[gid]
                                    ?: matchGuideId(gid, displayNames[gid], wantedByGuideId, wantedByName)
                                        ?.also { guideToOurs[gid] = it }
                                if (ours == null && gid in seenGuideChannels) {
                                    guideMiss.add(gid)
                                }
                                if (ours != null && progEnd > dayAgo && progStart < dayAhead) {
                                    result.getOrPut(ours) { mutableListOf() }
                                        .add(Programme(progTitle!!.trim(), progStart, progEnd))
                                }
                            }
                            progChannel = null
                            progTitle = null
                        }
                    }
                }
            }
            eventCount++
            if (eventCount % 4096L == 0L && System.currentTimeMillis() > parseDeadlineMs) {
                throw java.io.IOException("EPG parse exceeded time budget")
            }
            event = parser.next()
        }
        // Keep a bounded window around today to bound memory/cache size
        // (window filtering already happened inline during the parse).
        val trimmed = result.mapValues { (_, list) ->
            list.filter { it.endMs > dayAgo && it.startMs < dayAhead }
                .distinctBy { Triple(it.title, it.startMs, it.endMs) }
                .sortedBy { it.startMs }
        }.filterValues { it.isNotEmpty() }
        return trimmed
    }

    private fun matchGuideId(
        guideId: String,
        displayName: String?,
        wantedByGuideId: Map<String, String>,
        wantedByName: Map<String, String>,
    ): String? {
        val lower = guideId.lowercase()
        wantedByGuideId[lower]?.let { return it }
        // Guide ids may carry a feed suffix our base key doesn't.
        wantedByGuideId[lower.substringBefore('@')]?.let { return it }
        ALIASES[lower.substringBefore('@')]?.let { alias ->
            wantedByGuideId[alias]?.let { return it }
        }
        if (!displayName.isNullOrBlank()) {
            wantedByName[normalizeName(displayName)]?.let { return it }
        }
        return null
    }

    private val QUALITY_SUFFIX_REGEX = Regex("\\(\\d{3,4}p\\)")
    private val NON_ALNUM_REGEX = Regex("[^a-z0-9]")

    /** "ETV Telugu.in" / "ETV Telugu (576p)" -> "etvtelugu" */
    private fun normalizeName(name: String): String {
        var s = name.lowercase()
        s = s.replace(QUALITY_SUFFIX_REGEX, "")
        s = s.replace(NON_ALNUM_REGEX, "")
        if (s.endsWith("in") && s.length > 4) s = s.dropLast(2)
        return s
    }

    // ---- cache ------------------------------------------------------------

    /** (fetchedAt, channel-set tag or null for legacy caches, programmes). */
    private fun readCache(file: File): Triple<Long, String?, Map<String, List<Programme>>>? {
        return try {
            if (!file.isFile || file.length() > MAX_TSV_BYTES) return null
            // Streamed line-by-line (was readLines(): whole file as a list).
            file.bufferedReader(Charsets.UTF_8).useLines { lines ->
                val iter = lines.iterator()
                if (!iter.hasNext()) return@useLines null
                val header = iter.next().removePrefix("#").split("|")
                val fetchedAt = header[0].toLongOrNull() ?: return@useLines null
                val channelTag = header.getOrNull(1)
                val map = HashMap<String, MutableList<Programme>>()
                for (line in iter) {
                    val parts = line.split('\t')
                    if (parts.size < 4) continue
                    val start = parts[1].toLongOrNull() ?: continue
                    val end = parts[2].toLongOrNull() ?: continue
                    map.getOrPut(parts[0]) { mutableListOf() }
                        .add(Programme(parts[3], start, end))
                }
                Triple(fetchedAt, channelTag, map.mapValues { it.value.sortedBy { p -> p.startMs } })
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun writeCache(file: File, data: Map<String, List<Programme>>, channelTag: String) {
        // Streamed straight to disk (was one giant StringBuilder + String,
        // i.e. two full copies of the cache in memory at once).
        fun java.io.BufferedWriter.writeCacheTo() {
            write('#'.code)
            write(System.currentTimeMillis().toString())
            write("|")
            write(channelTag)
            write('\n'.code)
            for ((id, programmes) in data) {
                for (p in programmes) {
                    val title = p.title.replace('\t', ' ').replace('\n', ' ').trim()
                    write(id)
                    write('\t'.code)
                    write(p.startMs.toString())
                    write('\t'.code)
                    write(p.endMs.toString())
                    write('\t'.code)
                    write(title)
                    write('\n'.code)
                }
            }
        }
        try {
            // Temp-file + rename: a kill mid-write must not leave a truncated
            // cache that reads back as valid-but-partial for up to 20 h.
            val tmp = File(file.parentFile, file.name + ".tmp")
            tmp.bufferedWriter(Charsets.UTF_8).use { it.writeCacheTo() }
            if (!tmp.renameTo(file)) {
                file.bufferedWriter(Charsets.UTF_8).use { it.writeCacheTo() }
                tmp.delete()
            }
        } catch (_: Exception) {
            // Cache is best-effort; in-memory result is used regardless.
        }
    }
}
