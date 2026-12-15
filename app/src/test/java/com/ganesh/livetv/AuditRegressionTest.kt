package com.ganesh.livetv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Regression tests from the end-to-end audit (Kids filter, search matching, EPG math). */
class AuditRegressionTest {

    private fun ch(id: String, name: String, group: String) =
        Channel(id = id, name = name, logoUrl = null, group = group, url = "https://example.com/$id.m3u8")

    @Test
    fun kidsFilterMatchesSafeGroupsAndKidNames() {
        // Regression: the original filter matched ZERO bundled channels
        // (no Kids group exists), leaving the Kids profile empty.
        assertTrue(isKidsChannel(ch("a", "ETV Telugu", "Entertainment")))
        assertTrue(isKidsChannel(ch("b", "Bhajan", "Religious")))
        assertTrue(isKidsChannel(ch("c", "Some Movie Channel", "Movies")))
        assertTrue(isKidsChannel(ch("d", "WOW Kidz", "General")))
        assertTrue(isKidsChannel(ch("e", "Toon Time", "General")))
        assertFalse(isKidsChannel(ch("f", "Times Now", "English News")))
        assertFalse(isKidsChannel(ch("g", "CNBC", "Finance")))
        assertFalse(isKidsChannel(ch("h", "Sports 1", "Sports")))
    }

    @Test
    fun voiceSearchMatchesExactContainedAndToken() {
        val list = listOf(
            ch("etv", "ETV Telugu", "Entertainment"),
            ch("cinema", "ETV Cinema", "Movies"),
            ch("comedy", "ETV Comedy", "Comedy"),
        )
        assertEquals("cinema", findChannelByQuery("ETV Cinema", list)?.id)
        assertEquals("cinema", findChannelByQuery("etv-cinema!", list)?.id)
        assertEquals("comedy", findChannelByQuery("comedy", list)?.id)
        assertEquals("etv", findChannelByQuery("telugu", list)?.id)
        assertNull(findChannelByQuery("zzznomatch", list))
        assertNull(findChannelByQuery("", list))
        assertNull(findChannelByQuery("etv cinema", emptyList()))
    }

    @Test
    fun videoAspectModeCyclesFillFitStretch() {
        // Fullscreen defaults to crop-to-fill ("fill") so the video covers
        // the whole panel on any screen; cycling must rotate through all
        // three modes and fall back to "fill" for unknown stored values.
        assertEquals("Fill screen (crop)", videoAspectLabel("fill"))
        assertEquals("Fit screen (full frame)", videoAspectLabel("fit"))
        assertEquals("Stretch to fill screen", videoAspectLabel("stretch"))
        assertEquals("fit", nextVideoAspectMode("fill"))
        assertEquals("stretch", nextVideoAspectMode("fit"))
        assertEquals("fill", nextVideoAspectMode("stretch"))
        assertEquals("fill", nextVideoAspectMode("bogus"))
        assertEquals("fill", nextVideoAspectMode(""))
    }

    @Test
    fun epgNowAndNextEdgeCases() {
        val progs = listOf(
            Programme("A", 1_000L, 2_000L),
            Programme("B", 2_000L, 3_500L),
            Programme("C", 5_000L, 6_000L),
        )
        // Inside B -> now B, next C (skipping the gap correctly to first after).
        val (now1, next1) = Epg.nowAndNext(progs, 2_500L)
        assertEquals("B", now1?.title)
        assertEquals("C", next1?.title)
        // In the gap -> no now, next is C.
        val (now2, next2) = Epg.nowAndNext(progs, 4_000L)
        assertNull(now2)
        assertEquals("C", next2?.title)
        // Before first -> next is A.
        val (now3, next3) = Epg.nowAndNext(progs, 500L)
        assertNull(now3)
        assertEquals("A", next3?.title)
        // After last -> both null.
        val (now4, next4) = Epg.nowAndNext(progs, 9_000L)
        assertNull(now4)
        assertNull(next4)
        // Empty list.
        val (now5, next5) = Epg.nowAndNext(emptyList(), 1_000L)
        assertNull(now5)
        assertNull(next5)
        // Exactly at a boundary belongs to the starting programme.
        val (now6, _) = Epg.nowAndNext(progs, 2_000L)
        assertEquals("B", now6?.title)
    }

    @Test
    fun epgNowAndNextUnsortedMatchesSortedSemantics() {
        // The O(n) single-pass implementation must match the old
        // sort-then-scan behaviour for arbitrary input order, including
        // overlaps (earliest start wins) and ties (list order wins).
        val shuffled = listOf(
            Programme("C", 5_000L, 6_000L),
            Programme("B", 2_000L, 3_500L),
            Programme("A", 1_000L, 2_000L),
        )
        val (n1, x1) = Epg.nowAndNext(shuffled, 2_500L)
        assertEquals("B", n1?.title)
        assertEquals("C", x1?.title)
        val (n2, x2) = Epg.nowAndNext(shuffled, 700L)
        assertNull(n2)
        assertEquals("A", x2?.title)

        val overlapping = listOf(
            Programme("late-start", 2_000L, 4_000L),
            Programme("early-start", 1_000L, 3_000L),
        )
        val (n3, _) = Epg.nowAndNext(overlapping, 2_500L)
        assertEquals("early-start", n3?.title)

        val ties = listOf(
            Programme("first", 1_000L, 3_000L),
            Programme("second", 1_000L, 3_000L),
        )
        val (n4, _) = Epg.nowAndNext(ties, 2_000L)
        assertEquals("first", n4?.title)
    }
}
