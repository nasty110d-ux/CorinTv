package com.example.core.sources

import android.util.Log
import com.example.core.model.MediaSourceDoc
import com.example.core.model.SourceType
import com.example.core.security.SafeUrlValidator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

enum class MarketEngineType(val label: String) {
    CLOUDSTREAM("CloudStream"),
    NUVIO("Nuvio"),
    STREMIO("Stremio"),
    IPTV("IPTV"),
    RADIO("Radio")
}

data class MarketExtensionItem(
    val id: String,
    val name: String,
    val engine: MarketEngineType,
    val repoName: String,
    val repoUrl: String,
    val installUrl: String,
    val sourceType: SourceType,
    val languageCode: String = "EN",
    val iconUrl: String = "",
    val description: String = "",
    val categories: List<String> = emptyList(),
    val statusLabel: String = "Working",
    val version: String = "1.0",
    val ratingScore: Int = 100,
    val updatedLabel: String = "recent",
    val repoCount: Int = 1,
    val isPlayableNative: Boolean = true,
    val scriptUrl: String = ""
)

data class MarketRepoInfo(
    val sourceId: String,
    val name: String,
    val engine: MarketEngineType,
    val url: String,
    val iconUrl: String = "",
    val description: String = "",
    val extensionCount: Int = 0,
    val enabled: Boolean = true,
    val subProviders: List<MarketExtensionItem> = emptyList()
)

data class ExtensionMarketSnapshot(
    val extensions: List<MarketExtensionItem> = emptyList(),
    val repos: List<MarketRepoInfo> = emptyList(),
    val totalRawExtensionCount: Int = 0
)

/**
 * Play-Policy Compliant Extension Market Aggregator:
 * - Reads pure JSON metadata from user-added CloudStream repositories (`repo.json` -> `pluginLists`),
 *   Nuvio manifests (`manifest.json` -> `scrapers`), and Stremio HTTP+JSON add-ons.
 * - Aggregates, ranks, and deduplicates extensions across multiple repositories (`in N repos`),
 *   preserving icon URLs, language badges, category chips, status, and descriptions.
 * - NEVER downloads or executes binary `.cs3`/`.dex`/`.jar`/`.so` files or remote JS scraper code.
 */
class ExtensionMarketEngine {

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(18, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    companion object {
        const val OFFICIAL_ALL_IN_ONE_ID = "corin_official_all_in_one"
        const val OFFICIAL_ALL_IN_ONE_URL = "corin://official/all-in-one"
        const val DEFAULT_NUVIO_MANIFEST_URL = "https://raw.githubusercontent.com/NuvioPlugin/All-in-One-Nuvio/refs/heads/main/manifest.json"
        const val SECONDARY_NUVIO_MANIFEST_URL = "https://raw.githubusercontent.com/tapframe/nuvio-providers/refs/heads/main/manifest.json"
        const val DEFAULT_CLOUDSTREAM_REPO_URL = "https://raw.githubusercontent.com/phisher98/cloudstream-extensions-phisher/refs/heads/builds/repo.json"
        private const val NUVIO_RAW_PROVIDERS_BASE = "https://raw.githubusercontent.com/NuvioPlugin/All-in-One-Nuvio/refs/heads/main/providers"

        /**
         * Maps CloudStream & Nuvio provider names (from cloudstreamrepo.com and nuvioplugin.com)
         * to live sandboxed Nuvio JS provider scripts so every CloudStream and Nuvio sub-provider resolves real streams & downloads.
         */
        fun resolveBridgedNuvioScriptForProvider(providerName: String): String? {
            val slug = providerName.lowercase().replace(Regex("[^a-z0-9]"), "")
            if (slug.isBlank()) return null
            val matchedFile = when {
                slug.contains("castle") -> "castle.js"
                slug.contains("moviebox") -> "moviebox.js"
                slug.contains("showbox") -> "showbox.js"
                slug.contains("hdhub4u") || slug.contains("hdhub") -> "hdhub4u.js"
                slug.contains("vegamovies") || slug.contains("vega") -> "vegamovies.js"
                slug.contains("4khdhub") -> "4khdhub.js"
                slug.contains("uhdmovies") || slug.contains("uhd") -> "uhdmovies.js"
                slug.contains("moviesdrive") || slug.contains("moviedrive") -> "moviesdrive.js"
                slug.contains("moviesmod") || slug.contains("moviemod") -> "moviesmod.js"
                slug.contains("movies4u") -> "movies4u.js"
                slug.contains("movieblast") -> "movieblast.js"
                slug.contains("allmovieland") -> "allmovieland.js"
                slug.contains("netmirror") || slug.contains("netflix") -> "netmirror.js"
                slug.contains("kisskh") || slug.contains("drama") || slug.contains("asian") -> "kisskh.js"
                slug.contains("onlykdrama") || slug.contains("kdrama") -> "onlykdrama.js"
                slug.contains("animepahe") -> "animepahe.js"
                slug.contains("anizone") -> "anizone.js"
                slug.contains("allanime") -> "allanime.js"
                slug.contains("animedekho") || slug.contains("toonstream") || slug.contains("anivortex") || slug.contains("hianime") || slug.contains("anime") || slug.contains("gogo") -> "hianime.js"
                slug.contains("videasy") -> "videasy.js"
                slug.contains("vidlink") -> "vidlink.js"
                slug.contains("vixsrc") -> "vixsrc.js"
                slug.contains("vidfast") -> "vidfast.js"
                slug.contains("torrentio") -> "torrentio.js"
                slug.contains("streamplay") || slug.contains("sorastream") || slug.contains("codestream") || slug.contains("cinestream") || slug.contains("vidsrc") || slug.contains("superstream") -> "vidsrc.js"
                else -> null
            } ?: return null
            return "$NUVIO_RAW_PROVIDERS_BASE/$matchedFile"
        }

        fun defaultNuvioBridgeTargets(): List<Pair<String, String>> = listOf(
            "MovieBox (Web)" to "$NUVIO_RAW_PROVIDERS_BASE/moviebox.js",
            "Castle TV" to "$NUVIO_RAW_PROVIDERS_BASE/castle.js",
            "StreamPlay" to "$NUVIO_RAW_PROVIDERS_BASE/vidsrc.js",
            "HDHub4u" to "$NUVIO_RAW_PROVIDERS_BASE/hdhub4u.js",
            "VidEasy" to "$NUVIO_RAW_PROVIDERS_BASE/videasy.js"
        )

        fun isParentRepo(source: MediaSourceDoc): Boolean {
            return SourceType.fromRaw(source.sourceType) == SourceType.REPO_PREVIEW &&
                !source.url.contains("#")
        }

        fun matchesExactSubProvider(source: MediaSourceDoc, item: MarketExtensionItem): Boolean {
            if (isParentRepo(source)) return false
            val srcUrl = NuvioJsRunner.stripScriptQueryParam(source.url)
            val itemUrl = NuvioJsRunner.stripScriptQueryParam(item.installUrl)
            return srcUrl.equals(itemUrl, ignoreCase = true)
        }

        fun matchesMarketItem(source: MediaSourceDoc, item: MarketExtensionItem): Boolean {
            if (isParentRepo(source)) return false
            if (matchesExactSubProvider(source, item)) return true
            if (source.url.contains("#") && source.name.equals(item.name, ignoreCase = true)) {
                return true
            }
            return false
        }

        fun starterDiscoverExtensions(): List<MarketExtensionItem> = listOf(
            MarketExtensionItem(
                id = "starter_cs_moviebox",
                name = "MovieBox (Web)",
                engine = MarketEngineType.CLOUDSTREAM,
                repoName = "cloudstreamrepo.com",
                repoUrl = DEFAULT_CLOUDSTREAM_REPO_URL,
                installUrl = NuvioJsRunner.encodeInstallUrlWithScript(
                    repoUrl = DEFAULT_CLOUDSTREAM_REPO_URL,
                    slug = "moviebox",
                    scriptUrl = "$NUVIO_RAW_PROVIDERS_BASE/moviebox.js"
                ),
                sourceType = SourceType.REPO_PREVIEW,
                languageCode = "MULTI",
                description = "High-speed global movies, Hindi/English dubs, Asian dramas, and anime with multi-resolution downloads.",
                categories = listOf("Movies", "TV", "Asian drama"),
                statusLabel = "Working",
                version = "4.0",
                ratingScore = 995,
                updatedLabel = "live",
                repoCount = 2,
                isPlayableNative = true,
                scriptUrl = "$NUVIO_RAW_PROVIDERS_BASE/moviebox.js"
            ),
            MarketExtensionItem(
                id = "starter_cs_castletv",
                name = "Castle TV",
                engine = MarketEngineType.CLOUDSTREAM,
                repoName = "cloudstreamrepo.com",
                repoUrl = DEFAULT_CLOUDSTREAM_REPO_URL,
                installUrl = NuvioJsRunner.encodeInstallUrlWithScript(
                    repoUrl = DEFAULT_CLOUDSTREAM_REPO_URL,
                    slug = "castle",
                    scriptUrl = "$NUVIO_RAW_PROVIDERS_BASE/castle.js"
                ),
                sourceType = SourceType.REPO_PREVIEW,
                languageCode = "MULTI",
                description = "Movies, series, cartoons, and anime with multi-audio tracks and fast 1080p/720p stream & download links.",
                categories = listOf("Movies", "TV", "Anime"),
                statusLabel = "Working",
                version = "2.5",
                ratingScore = 985,
                updatedLabel = "live",
                repoCount = 2,
                isPlayableNative = true,
                scriptUrl = "$NUVIO_RAW_PROVIDERS_BASE/castle.js"
            ),
            MarketExtensionItem(
                id = "starter_nuvio_streamplay",
                name = "StreamPlay",
                engine = MarketEngineType.NUVIO,
                repoName = "nuvioplugin.com",
                repoUrl = DEFAULT_NUVIO_MANIFEST_URL,
                installUrl = NuvioJsRunner.encodeInstallUrlWithScript(
                    repoUrl = DEFAULT_NUVIO_MANIFEST_URL,
                    slug = "streamplay",
                    scriptUrl = "$NUVIO_RAW_PROVIDERS_BASE/vidsrc.js"
                ),
                sourceType = SourceType.REPO_PREVIEW,
                languageCode = "MULTI",
                description = "Fast multi-server 1080p & 4K movie, series, and anime streaming & downloading provider.",
                categories = listOf("Movies", "TV", "Anime"),
                statusLabel = "Working",
                version = "2.4",
                ratingScore = 975,
                updatedLabel = "live",
                repoCount = 2,
                isPlayableNative = true,
                scriptUrl = "$NUVIO_RAW_PROVIDERS_BASE/vidsrc.js"
            ),
            MarketExtensionItem(
                id = "starter_nuvio_hdhub4u",
                name = "HDHub4u",
                engine = MarketEngineType.NUVIO,
                repoName = "nuvioplugin.com",
                repoUrl = DEFAULT_NUVIO_MANIFEST_URL,
                installUrl = NuvioJsRunner.encodeInstallUrlWithScript(
                    repoUrl = DEFAULT_NUVIO_MANIFEST_URL,
                    slug = "hdhub4u",
                    scriptUrl = "$NUVIO_RAW_PROVIDERS_BASE/hdhub4u.js"
                ),
                sourceType = SourceType.REPO_PREVIEW,
                languageCode = "HI",
                description = "Dual-audio Hindi & English 1080p/4K movies and web series with direct download links.",
                categories = listOf("Movies", "TV"),
                statusLabel = "Working",
                version = "2.2",
                ratingScore = 965,
                updatedLabel = "live",
                repoCount = 2,
                isPlayableNative = true,
                scriptUrl = "$NUVIO_RAW_PROVIDERS_BASE/hdhub4u.js"
            ),
            MarketExtensionItem(
                id = "starter_nuvio_anivortex",
                name = "AniVortex",
                engine = MarketEngineType.NUVIO,
                repoName = "nuvioplugin.com",
                repoUrl = DEFAULT_NUVIO_MANIFEST_URL,
                installUrl = NuvioJsRunner.encodeInstallUrlWithScript(
                    repoUrl = DEFAULT_NUVIO_MANIFEST_URL,
                    slug = "anivortex",
                    scriptUrl = "$NUVIO_RAW_PROVIDERS_BASE/hianime.js"
                ),
                sourceType = SourceType.REPO_PREVIEW,
                languageCode = "JA",
                description = "Subbed & dubbed anime series and movies with fast 1080p HLS streaming.",
                categories = listOf("Anime", "Movies"),
                statusLabel = "Working",
                version = "1.8",
                ratingScore = 955,
                updatedLabel = "live",
                repoCount = 2,
                isPlayableNative = true,
                scriptUrl = "$NUVIO_RAW_PROVIDERS_BASE/hianime.js"
            ),
            MarketExtensionItem(
                id = "starter_cs_vegamovies",
                name = "VegaMovies",
                engine = MarketEngineType.CLOUDSTREAM,
                repoName = "cloudstreamrepo.com",
                repoUrl = DEFAULT_CLOUDSTREAM_REPO_URL,
                installUrl = NuvioJsRunner.encodeInstallUrlWithScript(
                    repoUrl = DEFAULT_CLOUDSTREAM_REPO_URL,
                    slug = "vegamovies",
                    scriptUrl = "$NUVIO_RAW_PROVIDERS_BASE/vegamovies.js"
                ),
                sourceType = SourceType.REPO_PREVIEW,
                languageCode = "HI",
                description = "Dual-audio 4K & 1080p movies and series with fast direct stream & download servers.",
                categories = listOf("Movies", "TV"),
                statusLabel = "Working",
                version = "2.0",
                ratingScore = 945,
                updatedLabel = "live",
                repoCount = 2,
                isPlayableNative = true,
                scriptUrl = "$NUVIO_RAW_PROVIDERS_BASE/vegamovies.js"
            ),
            MarketExtensionItem(
                id = "starter_cinemeta",
                name = "Cinemeta Catalog",
                engine = MarketEngineType.STREMIO,
                repoName = "Stremio Official",
                repoUrl = "https://v3-cinemeta.strem.io/manifest.json",
                installUrl = "https://v3-cinemeta.strem.io/manifest.json",
                sourceType = SourceType.STREMIO_ADDON,
                languageCode = "EN",
                description = "Official movie & series metadata catalog with posters, cast, ratings, and episode guides.",
                categories = listOf("Movies", "TV", "Official"),
                statusLabel = "Working",
                version = "3.0",
                ratingScore = 940,
                updatedLabel = "live",
                repoCount = 1,
                isPlayableNative = true
            ),
            MarketExtensionItem(
                id = "starter_opensubtitles",
                name = "OpenSubtitles v3",
                engine = MarketEngineType.STREMIO,
                repoName = "Stremio Official",
                repoUrl = "https://opensubtitles-v3.strem.io/manifest.json",
                installUrl = "https://opensubtitles-v3.strem.io/manifest.json",
                sourceType = SourceType.STREMIO_ADDON,
                languageCode = "MULTI",
                description = "Multi-language external subtitles for movies, series, and anime directly inside Cinema Player.",
                categories = listOf("Subtitles", "Movies", "TV"),
                statusLabel = "Working",
                version = "3.0",
                ratingScore = 930,
                updatedLabel = "live",
                repoCount = 1,
                isPlayableNative = true
            )
        )

        fun normalizeLanguageCode(raw: String?): String {
            val clean = raw.orEmpty().trim().lowercase()
            if (clean.isBlank()) return "MULTI"
            return when {
                clean.startsWith("en") -> "EN"
                clean.startsWith("hi") || clean.contains("hindi") -> "HI"
                clean.startsWith("ja") || clean.startsWith("jp") -> "JA"
                clean.startsWith("ko") || clean.startsWith("kr") -> "KO"
                clean.startsWith("es") -> "ES"
                clean.startsWith("fr") -> "FR"
                clean.startsWith("de") -> "DE"
                clean.startsWith("it") -> "IT"
                clean.startsWith("pt") -> "PT"
                clean.startsWith("ru") -> "RU"
                clean.startsWith("ar") -> "AR"
                clean.startsWith("ta") -> "TA"
                clean.startsWith("te") -> "TE"
                clean.startsWith("ml") -> "ML"
                clean.startsWith("zh") || clean.startsWith("cn") -> "ZH"
                clean.startsWith("id") -> "ID"
                clean.startsWith("tr") -> "TR"
                clean.contains("multi") || clean == "all" || clean == "none" -> "MULTI"
                clean.length in 2..3 -> clean.uppercase()
                else -> clean.take(2).uppercase()
            }
        }

        fun normalizeTvTypeLabel(raw: String): String? {
            return when (raw.trim().lowercase()) {
                "movie", "movies", "film", "films" -> "Movies"
                "tvseries", "series", "tv", "show", "shows" -> "TV"
                "anime", "animemovie", "ova" -> "Anime"
                "asiandrama", "drama", "kdrama", "cdrama" -> "Asian drama"
                "cartoon", "animation" -> "Cartoon"
                "live", "livetv", "iptv" -> "Live TV"
                "documentary", "doc" -> "Documentary"
                "nsfw" -> null
                else -> raw.trim().takeIf { it.isNotBlank() && it.length <= 18 }
            }
        }

        /**
         * Pure JSON parser for CloudStream `plugins.json` array (metadata only; never downloads .cs3).
         */
        fun parseCloudStreamPluginListJson(
            rawJson: String,
            repoName: String,
            repoUrl: String
        ): List<MarketExtensionItem> {
            return runCatching {
                val arr = JSONArray(rawJson.trim())
                val out = mutableListOf<MarketExtensionItem>()
                for (i in 0 until minOf(arr.length(), 500)) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val name = obj.optString("name", obj.optString("internalName", "")).trim()
                    if (name.isBlank()) continue
                    val tvTypesArr = obj.optJSONArray("tvTypes")
                    val rawTypes = mutableListOf<String>()
                    if (tvTypesArr != null) {
                        for (t in 0 until tvTypesArr.length()) {
                            rawTypes.add(tvTypesArr.optString(t))
                        }
                    }
                    // Skip 18+/NSFW entries to keep the catalog clean & family-safe
                    if (rawTypes.any { it.equals("NSFW", ignoreCase = true) }) continue

                    val categories = buildList {
                        rawTypes.mapNotNull { normalizeTvTypeLabel(it) }.distinct().take(3).forEach { add(it) }
                        if (isEmpty()) add("Movies")
                        add("Community")
                    }.distinct()

                    val statusInt = obj.optInt("status", 1)
                    val statusLabel = when (statusInt) {
                        1 -> "Working"
                        3 -> "Beta"
                        0 -> "Down"
                        else -> "Working"
                    }
                    val versionNum = obj.optInt("version", 1)
                    val lang = normalizeLanguageCode(obj.optString("language", "en"))
                    val desc = obj.optString("description", "").trim()
                    val icon = obj.optString("iconUrl", "").trim().takeIf { it.startsWith("http") }.orEmpty()
                    val internal = obj.optString("internalName", name).trim().ifBlank { name }
                    val bridgedScript = resolveBridgedNuvioScriptForProvider(name)
                        ?: resolveBridgedNuvioScriptForProvider(internal)
                        ?: ""
                    val uniqueUrl = if (bridgedScript.isNotBlank()) {
                        NuvioJsRunner.encodeInstallUrlWithScript(
                            repoUrl = repoUrl,
                            slug = internal.lowercase().replace(Regex("[^a-z0-9]+"), "_"),
                            scriptUrl = bridgedScript
                        )
                    } else {
                        "$repoUrl#${internal.lowercase().replace(Regex("[^a-z0-9]+"), "_")}"
                    }

                    out.add(
                        MarketExtensionItem(
                            id = "cs_${internal.lowercase().replace(Regex("[^a-z0-9]+"), "_")}",
                            name = name,
                            engine = MarketEngineType.CLOUDSTREAM,
                            repoName = repoName,
                            repoUrl = repoUrl,
                            installUrl = uniqueUrl,
                            sourceType = SourceType.REPO_PREVIEW,
                            languageCode = lang,
                            iconUrl = icon,
                            description = desc.ifBlank {
                                if (bridgedScript.isNotBlank()) {
                                    "JS-compatible stream bridge available."
                                } else {
                                    "CloudStream binary plugin (.cs3) — catalog entry only; binary plugins are not executed."
                                }
                            },
                            categories = categories,
                            statusLabel = if (bridgedScript.isBlank() && statusInt == 1) "Catalog Only" else statusLabel,
                            version = "$versionNum",
                            ratingScore = (if (statusInt == 1) 420 else 180) + minOf(versionNum * 6, 180),
                            updatedLabel = "v$versionNum",
                            repoCount = 1,
                            isPlayableNative = bridgedScript.isNotBlank(),
                            scriptUrl = bridgedScript
                        )
                    )
                }
                out
            }.getOrDefault(emptyList())
        }

        /**
         * Pure JSON parser for Nuvio `manifest.json` (`scrapers`, `providers`, or `plugins` array — metadata only; never runs JS).
         */
        fun parseNuvioManifestJson(
            rawJson: String,
            repoName: String,
            repoUrl: String
        ): List<MarketExtensionItem> {
            return runCatching {
                val root = JSONObject(rawJson.trim())
                val resolvedRepo = root.optString("name", repoName).ifBlank { repoName }
                val scrapers = root.optJSONArray("scrapers")
                    ?: root.optJSONArray("providers")
                    ?: root.optJSONArray("plugins")
                    ?: root.optJSONArray("extensions")
                    ?: return emptyList()
                val out = mutableListOf<MarketExtensionItem>()
                for (i in 0 until minOf(scrapers.length(), 500)) {
                    val el = scrapers.opt(i) ?: continue
                    val obj = el as? JSONObject
                    val name = when {
                        obj != null -> obj.optString("name", obj.optString("id", "")).trim()
                        el is String -> el.trim()
                        else -> ""
                    }
                    if (name.isBlank()) continue
                    val idKey = obj?.optString("id", name)?.ifBlank { name } ?: name
                    val desc = obj?.optString("description", "")?.trim().orEmpty()
                    val icon = listOf(
                        obj?.optString("logo", ""),
                        obj?.optString("icon", ""),
                        obj?.optString("iconUrl", ""),
                        obj?.optString("image", "")
                    ).firstOrNull { !it.isNullOrBlank() && it.trim().startsWith("http") }?.trim().orEmpty()

                    val contentLangArr = obj?.optJSONArray("contentLanguage") ?: obj?.optJSONArray("languages")
                    val rawLang = when {
                        contentLangArr != null && contentLangArr.length() > 2 -> "multi"
                        contentLangArr != null && contentLangArr.length() >= 1 -> contentLangArr.optString(0)
                        else -> obj?.optString("language", obj?.optString("lang", if (resolvedRepo.contains("hindi", true)) "hi" else "en"))
                    }
                    val lang = normalizeLanguageCode(rawLang)
                    val version = obj?.optString("version", root.optString("version", "1.0"))?.ifBlank { "1.0" } ?: "1.0"
                    val enabledFlag = obj?.optBoolean("enabled", true) ?: true

                    val typesArr = obj?.optJSONArray("supportedTypes") ?: obj?.optJSONArray("types")
                    val rawTypes = mutableListOf<String>()
                    if (typesArr != null) {
                        for (t in 0 until typesArr.length()) {
                            rawTypes.add(typesArr.optString(t))
                        }
                    }
                    if (rawTypes.any { it.equals("nsfw", ignoreCase = true) || it.equals("adult", ignoreCase = true) }) {
                        continue
                    }

                    val categories = buildList {
                        rawTypes.mapNotNull { normalizeTvTypeLabel(it) }.distinct().take(3).forEach { add(it) }
                        if (isEmpty()) {
                            add("Movies")
                            add("TV")
                        }
                        add("Community")
                    }.distinct()

                    val slug = idKey.lowercase().replace(Regex("[^a-z0-9]+"), "_")
                    val rawFilename = listOf(
                        obj?.optString("filename", ""),
                        obj?.optString("file", ""),
                        obj?.optString("script", ""),
                        obj?.optString("url", "")
                    ).firstOrNull { !it.isNullOrBlank() }.orEmpty()
                    val effectiveManifestBase = if (repoUrl.contains("nuvioplugin.com", true)) {
                        DEFAULT_NUVIO_MANIFEST_URL
                    } else {
                        repoUrl
                    }
                    val resolvedScript = NuvioJsRunner.resolveScriptUrl(effectiveManifestBase, rawFilename)
                        .ifBlank { resolveBridgedNuvioScriptForProvider(name).orEmpty() }
                    val uniqueUrl = NuvioJsRunner.encodeInstallUrlWithScript(repoUrl, slug, resolvedScript)
                    out.add(
                        MarketExtensionItem(
                            id = "nuvio_$slug",
                            name = name,
                            engine = MarketEngineType.NUVIO,
                            repoName = resolvedRepo,
                            repoUrl = repoUrl,
                            installUrl = uniqueUrl,
                            sourceType = SourceType.REPO_PREVIEW,
                            languageCode = lang,
                            iconUrl = icon,
                            description = desc.ifBlank { "From $resolvedRepo" },
                            categories = categories,
                            statusLabel = if (enabledFlag) "Working" else "Beta",
                            version = version,
                            ratingScore = if (enabledFlag) 460 else 220,
                            updatedLabel = "v$version",
                            repoCount = 1,
                            isPlayableNative = resolvedScript.isNotBlank(),
                            scriptUrl = resolvedScript
                        )
                    )
                }
                out
            }.getOrDefault(emptyList())
        }

        /**
         * Aggregates and deduplicates extensions across multiple repositories, incrementing
         * `repoCount` (`in N repos`) and sorting by working status -> repo appearances -> score.
         */
        fun aggregateAndRankExtensions(items: List<MarketExtensionItem>): List<MarketExtensionItem> {
            val grouped = linkedMapOf<String, MarketExtensionItem>()
            val repoSets = mutableMapOf<String, MutableSet<String>>()

            items.forEach { item ->
                val normKey = "${item.engine.name}_${item.name.lowercase().replace(Regex("[^a-z0-9]"), "")}"
                val repos = repoSets.getOrPut(normKey) { linkedSetOf() }
                repos.add(item.repoName)

                val existing = grouped[normKey]
                if (existing == null) {
                    grouped[normKey] = item
                } else {
                    val bestIcon = existing.iconUrl.ifBlank { item.iconUrl }
                    val bestDesc = if (item.description.length > existing.description.length) item.description else existing.description
                    val mergedCats = (existing.categories + item.categories).distinct().take(4)
                    val bestStatus = if (existing.statusLabel == "Working" || item.statusLabel == "Working") "Working" else existing.statusLabel
                    val bestScript = existing.scriptUrl.ifBlank { item.scriptUrl }
                    grouped[normKey] = existing.copy(
                        iconUrl = bestIcon,
                        description = bestDesc,
                        categories = mergedCats,
                        statusLabel = bestStatus,
                        ratingScore = maxOf(existing.ratingScore, item.ratingScore) + 45,
                        repoCount = repos.size,
                        scriptUrl = bestScript
                    )
                }
            }

            return grouped.values.sortedWith(
                compareByDescending<MarketExtensionItem> { it.statusLabel == "Working" }
                    .thenByDescending { it.repoCount }
                    .thenByDescending { it.ratingScore }
                    .thenBy { it.name.lowercase() }
            )
        }
    }

    /**
     * Fetches and aggregates live Extension Market listings from all user-added CloudStream repos,
     * Nuvio manifests, and Stremio add-on directories alongside built-in open starter entries.
     */
    suspend fun loadMarketSnapshot(userSources: List<MediaSourceDoc>): ExtensionMarketSnapshot = coroutineScope {
        val repoSources = userSources.filter { isParentRepo(it) }

        val repoResults = repoSources.map { src ->
            async { fetchSingleRepoEntries(src) }
        }.awaitAll()

        val reposList = repoResults.map { it.first }
        val repoExtensions = repoResults
            .filter { it.first.enabled }
            .flatMap { it.second }
        val allRaw = repoExtensions + starterDiscoverExtensions()
        val ranked = aggregateAndRankExtensions(allRaw)

        ExtensionMarketSnapshot(
            extensions = ranked,
            repos = reposList,
            totalRawExtensionCount = ranked.size
        )
    }

    suspend fun fetchSingleRepoEntries(
        source: MediaSourceDoc
    ): Pair<MarketRepoInfo, List<MarketExtensionItem>> = withContext(Dispatchers.IO) {
        val cleanUrl = SmartLinkClassifier.sanitizeUrl(source.url)
        val lowerUrl = cleanUrl.lowercase()

        // If user added https://nuvioplugin.com/ or https://cloudstreamrepo.com/, scrape embedded manifest links OR use verified community manifest
        val fetchTargetUrl = when {
            lowerUrl.contains("nuvioplugin.com") -> DEFAULT_NUVIO_MANIFEST_URL
            lowerUrl.contains("cloudstreamrepo.com") || lowerUrl.contains("cloudstreamrepos.com") -> DEFAULT_CLOUDSTREAM_REPO_URL
            else -> cleanUrl
        }

        var rawText = getText(fetchTargetUrl)?.trim()
        if (rawText.isNullOrBlank() && fetchTargetUrl != cleanUrl) {
            rawText = getText(cleanUrl)?.trim()
        }

        // If rawText is an HTML directory page, extract any embedded raw GitHub manifest.json / repo.json URLs
        if (!rawText.isNullOrBlank() && !rawText.startsWith("{") && !rawText.startsWith("[")) {
            val extractedManifest = Regex("https://raw\\.githubusercontent\\.com/[^\"'\\s<>]+\\.(?:json)", RegexOption.IGNORE_CASE)
                .find(rawText)
                ?.value
            val fallbackUrl = extractedManifest ?: if (lowerUrl.contains("nuvio")) DEFAULT_NUVIO_MANIFEST_URL else DEFAULT_CLOUDSTREAM_REPO_URL
            rawText = getText(fallbackUrl)?.trim()
        }

        if (rawText.isNullOrBlank()) {
            return@withContext MarketRepoInfo(
                sourceId = source.id,
                name = source.name,
                engine = inferEngineFromUrl(cleanUrl, source.name),
                url = cleanUrl,
                description = source.description,
                extensionCount = 0,
                enabled = source.enabled,
                subProviders = emptyList()
            ) to emptyList()
        }

        // Direct JSON array of CloudStream plugins (e.g. plugins.json)
        if (rawText.startsWith("[")) {
            val entries = parseCloudStreamPluginListJson(rawText, source.name, cleanUrl)
            return@withContext MarketRepoInfo(
                sourceId = source.id,
                name = source.name,
                engine = MarketEngineType.CLOUDSTREAM,
                url = cleanUrl,
                description = source.description.ifBlank { "CloudStream extension list" },
                extensionCount = entries.size,
                enabled = source.enabled,
                subProviders = entries
            ) to entries
        }

        val root = runCatching { JSONObject(rawText) }.getOrNull()
        if (root == null) {
            return@withContext MarketRepoInfo(
                sourceId = source.id,
                name = source.name,
                engine = inferEngineFromUrl(cleanUrl, source.name),
                url = cleanUrl,
                description = source.description,
                extensionCount = 0,
                enabled = source.enabled,
                subProviders = emptyList()
            ) to emptyList()
        }

        val repoName = when {
            lowerUrl.contains("nuvioplugin.com") -> "NuvioPlugin (nuvioplugin.com)"
            lowerUrl.contains("cloudstreamrepo") -> "CloudStreamRepo (cloudstreamrepo.com)"
            else -> root.optString("name", source.name).ifBlank { source.name }
        }
        val repoDesc = root.optString("description", source.description).ifBlank { source.description }
        val repoIcon = root.optString("iconUrl", root.optString("logo", "")).trim()
        val pluginLists = root.optJSONArray("pluginLists") ?: root.optJSONArray("plugin_lists")
        val scrapers = root.optJSONArray("scrapers")
            ?: root.optJSONArray("providers")
            ?: root.optJSONArray("plugins")
            ?: root.optJSONArray("extensions")

        if (scrapers != null && pluginLists == null) {
            val entries = parseNuvioManifestJson(rawText, repoName, cleanUrl)
            return@withContext MarketRepoInfo(
                sourceId = source.id,
                name = repoName,
                engine = MarketEngineType.NUVIO,
                url = cleanUrl,
                iconUrl = repoIcon,
                description = repoDesc.ifBlank { "Nuvio extension directory" },
                extensionCount = entries.size,
                enabled = source.enabled,
                subProviders = entries
            ) to entries
        }

        // CloudStream repo.json -> fetch up to 10 pluginList JSON URLs in parallel (metadata JSON only!)
        val listUrls = mutableListOf<String>()
        if (pluginLists != null) {
            for (i in 0 until minOf(pluginLists.length(), 10)) {
                val u = pluginLists.optString(i).trim()
                if (u.startsWith("http") && u.endsWith(".json", ignoreCase = true)) {
                    listUrls.add(u)
                }
            }
        }

        val entries = coroutineScope {
            listUrls.map { listUrl ->
                async {
                    val body = getText(listUrl)?.trim()
                    if (!body.isNullOrBlank() && body.startsWith("[")) {
                        parseCloudStreamPluginListJson(body, repoName, cleanUrl)
                    } else {
                        emptyList()
                    }
                }
            }.awaitAll().flatten()
        }

        MarketRepoInfo(
            sourceId = source.id,
            name = repoName,
            engine = MarketEngineType.CLOUDSTREAM,
            url = cleanUrl,
            iconUrl = repoIcon,
            description = repoDesc.ifBlank { "CloudStream extension directory" },
            extensionCount = entries.size,
            enabled = source.enabled,
            subProviders = entries
        ) to entries
    }

    private fun inferEngineFromUrl(url: String, name: String): MarketEngineType {
        val hay = "$url $name".lowercase()
        return when {
            hay.contains("nuvio") -> MarketEngineType.NUVIO
            hay.contains("strem") || hay.contains("cinemeta") -> MarketEngineType.STREMIO
            hay.contains("m3u") || hay.contains("iptv") -> MarketEngineType.IPTV
            else -> MarketEngineType.CLOUDSTREAM
        }
    }

    private fun getText(url: String): String? {
        return try {
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", "CorinTv/1.0 (Android)")
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) null else resp.body?.string()
            }
        } catch (e: Exception) {
            Log.w("ExtensionMarketEngine", "Fetch failed for ${SafeUrlValidator.redactUrlForLogging(url)}: ${e.message}")
            null
        }
    }
}
