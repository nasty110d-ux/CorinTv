package com.example.core.sources

import android.util.Log
import com.example.core.model.CanonicalMedia
import com.example.core.model.CastMember
import com.example.core.model.EpisodeItem
import com.example.core.model.ExternalSubtitleTrack
import com.example.core.model.MediaType
import com.example.core.model.StreamCandidate
import com.example.core.model.StreamHealthStatus
import com.example.core.security.SafeUrlValidator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

data class StremioManifestInfo(
    val id: String,
    val name: String,
    val description: String,
    val version: String,
    val baseUrl: String,
    val resources: List<String> = emptyList(),
    val latencyMs: Long = 0L,
    val isUnsupportedRepo: Boolean = false,
    val warningMessage: String? = null
)

/**
 * Sandboxed Stremio HTTP+JSON Add-on Protocol client.
 * Supports catalog, meta, stream (with behaviorHints.proxyHeaders), and subtitle add-ons
 * including percent-encoded configuration paths (e.g. /%7B%22auth_token%22:...%7D/manifest.json).
 */
class StremioAddonClient(
    private val allowLegacyHttpProvider: () -> Boolean = { false }
) {

    private val sandboxedHttp = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        .build()

    companion object {
        const val CINEMETA_BASE = "https://v3-cinemeta.strem.io"
    }

    suspend fun inspectManifest(manifestUrl: String): Result<StremioManifestInfo> =
        withContext(Dispatchers.IO) {
            try {
                val sanitized = SmartLinkClassifier.sanitizeUrl(manifestUrl)
                val normalized = if (sanitized.endsWith(".json", ignoreCase = true)) {
                    sanitized
                } else {
                    "${sanitized.trimEnd('/')}/manifest.json"
                }
                val start = System.currentTimeMillis()
                val json = getJson(normalized)
                    ?: return@withContext Result.failure(
                        IllegalStateException("Unable to fetch JSON manifest from ${SafeUrlValidator.redactUrlForLogging(normalized)}")
                    )
                val latency = (System.currentTimeMillis() - start).coerceAtLeast(1L)

                // Check for CloudStream repo.json (pluginLists) or Nuvio provider manifests (scrapers / providers / plugins)
                val hasPluginLists = json.has("pluginLists") || json.has("plugin_lists")
                val hasScriptScrapers = (json.has("scrapers") || json.has("providers") || json.has("plugins")) &&
                    !json.has("resources") && !json.has("catalogs")
                if (hasPluginLists || hasScriptScrapers) {
                    val repoName = json.optString("name", "External Repository")
                    val reason = if (hasPluginLists) {
                        "CloudStream repository added to the Extension Market."
                    } else {
                        "Nuvio repository added to the Extension Market."
                    }
                    return@withContext Result.success(
                        StremioManifestInfo(
                            id = json.optString("id", "external.repo"),
                            name = repoName,
                            description = reason,
                            version = json.optString("version", "1.0"),
                            baseUrl = normalized.substringBeforeLast('/'),
                            resources = emptyList(),
                            latencyMs = latency,
                            isUnsupportedRepo = true,
                            warningMessage = reason
                        )
                    )
                }

                val resources = parseResources(json.optJSONArray("resources"))
                val baseUrl = stripManifestSuffix(normalized)
                val resourceSummary = if (resources.isNotEmpty()) {
                    "Supports: ${resources.joinToString(", ")}"
                } else {
                    "Stremio HTTP+JSON add-on"
                }
                Result.success(
                    StremioManifestInfo(
                        id = json.optString("id", "custom.addon"),
                        name = json.optString("name", "Custom Stremio Add-on"),
                        description = json.optString("description", resourceSummary).ifBlank { resourceSummary },
                        version = json.optString("version", "1.0.0"),
                        baseUrl = baseUrl,
                        resources = resources,
                        latencyMs = latency
                    )
                )
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    fun stripManifestSuffix(manifestUrl: String): String {
        val clean = SmartLinkClassifier.sanitizeUrl(manifestUrl)
        val withoutQuery = clean.substringBefore("?")
        val idx = withoutQuery.lowercase().lastIndexOf("/manifest.json")
        return if (idx >= 0) withoutQuery.substring(0, idx) else withoutQuery.trimEnd('/')
    }

    fun buildEndpointUrl(manifestUrl: String, relativePath: String): String {
        val clean = SmartLinkClassifier.sanitizeUrl(manifestUrl)
        val querySuffix = clean.substringAfter("?", "").takeIf { it.isNotBlank() }?.let { "?$it" }.orEmpty()
        val base = stripManifestSuffix(clean)
        val path = relativePath.trimStart('/')
        return "$base/$path$querySuffix"
    }

    private fun parseResources(arr: JSONArray?): List<String> {
        if (arr == null) return emptyList()
        val out = mutableListOf<String>()
        for (i in 0 until arr.length()) {
            val item = arr.opt(i)
            when (item) {
                is String -> if (item.isNotBlank()) out.add(item)
                is JSONObject -> item.optString("name").takeIf { it.isNotBlank() }?.let { out.add(it) }
            }
        }
        return out.distinct()
    }

    suspend fun fetchCinemetaCatalog(
        type: String,
        catalogId: String = "top",
        extra: String? = null,
        mediaTypeOverride: MediaType? = null
    ): List<CanonicalMedia> = withContext(Dispatchers.IO) {
        val url = if (extra.isNullOrBlank()) {
            "$CINEMETA_BASE/catalog/$type/$catalogId.json"
        } else {
            "$CINEMETA_BASE/catalog/$type/$catalogId/$extra.json"
        }
        val root = getJson(url) ?: return@withContext emptyList()
        val metas = root.optJSONArray("metas") ?: return@withContext emptyList()
        val result = mutableListOf<CanonicalMedia>()
        val mappedType = mediaTypeOverride ?: if (type == "series") MediaType.SERIES else MediaType.MOVIE
        for (i in 0 until minOf(metas.length(), 22)) {
            val item = metas.optJSONObject(i) ?: continue
            parseMetaPreview(item, mappedType, "Cinemeta")?.let { result.add(it) }
        }
        result
    }

    suspend fun searchCinemeta(query: String): List<CanonicalMedia> = withContext(Dispatchers.IO) {
        if (query.isBlank()) return@withContext emptyList()
        val encoded = URLEncoder.encode(query.trim(), "UTF-8")
        val movies = fetchCinemetaCatalog("movie", "top", "search=$encoded", MediaType.MOVIE).take(10)
        val series = fetchCinemetaCatalog("series", "top", "search=$encoded", MediaType.SERIES).take(10)
        movies + series
    }

    /**
     * Fetches catalog items dynamically from any user-added Stremio HTTP+JSON add-on
     * by inspecting its /manifest.json `catalogs` array and querying up to 3 catalogs.
     */
    suspend fun fetchCatalogsFromAddon(
        addonName: String,
        manifestUrl: String
    ): List<CanonicalMedia> = withContext(Dispatchers.IO) {
        val sanitized = SmartLinkClassifier.sanitizeUrl(manifestUrl)
        val normalized = if (sanitized.endsWith(".json", ignoreCase = true)) sanitized
        else "${sanitized.trimEnd('/')}/manifest.json"
        val manifest = getJson(normalized) ?: return@withContext emptyList()
        val catalogs = manifest.optJSONArray("catalogs") ?: return@withContext emptyList()
        val baseUrl = stripManifestSuffix(normalized)
        val collected = mutableListOf<CanonicalMedia>()
        var fetchedCatalogs = 0
        for (i in 0 until catalogs.length()) {
            if (fetchedCatalogs >= 3) break
            val cat = catalogs.optJSONObject(i) ?: continue
            val type = cat.optString("type", "").trim()
            val catId = cat.optString("id", "").trim()
            if (type.isBlank() || catId.isBlank()) continue
            // Skip catalogs that strictly require a search extra
            val extras = cat.optJSONArray("extra")
            var requiresSearch = false
            if (extras != null) {
                for (j in 0 until extras.length()) {
                    val ex = extras.optJSONObject(j) ?: continue
                    if (ex.optBoolean("isRequired", false) && ex.optString("name").equals("search", true)) {
                        requiresSearch = true
                    }
                }
            }
            if (requiresSearch) continue
            val url = buildEndpointUrl(normalized, "catalog/$type/$catId.json")
            val root = getJson(url) ?: continue
            val metas = root.optJSONArray("metas") ?: continue
            val mappedType = when {
                type.equals("anime", true) -> MediaType.ANIME
                type.equals("series", true) || type.equals("tv", true) -> MediaType.SERIES
                else -> MediaType.MOVIE
            }
            for (m in 0 until minOf(metas.length(), 18)) {
                val item = metas.optJSONObject(m) ?: continue
                parseMetaPreview(item, mappedType, addonName)?.let { collected.add(it) }
            }
            fetchedCatalogs++
        }
        collected.distinctBy { it.id }
    }

    suspend fun searchAddonCatalogs(
        addonName: String,
        manifestUrl: String,
        query: String
    ): List<CanonicalMedia> = withContext(Dispatchers.IO) {
        val clean = query.trim()
        if (clean.isBlank()) return@withContext emptyList()
        val sanitized = SmartLinkClassifier.sanitizeUrl(manifestUrl)
        val normalized = if (sanitized.endsWith(".json", ignoreCase = true) || sanitized.contains("/manifest.json?", true)) sanitized
        else "${sanitized.trimEnd('/')}/manifest.json"
        val manifest = getJson(normalized) ?: return@withContext emptyList()
        val catalogs = manifest.optJSONArray("catalogs") ?: return@withContext emptyList()
        val encoded = URLEncoder.encode(clean, "UTF-8")
        val collected = mutableListOf<CanonicalMedia>()
        var searched = 0
        for (i in 0 until catalogs.length()) {
            if (searched >= 3) break
            val cat = catalogs.optJSONObject(i) ?: continue
            val type = cat.optString("type", "").trim()
            val catId = cat.optString("id", "").trim()
            if (type.isBlank() || catId.isBlank()) continue
            val extras = cat.optJSONArray("extra")
            val extraSupported = cat.optJSONArray("extraSupported")
            var supportsSearch = false
            if (extras != null) {
                for (j in 0 until extras.length()) {
                    if (extras.optJSONObject(j)?.optString("name").equals("search", true)) {
                        supportsSearch = true
                    }
                }
            }
            if (!supportsSearch && extraSupported != null) {
                for (j in 0 until extraSupported.length()) {
                    if (extraSupported.optString(j).equals("search", true)) supportsSearch = true
                }
            }
            if (!supportsSearch) continue
            val url = buildEndpointUrl(normalized, "catalog/$type/$catId/search=$encoded.json")
            val root = getJson(url) ?: continue
            val metas = root.optJSONArray("metas") ?: continue
            val mappedType = when {
                type.equals("anime", true) -> MediaType.ANIME
                type.equals("series", true) || type.equals("tv", true) -> MediaType.SERIES
                else -> MediaType.MOVIE
            }
            for (m in 0 until minOf(metas.length(), 15)) {
                val item = metas.optJSONObject(m) ?: continue
                parseMetaPreview(item, mappedType, addonName)?.let { collected.add(it) }
            }
            searched++
        }
        collected.distinctBy { it.id }
    }

    /**
     * Resolves both IMDb ID (`tt...`) and TMDB ID (`moviedb_id`) via Cinemeta so both Stremio
     * stream add-ons and Nuvio JS providers (`getStreams(tmdbId, ...)`) work for movies, series, and anime.
     */
    suspend fun resolveImdbAndTmdbIds(
        title: String,
        isSeries: Boolean,
        existingImdbId: String? = null
    ): Pair<String?, String?> = withContext(Dispatchers.IO) {
        val stremioType = if (isSeries) "series" else "movie"
        if (!existingImdbId.isNullOrBlank()) {
            val detail = fetchCinemetaDetail(stremioType, existingImdbId)
                ?: fetchCinemetaDetail(if (isSeries) "movie" else "series", existingImdbId)
            return@withContext existingImdbId to detail?.tmdbId
        }
        val cleanTitle = title.trim()
        if (cleanTitle.isBlank()) return@withContext null to null
        val encoded = URLEncoder.encode(cleanTitle, "UTF-8")
        val candidates = fetchCinemetaCatalog(stremioType, "top", "search=$encoded").ifEmpty {
            fetchCinemetaCatalog(if (isSeries) "movie" else "series", "top", "search=$encoded")
        }
        val best = candidates.firstOrNull { it.title.equals(cleanTitle, ignoreCase = true) }
            ?: candidates.firstOrNull()
            ?: return@withContext null to null
        val imdb = best.imdbId ?: return@withContext null to best.tmdbId
        val detail = fetchCinemetaDetail(if (best.type == MediaType.MOVIE) "movie" else "series", imdb)
        imdb to (detail?.tmdbId ?: best.tmdbId)
    }

    suspend fun fetchCinemetaDetail(type: String, imdbId: String): CanonicalMedia? =
        withContext(Dispatchers.IO) {
            val url = "$CINEMETA_BASE/meta/$type/$imdbId.json"
            val root = getJson(url) ?: return@withContext null
            val meta = root.optJSONObject("meta") ?: return@withContext null
            val mappedType = if (type == "series") MediaType.SERIES else MediaType.MOVIE
            val base = parseMetaPreview(meta, mappedType, "Cinemeta") ?: return@withContext null

            val videos = meta.optJSONArray("videos")
            val episodes = mutableListOf<EpisodeItem>()
            if (videos != null) {
                for (i in 0 until minOf(videos.length(), 120)) {
                    val v = videos.optJSONObject(i) ?: continue
                    val s = v.optInt("season", 1)
                    val ep = v.optInt("episode", i + 1)
                    if (s <= 0) continue
                    episodes.add(
                        EpisodeItem(
                            id = v.optString("id", "$imdbId:$s:$ep"),
                            seasonNumber = s,
                            episodeNumber = ep,
                            title = v.optString("name", v.optString("title", "Episode $ep")),
                            overview = v.optString("overview", ""),
                            thumbnailUrl = v.optString("thumbnail", base.backdropUrl),
                            released = v.optString("released", "").take(10)
                        )
                    )
                }
            }
            base.copy(
                episodes = episodes.sortedWith(compareBy({ it.seasonNumber }, { it.episodeNumber })),
                totalEpisodes = episodes.size
            )
        }

    /**
     * Resolves playable HTTP/HLS/MP4 streams from any Stremio HTTP+JSON add-on,
     * preserving percent-encoded auth/config paths and parsing behaviorHints.proxyHeaders.request.
     */
    suspend fun resolveStreamsFromAddon(
        addonName: String,
        manifestUrl: String,
        type: String,
        contentId: String
    ): List<StreamCandidate> = withContext(Dispatchers.IO) {
        val encodedId = URLEncoder.encode(contentId, "UTF-8").replace("%3A", ":")
        val url = buildEndpointUrl(manifestUrl, "stream/$type/$encodedId.json")
        val start = System.currentTimeMillis()
        val root = getJson(url) ?: return@withContext emptyList()
        val latency = (System.currentTimeMillis() - start).coerceAtLeast(1L)
        parseStreamsJson(root, addonName, latency)
    }

    fun parseStreamsJson(
        root: JSONObject,
        addonName: String,
        latencyMs: Long = 20L
    ): List<StreamCandidate> {
        val streams = root.optJSONArray("streams") ?: return emptyList()
        val results = mutableListOf<StreamCandidate>()
        for (i in 0 until minOf(streams.length(), 50)) {
            val s = streams.optJSONObject(i) ?: continue
            val rawDirect = s.optString("url", "").trim()
            val fallbackExternal = s.optString("externalUrl", "").trim().takeIf { ext ->
                (ext.startsWith("http://", true) || ext.startsWith("https://", true)) &&
                    (ext.contains(".m3u8", true) || ext.contains(".mp4", true) ||
                        ext.contains(".mkv", true) || ext.contains(".mpd", true) || ext.contains(".webm", true))
            }.orEmpty()
            val directUrl = rawDirect.ifBlank { fallbackExternal }
            if (directUrl.isBlank() || (!directUrl.startsWith("http://") && !directUrl.startsWith("https://"))) {
                continue
            }
            val rawName = s.optString("name", "").trim()
            val rawTitle = s.optString("title", s.optString("description", "")).trim()
            val displayTitle = listOf(rawName, rawTitle)
                .filter { it.isNotBlank() }
                .joinToString(" • ")
                .replace("\n", " • ")
                .ifBlank { "$addonName Stream ${i + 1}" }

            val detectedHeight = SmartStreamRanker.detectResolutionHeight(displayTitle, directUrl)
            val hasExplicitHeight = Regex("\\b(4320|2160|1440|1080|720|480|360|240)p?\\b", RegexOption.IGNORE_CASE)
                .containsMatchIn("$displayTitle $directUrl") ||
                Regex("(?<![a-z0-9])(8k|4k|uhd|fhd)(?![a-z0-9])", RegexOption.IGNORE_CASE)
                    .containsMatchIn(displayTitle)
            val quality = when {
                hasExplicitHeight && detectedHeight >= 4000 -> "8K UHD"
                hasExplicitHeight && detectedHeight >= 2160 -> "4K UHD"
                hasExplicitHeight && detectedHeight >= 1440 -> "1440p"
                hasExplicitHeight && detectedHeight >= 1080 -> "1080p"
                hasExplicitHeight && detectedHeight >= 720 -> "720p"
                hasExplicitHeight && detectedHeight >= 480 -> "480p"
                hasExplicitHeight && detectedHeight > 0 -> "${detectedHeight}p"
                directUrl.contains(".m3u8", true) || Regex("(?<![a-z0-9])hls(?![a-z0-9])", RegexOption.IGNORE_CASE).containsMatchIn(displayTitle) -> "HLS"
                directUrl.contains(".mpd", true) || Regex("(?<![a-z0-9])dash(?![a-z0-9])", RegexOption.IGNORE_CASE).containsMatchIn(displayTitle) -> "DASH"
                else -> "Unknown"
            }

            val headers = mutableMapOf<String, String>()
            val hints = s.optJSONObject("behaviorHints")
                ?.optJSONObject("proxyHeaders")
                ?.optJSONObject("request")
            if (hints != null) {
                val keys = hints.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val v = hints.optString(k)
                    if (v.isNotBlank()) headers[k] = v
                }
            }

            // Inline subtitle URL if supplied on stream object
            var inlineSubUrl: String? = null
            val inlineSubs = s.optJSONArray("subtitles")
            if (inlineSubs != null && inlineSubs.length() > 0) {
                inlineSubUrl = inlineSubs.optJSONObject(0)?.optString("url")?.takeIf {
                    it.startsWith("http://") || it.startsWith("https://")
                }
            }

            val detectedLang = when {
                displayTitle.contains("dual", true) || displayTitle.contains("multi", true) -> "Dual Audio"
                displayTitle.contains("hindi", true) || Regex("(?<![a-z])hin(?![a-z])", RegexOption.IGNORE_CASE).containsMatchIn(displayTitle) -> "Hindi"
                displayTitle.contains("tamil", true) -> "Tamil"
                displayTitle.contains("telugu", true) -> "Telugu"
                displayTitle.contains("japanese", true) || Regex("(?<![a-z])jpn(?![a-z])", RegexOption.IGNORE_CASE).containsMatchIn(displayTitle) -> "Japanese"
                displayTitle.contains("korean", true) || Regex("(?<![a-z])kor(?![a-z])", RegexOption.IGNORE_CASE).containsMatchIn(displayTitle) -> "Korean"
                displayTitle.contains("spanish", true) || displayTitle.contains("latino", true) -> "Spanish"
                displayTitle.contains("english", true) || Regex("(?<![a-z])eng(?![a-z])", RegexOption.IGNORE_CASE).containsMatchIn(displayTitle) -> "English"
                else -> "Unknown"
            }

            results.add(
                StreamCandidate(
                    id = "${addonName}_${i}_${directUrl.hashCode()}",
                    title = displayTitle,
                    streamUrl = directUrl,
                    sourceName = addonName,
                    quality = quality,
                    language = detectedLang,
                    subtitleUrl = inlineSubUrl,
                    headers = headers,
                    latencyMs = latencyMs,
                    isHealthy = false,
                    healthStatus = StreamHealthStatus.UNVERIFIED
                )
            )
        }
        return results
    }

    /**
     * Resolves external subtitles (e.g., OpenSubtitles v3) via the standard
     * Stremio HTTP+JSON /subtitles/{type}/{id}.json endpoint.
     */
    suspend fun resolveSubtitlesFromAddon(
        addonName: String,
        manifestUrl: String,
        type: String,
        contentId: String
    ): List<ExternalSubtitleTrack> = withContext(Dispatchers.IO) {
        val encodedId = URLEncoder.encode(contentId, "UTF-8").replace("%3A", ":")
        val url = buildEndpointUrl(manifestUrl, "subtitles/$type/$encodedId.json")
        val root = getJson(url) ?: return@withContext emptyList()
        parseSubtitlesJson(root, addonName)
    }

    fun parseSubtitlesJson(root: JSONObject, addonName: String): List<ExternalSubtitleTrack> {
        val subs = root.optJSONArray("subtitles") ?: return emptyList()
        val results = mutableListOf<ExternalSubtitleTrack>()
        for (i in 0 until minOf(subs.length(), 60)) {
            val s = subs.optJSONObject(i) ?: continue
            val subUrl = s.optString("url", "").trim()
            if (!subUrl.startsWith("http://") && !subUrl.startsWith("https://")) continue
            val lang = s.optString("lang", "en").ifBlank { "en" }
            val subId = s.optString("id", "${addonName}_sub_$i")
            val fileHint = s.optString("subtitleFileName", s.optString("name", "")).trim()
            val label = if (fileHint.isNotBlank()) {
                "${lang.uppercase()} • ${fileHint.take(36)}"
            } else {
                "${lang.uppercase()} • $addonName"
            }
            results.add(
                ExternalSubtitleTrack(
                    id = subId,
                    url = subUrl,
                    language = lang,
                    label = label,
                    sourceName = addonName
                )
            )
        }
        return results
            .sortedBy { subtitlePriorityRank(it.language) }
            .take(24)
    }

    private fun subtitlePriorityRank(lang: String): Int {
        val lower = lang.lowercase()
        return when {
            lower == "eng" || lower == "en" || lower.startsWith("en-") -> 0
            lower == "hin" || lower == "hi" -> 1
            lower == "spa" || lower == "es" -> 2
            lower == "jpn" || lower == "ja" -> 3
            lower == "kor" || lower == "ko" -> 4
            lower == "tam" || lower == "ta" || lower == "tel" || lower == "te" -> 5
            else -> 10
        }
    }

    suspend fun probeUrlHealth(
        url: String,
        headers: Map<String, String> = emptyMap(),
        expectMedia: Boolean = false
    ): Pair<Boolean, Long> = withContext(Dispatchers.IO) {
        val sanitized = SmartLinkClassifier.sanitizeUrl(url)
        val start = System.currentTimeMillis()
        val allowHttp = allowLegacyHttpProvider()
        val validation = SafeUrlValidator.validateRemoteUrl(sanitized, allowCleartextHttp = allowHttp)
        if (!validation.allowed) {
            return@withContext false to (System.currentTimeMillis() - start).coerceAtLeast(1L)
        }
        try {
            val customUa = headers.entries.firstOrNull { it.key.equals("User-Agent", ignoreCase = true) }?.value
            val reqBuilder = Request.Builder()
                .url(sanitized)
                .get()
                .header("Accept", if (expectMedia) "*/*" else "application/json, */*")
                .header("Range", "bytes=0-1023")
                .header("User-Agent", customUa?.ifBlank { null } ?: "CorinTv/1.0 (Android)")
            headers.forEach { (k, v) ->
                if (!k.equals("User-Agent", ignoreCase = true) && k.isNotBlank() && v.isNotBlank()) {
                    reqBuilder.header(k, v)
                }
            }
            SafeUrlValidator.executeWithValidatedRedirects(
                client = sandboxedHttp,
                initialRequest = reqBuilder.build(),
                allowCleartextHttp = allowHttp
            ).use { resp ->
                val contentType = resp.header("Content-Type").orEmpty().lowercase()
                val isHtmlErrorPage = expectMedia && (contentType.contains("text/html") || contentType.contains("application/xhtml"))
                val ok = !isHtmlErrorPage && (resp.code in 200..299 || resp.code == 416)
                ok to (System.currentTimeMillis() - start).coerceAtLeast(1L)
            }
        } catch (_: Exception) {
            false to (System.currentTimeMillis() - start).coerceAtLeast(1L)
        }
    }

    private fun parseMetaPreview(obj: JSONObject, type: MediaType, origin: String): CanonicalMedia? {
        val imdbId = obj.optString("id", "").ifBlank { return null }
        val name = obj.optString("name", "").ifBlank { return null }
        val poster = obj.optString("poster", "")
        val background = obj.optString("background", "").ifBlank { poster }
        val rating = obj.optString("imdbRating", "0").toDoubleOrNull() ?: 0.0
        val releaseInfo = obj.optString("releaseInfo", "").take(9)
        val genres = mutableListOf<String>()
        val gArr: JSONArray? = obj.optJSONArray("genres") ?: obj.optJSONArray("genre")
        if (gArr != null) {
            for (i in 0 until gArr.length()) {
                val g = gArr.optString(i)
                if (g.isNotBlank()) genres.add(g)
            }
        }
        val country = obj.optString("country", "")
        val resolvedType = if (
            type == MediaType.SERIES &&
            (country.contains("Korea", true) || country.contains("Japan", true) ||
                country.contains("China", true) || country.contains("Taiwan", true))
        ) {
            MediaType.DRAMA
        } else {
            type
        }
        val castList = parseCastMembers(obj)
        val tmdbRaw = obj.optString("moviedb_id", obj.optString("tmdb_id", "")).trim()
            .takeIf { it.isNotBlank() && it != "null" && it != "0" }
        return CanonicalMedia(
            id = "imdb_$imdbId",
            type = resolvedType,
            title = name,
            subtitle = country.ifBlank { resolvedType.label },
            overview = obj.optString("description", ""),
            posterUrl = poster,
            backdropUrl = background,
            year = releaseInfo,
            rating = rating,
            genres = genres,
            runtime = obj.optString("runtime", ""),
            imdbId = imdbId,
            tmdbId = tmdbRaw,
            sourceOrigin = origin,
            cast = castList,
            studioOrCountry = country
        )
    }

    fun parseCastMembers(obj: JSONObject): List<CastMember> {
        val result = mutableListOf<CastMember>()
        val creditsCast = obj.optJSONArray("credits_cast")
        if (creditsCast != null) {
            for (i in 0 until minOf(creditsCast.length(), 16)) {
                val c = creditsCast.optJSONObject(i) ?: continue
                val name = c.optString("name", "").trim()
                if (name.isBlank()) continue
                val rawPhoto = c.optString("profile_path", c.optString("photo", "")).trim()
                val photoUrl = when {
                    rawPhoto.startsWith("http://") || rawPhoto.startsWith("https://") -> rawPhoto
                    rawPhoto.startsWith("/") -> "https://image.tmdb.org/t/p/w185$rawPhoto"
                    else -> ""
                }
                result.add(
                    CastMember(
                        name = name,
                        photoUrl = photoUrl,
                        role = c.optString("character", "")
                    )
                )
            }
        }
        if (result.isEmpty()) {
            val simpleCast = obj.optJSONArray("cast")
            if (simpleCast != null) {
                for (i in 0 until minOf(simpleCast.length(), 14)) {
                    val name = simpleCast.optString(i, "").trim()
                    if (name.isNotBlank()) {
                        result.add(CastMember(name = name))
                    }
                }
            }
        }
        return result.distinctBy { it.name.lowercase() }
    }

    private fun getJson(url: String): JSONObject? {
        val allowHttp = allowLegacyHttpProvider()
        val validation = SafeUrlValidator.validateRemoteUrl(url, allowCleartextHttp = allowHttp)
        if (!validation.allowed) {
            Log.w("StremioAddonClient", "Blocked URL ${SafeUrlValidator.redactUrlForLogging(url)}: ${validation.reason}")
            return null
        }
        return try {
            val req = Request.Builder()
                .url(url)
                .header("Accept", "application/json")
                .header("User-Agent", "CorinTv/1.0 (Android)")
                .build()
            SafeUrlValidator.executeWithValidatedRedirects(
                client = sandboxedHttp,
                initialRequest = req,
                allowCleartextHttp = allowHttp
            ).use { resp ->
                if (!resp.isSuccessful) return null
                val body = SafeUrlValidator.readBoundedText(resp.body, maxBytes = 4L * 1024L * 1024L)
                if (body.isBlank()) return null
                JSONObject(body)
            }
        } catch (e: Exception) {
            Log.w("StremioAddonClient", "Request failed for ${SafeUrlValidator.redactUrlForLogging(url)}: ${e.message}")
            null
        }
    }
}
