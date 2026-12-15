package com.ganesh.livetv

import androidx.media3.common.PlaybackException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream

/**
 * Regression tests for defects found in the end-to-end audit:
 * unbounded backup-import read, unbounded recorder segment buffering,
 * logo LruCache sized in the wrong unit, enhance-failure error codes.
 */
class AuditFixesTest {

    @Test
    fun readTextCappedRejectsOverCapInput() {
        val small = ByteArrayInputStream("hello".toByteArray(Charsets.UTF_8))
        assertEquals("hello", readTextCapped(small, 16))
        val exact = ByteArrayInputStream(ByteArray(16) { 'a'.code.toByte() })
        assertEquals(16, readTextCapped(exact, 16)?.length)
        // One byte over the cap -> null (treated as invalid), never a huge String.
        val over = ByteArrayInputStream(ByteArray(17) { 'a'.code.toByte() })
        assertNull(readTextCapped(over, 16))
        val huge = ByteArrayInputStream(ByteArray(1024 * 1024) { 'x'.code.toByte() })
        assertNull(readTextCapped(huge, 4096))
    }

    @Test
    fun readCappedBytesRejectsOverCapSegment() {
        val ok = readCappedBytes(ByteArrayInputStream(byteArrayOf(1, 2, 3)), 16)
        assertEquals(3, ok?.size)
        val over = readCappedBytes(ByteArrayInputStream(ByteArray(64) { 7 }), 16)
        assertNull(over)
    }

    @Test
    fun enhanceFailureCoversRuntimeCheck() {
        // FAILED_RUNTIME_CHECK observed on a phone when moving the enhanced
        // surface preview -> player; it must trigger the drop-and-reload path.
        assertTrue(isEnhanceFailure(PlaybackException.ERROR_CODE_FAILED_RUNTIME_CHECK))
        assertTrue(isEnhanceFailure(PlaybackException.ERROR_CODE_VIDEO_FRAME_PROCESSING_FAILED))
        assertTrue(isEnhanceFailure(PlaybackException.ERROR_CODE_VIDEO_FRAME_PROCESSOR_INIT_FAILED))
        // Behind-live drift is NOT an enhance failure: it has its own seek-retry
        // path and must not permanently disable HD enhance.
        assertFalse(isEnhanceFailure(PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW))
        // Ordinary network/server failures must NOT disable enhance.
        assertFalse(isEnhanceFailure(PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED))
        assertFalse(isEnhanceFailure(PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS))
        assertFalse(isEnhanceFailure(PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED))
    }

    @Test
    fun parserStripsIdSeparatorsAndHeaderControlChars() {
        val ctrl = ""
        val text = "#EXTM3U\n" +
            "#EXTINF:-1 tvg-id=\"a|b\tc\" tvg-logo=\"https://x/logo.png\" group-title=\"News\",Channel One\n" +
            "#EXTVLCOPT:http-user-agent=Bad${ctrl}Agent\n" +
            "#EXTVLCOPT:http-referrer=https://ref.example/\n" +
            "https://stream.example/one.m3u8\n"
        val channels = M3uParser.parse(text)
        assertEquals(1, channels.size)
        val ch = channels[0]
        assertFalse(ch.id.contains('|'))
        assertFalse(ch.id.contains('\t'))
        assertFalse(ch.userAgent.orEmpty().any { it.code < 0x20 })
        assertEquals("https://ref.example/", ch.referrer)
    }

    @Test
    fun xmltvDateStrictAndOffsetOptional() {
        // Standard XMLTV timestamp with numeric offset parses.
        assertTrue(parseXmltvDate("20261215193000 +0530") > 0L)
        // Offset-less variants fall back instead of being dropped.
        assertTrue(parseXmltvDate("20261215193000") > 0L)
        assertTrue(parseXmltvDate("202612151930 +0000") > 0L)
        // Strict: month 13 must NOT leniently roll over into next year.
        assertEquals(0L, parseXmltvDate("20261301120000 +0000"))
        assertEquals(0L, parseXmltvDate("not-a-date"))
        assertEquals(0L, parseXmltvDate(null))
        assertEquals(0L, parseXmltvDate(""))
    }

    @Test
    fun pinHashV3IsDeterministicAndSaltSensitive() {
        val salt = ByteArray(16) { it.toByte() }
        val a = pinHashV3("1234", salt)
        val b = pinHashV3("1234", salt)
        val otherPin = pinHashV3("9999", salt)
        val otherSalt = pinHashV3("1234", ByteArray(16) { (it + 1).toByte() })
        assertEquals(32, a.size)
        assertTrue(a.contentEquals(b))
        assertFalse(a.contentEquals(otherPin))
        assertFalse(a.contentEquals(otherSalt))
    }

    @Test
    fun loadControlProfilesSatisfyMedia3Validation() {
        // DefaultLoadControl.Builder.build() throws IllegalArgumentException
        // when minBufferMs < bufferForPlayback(afterRebuffer). The slow-live
        // profile shipped with 12s < 15s and crashed the app at startup on
        // TV (resume-last-channel play). Pin the invariant for all profiles.
        val profiles = listOf(FAST_BUFFER_DURATIONS_MS, STABLE_BUFFER_DURATIONS_MS, SLOW_LIVE_BUFFER_DURATIONS_MS)
        for (d in profiles) {
            assertEquals(4, d.size)
            assertTrue("min<=max: ${d.toList()}", d[0] <= d[1])
            assertTrue("min>=playback: ${d.toList()}", d[0] >= d[2])
            assertTrue("min>=afterRebuffer: ${d.toList()}", d[0] >= d[3])
        }
        // Slow-live (Sun Gemini/ridsys) intent: deep bank capacity, short
        // resume bank (a 15s resume threshold caused 45s+ freezes on TV).
        assertTrue(SLOW_LIVE_BUFFER_DURATIONS_MS[1] >= 120_000)
        assertTrue(SLOW_LIVE_BUFFER_DURATIONS_MS[3] in 5_000..10_000)
        // Byte ceilings: ordered by profile, and the slow-live ceiling must
        // still cover its nominal ~2.7 Mbps x 120s (~40 MB) cushion.
        assertTrue(FAST_TARGET_BUFFER_BYTES < STABLE_TARGET_BUFFER_BYTES)
        assertTrue(STABLE_TARGET_BUFFER_BYTES < SLOW_LIVE_TARGET_BUFFER_BYTES)
        assertTrue(SLOW_LIVE_TARGET_BUFFER_BYTES >= 40 * 1024 * 1024)
    }

    @Test
    fun logoCacheBudgetIsMeasuredInKiB() {
        // LruCache maxSize is in sizeOf() units (KiB here): 192 KiB total was
        // smaller than one decoded logo. Budget must be multiple MiB.
        assertEquals(8 * 1024, LOGO_CACHE_MAX_KIB)
        assertTrue(LOGO_CACHE_MAX_KIB >= 4096)
    }
}
