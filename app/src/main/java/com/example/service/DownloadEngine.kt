package com.example.service

import android.content.Context
import com.example.data.local.ChapterDao
import com.example.data.local.DownloadStatus
import com.example.data.local.DownloadTaskDao
import com.example.data.local.DownloadTaskEntity
import com.example.data.local.PreferencesStore
import com.example.data.local.ShinigamiLibraryStorage
import com.example.data.remote.CircuitOpenException
import com.example.data.remote.DoujinDesuApiClient
import com.example.data.remote.FailedPageEntry
import com.example.data.remote.FailuresJson
import com.example.data.remote.KomikuApiClient
import com.example.data.remote.MangaSource
import com.example.data.remote.NhentaiApiClient
import com.example.data.remote.NonRetryableHttpException
import com.example.data.remote.OfflineChapterJson
import com.example.data.remote.OfflinePageJson
import com.example.data.remote.RateLimitHttpException
import com.example.data.remote.ResolvedChapterDetail
import com.example.data.remote.RetryPolicy
import com.example.data.remote.ShinigamiApiClient
import com.example.data.remote.VoratoonApiClient
import com.example.data.repository.MangaRepository
import com.example.util.ImageValidator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.util.ArrayDeque
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

/**
 * Fair round-robin concurrency limiter across active chapters.
 *
 * Replaces the previous global FIFO Semaphore, which caused severe head-of-line starvation:
 * Chapter 1 queued all 50+ pages ahead of Chapters 2..5, making 5-chapter parallel downloads
 * behave as if running strictly 1 chapter at a time.
 *
 * With FairChapterGate, every freed worker slot goes to the NEXT active chapter in round-robin
 * order, and `maxPermits` guarantees at least 1 slot per active chapter whenever possible.
 */
internal class FairChapterGate(
    private val maxWorkersProvider: () -> Int,
    private val activeChaptersProvider: () -> Int
) {
    private val lock = Mutex()
    private var inUse = 0
    private val chapterOrder = ArrayDeque<String>()
    private val chapterWaiters = HashMap<String, ArrayDeque<CompletableDeferred<Unit>>>()

    private fun effectiveLimit(): Int {
        // Strictly honor the user's chosen worker count (even 1 in relaxed mode).
        return maxWorkersProvider().coerceIn(1, 16)
    }

    suspend fun <T> withPermit(chapterId: String, block: suspend () -> T): T {
        val ticket = lock.withLock {
            if (inUse < effectiveLimit() && chapterOrder.isEmpty()) {
                inUse++
                null
            } else {
                val deferred = CompletableDeferred<Unit>()
                val queue = chapterWaiters.getOrPut(chapterId) { ArrayDeque() }
                if (chapterId !in chapterOrder) {
                    chapterOrder.addLast(chapterId)
                }
                queue.addLast(deferred)
                deferred
            }
        }

        if (ticket != null) {
            try {
                ticket.await()
            } catch (ce: CancellationException) {
                var needsRelease = false
                withContext(NonCancellable) {
                    lock.withLock {
                        val queue = chapterWaiters[chapterId]
                        val removed = queue?.remove(ticket) == true
                        if (queue != null && queue.isEmpty()) {
                            chapterWaiters.remove(chapterId)
                            chapterOrder.remove(chapterId)
                        }
                        // If ticket was already completed before cancellation arrived, we own a slot!
                        if (!removed && ticket.isCompleted && !ticket.isCancelled) {
                            needsRelease = true
                        }
                    }
                    if (needsRelease) release()
                }
                throw ce
            }
        }

        return try {
            block()
        } finally {
            withContext(NonCancellable) { release() }
        }
    }

    private suspend fun release() {
        val toWake = mutableListOf<CompletableDeferred<Unit>>()
        lock.withLock {
            inUse = (inUse - 1).coerceAtLeast(0)
            drainWaitersLocked(toWake)
        }
        toWake.forEach { it.complete(Unit) }
    }

    suspend fun onLimitChanged() {
        val toWake = mutableListOf<CompletableDeferred<Unit>>()
        lock.withLock {
            drainWaitersLocked(toWake)
        }
        toWake.forEach { it.complete(Unit) }
    }

    private fun drainWaitersLocked(toWake: MutableList<CompletableDeferred<Unit>>) {
        val limit = effectiveLimit()
        while (inUse < limit && chapterOrder.isNotEmpty()) {
            val chId = chapterOrder.removeFirst()
            val queue = chapterWaiters[chId]
            if (queue == null || queue.isEmpty()) {
                chapterWaiters.remove(chId)
                continue
            }
            val next = queue.removeFirst()
            if (queue.isEmpty()) {
                chapterWaiters.remove(chId)
            } else {
                // Move chapter to the back so the next chapter gets its fair turn immediately
                chapterOrder.addLast(chId)
            }
            inUse++
            toWake.add(next)
        }
    }
}

data class DownloadEngineTelemetry(
    val isRunning: Boolean = false,
    val isPaused: Boolean = false,
    val activeChapterTitle: String = "",
    val activeMangaTitle: String = "",
    val activeChapterCount: Int = 0,
    val currentChapterDonePages: Int = 0,
    val currentChapterTotalPages: Int = 0,
    val completedTasksInRun: Int = 0,
    val totalTasksInRun: Int = 0,
    val speedBytesPerSecond: Long = 0L,
    val sessionBytesDownloaded: Long = 0L,
    val activeWorkers: Int = 0,
    val lastError: String? = null,
    val blockedReason: String? = null
)

class DownloadEngine(
    private val context: Context,
    private val api: ShinigamiApiClient,
    private val nhentaiApi: NhentaiApiClient,
    private val doujinDesuApi: DoujinDesuApiClient,
    private val komikuApi: KomikuApiClient,
    private val voratoonApi: VoratoonApiClient,
    private val storage: ShinigamiLibraryStorage,
    private val chapterDao: ChapterDao,
    private val taskDao: DownloadTaskDao,
    private val repository: MangaRepository,
    private val preferencesStore: PreferencesStore
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _telemetry = MutableStateFlow(DownloadEngineTelemetry())
    val telemetry: StateFlow<DownloadEngineTelemetry> = _telemetry.asStateFlow()

    private val controlMutex = Mutex()
    private val runGeneration = AtomicLong(0L)
    private val cancelledChapterIds = ConcurrentHashMap.newKeySet<String>()
    private val activeChapterJobs = ConcurrentHashMap<String, Job>()
    private val inFlightChapterIds = ConcurrentHashMap.newKeySet<String>()
    private val activeChapterTitles = ConcurrentHashMap<String, Pair<String, String>>() // id -> (manga, ch)
    private val chapterProgressMap = ConcurrentHashMap<String, Pair<Int, Int>>() // id -> (done, total)
    private val lastDbPublishByChapter = ConcurrentHashMap<String, AtomicLong>()
    private val lastTelemetryPublishMs = AtomicLong(0L)
    private val prefetchedDetails = ConcurrentHashMap<String, ResolvedChapterDetail>()
    private val prefetchingIds = ConcurrentHashMap.newKeySet<String>()
    private val dispatchSignal = Channel<Unit>(Channel.CONFLATED)

    private var queueJob: Job? = null
    @Volatile
    private var pauseRequested = false
    @Volatile
    private var cancelRequested = false

    private val bytesWindow = AtomicLong(0L)
    private val sessionBytes = AtomicLong(0L)
    private var speedTickerJob: Job? = null

    fun startServiceIfNeeded() {
        pauseRequested = false
        cancelRequested = false
        DownloadForegroundService.start(context)
        dispatchSignal.trySend(Unit)
    }

    fun startProcessing() {
        scope.launch {
            controlMutex.withLock {
                if (queueJob?.isActive == true && !pauseRequested && !cancelRequested) {
                    dispatchSignal.trySend(Unit)
                    return@withLock
                }
                // Recover tasks stuck in DOWNLOADING/FETCHING_META if the process was killed earlier
                taskDao.requeueStaleActiveTasks()
                pauseRequested = false
                cancelRequested = false
                cancelledChapterIds.clear()
                activeChapterJobs.clear()
                inFlightChapterIds.clear()
                activeChapterTitles.clear()
                chapterProgressMap.clear()
                lastDbPublishByChapter.clear()
                val myRunGen = runGeneration.incrementAndGet()
                startSpeedTicker(myRunGen)
                queueJob = scope.launch {
                    runQueueLoop(myRunGen)
                }
            }
        }
    }

    fun pause() {
        val pausedGen = runGeneration.incrementAndGet()
        pauseRequested = true
        val jobsSnapshot = activeChapterJobs.values.toList()
        activeChapterJobs.clear()
        inFlightChapterIds.clear()
        activeChapterTitles.clear()
        chapterProgressMap.clear()
        prefetchedDetails.clear()
        prefetchingIds.clear()
        jobsSnapshot.forEach { it.cancel() }
        speedTickerJob?.cancel()
        dispatchSignal.trySend(Unit)
        _telemetry.update {
            it.copy(
                isPaused = true,
                isRunning = false,
                activeChapterCount = 0,
                speedBytesPerSecond = 0L,
                activeWorkers = 0
            )
        }
        DownloadForegroundService.pauseIdle(context)
        scope.launch {
            // Skip if user already resumed before this coroutine ran
            if (!pauseRequested || runGeneration.get() != pausedGen) return@launch
            val tasks = taskDao.getActiveTasks()
            tasks.forEach { t ->
                if (t.status == DownloadStatus.DOWNLOADING.name ||
                    t.status == DownloadStatus.FETCHING_META.name ||
                    t.status == DownloadStatus.QUEUED.name
                ) {
                    taskDao.updateProgress(
                        chapterId = t.chapterId,
                        status = DownloadStatus.PAUSED.name,
                        completed = t.completedPages,
                        total = t.totalPages,
                        failed = t.failedPages,
                        bytes = t.bytesDownloaded,
                        error = null
                    )
                }
            }
        }
    }

    fun resume() {
        scope.launch {
            taskDao.requeuePausedOrFailed()
            pauseRequested = false
            cancelRequested = false
            _telemetry.value = _telemetry.value.copy(blockedReason = null)
            startServiceIfNeeded()
            startProcessing()
        }
    }

    fun cancelAll() {
        val cancelGen = runGeneration.incrementAndGet()
        cancelRequested = true
        pauseRequested = false
        val jobsSnapshot = activeChapterJobs.values.toList()
        activeChapterJobs.clear()
        inFlightChapterIds.clear()
        activeChapterTitles.clear()
        chapterProgressMap.clear()
        lastDbPublishByChapter.clear()
        prefetchedDetails.clear()
        prefetchingIds.clear()
        jobsSnapshot.forEach { it.cancel() }
        queueJob?.cancel()
        speedTickerJob?.cancel()
        dispatchSignal.trySend(Unit)
        scope.launch {
            if (runGeneration.get() != cancelGen) return@launch
            val active = taskDao.getActiveTasks()
            active.forEach { t ->
                taskDao.updateProgress(
                    chapterId = t.chapterId,
                    status = DownloadStatus.CANCELLED.name,
                    completed = t.completedPages,
                    total = t.totalPages,
                    failed = t.failedPages,
                    bytes = t.bytesDownloaded,
                    error = "Dibatalkan"
                )
            }
            _telemetry.value = DownloadEngineTelemetry()
            DownloadForegroundService.stop(context)
        }
    }

    fun cancelTask(chapterId: String) {
        cancelledChapterIds.add(chapterId)
        activeChapterJobs.remove(chapterId)?.cancel()
        inFlightChapterIds.remove(chapterId)
        activeChapterTitles.remove(chapterId)
        chapterProgressMap.remove(chapterId)
        lastDbPublishByChapter.remove(chapterId)
        prefetchedDetails.remove(chapterId)
        prefetchingIds.remove(chapterId)
        dispatchSignal.trySend(Unit)
        scope.launch {
            val task = taskDao.getById(chapterId)
            taskDao.deleteById(chapterId)
            if (task != null) {
                cleanupTempFiles(storage.chapterDir(task.mangaId, task.folderName))
            }
        }
    }

    fun retryAllFailed() {
        scope.launch {
            val failed = taskDao.getFailedTasks()
            if (failed.isEmpty()) return@launch
            failed.forEach { task ->
                taskDao.updateProgress(
                    chapterId = task.chapterId,
                    status = DownloadStatus.QUEUED.name,
                    completed = task.completedPages,
                    total = task.totalPages,
                    failed = 0,
                    bytes = task.bytesDownloaded,
                    error = null
                )
            }
            pauseRequested = false
            cancelRequested = false
            startServiceIfNeeded()
            startProcessing()
        }
    }

    fun retryTask(chapterId: String) {
        scope.launch {
            val task = taskDao.getById(chapterId) ?: return@launch
            cancelledChapterIds.remove(chapterId)
            taskDao.updateProgress(
                chapterId = task.chapterId,
                status = DownloadStatus.QUEUED.name,
                completed = task.completedPages,
                total = task.totalPages,
                failed = 0,
                bytes = task.bytesDownloaded,
                error = null
            )
            pauseRequested = false
            cancelRequested = false
            _telemetry.update { it.copy(blockedReason = null) }
            startServiceIfNeeded()
            startProcessing()
        }
    }

    fun clearCompleted() {
        scope.launch {
            taskDao.clearFinished()
        }
    }

    fun prioritizeTask(chapterId: String) {
        scope.launch {
            val minTime = taskDao.getMinAddedAt() ?: System.currentTimeMillis()
            taskDao.updateAddedAt(chapterId, minTime - 100L)
            dispatchSignal.trySend(Unit)
        }
    }

    private fun startSpeedTicker(myRunGen: Long) {
        speedTickerJob?.cancel()
        bytesWindow.set(0L)
        sessionBytes.set(0L)
        speedTickerJob = scope.launch {
            while (runGeneration.get() == myRunGen && !pauseRequested && !cancelRequested) {
                delay(1000L)
                val speed = bytesWindow.getAndSet(0L)
                if (runGeneration.get() == myRunGen && _telemetry.value.isRunning) {
                    _telemetry.value = _telemetry.value.copy(
                        speedBytesPerSecond = speed,
                        sessionBytesDownloaded = sessionBytes.get()
                    )
                } else if (runGeneration.get() != myRunGen || pauseRequested || cancelRequested) {
                    break
                }
            }
        }
    }

    private fun isRunAborted(myRunGen: Long): Boolean {
        return pauseRequested || cancelRequested || runGeneration.get() != myRunGen
    }

    private fun isTaskAborted(myRunGen: Long, chapterId: String): Boolean {
        return isRunAborted(myRunGen) || chapterId in cancelledChapterIds
    }

    private suspend fun runQueueLoop(myRunGen: Long) {
        val completedInRun = AtomicInteger(0)
        val dirtyIndexFlag = AtomicInteger(0)
        val touchedMangaIds = ConcurrentHashMap.newKeySet<String>()
        var prefsCollectorJob: Job? = null
        val prefetchJobs = ConcurrentHashMap<String, Job>()

        try {
            val initialPrefs = preferencesStore.preferences.first()
            val livePrefs = AtomicReference(initialPrefs)
            val liveWorkerCount = AtomicInteger(initialPrefs.workerCount.coerceIn(1, 16))
            // Fair round-robin gate guarantees ALL active chapters download pages simultaneously
            val fairChapterGate = FairChapterGate(
                maxWorkersProvider = { liveWorkerCount.get() },
                activeChaptersProvider = { inFlightChapterIds.size }
            )

            prefsCollectorJob = scope.launch {
                preferencesStore.preferences.collect { updated ->
                    val prev = livePrefs.getAndSet(updated)
                    val prevWorkers = liveWorkerCount.getAndSet(updated.workerCount.coerceIn(1, 16))
                    val newWorkers = updated.workerCount.coerceIn(1, 16)
                    if (newWorkers > prevWorkers) {
                        fairChapterGate.onLimitChanged()
                    }
                    if (prev.concurrentChapters != updated.concurrentChapters ||
                        prevWorkers != newWorkers ||
                        prev.wifiOnlyDownload != updated.wifiOnlyDownload ||
                        prev.maxStorageLimitGb != updated.maxStorageLimitGb
                    ) {
                        dispatchSignal.trySend(Unit)
                    }
                }
            }

            var lastStorageCheckAtMs = 0L
            var cachedStorageBytes = 0L
            var lastCheckedCompletedCount = -1

            while (!isRunAborted(myRunGen)) {
                val prefs = livePrefs.get()
                val chapterLimit = prefs.concurrentChapters.coerceIn(1, 5)
                val activeWorkerLabel = liveWorkerCount.get().coerceIn(1, 16)

                // Smart Filter 1: Wi-Fi Only
                if (prefs.wifiOnlyDownload && !com.example.util.NetworkUtils.isUnmeteredWifiConnected(context)) {
                    _telemetry.value = _telemetry.value.copy(
                        isRunning = false,
                        isPaused = true,
                        speedBytesPerSecond = 0L,
                        blockedReason = "Menunggu koneksi Wi-Fi…"
                    )
                    pauseRequested = true
                    break
                }

                // Smart Filter 2: Max Storage Limit (throttled to avoid recursive directory scans every pulse)
                if (prefs.maxStorageLimitGb > 0) {
                    val now = System.currentTimeMillis()
                    val currentCompleted = completedInRun.get()
                    if (now - lastStorageCheckAtMs >= 4_000L || currentCompleted != lastCheckedCompletedCount) {
                        cachedStorageBytes = runCatching { repository.getTotalMangaStorageBytes() }
                            .getOrDefault(cachedStorageBytes)
                        lastStorageCheckAtMs = now
                        lastCheckedCompletedCount = currentCompleted
                    }
                    val limitBytes = prefs.maxStorageLimitGb.toLong() * 1024L * 1024L * 1024L
                    if (cachedStorageBytes >= limitBytes) {
                        _telemetry.value = _telemetry.value.copy(
                            isRunning = false,
                            isPaused = true,
                            speedBytesPerSecond = 0L,
                            blockedReason = "Batas penyimpanan ${prefs.maxStorageLimitGb} GB tercapai. Hapus chapter terbaca terlebih dahulu."
                        )
                        pauseRequested = true
                        break
                    }
                }

                if (_telemetry.value.blockedReason != null) {
                    _telemetry.value = _telemetry.value.copy(blockedReason = null)
                }

                val availableSlots = (chapterLimit - inFlightChapterIds.size).coerceAtLeast(0)
                val fetchLimit = (chapterLimit + 4).coerceAtLeast(6)
                val nextQueueRows = taskDao.getNextQueuedTasks(limit = fetchLimit)

                if (availableSlots > 0) {
                    val candidates = nextQueueRows
                        .filter { task ->
                            if (task.chapterId in cancelledChapterIds) {
                                cancelledChapterIds.remove(task.chapterId)
                                prefetchedDetails.remove(task.chapterId)
                                taskDao.deleteById(task.chapterId)
                                false
                            } else {
                                task.chapterId !in inFlightChapterIds
                            }
                        }
                        .take(availableSlots)

                    for (nextTask in candidates) {
                        if (isRunAborted(myRunGen)) break
                        if (!inFlightChapterIds.add(nextTask.chapterId)) continue
                        activeChapterTitles[nextTask.chapterId] =
                            nextTask.mangaTitle to "Ch. ${formatChNum(nextTask.chapterNumber)}"
                        chapterProgressMap[nextTask.chapterId] =
                            nextTask.completedPages to nextTask.totalPages

                        val job = scope.launch {
                            var finishedNormally = false
                            try {
                                processChapterTask(
                                    myRunGen = myRunGen,
                                    task = nextTask,
                                    chapterGate = fairChapterGate,
                                    liveWorkerCount = liveWorkerCount
                                )
                                finishedNormally = !isTaskAborted(myRunGen, nextTask.chapterId)
                                if (finishedNormally) {
                                    touchedMangaIds.add(nextTask.mangaId)
                                }
                            } catch (_: CancellationException) {
                                // Cancelled gracefully by pause/cancel/single-cancel
                            } finally {
                                activeChapterJobs.remove(nextTask.chapterId)
                                inFlightChapterIds.remove(nextTask.chapterId)
                                activeChapterTitles.remove(nextTask.chapterId)
                                chapterProgressMap.remove(nextTask.chapterId)
                                lastDbPublishByChapter.remove(nextTask.chapterId)
                                prefetchedDetails.remove(nextTask.chapterId)
                                prefetchingIds.remove(nextTask.chapterId)

                                if (nextTask.chapterId in cancelledChapterIds) {
                                    cancelledChapterIds.remove(nextTask.chapterId)
                                } else if (finishedNormally && !isRunAborted(myRunGen)) {
                                    val done = completedInRun.incrementAndGet()
                                    dirtyIndexFlag.incrementAndGet()
                                    if (done % 5 == 0) {
                                        touchedMangaIds.forEach { id ->
                                            runCatching { repository.recomputeMangaStats(id) }
                                        }
                                        touchedMangaIds.clear()
                                        runCatching { repository.refreshLibraryIndex() }
                                        dirtyIndexFlag.set(0)
                                    }
                                }
                                publishAggregateTelemetry(
                                    myRunGen = myRunGen,
                                    completed = completedInRun.get(),
                                    workerCount = liveWorkerCount.get()
                                )
                                dispatchSignal.trySend(Unit)
                            }
                        }
                        activeChapterJobs[nextTask.chapterId] = job
                    }
                }

                // Background metadata prefetch for the next 1-2 queued chapters so chapter transitions have 0 HTTP meta stall
                if (!isRunAborted(myRunGen) && (prefetchedDetails.size + prefetchingIds.size) < 2) {
                    val upcoming = nextQueueRows.filter { task ->
                        task.chapterId !in inFlightChapterIds &&
                            task.chapterId !in cancelledChapterIds &&
                            !prefetchedDetails.containsKey(task.chapterId) &&
                            task.chapterId !in prefetchingIds
                    }.take(2 - (prefetchedDetails.size + prefetchingIds.size))

                    for (preTask in upcoming) {
                        if (!prefetchingIds.add(preTask.chapterId)) continue
                        val preJob = scope.launch {
                            try {
                                val hasCachedManifest = storage.readChapterJson(preTask.mangaId, preTask.folderName)
                                    ?.pages?.isNotEmpty() == true
                                if (!hasCachedManifest && !isTaskAborted(myRunGen, preTask.chapterId)) {
                                    val source = MangaSource.resolveSource(preTask.mangaId)
                                        ?: MangaSource.resolveSource(preTask.chapterId)
                                    if (source != null) {
                                        val detail = fetchChapterDetail(source, preTask)
                                        if (!isTaskAborted(myRunGen, preTask.chapterId) && detail.pages.isNotEmpty()) {
                                            prefetchedDetails[preTask.chapterId] = detail
                                        }
                                    }
                                }
                            } catch (_: CancellationException) {
                                // Ignore cancel
                            } catch (_: Exception) {
                                // Let main task handle metadata errors formally when scheduled
                            } finally {
                                prefetchingIds.remove(preTask.chapterId)
                                prefetchJobs.remove(preTask.chapterId)
                            }
                        }
                        prefetchJobs[preTask.chapterId] = preJob
                    }
                }

                // Exit loop once no chapters remain in flight or queued
                val queuedLeft = taskDao.countQueuedTasks()
                if (inFlightChapterIds.isEmpty() && queuedLeft == 0) break

                publishAggregateTelemetry(
                    myRunGen = myRunGen,
                    completed = completedInRun.get(),
                    workerCount = activeWorkerLabel,
                    queuedCountOverride = queuedLeft
                )

                // Wait for any chapter completion, new enqueue, preference change, or a 1000ms safety pulse
                withTimeoutOrNull(1_000L) {
                    dispatchSignal.receive()
                }
            }

            // Ensure all remaining stats are flushed when finishing naturally
            if (touchedMangaIds.isNotEmpty()) {
                touchedMangaIds.forEach { id ->
                    runCatching { repository.recomputeMangaStats(id) }
                }
                touchedMangaIds.clear()
            }
        } catch (_: CancellationException) {
            // Cancelled gracefully
        } finally {
            prefsCollectorJob?.cancel()
            prefetchJobs.values.forEach { it.cancel() }
            prefetchJobs.clear()
            prefetchedDetails.clear()
            prefetchingIds.clear()

            val remainingJobs = activeChapterJobs.values.toList()
            activeChapterJobs.clear()
            remainingJobs.forEach { it.cancel() }
            inFlightChapterIds.clear()
            activeChapterTitles.clear()
            chapterProgressMap.clear()

            if (dirtyIndexFlag.get() > 0 || touchedMangaIds.isNotEmpty()) {
                touchedMangaIds.forEach { id ->
                    runCatching { repository.recomputeMangaStats(id) }
                }
                runCatching { repository.refreshLibraryIndex() }
            }

            controlMutex.withLock {
                if (runGeneration.get() == myRunGen) {
                    val hasMoreQueued = !pauseRequested && !cancelRequested &&
                        runCatching { taskDao.countQueuedTasks() > 0 }.getOrDefault(false)
                    if (hasMoreQueued) {
                        val nextGen = runGeneration.incrementAndGet()
                        startSpeedTicker(nextGen)
                        queueJob = scope.launch {
                            runQueueLoop(nextGen)
                        }
                    } else {
                        speedTickerJob?.cancel()
                        val stillPaused = pauseRequested
                        _telemetry.value = _telemetry.value.copy(
                            isRunning = false,
                            isPaused = stillPaused,
                            activeChapterCount = 0,
                            speedBytesPerSecond = 0L,
                            activeWorkers = 0
                        )
                        if (!stillPaused) {
                            DownloadForegroundService.stop(context)
                        } else {
                            // Release WakeLock when auto-paused (e.g. Wi-Fi lost or storage limit hit)
                            DownloadForegroundService.pauseIdle(context)
                        }
                    }
                }
            }
        }
    }

    private suspend fun publishAggregateTelemetry(
        myRunGen: Long,
        completed: Int,
        workerCount: Int,
        queuedCountOverride: Int? = null
    ) {
        if (isRunAborted(myRunGen)) return
        val titles = activeChapterTitles.values.toList()
        val firstPair = titles.firstOrNull()
        val activeCount = inFlightChapterIds.size
        val queuedLeft = queuedCountOverride ?: runCatching { taskDao.countQueuedTasks() }.getOrDefault(0)
        // queuedLeft includes still-QUEUED rows; add activeCount for total remaining
        val totalInRun = completed + queuedLeft + activeCount
        val progressSnapshot = chapterProgressMap.values.toList()
        val sumDone = progressSnapshot.sumOf { it.first }
        val sumTotal = progressSnapshot.sumOf { it.second }

        val headlineTitle = when {
            activeCount > 1 && firstPair != null -> "${firstPair.second} (+${activeCount - 1} ch)"
            firstPair != null -> firstPair.second
            else -> ""
        }

        _telemetry.update {
            it.copy(
                isRunning = activeCount > 0 || queuedLeft > 0,
                isPaused = false,
                activeMangaTitle = firstPair?.first.orEmpty(),
                activeChapterTitle = headlineTitle,
                activeChapterCount = activeCount,
                currentChapterDonePages = sumDone,
                currentChapterTotalPages = sumTotal,
                completedTasksInRun = completed,
                totalTasksInRun = maxOf(totalInRun, completed + activeCount),
                sessionBytesDownloaded = sessionBytes.get(),
                activeWorkers = workerCount
            )
        }
    }

    private suspend fun downloadPageForSource(
        source: String,
        url: String,
        targetFile: File,
        mangaId: String,
        jobTag: String
    ): Long = when (source) {
        MangaSource.NHENTAI -> nhentaiApi.downloadToFile(
            url = url,
            targetFile = targetFile,
            extraHeaders = NhentaiApiClient.defaultHeaders(),
            jobTag = jobTag
        )
        MangaSource.DOUJINDESU -> doujinDesuApi.downloadToFile(
            url = url,
            targetFile = targetFile,
            extraHeaders = DoujinDesuApiClient.defaultHeaders(),
            jobTag = jobTag
        )
        MangaSource.KOMIKU -> komikuApi.downloadToFile(
            url = url,
            targetFile = targetFile,
            extraHeaders = KomikuApiClient.imageHeadersFor(url),
            jobTag = jobTag
        )
        MangaSource.VORATOON -> voratoonApi.downloadToFile(
            url = url,
            targetFile = targetFile,
            extraHeaders = voratoonApi.dynamicImageHeadersFor(url),
            jobTag = jobTag
        )
        MangaSource.SHINIGAMI -> api.downloadToFile(
            url = url,
            targetFile = targetFile,
            mangaIdHint = mangaId,
            jobTag = jobTag
        )
        else -> throw IllegalArgumentException("Sumber tidak dikenal: $source")
    }

    /**
     * Retries downloading a single missing or corrupt page from ReaderScreen without
     * shifting indices or touching valid neighboring pages.
     */
    suspend fun retrySinglePage(
        mangaId: String,
        chapterId: String,
        folderName: String,
        pageIndex: Int
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val source = MangaSource.resolveSource(mangaId)
                ?: MangaSource.resolveSource(chapterId)
                ?: throw IllegalArgumentException("Sumber tidak dikenali untuk chapter '$chapterId'.")
            val json = storage.readChapterJson(mangaId, folderName)
                ?: throw IllegalStateException("Manifest chapter.json tidak ditemukan.")
            val page = json.pages.firstOrNull { it.i == pageIndex }
                ?: throw IllegalArgumentException("Halaman #$pageIndex tidak ada di manifest.")
            if (page.src.isBlank()) {
                throw IllegalStateException("URL sumber halaman #$pageIndex kosong.")
            }
            val chapterDir = storage.chapterDir(mangaId, folderName)
            val targetFile = File(chapterDir, page.file)
            val maxRetries = 3
            var lastErr: Exception? = null
            var downloaded = false

            for (attempt in 1..maxRetries) {
                try {
                    val effectiveUrl = when {
                        source == MangaSource.NHENTAI && attempt > 1 -> nhentaiApi.rotatePageUrl(page.src, attempt - 1)
                        else -> page.src
                    }
                    downloadPageForSource(
                        source = source,
                        url = effectiveUrl,
                        targetFile = targetFile,
                        mangaId = mangaId,
                        jobTag = "retry_p${pageIndex}_a$attempt"
                    )
                    downloaded = true
                    break
                } catch (e: NonRetryableHttpException) {
                    lastErr = e
                    break
                } catch (e: CircuitOpenException) {
                    lastErr = e
                    break
                } catch (e: RateLimitHttpException) {
                    lastErr = e
                    if (attempt < maxRetries) {
                        delay(RetryPolicy.computeBackoffWithJitterMs(attempt, retryAfterMs = e.retryAfterMs))
                    }
                } catch (e: Exception) {
                    lastErr = e
                    if (attempt < maxRetries) {
                        delay(RetryPolicy.computeBackoffWithJitterMs(attempt))
                    }
                }
            }
            if (!downloaded || !ImageValidator.isValidImageFile(targetFile)) {
                throw lastErr ?: IllegalStateException("Gagal mengunduh ulang halaman #$pageIndex.")
            }

            // Persist real pixel bounds for the retried page into chapter.json
            val (realW, realH) = ImageValidator.readImageBounds(targetFile)
            if (realW > 0 && realH > 0 && (page.w != realW || page.h != realH)) {
                storage.writeChapterJson(
                    mangaId = mangaId,
                    folderName = folderName,
                    chapterJson = json.copy(
                        pages = json.pages.map { p ->
                            if (p.i == pageIndex) p.copy(w = realW, h = realH) else p
                        }
                    )
                )
            }

            // Recompute manifest integrity, update failures.json and DB honestly
            val (_, entries) = storage.getManifestPagesForChapter(mangaId, folderName)
            val failedEntries = entries.filter { !it.isValid }.map {
                FailedPageEntry(
                    i = it.index,
                    file = it.fileName,
                    src = it.srcUrl,
                    w = it.width,
                    h = it.height,
                    error = it.error ?: "Halaman gagal dimuat"
                )
            }
            storage.writeFailuresJson(
                mangaId = mangaId,
                folderName = folderName,
                failures = FailuresJson(
                    mangaId = mangaId,
                    chapterId = chapterId,
                    folderName = folderName,
                    failedPages = failedEntries
                )
            )
            val totalPages = entries.size
            val validCount = entries.count { it.isValid }
            val failedCount = failedEntries.size
            val isComplete = failedCount == 0 && validCount == totalPages && totalPages > 0
            val totalSize = storage.computeDirectorySize(chapterDir)
            chapterDao.updateDownloadResult(
                chapterId = chapterId,
                totalPages = totalPages,
                downloadedPages = validCount,
                failedPages = failedCount,
                isDownloaded = isComplete,
                downloadedAt = System.currentTimeMillis(),
                sizeBytes = totalSize,
                prevId = json.prevChapterId,
                nextId = json.nextChapterId
            )
            taskDao.getById(chapterId)?.let {
                taskDao.updateProgress(
                    chapterId = chapterId,
                    status = if (isComplete) DownloadStatus.COMPLETED.name else DownloadStatus.INCOMPLETE.name,
                    completed = validCount,
                    total = totalPages,
                    failed = failedCount,
                    bytes = totalSize,
                    error = if (failedCount > 0) "$failedCount halaman belum lengkap" else null
                )
            }
            repository.recomputeMangaStats(mangaId)
            targetFile
        }
    }

    private suspend fun processChapterTask(
        myRunGen: Long,
        task: DownloadTaskEntity,
        chapterGate: FairChapterGate,
        liveWorkerCount: AtomicInteger
    ) {
        if (isTaskAborted(myRunGen, task.chapterId)) return
        val chapterDir = storage.chapterDir(task.mangaId, task.folderName)

        // Zero-network fast skip ONLY when chapter.json and EVERY listed image pass two-gate/magic-bytes validation
        val localJson = storage.readChapterJson(task.mangaId, task.folderName)
        if (localJson != null && localJson.pages.isNotEmpty()) {
            val invalidPages = localJson.pages.filter { page ->
                !ImageValidator.isValidImageFile(File(chapterDir, page.file))
            }
            if (invalidPages.isEmpty()) {
                cleanupTempFiles(chapterDir, onlyOlderThanMs = 0L)
                val totalSize = storage.computeDirectorySize(chapterDir)
                val pageCount = localJson.pages.size
                storage.writeFailuresJson(
                    mangaId = task.mangaId,
                    folderName = task.folderName,
                    failures = FailuresJson(
                        mangaId = task.mangaId,
                        chapterId = task.chapterId,
                        folderName = task.folderName,
                        failedPages = emptyList()
                    )
                )
                chapterDao.updateDownloadResult(
                    chapterId = task.chapterId,
                    totalPages = pageCount,
                    downloadedPages = pageCount,
                    failedPages = 0,
                    isDownloaded = true,
                    downloadedAt = System.currentTimeMillis(),
                    sizeBytes = totalSize,
                    prevId = localJson.prevChapterId,
                    nextId = localJson.nextChapterId
                )
                taskDao.updateProgress(
                    chapterId = task.chapterId,
                    status = DownloadStatus.COMPLETED.name,
                    completed = pageCount,
                    total = pageCount,
                    failed = 0,
                    bytes = totalSize,
                    error = null
                )
                return
            }
            // Note: DO NOT delete failures.json when incomplete — fall through to re-download invalid/missing pages
        }

        // Preserve existing completedPages so UI progress never flashes back to 0% on resume
        taskDao.updateProgress(
            chapterId = task.chapterId,
            status = DownloadStatus.FETCHING_META.name,
            completed = task.completedPages,
            total = task.totalPages,
            failed = 0,
            bytes = task.bytesDownloaded
        )

        val resolvedSource = MangaSource.resolveSource(task.mangaId)
            ?: MangaSource.resolveSource(task.chapterId)
            ?: run {
                taskDao.updateProgress(
                    chapterId = task.chapterId,
                    status = DownloadStatus.FAILED.name,
                    completed = task.completedPages,
                    total = task.totalPages,
                    failed = maxOf(task.failedPages, 1),
                    bytes = task.bytesDownloaded,
                    error = "Sumber tidak dikenali untuk '${task.mangaId}' (wajib prefix sh_/nh_/dd_/km_/vt_)."
                )
                return
            }
        val isNhentai = resolvedSource == MangaSource.NHENTAI

        val cachedManifest = localJson?.takeIf { json ->
            json.pages.isNotEmpty() && json.pages.all { p ->
                val src = p.src
                src.startsWith("http://") || src.startsWith("https://")
            } && json.pages.none { p ->
                val src = p.src
                src.contains("\\u00") || src.contains("\\/") || src.contains("&amp;")
            }
        }
        val canResumeFromManifest = cachedManifest != null

        val offlinePages: List<OfflinePageJson>
        val prevChapterId: String?
        val nextChapterId: String?

        if (cachedManifest != null) {
            offlinePages = cachedManifest.pages
            prevChapterId = cachedManifest.prevChapterId
            nextChapterId = cachedManifest.nextChapterId
        } else {
            val detail = try {
                prefetchedDetails.remove(task.chapterId) ?: fetchChapterDetail(resolvedSource, task)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (isTaskAborted(myRunGen, task.chapterId)) return
                taskDao.updateProgress(
                    chapterId = task.chapterId,
                    status = DownloadStatus.FAILED.name,
                    completed = task.completedPages,
                    total = task.totalPages,
                    failed = maxOf(task.failedPages, 1),
                    bytes = task.bytesDownloaded,
                    error = e.message ?: "Gagal mengambil detail chapter"
                )
                _telemetry.update { it.copy(lastError = e.message) }
                return
            }

            if (isTaskAborted(myRunGen, task.chapterId)) return

            if (detail.pages.isEmpty()) {
                taskDao.updateProgress(
                    chapterId = task.chapterId,
                    status = DownloadStatus.FAILED.name,
                    completed = 0,
                    total = 0,
                    failed = 0,
                    bytes = 0L,
                    error = "Daftar halaman kosong"
                )
                return
            }

            // Persist chapter.json with w/h dimensions BEFORE images finish so reader aspect ratios are ready.
            val orderedDetailPages = detail.pages.sortedWith(
                compareBy<com.example.data.remote.ResolvedPage> { it.index }
                    .thenComparator { a, b ->
                        com.example.data.local.NaturalOrderComparator.compare(a.originalFilename, b.originalFilename)
                    }
            )
            offlinePages = orderedDetailPages.mapIndexed { idx, page ->
                val pageNumber = idx + 1
                val fileName = storage.formatPageFileName(pageNumber, page.originalFilename)
                OfflinePageJson(
                    i = pageNumber,
                    file = fileName,
                    src = page.url,
                    w = page.width,
                    h = page.height,
                    prevChapterId = detail.prevChapterId,
                    nextChapterId = detail.nextChapterId
                )
            }
            prevChapterId = detail.prevChapterId
            nextChapterId = detail.nextChapterId
            storage.writeChapterJson(
                mangaId = task.mangaId,
                folderName = task.folderName,
                chapterJson = OfflineChapterJson(
                    mangaId = task.mangaId,
                    chapterId = task.chapterId,
                    chapterNumber = task.chapterNumber,
                    title = task.chapterTitle,
                    prevChapterId = prevChapterId,
                    nextChapterId = nextChapterId,
                    pages = offlinePages
                )
            )
        }

        val totalPages = offlinePages.size
        val doneCounter = AtomicInteger(0)
        val failCounter = AtomicInteger(0)
        val bytesCounter = AtomicLong(0L)
        val failedEntries = mutableListOf<FailedPageEntry>()
        val failedListMutex = Mutex()
        chapterProgressMap[task.chapterId] = task.completedPages.coerceAtMost(totalPages) to totalPages

        taskDao.updateProgress(
            chapterId = task.chapterId,
            status = DownloadStatus.DOWNLOADING.name,
            completed = task.completedPages.coerceAtMost(totalPages),
            total = totalPages,
            failed = 0,
            bytes = task.bytesDownloaded
        )

        // Bounded per-chapter worker pool feeding only missing/invalid pages through the fair round-robin gate.
        // We track real pixel bounds inline per page so we never re-scan 50+ files sequentially at chapter end.
        val resolvedBounds = ConcurrentHashMap<Int, Pair<Int, Int>>()
        val pendingPages = mutableListOf<OfflinePageJson>()
        for (page in offlinePages) {
            val targetFile = File(chapterDir, page.file)
            if (ImageValidator.isValidImageFile(targetFile)) {
                bytesCounter.addAndGet(targetFile.length())
                doneCounter.incrementAndGet()
                if (page.w <= 0 || page.h <= 0) {
                    val (realW, realH) = ImageValidator.readImageBounds(targetFile)
                    if (realW > 0 && realH > 0) {
                        resolvedBounds[page.i] = realW to realH
                    }
                }
            } else {
                if (targetFile.exists()) runCatching { targetFile.delete() }
                pendingPages.add(page)
            }
        }
        publishChapterProgress(myRunGen, task.chapterId, doneCounter.get(), totalPages, 0, bytesCounter.get())

        if (pendingPages.isNotEmpty()) {
            val pageChannel = Channel<OfflinePageJson>(capacity = Channel.UNLIMITED)
            for (page in pendingPages) {
                pageChannel.trySend(page)
            }
            pageChannel.close()

            // Spawn up to min(pending, 16) lightweight coroutines so raising workerCount slider mid-chapter takes effect immediately
            val poolCoroutines = minOf(pendingPages.size, 16).coerceAtLeast(1)

            coroutineScope {
                repeat(poolCoroutines) {
                    launch(Dispatchers.IO) {
                        for (page in pageChannel) {
                            if (isTaskAborted(myRunGen, task.chapterId)) break
                            val targetFile = File(chapterDir, page.file)

                            var lastErr: String? = null
                            var succeeded = false
                            val maxRetries = if (canResumeFromManifest) 4 else 3

                            for (attempt in 1..maxRetries) {
                                if (isTaskAborted(myRunGen, task.chapterId)) break
                                var waitBeforeRetryMs: Long? = null
                                var fatalBreak = false

                                // Permit wraps ONLY the active HTTP transfer so retry backoff sleeps never hold workers idle!
                                chapterGate.withPermit(task.chapterId) {
                                    if (isTaskAborted(myRunGen, task.chapterId)) {
                                        fatalBreak = true
                                        return@withPermit
                                    }
                                    try {
                                        val effectiveUrl = when {
                                            isNhentai && attempt > 1 -> nhentaiApi.rotatePageUrl(page.src, attempt - 1)
                                            else -> page.src
                                        }
                                        val written = downloadPageForSource(
                                            source = resolvedSource,
                                            url = effectiveUrl,
                                            targetFile = targetFile,
                                            mangaId = task.mangaId,
                                            jobTag = "r${myRunGen}_p${page.i}_a$attempt"
                                        )
                                        bytesWindow.addAndGet(written)
                                        sessionBytes.addAndGet(written)
                                        bytesCounter.addAndGet(written)
                                        succeeded = true
                                    } catch (e: CancellationException) {
                                        throw e
                                    } catch (e: NonRetryableHttpException) {
                                        lastErr = e.message ?: "HTTP ${e.code}"
                                        fatalBreak = true
                                    } catch (e: CircuitOpenException) {
                                        lastErr = e.message
                                        fatalBreak = true
                                    } catch (e: RateLimitHttpException) {
                                        lastErr = e.message ?: "HTTP ${e.code}"
                                        if (attempt < maxRetries && !isTaskAborted(myRunGen, task.chapterId)) {
                                            waitBeforeRetryMs = RetryPolicy.computeBackoffWithJitterMs(
                                                attempt = attempt,
                                                retryAfterMs = e.retryAfterMs
                                            )
                                        }
                                    } catch (e: Exception) {
                                        lastErr = e.message ?: "Error jaringan"
                                        if (attempt < maxRetries && !isTaskAborted(myRunGen, task.chapterId)) {
                                            waitBeforeRetryMs = RetryPolicy.computeBackoffWithJitterMs(attempt)
                                        }
                                    }
                                }

                                if (succeeded || fatalBreak) break
                                val backoffMs = waitBeforeRetryMs
                                if (backoffMs != null && backoffMs > 0L && !isTaskAborted(myRunGen, task.chapterId)) {
                                    delay(backoffMs)
                                }
                            }

                            if (isTaskAborted(myRunGen, task.chapterId)) break

                            // Bounds decoding & DB/telemetry publishing run completely OUTSIDE FairChapterGate
                            if (succeeded) {
                                if (page.w <= 0 || page.h <= 0) {
                                    val (realW, realH) = ImageValidator.readImageBounds(targetFile)
                                    if (realW > 0 && realH > 0) {
                                        resolvedBounds[page.i] = realW to realH
                                    }
                                }
                                val done = doneCounter.incrementAndGet()
                                publishChapterProgress(myRunGen, task.chapterId, done, totalPages, failCounter.get(), bytesCounter.get())
                            } else {
                                val fails = failCounter.incrementAndGet()
                                failedListMutex.withLock {
                                    failedEntries.add(
                                        FailedPageEntry(
                                            i = page.i,
                                            file = page.file,
                                            src = page.src,
                                            w = page.w,
                                            h = page.h,
                                            error = lastErr ?: "Gagal setelah ${maxRetries}x retry"
                                        )
                                    )
                                }
                                publishChapterProgress(myRunGen, task.chapterId, doneCounter.get(), totalPages, fails, bytesCounter.get())
                            }
                        }
                    }
                }
            }
        }

        // Persist decoded bounds collected inline into chapter.json without re-decoding every file on disk
        if (task.chapterId !in cancelledChapterIds && resolvedBounds.isNotEmpty()) {
            var boundsUpdated = false
            val updatedPages = offlinePages.map { page ->
                val dims = resolvedBounds[page.i]
                if (dims != null && dims.first > 0 && dims.second > 0 && (dims.first != page.w || dims.second != page.h)) {
                    boundsUpdated = true
                    page.copy(w = dims.first, h = dims.second)
                } else {
                    page
                }
            }
            if (boundsUpdated) {
                storage.writeChapterJson(
                    mangaId = task.mangaId,
                    folderName = task.folderName,
                    chapterJson = OfflineChapterJson(
                        mangaId = task.mangaId,
                        chapterId = task.chapterId,
                        chapterNumber = task.chapterNumber,
                        title = task.chapterTitle,
                        prevChapterId = prevChapterId,
                        nextChapterId = nextChapterId,
                        pages = updatedPages
                    )
                )
            }
        }

        // Write failures.json (deletes it automatically if empty)
        if (task.chapterId !in cancelledChapterIds) {
            storage.writeFailuresJson(
                mangaId = task.mangaId,
                folderName = task.folderName,
                failures = FailuresJson(
                    mangaId = task.mangaId,
                    chapterId = task.chapterId,
                    folderName = task.folderName,
                    failedPages = failedEntries.sortedBy { it.i }
                )
            )
        }

        cleanupTempFiles(chapterDir)

        if (pauseRequested && task.chapterId !in cancelledChapterIds) {
            taskDao.updateProgress(
                chapterId = task.chapterId,
                status = DownloadStatus.PAUSED.name,
                completed = doneCounter.get(),
                total = totalPages,
                failed = failCounter.get(),
                bytes = bytesCounter.get()
            )
            return
        }
        if (isTaskAborted(myRunGen, task.chapterId)) return

        val finalDone = doneCounter.get()
        val finalFailed = failCounter.get()
        val totalSize = bytesCounter.get()
        val isComplete = finalFailed == 0 && finalDone == totalPages && totalPages > 0
        val finalStatus = when {
            isComplete -> DownloadStatus.COMPLETED
            finalDone > 0 -> DownloadStatus.INCOMPLETE
            else -> DownloadStatus.FAILED
        }

        chapterDao.updateDownloadResult(
            chapterId = task.chapterId,
            totalPages = totalPages,
            downloadedPages = finalDone,
            failedPages = finalFailed,
            isDownloaded = isComplete,
            downloadedAt = System.currentTimeMillis(),
            sizeBytes = totalSize,
            prevId = prevChapterId,
            nextId = nextChapterId
        )
        taskDao.updateProgress(
            chapterId = task.chapterId,
            status = finalStatus.name,
            completed = finalDone,
            total = totalPages,
            failed = finalFailed,
            bytes = totalSize,
            error = if (!isComplete) "$finalFailed halaman gagal (tersimpan di failures.json)" else null
        )
    }

    private suspend fun fetchChapterDetail(
        resolvedSource: String,
        task: DownloadTaskEntity
    ): ResolvedChapterDetail = when (resolvedSource) {
        MangaSource.NHENTAI -> {
            val galleryId = MangaSource.parseNhentaiGalleryId(task.mangaId)
                ?: MangaSource.parseNhentaiGalleryId(task.chapterId)
                ?: throw IllegalArgumentException("ID galeri nhentai tidak valid.")
            nhentaiApi.getGalleryAsChapterDetail(galleryId)
        }
        MangaSource.DOUJINDESU -> doujinDesuApi.getChapterDetail(task.chapterId)
        MangaSource.KOMIKU -> {
            val ref = MangaSource.parseKomikuChapterRef(task.chapterId)
                ?: (MangaSource.parseKomikuSlug(task.mangaId) to KomikuApiClient.normalizeNumberToken(task.chapterNumber.toString()))
            komikuApi.getChapterDetail(ref.first, ref.second)
        }
        MangaSource.VORATOON -> {
            val ref = MangaSource.parseVoratoonChapterRef(task.chapterId)
                ?: (MangaSource.parseVoratoonSlug(task.mangaId) to VoratoonApiClient.normalizeChapterToken(task.chapterNumber.toString()))
            voratoonApi.getChapterDetail(ref.first, ref.second)
        }
        MangaSource.SHINIGAMI -> api.getChapterDetail(task.chapterId, mangaIdHint = task.mangaId)
        else -> throw IllegalArgumentException("Sumber tidak didukung: $resolvedSource")
    }

    private suspend fun publishChapterProgress(
        myRunGen: Long,
        chapterId: String,
        done: Int,
        total: Int,
        failed: Int,
        bytes: Long
    ) {
        if (isTaskAborted(myRunGen, chapterId)) return
        chapterProgressMap[chapterId] = done to total
        val now = System.currentTimeMillis()
        val isEdge = done + failed >= total || done == 1

        // Throttle global telemetry snapshots (~100ms) so 16 parallel workers don't spam StateFlow/snapshots
        val lastTel = lastTelemetryPublishMs.get()
        if (isEdge || (now - lastTel >= 100L && lastTelemetryPublishMs.compareAndSet(lastTel, now))) {
            var sumDone = 0
            var sumTotal = 0
            for (pair in chapterProgressMap.values) {
                sumDone += pair.first
                sumTotal += pair.second
            }
            _telemetry.update {
                it.copy(
                    currentChapterDonePages = sumDone,
                    currentChapterTotalPages = sumTotal,
                    sessionBytesDownloaded = sessionBytes.get()
                )
            }
        }

        // Per-chapter SQLite write throttling (~160ms per chapter) completely off network permits
        val tracker = lastDbPublishByChapter.computeIfAbsent(chapterId) { AtomicLong(0L) }
        val last = tracker.get()
        if (isEdge || (now - last >= 160L && tracker.compareAndSet(last, now))) {
            if (isTaskAborted(myRunGen, chapterId)) return
            taskDao.updateProgress(
                chapterId = chapterId,
                status = DownloadStatus.DOWNLOADING.name,
                completed = done,
                total = total,
                failed = failed,
                bytes = bytes
            )
        }
    }

    private fun cleanupTempFiles(dir: File, onlyOlderThanMs: Long = 0L) {
        if (!dir.exists()) return
        val now = System.currentTimeMillis()
        runCatching {
            dir.listFiles()?.forEach { file ->
                val isTemp = file.isFile && (file.name.endsWith(".tmp") || file.name.endsWith(".part"))
                if (isTemp && (onlyOlderThanMs <= 0L || now - file.lastModified() >= onlyOlderThanMs)) {
                    file.delete()
                }
            }
        }
    }

    private fun formatChNum(value: Double): String {
        return if (value % 1.0 == 0.0) value.toInt().toString() else value.toString()
    }
}
