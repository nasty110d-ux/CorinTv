package com.example.core.sources

import android.util.Log
import com.example.core.model.IptvChannel
import com.example.core.security.SafeUrlValidator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import java.util.concurrent.TimeUnit

data class ReadOnlyRepoSummary(
    val name: String,
    val description: String,
    val iconUrl: String,
    val extensionCount: Int,
    val manifestUrl: String,
    val complianceNote: String,
    val entryNames: List<String> = emptyList()
)

data class AddonListEntry(
    val name: String,
    val manifestUrl: String,
    val description: String = ""
)

/**
 * Play-Safe Wider Providers Engine:
 * - Short-code resolver for quick setup (cinemeta, opensubtitles, radio, iptv-in, iptv-us, etc.)
 * - Xtream Codes IPTV API (player_api.php live streams -> playable HLS/TS channels)
 * - Public Live Radio (Radio-Browser JSON API) & Podcast RSS XML feed parser
 * - Multi-Addon JSON directory list parser
 * - Read-Only Repo Metadata Inspector (displays name, icon, count for .cs3 repo JSONs without executing binaries)
 */
class WiderProvidersEngine(
    private val allowLegacyHttpProvider: () -> Boolean = { false }
) {

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(18, TimeUnit.SECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        .build()

    companion object {
        val SHORT_CODES: Map<String, Pair<String, String>> = mapOf(
            "nuvio" to ("NuvioPlugin Directory" to "https://raw.githubusercontent.com/NuvioPlugin/All-in-One-Nuvio/refs/heads/main/manifest.json"),
            "nuvioplugin" to ("NuvioPlugin Directory" to "https://nuvioplugin.com/"),
            "nuvioplugin.com" to ("NuvioPlugin Directory" to "https://nuvioplugin.com/"),
            "cloudstream" to ("CloudStreamRepo Directory" to "https://raw.githubusercontent.com/phisher98/cloudstream-extensions-phisher/refs/heads/builds/repo.json"),
            "cloudstreamrepo" to ("CloudStreamRepo Directory" to "https://cloudstreamrepo.com/"),
            "cloudstreamrepo.com" to ("CloudStreamRepo Directory" to "https://cloudstreamrepo.com/"),
            "cinemeta" to ("Cinemeta Catalog" to "https://v3-cinemeta.strem.io/manifest.json"),
            "opensubtitles" to ("OpenSubtitles v3" to "https://opensubtitles-v3.strem.io/manifest.json"),
            "opensubs" to ("OpenSubtitles v3" to "https://opensubtitles-v3.strem.io/manifest.json"),
            "radio" to ("Global Live Radio" to "https://de1.api.radio-browser.info/json/stations/topvote/24"),
            "iptv-in" to ("India Free TV" to "https://iptv-org.github.io/iptv/countries/in.m3u"),
            "iptv-us" to ("United States Free TV" to "https://iptv-org.github.io/iptv/countries/us.m3u"),
            "iptv-uk" to ("United Kingdom Free TV" to "https://iptv-org.github.io/iptv/countries/gb.m3u"),
            "iptv-my" to ("Malaysia Free TV" to "https://iptv-org.github.io/iptv/countries/my.m3u"),
            "iptv-sg" to ("Singapore Free TV" to "https://iptv-org.github.io/iptv/countries/sg.m3u"),
            "iptv-jp" to ("Japan Free TV" to "https://iptv-org.github.io/iptv/countries/jp.m3u"),
            "iptv-kr" to ("South Korea Free TV" to "https://iptv-org.github.io/iptv/countries/kr.m3u")
        )

        fun resolveShortCode(rawInput: String): Pair<String, String>? {
            val clean = rawInput.trim().lowercase().removePrefix("@").removePrefix("https://").removePrefix("http://").removePrefix("www.").trimEnd('/')
            return SHORT_CODES[clean] ?: SHORT_CODES[rawInput.trim().lowercase().removePrefix("@")]
        }

        fun extractXtreamCredentials(rawUrl: String): Triple<String, String, String>? {
            return runCatching {
                val uri = URI(rawUrl.trim())
                val scheme = uri.scheme ?: "http"
                val host = uri.host ?: return null
                val portPart = if (uri.port > 0) ":${uri.port}" else ""
                val base = "$scheme://$host$portPart"
                val params = (uri.query ?: "")
                    .split("&")
                    .mapNotNull { kv ->
                        val idx = kv.indexOf('=')
                        if (idx > 0) kv.substring(0, idx).lowercase() to kv.substring(idx + 1) else null
                    }
                    .toMap()
                val user = params["username"] ?: params["user"] ?: return null
                val pass = params["password"] ?: params["pass"] ?: return null
                Triple(base, user, pass)
            }.getOrNull()
        }

        fun parseXtreamLiveStreamsJson(
            rawJson: String,
            baseUrl: String,
            username: String,
            password: String,
            sourceName: String
        ): List<IptvChannel> {
            return runCatching {
                val arr = JSONArray(rawJson)
                val out = mutableListOf<IptvChannel>()
                for (i in 0 until minOf(arr.length(), 150)) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val streamId = obj.optInt("stream_id", -1)
                    if (streamId <= 0) continue
                    val name = obj.optString("name", "Channel $streamId").ifBlank { "Channel $streamId" }
                    val icon = obj.optString("stream_icon", "")
                    val catId = obj.optString("category_id", "Live")
                    val hlsUrl = "${baseUrl.trimEnd('/')}/live/$username/$password/$streamId.m3u8"
                    out.add(
                        IptvChannel(
                            id = "xtream_${sourceName.hashCode()}_$streamId",
                            name = name,
                            streamUrl = hlsUrl,
                            logoUrl = icon,
                            groupTitle = "Xtream #$catId",
                            currentProgram = "Live Broadcast",
                            playlistName = sourceName
                        )
                    )
                }
                out
            }.getOrDefault(emptyList())
        }

        fun parseRadioBrowserJson(rawJson: String, sourceName: String = "Live Radio"): List<IptvChannel> {
            return runCatching {
                val arr = JSONArray(rawJson)
                val out = mutableListOf<IptvChannel>()
                for (i in 0 until minOf(arr.length(), 40)) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val url = obj.optString("url_resolved", obj.optString("url", "")).trim()
                    if (!url.startsWith("http://") && !url.startsWith("https://")) continue
                    val name = obj.optString("name", "").trim().ifBlank { continue }
                    val favicon = obj.optString("favicon", "")
                    val tags = obj.optString("tags", "").split(",").firstOrNull()?.trim().orEmpty()
                    val country = obj.optString("countrycode", "")
                    out.add(
                        IptvChannel(
                            id = "radio_${url.hashCode()}",
                            name = name,
                            streamUrl = url,
                            logoUrl = favicon,
                            groupTitle = listOf("Radio", country, tags).filter { it.isNotBlank() }.joinToString(" · "),
                            currentProgram = "Live Audio Radio",
                            playlistName = sourceName
                        )
                    )
                }
                out
            }.getOrDefault(emptyList())
        }

        fun parsePodcastRssXml(rawXml: String, sourceName: String): List<IptvChannel> {
            val out = mutableListOf<IptvChannel>()
            val itemRegex = Regex("<item>([\\s\\S]*?)</item>", RegexOption.IGNORE_CASE)
            val titleRegex = Regex("<title>(?:<!\\[CDATA\\[)?(.*?)(?:\\]\\]>)?</title>", RegexOption.IGNORE_CASE)
            val enclosureRegex = Regex("<enclosure[^>]*url=[\"']([^\"']+)[\"']", RegexOption.IGNORE_CASE)
            itemRegex.findAll(rawXml).take(30).forEachIndexed { idx, match ->
                val block = match.groupValues[1]
                val url = enclosureRegex.find(block)?.groupValues?.getOrNull(1)?.trim().orEmpty()
                if (url.startsWith("http://") || url.startsWith("https://")) {
                    val title = titleRegex.find(block)?.groupValues?.getOrNull(1)?.trim()
                        ?.ifBlank { "$sourceName Episode ${idx + 1}" }
                        ?: "$sourceName Episode ${idx + 1}"
                    out.add(
                        IptvChannel(
                            id = "rss_${url.hashCode()}",
                            name = title,
                            streamUrl = url,
                            groupTitle = "Podcast",
                            currentProgram = sourceName,
                            playlistName = sourceName
                        )
                    )
                }
            }
            return out
        }

        fun parseAddonDirectoryList(rawJson: String): List<AddonListEntry> {
            return runCatching {
                val trimmed = rawJson.trim()
                val arr = when {
                    trimmed.startsWith("[") -> JSONArray(trimmed)
                    trimmed.startsWith("{") -> {
                        val obj = JSONObject(trimmed)
                        obj.optJSONArray("addons")
                            ?: obj.optJSONArray("manifests")
                            ?: obj.optJSONArray("items")
                            ?: return emptyList()
                    }
                    else -> return emptyList()
                }
                val out = mutableListOf<AddonListEntry>()
                for (i in 0 until arr.length()) {
                    when (val el = arr.opt(i)) {
                        is String -> {
                            val clean = SmartLinkClassifier.sanitizeUrl(el)
                            if (clean.contains("manifest.json", true)) {
                                out.add(AddonListEntry(name = "Stremio Add-on ${i + 1}", manifestUrl = clean))
                            }
                        }
                        is JSONObject -> {
                            val url = el.optString("transportUrl", el.optString("url", el.optString("manifestUrl", "")))
                            val clean = SmartLinkClassifier.sanitizeUrl(url)
                            if (clean.isNotBlank()) {
                                val manifest = el.optJSONObject("manifest")
                                val name = manifest?.optString("name")?.ifBlank { null }
                                    ?: el.optString("name", "Stremio Add-on ${i + 1}")
                                val desc = manifest?.optString("description").orEmpty()
                                    .ifBlank { el.optString("description", "") }
                                out.add(AddonListEntry(name = name, manifestUrl = clean, description = desc))
                            }
                        }
                    }
                }
                out
            }.getOrDefault(emptyList())
        }

        fun parsePluginListEntryNames(rawJson: String): List<String> {
            return runCatching {
                val arr = JSONArray(rawJson.trim())
                val names = mutableListOf<String>()
                for (i in 0 until minOf(arr.length(), 150)) {
                    val item = arr.optJSONObject(i) ?: continue
                    val n = item.optString("name", item.optString("internalName", "")).trim()
                    if (n.isNotBlank()) names.add(n)
                }
                names.distinct()
            }.getOrDefault(emptyList())
        }

        fun parseReadOnlyRepoJson(rawJson: String, manifestUrl: String): ReadOnlyRepoSummary? {
            return runCatching {
                val trimmed = rawJson.trim()
                if (trimmed.startsWith("[")) {
                    val names = parsePluginListEntryNames(trimmed)
                    val total = runCatching { JSONArray(trimmed).length() }.getOrDefault(names.size)
                    return ReadOnlyRepoSummary(
                        name = "Extension List",
                        description = "$total listed extensions",
                        iconUrl = "",
                        extensionCount = total,
                        manifestUrl = manifestUrl,
                        complianceNote = "Browse the extensions listed inside this repository.",
                        entryNames = names
                    )
                }
                val obj = JSONObject(trimmed)
                val name = obj.optString("name", "External Repository").ifBlank { "External Repository" }
                val desc = obj.optString("description", "Extension catalog").ifBlank { "Extension catalog" }
                val icon = obj.optString("iconUrl", obj.optString("logo", ""))
                val lists = obj.optJSONArray("pluginLists") ?: obj.optJSONArray("plugin_lists")
                val scrapers = obj.optJSONArray("scrapers")
                    ?: obj.optJSONArray("providers")
                    ?: obj.optJSONArray("plugins")
                val scraperNames = mutableListOf<String>()
                if (scrapers != null) {
                    for (i in 0 until minOf(scrapers.length(), 150)) {
                        val el = scrapers.opt(i)
                        val entryName = when (el) {
                            is JSONObject -> el.optString("name", el.optString("id", "")).trim()
                            is String -> el.trim()
                            else -> ""
                        }
                        if (entryName.isNotBlank()) scraperNames.add(entryName)
                    }
                }
                val count = when {
                    lists != null -> lists.length()
                    scrapers != null -> scrapers.length()
                    else -> 0
                }
                val isNuvioScript = scrapers != null && lists == null
                val note = if (isNuvioScript) {
                    "Nuvio repository loaded into the Extension Market for browsing and organizing."
                } else {
                    "CloudStream repository loaded into the Extension Market for browsing and organizing."
                }
                ReadOnlyRepoSummary(
                    name = name,
                    description = desc,
                    iconUrl = icon,
                    extensionCount = count,
                    manifestUrl = manifestUrl,
                    complianceNote = note,
                    entryNames = scraperNames.distinct()
                )
            }.getOrNull()
        }
    }

    suspend fun fetchXtreamChannels(rawUrl: String, sourceName: String): List<IptvChannel> =
        withContext(Dispatchers.IO) {
            val creds = extractXtreamCredentials(rawUrl) ?: return@withContext emptyList()
            val (base, user, pass) = creds
            val apiUrl = "$base/player_api.php?username=$user&password=$pass&action=get_live_streams"
            val body = getText(apiUrl) ?: return@withContext emptyList()
            parseXtreamLiveStreamsJson(body, base, user, pass, sourceName)
        }

    suspend fun fetchRadioOrPodcast(url: String, sourceName: String): List<IptvChannel> =
        withContext(Dispatchers.IO) {
            val body = getText(url) ?: return@withContext emptyList()
            val trimmed = body.trim()
            if (trimmed.startsWith("[") || trimmed.startsWith("{")) {
                parseRadioBrowserJson(trimmed, sourceName)
            } else {
                parsePodcastRssXml(trimmed, sourceName)
            }
        }

    suspend fun fetchAddonDirectoryList(url: String): List<AddonListEntry> =
        withContext(Dispatchers.IO) {
            val clean = SmartLinkClassifier.sanitizeUrl(url)
            val body = getText(clean) ?: return@withContext emptyList()
            parseAddonDirectoryList(body)
        }

    suspend fun inspectReadOnlyRepo(url: String): ReadOnlyRepoSummary? = withContext(Dispatchers.IO) {
        val clean = SmartLinkClassifier.sanitizeUrl(url)
        val lower = clean.lowercase()
        val effectiveUrl = when {
            lower.contains("nuvioplugin.com") -> ExtensionMarketEngine.DEFAULT_NUVIO_MANIFEST_URL
            lower.contains("cloudstreamrepo.com") || lower.contains("cloudstreamrepos.com") -> ExtensionMarketEngine.DEFAULT_CLOUDSTREAM_REPO_URL
            else -> clean
        }
        val text = getText(effectiveUrl) ?: getText(clean) ?: return@withContext null
        val summary = parseReadOnlyRepoJson(text, clean) ?: return@withContext null
        val finalSummary = when {
            lower.contains("nuvioplugin.com") -> summary.copy(
                name = "NuvioPlugin Directory (nuvioplugin.com)",
                description = "Community Nuvio stream providers from nuvioplugin.com"
            )
            lower.contains("cloudstreamrepo") -> summary.copy(
                name = "CloudStreamRepo Directory (cloudstreamrepo.com)",
                description = "Community CloudStream providers from cloudstreamrepo.com"
            )
            else -> summary
        }
        // Optionally read extension names from the first pluginList JSON array (read-only metadata ONLY, NEVER downloading .cs3 binaries!)
        val rootObj = runCatching { JSONObject(text) }.getOrNull()
        val pluginLists = rootObj?.optJSONArray("pluginLists") ?: rootObj?.optJSONArray("plugin_lists")
        val firstListUrl = pluginLists?.optString(0)?.takeIf { it.startsWith("http") && it.endsWith(".json", true) }
        if (firstListUrl != null) {
            val listText = getText(firstListUrl)?.trim()
            if (listText != null && listText.startsWith("[")) {
                val names = parsePluginListEntryNames(listText)
                val totalCount = runCatching { JSONArray(listText).length() }.getOrDefault(names.size)
                return@withContext finalSummary.copy(
                    extensionCount = totalCount.coerceAtLeast(finalSummary.extensionCount),
                    entryNames = names.ifEmpty { finalSummary.entryNames }
                )
            }
        }
        finalSummary
    }

    private fun getText(url: String): String? {
        val allowHttp = allowLegacyHttpProvider()
        val validation = SafeUrlValidator.validateRemoteUrl(url, allowCleartextHttp = allowHttp)
        if (!validation.allowed) {
            Log.w("WiderProvidersEngine", "Blocked URL ${SafeUrlValidator.redactUrlForLogging(url)}: ${validation.reason}")
            return null
        }
        return try {
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", "CorinTv/1.0 (Android)")
                .build()
            SafeUrlValidator.executeWithValidatedRedirects(
                client = httpClient,
                initialRequest = req,
                allowCleartextHttp = allowHttp
            ).use { resp ->
                if (!resp.isSuccessful) null else SafeUrlValidator.readBoundedText(resp.body, maxBytes = 4L * 1024L * 1024L)
            }
        } catch (e: Exception) {
            Log.w("WiderProvidersEngine", "HTTP fetch failed for ${SafeUrlValidator.redactUrlForLogging(url)}: ${e.message}")
            null
        }
    }
}
