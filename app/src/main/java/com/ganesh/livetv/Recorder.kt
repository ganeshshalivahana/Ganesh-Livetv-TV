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
object Recorder {
    private const val MAX_RECORDING_BYTES = 1_500_000_000L
    var isRecording by mutableStateOf(false)
        private set
    var currentFile: File? by mutableStateOf(null)
        private set
    var startedAtMs by mutableStateOf(0L)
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
            ?.filter { it.isFile }
            ?.sortedByDescending { it.lastModified() }
            .orEmpty()

    fun start(context: Context, channel: Channel) {
        if (isRecording) return
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
        val safeName = channel.name.replace(Regex("[^A-Za-z0-9._-]"), "_").take(40)
        val file = File(recordingsDir(context), "${safeName}_$stamp.ts")
        runCatching { file.createNewFile() }
        currentFile = file
        startedAtMs = System.currentTimeMillis()
        isRecording = true
        job = scope.launch {
            try {
                runRecording(channel, file)
            } catch (_: Throwable) {
                // Best-effort recording: segment/network failures are transient.
            }
            withContext(Dispatchers.Main) {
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
                        out.write(bytes)
                        out.flush()
                    }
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
            conn.inputStream.use { it.bufferedReader().readText() }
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
            conn.inputStream.use { it.readBytes() }
        } catch (_: Exception) {
            null
        } finally {
            conn.disconnect()
        }
    }
}
