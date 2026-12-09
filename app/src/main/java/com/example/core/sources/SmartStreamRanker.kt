package com.example.core.sources

import com.example.core.model.StreamCandidate
import com.example.core.model.StreamHealthStatus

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
    HI("hi", "Hindi", "hi", listOf("hi", "hin", "hi-in"), listOf("hindi", "hin", "bollywood", "[hi]", "(hi)", " hi ")),
    EN("en", "English", "en", listOf("en", "eng", "en-us", "en-gb"), listOf("english", "eng", "[en]", "(en)", " en ", "en-us", "en-gb")),
    DUAL("dual", "Dual Audio", null, listOf("hi", "hin", "en", "eng"), listOf("dual audio", "dual-audio", "multi audio", "multi-audio", "dual")),
    ORIGINAL("original", "Original", null, emptyList(), listOf("original", "orig", "multi", "default", "und")),
    TA("ta", "Tamil", "ta", listOf("ta", "tam", "ta-in"), listOf("tamil", "tam", "[ta]", "(ta)")),
    TE("te", "Telugu", "te", listOf("te", "tel", "te-in"), listOf("telugu", "tel", "[te]", "(te)")),
    JA("ja", "Japanese", "ja", listOf("ja", "jpn", "jp"), listOf("japanese", "jpn", "jap", "[ja]", "(ja)", " jp ")),
    KO("ko", "Korean", "ko", listOf("ko", "kor", "kr"), listOf("korean", "kor", "[ko]", "(ko)", " kr ")),
    ES("es", "Spanish", "es", listOf("es", "spa", "es-419", "es-es"), listOf("spanish", "espanol", "español", "latino", "castellano", "spa"));

    /**
     * Human-readable fallback sequence chain: (Preferred Audio > English > Original)
     */
    fun priorityChainLabel(): String = when (this) {
        ORIGINAL -> "Original → English"
        EN -> "English → Original"
        else -> "$label → English → Original"
    }

    fun shortChainLabel(): String = when (this) {
        ORIGINAL -> "Original > English"
        EN -> "English > Original"
        else -> "$label > English > Original"
    }

    /**
     * Ordered ISO language codes following (Preferred Audio > English > Original) for Media3 ExoPlayer and HLS selection.
     */
    fun orderedFallbackIsoCodes(): List<String> = when (this) {
        ORIGINAL -> (listOf("orig", "und", "mul") + EN.isoCodes).distinct()
        EN -> (EN.isoCodes + listOf("orig", "und", "mul")).distinct()
        else -> (isoCodes + EN.isoCodes + listOf("orig", "und", "mul")).distinct()
    }

    companion object {
        fun fromCode(raw: String?): PreferredAudioOption =
            entries.firstOrNull { it.code.equals(raw, ignoreCase = true) } ?: HI
    }
}

/**
 * Ranks stream candidates for BOTH streaming and downloading across ALL available resolutions (240p through 4K & 8K) using:
 * 1. Verified stream availability (`VERIFIED_PLAYABLE` > `REACHABLE` > `UNVERIFIED` > `FAILED`)
 * 2. Strict 3-tier Audio Fallback Sequence: (Preferred Audio > English > Original)
 * 3. Unrestricted resolution order (High to Low or Low to High; unknown heights remain 0 and are never fabricated)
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

    /**
     * Detects explicit video resolution height when declared in metadata.
     * Returns 0 when resolution is not explicitly stated (never fabricates 720p).
     */
    fun detectResolutionHeight(text: String, url: String = ""): Int {
        val hay = "$text $url".lowercase()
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
            RE_SD_STANDALONE.containsMatchIn(hay) -> 480
            else -> 0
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

    fun parseResolutionHeight(candidate: StreamCandidate): Int {
        if (candidate.verifiedHeight > 0) return candidate.verifiedHeight
        return detectResolutionHeight("${candidate.quality} ${candidate.title}", candidate.streamUrl)
    }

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
            else -> {
                val explicit = candidate.quality.trim()
                if (explicit.equals("HLS", true) || explicit.equals("DASH", true) ||
                    explicit.equals("OFFLINE", true) || explicit.equals("LOCAL", true) ||
                    explicit.equals("AUDIO", true)
                ) {
                    explicit.uppercase()
                } else {
                    "Unknown"
                }
            }
        }
    }

    fun effectiveHealthRank(candidate: StreamCandidate): Int = when (candidate.healthStatus) {
        StreamHealthStatus.VERIFIED_PLAYABLE -> 0
        StreamHealthStatus.REACHABLE -> 1
        StreamHealthStatus.FAILED -> 3
        StreamHealthStatus.UNVERIFIED -> if (candidate.isHealthy) 1 else 2
    }

    fun matchesPreferredAudio(candidate: StreamCandidate, option: PreferredAudioOption): Boolean {
        val hay = " ${candidate.language} ${candidate.title} ${candidate.sourceName} ".lowercase()
        if (option == PreferredAudioOption.ORIGINAL) {
            return isOriginalOrMultiAudio(candidate)
        }
        return option.matchKeywords.any { kw -> hay.contains(kw) } ||
            option.isoCodes.any { iso -> candidate.language.equals(iso, ignoreCase = true) }
    }

    fun isOriginalOrMultiAudio(candidate: StreamCandidate): Boolean {
        val lang = candidate.language.trim().lowercase()
        if (lang.isBlank() || lang == "original" || lang == "multi-audio" || lang == "multi" || lang == "default" || lang == "und") {
            return true
        }
        val hay = " ${candidate.language} ${candidate.title} ".lowercase()
        return hay.contains("original") || hay.contains("multi-audio") || hay.contains("multi audio")
    }

    /**
     * Evaluates a stream candidate against the strict 3-step sequence:
     * Tier 0 = Preferred Audio
     * Tier 1 = English (fallback when Preferred Audio is not found)
     * Tier 2 = Original / Multi-Audio (fallback when neither Preferred nor English is explicitly tagged)
     * Tier 3 = Other / Unknown language
     */
    fun audioSequenceTier(candidate: StreamCandidate, preferred: PreferredAudioOption): Int {
        return when (preferred) {
            PreferredAudioOption.ORIGINAL -> when {
                isOriginalOrMultiAudio(candidate) -> 0
                matchesPreferredAudio(candidate, PreferredAudioOption.EN) ||
                    matchesPreferredAudio(candidate, PreferredAudioOption.DUAL) -> 1
                else -> 2
            }
            PreferredAudioOption.EN -> when {
                matchesPreferredAudio(candidate, PreferredAudioOption.EN) ||
                    matchesPreferredAudio(candidate, PreferredAudioOption.DUAL) -> 0
                isOriginalOrMultiAudio(candidate) -> 1
                else -> 2
            }
            else -> when {
                matchesPreferredAudio(candidate, preferred) -> 0
                preferred == PreferredAudioOption.HI && matchesPreferredAudio(candidate, PreferredAudioOption.DUAL) -> 1
                matchesPreferredAudio(candidate, PreferredAudioOption.EN) ||
                    matchesPreferredAudio(candidate, PreferredAudioOption.DUAL) -> 2
                isOriginalOrMultiAudio(candidate) -> 3
                else -> 4
            }
        }
    }

    /**
     * Returns a user-friendly label describing how this candidate matched the (Preferred Audio > English > Original) sequence.
     */
    fun audioSequenceMatchLabel(candidate: StreamCandidate, preferred: PreferredAudioOption): String {
        val lang = candidate.language.trim()
        if (lang.isBlank() || lang.equals("Unknown", ignoreCase = true)) {
            return "Unknown"
        }
        val tier = audioSequenceTier(candidate, preferred)
        return when (preferred) {
            PreferredAudioOption.ORIGINAL -> when (tier) {
                0 -> "Original"
                1 -> "English"
                else -> lang
            }
            PreferredAudioOption.EN -> when (tier) {
                0 -> "English (Preferred)"
                1 -> "Original"
                else -> lang
            }
            else -> when (tier) {
                0 -> "${preferred.label} (Preferred)"
                1 -> "Dual Audio (Hindi+Eng)"
                2 -> "English (Fallback)"
                3 -> "Original"
                else -> lang
            }
        }
    }

    fun rankCandidates(
        candidates: List<StreamCandidate>,
        resolutionOrder: ResolutionOrder,
        preferredAudioCode: String
    ): List<StreamCandidate> {
        if (candidates.size <= 1) return candidates
        val audioPref = PreferredAudioOption.fromCode(preferredAudioCode)

        val comparator = Comparator<StreamCandidate> { a, b ->
            // 1. Verified playable / reachable streams before unverified and failed streams
            val healthA = effectiveHealthRank(a)
            val healthB = effectiveHealthRank(b)
            if (healthA != healthB) {
                return@Comparator healthA.compareTo(healthB)
            }

            // 2. Strict 3-step Audio Fallback Sequence: (Preferred Audio > English > Original)
            val tierA = audioSequenceTier(a, audioPref)
            val tierB = audioSequenceTier(b, audioPref)
            if (tierA != tierB) {
                return@Comparator tierA.compareTo(tierB)
            }

            // 3. Unrestricted resolution priority: known resolutions ordered High->Low or Low->High;
            //    unknown resolution (0) sorts after known resolutions.
            val hA = parseResolutionHeight(a)
            val hB = parseResolutionHeight(b)
            if (hA != hB) {
                if (hA == 0) return@Comparator 1
                if (hB == 0) return@Comparator -1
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
