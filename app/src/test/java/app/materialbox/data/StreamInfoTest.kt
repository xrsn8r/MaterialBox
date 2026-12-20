package app.materialbox.data

import org.junit.Assert.assertEquals
import org.junit.Test

class StreamInfoTest {
    // Copied from an AIOStreams result (The Apothecary Diaries S1E1).
    private val detail = "🎬 Kusuriya No Hitorigoto 🍂 S01 🎞️ E01 🎚️ Best\n" +
        "🎥 BluRay 📺 10bit 🎞️ HEVC ⏱️ 22m:50s\n" +
        "🎧 FLAC 🔊 2.0 | 5.1 🗣️ 🇬🇧 / 🇯🇵📝 🇬🇧\n" +
        "📦 3.09 GB / 82.8 GB 📊 18 Mbps"

    @Test fun parsesAioStreamsDescription() {
        val info = StreamInfo.parse("🚀 FHD", detail, 1080)
        assertEquals("1080p", info.quality)
        assertEquals("Kusuriya No Hitorigoto S01 E01", info.title)
        assertEquals(listOf("BluRay", "HEVC 10-bit", "FLAC 5.1", "3.09 GB"), info.tags)
        assertEquals(listOf("🇬🇧", "🇯🇵"), info.audioFlags)
        assertEquals(listOf("🇬🇧"), info.subtitleFlags)
        assertEquals("18 Mbps", info.bitrate)
    }

    @Test fun multipleAudioCodecsAndNoQualityNumber() {
        val info = StreamInfo.parse(
            "🚀 FHD",
            "🎬 Ep01 🎞️ E01\n🎞️ AVC ⏱️ 22m:52s\n🎧 FLAC | AAC 🔊 2.0 🗣️ 🇯🇵📝 🇯🇵\n📦 6.29 GB / 171 GB",
            null,
        )
        assertEquals("FHD", info.quality)
        assertEquals(listOf("AVC", "FLAC/AAC 2.0", "6.29 GB"), info.tags)
    }

    @Test fun plainTextFromOtherAddons() {
        val info = StreamInfo.parse("Torrentio\n4k", "Show.S01E01.2160p.WEB-DL.DDP5.1.Atmos.DV.HEVC-GRP\n💾 12.4 GB", 2160)
        assertEquals("4K", info.quality)
        assertEquals(listOf("WEB-DL", "HEVC", "Dolby Vision", "Atmos/EAC3 5.1", "12.4 GB"), info.tags)
    }
}
