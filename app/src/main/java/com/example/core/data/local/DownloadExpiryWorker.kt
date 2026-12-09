package com.example.core.data.local

import android.content.Context
import android.util.Log
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.core.security.SafeUrlValidator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.URI
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.coroutineContext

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
                    File(f.parentFile, "${f.name}.part").takeIf { it.exists() }?.delete()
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

enum class HlsKeySupport {
    NONE,
    AES_128_LOCALIZABLE,
    DRM_UNSUPPORTED
}

/**
 * Persistent WorkManager-backed Offline Download Manager for MP4/MKV and HLS (.m3u8) streams.
 * - Schedules background WorkManager jobs that survive ViewModel & screen lifecycle
 * - Validates every URL and redirect via SafeUrlValidator
 * - Supports resumable HTTP Range (206) direct downloads with atomic .part finalization
 * - Downloads AES-128 HLS decryption keys locally; cleanly refuses DRM / SAMPLE-AES streams
 * - Verifies downloaded media integrity before marking COMPLETED
 * - Reconciles orphaned QUEUED/DOWNLOADING rows on startup
 */
class OfflineDownloadManager(
    private val context: Context,
    private val dao: OfflineDownloadDao,
    private val allowLegacyHttpProvider: () -> Boolean = { false }
) {
    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        .build()

    fun observeDownloads(profileId: String) = dao.observeForProfile(profileId)

    /**
     * Persists a QUEUED download record in Room and schedules a persistent WorkManager job.
     */
    suspend fun scheduleDownload(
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
            val allowHttp = allowLegacyHttpProvider()
            val validation = SafeUrlValidator.validateRemoteUrl(streamUrl, allowCleartextHttp = allowHttp)
            if (!validation.allowed) {
                return@withContext Result.failure(
                    IllegalStateException(validation.reason ?: "Blocked download URL")
                )
            }
            if (streamUrl.contains(".mpd", ignoreCase = true)) {
                return@withContext Result.failure(
                    IllegalStateException("DASH (.mpd) streams cannot be saved directly — pick an HLS or MP4/MKV stream.")
                )
            }

            val now = System.currentTimeMillis()
            val autoDeleteAt = if (autoDeleteHours > 0L) {
                now + TimeUnit.HOURS.toMillis(autoDeleteHours)
            } else {
                0L
            }

            val existing = dao.getById(id)
            val initial = OfflineDownloadEntity(
                id = id,
                profileId = profileId,
                mediaId = mediaId,
                mediaType = mediaType,
                title = title,
                episodeTitle = episodeTitle,
                posterUrl = posterUrl,
                streamUrl = streamUrl,
                localFilePath = existing?.localFilePath?.takeIf { it.endsWith(".part") }.orEmpty(),
                status = "QUEUED",
                progressPercent = existing?.progressPercent?.coerceIn(0, 95) ?: 0,
                sizeBytes = existing?.sizeBytes ?: 0L,
                createdAtMs = existing?.createdAtMs ?: now,
                autoDeleteAtMs = autoDeleteAt,
                headersJson = encodeHeaders(headers),
                errorMessage = "",
                totalBytes = existing?.totalBytes ?: 0L
            )
            dao.upsert(initial)

            val inputData = Data.Builder()
                .putString(MediaDownloadWorker.KEY_DOWNLOAD_ID, id)
                .putString(MediaDownloadWorker.KEY_RESOLUTION_ORDER, resolutionOrder)
                .build()

            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()

            val request = OneTimeWorkRequestBuilder<MediaDownloadWorker>()
                .setInputData(inputData)
                .setConstraints(constraints)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.SECONDS)
                .addTag("corin_download")
                .build()

            WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
                MediaDownloadWorker.uniqueWorkName(id),
                ExistingWorkPolicy.REPLACE,
                request
            )
            Result.success(Unit)
        } catch (e: Exception) {
            Log.w("OfflineDownloadManager", "Failed scheduling download $id: ${e.message}")
            Result.failure(e)
        }
    }

    /**
     * Backward-compatible alias that routes downloads through persistent WorkManager.
     */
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
    ): Result<Unit> = scheduleDownload(
        id = id,
        profileId = profileId,
        mediaId = mediaId,
        mediaType = mediaType,
        title = title,
        episodeTitle = episodeTitle,
        posterUrl = posterUrl,
        streamUrl = streamUrl,
        autoDeleteHours = autoDeleteHours,
        headers = headers,
        resolutionOrder = resolutionOrder
    )

    /**
     * Cancels an active WorkManager download job and cleans up partial artifacts.
     */
    suspend fun cancelDownload(id: String) = withContext(Dispatchers.IO) {
        runCatching {
            WorkManager.getInstance(context.applicationContext)
                .cancelUniqueWork(MediaDownloadWorker.uniqueWorkName(id))
        }
        val existing = dao.getById(id)
        if (existing != null && existing.status != "COMPLETED") {
            if (existing.localFilePath.isNotBlank()) {
                DownloadExpiryWorker.deleteDownloadArtifacts(existing.localFilePath)
            }
            dao.updateProgressFull(
                id = id,
                status = "FAILED",
                progress = 0,
                sizeBytes = 0L,
                totalBytes = existing.totalBytes,
                localPath = "",
                errorMessage = "Cancelled"
            )
        }
    }

    /**
     * Reconciles any rows left in QUEUED/DOWNLOADING after a crash or force-stop
     * where WorkManager no longer has an active work item running.
     */
    suspend fun reconcileStaleDownloads(): Int = withContext(Dispatchers.IO) {
        val active = dao.getActiveDownloads()
        if (active.isEmpty()) return@withContext 0
        var reconciled = 0
        val wm = runCatching { WorkManager.getInstance(context.applicationContext) }.getOrNull()
        for (item in active) {
            val isRunningInWm = if (wm != null) {
                runCatching {
                    val infos = wm.getWorkInfosForUniqueWork(MediaDownloadWorker.uniqueWorkName(item.id)).get()
                    infos.any { it.state == WorkInfo.State.RUNNING || it.state == WorkInfo.State.ENQUEUED }
                }.getOrDefault(false)
            } else {
                false
            }
            if (!isRunningInWm) {
                dao.updateStatusAndError(item.id, "FAILED", "Interrupted — tap Retry to resume")
                reconciled++
            }
        }
        reconciled
    }

    /**
     * Executes the actual network & disk download inside MediaDownloadWorker.
     */
    suspend fun executeDownloadJob(
        id: String,
        resolutionOrder: String = "HIGH_TO_LOW",
        onProgress: (percent: Int, downloadedBytes: Long, totalBytes: Long) -> Unit = { _, _, _ -> }
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val entity = dao.getById(id)
            ?: return@withContext Result.failure(IllegalStateException("Download record not found"))
        val streamUrl = entity.streamUrl
        val headers = decodeHeaders(entity.headersJson)
        val safeName = id.replace(Regex("[^a-zA-Z0-9_\\-]"), "_")
        val downloadsDir = File(context.filesDir, "corintv_offline").apply { mkdirs() }

        try {
            val allowHttp = allowLegacyHttpProvider()
            val validation = SafeUrlValidator.validateRemoteUrl(streamUrl, allowCleartextHttp = allowHttp)
            if (!validation.allowed) {
                val reason = validation.reason ?: "Blocked download URL"
                dao.updateProgressFull(id, "FAILED", 0, 0L, 0L, "", reason)
                return@withContext Result.failure(IllegalStateException(reason))
            }

            if (streamUrl.contains(".mpd", ignoreCase = true)) {
                val msg = "DASH (.mpd) streams cannot be saved directly — pick an HLS or MP4/MKV stream."
                dao.updateProgressFull(id, "FAILED", 0, 0L, 0L, "", msg)
                return@withContext Result.failure(IllegalStateException(msg))
            }

            dao.updateProgressFull(
                id = id,
                status = "DOWNLOADING",
                progress = entity.progressPercent.coerceIn(1, 95),
                sizeBytes = entity.sizeBytes,
                totalBytes = entity.totalBytes,
                localPath = entity.localFilePath,
                errorMessage = ""
            )

            if (streamUrl.contains(".m3u8", ignoreCase = true)) {
                downloadHlsLocally(
                    id = id,
                    safeName = safeName,
                    downloadsDir = downloadsDir,
                    playlistUrl = streamUrl,
                    headers = headers,
                    resolutionOrder = resolutionOrder,
                    onProgress = onProgress
                )
            } else {
                downloadDirectOrSniffed(
                    id = id,
                    safeName = safeName,
                    downloadsDir = downloadsDir,
                    streamUrl = streamUrl,
                    headers = headers,
                    resolutionOrder = resolutionOrder,
                    onProgress = onProgress
                )
            }
        } catch (ce: CancellationException) {
            dao.updateStatusAndError(id, "FAILED", "Cancelled")
            throw ce
        } catch (e: Exception) {
            val msg = e.message?.take(140) ?: "Download failed"
            Log.w("OfflineDownloadManager", "Download failed for $id: $msg")
            dao.updateStatusAndError(id, "FAILED", msg)
            Result.failure(e)
        }
    }

    private fun buildRequest(
        url: String,
        headers: Map<String, String>,
        rangeStartBytes: Long = 0L
    ): Request {
        val customUa = headers.entries.firstOrNull { it.key.equals("User-Agent", ignoreCase = true) }?.value
        val reqBuilder = Request.Builder()
            .url(url)
            .header(
                "User-Agent",
                customUa?.ifBlank { null }
                    ?: "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"
            )
        headers.forEach { (k, v) ->
            if (!k.equals("User-Agent", ignoreCase = true) &&
                !k.equals("Range", ignoreCase = true) &&
                k.isNotBlank() && v.isNotBlank()
            ) {
                reqBuilder.header(k, v)
            }
        }
        if (rangeStartBytes > 0L) {
            reqBuilder.header("Range", "bytes=$rangeStartBytes-")
        }
        return reqBuilder.build()
    }

    private fun executeValidated(request: Request) =
        SafeUrlValidator.executeWithValidatedRedirects(
            client = httpClient,
            initialRequest = request,
            allowCleartextHttp = allowLegacyHttpProvider()
        )

    private suspend fun downloadDirectOrSniffed(
        id: String,
        safeName: String,
        downloadsDir: File,
        streamUrl: String,
        headers: Map<String, String>,
        resolutionOrder: String,
        onProgress: (Int, Long, Long) -> Unit
    ): Result<Unit> {
        var delegateToHlsUrl: String? = null
        val preExt = inferVideoExtension(streamUrl, "")
        val resumeCandidate = File(downloadsDir, "$safeName.$preExt.part")
        val existingPartLen = if (resumeCandidate.exists() && resumeCandidate.length() > 0L) {
            resumeCandidate.length()
        } else {
            0L
        }

        executeValidated(buildRequest(streamUrl, headers, rangeStartBytes = existingPartLen)).use { response ->
            if (!response.isSuccessful && response.code != 206) {
                val msg = "Server returned HTTP ${response.code}"
                dao.updateStatusAndError(id, "FAILED", msg)
                return Result.failure(IOException(msg))
            }
            val finalUrl = response.request.url.toString()
            val contentType = response.header("Content-Type").orEmpty().lowercase()

            if (isDashContentType(contentType) || finalUrl.contains(".mpd", ignoreCase = true)) {
                val msg = "DASH (.mpd) streams cannot be saved directly — pick an HLS or MP4/MKV stream."
                dao.updateProgressFull(id, "FAILED", 0, 0L, 0L, "", msg)
                return Result.failure(IllegalStateException(msg))
            }
            if (isHlsContentType(contentType) || finalUrl.contains(".m3u8", ignoreCase = true)) {
                delegateToHlsUrl = finalUrl
            } else {
                val body = response.body ?: run {
                    dao.updateStatusAndError(id, "FAILED", "Empty response body")
                    return Result.failure(IOException("Empty body"))
                }

                val isResumed = response.code == 206 && existingPartLen > 0L
                val buffered = BufferedInputStream(body.byteStream(), 32 * 1024)
                if (!isResumed) {
                    buffered.mark(512)
                    val probeBuf = ByteArray(256)
                    val probeRead = buffered.read(probeBuf)
                    val leadingText = if (probeRead > 0) String(probeBuf, 0, probeRead, Charsets.UTF_8) else ""
                    buffered.reset()

                    if (isHlsMagicText(leadingText)) {
                        delegateToHlsUrl = finalUrl
                    } else if (isDashMagicText(leadingText)) {
                        val msg = "DASH (.mpd) streams cannot be saved directly — pick an HLS or MP4/MKV stream."
                        dao.updateProgressFull(id, "FAILED", 0, 0L, 0L, "", msg)
                        return Result.failure(IllegalStateException(msg))
                    } else if (isHtmlErrorMagicText(leadingText)) {
                        val msg = "Stream returned an HTML page instead of video data."
                        dao.updateProgressFull(id, "FAILED", 0, 0L, 0L, "", msg)
                        return Result.failure(IllegalStateException(msg))
                    }
                }

                if (delegateToHlsUrl == null) {
                    val ext = inferVideoExtension(finalUrl, contentType)
                    val targetFile = File(downloadsDir, "$safeName.$ext")
                    val tempFile = File(downloadsDir, "${targetFile.name}.part")
                    val canAppend = isResumed && tempFile.absolutePath == resumeCandidate.absolutePath
                    val responseLen = body.contentLength()
                    val totalLength = when {
                        responseLen > 0L && canAppend -> existingPartLen + responseLen
                        responseLen > 0L -> responseLen
                        else -> 0L
                    }
                    var downloaded = if (canAppend) existingPartLen else 0L
                    var lastReportedPct = if (totalLength > 0L) {
                        ((downloaded * 100L) / totalLength).toInt().coerceIn(1, 98)
                    } else 1

                    buffered.use { input ->
                        FileOutputStream(tempFile, canAppend).use { output ->
                            val buffer = ByteArray(128 * 1024)
                            while (true) {
                                coroutineContext.ensureActive()
                                val read = input.read(buffer)
                                if (read == -1) break
                                output.write(buffer, 0, read)
                                downloaded += read
                                val pct = if (totalLength > 0L) {
                                    ((downloaded * 100L) / totalLength).toInt().coerceIn(2, 99)
                                } else {
                                    (lastReportedPct + 2).coerceAtMost(95)
                                }
                                if (pct - lastReportedPct >= 4) {
                                    lastReportedPct = pct
                                    dao.updateProgressFull(
                                        id = id,
                                        status = "DOWNLOADING",
                                        progress = pct,
                                        sizeBytes = downloaded,
                                        totalBytes = totalLength,
                                        localPath = tempFile.absolutePath,
                                        errorMessage = ""
                                    )
                                    onProgress(pct, downloaded, totalLength)
                                }
                            }
                            output.flush()
                            runCatching { output.fd.sync() }
                        }
                    }

                    if (!finalizeTempFile(tempFile, targetFile)) {
                        val msg = "Could not finalize downloaded file on storage."
                        dao.updateStatusAndError(id, "FAILED", msg)
                        return Result.failure(IOException(msg))
                    }

                    if (!verifyOfflinePlayable(targetFile)) {
                        targetFile.delete()
                        val msg = "Downloaded file failed integrity verification."
                        dao.updateProgressFull(id, "FAILED", 0, 0L, totalLength, "", msg)
                        return Result.failure(IllegalStateException(msg))
                    }

                    val finalSize = targetFile.length()
                    dao.updateProgressFull(
                        id = id,
                        status = "COMPLETED",
                        progress = 100,
                        sizeBytes = finalSize,
                        totalBytes = finalSize,
                        localPath = targetFile.absolutePath,
                        errorMessage = ""
                    )
                    onProgress(100, finalSize, finalSize)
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
            resolutionOrder = resolutionOrder,
            onProgress = onProgress
        )
    }

    private suspend fun downloadHlsLocally(
        id: String,
        safeName: String,
        downloadsDir: File,
        playlistUrl: String,
        headers: Map<String, String>,
        resolutionOrder: String = "HIGH_TO_LOW",
        onProgress: (Int, Long, Long) -> Unit
    ): Result<Unit> {
        val hlsDir = File(downloadsDir, "hls_$safeName").apply {
            if (exists()) deleteRecursively()
            mkdirs()
        }

        val initialText = fetchText(playlistUrl, headers)
            ?: run {
                hlsDir.deleteRecursively()
                val msg = "Could not load HLS playlist"
                dao.updateProgressFull(id, "FAILED", 0, 0L, 0L, "", msg)
                return Result.failure(IOException(msg))
            }

        var mediaPlaylistUrl = playlistUrl
        var mediaPlaylistText = initialText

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
        var keyCounter = 0

        for ((idx, line) in lines.withIndex()) {
            coroutineContext.ensureActive()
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
                        if (initBytes <= 0L) {
                            hlsDir.deleteRecursively()
                            val msg = "Failed downloading HLS init segment"
                            dao.updateProgressFull(id, "FAILED", 0, 0L, 0L, "", msg)
                            return Result.failure(IOException(msg))
                        }
                        totalBytes += initBytes
                        rewrittenLines[idx] = trimmed.replace("URI=\"$rawMapUri\"", "URI=\"$initFileName\"")
                    }
                }
                trimmed.startsWith("#EXT-X-KEY", ignoreCase = true) -> {
                    when (inspectHlsKeyLine(trimmed)) {
                        HlsKeySupport.DRM_UNSUPPORTED -> {
                            hlsDir.deleteRecursively()
                            val msg = "DRM-protected streams cannot be downloaded for offline playback."
                            dao.updateProgressFull(id, "FAILED", 0, 0L, 0L, "", msg)
                            return Result.failure(IllegalStateException(msg))
                        }
                        HlsKeySupport.AES_128_LOCALIZABLE -> {
                            val uriMatch = Regex("URI=\"([^\"]+)\"").find(trimmed)
                            val rawKeyUri = uriMatch?.groupValues?.getOrNull(1)
                            if (!rawKeyUri.isNullOrBlank()) {
                                val absKeyUrl = resolveRelativeUrl(mediaPlaylistUrl, rawKeyUri)
                                val keyFileName = "key_${keyCounter++}.key"
                                val keyFile = File(hlsDir, keyFileName)
                                val keyBytes = downloadBytesToFile(absKeyUrl, keyFile, headers)
                                if (keyBytes <= 0L) {
                                    hlsDir.deleteRecursively()
                                    val msg = "Failed downloading HLS AES-128 key for offline playback."
                                    dao.updateProgressFull(id, "FAILED", 0, 0L, 0L, "", msg)
                                    return Result.failure(IOException(msg))
                                }
                                totalBytes += keyBytes
                                rewrittenLines[idx] = trimmed.replace("URI=\"$rawKeyUri\"", "URI=\"$keyFileName\"")
                            }
                        }
                        HlsKeySupport.NONE -> Unit
                    }
                }
                trimmed.isNotEmpty() && !trimmed.startsWith("#") -> {
                    segmentIndices.add(idx to resolveRelativeUrl(mediaPlaylistUrl, trimmed))
                }
            }
        }

        if (segmentIndices.isEmpty()) {
            hlsDir.deleteRecursively()
            val msg = "HLS playlist contained no playable media segments."
            dao.updateProgressFull(id, "FAILED", 0, 0L, 0L, "", msg)
            return Result.failure(IllegalStateException(msg))
        }

        val semaphore = Semaphore(4)
        val completedCount = AtomicInteger(0)
        val accumulatedBytes = AtomicLong(totalBytes)
        val lastPct = AtomicInteger(2)
        val localIndex = File(hlsDir, "index.m3u8")

        val segResults = coroutineScope {
            segmentIndices.mapIndexed { segPos, (lineIdx, segUrl) ->
                async(Dispatchers.IO) {
                    semaphore.withPermit {
                        coroutineContext.ensureActive()
                        val segExt = if (segUrl.contains(".m4s", true) || segUrl.contains(".mp4", true)) "m4s" else "ts"
                        val segFileName = "seg_${segPos.toString().padStart(5, '0')}.$segExt"
                        val segFile = File(hlsDir, segFileName)
                        var bytes = downloadBytesToFile(segUrl, segFile, headers)
                        if (bytes <= 0L) {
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
                            dao.updateProgressFull(
                                id = id,
                                status = "DOWNLOADING",
                                progress = pct,
                                sizeBytes = newTotal,
                                totalBytes = 0L,
                                localPath = localIndex.absolutePath,
                                errorMessage = ""
                            )
                            onProgress(pct, newTotal, 0L)
                        }
                        Triple(lineIdx, segFileName, bytes)
                    }
                }
            }.awaitAll()
        }

        if (segResults.any { it.third <= 0L }) {
            hlsDir.deleteRecursively()
            val msg = "Failed downloading one or more HLS segments."
            dao.updateProgressFull(id, "FAILED", 0, 0L, 0L, "", msg)
            return Result.failure(IOException(msg))
        }

        segResults.forEach { (lineIdx, segFileName, _) ->
            rewrittenLines[lineIdx] = segFileName
        }

        val tempIndex = File(hlsDir, "index.m3u8.part")
        tempIndex.writeText(rewrittenLines.joinToString("\n"))
        if (!finalizeTempFile(tempIndex, localIndex) || !verifyOfflinePlayable(localIndex)) {
            hlsDir.deleteRecursively()
            val msg = "Offline HLS playlist failed verification."
            dao.updateProgressFull(id, "FAILED", 0, 0L, 0L, "", msg)
            return Result.failure(IllegalStateException(msg))
        }

        val finalBytes = accumulatedBytes.get() + localIndex.length()
        dao.updateProgressFull(
            id = id,
            status = "COMPLETED",
            progress = 100,
            sizeBytes = finalBytes,
            totalBytes = finalBytes,
            localPath = localIndex.absolutePath,
            errorMessage = ""
        )
        onProgress(100, finalBytes, finalBytes)
        return Result.success(Unit)
    }

    private fun fetchText(url: String, headers: Map<String, String>): String? {
        return try {
            executeValidated(buildRequest(url, headers)).use { resp ->
                if (!resp.isSuccessful) null
                else SafeUrlValidator.readBoundedText(resp.body, maxBytes = 8L * 1024L * 1024L)
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun downloadBytesToFile(url: String, target: File, headers: Map<String, String>): Long {
        return try {
            executeValidated(buildRequest(url, headers)).use { resp ->
                if (!resp.isSuccessful) return -1L
                val body = resp.body ?: return -1L
                var copied = 0L
                val partFile = File(target.parentFile, "${target.name}.part")
                body.byteStream().use { input ->
                    FileOutputStream(partFile).use { output ->
                        val buf = ByteArray(64 * 1024)
                        while (true) {
                            val n = input.read(buf)
                            if (n == -1) break
                            output.write(buf, 0, n)
                            copied += n
                        }
                        output.flush()
                    }
                }
                if (copied <= 0L || !finalizeTempFile(partFile, target)) {
                    partFile.delete()
                    return -1L
                }
                copied
            }
        } catch (_: Exception) {
            -1L
        }
    }

    suspend fun removeDownload(id: String) = withContext(Dispatchers.IO) {
        runCatching {
            WorkManager.getInstance(context.applicationContext)
                .cancelUniqueWork(MediaDownloadWorker.uniqueWorkName(id))
        }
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
        /**
         * Atomically moves a temporary .part file into its final path, checking renameTo()
         * and falling back to verified copy + delete if rename fails across filesystems.
         */
        fun finalizeTempFile(tempFile: File, targetFile: File): Boolean {
            if (!tempFile.exists() || tempFile.length() <= 0L) return false
            if (targetFile.exists() && !targetFile.delete()) return false
            if (tempFile.renameTo(targetFile)) return targetFile.exists() && targetFile.length() > 0L
            return runCatching {
                val expectedLen = tempFile.length()
                tempFile.copyTo(targetFile, overwrite = true)
                val ok = targetFile.exists() && targetFile.length() == expectedLen
                if (ok) tempFile.delete()
                ok
            }.getOrDefault(false)
        }

        /**
         * Classifies an HLS #EXT-X-KEY line:
         * - METHOD=NONE -> unencrypted
         * - METHOD=AES-128 without DRM KEYFORMAT -> localizable key download
         * - SAMPLE-AES / Widevine / PlayReady / FairPlay -> unsupported DRM (never bypassed)
         */
        fun inspectHlsKeyLine(line: String): HlsKeySupport {
            val upper = line.uppercase()
            if (upper.contains("METHOD=NONE")) return HlsKeySupport.NONE
            if (upper.contains("SAMPLE-AES") ||
                upper.contains("WIDEVINE") ||
                upper.contains("PLAYREADY") ||
                upper.contains("SKD://") ||
                upper.contains("COM.APPLE.STREAMINGKEYDELIVERY") ||
                upper.contains("URN:UUID:EDEF8BA9")
            ) {
                return HlsKeySupport.DRM_UNSUPPORTED
            }
            if (upper.contains("METHOD=AES-128")) return HlsKeySupport.AES_128_LOCALIZABLE
            return HlsKeySupport.DRM_UNSUPPORTED
        }

        /**
         * Verifies that a completed offline artifact is genuinely playable locally:
         * - Direct files must be > 1 KB and must not start with HTML/XML error payloads.
         * - Local HLS index.m3u8 files must contain #EXTM3U, have >= 1 segment, and every
         *   referenced local segment / key / init file must exist and be non-empty.
         */
        fun verifyOfflinePlayable(file: File): Boolean {
            if (!file.exists() || !file.isFile) return false
            if (file.name.equals("index.m3u8", ignoreCase = true)) {
                val dir = file.parentFile ?: return false
                val text = runCatching { file.readText() }.getOrNull() ?: return false
                if (!isHlsMagicText(text)) return false
                var segmentCount = 0
                val uriRegex = Regex("URI=\"([^\"]+)\"")
                for (rawLine in text.lines()) {
                    val trimmed = rawLine.trim()
                    if (trimmed.isEmpty()) continue
                    if (trimmed.startsWith("#")) {
                        if (trimmed.startsWith("#EXT-X-KEY", true) || trimmed.startsWith("#EXT-X-MAP", true)) {
                            val uri = uriRegex.find(trimmed)?.groupValues?.getOrNull(1)
                            if (!uri.isNullOrBlank()) {
                                if (uri.startsWith("http://", true) || uri.startsWith("https://", true)) {
                                    return false
                                }
                                val refFile = File(dir, uri)
                                if (!refFile.exists() || refFile.length() <= 0L) return false
                            }
                        }
                    } else {
                        if (trimmed.startsWith("http://", true) || trimmed.startsWith("https://", true)) {
                            return false
                        }
                        val segFile = File(dir, trimmed)
                        if (!segFile.exists() || segFile.length() <= 0L) return false
                        segmentCount++
                    }
                }
                return segmentCount > 0
            }

            if (file.length() < 1024L) return false
            val head = runCatching {
                file.inputStream().use { input ->
                    val buf = ByteArray(256)
                    val read = input.read(buf)
                    if (read > 0) String(buf, 0, read, Charsets.UTF_8) else ""
                }
            }.getOrDefault("")
            if (isHtmlErrorMagicText(head) || isDashMagicText(head)) return false
            return true
        }

        fun isHtmlErrorMagicText(leading: String): Boolean {
            val clean = leading.trimStart('\uFEFF', ' ', '\r', '\n', '\t').lowercase()
            return clean.startsWith("<!doctype html") ||
                clean.startsWith("<html") ||
                clean.startsWith("<head")
        }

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

