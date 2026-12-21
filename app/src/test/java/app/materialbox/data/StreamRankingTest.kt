package app.materialbox.data

import app.materialbox.data.model.StreamOption
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class StreamRankingTest {
    private fun s(label: String, detail: String? = null, addon: String = "AIOStreams", url: String? = "https://x/$label") =
        StreamOption(addon, label, detail, url, null, emptyMap(), emptyList(), null)

    private val k4 = s("4K", "⚡ 2160p HEVC BluRay 40.2 GB")
    private val hd = s("1080p", "⚡ 1080p WEB-DL x264 4.1 GB")
    private val hdUncached = s("1080p-u", "⏳ 1080p WEB-DL x265 2.0 GB")
    private val sd = s("720p", "⚡ 720p WEBRip AV1 0.9 GB")
    private val all = listOf(k4, hdUncached, hd, sd)

    @Test fun factsAreReadFromLabels() {
        val f = StreamFacts.of(k4)
        assertEquals(2160, f.quality); assertEquals("HEVC", f.codec); assertEquals("BluRay", f.source); assertEquals(true, f.cached)
        assertEquals(40.2, f.sizeGb!!, 0.01)
        assertEquals(false, StreamFacts.of(hdUncached).cached)
    }

    @Test fun filtersHideWhatTheyShould() {
        assertEquals(listOf(hdUncached, hd, sd), StreamRanking.apply(all, StreamPrefs(maxSizeGb = 5f)))
        assertEquals(listOf(k4, hdUncached, hd), StreamRanking.apply(all, StreamPrefs(minQuality = 1080)))
        assertEquals(listOf(hdUncached, hd, sd), StreamRanking.apply(all, StreamPrefs(maxQuality = 1080)))
        assertEquals(listOf(hd), StreamRanking.apply(all, StreamPrefs(hiddenCodecs = setOf("HEVC", "AV1"))))
        assertEquals(listOf(k4, hd, sd), StreamRanking.apply(all, StreamPrefs(cachedOnly = true)))
        assertEquals(3, StreamRanking.hiddenCount(all, StreamPrefs(hiddenCodecs = setOf("HEVC", "AV1"))))
    }

    @Test fun sortOrders() {
        assertEquals(listOf(sd, hdUncached, hd, k4), StreamRanking.apply(all, StreamPrefs(sort = StreamSort.SMALLEST)))
        assertEquals(listOf(k4, hd, hdUncached, sd), StreamRanking.apply(all, StreamPrefs(sort = StreamSort.LARGEST)))
        assertEquals(listOf(k4, hdUncached, hd, sd), StreamRanking.apply(all, StreamPrefs(sort = StreamSort.QUALITY)))
    }

    @Test fun downloadedCopiesStayFirstAndAreNeverHidden() {
        val local = s("Offline", "2160p HEVC 60 GB", addon = "Downloaded")
        val out = StreamRanking.apply(all + local, StreamPrefs(maxSizeGb = 1f))
        assertEquals(listOf(local, sd), out)
        assertEquals(local, StreamRanking.pick(all + local, StreamPrefs(), null))
    }

    @Test fun oneTapPicksTheBestMatch() {
        // No preference: the highest resolution.
        assertEquals(k4, StreamRanking.pick(all, StreamPrefs(), null))
        // Preferred 1080p: the cached one beats the uncached one listed first.
        assertEquals(hd, StreamRanking.pick(all, StreamPrefs(preferredQuality = 1080), null))
        // Preferred 1440p isn't there, so the next step down wins over going over.
        assertEquals(hd, StreamRanking.pick(all, StreamPrefs(preferredQuality = 1440), null))
        // Last hand-picked resolution is used when there's no preference set.
        assertEquals(sd, StreamRanking.pick(all, StreamPrefs(), StreamHabit("AIOStreams", 720)))
        // Filters apply to one-tap too.
        assertEquals(hd, StreamRanking.pick(all, StreamPrefs(maxQuality = 1080, cachedOnly = true), null))
        // Nothing playable left.
        assertNull(StreamRanking.pick(listOf(s("t", url = null)), StreamPrefs(), null))
    }

    @Test fun habitAddonBreaksTies() {
        val a = s("A", "⚡ 1080p", addon = "Torrentio")
        val b = s("B", "⚡ 1080p", addon = "AIOStreams")
        assertEquals(a, StreamRanking.pick(listOf(a, b), StreamPrefs(), null))
        assertEquals(b, StreamRanking.pick(listOf(a, b), StreamPrefs(), StreamHabit("AIOStreams", 1080)))
    }
}
