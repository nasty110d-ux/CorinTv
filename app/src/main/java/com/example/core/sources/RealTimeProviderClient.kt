package com.example.core.sources

import android.util.Base64
import android.util.Log
import com.example.core.model.CanonicalMedia
import com.example.core.model.EpisodeItem
import com.example.core.model.MediaType
import com.example.core.model.StreamCandidate
import com.example.core.model.StreamHealthStatus
import com.example.core.security.SafeUrlValidator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * High-speed native Kotlin real-time catalog, search, and multi-quality stream/download client
 * for MovieBox (Web) and Castle TV, plus Jikan/MAL anime search for anime providers.
 *
 * - Eliminates duplicate search results across providers by querying each provider's actual live API.
 * - Uses native Android `javax.crypto` (AES-CBC / HmacMD5 / MD5) and connection pooling for fast,
 *   low-memory execution.
 */
class RealTimeProviderClient {

    private val httpClient = OkHttpClient.Builder()
        .dispatcher(
            Dispatcher().apply {
                maxRequests = 48
                maxRequestsPerHost = 10
            }
        )
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(9, TimeUnit.SECONDS)
        .connectionPool(ConnectionPool(10, 3, TimeUnit.MINUTES))
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    private data class CachedItems(
        val items: List<CanonicalMedia>,
        val timestampMs: Long = System.currentTimeMillis()
    )

    private data class CachedStreams(
        val streams: List<StreamCandidate>,
        val timestampMs: Long = System.currentTimeMillis()
    )

    // Bounded TTL in-memory caches for network & storage optimization
    private val searchCache = ConcurrentHashMap<String, CachedItems>()
    private val streamCache = ConcurrentHashMap<String, CachedStreams>()

    @Volatile
    private var cachedMovieBoxToken: String? = null

    @Volatile
    private var cachedMovieBoxTokenExpirySec: Long = 0L

    @Volatile
    private var cachedCastleSecurityKey: String? = null

    @Volatile
    private var cachedCastleKeyTimestampMs: Long = 0L

    private val movieBoxDeviceId: String = UUID.randomUUID().toString().replace("-", "").take(32)

    companion object {
        private const val TAG = "RealTimeProviderClient"
        private const val SEARCH_CACHE_TTL_MS = 180_000L
        private const val STREAM_CACHE_TTL_MS = 300_000L

        // MovieBox constants (synced with NuvioPlugin/All-in-One-Nuvio moviebox.js)
        private val MOVIEBOX_HOSTS = listOf(
            "https://api6.aoneroom.com",
            "https://api5.aoneroom.com",
            "https://api4.aoneroom.com",
            "https://api4sg.aoneroom.com",
            "https://api3.aoneroom.com"
        )
        private const val MOVIEBOX_TOKEN_URL =
            "https://apig.inmoviebox.com/wefeed-mobile-bff/tab/ranking-list?tabId=0&categoryType=4516404531735022304&page=1&perPage=1"
        private const val MOVIEBOX_KEY_B64 =
            "NzZpUmwwN3MweFNOOWpxbUVXQXQ3OUVCSlp1bElRSXNWNjRGWnIyTw=="
        private const val MOVIEBOX_UA =
            "com.community.mbox.in/50020130 (Linux; U; Android 14; en_IN; Pixel 8; Build/UD1A.230803.041; Cronet/145.0.7582.0)"

        // Castle TV constants (synced with tapframe/nuvio-providers castle.js)
        private const val CASTLE_BASE = "https://api.hlowb.com"
        private const val CASTLE_PKG = "com.external.castle"
        private const val CASTLE_CHANNEL = "IndiaA"
        private const val CASTLE_CLIENT = "1"
        private const val CASTLE_LANG = "en-US"
        private const val CASTLE_SUFFIX = "T!BgJB"
        private const val CASTLE_PLAYBACK_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/137.0.0.0 Safari/537.36"

        fun isMovieBoxProvider(name: String): Boolean {
            val clean = name.lowercase().replace(Regex("[^a-z0-9]"), "")
            return clean.contains("moviebox") || clean.contains("showbox")
        }

        fun isCastleProvider(name: String): Boolean {
            val clean = name.lowercase().replace(Regex("[^a-z0-9]"), "")
            return clean.contains("castle")
        }

        fun isAnimeProvider(name: String): Boolean {
            val clean = name.lowercase().replace(Regex("[^a-z0-9]"), "")
            return clean.contains("ani") || clean.contains("hianime") || clean.contains("gogo") || clean.contains("kurage")
        }
    }

    fun clearCaches() {
        searchCache.clear()
        streamCache.clear()
    }

    private fun getCachedItems(key: String): List<CanonicalMedia>? {
        val entry = searchCache[key] ?: return null
        if (System.currentTimeMillis() - entry.timestampMs > SEARCH_CACHE_TTL_MS) {
            searchCache.remove(key)
            return null
        }
        return entry.items.takeIf { it.isNotEmpty() }
    }

    private fun putCachedItems(key: String, items: List<CanonicalMedia>) {
        if (items.isEmpty()) return
        if (searchCache.size > 60) searchCache.clear()
        searchCache[key] = CachedItems(items)
    }

    private fun getCachedStreams(key: String): List<StreamCandidate>? {
        val entry = streamCache[key] ?: return null
        if (System.currentTimeMillis() - entry.timestampMs > STREAM_CACHE_TTL_MS) {
            streamCache.remove(key)
            return null
        }
        return entry.streams.takeIf { it.isNotEmpty() }
    }

    private fun putCachedStreams(key: String, streams: List<StreamCandidate>) {
        if (streams.isEmpty()) return
        if (streamCache.size > 60) streamCache.clear()
        streamCache[key] = CachedStreams(streams)
    }

    // =========================================================================
    // 1. MOVIEBOX (WEB) REAL-TIME SEARCH, DETAIL & STREAM RESOLUTION
    // =========================================================================

    private val movieBoxSecretBytes: ByteArray by lazy {
        val innerB64 = String(Base64.decode(MOVIEBOX_KEY_B64, Base64.DEFAULT), Charsets.UTF_8)
        Base64.decode(innerB64, Base64.DEFAULT)
    }

    private fun md5Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("MD5").digest(bytes)
        return digest.joinToString("") { "%02x".format(it) }
    }

    private fun hmacMd5Base64(key: ByteArray, data: String): String {
        val mac = Mac.getInstance("HmacMD5")
        mac.init(SecretKeySpec(key, "HmacMD5"))
        val raw = mac.doFinal(data.toByteArray(Charsets.UTF_8))
        return Base64.encodeToString(raw, Base64.NO_WRAP)
    }

    private fun buildMovieBoxCanonicalUrl(fullUrl: String): String {
        return try {
            val uri = URI(fullUrl)
            val path = uri.rawPath ?: ""
            val rawQuery = uri.rawQuery
            if (rawQuery.isNullOrBlank()) {
                path
            } else {
                val sortedQuery = rawQuery.split("&")
                    .filter { it.isNotBlank() }
                    .sortedBy { it.substringBefore("=") }
                    .joinToString("&")
                "$path?$sortedQuery"
            }
        } catch (_: Exception) {
            fullUrl.substringAfter("://").substringAfter("/", "")
                .let { "/$it" }
        }
    }

    private fun executeMovieBoxRequest(
        method: String,
        pathOrUrl: String,
        bodyJson: String? = null,
        extraHeaders: Map<String, String> = emptyMap(),
        isTokenFetch: Boolean = false
    ): Pair<JSONObject?, Map<String, String>>? {
        val timestamp = System.currentTimeMillis().toString()
        val reversedMd5 = md5Hex(timestamp.reversed().toByteArray(Charsets.UTF_8))
        val xClientToken = "$timestamp,$reversedMd5"
        val accept = "application/json"
        val contentType = if (bodyJson != null) "application/json; charset=utf-8" else "application/json"
        val bodyBytes = bodyJson?.toByteArray(Charsets.UTF_8)
        val bodyHash = if (bodyBytes != null) md5Hex(bodyBytes) else ""
        val bodyLength = bodyBytes?.size?.toString() ?: ""

        val urlsToTry = if (pathOrUrl.startsWith("http://") || pathOrUrl.startsWith("https://")) {
            listOf(pathOrUrl)
        } else {
            MOVIEBOX_HOSTS.take(3).map { "$it/${pathOrUrl.trimStart('/')}" }
        }

        val token = if (!isTokenFetch) getOrFetchMovieBoxToken() else null

        for (candidateUrl in urlsToTry) {
            try {
                val canonicalUrl = buildMovieBoxCanonicalUrl(candidateUrl)
                val canonical = "${method.uppercase()}$accept$contentType$bodyLength$timestamp$bodyHash$canonicalUrl"
                val sigB64 = hmacMd5Base64(movieBoxSecretBytes, canonical)
                val xTrSignature = "$timestamp|2|$sigB64"
                val xClientInfo = JSONObject().apply {
                    put("package_name", "com.community.mbox.in")
                    put("version_name", "4.0.03.0920.03")
                    put("version_code", 50020130)
                    put("os", "android")
                    put("os_version", "14")
                    put("device_id", movieBoxDeviceId)
                    put("install_store", "official")
                    put("gaid", "1b2212c1-dadf-43c3-a0c8-bd6ce48ae22d")
                    put("brand", "google")
                    put("model", "Pixel 8")
                    put("system_language", "en")
                    put("net", "NETWORK_WIFI")
                    put("region", "IN")
                    put("timezone", "Asia/Calcutta")
                    put("sp_code", "")
                }.toString()

                val reqBuilder = Request.Builder()
                    .url(candidateUrl)
                    .header("Accept", accept)
                    .header("Content-Type", contentType)
                    .header("x-client-token", xClientToken)
                    .header("x-tr-signature", xTrSignature)
                    .header("User-Agent", MOVIEBOX_UA)
                    .header("x-client-info", xClientInfo)
                    .header("x-client-status", "0")

                if (!token.isNullOrBlank()) {
                    reqBuilder.header("Authorization", "Bearer $token")
                }
                extraHeaders.forEach { (k, v) -> reqBuilder.header(k, v) }

                if (method.equals("POST", ignoreCase = true)) {
                    reqBuilder.post((bodyJson ?: "{}").toRequestBody(jsonMediaType))
                } else {
                    reqBuilder.get()
                }

                httpClient.newCall(reqBuilder.build()).execute().use { resp ->
                    val respHeaders = mutableMapOf<String, String>()
                    resp.headers.names().forEach { name ->
                        respHeaders[name.lowercase()] = resp.headers[name].orEmpty()
                    }
                    respHeaders["x-user"]?.let { xUser ->
                        runCatching {
                            val tok = JSONObject(xUser).optString("token")
                            if (tok.isNotBlank()) {
                                cachedMovieBoxToken = tok
                                cachedMovieBoxTokenExpirySec = (System.currentTimeMillis() / 1000L) + 3600L
                            }
                        }
                    }
                    if (!resp.isSuccessful) continue
                    val text = resp.body?.string().orEmpty()
                    val json = runCatching { JSONObject(text) }.getOrNull()
                    return json to respHeaders
                }
            } catch (e: Exception) {
                Log.w(TAG, "MovieBox request failed on ${SafeUrlValidator.redactUrlForLogging(candidateUrl)}: ${e.message}")
            }
        }
        return null
    }

    private fun getOrFetchMovieBoxToken(): String? {
        val nowSec = System.currentTimeMillis() / 1000L
        val existing = cachedMovieBoxToken
        if (!existing.isNullOrBlank() && cachedMovieBoxTokenExpirySec > nowSec + 120) {
            return existing
        }
        executeMovieBoxRequest("GET", MOVIEBOX_TOKEN_URL, isTokenFetch = true)
        return cachedMovieBoxToken
    }

    suspend fun searchMovieBox(
        query: String,
        providerLabel: String = "MovieBox (Web)",
        categoryFilter: MediaType? = null
    ): List<CanonicalMedia> = withContext(Dispatchers.IO) {
        val effectiveQuery = query.trim().ifBlank { "Top" }
        val cacheKey = "mb_${providerLabel}_${effectiveQuery.lowercase()}_${categoryFilter?.name.orEmpty()}"
        getCachedItems(cacheKey)?.let { return@withContext it }

        val body = JSONObject().apply {
            put("page", 1)
            put("perPage", 24)
            put("keyword", effectiveQuery)
        }.toString()

        val (root, _) = executeMovieBoxRequest(
            method = "POST",
            pathOrUrl = "/wefeed-mobile-bff/subject-api/search/v2",
            bodyJson = body
        ) ?: return@withContext emptyList()

        val resultsArr = root?.optJSONObject("data")?.optJSONArray("results") ?: return@withContext emptyList()
        val items = mutableListOf<CanonicalMedia>()
        for (g in 0 until resultsArr.length()) {
            val groupObj = resultsArr.optJSONObject(g) ?: continue
            val subjects = groupObj.optJSONArray("subjects") ?: continue
            for (i in 0 until subjects.length()) {
                val sub = subjects.optJSONObject(i) ?: continue
                val subjectId = sub.optString("subjectId", "").trim()
                val title = sub.optString("title", "").trim()
                if (subjectId.isBlank() || title.isBlank()) continue
                val subjectType = sub.optInt("subjectType", 1)
                val coverObj = sub.optJSONObject("cover")
                val poster = coverObj?.optString("url", "")?.trim().orEmpty()
                val releaseDate = sub.optString("releaseDate", "").trim()
                val year = sub.optString("year", "").ifBlank { releaseDate.take(4) }
                val rating = sub.optString("imdbRatingValue", "0").toDoubleOrNull()
                    ?: sub.optDouble("imdbRatingValue", 0.0)
                val country = sub.optString("countryName", "")
                val genreRaw = sub.optString("genre", "")
                val genres = genreRaw.split(",", "/").map { it.trim() }.filter { it.isNotBlank() }
                val mediaType = when {
                    genres.any { it.equals("Anime", true) || it.equals("Animation", true) } &&
                        (country.contains("Japan", true) || title.contains("Anime", true)) -> MediaType.ANIME
                    subjectType == 2 && (country.contains("Korea", true) || country.contains("China", true)) -> MediaType.DRAMA
                    subjectType == 2 -> MediaType.SERIES
                    else -> MediaType.MOVIE
                }
                if (categoryFilter != null && mediaType != categoryFilter) continue

                items.add(
                    CanonicalMedia(
                        id = "mb_$subjectId",
                        type = mediaType,
                        title = title,
                        subtitle = listOf(year, country.ifBlank { providerLabel }).filter { it.isNotBlank() }.joinToString(" • "),
                        overview = sub.optString("description", ""),
                        posterUrl = poster,
                        backdropUrl = poster,
                        year = year,
                        rating = rating,
                        genres = genres,
                        sourceOrigin = providerLabel,
                        studioOrCountry = country
                    )
                )
            }
        }
        val deduplicated = items.distinctBy { it.id }
        putCachedItems(cacheKey, deduplicated)
        deduplicated
    }

    suspend fun fetchMovieBoxDetail(media: CanonicalMedia): CanonicalMedia = withContext(Dispatchers.IO) {
        val subjectId = media.id.removePrefix("mb_").trim()
        if (subjectId.isBlank()) return@withContext media
        val (root, _) = executeMovieBoxRequest(
            method = "GET",
            pathOrUrl = "/wefeed-mobile-bff/subject-api/get?subjectId=$subjectId"
        ) ?: return@withContext media

        val data = root?.optJSONObject("data") ?: return@withContext media
        val subject = data.optJSONObject("subject") ?: data
        val desc = subject.optString("description", media.overview).ifBlank { media.overview }
        val resource = data.optJSONObject("resource")
        val seasonsArr = resource?.optJSONArray("seasons")
        val episodes = mutableListOf<EpisodeItem>()
        if (seasonsArr != null && seasonsArr.length() > 0) {
            for (sIdx in 0 until seasonsArr.length()) {
                val sObj = seasonsArr.optJSONObject(sIdx) ?: continue
                val seNum = sObj.optInt("se", sIdx + 1).coerceAtLeast(1)
                val maxEp = sObj.optInt("maxEp", 0).coerceAtMost(100)
                for (epNum in 1..maxEp) {
                    episodes.add(
                        EpisodeItem(
                            id = "mb_${subjectId}_${seNum}_$epNum",
                            seasonNumber = seNum,
                            episodeNumber = epNum,
                            title = "Episode $epNum",
                            thumbnailUrl = media.backdropUrl
                        )
                    )
                }
            }
        }
        media.copy(
            overview = desc,
            episodes = episodes.ifEmpty { media.episodes },
            totalEpisodes = if (episodes.isNotEmpty()) episodes.size else media.totalEpisodes
        )
    }

    suspend fun resolveMovieBoxStreams(
        media: CanonicalMedia,
        episode: EpisodeItem?,
        providerLabel: String = "MovieBox (Web)"
    ): List<StreamCandidate> = withContext(Dispatchers.IO) {
        val start = System.currentTimeMillis()
        val isSeries = media.type == MediaType.SERIES || media.type == MediaType.DRAMA || media.type == MediaType.ANIME
        val seNum = if (isSeries) (episode?.seasonNumber ?: 1) else 0
        val epNum = if (isSeries) (episode?.episodeNumber ?: 1) else 0
        val cacheKey = "mb_stream_${media.id}_${media.title}_${seNum}_$epNum"
        getCachedStreams(cacheKey)?.let { return@withContext it }

        val subjectId = if (media.id.startsWith("mb_")) {
            media.id.removePrefix("mb_")
        } else {
            val matches = searchMovieBox(media.title, providerLabel)
            val targetSeries = isSeries
            val best = matches.firstOrNull {
                val itemIsSeries = it.type != MediaType.MOVIE
                itemIsSeries == targetSeries && it.title.equals(media.title, ignoreCase = true)
            } ?: matches.firstOrNull {
                val itemIsSeries = it.type != MediaType.MOVIE
                itemIsSeries == targetSeries
            } ?: matches.firstOrNull()
            best?.id?.removePrefix("mb_").orEmpty()
        }
        if (subjectId.isBlank()) return@withContext emptyList()

        val (detailRoot, _) = executeMovieBoxRequest(
            method = "GET",
            pathOrUrl = "/wefeed-mobile-bff/subject-api/get?subjectId=$subjectId"
        ) ?: return@withContext emptyList()

        val detailData = detailRoot?.optJSONObject("data") ?: return@withContext emptyList()
        val subjectTargets = mutableListOf<Pair<String, String>>()
        var originalLang = "Unknown"
        val dubs = detailData.optJSONArray("dubs")
        if (dubs != null) {
            for (i in 0 until dubs.length()) {
                val d = dubs.optJSONObject(i) ?: continue
                val dId = d.optString("subjectId", "").trim()
                val langName = d.optString("lanName", "").trim().ifBlank { "Unknown" }
                if (dId == subjectId) {
                    originalLang = langName
                } else if (dId.isNotBlank()) {
                    subjectTargets.add(dId to langName)
                }
            }
        }
        subjectTargets.add(0, subjectId to originalLang)

        val candidates = coroutineScope {
            subjectTargets.take(4).map { (targetSubId, langLabel) ->
                async {
                    val found = mutableListOf<StreamCandidate>()
                    val (playRoot, _) = executeMovieBoxRequest(
                        method = "GET",
                        pathOrUrl = "/wefeed-mobile-bff/subject-api/play-info?subjectId=$targetSubId&se=$seNum&ep=$epNum"
                    ) ?: return@async emptyList()
                    val playData = playRoot?.optJSONObject("data") ?: return@async emptyList()
                    val streamsArr = playData.optJSONArray("streams")
                    if (streamsArr != null && streamsArr.length() > 0) {
                        for (i in 0 until streamsArr.length()) {
                            val s = streamsArr.optJSONObject(i) ?: continue
                            val streamUrl = s.optString("url", "").trim()
                            if (!streamUrl.startsWith("http://") && !streamUrl.startsWith("https://")) continue
                            val rawQual = s.optString("resolutions", s.optString("quality", "")).trim()
                            val qualDigits = Regex("(\\d{3,4})").find(rawQual)?.groupValues?.getOrNull(1)
                            val quality = if (qualDigits != null) "${qualDigits}p" else "Unknown"
                            val signCookie = s.optString("signCookie", "").trim()
                            val headers = mutableMapOf(
                                "Referer" to "https://api3.aoneroom.com",
                                "User-Agent" to MOVIEBOX_UA
                            )
                            if (signCookie.isNotBlank()) headers["Cookie"] = signCookie

                            found.add(
                                StreamCandidate(
                                    id = "mb_${targetSubId}_${i}_${streamUrl.hashCode()}",
                                    title = "${media.title}${if (seNum > 0) " S${seNum}E$epNum" else ""} ($langLabel) • $quality",
                                    streamUrl = streamUrl,
                                    sourceName = providerLabel,
                                    quality = quality,
                                    language = langLabel,
                                    headers = headers,
                                    latencyMs = (System.currentTimeMillis() - start).coerceAtLeast(15L),
                                    isHealthy = false,
                                    healthStatus = StreamHealthStatus.UNVERIFIED
                                )
                            )
                        }
                    }
                    val detectors = playData.optJSONArray("resourceDetectors")
                    if (detectors != null) {
                        for (d in 0 until detectors.length()) {
                            val resList = detectors.optJSONObject(d)?.optJSONArray("resolutionList") ?: continue
                            for (r in 0 until resList.length()) {
                                val v = resList.optJSONObject(r) ?: continue
                                val link = v.optString("resourceLink", "").trim()
                                if (!link.startsWith("http://") && !link.startsWith("https://")) continue
                                val rawRes = v.optString("resolution", "").trim()
                                val resDigits = Regex("(\\d{3,4})").find(rawRes)?.groupValues?.getOrNull(1)
                                val resLabel = if (resDigits != null) "${resDigits}p" else "Unknown"
                                found.add(
                                    StreamCandidate(
                                        id = "mb_det_${targetSubId}_${r}_${link.hashCode()}",
                                        title = "${media.title}${if (seNum > 0) " S${seNum}E$epNum" else ""} ($langLabel) • $resLabel",
                                        streamUrl = link,
                                        sourceName = providerLabel,
                                        quality = resLabel,
                                        language = langLabel,
                                        headers = mapOf(
                                            "Referer" to "https://api3.aoneroom.com",
                                            "User-Agent" to MOVIEBOX_UA
                                        ),
                                        latencyMs = (System.currentTimeMillis() - start).coerceAtLeast(15L),
                                        isHealthy = false,
                                        healthStatus = StreamHealthStatus.UNVERIFIED
                                    )
                                )
                            }
                        }
                    }
                    found
                }
            }.awaitAll().flatten()
        }

        val distinct = candidates.distinctBy { it.streamUrl }
        putCachedStreams(cacheKey, distinct)
        distinct
    }

    // =========================================================================
    // 2. CASTLE TV REAL-TIME SEARCH, DETAIL & STREAM RESOLUTION
    // =========================================================================

    private fun decryptCastlePayload(cipherB64: String, securityKeyB64: String): String? {
        return try {
            val cleanCipher = cipherB64.trim()
            val secBytes = Base64.decode(securityKeyB64.trim(), Base64.DEFAULT)
            val suffixBytes = CASTLE_SUFFIX.toByteArray(Charsets.UTF_8)
            val combined = secBytes + suffixBytes
            val key16 = ByteArray(16) { idx -> if (idx < combined.size) combined[idx] else 0 }
            val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key16, "AES"), IvParameterSpec(key16))
            val encryptedBytes = Base64.decode(cleanCipher, Base64.DEFAULT)
            String(cipher.doFinal(encryptedBytes), Charsets.UTF_8)
        } catch (e: Exception) {
            Log.w(TAG, "Castle AES-CBC decryption failed: ${e.message}")
            null
        }
    }

    private fun extractCastleCipher(rawBody: String): String {
        val trimmed = rawBody.trim()
        if (trimmed.startsWith("{")) {
            runCatching {
                val obj = JSONObject(trimmed)
                val dataField = obj.opt("data")
                if (dataField is String && dataField.isNotBlank()) {
                    return dataField.trim()
                }
            }
        }
        return trimmed
    }

    private fun getOrFetchCastleSecurityKey(): String? {
        val now = System.currentTimeMillis()
        val existing = cachedCastleSecurityKey
        if (!existing.isNullOrBlank() && (now - cachedCastleKeyTimestampMs) < 1_800_000L) {
            return existing
        }
        return try {
            val url = "$CASTLE_BASE/v0.1/system/getSecurityKey/1?channel=$CASTLE_CHANNEL&clientType=$CASTLE_CLIENT&lang=$CASTLE_LANG"
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", "okhttp/4.9.3")
                .header("Accept", "application/json")
                .header("Referer", CASTLE_BASE)
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val body = resp.body?.string().orEmpty()
                val json = JSONObject(body)
                val key = json.optString("data", "").trim()
                if (key.isNotBlank()) {
                    cachedCastleSecurityKey = key
                    cachedCastleKeyTimestampMs = now
                    key
                } else null
            }
        } catch (e: Exception) {
            Log.w(TAG, "Castle security key fetch failed: ${e.message}")
            null
        }
    }

    private fun executeCastleDecryptedGet(url: String, securityKey: String): JSONObject? {
        return try {
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", "okhttp/4.9.3")
                .header("Accept", "application/json")
                .header("Referer", CASTLE_BASE)
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val raw = resp.body?.string().orEmpty()
                val cipher = extractCastleCipher(raw)
                val decrypted = decryptCastlePayload(cipher, securityKey) ?: return null
                JSONObject(decrypted)
            }
        } catch (e: Exception) {
            Log.w(TAG, "Castle GET failed for ${SafeUrlValidator.redactUrlForLogging(url)}: ${e.message}")
            null
        }
    }

    private fun executeCastleDecryptedPost(url: String, bodyObj: JSONObject, securityKey: String): JSONObject? {
        return try {
            val req = Request.Builder()
                .url(url)
                .post(bodyObj.toString().toRequestBody(jsonMediaType))
                .header("User-Agent", "okhttp/4.9.3")
                .header("Accept", "application/json")
                .header("Content-Type", "application/json")
                .header("Referer", CASTLE_BASE)
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val raw = resp.body?.string().orEmpty()
                val cipher = extractCastleCipher(raw)
                val decrypted = decryptCastlePayload(cipher, securityKey) ?: return null
                JSONObject(decrypted)
            }
        } catch (e: Exception) {
            Log.w(TAG, "Castle POST failed for ${SafeUrlValidator.redactUrlForLogging(url)}: ${e.message}")
            null
        }
    }

    suspend fun searchCastle(
        query: String,
        providerLabel: String = "Castle TV",
        categoryFilter: MediaType? = null
    ): List<CanonicalMedia> = withContext(Dispatchers.IO) {
        val effectiveQuery = query.trim().ifBlank { "Avengers" }
        val cacheKey = "castle_${providerLabel}_${effectiveQuery.lowercase()}_${categoryFilter?.name.orEmpty()}"
        getCachedItems(cacheKey)?.let { return@withContext it }

        val securityKey = getOrFetchCastleSecurityKey() ?: return@withContext emptyList()
        val encoded = URLEncoder.encode(effectiveQuery, "UTF-8")
        val url = "$CASTLE_BASE/film-api/v1.1.0/movie/searchByKeyword?channel=$CASTLE_CHANNEL&clientType=$CASTLE_CLIENT&keyword=$encoded&lang=$CASTLE_LANG&mode=1&packageName=$CASTLE_PKG&page=1&size=28"
        val root = executeCastleDecryptedGet(url, securityKey) ?: return@withContext emptyList()
        val dataBlock = root.optJSONObject("data") ?: root
        val rows = dataBlock.optJSONArray("rows") ?: return@withContext emptyList()

        val items = mutableListOf<CanonicalMedia>()
        for (i in 0 until rows.length()) {
            val item = rows.optJSONObject(i) ?: continue
            val movieId = listOf(
                item.optString("id", ""),
                item.optString("redirectId", ""),
                item.optString("redirectIdStr", "")
            ).firstOrNull { it.isNotBlank() && it != "0" && it != "null" } ?: continue

            val title = item.optString("title", item.optString("name", "")).trim()
            if (title.isBlank()) continue
            val poster = listOf(
                item.optString("cover", ""),
                item.optString("coverUrl", ""),
                item.optString("poster", ""),
                item.optString("image", ""),
                item.optString("horizontalCover", "")
            ).firstOrNull { it.startsWith("http://") || it.startsWith("https://") }.orEmpty()

            val movieType = item.optInt("movieType", item.optInt("type", 1))
            val totalEps = item.optInt("totalEpisode", item.optInt("episodeCount", 0))
            val tagsRaw = item.optString("tag", item.optString("categoryName", ""))
            val genres = tagsRaw.split(",", "/").map { it.trim() }.filter { it.isNotBlank() }
            val mediaType = when {
                genres.any { it.contains("Anime", true) } -> MediaType.ANIME
                movieType == 2 || totalEps > 1 -> MediaType.SERIES
                else -> MediaType.MOVIE
            }
            if (categoryFilter != null && mediaType != categoryFilter) continue

            val year = item.optString("year", item.optString("publishTime", "")).take(4)
            val score = item.optDouble("score", item.optDouble("rating", 0.0))

            items.add(
                CanonicalMedia(
                    id = "castle_$movieId",
                    type = mediaType,
                    title = title,
                    subtitle = listOf(year, providerLabel).filter { it.isNotBlank() }.joinToString(" • "),
                    overview = item.optString("brief", item.optString("description", "")),
                    posterUrl = poster,
                    backdropUrl = poster,
                    year = year,
                    rating = if (score.isNaN()) 0.0 else score,
                    genres = genres,
                    sourceOrigin = providerLabel
                )
            )
        }
        val deduplicated = items.distinctBy { it.id }
        putCachedItems(cacheKey, deduplicated)
        deduplicated
    }

    suspend fun fetchCastleDetail(media: CanonicalMedia): CanonicalMedia = withContext(Dispatchers.IO) {
        val movieId = media.id.removePrefix("castle_").trim()
        if (movieId.isBlank()) return@withContext media
        val securityKey = getOrFetchCastleSecurityKey() ?: return@withContext media
        val url = "$CASTLE_BASE/film-api/v1.9.9/movie?channel=$CASTLE_CHANNEL&clientType=$CASTLE_CLIENT&lang=$CASTLE_LANG&movieId=$movieId&packageName=$CASTLE_PKG"
        val root = executeCastleDecryptedGet(url, securityKey) ?: return@withContext media
        val data = root.optJSONObject("data") ?: root
        val overview = data.optString("brief", data.optString("description", media.overview)).ifBlank { media.overview }
        val epsArr = data.optJSONArray("episodes")
        val episodes = mutableListOf<EpisodeItem>()
        if (epsArr != null && epsArr.length() > 0) {
            for (i in 0 until minOf(epsArr.length(), 120)) {
                val epObj = epsArr.optJSONObject(i) ?: continue
                val epId = epObj.optString("id", "").ifBlank { "${i + 1}" }
                val epNum = epObj.optInt("number", i + 1).coerceAtLeast(1)
                val epTitle = epObj.optString("title", epObj.optString("name", "Episode $epNum")).ifBlank { "Episode $epNum" }
                episodes.add(
                    EpisodeItem(
                        id = "castle_${movieId}_ep_$epId",
                        seasonNumber = 1,
                        episodeNumber = epNum,
                        title = epTitle,
                        thumbnailUrl = media.backdropUrl
                    )
                )
            }
        }
        val isSeries = episodes.size > 1
        media.copy(
            type = if (isSeries && media.type == MediaType.MOVIE) MediaType.SERIES else media.type,
            overview = overview,
            episodes = if (episodes.isNotEmpty()) episodes.sortedBy { it.episodeNumber } else media.episodes,
            totalEpisodes = if (episodes.isNotEmpty()) episodes.size else media.totalEpisodes
        )
    }

    suspend fun resolveCastleStreams(
        media: CanonicalMedia,
        episode: EpisodeItem?,
        providerLabel: String = "Castle TV"
    ): List<StreamCandidate> = withContext(Dispatchers.IO) {
        val start = System.currentTimeMillis()
        val isSeries = media.type == MediaType.SERIES || media.type == MediaType.DRAMA || media.type == MediaType.ANIME
        val seNum = if (isSeries) (episode?.seasonNumber ?: 1) else 1
        val epNum = if (isSeries) (episode?.episodeNumber ?: 1) else 1
        val cacheKey = "castle_stream_${media.id}_${media.title}_${seNum}_$epNum"
        getCachedStreams(cacheKey)?.let { return@withContext it }

        val securityKey = getOrFetchCastleSecurityKey() ?: return@withContext emptyList()
        val initialMovieId = if (media.id.startsWith("castle_")) {
            media.id.removePrefix("castle_")
        } else {
            val results = searchCastle(media.title, providerLabel)
            val best = results.firstOrNull { it.title.equals(media.title, ignoreCase = true) }
                ?: results.firstOrNull {
                    it.title.contains(media.title, ignoreCase = true) ||
                        media.title.contains(it.title, ignoreCase = true)
                }
                ?: results.firstOrNull()
            best?.id?.removePrefix("castle_").orEmpty()
        }
        if (initialMovieId.isBlank()) return@withContext emptyList()

        var currentMovieId = initialMovieId
        val detailUrl = "$CASTLE_BASE/film-api/v1.9.9/movie?channel=$CASTLE_CHANNEL&clientType=$CASTLE_CLIENT&lang=$CASTLE_LANG&movieId=$currentMovieId&packageName=$CASTLE_PKG"
        var detailsRoot = executeCastleDecryptedGet(detailUrl, securityKey) ?: return@withContext emptyList()
        var detailsData = detailsRoot.optJSONObject("data") ?: detailsRoot

        if (isSeries && seNum > 1) {
            val seasons = detailsData.optJSONArray("seasons")
            if (seasons != null) {
                for (i in 0 until seasons.length()) {
                    val sObj = seasons.optJSONObject(i) ?: continue
                    if (sObj.optInt("number", -1) == seNum) {
                        val seasonMovieId = sObj.optString("movieId", "").trim()
                        if (seasonMovieId.isNotBlank() && seasonMovieId != currentMovieId) {
                            currentMovieId = seasonMovieId
                            val sUrl = "$CASTLE_BASE/film-api/v1.9.9/movie?channel=$CASTLE_CHANNEL&clientType=$CASTLE_CLIENT&lang=$CASTLE_LANG&movieId=$currentMovieId&packageName=$CASTLE_PKG"
                            detailsRoot = executeCastleDecryptedGet(sUrl, securityKey) ?: detailsRoot
                            detailsData = detailsRoot.optJSONObject("data") ?: detailsRoot
                        }
                        break
                    }
                }
            }
        }

        val episodesArr = detailsData.optJSONArray("episodes") ?: return@withContext emptyList()
        var matchedEpObj: JSONObject? = null
        for (i in 0 until episodesArr.length()) {
            val epObj = episodesArr.optJSONObject(i) ?: continue
            if (epObj.optInt("number", -1) == epNum) {
                matchedEpObj = epObj
                break
            }
        }
        if (matchedEpObj == null && episodesArr.length() > 0) {
            matchedEpObj = episodesArr.optJSONObject(0)
        }
        val episodeId = matchedEpObj?.optString("id", "")?.trim().orEmpty()
        if (episodeId.isBlank()) return@withContext emptyList()

        val playbackHeaders = mapOf(
            "User-Agent" to CASTLE_PLAYBACK_UA,
            "Accept" to "video/webm,video/ogg,video/*;q=0.9,application/ogg;q=0.7,audio/*;q=0.6,*/*;q=0.5",
            "Referer" to CASTLE_BASE
        )

        val candidates = mutableListOf<StreamCandidate>()
        val getVideoUrl = "$CASTLE_BASE/film-api/v2.0.1/movie/getVideo2?clientType=$CASTLE_CLIENT&packageName=$CASTLE_PKG&channel=$CASTLE_CHANNEL&lang=$CASTLE_LANG"

        fun parseVideoBlock(videoRoot: JSONObject?, langLabel: String) {
            val vData = videoRoot?.optJSONObject("data") ?: videoRoot ?: return
            val defaultUrl = vData.optString("videoUrl", "").trim()
            val videosArr = vData.optJSONArray("videos")
            if (videosArr != null && videosArr.length() > 0) {
                for (i in 0 until videosArr.length()) {
                    val v = videosArr.optJSONObject(i) ?: continue
                    val u = v.optString("url", defaultUrl).trim()
                    if (!u.startsWith("http://") && !u.startsWith("https://")) continue
                    val rawQ = v.optString("resolutionDescription", v.optString("resolution", ""))
                        .replace(Regex("^(SD|HD|FHD)\\s+", RegexOption.IGNORE_CASE), "")
                        .trim()
                        .ifBlank { "Unknown" }
                    candidates.add(
                        StreamCandidate(
                            id = "castle_${currentMovieId}_${episodeId}_${langLabel}_$i",
                            title = "${media.title}${if (isSeries) " S${seNum}E$epNum" else ""} [$langLabel] • $rawQ",
                            streamUrl = u,
                            sourceName = providerLabel,
                            quality = rawQ,
                            language = langLabel,
                            headers = playbackHeaders,
                            latencyMs = (System.currentTimeMillis() - start).coerceAtLeast(18L),
                            isHealthy = false,
                            healthStatus = StreamHealthStatus.UNVERIFIED
                        )
                    )
                }
            } else if (defaultUrl.startsWith("http://") || defaultUrl.startsWith("https://")) {
                candidates.add(
                    StreamCandidate(
                        id = "castle_${currentMovieId}_${episodeId}_$langLabel",
                        title = "${media.title}${if (isSeries) " S${seNum}E$epNum" else ""} [$langLabel]",
                        streamUrl = defaultUrl,
                        sourceName = providerLabel,
                        quality = "Unknown",
                        language = langLabel,
                        headers = playbackHeaders,
                        latencyMs = (System.currentTimeMillis() - start).coerceAtLeast(18L),
                        isHealthy = false,
                        healthStatus = StreamHealthStatus.UNVERIFIED
                    )
                )
            }
        }

        val trackPayloads = mutableListOf<Pair<String, JSONObject>>()
        val tracksArr = matchedEpObj?.optJSONArray("tracks")
        if (tracksArr != null) {
            for (t in 0 until tracksArr.length()) {
                val track = tracksArr.optJSONObject(t) ?: continue
                val hasIndiv = track.optBoolean("existIndividualVideo", false)
                val langId = track.optString("languageId", "").trim()
                val langName = track.optString("languageName", track.optString("abbreviate", "")).trim().ifBlank { "Unknown" }
                if (hasIndiv && langId.isNotBlank()) {
                    val body = JSONObject().apply {
                        put("mode", "1")
                        put("appMarket", "GuanWang")
                        put("clientType", CASTLE_CLIENT)
                        put("woolUser", "false")
                        put("apkSignKey", "ED0955EB04E67A1D9F3305B95454FED485261475")
                        put("androidVersion", "13")
                        put("movieId", currentMovieId)
                        put("episodeId", episodeId)
                        put("languageId", langId)
                        put("isNewUser", "true")
                        put("resolution", "2")
                        put("packageName", CASTLE_PKG)
                    }
                    trackPayloads.add(langName to body)
                }
            }
        }

        if (trackPayloads.isNotEmpty()) {
            coroutineScope {
                trackPayloads.take(5).map { (langName, body) ->
                    async {
                        val resp = executeCastleDecryptedPost(getVideoUrl, body, securityKey)
                        langName to resp
                    }
                }.awaitAll().forEach { (langName, resp) ->
                    parseVideoBlock(resp, langName)
                }
            }
        }

        if (candidates.isEmpty()) {
            val sharedBody = JSONObject().apply {
                put("mode", "1")
                put("appMarket", "GuanWang")
                put("clientType", CASTLE_CLIENT)
                put("woolUser", "false")
                put("apkSignKey", "ED0955EB04E67A1D9F3305B95454FED485261475")
                put("androidVersion", "13")
                put("movieId", currentMovieId)
                put("episodeId", episodeId)
                put("isNewUser", "true")
                put("resolution", "2")
                put("packageName", CASTLE_PKG)
            }
            val resp = executeCastleDecryptedPost(getVideoUrl, sharedBody, securityKey)
            parseVideoBlock(resp, "Unknown")
        }

        val distinct = candidates.distinctBy { it.streamUrl }
        putCachedStreams(cacheKey, distinct)
        distinct
    }

    // =========================================================================
    // 3. JIKAN / MYANIMELIST REAL-TIME ANIME SEARCH (FOR ANIVORTEX / HIANIME)
    // =========================================================================

    suspend fun searchJikanAnime(
        query: String,
        providerLabel: String = "AniVortex"
    ): List<CanonicalMedia> = withContext(Dispatchers.IO) {
        val clean = query.trim()
        val cacheKey = "jikan_${providerLabel}_${clean.lowercase()}"
        getCachedItems(cacheKey)?.let { return@withContext it }

        val url = if (clean.isBlank()) {
            "https://api.jikan.moe/v4/top/anime?limit=18&sfw=true"
        } else {
            val encoded = URLEncoder.encode(clean, "UTF-8")
            "https://api.jikan.moe/v4/anime?q=$encoded&limit=18&sfw=true"
        }
        return@withContext try {
            val req = Request.Builder()
                .url(url)
                .header("Accept", "application/json")
                .header("User-Agent", "CorinTv/1.0 (Android)")
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@withContext emptyList()
                val root = JSONObject(resp.body?.string().orEmpty())
                val dataArr = root.optJSONArray("data") ?: return@withContext emptyList()
                val list = mutableListOf<CanonicalMedia>()
                for (i in 0 until dataArr.length()) {
                    val obj = dataArr.optJSONObject(i) ?: continue
                    val malId = obj.optInt("mal_id", 0)
                    if (malId <= 0) continue
                    val title = obj.optString("title_english", "").takeIf { it.isNotBlank() && it != "null" }
                        ?: obj.optString("title", "").trim()
                    if (title.isBlank()) continue
                    val images = obj.optJSONObject("images")?.optJSONObject("jpg")
                    val poster = images?.optString("large_image_url", images.optString("image_url", "")).orEmpty()
                    val year = obj.optInt("year", 0).takeIf { it > 0 }?.toString()
                        ?: obj.optJSONObject("aired")?.optString("from", "")?.take(4).orEmpty()
                    val score = obj.optDouble("score", 0.0)
                    val eps = obj.optInt("episodes", 0)
                    val synopsis = obj.optString("synopsis", "")
                    val episodeItems = (1..minOf(eps.coerceAtLeast(1), 24)).map { ep ->
                        EpisodeItem(
                            id = "mal_${malId}_ep_$ep",
                            seasonNumber = 1,
                            episodeNumber = ep,
                            title = "Episode $ep",
                            thumbnailUrl = poster
                        )
                    }
                    list.add(
                        CanonicalMedia(
                            id = "mal_$malId",
                            type = MediaType.ANIME,
                            title = title,
                            subtitle = listOf(year, providerLabel).filter { it.isNotBlank() }.joinToString(" • "),
                            overview = synopsis,
                            posterUrl = poster,
                            backdropUrl = poster,
                            year = year,
                            rating = if (score.isNaN()) 0.0 else score,
                            malId = malId,
                            totalEpisodes = eps,
                            episodes = episodeItems,
                            sourceOrigin = providerLabel
                        )
                    )
                }
                val distinct = list.distinctBy { it.id }
                putCachedItems(cacheKey, distinct)
                distinct
            }
        } catch (e: Exception) {
            Log.w(TAG, "Jikan search failed: ${e.message}")
            emptyList()
        }
    }

    /**
     * Fetches real-time Home catalog items directly from MovieBox (Web) API across Movies, Series,
     * Asian Dramas, and Anime — never falling back to Cinemeta.
     */
    suspend fun fetchMovieBoxHomeCatalog(
        providerLabel: String = "MovieBox (Web)"
    ): List<CanonicalMedia> = coroutineScope {
        val cacheKey = "mb_home_${providerLabel.lowercase()}"
        getCachedItems(cacheKey)?.let { return@coroutineScope it }

        val rankingJob = async { fetchMovieBoxRankingFeed(providerLabel) }
        val actionJob = async { searchMovieBox("Action", providerLabel, MediaType.MOVIE) }
        val hindiJob = async { searchMovieBox("Hindi", providerLabel) }
        val seriesJob = async { searchMovieBox("Season", providerLabel, MediaType.SERIES) }
        val dramaJob = async { searchMovieBox("Korean", providerLabel) }
        val animeJob = async { searchMovieBox("Anime", providerLabel) }

        val combined = (
            rankingJob.await() +
                actionJob.await() +
                hindiJob.await() +
                seriesJob.await() +
                dramaJob.await() +
                animeJob.await()
            )
            .distinctBy { it.id }
            .map { it.copy(sourceOrigin = providerLabel) }

        putCachedItems(cacheKey, combined)
        combined
    }

    private suspend fun fetchMovieBoxRankingFeed(providerLabel: String): List<CanonicalMedia> = withContext(Dispatchers.IO) {
        val rankingUrl = "https://apig.inmoviebox.com/wefeed-mobile-bff/tab/ranking-list?tabId=0&categoryType=4516404531735022304&page=1&perPage=24"
        val (root, _) = executeMovieBoxRequest(method = "GET", pathOrUrl = rankingUrl) ?: return@withContext emptyList()
        val data = root?.optJSONObject("data") ?: return@withContext emptyList()
        val listArr = data.optJSONArray("subjectList")
            ?: data.optJSONArray("items")
            ?: data.optJSONArray("list")
            ?: return@withContext emptyList()

        val parsed = mutableListOf<CanonicalMedia>()
        for (i in 0 until listArr.length()) {
            val sub = listArr.optJSONObject(i) ?: continue
            val subjectId = sub.optString("subjectId", "").trim()
            val title = sub.optString("title", "").trim()
            if (subjectId.isBlank() || title.isBlank()) continue
            val subjectType = sub.optInt("subjectType", 1)
            val poster = sub.optJSONObject("cover")?.optString("url", "")?.trim().orEmpty()
            val releaseDate = sub.optString("releaseDate", "").trim()
            val year = sub.optString("year", "").ifBlank { releaseDate.take(4) }
            val rating = sub.optString("imdbRatingValue", "0").toDoubleOrNull()
                ?: sub.optDouble("imdbRatingValue", 0.0)
            val country = sub.optString("countryName", "")
            val genreRaw = sub.optString("genre", "")
            val genres = genreRaw.split(",", "/").map { it.trim() }.filter { it.isNotBlank() }
            val mediaType = when {
                genres.any { it.equals("Anime", true) || it.equals("Animation", true) } &&
                    (country.contains("Japan", true) || title.contains("Anime", true)) -> MediaType.ANIME
                subjectType == 2 && (country.contains("Korea", true) || country.contains("China", true)) -> MediaType.DRAMA
                subjectType == 2 -> MediaType.SERIES
                else -> MediaType.MOVIE
            }
            parsed.add(
                CanonicalMedia(
                    id = "mb_$subjectId",
                    type = mediaType,
                    title = title,
                    subtitle = listOf(year, country.ifBlank { providerLabel }).filter { it.isNotBlank() }.joinToString(" • "),
                    overview = sub.optString("description", ""),
                    posterUrl = poster,
                    backdropUrl = poster,
                    year = year,
                    rating = rating,
                    genres = genres,
                    sourceOrigin = providerLabel,
                    studioOrCountry = country
                )
            )
        }
        parsed.distinctBy { it.id }
    }

    /**
     * Fetches real-time Home catalog items directly from Castle TV's encrypted API.
     */
    suspend fun fetchCastleHomeCatalog(
        providerLabel: String = "Castle TV"
    ): List<CanonicalMedia> = coroutineScope {
        val cacheKey = "castle_home_${providerLabel.lowercase()}"
        getCachedItems(cacheKey)?.let { return@coroutineScope it }

        val movieJob = async { searchCastle("Avengers", providerLabel) }
        val dramaJob = async { searchCastle("Love", providerLabel) }
        val animeJob = async { searchCastle("Anime", providerLabel) }
        val seriesJob = async { searchCastle("Season", providerLabel) }

        val combined = (movieJob.await() + seriesJob.await() + dramaJob.await() + animeJob.await())
            .distinctBy { it.id }
            .map { it.copy(sourceOrigin = providerLabel) }

        putCachedItems(cacheKey, combined)
        combined
    }
}
