package com.example.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.ShinigamiApp
import com.example.util.Formatters
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class DownloadForegroundService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var telemetryJob: Job? = null
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        val pm = getSystemService(PowerManager::class.java)
        wakeLock = pm?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ShinigamiReader::DownloadLock")
            ?.apply { setReferenceCounted(false) }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val engine = (application as ShinigamiApp).container.downloadEngine

        when (intent?.action) {
            ACTION_PAUSE -> {
                engine.pause()
                updateNotification(engine.telemetry.value)
                releaseWakeLock()
                stopForeground(STOP_FOREGROUND_DETACH)
                return START_NOT_STICKY
            }
            ACTION_PAUSE_RELEASE -> {
                updateNotification(engine.telemetry.value)
                releaseWakeLock()
                stopForeground(STOP_FOREGROUND_DETACH)
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_RESUME -> {
                acquireWakeLock()
                engine.resume()
            }
            ACTION_CANCEL -> {
                engine.cancelAll()
                releaseWakeLock()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_STOP -> {
                releaseWakeLock()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
            else -> {
                acquireWakeLock()
                startForegroundSafe(buildNotification(engine.telemetry.value))
                observeTelemetry(engine)
                engine.startProcessing()
            }
        }

        return START_NOT_STICKY
    }

    private fun observeTelemetry(engine: DownloadEngine) {
        if (telemetryJob?.isActive == true) return
        telemetryJob = serviceScope.launch {
            var lastNotifyAt = 0L
            var prevKey = ""
            engine.telemetry.collect { state ->
                val now = System.currentTimeMillis()
                val key = "${state.isRunning}|${state.isPaused}|${state.activeChapterCount}|${state.activeChapterTitle}|${state.totalTasksInRun}|${state.completedTasksInRun}"
                val isTransition = key != prevKey
                if (isTransition || now - lastNotifyAt >= 750L) {
                    prevKey = key
                    lastNotifyAt = now
                    updateNotification(state)
                }
            }
        }
    }

    private fun startForegroundSafe(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun updateNotification(state: DownloadEngineTelemetry) {
        val nm = getSystemService(NotificationManager::class.java)
        nm?.notify(NOTIFICATION_ID, buildNotification(state))
    }

    private fun buildNotification(state: DownloadEngineTelemetry): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val pauseResumeIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, DownloadForegroundService::class.java).apply {
                action = if (state.isPaused) ACTION_RESUME else ACTION_PAUSE
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val cancelIntent = PendingIntent.getService(
            this,
            2,
            Intent(this, DownloadForegroundService::class.java).apply { action = ACTION_CANCEL },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val title = when {
            state.isPaused -> "Unduhan Dijeda"
            state.activeChapterCount > 1 ->
                "${state.activeChapterCount} Ch Paralel • ${state.activeMangaTitle.take(20)}"
            state.activeChapterTitle.isNotBlank() ->
                "${state.activeMangaTitle.take(26)} • ${state.activeChapterTitle}"
            else -> "Menyiapkan unduhan…"
        }

        val max = state.currentChapterTotalPages.coerceAtLeast(1)
        val progress = state.currentChapterDonePages.coerceIn(0, max)
        val queuePrefix = if (state.totalTasksInRun > 1) {
            val pos = (state.completedTasksInRun + 1).coerceIn(1, state.totalTasksInRun)
            "Antrean $pos/${state.totalTasksInRun} • "
        } else ""
        val speedText = if (state.isRunning && state.speedBytesPerSecond > 0L) {
            " • ${Formatters.formatSpeed(state.speedBytesPerSecond)}"
        } else ""
        val sessionText = if (state.sessionBytesDownloaded > 0L) {
            " (${Formatters.formatBytes(state.sessionBytesDownloaded)})"
        } else ""
        val contentText = if (state.currentChapterTotalPages > 0) {
            "${queuePrefix}Hal $progress/${state.currentChapterTotalPages}$speedText$sessionText • ${state.activeWorkers}w"
        } else {
            "${queuePrefix}Worker turbo: ${state.activeWorkers} (no limit)"
        }

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(title)
            .setContentText(contentText)
            .setOngoing(state.isRunning)
            .setOnlyAlertOnce(true)
            .setProgress(max, progress, state.currentChapterTotalPages == 0 && state.isRunning)
            .setContentIntent(openIntent)
            .addAction(
                if (state.isPaused) android.R.drawable.ic_media_play else android.R.drawable.ic_media_pause,
                if (state.isPaused) getString(R.string.action_resume) else getString(R.string.action_pause),
                pauseResumeIntent
            )
            .addAction(
                android.R.drawable.ic_menu_close_clear_cancel,
                getString(R.string.action_cancel),
                cancelIntent
            )
            .build()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notif_channel_downloads),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.notif_channel_downloads_desc)
            }
            getSystemService(NotificationManager::class.java)?.createNotificationChannel(channel)
        }
    }

    private fun acquireWakeLock() {
        runCatching {
            if (wakeLock?.isHeld != true) {
                wakeLock?.acquire(30 * 60 * 1000L) // Max 30 min safety cap
            }
        }
    }

    private fun releaseWakeLock() {
        runCatching {
            if (wakeLock?.isHeld == true) {
                wakeLock?.release()
            }
        }
    }

    override fun onDestroy() {
        releaseWakeLock()
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val CHANNEL_ID = "shinigami_downloads"
        const val NOTIFICATION_ID = 4102
        const val ACTION_START = "com.example.action.DOWNLOAD_START"
        const val ACTION_PAUSE = "com.example.action.DOWNLOAD_PAUSE"
        const val ACTION_PAUSE_RELEASE = "com.example.action.DOWNLOAD_PAUSE_RELEASE"
        const val ACTION_RESUME = "com.example.action.DOWNLOAD_RESUME"
        const val ACTION_CANCEL = "com.example.action.DOWNLOAD_CANCEL"
        const val ACTION_STOP = "com.example.action.DOWNLOAD_STOP"

        fun start(context: Context) {
            val intent = Intent(context, DownloadForegroundService::class.java).apply {
                action = ACTION_START
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun pauseIdle(context: Context) {
            val intent = Intent(context, DownloadForegroundService::class.java).apply {
                action = ACTION_PAUSE_RELEASE
            }
            runCatching { context.startService(intent) }
        }

        fun stop(context: Context) {
            val intent = Intent(context, DownloadForegroundService::class.java).apply {
                action = ACTION_STOP
            }
            runCatching { context.startService(intent) }
        }
    }
}
