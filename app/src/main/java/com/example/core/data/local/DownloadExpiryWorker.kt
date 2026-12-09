package com.example.core.data.local

import android.content.Context
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.net.URI
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import org.json.JSONObject

class DownloadExpiryWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        try {
            val db = CorinDatabase.getInstance(applicationContext)
            val dao = db.offlineDownloadDao()
            val expired = dao.getExpired(System.currentTimeMillis())
            expired.forEach { item ->
                deleteDownloadArtifacts(item.localFilePath)
                dao.deleteById(item.id)
            }
            Result.success()
        } catch (e: Exception) {
            Log.w("DownloadExpiryWorker", "Expiry sweep failed: ${e.message}")
            Result.retry()
        }
    }

    companion object {
        private const val UNIQUE_WORK_NAME = "corintv_download_auto_delete_sweep"

        fun deleteDownloadArtifacts(localFilePath: String) {
            if (localFilePath.isBlank()) return
            runCatching {
                val f = File(localFilePath)
                if (f.name == "index.m3u8" && f.parentFile?.name?.startsWith("hls_") == true) {
                    f.parentFile?.deleteRecursively()
                } else {
                    f.delete()
                }
            }
        }

        fun schedulePeriodicSweep(context: Context) {
            val request = PeriodicWorkRequestBuilder<DownloadExpiryWorker>(6, TimeUnit.HOURS).build()
            WorkManager.getInstance(context.applicationContext).enqueueUniquePeriodicWork(
                UNIQUE_WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                request
            )
        }
    }
}

/**
 * Full-file MP4/MKV and real local-segment HLS (.m3u8) Offline Download Manager.
 * - Forwards custom HTTP request headers (Referer, Origin, User-Agent, Authorization)
 * - Auto-sniffs extensionless HLS proxy streams (#EXTM3U / application/vnd.apple.mpegurl)
 * - Supports fMP4 HLS init segments (#EXT-X-MAP) and resolves relative #EXT-X-KEY URIs
 * - Fails cleanly with a helpful message on DASH (.mpd) manifests instead of saving XML as .mp4
 */
class OfflineDownloadManager(
    private val context: Context,
    private val dao: OfflineDownloadDao
) {
    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    fun observeDownloads(profileId: String) = dao.observeForProfile(profileId)

    suspend fun enqueueDownload(
        id: String,
        profileId: String,
        mediaId: String,
        mediaType: String,
        title: String,
        episodeTitle: String,
        posterUrl: String,
        streamUrl: String,
        autoDeleteHours: Long,
        headers: Map<String, String> = emptyMap(),
        resolutionOrder: String = "HIGH_TO_LOW"
    ): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val now = System.currentTimeMillis()
            val autoDeleteAt = if (autoDeleteHours > 0L) {
                now + TimeUnit.HOURS.toMillis(autoDeleteHours)
            } else {
                0L
            }
            val safeName = id.replace(Regex("[^a-zA-Z0-9_\\-]"), "_")
            val downloadsDir = File(context.filesDir, "corintv_offline").apply { mkdirs() }
            val isDashUrl = streamUrl.contains(".mpd", ignoreCase = true)
            val isHlsUrl = streamUrl.contains(".m3u8", ignoreCase = true)

            val initial = OfflineDownloadEntity(
                id = id,
                profileId = profileId,
                mediaId = mediaId,
                mediaType = mediaType,
                title = title,
                episodeTitle = episodeTitle,
                posterUrl = posterUrl,
                streamUrl = streamUrl,
                localFilePath = "",
                status = "DOWNLOADING",
                progressPercent = 2,
                sizeBytes = 0L,
                createdAtMs = now,
                autoDeleteAtMs = autoDeleteAt,
                headersJson = encodeHeaders(headers)
            )
            dao.upsert(initial)

            if (isDashUrl) {
                dao.updateProgress(id, "FAILED", 0, 0L, "")
                return@withContext Result.failure(
                    IllegalStateException("DASH (.mpd) streams cannot be saved directly — pick an HLS or MP4/MKV stream to download.")
                )
            }

            if (isHlsUrl) {
                downloadHlsLocally(
                    id = id,
                    safeName = safeName,
                    downloadsDir = downloadsDir,
                    playlistUrl = streamUrl,
                    headers = headers,
                    resolutionOrder = resolutionOrder
                )
            } else {
                downloadDirectOrSniffed(
                    id = id,
                    safeName = safeName,
                    downloadsDir = downloadsDir,
                    streamUrl = streamUrl,
                    headers = headers,
                    resolutionOrder = resolutionOrder
                )
            }
        } catch (ce: CancellationException) {
            dao.updateProgress(id, "FAILED", 0, 0L, "")
            throw ce
        } catch (e: Exception) {
            Log.w("OfflineDownloadManager", "Download failed for $id: ${e.message}")
            dao.updateProgress(id, "FAILED", 0, 0L, "")
            Result.failure(e)
        }
    }

    private fun buildRequest(url: String, headers: Map<String, String>): Request {
        val customUa = headers.entries.firstOrNull { it.key.equals("User-Agent", ignoreCase = true) }?.value
        val reqBuilder = Request.Builder()
            .url(url)
            .header(
                "User-Agent",
                customUa?.ifBlank { null }
                    ?: "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"
            )
        headers.forEach { (k, v) ->
            if (!k.equals("User-Agent", ignoreCase = true) && k.isNotBlank() && v.isNotBlank()) {
                reqBuilder.header(k, v)
            }
        }
        return reqBuilder.build()
    }

    private suspend fun downloadDirectOrSniffed(
        id: String,
        safeName: String,
        downloadsDir: File,
        streamUrl: String,
        headers: Map<String, String>,
        resolutionOrder: String
    ): Result<Unit> {
        var delegateToHlsUrl: String? = null

        httpClient.newCall(buildRequest(streamUrl, headers)).execute().use { response ->
            if (!response.isSuccessful) {
                dao.updateProgress(id, "FAILED", 0, 0L, "")
                return Result.failure(IllegalStateException("HTTP ${response.code}"))
            }
            val finalUrl = response.request.url.toString()
            val contentType = response.header("Content-Type").orEmpty().lowercase()

            if (isDashContentType(contentType) || finalUrl.contains(".mpd", ignoreCase = true)) {
                dao.updateProgress(id, "FAILED", 0, 0L, "")
                return Result.failure(
                    IllegalStateException("DASH (.mpd) streams cannot be saved directly — pick an HLS or MP4/MKV stream to download.")
                )
            }
            if (isHlsContentType(contentType) || finalUrl.contains(".m3u8", ignoreCase = true)) {
                delegateToHlsUrl = finalUrl
            } else {
                val body = response.body ?: run {
                    dao.updateProgress(id, "FAILED", 0, 0L, "")
                    return Result.failure(IllegalStateException("Empty body"))
                }

                // Peek leading bytes to catch extensionless HLS playlists (#EXTM3U) or DASH XML (<MPD)
                val buffered = BufferedInputStream(body.byteStream(), 32 * 1024)
                buffered.mark(512)
                val probeBuf = ByteArray(256)
                val probeRead = buffered.read(probeBuf)
                val leadingText = if (probeRead > 0) String(probeBuf, 0, probeRead, Charsets.UTF_8) else ""
                buffered.reset()

                if (isHlsMagicText(leadingText)) {
                    delegateToHlsUrl = finalUrl
                } else if (isDashMagicText(leadingText)) {
                    dao.updateProgress(id, "FAILED", 0, 0L, "")
                    return Result.failure(
                        IllegalStateException("DASH (.mpd) streams cannot be saved directly — pick an HLS or MP4/MKV stream to download.")
                    )
                } else {
                    val ext = inferVideoExtension(finalUrl, contentType)
                    val targetFile = File(downloadsDir, "$safeName.$ext")
                    val totalLength = body.contentLength()
                    var downloaded = 0L
                    var lastReportedPct = 2
                    val tempFile = File(targetFile.parentFile, "${targetFile.name}.part")

                    buffered.use { input ->
                        FileOutputStream(tempFile).use { output ->
                            val buffer = ByteArray(128 * 1024)
                            while (true) {
                                val read = input.read(buffer)
                                if (read == -1) break
                                output.write(buffer, 0, read)
                                downloaded += read
                                val pct = if (totalLength > 0L) {
                                    ((downloaded * 100L) / totalLength).toInt().coerceIn(2, 99)
                                } else {
                                    (lastReportedPct + 3).coerceAtMost(95)
                                }
                                if (pct - lastReportedPct >= 4) {
                                    lastReportedPct = pct
                                    dao.updateProgress(id, "DOWNLOADING", pct, downloaded, tempFile.absolutePath)
                                }
                            }
                        }
                    }
                    if (targetFile.exists()) targetFile.delete()
                    tempFile.renameTo(targetFile)
                    dao.updateProgress(id, "COMPLETED", 100, downloaded, targetFile.absolutePath)
                    return Result.success(Unit)
                }
            }
        }

        val hlsUrl = delegateToHlsUrl ?: streamUrl
        return downloadHlsLocally(
            id = id,
            safeName = safeName,
            downloadsDir = downloadsDir,
            playlistUrl = hlsUrl,
            headers = headers,
            resolutionOrder = resolutionOrder
        )
    }

    /**
     * Resolves HLS master -> media playlist, downloads every segment (and optional #EXT-X-MAP init segment)
     * locally into hls_<id>/, and writes a local index.m3u8 playable offline in Media3 ExoPlayer.
     */
    private suspend fun downloadHlsLocally(
        id: String,
        safeName: String,
        downloadsDir: File,
        playlistUrl: String,
        headers: Map<String, String>,
        resolutionOrder: String = "HIGH_TO_LOW"
    ): Result<Unit> {
        val hlsDir = File(downloadsDir, "hls_$safeName").apply {
            if (exists()) deleteRecursively()
            mkdirs()
        }

        val initialText = fetchText(playlistUrl, headers)
            ?: return Result.failure(IllegalStateException("Could not load HLS playlist"))

        var mediaPlaylistUrl = playlistUrl
        var mediaPlaylistText = initialText

        // If master playlist (#EXT-X-STREAM-INF), select the best variant matching user's unrestricted High->Low or Low->High preference
        if (initialText.contains("#EXT-X-STREAM-INF")) {
            val variantUrl = pickBestHlsVariant(playlistUrl, initialText, resolutionOrder)
            if (variantUrl != null) {
                val variantText = fetchText(variantUrl, headers)
                if (variantText != null) {
                    mediaPlaylistUrl = variantUrl
                    mediaPlaylistText = variantText
                }
            }
        }

        val lines = mediaPlaylistText.lines()
        val rewrittenLines = lines.toMutableList()
        val segmentIndices = mutableListOf<Pair<Int, String>>()
        var totalBytes = 0L

        lines.forEachIndexed { idx, line ->
            val trimmed = line.trim()
            when {
                trimmed.startsWith("#EXT-X-MAP", ignoreCase = true) -> {
                    val uriMatch = Regex("URI=\"([^\"]+)\"").find(trimmed)
                    val rawMapUri = uriMatch?.groupValues?.getOrNull(1)
                    if (!rawMapUri.isNullOrBlank()) {
                        val absMapUrl = resolveRelativeUrl(mediaPlaylistUrl, rawMapUri)
                        val initFileName = "init_$idx.mp4"
                        val initFile = File(hlsDir, initFileName)
                        val initBytes = downloadBytesToFile(absMapUrl, initFile, headers)
                        if (initBytes > 0L) {
                            totalBytes += initBytes
                            rewrittenLines[idx] = trimmed.replace("URI=\"$rawMapUri\"", "URI=\"$initFileName\"")
                        }
                    }
                }
                trimmed.startsWith("#EXT-X-KEY", ignoreCase = true) -> {
                    val uriMatch = Regex("URI=\"([^\"]+)\"").find(trimmed)
                    val rawKeyUri = uriMatch?.groupValues?.getOrNull(1)
                    if (!rawKeyUri.isNullOrBlank() && !rawKeyUri.startsWith("http://", true) && !rawKeyUri.startsWith("https://", true)) {
                        val absKeyUrl = resolveRelativeUrl(mediaPlaylistUrl, rawKeyUri)
                        rewrittenLines[idx] = trimmed.replace("URI=\"$rawKeyUri\"", "URI=\"$absKeyUrl\"")
                    }
                }
                trimmed.isNotEmpty() && !trimmed.startsWith("#") -> {
                    segmentIndices.add(idx to resolveRelativeUrl(mediaPlaylistUrl, trimmed))
                }
            }
        }

        if (segmentIndices.isEmpty()) {
            val localIndex = File(hlsDir, "index.m3u8")
            localIndex.writeText(rewrittenLines.joinToString("\n"))
            dao.updateProgress(id, "COMPLETED", 100, totalBytes + localIndex.length(), localIndex.absolutePath)
            return Result.success(Unit)
        }

        // Parallel 4-worker segment downloader for 4x faster HLS offline saves
        val semaphore = Semaphore(4)
        val completedCount = AtomicInteger(0)
        val accumulatedBytes = AtomicLong(totalBytes)
        val lastPct = AtomicInteger(2)
        val localIndexPath = File(hlsDir, "index.m3u8").absolutePath

        val segResults = coroutineScope {
            segmentIndices.mapIndexed { segPos, (lineIdx, segUrl) ->
                async(Dispatchers.IO) {
                    semaphore.withPermit {
                        val segExt = if (segUrl.contains(".m4s", true) || segUrl.contains(".mp4", true)) "m4s" else "ts"
                        val segFileName = "seg_${segPos.toString().padStart(5, '0')}.$segExt"
                        val segFile = File(hlsDir, segFileName)
                        var bytes = downloadBytesToFile(segUrl, segFile, headers)
                        if (bytes <= 0L) {
                            // 1 automatic retry for transient segment hiccups
                            bytes = downloadBytesToFile(segUrl, segFile, headers)
                        }
                        if (bytes <= 0L) {
                            return@withPermit Triple(lineIdx, "", -1L)
                        }
                        val newTotal = accumulatedBytes.addAndGet(bytes)
                        val done = completedCount.incrementAndGet()
                        val pct = ((done * 98) / segmentIndices.size).coerceIn(2, 99)
                        val prev = lastPct.get()
                        if (pct - prev >= 4 && lastPct.compareAndSet(prev, pct)) {
                            dao.updateProgress(id, "DOWNLOADING", pct, newTotal, localIndexPath)
                        }
                        Triple(lineIdx, segFileName, bytes)
                    }
                }
            }.awaitAll()
        }

        if (segResults.any { it.third <= 0L }) {
            hlsDir.deleteRecursively()
            dao.updateProgress(id, "FAILED", 0, 0L, "")
            return Result.failure(IllegalStateException("Failed downloading HLS segments"))
        }

        segResults.forEach { (lineIdx, segFileName, _) ->
            rewrittenLines[lineIdx] = segFileName
        }

        val finalBytes = accumulatedBytes.get()
        val localIndex = File(hlsDir, "index.m3u8")
        localIndex.writeText(rewrittenLines.joinToString("\n"))
        dao.updateProgress(id, "COMPLETED", 100, finalBytes + localIndex.length(), localIndex.absolutePath)
        return Result.success(Unit)
    }

    private fun fetchText(url: String, headers: Map<String, String>): String? {
        return httpClient.newCall(buildRequest(url, headers)).execute().use { resp ->
            if (!resp.isSuccessful) null else resp.body?.string()
        }
    }

    private fun downloadBytesToFile(url: String, target: File, headers: Map<String, String>): Long {
        return httpClient.newCall(buildRequest(url, headers)).execute().use { resp ->
            if (!resp.isSuccessful) return -1L
            val body = resp.body ?: return -1L
            var copied = 0L
            body.byteStream().use { input ->
                FileOutputStream(target).use { output ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n == -1) break
                        output.write(buf, 0, n)
                        copied += n
                    }
                }
            }
            copied
        }
    }

    suspend fun removeDownload(id: String) = withContext(Dispatchers.IO) {
        val existing = dao.getById(id)
        if (existing != null) {
            DownloadExpiryWorker.deleteDownloadArtifacts(existing.localFilePath)
        }
        dao.deleteById(id)
    }

    suspend fun runManualExpirySweep(): Int = withContext(Dispatchers.IO) {
        val expired = dao.getExpired(System.currentTimeMillis())
        expired.forEach { item ->
            DownloadExpiryWorker.deleteDownloadArtifacts(item.localFilePath)
            dao.deleteById(item.id)
        }
        expired.size
    }

    companion object {
        fun encodeHeaders(headers: Map<String, String>): String {
            if (headers.isEmpty()) return ""
            return runCatching {
                JSONObject().apply {
                    headers.forEach { (k, v) ->
                        if (k.isNotBlank() && v.isNotBlank()) put(k, v)
                    }
                }.toString()
            }.getOrDefault("")
        }

        fun decodeHeaders(raw: String): Map<String, String> {
            if (raw.isBlank()) return emptyMap()
            return runCatching {
                val obj = JSONObject(raw)
                val out = linkedMapOf<String, String>()
                val keys = obj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val v = obj.optString(k)
                    if (k.isNotBlank() && v.isNotBlank()) out[k] = v
                }
                out
            }.getOrDefault(emptyMap())
        }

        fun isHlsContentType(contentType: String): Boolean {
            val lower = contentType.lowercase()
            return lower.contains("mpegurl") || lower.contains("m3u8")
        }

        fun isDashContentType(contentType: String): Boolean =
            contentType.lowercase().contains("dash+xml")

        fun isHlsMagicText(leading: String): Boolean =
            leading.trimStart('\uFEFF', ' ', '\r', '\n', '\t').startsWith("#EXTM3U")

        fun isDashMagicText(leading: String): Boolean {
            val clean = leading.trimStart('\uFEFF', ' ', '\r', '\n', '\t')
            return clean.contains("<MPD", ignoreCase = true)
        }

        fun inferVideoExtension(url: String, contentType: String): String {
            val lowerUrl = url.lowercase()
            val lowerType = contentType.lowercase()
            return when {
                lowerType.contains("matroska") || lowerUrl.contains(".mkv") -> "mkv"
                lowerType.contains("webm") || lowerUrl.contains(".webm") -> "webm"
                lowerType.contains("mp2t") || lowerUrl.contains(".ts") -> "ts"
                else -> "mp4"
            }
        }

        fun resolveRelativeUrl(baseUrl: String, relativeOrAbsolute: String): String {
            if (relativeOrAbsolute.startsWith("http://", true) ||
                relativeOrAbsolute.startsWith("https://", true)
            ) {
                return relativeOrAbsolute
            }
            return runCatching {
                URI(baseUrl).resolve(relativeOrAbsolute).toString()
            }.getOrElse {
                val baseDir = baseUrl.substringBeforeLast('/')
                "$baseDir/${relativeOrAbsolute.trimStart('/')}"
            }
        }

        private data class HlsVariantCandidate(
            val uri: String,
            val height: Int,
            val bandwidth: Long
        )

        fun pickBestHlsVariant(
            masterUrl: String,
            masterContent: String,
            resolutionOrder: String = "HIGH_TO_LOW"
        ): String? {
            val lines = masterContent.lines()
            val variants = mutableListOf<HlsVariantCandidate>()
            var i = 0
            while (i < lines.size) {
                val line = lines[i].trim()
                if (line.startsWith("#EXT-X-STREAM-INF")) {
                    val bw = Regex("BANDWIDTH=(\\d+)").find(line)?.groupValues?.getOrNull(1)?.toLongOrNull() ?: 0L
                    val resHeight = Regex("RESOLUTION=\\d+x(\\d+)").find(line)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
                    val nextLine = lines.getOrNull(i + 1)?.trim().orEmpty()
                    if (nextLine.isNotEmpty() && !nextLine.startsWith("#")) {
                        val inferredHeight = if (resHeight > 0) {
                            resHeight
                        } else when {
                            bw >= 18_000_000L -> 4320
                            bw >= 6_000_000L -> 2160
                            bw >= 2_500_000L -> 1080
                            bw >= 1_200_000L -> 720
                            bw >= 500_000L -> 480
                            bw > 0L -> 360
                            else -> 720
                        }
                        variants.add(
                            HlsVariantCandidate(
                                uri = resolveRelativeUrl(masterUrl, nextLine),
                                height = inferredHeight,
                                bandwidth = bw
                            )
                        )
                    }
                }
                i++
            }
            if (variants.isEmpty()) return null
            val isLowToHigh = resolutionOrder.equals("LOW_TO_HIGH", ignoreCase = true)
            val chosen = if (isLowToHigh) {
                variants.minWithOrNull(compareBy<HlsVariantCandidate> { it.height }.thenBy { it.bandwidth })
            } else {
                variants.maxWithOrNull(compareBy<HlsVariantCandidate> { it.height }.thenBy { it.bandwidth })
            }
            return chosen?.uri
        }
    }
}
