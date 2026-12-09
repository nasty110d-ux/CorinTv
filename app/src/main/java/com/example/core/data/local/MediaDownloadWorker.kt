package com.example.core.data.local

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import java.io.IOException

/**
 * Persistent background WorkManager worker for offline video and HLS downloads.
 * Survives ViewModel destruction, screen changes, and backgrounding, reporting
 * progress to Room and a foreground dataSync notification.
 */
class MediaDownloadWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val downloadId = inputData.getString(KEY_DOWNLOAD_ID)?.trim().orEmpty()
        val resolutionOrder = inputData.getString(KEY_RESOLUTION_ORDER).orEmpty().ifBlank { "HIGH_TO_LOW" }
        if (downloadId.isBlank()) return Result.failure()

        val db = CorinDatabase.getInstance(applicationContext)
        val dao = db.offlineDownloadDao()
        val entity = dao.getById(downloadId) ?: return Result.failure()
        val prefs = PreferencesManager(applicationContext)
        val allowLegacyHttp = runCatching { prefs.preferencesFlow.first().allowLegacyHttpSources }
            .getOrDefault(false)

        val notificationId = NOTIFICATION_BASE_ID + (downloadId.hashCode() and 0x0FFF)
        runCatching {
            setForeground(createForegroundInfo(notificationId, entity.title, 0, indeterminate = true))
        }

        val manager = OfflineDownloadManager(
            context = applicationContext,
            dao = dao,
            allowLegacyHttpProvider = { allowLegacyHttp }
        )

        return try {
            val outcome = manager.executeDownloadJob(
                id = downloadId,
                resolutionOrder = resolutionOrder,
                onProgress = { pct, _, _ ->
                    runCatching {
                        setForegroundAsync(createForegroundInfo(notificationId, entity.title, pct, indeterminate = false))
                    }
                }
            )
            if (outcome.isSuccess) {
                Result.success()
            } else {
                val err = outcome.exceptionOrNull()
                if (err is IOException && runAttemptCount < 2) {
                    dao.updateStatusAndError(downloadId, "QUEUED", "Waiting to retry…")
                    Result.retry()
                } else {
                    Result.failure()
                }
            }
        } catch (ce: CancellationException) {
            dao.updateStatusAndError(downloadId, "FAILED", "Cancelled")
            throw ce
        } catch (e: Exception) {
            Log.w(TAG, "Worker error for $downloadId: ${e.message}")
            dao.updateStatusAndError(downloadId, "FAILED", e.message ?: "Download failed")
            Result.failure()
        }
    }

    private fun createForegroundInfo(
        notificationId: Int,
        title: String,
        progressPct: Int,
        indeterminate: Boolean
    ): ForegroundInfo {
        ensureNotificationChannel()
        val notification = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(title.ifBlank { "CorinTv Download" })
            .setContentText(if (indeterminate) "Starting download…" else "Downloading ($progressPct%)")
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setProgress(100, progressPct.coerceIn(0, 100), indeterminate)
            .build()

        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(
                notificationId,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            ForegroundInfo(notificationId, notification)
        }
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            if (manager != null && manager.getNotificationChannel(CHANNEL_ID) == null) {
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    "Offline Downloads",
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = "Shows progress for background video downloads"
                    setShowBadge(false)
                }
                manager.createNotificationChannel(channel)
            }
        }
    }

    companion object {
        private const val TAG = "MediaDownloadWorker"
        const val KEY_DOWNLOAD_ID = "download_id"
        const val KEY_RESOLUTION_ORDER = "resolution_order"
        private const val CHANNEL_ID = "corintv_downloads"
        private const val NOTIFICATION_BASE_ID = 4100

        fun uniqueWorkName(downloadId: String): String = "corin_dl_$downloadId"
    }
}
