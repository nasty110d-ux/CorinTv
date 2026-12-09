package com.example.core.sources

import com.example.core.model.SourceType

data class ClassifiedLink(
    val normalizedUrl: String,
    val sourceType: SourceType,
    val suggestedName: String,
    val confidenceNote: String,
    val isUnsupportedBinaryRepo: Boolean = false
)

object SmartLinkClassifier {

    /**
     * Normalizes user-pasted URLs and short codes cleanly:
     * - Expands built-in short codes (e.g. "opensubtitles", "radio", "iptv-in")
     * - Strips accidental whitespace around extensions (e.g. "manifest .json" -> "manifest.json")
     * - Converts stremio:// scheme to https://
     * - Preserves percent-encoded config segments (e.g. /%7B%22auth_token%22...%7D/manifest.json)
     */
    fun sanitizeUrl(rawInput: String): String {
        val trimmed = rawInput.trim()
        if (trimmed.isBlank()) return ""
        WiderProvidersEngine.resolveShortCode(trimmed)?.let { (_, expandedUrl) ->
            return expandedUrl
        }
        val compact = trimmed
            .replace(Regex("\\s+\\.json\\b", RegexOption.IGNORE_CASE), ".json")
            .replace(Regex("\\s+(\\.m3u8?)\\b", RegexOption.IGNORE_CASE), "$1")
            .replace(" ", "")
        if (compact.isBlank()) return ""
        return when {
            compact.startsWith("stremio://", ignoreCase = true) ->
                "https://" + compact.substring("stremio://".length)
            compact.startsWith("http://", ignoreCase = true) ||
                compact.startsWith("https://", ignoreCase = true) -> compact
            else -> "https://$compact"
        }
    }

    fun classify(rawInput: String): ClassifiedLink? {
        val shortCodeMatch = WiderProvidersEngine.resolveShortCode(rawInput)
        val normalized = sanitizeUrl(rawInput)
        if (normalized.isBlank()) return null

        val lower = normalized.lowercase()
        val host = extractHost(normalized)
        val prettyHost = shortCodeMatch?.first ?: host.substringBefore('.').replaceFirstChar { it.uppercase() }

        // Detect CloudStream and Nuvio repository manifests & official directories (nuvioplugin.com, cloudstreamrepo.com)
        if (
            lower.contains("nuvioplugin.com") ||
            lower.contains("cloudstreamrepo.com") ||
            lower.contains("cloudstreamrepos.com") ||
            lower.contains("cloudstream") ||
            lower.contains("nuvio") ||
            lower.endsWith("/repo.json") ||
            lower.endsWith("/cnc.json") ||
            lower.endsWith("/plugins.json") ||
            lower.endsWith(".cs3")
        ) {
            val isNuvio = lower.contains("nuvio")
            val repoLabel = if (isNuvio) "Nuvio" else "CloudStream"
            val displayTitle = when {
                lower.contains("nuvioplugin.com") -> "NuvioPlugin Directory"
                lower.contains("cloudstreamrepo") -> "CloudStreamRepo Directory"
                else -> prettyHost
            }
            return ClassifiedLink(
                normalizedUrl = normalized,
                sourceType = SourceType.REPO_PREVIEW,
                suggestedName = displayTitle,
                confidenceNote = "$repoLabel directory ready in Extension Market",
                isUnsupportedBinaryRepo = true
            )
        }

        return when {
            lower.contains("player_api.php") ||
                (lower.contains("username=") && lower.contains("password=")) -> {
                ClassifiedLink(
                    normalizedUrl = normalized,
                    sourceType = SourceType.XTREAM_CODES,
                    suggestedName = "$prettyHost Live TV",
                    confidenceNote = "Live TV portal link"
                )
            }
            lower.contains("radio-browser") || lower.endsWith(".rss") ||
                lower.endsWith(".xml") || lower.contains("/feed") || lower.contains("podcast") -> {
                ClassifiedLink(
                    normalizedUrl = normalized,
                    sourceType = SourceType.RADIO_RSS,
                    suggestedName = shortCodeMatch?.first ?: "$prettyHost Radio",
                    confidenceNote = "Live radio or podcast feed"
                )
            }
            lower.contains("manifest.json") || lower.contains("stremio") ||
                lower.contains("cinemeta") || lower.contains("opensubtitles") -> {
                val urlWithManifest = if (lower.endsWith("manifest.json")) {
                    normalized
                } else {
                    "${normalized.trimEnd('/')}/manifest.json"
                }
                ClassifiedLink(
                    normalizedUrl = urlWithManifest,
                    sourceType = SourceType.STREMIO_ADDON,
                    suggestedName = shortCodeMatch?.first ?: "$prettyHost Add-on",
                    confidenceNote = "Stremio add-on"
                )
            }
            lower.endsWith(".m3u") || lower.contains(".m3u?") ||
                lower.contains("playlist") || lower.contains("iptv") ||
                lower.contains("get.php") -> {
                ClassifiedLink(
                    normalizedUrl = normalized,
                    sourceType = SourceType.IPTV_M3U,
                    suggestedName = shortCodeMatch?.first ?: "$prettyHost Live TV",
                    confidenceNote = "Live TV channel list"
                )
            }
            lower.contains(":32400") || lower.contains("plex") -> {
                ClassifiedLink(
                    normalizedUrl = normalized.trimEnd('/'),
                    sourceType = SourceType.PLEX,
                    suggestedName = "Plex ($host)",
                    confidenceNote = "Personal Plex library"
                )
            }
            lower.contains("webdav") || lower.contains("/dav") -> {
                ClassifiedLink(
                    normalizedUrl = normalized.trimEnd('/'),
                    sourceType = SourceType.WEBDAV,
                    suggestedName = "Home Folder ($host)",
                    confidenceNote = "Personal network folder"
                )
            }
            lower.contains("jellyfin") || lower.contains(":8096") ||
                lower.contains("/emby") -> {
                ClassifiedLink(
                    normalizedUrl = normalized.trimEnd('/'),
                    sourceType = SourceType.JELLYFIN,
                    suggestedName = "Home Library ($host)",
                    confidenceNote = "Personal Jellyfin or Emby library"
                )
            }
            lower.contains(".m3u8") || lower.contains(".mpd") ||
                lower.contains(".mp4") || lower.contains(".mkv") || lower.contains(".webm") -> {
                ClassifiedLink(
                    normalizedUrl = normalized,
                    sourceType = SourceType.DIRECT_STREAM,
                    suggestedName = "$prettyHost Video",
                    confidenceNote = "Direct video link"
                )
            }
            else -> {
                ClassifiedLink(
                    normalizedUrl = normalized,
                    sourceType = SourceType.STREMIO_ADDON,
                    suggestedName = prettyHost,
                    confidenceNote = "Custom add-on or list"
                )
            }
        }
    }

    private fun extractHost(url: String): String {
        return runCatching {
            val withoutScheme = url.substringAfter("://")
            withoutScheme.substringBefore('/').substringBefore(':').removePrefix("www.")
                .ifBlank { "Custom Source" }
        }.getOrDefault("Custom Source")
    }
}
