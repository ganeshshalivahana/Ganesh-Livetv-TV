package com.ganesh.livetv

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.runtime.Composable
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.ImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

/** Caps concurrent logo fetches/decodes so slow devices don't jank on scroll. */
private val logoSemaphore = Semaphore(4)

/**
 * In-process logo cache budget, in KiB (the unit [LruCache.sizeOf] reports).
 * 8 MiB holds ~30 typical decoded logos; the previous value of 192 meant
 * 192 KiB TOTAL — smaller than a single decoded logo, so almost nothing
 * stayed cached and lists refetched/redecoded logos on every bind.
 */
internal const val LOGO_CACHE_MAX_KIB = 8 * 1024

private val logoCache = object : LruCache<String, Bitmap>(LOGO_CACHE_MAX_KIB) {
    override fun sizeOf(key: String, value: Bitmap): Int = (value.byteCount / 1024).coerceAtLeast(1)
}

/**
 * Loads a channel logo bitmap off the main thread (cached).
 * Returns null while loading / on any failure (SVG, 404, timeout) — callers
 * fall back to an initials tile, so a dead logo never shows a broken image.
 */
@Composable
fun rememberLogoBitmap(logoUrl: String?): ImageBitmap? {
    val state = produceState<ImageBitmap?>(initialValue = null, logoUrl) {
        if (logoUrl.isNullOrBlank()) {
            value = null
            return@produceState
        }
        logoCache.get(logoUrl)?.let {
            value = it.asImageBitmap()
            return@produceState
        }
        val bitmap = withContext(Dispatchers.IO) {
            logoSemaphore.withPermit { loadLogo(logoUrl) }
        }
        if (bitmap != null) {
            logoCache.put(logoUrl, bitmap)
            value = bitmap.asImageBitmap()
        } else {
            value = null
        }
    }
    return state.value
}

private const val MAX_LOGO_BYTES = 2 * 1024 * 1024

private fun loadLogo(urlStr: String): Bitmap? {
    return try {
        val bytes = fetchBytes(urlStr) ?: return null
        // Bounds pass first, then a sampled decode so logos stay small in memory.
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        // Sample by the LONG edge only: the previous both-dimensions loop kept
        // sample=1 for extreme panoramas/tall strips (e.g. 20000x200), which
        // compress under the 2 MB cap but decode to tens of MB -> OOM.
        // Target 360px: logos render at <=96dp tiles (~200px max on TV/phone),
        // so 360px keeps ~2x headroom while quartering decode/upload cost
        // versus 720px on weak TV hardware during scrolling.
        var sample = 1
        val maxDim = maxOf(bounds.outWidth, bounds.outHeight)
        while (maxDim / sample > 360) {
            sample *= 2
        }
        BitmapFactory.decodeByteArray(
            bytes, 0, bytes.size,
            BitmapFactory.Options().apply { inSampleSize = sample },
        )
    } catch (_: OutOfMemoryError) {
        null
    } catch (_: Exception) {
        null
    }
}

private fun fetchBytes(urlStr: String): ByteArray? {
    val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
        connectTimeout = 8_000
        readTimeout = 8_000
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
    return conn.inputStream.use { input ->
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(16 * 1024)
        var total = 0
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            total += n
            if (total > MAX_LOGO_BYTES) return null
            out.write(buf, 0, n)
        }
        out.toByteArray()
    }
}
