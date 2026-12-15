package com.ganesh.livetv

/** One playable entry from an M3U playlist. */
data class Channel(
    /** Stable id: tvg-id when present, otherwise a name+url hash (favorites/recents key). */
    val id: String,
    val name: String,
    val logoUrl: String?,
    val group: String,
    val url: String,
    /** Quality label parsed from the name suffix, e.g. "1080p" (may be empty). */
    val quality: String = "",
    /** HTTP Referer the stream requires, from `referrer=` attr or `#EXTVLCOPT:http-referrer=`. */
    val referrer: String? = null,
    /** HTTP User-Agent override, from `user-agent=` attr or `#EXTVLCOPT:http-user-agent=`. */
    val userAgent: String? = null,
)

/**
 * Minimal, dependency-free M3U/M3U8 parser.
 *
 * Handles: quoted attributes in any order, `#EXTVLCOPT` lines between an
 * `#EXTINF` and its URL, group-title lists (`Kids;Animation` -> first group),
 * quality suffixes like `(1080p)`, and entries with no URL (skipped).
 */
object M3uParser {

    private val attrRegex = Regex("""([A-Za-z0-9_-]+)\s*=\s*"([^"]*)"|([A-Za-z0-9_-]+)\s*=\s*'([^']*)'""")
    private val qualityRegex = Regex("""\((\d{3,4}p)\)\s*$""")

    fun parse(text: String): List<Channel> {
        val out = mutableListOf<Channel>()
        // Playlists often repeat a tvg-id for several feeds of one channel.
        // Channel ids must be unique (LazyColumn keys, favorites), so later
        // duplicates get a "#2", "#3"... suffix instead of crashing.
        val seenIds = mutableSetOf<String>()
        var pending: Pending? = null
        for (rawLine in text.lineSequence()) {
            val line = rawLine.trim()
            when {
                line.startsWith("#EXTINF", ignoreCase = true) -> {
                    pending = parseExtInf(line)
                }
                line.startsWith("#EXTVLCOPT:", ignoreCase = true) -> {
                    val body = line.substringAfter(':')
                    val key = body.substringBefore('=').trim().lowercase()
                    val value = body.substringAfter('=', "").trim()
                    if (value.isNotEmpty()) {
                        pending?.options?.put(key, value)
                    }
                }
                line.startsWith("#") -> Unit // #EXTM3U and friends: ignore
                line.isEmpty() -> Unit
                else -> {
                    // First non-directive line after an EXTINF is the stream URL.
                    val p = pending
                    if (p != null) {
                        val parsed = p.toChannel(line)
                        var uniqueId = parsed.id
                        var suffix = 2
                        while (!seenIds.add(uniqueId)) {
                            uniqueId = "${parsed.id}#$suffix"
                            suffix++
                        }
                        out += if (uniqueId == parsed.id) parsed else parsed.copy(id = uniqueId)
                        pending = null
                    }
                    // Bare URLs with no EXTINF are skipped: they have no name/group/logo.
                }
            }
        }
        return out
    }

    private data class Pending(
        val rawName: String,
        val attrs: Map<String, String>,
        val options: MutableMap<String, String> = mutableMapOf(),
    ) {
        fun toChannel(url: String): Channel {
            val qualityMatch = qualityRegex.find(rawName)
            val quality = qualityMatch?.groupValues?.get(1).orEmpty()
            val cleanName = if (qualityMatch != null) {
                rawName.removeRange(qualityMatch.range).trim()
            } else {
                rawName
            }.ifBlank { "Unknown channel" }

            val group = attrs["group-title"]
                ?.split(';', ',')
                ?.firstOrNull { it.isNotBlank() }
                ?.trim()
                ?.ifBlank { "General" }
                ?: "General"

            val referrer = headerSafe(
                options["http-referrer"] ?: attrs["referrer"] ?: attrs["http-referrer"],
                maxLen = 1024,
            )
            val userAgent = headerSafe(
                options["http-user-agent"] ?: attrs["user-agent"] ?: attrs["http-user-agent"],
                maxLen = 512,
            )

            // Channel ids are embedded in easily-corrupted stores (recents and
            // favourite-order joined on '|', reminders 'id|start|title', EPG
            // TSV keyed by raw id): strip separators/control chars so one
            // hostile playlist entry can't fragment prefs or EPG matching.
            val tvgId = attrs["tvg-id"]
                ?.filter { it.code >= 0x20 && it != '|' && it != '\t' }
                ?.trim()?.take(256)?.takeIf { it.isNotBlank() }
            val id = tvgId ?: "u${(cleanName + "|" + url).hashCode().toUInt().toString(16)}"

            return Channel(
                id = id,
                name = cleanName,
                logoUrl = urlSafe(attrs["tvg-logo"]),
                group = group,
                url = url,
                quality = quality,
                referrer = referrer,
                userAgent = userAgent,
            )
        }
    }

    /** Printable-ASCII only (HTTP header values must be), length-capped. */
    private fun headerSafe(value: String?, maxLen: Int): String? =
        value?.filter { it.code in 0x20..0x7e }?.trim()?.take(maxLen)?.takeIf { it.isNotBlank() }

    /** No whitespace/control characters in URLs, length-capped. */
    private fun urlSafe(value: String?): String? =
        value?.filter { it.code > 0x20 }?.take(2048)?.takeIf { it.isNotBlank() }

    private fun parseExtInf(line: String): Pending {
        val attrs = mutableMapOf<String, String>()
        for (m in attrRegex.findAll(line)) {
            val key = (m.groupValues[1].ifEmpty { m.groupValues[3] }).lowercase()
            val value = m.groupValues[2].ifEmpty { m.groupValues[4] }
            if (key.isNotEmpty()) attrs[key] = value
        }
        val name = nameAfterCommaOutsideQuotes(line)
        return Pending(rawName = name, attrs = attrs)
    }

    /** Channel name = text after the first comma that is not inside quotes. */
    private fun nameAfterCommaOutsideQuotes(line: String): String {
        var inQuotes = false
        for (i in line.indices) {
            val c = line[i]
            if (c == '"') inQuotes = !inQuotes
            if (c == ',' && !inQuotes) {
                return line.substring(i + 1).trim()
            }
        }
        return line.substringAfter(':', "").trim()
    }
}
