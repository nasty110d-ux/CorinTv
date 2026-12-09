package com.example.core.sources

import com.example.core.model.StreamCandidate

enum class ResolutionOrder(
    val key: String,
    val shortLabel: String,
    val label: String
) {
    HIGH_TO_LOW("HIGH_TO_LOW", "High → Low", "High to Low (8K / 4K → SD)"),
    LOW_TO_HIGH("LOW_TO_HIGH", "Low → High", "Low to High (SD → 4K / 8K)");

    companion object {
        fun fromKey(raw: String?): ResolutionOrder =
            entries.firstOrNull { it.key.equals(raw, ignoreCase = true) } ?: HIGH_TO_LOW
    }
}

enum class PreferredAudioOption(
    val code: String,
    val label: String,
    val isoCode: String?,
    val isoCodes: List<String>,
    val matchKeywords: List<String>
) {
    ORIGINAL("original", "Original", null, emptyList(), emptyList()),
    EN("en", "English", "en", listOf("en", "eng", "en-us", "en-gb"), listOf("english", "eng", "[en]", "(en)", " en ", "en-us", "en-gb")),
    HI("hi", "Hindi", "hi", listOf("hi", "hin", "hi-in"), listOf("hindi", "hin", "bollywood", "[hi]", "(hi)", " hi ")),
    JA("ja", "Japanese", "ja", listOf("ja", "jpn", "jp"), listOf("japanese", "jpn", "jap", "[ja]", "(ja)", " jp ")),
    KO("ko", "Korean", "ko", listOf("ko", "kor", "kr"), listOf("korean", "kor", "[ko]", "(ko)", " kr ")),
    ES("es", "Spanish", "es", listOf("es", "spa", "es-419", "es-es"), listOf("spanish", "espanol", "español", "latino", "castellano", "spa")),
    TA("ta", "Tamil", "ta", listOf("ta", "tam", "ta-in"), listOf("tamil", "tam", "[ta]", "(ta)")),
    TE("te", "Telugu", "te", listOf("te", "tel", "te-in"), listOf("telugu", "tel", "[te]", "(te)")),
    DUAL("dual", "Dual Audio", null, listOf("hi", "hin", "en", "eng"), listOf("dual audio", "dual-audio", "multi audio", "multi-audio", "dual"));

    companion object {
        fun fromCode(raw: String?): PreferredAudioOption =
            entries.firstOrNull { it.code.equals(raw, ignoreCase = true) } ?: ORIGINAL
    }
}

/**
 * Ranks stream candidates intelligently across ALL available resolutions (240p through 4K & 8K) using:
 * 1. Stream health (healthy streams before failed/broken streams)
 * 2. Preferred Audio language match (Original, English, Hindi, Japanese, Korean, Spanish, Tamil, Telugu, Dual Audio)
 * 3. Unrestricted resolution order (High to Low: 8K -> 4K -> 1440p -> 1080p -> 720p -> 480p -> 360p, or Low to High)
 * 4. Lowest latency tie-breaker
 */
object SmartStreamRanker {

    private val RE_4320 = Regex("\\b4320p?\\b")
    private val RE_2160 = Regex("\\b2160p?\\b")
    private val RE_1440 = Regex("\\b1440p?\\b")
    private val RE_1080 = Regex("\\b1080p?\\b")
    private val RE_720 = Regex("\\b720p?\\b")
    private val RE_480 = Regex("\\b480p?\\b")
    private val RE_360 = Regex("\\b360p?\\b")
    private val RE_240 = Regex("\\b240p?\\b")
    private val RE_8K_STANDALONE = Regex("(?<![a-z0-9])8k(?![a-z0-9])")
    private val RE_4K_STANDALONE = Regex("(?<![a-z0-9])(4k|uhd)(?![a-z0-9])")
    private val RE_2K_STANDALONE = Regex("(?<![a-z0-9])(2k|qhd)(?![a-z0-9])")
    private val RE_FHD_STANDALONE = Regex("(?<![a-z0-9])(fhd|full\\s*hd)(?![a-z0-9])")
    private val RE_SD_STANDALONE = Regex("(?<![a-z0-9])(sd|dvdrip|dvd)(?![a-z0-9])")
    private val RE_HLS_TOKEN = Regex("(?<![a-z0-9])hls(?![a-z0-9])")
    private val RE_DASH_TOKEN = Regex("(?<![a-z0-9])dash(?![a-z0-9])")

    fun detectResolutionHeight(text: String, url: String = ""): Int {
        val hay = "$text $url".lowercase()
        // Explicit numeric pixel heights ALWAYS take precedence over brand names (e.g., "1080p • 4KHDHub")
        return when {
            RE_4320.containsMatchIn(hay) -> 4320
            RE_2160.containsMatchIn(hay) -> 2160
            RE_1440.containsMatchIn(hay) -> 1440
            RE_1080.containsMatchIn(hay) -> 1080
            RE_720.containsMatchIn(hay) -> 720
            RE_480.containsMatchIn(hay) -> 480
            RE_360.containsMatchIn(hay) -> 360
            RE_240.containsMatchIn(hay) -> 240
            RE_8K_STANDALONE.containsMatchIn(hay) -> 4320
            RE_4K_STANDALONE.containsMatchIn(hay) -> 2160
            RE_2K_STANDALONE.containsMatchIn(hay) -> 1440
            RE_FHD_STANDALONE.containsMatchIn(hay) -> 1080
            hay.contains("hdrip") || hay.contains("web-dl") || hay.contains("webrip") -> 720
            RE_SD_STANDALONE.containsMatchIn(hay) -> 480
            else -> 720
        }
    }

    fun isDashCandidate(candidate: StreamCandidate): Boolean {
        val lowerUrl = candidate.streamUrl.lowercase()
        val lowerMeta = "${candidate.quality} ${candidate.title}".lowercase()
        return lowerUrl.contains(".mpd") || RE_DASH_TOKEN.containsMatchIn(lowerMeta)
    }

    fun isHlsCandidate(candidate: StreamCandidate): Boolean {
        val lowerUrl = candidate.streamUrl.lowercase()
        if (lowerUrl.contains(".m3u8")) return true
        if (lowerUrl.contains(".mp4") || lowerUrl.contains(".mkv") || lowerUrl.contains(".webm") || lowerUrl.contains(".mpd")) {
            return false
        }
        val lowerMeta = "${candidate.quality} ${candidate.title}".lowercase()
        return RE_HLS_TOKEN.containsMatchIn(lowerMeta)
    }

    fun parseResolutionHeight(candidate: StreamCandidate): Int =
        detectResolutionHeight("${candidate.quality} ${candidate.title}", candidate.streamUrl)

    fun normalizeQualityBadge(candidate: StreamCandidate): String {
        if (candidate.isLive) return "LIVE"
        val h = parseResolutionHeight(candidate)
        return when {
            h >= 4000 -> "8K"
            h >= 2160 -> "4K"
            h >= 1440 -> "1440p"
            h >= 1080 -> "1080p"
            h >= 720 -> "720p"
            h >= 480 -> "480p"
            h > 0 -> "${h}p"
            else -> candidate.quality.ifBlank { "HD" }
        }
    }

    fun matchesPreferredAudio(candidate: StreamCandidate, option: PreferredAudioOption): Boolean {
        if (option == PreferredAudioOption.ORIGINAL) return false
        val hay = " ${candidate.language} ${candidate.title} ${candidate.sourceName} ".lowercase()
        return option.matchKeywords.any { kw -> hay.contains(kw) }
    }

    fun rankCandidates(
        candidates: List<StreamCandidate>,
        resolutionOrder: ResolutionOrder,
        preferredAudioCode: String
    ): List<StreamCandidate> {
        if (candidates.size <= 1) return candidates
        val audioPref = PreferredAudioOption.fromCode(preferredAudioCode)

        val comparator = Comparator<StreamCandidate> { a, b ->
            // 1. Healthy streams before known-broken streams
            if (a.isHealthy != b.isHealthy) {
                return@Comparator if (a.isHealthy) -1 else 1
            }

            // 2. Preferred Audio language match first (when not Original)
            if (audioPref != PreferredAudioOption.ORIGINAL) {
                val matchA = matchesPreferredAudio(a, audioPref)
                val matchB = matchesPreferredAudio(b, audioPref)
                if (matchA != matchB) {
                    return@Comparator if (matchA) -1 else 1
                }
            }

            // 3. Unrestricted resolution priority: High->Low (8K -> 4K -> 1440p -> 1080p -> 720p -> 480p -> 360p) or Low->High
            val hA = parseResolutionHeight(a)
            val hB = parseResolutionHeight(b)
            if (hA != hB) {
                return@Comparator when (resolutionOrder) {
                    ResolutionOrder.HIGH_TO_LOW -> hB.compareTo(hA)
                    ResolutionOrder.LOW_TO_HIGH -> hA.compareTo(hB)
                }
            }

            // 4. Lowest latency first
            a.latencyMs.compareTo(b.latencyMs)
        }

        return candidates.sortedWith(comparator)
    }
}
