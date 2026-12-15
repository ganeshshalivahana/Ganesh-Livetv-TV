package com.ganesh.livetv

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Simple HLS recorder: while active it follows the channel's media playlist
 * and appends each new segment to a .ts file in
 * Movies/GaneshLiveTV/recordings. Works for plain media playlists and
 * one-level master playlists (first variant). Best-effort by design.
 */
/** Hard cap for one downloaded HLS segment held in memory (segments are a few MB). */
internal const val MAX_SEGMENT_BYTES = 16 * 1024 * 1024

/** Cap for a fetched HLS playlist text (playlists are KBs, never MBs unbounded). */
internal const val MAX_PLAYLIST_TEXT_BYTES = 5 * 1024 * 1024

/**
 * Reads [input] fully, returning null if more than [maxBytes] bytes arrive —
 * a broken/hostile server must not be able to OOM the recorder by streaming
 * an unbounded "segment". Runs on the recorder's IO dispatcher.
 */
internal fun readCappedBytes(input: java.io.InputStream, maxBytes: Int): ByteArray? {
    val out = java.io.ByteArrayOutputStream()
    val buf = ByteArray(64 * 1024)
    var total = 0
    while (true) {
        val n = input.read(buf)
        if (n < 0) break
        total += n
        if (total > maxBytes) return null
        out.write(buf, 0, n)
    }
    return out.toByteArray()
}

object Recorder {
    private const val MAX_RECORDING_BYTES = 1_500_000_000L
    var isRecording by mutableStateOf(false)
        private set
    var currentFile: File? by mutableStateOf(null)
        private set
    var startedAtMs by mutableStateOf(0L)
        private set

    /** Terminal failure of the current/last recording (storage full, etc.). */
    var recordingError by mutableStateOf<String?>(null)
        private set

    private var job: Job? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun recordingsDir(context: Context): File {
        val base = context.getExternalFilesDir(android.os.Environment.DIRECTORY_MOVIES)
            ?: context.filesDir
        return File(base, "GaneshLiveTV/recordings").apply { mkdirs() }
    }

    fun listRecordings(context: Context): List<File> =
        recordingsDir(context).listFiles()
            // Finalized recordings only: in-progress *.tmp files (and orphans
            // left by a killed process) are not presented as valid recordings.
            ?.filter { it.isFile && it.name.endsWith(".ts") }
            ?.sortedByDescending { it.lastModified() }
            .orEmpty()

    fun start(context: Context, channel: Channel) {
        if (isRecording) return
        recordingError = null
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss.SSS", Locale.US).format(Date())
        val safeName = channel.name.replace(Regex("[^A-Za-z0-9._-]"), "_").take(40)
        val dir = recordingsDir(context)
        // Record into a .tmp file and rename to .ts on stop/finish: a kill
        // mid-recording leaves an invisible .tmp orphan instead of a partial
        // file masquerading as a complete recording. Millisecond stamp +
        // createNewFile() check prevent same-second name collisions from
        // silently truncating a previous recording.
        var tmpFile = File(dir, "${safeName}_$stamp.tmp")
        var finalFile = File(dir, "${safeName}_$stamp.ts")
        var suffix = 2
        while (!runCatching { tmpFile.createNewFile() }.getOrDefault(false)) {
            if (suffix > 10) {
                recordingError = "Couldn't start recording — storage unavailable"
                return
            }
            tmpFile = File(dir, "${safeName}_${stamp}_$suffix.tmp")
            finalFile = File(dir, "${safeName}_${stamp}_$suffix.ts")
            suffix++
        }
        currentFile = finalFile
        startedAtMs = System.currentTimeMillis()
        isRecording = true
        job = scope.launch {
            var failed = false
            try {
                runRecording(channel, tmpFile)
            } catch (_: kotlinx.coroutines.CancellationException) {
                // User pressed stop: finalize the partial recording below.
            } catch (_: Throwable) {
                // Terminal (e.g. storage open/write failure) — not transient.
                failed = true
            }
            withContext(kotlinx.coroutines.NonCancellable) {
                runCatching {
                    if (tmpFile.isFile && tmpFile.length() > 0L) {
                        if (!tmpFile.renameTo(finalFile) && finalFile.exists()) {
                            // Target appeared meanwhile: keep data odd-named
                            // rather than overwriting the existing recording.
                            val alt = File(dir, finalFile.name.removeSuffix(".ts") + "_1.ts")
                            tmpFile.renameTo(alt)
                        }
                    } else if (tmpFile.isFile) {
                        tmpFile.delete()
                    }
                }
                if (failed) {
                    recordingError = "Recording stopped — storage error (disk full?)"
                }
                isRecording = false
            }
        }
    }

    fun stop() {
        job?.cancel()
        job = null
        isRecording = false
    }

    private suspend fun runRecording(channel: Channel, file: File) {
        val headers = mutableMapOf<String, String>()
        channel.referrer?.let { headers["Referer"] = it }
        val ua = channel.userAgent ?: "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/120 Mobile Safari/537.36"
        val seen = mutableSetOf<String>()
        var streamUrl = channel.url
        FileOutputStream(file).use { out ->
            while (currentCoroutineContext().isActive) {
                // Safety cap (~1.5 GB) so a forgotten recording cannot fill the disk.
                if (file.length() > MAX_RECORDING_BYTES) break
                try {
                    val playlist = fetchText(streamUrl, ua, headers) ?: break
                    var text = playlist
                    if (text.contains("#EXT-X-STREAM-INF")) {
                        val variant = Regex("#EXT-X-STREAM-INF:[^\\n]*\\n(\\S+)").find(text)
                            ?.groupValues?.getOrNull(1)
                        if (variant != null) {
                            streamUrl = resolve(streamUrl, variant)
                            text = fetchText(streamUrl, ua, headers) ?: break
                        }
                    }
                    val segments = Regex("#EXTINF:[^\\n]*\\n(\\S+)").findAll(text)
                        .map { it.groupValues[1] }.toList()
                    for (seg in segments) {
                        if (!currentCoroutineContext().isActive) break
                        val segUrl = resolve(streamUrl, seg)
                        if (!seen.add(segUrl)) continue
                        val bytes = fetchBytes(segUrl, ua, headers) ?: continue
                        // Re-check after the (non-cancellable) download: stop()
                        // during a fetch must not append one more segment.
                        if (!currentCoroutineContext().isActive) break
                        out.write(bytes)
                        out.flush()
                    }
                } catch (e: java.io.IOException) {
                    // Write/flush failures (e.g. ENOSPC disk full) are terminal:
                    // retrying would spin forever writing nothing, because the
                    // byte-cap check observes only successful writes.
                    throw e
                } catch (_: Exception) {
                    // transient network hiccup: retry on next loop
                }
                delay(2_000)
            }
        }
    }

    private fun resolve(base: String, ref: String): String =
        try {
            java.net.URI(base).resolve(ref).toString()
        } catch (_: Exception) {
            ref
        }

    private fun openConn(url: String, ua: String, headers: Map<String, String>): HttpURLConnection {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 20_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", ua)
            headers.forEach { (k, v) -> setRequestProperty(k, v) }
        }
        return conn
    }

    private fun fetchText(url: String, ua: String, headers: Map<String, String>): String? {
        val conn = openConn(url, ua, headers)
        return try {
            if (conn.responseCode !in 200..299) return null
            conn.inputStream.use { input ->
                readCappedBytes(input, MAX_PLAYLIST_TEXT_BYTES)?.toString(Charsets.UTF_8)
            }
        } catch (_: Exception) {
            null
        } finally {
            conn.disconnect()
        }
    }

    private fun fetchBytes(url: String, ua: String, headers: Map<String, String>): ByteArray? {
        val conn = openConn(url, ua, headers)
        return try {
            if (conn.responseCode !in 200..299) return null
            conn.inputStream.use { readCappedBytes(it, MAX_SEGMENT_BYTES) }
        } catch (_: Exception) {
            null
        } finally {
            conn.disconnect()
        }
    }
}
