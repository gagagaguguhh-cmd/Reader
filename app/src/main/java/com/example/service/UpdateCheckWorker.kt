package com.example.service

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.example.MainActivity
import com.example.ShinigamiApp
import kotlinx.coroutines.flow.first

class UpdateCheckWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? ShinigamiApp ?: return Result.success()
        val container = app.container
        val prefs = container.preferencesStore.preferences.first()
        if (prefs.backgroundUpdateIntervalHours <= 0) return Result.success()

        val canAutoDownload = prefs.autoDownloadNewChapters &&
            (!prefs.wifiOnlyDownload || com.example.util.NetworkUtils.isUnmeteredWifiConnected(applicationContext)) &&
            (prefs.maxStorageLimitGb <= 0 || runCatching {
                container.repository.getTotalMangaStorageBytes() <
                    prefs.maxStorageLimitGb.toLong() * 1024L * 1024L * 1024L
            }.getOrDefault(true))

        val summary = runCatching {
            container.repository.checkAllLibraryUpdates(
                autoDownload = canAutoDownload
            ) { _, _, _ -> }
        }.getOrNull() ?: return if (runAttemptCount < 2) Result.retry() else Result.success()

        if (summary.checkedSeries > 0 && summary.failedSeries == summary.checkedSeries) {
            return if (runAttemptCount < 2) Result.retry() else Result.success()
        }

        if (summary.totalNewChapters > 0) {
            if (canAutoDownload) {
                container.downloadEngine.startServiceIfNeeded()
            }
            showUpdateNotification(
                newChaptersCount = summary.totalNewChapters,
                seriesTitles = summary.updatedSeriesTitles,
                autoDownloading = canAutoDownload
            )
        }
        return Result.success()
    }

    private fun showUpdateNotification(
        newChaptersCount: Int,
        seriesTitles: List<String>,
        autoDownloading: Boolean
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                applicationContext,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return
        }

        val nm = applicationContext.getSystemService(NotificationManager::class.java) ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Update Katalog",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "Notifikasi saat ada chapter baru ditemukan secara berkala"
            }
            nm.createNotificationChannel(channel)
        }

        val openIntent = PendingIntent.getActivity(
            applicationContext,
            12,
            Intent(applicationContext, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val seriesPreview = seriesTitles.take(2).joinToString(", ")
        val suffix = if (autoDownloading) " • Otomatis diunduh" else ""
        val contentText = if (seriesPreview.isNotBlank()) {
            "$seriesPreview$suffix"
        } else {
            "Dari ${seriesTitles.size} judul$suffix"
        }

        val notification = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_notify_sync)
            .setContentTitle("$newChaptersCount Chapter Baru Ditemukan")
            .setContentText(contentText)
            .setAutoCancel(true)
            .setContentIntent(openIntent)
            .build()

        nm.notify(NOTIFICATION_ID, notification)
    }

    companion object {
        const val CHANNEL_ID = "shinigami_updates"
        const val NOTIFICATION_ID = 4109
    }
}
