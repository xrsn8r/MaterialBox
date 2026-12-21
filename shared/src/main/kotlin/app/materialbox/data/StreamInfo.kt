package app.materialbox.data

import app.materialbox.data.model.StreamOption

/** A stream's description pulled apart into clean pieces for the stream picker. */
data class StreamInfo(
    val quality: String?,
    val title: String?,
    /** Short facts in display order: source, video, audio, size. */
    val tags: List<String>,
    val audioFlags: List<String>,
    val subtitleFlags: List<String>,
    val bitrate: String?,
) {
    companion object {
        fun of(option: StreamOption): StreamInfo = parse(option.label, option.detail, option.quality)

        /**
         * Understands AIOStreams-style descriptions (emoji-labelled lines: 🎬 title, 🎥 source,
         * 🎧 audio, 🗣️ audio languages, 📝 subtitle languages, 📦 size) and falls back to finding
         * the same facts anywhere in other addons' text.
         */
        fun parse(label: String, detail: String?, qualityP: Int?): StreamInfo {
            val text = detail.orEmpty()
            val all = "$label\n$text"
            val lines = text.lines().map { it.trim() }.filter { it.isNotEmpty() }

            val quality = when {
                qualityP == null -> clean(label).takeIf { it.isNotEmpty() && it.length <= 12 }
                qualityP >= 2160 -> "4K"
                else -> "${qualityP}p"
            }
            val titleLine = lines.firstOrNull { it.startsWith("🎬") } ?: lines.firstOrNull()
            val title = titleLine?.substringBefore("🎚")?.let(::clean)?.takeIf { it.isNotEmpty() }

            fun first(vararg patterns: Pair<String, String>): String? =
                patterns.firstOrNull { (re, _) -> Regex("(?i)(?<![A-Za-z0-9])($re)(?![A-Za-z0-9])").containsMatchIn(all) }?.second

            val source = first("remux" to "Remux", "blu-?ray|bdrip|bdremux" to "BluRay", "web-?dl" to "WEB-DL", "webrip" to "WEBRip", "web" to "WEB", "hdtv" to "HDTV", "dvd(rip)?" to "DVD")
            val codec = first("hevc|x265|h\\.?265" to "HEVC", "av1" to "AV1", "avc|x264|h\\.?264" to "AVC", "vp9" to "VP9")
            val depth = first("10-?bit" to "10-bit", "8-?bit" to "8-bit")
            val hdr = first("dolby vision|dovi|dv" to "Dolby Vision", "hdr10\\+" to "HDR10+", "hdr10|hdr" to "HDR")
            val audioNames = listOf(
                "atmos" to "Atmos", "truehd" to "TrueHD", "dts-?hd( ?ma)?" to "DTS-HD", "dts" to "DTS", "eac3|dd\\+|ddp(?:[257]\\.[01])?" to "EAC3",
                "ac3|dd(?:[257]\\.[01])" to "AC3", "flac" to "FLAC", "opus" to "Opus", "aac" to "AAC", "l?pcm" to "PCM",
            ).filter { (re, _) -> Regex("(?i)(?<![A-Za-z0-9])($re)(?![A-Za-z0-9])").containsMatchIn(all) }.map { it.second }
                .let { names -> if ("DTS-HD" in names) names - "DTS" else names }
            val channels = Regex("(?<![0-9.])([257])\\.([01])(?![0-9])").findAll(all).map { it.value }.maxByOrNull { it.first() }
            val size = Regex("(?i)(\\d+(?:\\.\\d+)?)\\s?(GB|MB)").find(text)?.let { "${it.groupValues[1]} ${it.groupValues[2].uppercase()}" }
            val bitrate = Regex("(?i)(\\d+(?:\\.\\d+)?)\\s?Mbps").find(text)?.let { "${it.groupValues[1]} Mbps" }

            val video = listOfNotNull(codec, depth).joinToString(" ").ifEmpty { null }
            val audio = (audioNames.take(2).joinToString("/") + (channels?.let { " $it" } ?: "")).trim().ifEmpty { null }
            val tags = listOfNotNull(source, video, hdr, audio, size)

            // Languages: flags after 🗣 are audio, after 📝 subtitles.
            val langLine = lines.firstOrNull { it.contains("🗣") || it.contains("📝") }.orEmpty()
            val audioPart = langLine.substringAfter("🗣", "").substringBefore("📝")
            val subPart = langLine.substringAfter("📝", "")
            return StreamInfo(quality, title, tags, flags(audioPart), flags(subPart), bitrate)
        }

        /** Flag emoji (pairs of regional indicator letters), in order, without repeats. */
        fun flags(s: String): List<String> {
            val cps = s.codePoints().toArray()
            val out = LinkedHashSet<String>()
            var i = 0
            while (i < cps.size - 1) {
                if (isRegional(cps[i]) && isRegional(cps[i + 1])) {
                    out += String(cps, i, 2); i += 2
                } else i++
            }
            return out.toList()
        }

        private fun isRegional(cp: Int) = cp in 0x1F1E6..0x1F1FF

        /** Text without emoji, symbols or flags, spaces tidied. */
        fun clean(s: String): String {
            val sb = StringBuilder()
            s.codePoints().forEach { cp ->
                val keep = Character.isLetterOrDigit(cp) || cp == ' '.code ||
                    (cp < 0x2000 && !Character.isISOControl(cp) && Character.getType(cp) != Character.OTHER_SYMBOL.toInt())
                sb.appendCodePoint(if (keep) cp else ' '.code)
            }
            return sb.toString().replace(Regex("\\s+"), " ").trim().trim('|', '/', '-', ' ')
        }
    }
}
