package com.ganesh.livetv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class M3uParserTest {

    @Test
    fun parsesNameGroupLogoAndQuality() {
        val text = """
            #EXTM3U
            #EXTINF:-1 tvg-id="ETVTelugu.in@HD" tvg-logo="https://img.example/etv.png" group-title="Entertainment",ETV Telugu
            https://example.com/etv/playlist.m3u8
            #EXTINF:-1 tvg-id="StarMaa.in@HD" tvg-logo="https://img.example/maa.png" group-title="Entertainment",Star Maa HD (720p)
            https://example.com/maa/chunklist.m3u8
        """.trimIndent()
        val channels = M3uParser.parse(text)
        assertEquals(2, channels.size)
        assertEquals("ETV Telugu", channels[0].name)
        assertEquals("", channels[0].quality)
        assertEquals("Entertainment", channels[0].group)
        assertEquals("https://img.example/etv.png", channels[0].logoUrl)
        assertEquals("Star Maa HD", channels[1].name)
        assertEquals("720p", channels[1].quality)
    }

    @Test
    fun picksReferrerFromExtVlcOptAndAttributes() {
        val text = """
            #EXTM3U
            #EXTINF:-1 tvg-id="TimesNow.in@SD" group-title="English News" referrer="https://www.timesnownews.com/",Times Now (720p)
            #EXTVLCOPT:http-referrer=https://www.timesnownews.com/
            #EXTVLCOPT:http-user-agent=CustomAgent/2.0
            https://example.com/timesnow/master.m3u8
        """.trimIndent()
        val channels = M3uParser.parse(text)
        assertEquals(1, channels.size)
        assertEquals("https://www.timesnownews.com/", channels[0].referrer)
        assertEquals("CustomAgent/2.0", channels[0].userAgent)
        assertEquals("Times Now", channels[0].name)
        assertEquals("720p", channels[0].quality)
    }

    @Test
    fun fallsBackForMissingGroupAndIdAndTakesFirstGroupInList() {
        val text = """
            #EXTM3U
            #EXTINF:-1,WOW Kidz (720p)
            https://example.com/wow.m3u8
            #EXTINF:-1 tvg-id="WOWKidz.in@Telugu" group-title="Animation;Kids",WOW Kidz Alt
            https://example.com/wow2.m3u8
        """.trimIndent()
        val channels = M3uParser.parse(text)
        assertEquals(2, channels.size)
        assertEquals("General", channels[0].group)
        assertTrue(channels[0].id.isNotBlank())
        assertNull(channels[0].referrer)
        assertEquals("Animation", channels[1].group)
    }

    @Test
    fun skipsEntriesWithoutUrlAndBareLines() {
        val text = """
            #EXTM3U
            #EXTINF:-1 tvg-id="Ghost.in@SD",Ghost
            #EXTINF:-1 tvg-id="Real.in@SD",Real One
            https://example.com/real.m3u8
            https://example.com/bare.m3u8
        """.trimIndent()
        val channels = M3uParser.parse(text)
        assertEquals(1, channels.size)
        assertEquals("Real One", channels[0].name)
    }

    @Test
    fun nameWithCommaInsideQuotedAttributeIsKeptWhole() {
        val text = """
            #EXTM3U
            #EXTINF:-1 tvg-id="News.in@SD" group-title="News, Regional",Channel, With Comma
            https://example.com/news.m3u8
        """.trimIndent()
        val channels = M3uParser.parse(text)
        assertEquals(1, channels.size)
        assertEquals("Channel, With Comma", channels[0].name)
        // group-title list splits on the first ';' or ','
        assertEquals("News", channels[0].group)
    }

    @Test
    fun emptyAndHeaderOnlyPlaylistsParseToNothing() {
        assertTrue(M3uParser.parse("").isEmpty())
        assertTrue(M3uParser.parse("#EXTM3U\n").isEmpty())
    }

    @Test
    fun parsesBundledPlaylistShape() {
        // Mirrors the real bundled file format (first entries + a VLCOPT pair).
        val text = """
            #EXTM3U
            #EXTINF:-1 tvg-id="ETVComedy.in@HD" tvg-logo="https://jiotvimages.cdn.jio.com/dare_images/images/ETV_Comedy.png" group-title="Comedy",ETV Comedy (1080p)
            https://cc.example.net/WWBI/Amagi/ETV_Comedy_IN/playlist.m3u8
            #EXTINF:-1 tvg-id="ZeeCinemalu.in@SD" group-title="Movies",Zee Cinemalu
            http://103.72.101.252:8080/live/413.m3u8
        """.trimIndent()
        val channels = M3uParser.parse(text)
        assertEquals(2, channels.size)
        assertEquals("1080p", channels[0].quality)
        assertEquals("Movies", channels[1].group)
        assertTrue(channels[1].url.startsWith("http://"))
    }

    @Test
    fun duplicateTvgIdsAreDedupedInsteadOfCrashingLists() {
        // Regression: imported playlists often repeat one tvg-id per feed;
        // duplicate LazyColumn keys crashed the app with IllegalArgumentException.
        val text = """
            #EXTM3U
            #EXTINF:-1 tvg-id="SunGemini.in@SD" group-title="General",Sun Gemini (576p)
            https://example.com/a.m3u8
            #EXTINF:-1 tvg-id="SunGemini.in@SD" group-title="General",Sun Gemini Alt
            https://example.com/b.m3u8
            #EXTINF:-1 tvg-id="SunGemini.in@SD" group-title="General",Sun Gemini Alt 2
            https://example.com/c.m3u8
        """.trimIndent()
        val channels = M3uParser.parse(text)
        assertEquals(3, channels.size)
        assertEquals(listOf("SunGemini.in@SD", "SunGemini.in@SD#2", "SunGemini.in@SD#3"), channels.map { it.id })
    }
}
