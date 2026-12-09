package com.example.core.sources

import com.example.core.model.CanonicalMedia
import java.text.Normalizer

/**
 * Accurate cross-provider catalog matcher and deduplicator:
 * - Primary matching uses reliable external IDs (IMDb `tt...`, TMDB numeric ID, AniList/MAL ID) scoped by media type.
 * - Fallback matching uses normalized title + 4-digit release year + media type + edition/season/language discriminator.
 * - Never merges items with conflicting release years, editions, seasons, or language variants.
 * - Synchronizes non-empty metadata fields across providers without fabricating missing ratings, years, or titles.
 */
object CatalogMetadataMatcher {

    private val IMDB_REGEX = Regex("^tt\\d{5,12}$", RegexOption.IGNORE_CASE)
    private val TMDB_REGEX = Regex("^\\d{1,10}$")
    private val YEAR_REGEX = Regex("\\b(19\\d{2}|20\\d{2})\\b")

    private val SEASON_PART_REGEX = Regex(
        "\\b(?:season\\s*\\d+|s\\d{1,2}|part\\s*\\d+|vol(?:ume)?\\.?\\s*\\d+|cour\\s*\\d+|chapter\\s*\\d+)\\b",
        RegexOption.IGNORE_CASE
    )

    private val EDITION_LANG_REGEX = Regex(
        "\\b(director'?s?\\s*cut|extended\\s*(?:cut|edition)?|uncut|unrated|remastered|imax|3d|4k\\s*remaster|special\\s*edition|final\\s*cut|hindi\\s*dub(?:bed)?|tamil\\s*dub(?:bed)?|telugu\\s*dub(?:bed)?|english\\s*dub(?:bed)?|dual\\s*audio|dubbed|subbed|ova|oad|special)\\b",
        RegexOption.IGNORE_CASE
    )

    fun extractCleanImdbId(raw: String?): String? {
        val clean = raw.orEmpty().trim().lowercase()
        return clean.takeIf { IMDB_REGEX.matches(it) }
    }

    fun extractCleanTmdbId(raw: String?): String? {
        val clean = raw.orEmpty().trim()
        return clean.takeIf { TMDB_REGEX.matches(it) && it != "0" }
    }

    fun extractYear(rawYear: String?): String {
        val match = YEAR_REGEX.find(rawYear.orEmpty())
        return match?.groupValues?.getOrNull(1).orEmpty()
    }

    fun normalizeTitleCore(title: String): String {
        val withoutDiacritics = Normalizer.normalize(title, Normalizer.Form.NFD)
            .replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "")
        return withoutDiacritics
            .lowercase()
            .replace(Regex("[^a-z0-9]"), "")
    }

    fun extractVariantSignature(title: String): String {
        val seasonParts = SEASON_PART_REGEX.findAll(title)
            .map { it.value.lowercase().replace(Regex("\\s+"), "") }
            .toList()
        val editions = EDITION_LANG_REGEX.findAll(title)
            .map { it.value.lowercase().replace(Regex("\\s+"), "") }
            .toList()
        return (seasonParts + editions).distinct().sorted().joinToString("|")
    }

    /**
     * Computes the primary stable key for a media item when external IDs are known, or null if fallback matching is needed.
     */
    fun externalIdKey(media: CanonicalMedia): String? {
        val typeKey = media.type.name
        val variant = extractVariantSignature(media.title)
        val suffix = if (variant.isNotBlank()) "|v:$variant" else ""
        extractCleanImdbId(media.imdbId)?.let { return "imdb:$it:$typeKey$suffix" }
        extractCleanTmdbId(media.tmdbId)?.let { return "tmdb:$it:$typeKey$suffix" }
        media.anilistId?.takeIf { it > 0 }?.let { return "anilist:$it:$typeKey$suffix" }
        media.malId?.takeIf { it > 0 }?.let { return "mal:$it:$typeKey$suffix" }
        return null
    }

    /**
     * Computes a fallback matching key using normalized title, media type, release year, and edition/season/language signature.
     */
    fun fallbackMatchKey(media: CanonicalMedia): String {
        val normTitle = normalizeTitleCore(media.title)
        val year = extractYear(media.year)
        val variant = extractVariantSignature(media.title)
        return "title:$normTitle|type:${media.type.name}|y:$year|v:$variant"
    }

    /**
     * Returns true if two items represent the same canonical title without risking merging distinct editions,
     * release years, seasons, or language versions.
     */
    fun isSameCanonicalTitle(a: CanonicalMedia, b: CanonicalMedia): Boolean {
        if (a.type != b.type) return false

        val varA = extractVariantSignature(a.title)
        val varB = extractVariantSignature(b.title)
        if (varA != varB) return false

        val yearA = extractYear(a.year)
        val yearB = extractYear(b.year)
        if (yearA.isNotBlank() && yearB.isNotBlank() && yearA != yearB) {
            return false
        }

        val imdbA = extractCleanImdbId(a.imdbId)
        val imdbB = extractCleanImdbId(b.imdbId)
        if (imdbA != null && imdbB != null) {
            return imdbA == imdbB
        }

        val tmdbA = extractCleanTmdbId(a.tmdbId)
        val tmdbB = extractCleanTmdbId(b.tmdbId)
        if (tmdbA != null && tmdbB != null) {
            return tmdbA == tmdbB
        }

        if (a.anilistId != null && b.anilistId != null) {
            return a.anilistId == b.anilistId
        }
        if (a.malId != null && b.malId != null) {
            return a.malId == b.malId
        }

        val titleA = normalizeTitleCore(a.title)
        val titleB = normalizeTitleCore(b.title)
        if (titleA.isBlank() || titleA != titleB) return false

        // When neither item has matching external IDs and both lack years, only merge if titles match exactly
        // (case-insensitive) and variants match. If one has a year and one doesn't, only merge if one side has an
        // external ID (enrichment) or exact normalized title with same type & variant.
        return true
    }

    /**
     * Deduplicates a list of [CanonicalMedia] across providers, preserving order and enriching missing metadata
     * fields (poster, backdrop, overview, IDs, rating, genres, cast, episodes) without fabricating any field.
     */
    fun deduplicateAndSynchronize(items: List<CanonicalMedia>): List<CanonicalMedia> {
        if (items.isEmpty()) return emptyList()
        val result = mutableListOf<CanonicalMedia>()
        val externalIndex = mutableMapOf<String, Int>()
        val titleBuckets = mutableMapOf<String, MutableList<Int>>()

        for (raw in items) {
            if (raw.title.isBlank()) continue
            val sanitized = sanitizeMedia(raw)
            val extKey = externalIdKey(sanitized)
            val titleBucketKey = "${normalizeTitleCore(sanitized.title)}_${sanitized.type.name}"

            var matchedIdx: Int? = extKey?.let { externalIndex[it] }
            if (matchedIdx == null) {
                val bucket = titleBuckets[titleBucketKey]
                if (bucket != null) {
                    matchedIdx = bucket.firstOrNull { idx -> isSameCanonicalTitle(result[idx], sanitized) }
                }
            }

            if (matchedIdx != null) {
                val merged = mergeMedia(result[matchedIdx], sanitized)
                result[matchedIdx] = merged
                externalIdKey(merged)?.let { externalIndex[it] = matchedIdx }
            } else {
                val newIdx = result.size
                val initialSources = (sanitized.availableSources + sanitized.sourceOrigin)
                    .map { it.trim() }
                    .filter { it.isNotBlank() }
                    .distinct()
                val seeded = sanitized.copy(availableSources = initialSources)
                result.add(seeded)
                extKey?.let { externalIndex[it] = newIdx }
                titleBuckets.getOrPut(titleBucketKey) { mutableListOf() }.add(newIdx)
            }
        }
        return result
    }

    private fun sanitizeMedia(media: CanonicalMedia): CanonicalMedia {
        val cleanRating = if (media.rating.isNaN() || media.rating.isInfinite() || media.rating < 0.0 || media.rating > 10.0) {
            0.0
        } else {
            media.rating
        }
        return media.copy(
            imdbId = extractCleanImdbId(media.imdbId) ?: media.imdbId?.trim()?.takeIf { it.isNotBlank() },
            tmdbId = extractCleanTmdbId(media.tmdbId),
            rating = cleanRating
        )
    }

    private fun mergeMedia(primary: CanonicalMedia, incoming: CanonicalMedia): CanonicalMedia {
        val mergedSources = (primary.availableSources + primary.sourceOrigin + incoming.availableSources + incoming.sourceOrigin)
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .distinct()

        val bestOverview = when {
            primary.overview.length >= incoming.overview.length -> primary.overview
            else -> incoming.overview
        }
        val bestRating = when {
            primary.rating > 0.0 -> primary.rating
            incoming.rating > 0.0 -> incoming.rating
            else -> 0.0
        }
        val bestYear = extractYear(primary.year).ifBlank { extractYear(incoming.year) }.ifBlank { primary.year.ifBlank { incoming.year } }
        val bestEpisodes = if (incoming.episodes.size > primary.episodes.size) incoming.episodes else primary.episodes
        val bestCast = if (incoming.cast.size > primary.cast.size) incoming.cast else primary.cast

        return primary.copy(
            overview = bestOverview,
            posterUrl = primary.posterUrl.ifBlank { incoming.posterUrl },
            backdropUrl = primary.backdropUrl.ifBlank { incoming.backdropUrl },
            year = bestYear,
            rating = bestRating,
            genres = (primary.genres + incoming.genres).map { it.trim() }.filter { it.isNotBlank() }.distinct(),
            runtime = primary.runtime.ifBlank { incoming.runtime },
            imdbId = extractCleanImdbId(primary.imdbId) ?: extractCleanImdbId(incoming.imdbId) ?: primary.imdbId ?: incoming.imdbId,
            tmdbId = extractCleanTmdbId(primary.tmdbId) ?: extractCleanTmdbId(incoming.tmdbId),
            anilistId = primary.anilistId ?: incoming.anilistId,
            malId = primary.malId ?: incoming.malId,
            totalEpisodes = maxOf(primary.totalEpisodes, incoming.totalEpisodes, bestEpisodes.size),
            status = primary.status.ifBlank { incoming.status },
            episodes = bestEpisodes,
            cast = bestCast,
            directStreamUrl = primary.directStreamUrl ?: incoming.directStreamUrl,
            directSubtitleUrl = primary.directSubtitleUrl ?: incoming.directSubtitleUrl,
            studioOrCountry = primary.studioOrCountry.ifBlank { incoming.studioOrCountry },
            availableSources = mergedSources
        )
    }
}
