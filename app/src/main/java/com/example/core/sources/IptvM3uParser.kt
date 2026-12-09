package com.example.core.sources

import android.util.Log
import com.example.core.model.IptvChannel
import com.example.core.security.SafeUrlValidator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

class IptvM3uParser(
    private val allowLegacyHttpProvider: () -> Boolean = { false }
) {

    private val client = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(18, TimeUnit.SECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        .build()

    /**
     * Verified open-access live/continuous HLS showcase channels so Live TV Space
     * delivers immediate, real HLS playback before any external M3U playlist is added.
     */
    fun builtInOpenChannels(): List<IptvChannel> = listOf(
        IptvChannel(
            id = "open_live_mux",
            name = "Corin Cinema 24/7",
            streamUrl = "https://test-streams.mux.dev/x36xhzz/x36xhzz.m3u8",
            groupTitle = "Movies",
            currentProgram = "Now Playing • Big Buck Bunny (HD)",
            playlistName = "Corin Live"
        ),
        IptvChannel(
            id = "open_live_sintel",
            name = "Open Theater HD",
            streamUrl = "https://bitdash-a.akamaihd.net/content/sintel/hls/playlist.m3u8",
            groupTitle = "Movies",
            currentProgram = "Now Playing • Sintel (Multi-Audio)",
            playlistName = "Corin Live"
        ),
        IptvChannel(
            id = "open_live_tears",
            name = "Sci-Fi Premiere",
            streamUrl = "https://demo.unified-streaming.com/k8s/features/stable/video/tears-of-steel/tears-of-steel.ism/.m3u8",
            groupTitle = "Sci-Fi",
            currentProgram = "Now Playing • Tears of Steel (4K)",
            playlistName = "Corin Live"
        ),
        IptvChannel(
            id = "open_live_bipbop",
            name = "Studio Showcase",
            streamUrl = "https://devstreaming-cdn.apple.com/videos/streaming/examples/img_bipbop_adv_example_fmp4/master.m3u8",
            groupTitle = "Documentary",
            currentProgram = "Live Broadcast • Multi-Track HD",
            playlistName = "Corin Live"
        ),
        IptvChannel(
            id = "open_live_tos_dash",
            name = "Global Stream Live",
            streamUrl = "https://cph-p2p-msl.akamaized.net/hls/live/2000341/test/master.m3u8",
            groupTitle = "Live",
            currentProgram = "24/7 Low-Latency Broadcast",
            playlistName = "Corin Live"
        )
    )

    suspend fun fetchAndParsePlaylist(playlistUrl: String, playlistName: String): List<IptvChannel> =
        withContext(Dispatchers.IO) {
            val cleanUrl = playlistUrl.trim()
            val allowHttp = allowLegacyHttpProvider()
            val validation = SafeUrlValidator.validateRemoteUrl(cleanUrl, allowCleartextHttp = allowHttp)
            if (!validation.allowed) {
                Log.w("IptvM3uParser", "Blocked M3U URL ${SafeUrlValidator.redactUrlForLogging(cleanUrl)}: ${validation.reason}")
                return@withContext emptyList()
            }
            try {
                val request = Request.Builder()
                    .url(cleanUrl)
                    .header("User-Agent", "CorinTv/1.0 (Android IPTV)")
                    .build()
                SafeUrlValidator.executeWithValidatedRedirects(
                    client = client,
                    initialRequest = request,
                    allowCleartextHttp = allowHttp
                ).use { response ->
                    if (!response.isSuccessful) return@withContext emptyList()
                    val body = SafeUrlValidator.readBoundedText(response.body, maxBytes = 6L * 1024L * 1024L)
                    if (body.isBlank()) return@withContext emptyList()
                    parseM3uContent(body, playlistName)
                }
            } catch (e: Exception) {
                Log.w("IptvM3uParser", "Failed to fetch M3U ${SafeUrlValidator.redactUrlForLogging(cleanUrl)}: ${e.message}")
                emptyList()
            }
        }

    fun parseM3uContent(content: String, playlistName: String): List<IptvChannel> {
        val lines = content.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
        val channels = mutableListOf<IptvChannel>()
        var pendingName = ""
        var pendingLogo = ""
        var pendingGroup = "General"
        var pendingTvgId = ""

        val logoRegex = Regex("""tvg-logo="([^"]*)"""")
        val groupRegex = Regex("""group-title="([^"]*)"""")
        val idRegex = Regex("""tvg-id="([^"]*)"""")

        for (line in lines) {
            when {
                line.startsWith("#EXTINF", ignoreCase = true) -> {
                    pendingName = line.substringAfterLast(',', "").trim().ifBlank { "Live Channel" }
                    pendingLogo = logoRegex.find(line)?.groupValues?.getOrNull(1).orEmpty()
                    pendingGroup = groupRegex.find(line)?.groupValues?.getOrNull(1)
                        ?.ifBlank { "General" } ?: "General"
                    pendingTvgId = idRegex.find(line)?.groupValues?.getOrNull(1).orEmpty()
                }
                !line.startsWith("#") && (line.startsWith("http://") || line.startsWith("https://")) -> {
                    val idx = channels.size
                    channels.add(
                        IptvChannel(
                            id = "iptv_${playlistName.hashCode()}_$idx",
                            name = pendingName.ifBlank { "Channel ${idx + 1}" },
                            streamUrl = line,
                            logoUrl = pendingLogo,
                            groupTitle = pendingGroup,
                            tvgId = pendingTvgId,
                            currentProgram = "Live • $pendingGroup",
                            playlistName = playlistName
                        )
                    )
                    pendingName = ""
                    pendingLogo = ""
                    pendingGroup = "General"
                    pendingTvgId = ""
                    if (channels.size >= 250) break
                }
            }
        }
        return channels
    }
}
