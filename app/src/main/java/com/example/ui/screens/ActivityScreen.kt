package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.VerticalAlignTop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.local.DownloadStatus
import com.example.data.local.DownloadTaskEntity
import com.example.data.local.ReadingHistoryEntity
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import com.example.ui.components.DebugLogSheet
import com.example.ui.components.EmptyStatePanel
import com.example.ui.components.MangaCoverImage
import com.example.ui.components.StatusPill
import com.example.ui.viewmodel.ActivityViewModel
import com.example.util.AppDebugLogger
import com.example.util.DebugLogLevel
import com.example.util.Formatters

@Composable
fun ActivityScreen(
    viewModel: ActivityViewModel,
    initialSubTab: Int, // 0 = Riwayat, 1 = Unduhan
    onOpenReader: (mangaId: String, chapterId: String) -> Unit,
    modifier: Modifier = Modifier
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var selectedTab by rememberSaveable { mutableIntStateOf(initialSubTab) }
    var showClearConfirm by remember { mutableStateOf(false) }
    var showDebugLog by remember { mutableStateOf(false) }
    val debugEntries by AppDebugLogger.entries.collectAsStateWithLifecycle()
    val errorLogCount = remember(debugEntries) { debugEntries.count { it.level == DebugLogLevel.ERROR } }

    if (showDebugLog) {
        DebugLogSheet(onDismiss = { showDebugLog = false })
    }

    if (showClearConfirm) {
        AlertDialog(
            onDismissRequest = { showClearConfirm = false },
            title = { Text("Hapus Semua Riwayat?") },
            text = { Text("Daftar riwayat akan dikosongkan. File offline tetap aman.") },
            confirmButton = {
                Button(
                    onClick = {
                        showClearConfirm = false
                        viewModel.clearHistory()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    Text("Hapus")
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearConfirm = false }) {
                    Text("Batal")
                }
            }
        )
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.size(36.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = if (selectedTab == 0) Icons.Rounded.History else Icons.Rounded.Download,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
            Spacer(modifier = Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Aktivitas",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Text(
                    text = if (selectedTab == 0) "Riwayat baca" else "Antrean unduhan",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (selectedTab == 0 && state.history.isNotEmpty()) {
                TextButton(
                    onClick = { showClearConfirm = true },
                    modifier = Modifier.testTag("clear_history_button")
                ) {
                    Icon(Icons.Rounded.DeleteSweep, null, Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(stringResource(R.string.action_clear_history))
                }
            }
            IconButton(
                onClick = { showDebugLog = true },
                modifier = Modifier.testTag("activity_debug_log_button")
            ) {
                BadgedBox(
                    badge = {
                        if (errorLogCount > 0) {
                            Badge(
                                containerColor = MaterialTheme.colorScheme.error,
                                contentColor = MaterialTheme.colorScheme.onError
                            ) {
                                Text(if (errorLogCount > 9) "9+" else "$errorLogCount")
                            }
                        }
                    }
                ) {
                    Icon(
                        imageVector = Icons.Rounded.BugReport,
                        contentDescription = "Log Diagnostik",
                        tint = if (errorLogCount > 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }

        PrimaryTabRow(
            selectedTabIndex = selectedTab,
            containerColor = MaterialTheme.colorScheme.background
        ) {
            Tab(
                selected = selectedTab == 0,
                onClick = { selectedTab = 0 },
                text = { Text("Riwayat (${state.history.size})") },
                modifier = Modifier.testTag("subtab_history")
            )
            Tab(
                selected = selectedTab == 1,
                onClick = { selectedTab = 1 },
                text = { Text("Unduhan (${state.tasks.size})") },
                modifier = Modifier.testTag("subtab_downloads")
            )
        }

        if (selectedTab == 0) {
            HistorySubTab(
                history = state.history,
                onOpenReader = onOpenReader,
                onDeleteItem = viewModel::deleteHistoryItem
            )
        } else {
            DownloadsSubTab(
                tasks = state.tasks,
                telemetrySpeed = state.telemetry.speedBytesPerSecond,
                sessionBytes = state.telemetry.sessionBytesDownloaded,
                completedTasksInRun = state.telemetry.completedTasksInRun,
                totalTasksInRun = state.telemetry.totalTasksInRun,
                activeChapterCount = state.telemetry.activeChapterCount,
                isRunning = state.telemetry.isRunning,
                isPaused = state.telemetry.isPaused,
                activeWorkers = state.telemetry.activeWorkers,
                blockedReason = state.telemetry.blockedReason,
                onPause = viewModel::pause,
                onResume = viewModel::resume,
                onCancelAll = viewModel::cancelAll,
                onCancelTask = viewModel::cancelTask,
                onPrioritizeTask = viewModel::prioritizeTask,
                onRetryTask = viewModel::retryTask,
                onRetryFailed = viewModel::retryAllFailed,
                onClearFinished = viewModel::clearCompleted
            )
        }
    }
}

@Composable
private fun HistorySubTab(
    history: List<ReadingHistoryEntity>,
    onOpenReader: (String, String) -> Unit,
    onDeleteItem: (String) -> Unit
) {
    if (history.isEmpty()) {
        EmptyStatePanel(
            icon = Icons.Rounded.History,
            title = stringResource(R.string.empty_history_title),
            description = stringResource(R.string.empty_history_desc)
        )
        return
    }

    val grouped = remember(history) {
        val order = listOf("Hari Ini", "Kemarin", "Lebih Lama")
        history.groupBy { Formatters.dayBucketLabel(it.readAt) }
            .toList()
            .sortedBy { order.indexOf(it.first).takeIf { i -> i >= 0 } ?: 99 }
    }

    LazyColumn(
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        grouped.forEach { (bucket, entries) ->
            item(key = "header_$bucket") {
                Text(
                    text = bucket,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(top = 6.dp, bottom = 2.dp)
                )
            }
            items(entries, key = { it.chapterId }) { item ->
                Surface(
                    onClick = { onOpenReader(item.mangaId, item.chapterId) },
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("history_item_${item.chapterId}")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        MangaCoverImage(
                            localPath = item.mangaCoverPath,
                            remoteUrl = item.mangaCoverPath,
                            contentDescription = item.mangaTitle,
                            cornerRadius = 8.dp,
                            modifier = Modifier
                                .width(48.dp)
                                .height(68.dp)
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = item.mangaTitle,
                                style = MaterialTheme.typography.titleSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "Ch. ${Formatters.formatChapterNumber(item.chapterNumber)} • Hal ${item.currentPage}/${item.totalPages}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            LinearProgressIndicator(
                                progress = { item.readPercent.coerceIn(0f, 1f) },
                                color = MaterialTheme.colorScheme.primary,
                                trackColor = MaterialTheme.colorScheme.outline,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(3.dp)
                                    .clip(CircleShape)
                            )
                            Spacer(modifier = Modifier.height(3.dp))
                            Text(
                                text = "${(item.readPercent * 100).toInt()}% • ${Formatters.formatClock(item.readAt)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f)
                            )
                        }
                        IconButton(onClick = { onDeleteItem(item.chapterId) }) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Hapus riwayat ini",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DownloadsSubTab(
    tasks: List<DownloadTaskEntity>,
    telemetrySpeed: Long,
    sessionBytes: Long,
    completedTasksInRun: Int,
    totalTasksInRun: Int,
    activeChapterCount: Int,
    isRunning: Boolean,
    isPaused: Boolean,
    activeWorkers: Int,
    blockedReason: String?,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onCancelAll: () -> Unit,
    onCancelTask: (String) -> Unit,
    onPrioritizeTask: (String) -> Unit,
    onRetryTask: (String) -> Unit,
    onRetryFailed: () -> Unit,
    onClearFinished: () -> Unit
) {
    val failedCount = tasks.count {
        it.status == DownloadStatus.FAILED.name ||
            it.status == DownloadStatus.INCOMPLETE.name ||
            it.status == DownloadStatus.PARTIAL_FAILED.name
    }
    val hasActiveOrPaused = tasks.any {
        it.status in setOf(
            DownloadStatus.QUEUED.name,
            DownloadStatus.FETCHING_META.name,
            DownloadStatus.DOWNLOADING.name,
            DownloadStatus.PAUSED.name
        )
    }

    LazyColumn(
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        if (tasks.isNotEmpty()) {
            item {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(
                            1.dp,
                            MaterialTheme.colorScheme.outlineVariant,
                            RoundedCornerShape(16.dp)
                        )
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                val queueLabel = if (totalTasksInRun > 1) {
                                    val pos = (completedTasksInRun + 1).coerceIn(1, totalTasksInRun)
                                    "Antrean $pos/$totalTasksInRun • "
                                } else ""
                                val chParallelText = if (activeChapterCount > 1) "$activeChapterCount ch paralel" else "Turbo"
                                Text(
                                    text = when {
                                        isRunning -> "${queueLabel}$chParallelText ($activeWorkers w)"
                                        isPaused -> "Antrean Dijeda"
                                        failedCount > 0 -> "$failedCount chapter perlu diulang"
                                        else -> "Antrean Selesai"
                                    },
                                    style = MaterialTheme.typography.titleSmall
                                )
                                Text(
                                    text = if (isRunning) {
                                        "${Formatters.formatSpeed(telemetrySpeed)} • Sesi: ${Formatters.formatBytes(sessionBytes)}"
                                    } else if (sessionBytes > 0L) {
                                        "${tasks.size} tugas • Terunduh: ${Formatters.formatBytes(sessionBytes)}"
                                    } else {
                                        "${tasks.size} tugas tercatat"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            if (hasActiveOrPaused) {
                                if (isRunning) {
                                    OutlinedButton(
                                        onClick = onPause,
                                        modifier = Modifier
                                            .height(48.dp)
                                            .testTag("download_pause_button")
                                    ) {
                                        Icon(Icons.Rounded.Pause, null, Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text(stringResource(R.string.action_pause))
                                    }
                                } else {
                                    Button(
                                        onClick = onResume,
                                        modifier = Modifier
                                            .height(48.dp)
                                            .testTag("download_resume_button")
                                    ) {
                                        Icon(Icons.Rounded.PlayArrow, null, Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text(stringResource(R.string.action_resume))
                                    }
                                }
                            }
                        }

                        if (!blockedReason.isNullOrBlank()) {
                            Spacer(modifier = Modifier.height(8.dp))
                            Surface(
                                color = MaterialTheme.colorScheme.tertiaryContainer,
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = blockedReason,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onTertiaryContainer,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(10.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (failedCount > 0) {
                                Button(
                                    onClick = onRetryFailed,
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = MaterialTheme.colorScheme.tertiary
                                    ),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("retry_failed_button")
                                ) {
                                    Icon(Icons.Rounded.Refresh, null, Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(stringResource(R.string.action_retry_failed))
                                }
                            }
                            if (hasActiveOrPaused) {
                                OutlinedButton(
                                    onClick = onCancelAll,
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("cancel_all_downloads_button")
                                ) {
                                    Icon(Icons.Rounded.Cancel, null, Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(stringResource(R.string.action_cancel))
                                }
                            } else {
                                OutlinedButton(
                                    onClick = onClearFinished,
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("clear_finished_downloads_button")
                                ) {
                                    Text("Bersihkan Selesai")
                                }
                            }
                        }
                    }
                }
            }
        }

        if (tasks.isEmpty()) {
            item {
                EmptyStatePanel(
                    icon = Icons.Rounded.Download,
                    title = stringResource(R.string.empty_downloads_title),
                    description = stringResource(R.string.empty_downloads_desc)
                )
            }
        } else {
            val orderedTasks = tasks.sortedWith(
                compareBy<DownloadTaskEntity> { t ->
                    when (t.status) {
                        DownloadStatus.DOWNLOADING.name -> 0
                        DownloadStatus.FETCHING_META.name -> 1
                        DownloadStatus.QUEUED.name -> 2
                        DownloadStatus.PAUSED.name -> 3
                        DownloadStatus.FAILED.name,
                        DownloadStatus.INCOMPLETE.name,
                        DownloadStatus.PARTIAL_FAILED.name -> 4
                        else -> 5
                    }
                }.thenBy { it.addedAt }
            )
            items(orderedTasks, key = { it.chapterId }) { task ->
                DownloadTaskRow(
                    task = task,
                    onPrioritize = { onPrioritizeTask(task.chapterId) },
                    onRetry = { onRetryTask(task.chapterId) },
                    onCancel = { onCancelTask(task.chapterId) }
                )
            }
        }
    }
}

@Composable
private fun DownloadTaskRow(
    task: DownloadTaskEntity,
    onPrioritize: () -> Unit,
    onRetry: () -> Unit,
    onCancel: () -> Unit
) {
    val statusEnum = runCatching { DownloadStatus.valueOf(task.status) }.getOrDefault(DownloadStatus.QUEUED)
    val (label, bgColor, fgColor) = when (statusEnum) {
        DownloadStatus.DOWNLOADING -> Triple("Unduh", MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.primary)
        DownloadStatus.FETCHING_META -> Triple("Meta", MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.primary)
        DownloadStatus.QUEUED -> Triple("Antre", MaterialTheme.colorScheme.surfaceContainerHigh, MaterialTheme.colorScheme.onSurfaceVariant)
        DownloadStatus.PAUSED -> Triple("Jeda", MaterialTheme.colorScheme.tertiaryContainer, MaterialTheme.colorScheme.onTertiaryContainer)
        DownloadStatus.COMPLETED -> Triple("Selesai", MaterialTheme.colorScheme.secondaryContainer, MaterialTheme.colorScheme.onSecondaryContainer)
        DownloadStatus.INCOMPLETE, DownloadStatus.PARTIAL_FAILED -> Triple("Belum Lengkap", MaterialTheme.colorScheme.tertiaryContainer, MaterialTheme.colorScheme.onTertiaryContainer)
        DownloadStatus.FAILED -> Triple("Gagal", MaterialTheme.colorScheme.error.copy(alpha = 0.2f), MaterialTheme.colorScheme.error)
        DownloadStatus.CANCELLED -> Triple("Batal", MaterialTheme.colorScheme.surfaceContainerHigh, MaterialTheme.colorScheme.onSurfaceVariant)
    }

    val fraction = if (task.totalPages > 0) {
        task.completedPages.toFloat() / task.totalPages.toFloat()
    } else 0f

    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = task.mangaTitle,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        val src = com.example.data.remote.MangaSource.resolveSource(task.mangaId)
                            ?: com.example.data.remote.MangaSource.resolveSource(task.chapterId)
                        val shortBadge = src?.let { com.example.data.remote.MangaSource.shortBadge(it) }
                        if (shortBadge != null && src != null) {
                            StatusPill(
                                label = shortBadge,
                                containerColor = com.example.ui.components.sourceBadgeSolidColor(src).copy(alpha = 0.85f),
                                contentColor = androidx.compose.ui.graphics.Color.White
                            )
                        }
                        Text(
                            text = "Chapter ${Formatters.formatChapterNumber(task.chapterNumber)}" +
                                if (task.totalPages > 0) " • ${task.completedPages}/${task.totalPages} hal" else "",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                StatusPill(label = label, containerColor = bgColor, contentColor = fgColor)
                if (statusEnum == DownloadStatus.FAILED ||
                    statusEnum == DownloadStatus.INCOMPLETE ||
                    statusEnum == DownloadStatus.PARTIAL_FAILED ||
                    statusEnum == DownloadStatus.CANCELLED
                ) {
                    IconButton(
                        onClick = onRetry,
                        modifier = Modifier.testTag("retry_task_${task.chapterId}")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = "Coba ulang tugas ini",
                            tint = MaterialTheme.colorScheme.tertiary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
                if (statusEnum == DownloadStatus.QUEUED || statusEnum == DownloadStatus.PAUSED) {
                    IconButton(
                        onClick = onPrioritize,
                        modifier = Modifier.testTag("prioritize_task_${task.chapterId}")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.VerticalAlignTop,
                            contentDescription = "Prioritaskan ke atas",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
                IconButton(onClick = onCancel) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Hapus tugas",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
            Spacer(modifier = Modifier.height(6.dp))
            LinearProgressIndicator(
                progress = { fraction.coerceIn(0f, 1f) },
                color = when (statusEnum) {
                    DownloadStatus.COMPLETED -> MaterialTheme.colorScheme.secondary
                    DownloadStatus.FAILED -> MaterialTheme.colorScheme.error
                    else -> MaterialTheme.colorScheme.primary
                },
                trackColor = MaterialTheme.colorScheme.outlineVariant,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(4.dp)
                    .clip(CircleShape)
            )
            if (!task.errorMessage.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = task.errorMessage,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error
                )
            }
        }
    }
}
