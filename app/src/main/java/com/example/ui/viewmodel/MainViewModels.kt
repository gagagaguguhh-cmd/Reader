package com.example.ui.viewmodel

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.AppContainer
import com.example.data.local.AppThemeMode
import com.example.data.local.ChapterEntity
import com.example.data.local.DownloadTaskEntity
import com.example.data.local.EyeCareFilter
import com.example.data.local.LocalComicEntity
import com.example.data.local.MangaEntity
import com.example.data.local.MangaReadSummary
import com.example.data.local.ReaderMargin
import com.example.data.local.ReaderMode
import com.example.data.local.ReadingHistoryEntity
import com.example.data.local.UserPreferences
import com.example.data.remote.OfflinePageJson
import com.example.service.DownloadEngineTelemetry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

enum class LibraryFilter(val label: String) {
    ALL("Semua"),
    FAVORITE("Favorit"),
    ONGOING("Ongoing"),
    COMPLETED("Tamat"),
    NEW_UPDATE("Ada Baru")
}

enum class ReadStatusFilter(val label: String) {
    ALL("Semua"),
    UNREAD("Belum Dibaca"),
    READING("Lagi Dibaca"),
    FINISHED("Selesai")
}

enum class LibrarySort(val label: String) {
    LAST_READ("Terakhir Dibaca"),
    NEWEST_DOWNLOADED("Terbaru Diunduh"),
    ALPHABETICAL("Abjad")
}

data class LibraryUiState(
    val mangaList: List<MangaEntity> = emptyList(),
    val latestRead: ReadingHistoryEntity? = null,
    val searchQuery: String = "",
    val filter: LibraryFilter = LibraryFilter.ALL,
    val readStatusFilter: ReadStatusFilter = ReadStatusFilter.ALL,
    val selectedSource: String? = null, // null = Semua sumber
    val sourceCounts: Map<String, Int> = emptyMap(),
    val readStatusCounts: Map<ReadStatusFilter, Int> = emptyMap(),
    val totalCatalogCount: Int = 0,
    val selectedShelf: String? = null,
    val customShelves: List<String> = emptyList(),
    val itemCountByShelf: Map<String, Int> = emptyMap(),
    val sort: LibrarySort = LibrarySort.LAST_READ,
    val isGridView: Boolean = true,
    val blurNsfwCovers: Boolean = true,
    val isLoadingUrl: Boolean = false,
    val isCheckingUpdates: Boolean = false,
    val updateStatusMessage: String? = null,
    val feedbackMessage: String? = null,
    val loadedMangaIdEvent: String? = null
)

private data class LibraryCoreData(
    val all: List<MangaEntity>,
    val summaries: Map<String, MangaReadSummary>,
    val latest: ReadingHistoryEntity?,
    val prefs: UserPreferences
)

private data class LibraryQueryParams(
    val query: String,
    val filter: LibraryFilter,
    val readStatus: ReadStatusFilter,
    val activeSource: String?,
    val activeShelf: String?,
    val sort: LibrarySort
)

private data class LibraryTransientUi(
    val loading: Boolean,
    val checkingUpdates: Boolean,
    val updateMsg: String?,
    val feedback: String?,
    val openId: String?
)

class LibraryViewModel(private val container: AppContainer) : ViewModel() {
    private val _search = MutableStateFlow("")
    private val _filter = MutableStateFlow(LibraryFilter.ALL)
    private val _readStatusFilter = MutableStateFlow(ReadStatusFilter.ALL)
    private val _selectedSource = MutableStateFlow<String?>(null)
    private val _selectedShelf = MutableStateFlow<String?>(null)
    private val _sort = MutableStateFlow(LibrarySort.LAST_READ)
    private val _isLoadingUrl = MutableStateFlow(false)
    private val _isCheckingUpdates = MutableStateFlow(false)
    private val _updateStatusMessage = MutableStateFlow<String?>(null)
    private val _feedback = MutableStateFlow<String?>(null)
    private val _openMangaId = MutableStateFlow<String?>(null)
    private var updateCheckJob: kotlinx.coroutines.Job? = null

    private val coreDataFlow = combine(
        container.repository.allManga,
        container.repository.readSummaries,
        container.repository.latestHistory,
        container.preferencesStore.preferences
    ) { all, summaries, latest, prefs ->
        LibraryCoreData(
            all = all,
            summaries = summaries.associateBy { it.mangaId },
            latest = latest,
            prefs = prefs
        )
    }

    private val queryParamsFlow = combine(
        combine(_search, _filter, _readStatusFilter) { q, f, r -> Triple(q, f, r) },
        combine(_selectedSource, _selectedShelf, _sort) { s, sh, so -> Triple(s, sh, so) }
    ) { (q, f, r), (src, shelf, sort) ->
        LibraryQueryParams(q, f, r, src, shelf, sort)
    }

    private val transientUiFlow = combine(
        _isLoadingUrl,
        _isCheckingUpdates,
        _updateStatusMessage,
        _feedback,
        _openMangaId
    ) { loading, checking, updateMsg, feedback, openId ->
        LibraryTransientUi(loading, checking, updateMsg, feedback, openId)
    }

    private fun resolveReadStatus(m: MangaEntity, summary: MangaReadSummary?): ReadStatusFilter {
        val total = summary?.totalCount ?: m.totalChapters
        val read = summary?.readCount ?: 0
        val inProgress = summary?.inProgressCount ?: 0
        return when {
            total > 0 && read >= total -> ReadStatusFilter.FINISHED
            read > 0 || inProgress > 0 || m.lastReadAt > 0L -> ReadStatusFilter.READING
            else -> ReadStatusFilter.UNREAD
        }
    }

    val uiState: StateFlow<LibraryUiState> = combine(
        coreDataFlow,
        queryParamsFlow,
        transientUiFlow
    ) { core, params, ui ->
        val all = core.all
        val sourceCounts = all.groupingBy { m ->
            m.source.ifBlank { com.example.data.remote.MangaSource.SHINIGAMI }
        }.eachCount()

        val baseForReadCounts = all.filter { m ->
            val normSource = m.source.ifBlank { com.example.data.remote.MangaSource.SHINIGAMI }
            params.activeSource == null || normSource == params.activeSource
        }
        val readStatusCounts = buildMap {
            var unread = 0
            var reading = 0
            var finished = 0
            for (m in baseForReadCounts) {
                when (resolveReadStatus(m, core.summaries[m.mangaId])) {
                    ReadStatusFilter.UNREAD -> unread++
                    ReadStatusFilter.READING -> reading++
                    ReadStatusFilter.FINISHED -> finished++
                    ReadStatusFilter.ALL -> Unit
                }
            }
            put(ReadStatusFilter.ALL, baseForReadCounts.size)
            put(ReadStatusFilter.UNREAD, unread)
            put(ReadStatusFilter.READING, reading)
            put(ReadStatusFilter.FINISHED, finished)
        }

        val discoveredShelves = (core.prefs.customMangaShelves + all.map { it.shelf }.filter { it.isNotBlank() })
            .distinct()
            .sortedBy { it.lowercase() }
        val counts = all.filter { it.shelf.isNotBlank() }
            .groupingBy { it.shelf }
            .eachCount()

        val effectiveShelf = params.activeShelf?.takeIf { it in discoveredShelves }

        val filtered = all
            .filter { m ->
                val normSource = m.source.ifBlank { com.example.data.remote.MangaSource.SHINIGAMI }
                val matchesSource = params.activeSource == null || normSource == params.activeSource
                val matchesQuery = params.query.isBlank() || m.title.contains(params.query, ignoreCase = true)
                val matchesShelf = effectiveShelf == null || m.shelf == effectiveShelf
                val matchesFilter = when {
                    effectiveShelf != null -> true
                    params.filter == LibraryFilter.ALL -> true
                    params.filter == LibraryFilter.FAVORITE -> m.isFavorite
                    params.filter == LibraryFilter.ONGOING -> m.status == 1
                    params.filter == LibraryFilter.COMPLETED -> m.status != 1
                    else -> m.unreadNewChapters > 0
                }
                val matchesReadStatus = params.readStatus == ReadStatusFilter.ALL ||
                    resolveReadStatus(m, core.summaries[m.mangaId]) == params.readStatus
                matchesSource && matchesQuery && matchesShelf && matchesFilter && matchesReadStatus
            }
            .let { list ->
                when (params.sort) {
                    LibrarySort.LAST_READ -> list.sortedWith(
                        compareByDescending<MangaEntity> { it.isFavorite }
                            .thenByDescending { it.lastReadAt }
                            .thenByDescending { it.updatedAt }
                    )
                    LibrarySort.NEWEST_DOWNLOADED -> list.sortedWith(
                        compareByDescending<MangaEntity> { it.lastDownloadedAt }.thenByDescending { it.downloadedChapters }
                    )
                    LibrarySort.ALPHABETICAL -> list.sortedBy { it.title.lowercase() }
                }
            }

        LibraryUiState(
            mangaList = filtered,
            latestRead = core.latest,
            searchQuery = params.query,
            filter = params.filter,
            readStatusFilter = params.readStatus,
            selectedSource = params.activeSource,
            sourceCounts = sourceCounts,
            readStatusCounts = readStatusCounts,
            totalCatalogCount = all.size,
            selectedShelf = effectiveShelf,
            customShelves = discoveredShelves,
            itemCountByShelf = counts,
            sort = params.sort,
            isGridView = core.prefs.libraryGridView,
            blurNsfwCovers = core.prefs.blurNsfwCovers,
            isLoadingUrl = ui.loading,
            isCheckingUpdates = ui.checkingUpdates,
            updateStatusMessage = ui.updateMsg,
            feedbackMessage = ui.feedback,
            loadedMangaIdEvent = ui.openId
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), LibraryUiState())

    fun setSearch(query: String) { _search.value = query }
    fun setFilter(filter: LibraryFilter) {
        _selectedShelf.value = null
        _filter.value = filter
    }
    fun setReadStatusFilter(status: ReadStatusFilter) {
        _readStatusFilter.value = status
    }
    fun selectSource(source: String?) {
        _selectedSource.value = source
    }
    fun selectShelf(shelf: String?) {
        _selectedShelf.value = shelf
    }
    fun setSort(sort: LibrarySort) { _sort.value = sort }

    fun toggleFavorite(manga: MangaEntity) {
        viewModelScope.launch {
            container.repository.setFavorite(manga.mangaId, !manga.isFavorite)
        }
    }

    fun setFavoriteBatch(mangaIds: List<String>, isFavorite: Boolean) {
        if (mangaIds.isEmpty()) return
        viewModelScope.launch {
            container.repository.setFavoriteBatch(mangaIds, isFavorite)
            _updateStatusMessage.value = if (isFavorite) {
                "${mangaIds.size} judul ditambahkan ke Favorit."
            } else {
                "${mangaIds.size} judul dihapus dari Favorit."
            }
        }
    }

    fun assignShelf(mangaIds: List<String>, shelf: String) {
        viewModelScope.launch {
            if (shelf.isNotBlank()) container.preferencesStore.addMangaShelf(shelf)
            container.repository.setShelfBatch(mangaIds, shelf)
            _updateStatusMessage.value = if (shelf.isBlank()) {
                "${mangaIds.size} judul dilepas dari rak."
            } else {
                "${mangaIds.size} judul dipindahkan ke rak \"$shelf\"."
            }
        }
    }

    fun addShelf(name: String) {
        viewModelScope.launch {
            container.preferencesStore.addMangaShelf(name)
        }
    }

    fun deleteShelfKeepItems(shelfName: String) {
        viewModelScope.launch {
            container.repository.clearShelfKeepManga(shelfName)
            container.preferencesStore.removeMangaShelf(shelfName)
            if (_selectedShelf.value == shelfName) _selectedShelf.value = null
            _updateStatusMessage.value = "Rak \"$shelfName\" dihapus (komik tetap aman)."
        }
    }

    fun deleteShelfWithItems(shelfName: String) {
        viewModelScope.launch {
            val count = container.repository.deleteShelfWithManga(shelfName)
            container.preferencesStore.removeMangaShelf(shelfName)
            if (_selectedShelf.value == shelfName) _selectedShelf.value = null
            _updateStatusMessage.value = "Rak \"$shelfName\" dan $count judul di dalamnya dihapus."
        }
    }

    fun deleteMangaSingle(manga: MangaEntity) {
        viewModelScope.launch {
            container.repository.deleteMangaCompletely(manga.mangaId)
            _updateStatusMessage.value = "\"${manga.title}\" dihapus dari katalog."
        }
    }

    fun deleteMangaBatch(mangaIds: List<String>) {
        if (mangaIds.isEmpty()) return
        viewModelScope.launch {
            container.repository.deleteMangaBatch(mangaIds)
            _updateStatusMessage.value = "${mangaIds.size} judul berhasil dihapus."
        }
    }

    fun toggleGridView() {
        viewModelScope.launch {
            container.preferencesStore.setLibraryGridView(!uiState.value.isGridView)
        }
    }

    fun loadFromInput(raw: String) {
        if (raw.isBlank()) {
            _feedback.value = "Tempel URL series/chapter atau UUID terlebih dahulu."
            return
        }
        if (!container.hasInternetConnection()) {
            _feedback.value = "Tidak ada koneksi internet. Sambungkan ke jaringan untuk memuat judul baru."
            return
        }
        viewModelScope.launch {
            _isLoadingUrl.value = true
            _feedback.value = null
            val result = container.repository.fetchSeriesFromInput(raw)
            _isLoadingUrl.value = false
            result.onSuccess { manga ->
                _feedback.value = "Berhasil memuat \"${manga.title}\" (${manga.totalChapters} chapter)."
                _openMangaId.value = manga.mangaId
            }.onFailure { err ->
                _feedback.value = err.message ?: "Gagal mengambil data series."
            }
        }
    }

    fun triggerStartupUpdateCheckIfNeeded(onNewChaptersQueued: () -> Unit) {
        if (!container.startupUpdateCheckTriggered.compareAndSet(false, true)) return
        if (!container.hasInternetConnection()) return
        updateCheckJob = viewModelScope.launch {
            val prefs = container.preferencesStore.preferences.first()
            if (!prefs.autoCheckUpdatesOnStart) return@launch
            if (container.repository.getAllMangaOnce().isEmpty()) return@launch
            if (!container.hasInternetConnection()) return@launch
            runUpdateCheckInternal(
                autoDownload = prefs.autoDownloadNewChapters,
                onNewChaptersQueued = onNewChaptersQueued
            )
        }
    }

    fun checkAllUpdatesNow(onNewChaptersQueued: () -> Unit) {
        if (_isCheckingUpdates.value) return
        if (!container.hasInternetConnection()) {
            _updateStatusMessage.value = "Tidak ada koneksi internet. Cek update katalog membutuhkan internet."
            return
        }
        updateCheckJob = viewModelScope.launch {
            val prefs = container.preferencesStore.preferences.first()
            runUpdateCheckInternal(
                autoDownload = prefs.autoDownloadNewChapters,
                onNewChaptersQueued = onNewChaptersQueued
            )
        }
    }

    fun cancelUpdateCheck() {
        updateCheckJob?.cancel()
        updateCheckJob = null
        _isCheckingUpdates.value = false
        _updateStatusMessage.value = "Cek update katalog dibatalkan."
    }

    private suspend fun runUpdateCheckInternal(
        autoDownload: Boolean,
        onNewChaptersQueued: () -> Unit
    ) {
        _isCheckingUpdates.value = true
        _updateStatusMessage.value = "Memeriksa update katalog…"
        val summary = try {
            container.repository.checkAllLibraryUpdates(
                autoDownload = autoDownload,
                hasInternet = container::hasInternetConnection
            ) { checked, total, foundNew ->
                _updateStatusMessage.value = if (foundNew > 0) {
                    "Cek update $checked/$total • $foundNew ch baru ditemukan"
                } else {
                    "Cek update $checked/$total judul…"
                }
            }
        } catch (ce: kotlinx.coroutines.CancellationException) {
            _isCheckingUpdates.value = false
            throw ce
        }
        _isCheckingUpdates.value = false

        when {
            summary.checkedSeries == 0 -> {
                _updateStatusMessage.value = if (summary.lastErrorSample != null && summary.failedSeries > 0) {
                    summary.lastErrorSample
                } else {
                    null
                }
            }
            summary.totalNewChapters > 0 && autoDownload -> {
                onNewChaptersQueued()
                container.downloadEngine.startServiceIfNeeded()
                _updateStatusMessage.value =
                    "${summary.totalNewChapters} chapter baru dari ${summary.updatedSeriesTitles.size} judul otomatis diunduh."
            }
            summary.totalNewChapters > 0 -> {
                _updateStatusMessage.value =
                    "Ada ${summary.totalNewChapters} chapter baru dari ${summary.updatedSeriesTitles.size} judul."
            }
            summary.failedSeries == summary.checkedSeries -> {
                val breakdown = summary.errorsBySource.entries.joinToString(", ") {
                    "${com.example.data.remote.MangaSource.label(it.key)}: ${it.value}"
                }
                val detail = summary.lastErrorSample?.let { " ($it)" }.orEmpty()
                _updateStatusMessage.value = if (breakdown.isNotBlank()) {
                    "Gagal cek update [$breakdown]$detail"
                } else {
                    "Gagal cek update$detail."
                }
            }
            summary.failedSeries > 0 -> {
                _updateStatusMessage.value =
                    "Cek selesai: ${summary.checkedSeries - summary.failedSeries} berhasil, ${summary.failedSeries} gagal."
            }
            else -> {
                _updateStatusMessage.value = "Semua ${summary.checkedSeries} judul sudah terbaru."
            }
        }
    }

    fun consumeOpenMangaEvent() { _openMangaId.value = null }
    fun clearFeedback() { _feedback.value = null }
    fun clearUpdateStatus() { _updateStatusMessage.value = null }
}

data class SeriesDetailUiState(
    val manga: MangaEntity? = null,
    val chapters: List<ChapterEntity> = emptyList(),
    val sortDescending: Boolean = true,
    val tasksByChapter: Map<String, DownloadTaskEntity> = emptyMap(),
    val isRefreshing: Boolean = false,
    val message: String? = null
)

class SeriesDetailViewModel(
    private val container: AppContainer,
    private val mangaId: String
) : ViewModel() {
    private val _isRefreshing = MutableStateFlow(false)
    private val _message = MutableStateFlow<String?>(null)

    init {
        viewModelScope.launch {
            container.repository.clearNewChaptersBadge(mangaId)
        }
    }

    val uiState: StateFlow<SeriesDetailUiState> = combine(
        combine(
            container.repository.observeManga(mangaId),
            container.repository.observeChapters(mangaId),
            container.repository.observeDownloadTasksForManga(mangaId)
        ) { manga, chapters, tasks -> Triple(manga, chapters, tasks) },
        combine(
            container.preferencesStore.preferences,
            _isRefreshing,
            _message
        ) { prefs, refreshing, msg -> Triple(prefs, refreshing, msg) }
    ) { (manga, rawChapters, tasks), (prefs, refreshing, msg) ->
        val orderedChapters = if (prefs.chapterSortDescending) {
            rawChapters.sortedWith(compareByDescending<ChapterEntity> { it.chapterNumber }.thenByDescending { it.sortIndex })
        } else {
            rawChapters.sortedWith(compareBy<ChapterEntity> { it.chapterNumber }.thenBy { it.sortIndex })
        }

        SeriesDetailUiState(
            manga = manga,
            chapters = orderedChapters,
            sortDescending = prefs.chapterSortDescending,
            tasksByChapter = tasks.associateBy { it.chapterId },
            isRefreshing = refreshing,
            message = msg
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), SeriesDetailUiState())

    fun toggleChapterSort() {
        viewModelScope.launch {
            container.preferencesStore.setChapterSortDescending(!uiState.value.sortDescending)
        }
    }

    fun checkUpdates() {
        if (_isRefreshing.value) return
        if (!container.hasInternetConnection()) {
            _message.value = "Tidak ada koneksi internet. Sambungkan ke jaringan dulu."
            return
        }
        viewModelScope.launch {
            _isRefreshing.value = true
            val res = container.repository.refreshSeriesWithNewChapters(mangaId)
            _isRefreshing.value = false
            res.onSuccess { sync ->
                val prefs = container.preferencesStore.preferences.first()
                if (sync.newChapters.isNotEmpty() && prefs.autoDownloadNewChapters) {
                    container.repository.enqueueDownloads(sync.manga, sync.newChapters)
                    container.downloadEngine.startServiceIfNeeded()
                    _message.value = "${sync.newChapters.size} chapter baru ditemukan dan otomatis diunduh."
                } else if (sync.newChapters.isNotEmpty()) {
                    _message.value = "${sync.newChapters.size} chapter baru ditemukan (total ${sync.manga.totalChapters})."
                } else {
                    _message.value = "Sinkronisasi selesai (${sync.manga.totalChapters} chapter)."
                }
            }.onFailure { e ->
                _message.value = e.message ?: "Gagal memeriksa update."
            }
        }
    }

    fun enqueueChapters(chapters: List<ChapterEntity>) {
        val manga = uiState.value.manga ?: return
        if (chapters.isEmpty()) {
            _message.value = "Tidak ada chapter yang dipilih."
            return
        }
        viewModelScope.launch {
            container.repository.enqueueDownloads(manga, chapters)
            container.downloadEngine.startServiceIfNeeded()
            _message.value = "${chapters.size} chapter ditambahkan ke antrean unduhan."
        }
    }

    fun enqueueRange(fromNum: Double, toNum: Double) {
        val low = minOf(fromNum, toNum)
        val high = maxOf(fromNum, toNum)
        val targets = uiState.value.chapters.filter { it.chapterNumber in low..high }
        enqueueChapters(targets)
    }

    fun toggleFavorite() {
        val current = uiState.value.manga ?: return
        viewModelScope.launch {
            val next = !current.isFavorite
            container.repository.setFavorite(current.mangaId, next)
            _message.value = if (next) "Ditambahkan ke Favorit." else "Dihapus dari Favorit."
        }
    }

    fun toggleRead(chapter: ChapterEntity) {
        viewModelScope.launch {
            container.repository.setChapterRead(chapter.chapterId, chapter.mangaId, !chapter.isRead)
        }
    }

    fun deleteDownload(chapter: ChapterEntity) {
        viewModelScope.launch {
            container.repository.deleteChapterDownload(chapter)
            _message.value = "Unduhan Ch. ${com.example.util.Formatters.formatChapterNumber(chapter.chapterNumber)} dihapus."
        }
    }

    fun markAllRead() {
        viewModelScope.launch {
            container.repository.setAllChaptersRead(mangaId, true)
            _message.value = "Semua chapter ditandai sudah dibaca."
        }
    }

    fun markAllUnread() {
        viewModelScope.launch {
            container.repository.setAllChaptersRead(mangaId, false)
            _message.value = "Semua chapter ditandai belum dibaca."
        }
    }

    fun deleteReadDownloads() {
        viewModelScope.launch {
            val (count, freed) = container.repository.deleteReadChaptersForManga(mangaId)
            _message.value = if (count > 0) {
                "Hapus $count ch terbaca (${com.example.util.Formatters.formatBytes(freed)})."
            } else {
                "Tidak ada ch terbaca yang terunduh."
            }
        }
    }

    fun clearMessage() { _message.value = null }
}

data class ActivityUiState(
    val history: List<ReadingHistoryEntity> = emptyList(),
    val tasks: List<DownloadTaskEntity> = emptyList(),
    val telemetry: DownloadEngineTelemetry = DownloadEngineTelemetry()
)

class ActivityViewModel(private val container: AppContainer) : ViewModel() {
    val uiState: StateFlow<ActivityUiState> = combine(
        container.repository.history,
        container.repository.downloadTasks,
        container.downloadEngine.telemetry
    ) { history, tasks, telemetry ->
        ActivityUiState(
            history = history,
            tasks = tasks,
            telemetry = telemetry
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), ActivityUiState())

    fun pause() = container.downloadEngine.pause()
    fun resume() = container.downloadEngine.resume()
    fun cancelAll() = container.downloadEngine.cancelAll()
    fun cancelTask(chapterId: String) = container.downloadEngine.cancelTask(chapterId)
    fun retryTask(chapterId: String) = container.downloadEngine.retryTask(chapterId)
    fun retryAllFailed() = container.downloadEngine.retryAllFailed()
    fun clearCompleted() = container.downloadEngine.clearCompleted()
    fun prioritizeTask(chapterId: String) = container.downloadEngine.prioritizeTask(chapterId)

    fun deleteHistoryItem(chapterId: String) {
        viewModelScope.launch { container.repository.deleteHistoryItem(chapterId) }
    }

    fun clearHistory() {
        viewModelScope.launch { container.repository.clearHistory() }
    }
}

@androidx.compose.runtime.Immutable
data class ReaderPageModel(
    val index: Int,
    val file: File?,
    val width: Int,
    val height: Int,
    val isFailed: Boolean = false,
    val error: String? = null,
    val srcUrl: String = "",
    val isRetrying: Boolean = false,
    val fileModified: Long = 0L,
    val fileSize: Long = 0L
) {
    val hasKnownBounds: Boolean
        get() = width > 0 && height > 0

    val aspectRatio: Float
        get() = if (width > 0 && height > 0) {
            (width.toFloat() / height.toFloat()).coerceIn(0.05f, 10.0f)
        } else {
            0.70f // Placeholder fallback only; WebtoonPageItem uses wrapContentHeight when bounds are unknown
        }

    fun memoryCacheKey(targetWidthPx: Int): String {
        val path = file?.absolutePath.orEmpty()
        return "reader_${path}_${fileModified}_${fileSize}_$targetWidthPx"
    }
}

@androidx.compose.runtime.Immutable
data class NextManhwaTarget(
    val mangaId: String,
    val mangaTitle: String,
    val chapterId: String,
    val chapterNumber: Double
)

data class ReaderUiState(
    val isLoading: Boolean = true,
    val isLocalComic: Boolean = false,
    val mangaId: String = "",
    val mangaTitle: String = "",
    val chapter: ChapterEntity? = null,
    val localComic: LocalComicEntity? = null,
    val availableChapters: List<ChapterEntity> = emptyList(),
    val localComicsList: List<LocalComicEntity> = emptyList(),
    val prevChapterId: String? = null,
    val nextChapterId: String? = null,
    val nextManhwa: NextManhwaTarget? = null,
    val pages: List<ReaderPageModel> = emptyList(),
    val nextChapterPrefetchPages: List<ReaderPageModel> = emptyList(),
    val error: String? = null
)

class ReaderViewModel(
    private val container: AppContainer,
    private val initialMangaId: String,
    private val initialChapterId: String,
    private val isLocalComic: Boolean = false
) : ViewModel() {
    private val _state = MutableStateFlow(ReaderUiState(isLocalComic = isLocalComic))
    val uiState: StateFlow<ReaderUiState> = _state.asStateFlow()

    val preferences: StateFlow<UserPreferences> = container.preferencesStore.preferences
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), UserPreferences())

    // Null while DataStore is still loading so returning readers never see a flash of the tour
    val readerTourCompleted: StateFlow<Boolean?> = container.preferencesStore.preferences
        .map { it.readerTourCompleted }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    private var currentMangaId: String = initialMangaId
    private var preloadedNextState: ReaderUiState? = null
    private var preloadNextJob: kotlinx.coroutines.Job? = null
    private var loadChapterJob: kotlinx.coroutines.Job? = null
    private var preloadedForKey: String? = null

    init {
        if (isLocalComic) {
            loadLocalComic(initialChapterId)
        } else {
            loadChapter(initialChapterId, initialMangaId)
        }
    }

    private suspend fun buildLocalComicUiState(comicId: String): ReaderUiState {
        val comic = container.localComicRepository.getComicOnce(comicId)
            ?: return ReaderUiState(
                isLoading = false,
                isLocalComic = true,
                mangaId = comicId,
                error = "Komik lokal tidak ditemukan di katalog ZIP."
            )

        val pageFiles = container.localComicRepository.getPagesForComic(comic.folderPath)
        val pageModels = pageFiles.mapIndexed { idx, pf ->
            ReaderPageModel(
                index = idx + 1,
                file = pf.file,
                width = pf.width,
                height = pf.height,
                fileModified = pf.fileModified,
                fileSize = pf.fileSize
            )
        }

        return ReaderUiState(
            isLoading = false,
            isLocalComic = true,
            mangaId = comic.comicId,
            mangaTitle = comic.title,
            localComic = comic,
            pages = pageModels,
            error = if (pageModels.isEmpty()) "File gambar dari arsip ZIP tidak ditemukan." else null
        )
    }

    private suspend fun buildChapterUiState(
        targetChapterId: String,
        targetMangaId: String,
        cachedChapters: List<ChapterEntity>? = null,
        cachedTitle: String? = null
    ): ReaderUiState {
        val mangaTitle = cachedTitle ?: container.repository.getMangaOnce(targetMangaId)?.title.orEmpty()
        val chapter = container.repository.getChapterOnce(targetChapterId)
            ?: return ReaderUiState(
                isLoading = false,
                isLocalComic = false,
                mangaId = targetMangaId,
                error = "Chapter tidak ditemukan di database."
            )
        val (json, manifestEntries) = container.storage.getManifestPagesForChapter(
            mangaId = targetMangaId,
            folderName = chapter.folderName,
            fastVerifyOnly = true
        )

        // Preserve exact manifest index — NEVER re-index with idx + 1 or drop failed slots!
        val pageModels = manifestEntries.map { entry ->
            ReaderPageModel(
                index = entry.index,
                file = entry.file,
                width = entry.width,
                height = entry.height,
                isFailed = !entry.isValid,
                error = entry.error,
                srcUrl = entry.srcUrl,
                fileModified = entry.fileModified,
                fileSize = entry.fileSize
            )
        }

        val allChapters = cachedChapters ?: container.repository.getChaptersOnce(targetMangaId)
            .sortedWith(compareBy<ChapterEntity> { it.chapterNumber }.thenBy { it.sortIndex })
        val pos = allChapters.indexOfFirst { it.chapterId == targetChapterId }
        val prevId = if (pos >= 0) allChapters.getOrNull(pos - 1)?.chapterId else json?.prevChapterId
        val nextId = if (pos >= 0) allChapters.getOrNull(pos + 1)?.chapterId else json?.nextChapterId

        val nextManhwaTarget = if (nextId == null) {
            findNextManhwaTarget(targetMangaId)
        } else null

        return ReaderUiState(
            isLoading = false,
            isLocalComic = false,
            mangaId = targetMangaId,
            mangaTitle = mangaTitle,
            chapter = chapter,
            availableChapters = allChapters,
            prevChapterId = prevId,
            nextChapterId = nextId,
            nextManhwa = nextManhwaTarget,
            pages = pageModels,
            error = if (pageModels.isEmpty()) "File gambar belum tersedia secara offline. Unduh chapter ini terlebih dahulu." else null
        )
    }

    fun loadLocalComic(comicId: String) {
        currentMangaId = comicId
        preloadNextJob?.cancel()
        loadChapterJob?.cancel()
        val preloaded = preloadedNextState?.takeIf { it.isLocalComic && it.localComic?.comicId == comicId }
        preloadedNextState = null
        preloadedForKey = null

        loadChapterJob = viewModelScope.launch {
            val immediate = if (preloaded != null) {
                preloaded
            } else {
                _state.value = ReaderUiState(isLoading = true, isLocalComic = true, mangaId = comicId)
                withContext(Dispatchers.IO) { buildLocalComicUiState(comicId) }
            }
            _state.value = immediate

            // Populate prev/next/switcher list asynchronously without delaying page 1
            if (immediate.localComic != null && immediate.pages.isNotEmpty()) {
                val neighbors = withContext(Dispatchers.IO) {
                    val allLocal = container.localComicRepository.getAllOnce()
                    val pos = allLocal.indexOfFirst { it.comicId == comicId }
                    val prevId = if (pos > 0) allLocal[pos - 1].comicId else null
                    val nextComic = if (pos >= 0 && pos < allLocal.lastIndex) allLocal[pos + 1] else null
                    val nextTarget = nextComic?.let {
                        NextManhwaTarget(
                            mangaId = it.comicId,
                            mangaTitle = it.title,
                            chapterId = it.comicId,
                            chapterNumber = 1.0
                        )
                    }
                    Triple(allLocal, prevId, nextTarget)
                }
                if (_state.value.localComic?.comicId == comicId) {
                    _state.value = _state.value.copy(
                        localComicsList = neighbors.first,
                        prevChapterId = neighbors.second,
                        nextManhwa = neighbors.third
                    )
                }
            }
        }
    }

    fun loadChapter(targetChapterId: String, targetMangaId: String = currentMangaId) {
        if (isLocalComic) {
            loadLocalComic(targetChapterId)
            return
        }
        val current = _state.value
        if (!current.isLoading && current.mangaId == targetMangaId && current.chapter?.chapterId == targetChapterId) {
            return
        }
        currentMangaId = targetMangaId
        preloadNextJob?.cancel()
        loadChapterJob?.cancel()
        val preloaded = preloadedNextState?.takeIf {
            !it.isLocalComic && it.mangaId == targetMangaId && it.chapter?.chapterId == targetChapterId
        }
        preloadedNextState = null
        preloadedForKey = null

        if (preloaded != null) {
            // Zero-spinner instant swap from RAM-preloaded next chapter!
            _state.value = preloaded.copy(nextChapterPrefetchPages = emptyList())
            return
        }

        val currentMangaMatch = _state.value.takeIf { !it.isLocalComic && it.mangaId == targetMangaId }
        val cachedChapters = currentMangaMatch?.availableChapters?.takeIf { it.isNotEmpty() }
        val cachedTitle = currentMangaMatch?.mangaTitle?.takeIf { it.isNotBlank() }

        loadChapterJob = viewModelScope.launch {
            _state.value = ReaderUiState(isLoading = true, isLocalComic = false, mangaId = targetMangaId)
            val result = withContext(Dispatchers.IO) {
                buildChapterUiState(
                    targetChapterId = targetChapterId,
                    targetMangaId = targetMangaId,
                    cachedChapters = cachedChapters,
                    cachedTitle = cachedTitle
                )
            }
            _state.value = result
        }
    }

    /**
     * Stage-1 next-chapter preload: resolves the upcoming chapter manifest in background
     * and exposes its first pages so ReaderScreen can warm them into Coil's RAM MemoryCache.
     */
    fun triggerNextChapterPreload(maxPagesToPrefetch: Int = 4) {
        val current = _state.value
        if (current.isLoading || current.pages.isEmpty()) return
        val targetKey = if (current.isLocalComic) {
            val nextId = current.nextManhwa?.chapterId ?: return
            "local:$nextId"
        } else {
            val nextChId = current.nextChapterId
            if (nextChId != null) {
                "ch:${current.mangaId}:$nextChId"
            } else {
                val nm = current.nextManhwa ?: return
                "ch:${nm.mangaId}:${nm.chapterId}"
            }
        }
        if (preloadedForKey == targetKey) return
        preloadedForKey = targetKey
        preloadNextJob?.cancel()
        preloadNextJob = viewModelScope.launch(Dispatchers.IO) {
            val preloaded = if (current.isLocalComic) {
                val nextId = current.nextManhwa?.chapterId ?: return@launch
                buildLocalComicUiState(nextId)
            } else {
                val nextChId = current.nextChapterId
                if (nextChId != null) {
                    buildChapterUiState(
                        targetChapterId = nextChId,
                        targetMangaId = current.mangaId,
                        cachedChapters = current.availableChapters.takeIf { it.isNotEmpty() },
                        cachedTitle = current.mangaTitle.takeIf { it.isNotBlank() }
                    )
                } else {
                    val nm = current.nextManhwa ?: return@launch
                    buildChapterUiState(
                        targetChapterId = nm.chapterId,
                        targetMangaId = nm.mangaId
                    )
                }
            }
            if (preloaded.error == null && preloaded.pages.isNotEmpty()) {
                preloadedNextState = preloaded
                val prefetchSlice = preloaded.pages
                    .filter { !it.isFailed && it.file != null }
                    .take(maxPagesToPrefetch.coerceIn(1, 6))
                if (_state.value.chapter?.chapterId == current.chapter?.chapterId &&
                    _state.value.localComic?.comicId == current.localComic?.comicId
                ) {
                    _state.value = _state.value.copy(nextChapterPrefetchPages = prefetchSlice)
                }
            }
        }
    }

    fun retryPage(pageIndex: Int) {
        if (isLocalComic) return
        val chapter = _state.value.chapter ?: return
        val activeMangaId = _state.value.mangaId.ifBlank { currentMangaId }

        _state.value = _state.value.copy(
            pages = _state.value.pages.map { p ->
                if (p.index == pageIndex) p.copy(isRetrying = true, error = null) else p
            }
        )

        viewModelScope.launch {
            val res = container.downloadEngine.retrySinglePage(
                mangaId = activeMangaId,
                chapterId = chapter.chapterId,
                folderName = chapter.folderName,
                pageIndex = pageIndex
            )
            res.onSuccess { file ->
                val (realW, realH, mod, sz) = withContext(Dispatchers.IO) {
                    val (w, h) = com.example.util.ImageValidator.readImageBounds(file)
                    listOf(w, h, file.lastModified(), file.length())
                }
                val wInt = realW as Int
                val hInt = realH as Int
                val modLong = mod as Long
                val szLong = sz as Long
                _state.value = _state.value.copy(
                    pages = _state.value.pages.map { p ->
                        if (p.index == pageIndex) {
                            p.copy(
                                file = file,
                                width = if (wInt > 0) wInt else p.width,
                                height = if (hInt > 0) hInt else p.height,
                                isFailed = false,
                                error = null,
                                isRetrying = false,
                                fileModified = modLong,
                                fileSize = szLong
                            )
                        } else p
                    }
                )
            }.onFailure { err ->
                _state.value = _state.value.copy(
                    pages = _state.value.pages.map { p ->
                        if (p.index == pageIndex) {
                            p.copy(
                                isFailed = true,
                                error = err.message ?: "Gagal memuat ulang halaman",
                                isRetrying = false
                            )
                        } else p
                    }
                )
            }
        }
    }

    private suspend fun findNextManhwaTarget(excludeMangaId: String): NextManhwaTarget? {
        val allManga = container.repository.getAllMangaOnce()
            .filter { it.mangaId != excludeMangaId && it.downloadedChapters > 0 }
            .sortedWith(compareByDescending<MangaEntity> { it.unreadNewChapters > 0 }
                .thenByDescending { it.lastReadAt }
                .thenBy { it.title.lowercase() })

        for (candidate in allManga) {
            val chs = container.repository.getChaptersOnce(candidate.mangaId)
                .filter { it.isDownloaded }
                .sortedWith(compareBy<ChapterEntity> { it.chapterNumber }.thenBy { it.sortIndex })
            val targetCh = chs.firstOrNull { !it.isRead } ?: chs.firstOrNull()
            if (targetCh != null) {
                return NextManhwaTarget(
                    mangaId = candidate.mangaId,
                    mangaTitle = candidate.title,
                    chapterId = targetCh.chapterId,
                    chapterNumber = targetCh.chapterNumber
                )
            }
        }
        return null
    }

    fun loadNextManhwa() {
        val target = _state.value.nextManhwa ?: return
        if (isLocalComic) {
            loadLocalComic(target.chapterId)
        } else {
            loadChapter(targetChapterId = target.chapterId, targetMangaId = target.mangaId)
        }
    }

    fun saveProgress(
        pageIndex: Int,
        scrollOffset: Int,
        percent: Float,
        chapterId: String? = null,
        mangaId: String? = null,
        totalPages: Int? = null
    ) {
        if (isLocalComic) {
            val targetComicId = chapterId?.takeIf { it.isNotBlank() } ?: _state.value.localComic?.comicId ?: return
            viewModelScope.launch {
                container.localComicRepository.updateReadingProgress(
                    comicId = targetComicId,
                    pageIndex = pageIndex,
                    scrollOffset = scrollOffset,
                    percent = percent
                )
            }
            return
        }
        val targetChapterId = chapterId?.takeIf { it.isNotBlank() } ?: _state.value.chapter?.chapterId ?: return
        val targetMangaId = mangaId?.takeIf { it.isNotBlank() }
            ?: _state.value.mangaId.ifBlank { currentMangaId }
        val resolvedTotal = totalPages ?: _state.value.pages.size
        if (resolvedTotal <= 0) return
        viewModelScope.launch {
            container.repository.updateReadingProgress(
                mangaId = targetMangaId,
                chapterId = targetChapterId,
                pageIndex = pageIndex,
                scrollOffset = scrollOffset,
                totalPages = resolvedTotal,
                percent = percent
            )
        }
    }

    fun setReaderMode(mode: ReaderMode) {
        viewModelScope.launch { container.preferencesStore.setReaderMode(mode) }
    }

    fun setBrightness(value: Float) {
        viewModelScope.launch { container.preferencesStore.setReaderBrightness(value) }
    }

    fun setLockRotation(locked: Boolean) {
        viewModelScope.launch { container.preferencesStore.setLockRotation(locked) }
    }

    fun setAutoNextChapter(enabled: Boolean) {
        viewModelScope.launch { container.preferencesStore.setAutoNextChapter(enabled) }
    }

    fun setAutoNextChapterDelayMs(delayMs: Int) {
        viewModelScope.launch { container.preferencesStore.setAutoNextChapterDelayMs(delayMs) }
    }

    fun setAutoNextManhwa(enabled: Boolean) {
        viewModelScope.launch { container.preferencesStore.setAutoNextManhwa(enabled) }
    }

    fun setEyeCareFilter(filter: EyeCareFilter) {
        viewModelScope.launch { container.preferencesStore.setEyeCareFilter(filter) }
    }

    fun setReaderMargin(margin: ReaderMargin) {
        viewModelScope.launch { container.preferencesStore.setReaderMargin(margin) }
    }

    fun setAutoScrollSpeed(speed: Float) {
        viewModelScope.launch { container.preferencesStore.setAutoScrollSpeed(speed) }
    }

    fun setTapZonesEnabled(enabled: Boolean) {
        viewModelScope.launch { container.preferencesStore.setTapZonesEnabled(enabled) }
    }

    fun setVolumeKeyNav(enabled: Boolean) {
        viewModelScope.launch { container.preferencesStore.setVolumeKeyNav(enabled) }
    }

    fun setReaderTourCompleted(completed: Boolean) {
        viewModelScope.launch { container.preferencesStore.setReaderTourCompleted(completed) }
    }
}

data class SettingsUiState(
    val preferences: UserPreferences = UserPreferences(),
    val mangaStorageList: List<MangaEntity> = emptyList(),
    val readStatsByManga: Map<String, Pair<Int, Long>> = emptyMap(),
    val totalStorageBytes: Long = 0L,
    val totalReadBytes: Long = 0L,
    val totalReadChapters: Int = 0,
    val localComicsStorageBytes: Long = 0L,
    val cacheTempBytes: Long = 0L,
    val hasCfSession: Boolean = false,
    val isImporting: Boolean = false,
    val isCleaningCache: Boolean = false,
    val statusMessage: String? = null
)

private data class SettingsDataSlice(
    val prefs: UserPreferences,
    val manga: List<MangaEntity>,
    val localComics: List<LocalComicEntity>,
    val hasCf: Boolean
)

private data class SettingsUiSlice(
    val importing: Boolean,
    val cleaningCache: Boolean,
    val msg: String?,
    val readStats: Map<String, Pair<Int, Long>>,
    val cacheBytes: Long
)

class SettingsViewModel(private val container: AppContainer) : ViewModel() {
    private val _isImporting = MutableStateFlow(false)
    private val _isCleaningCache = MutableStateFlow(false)
    private val _status = MutableStateFlow<String?>(null)
    private val _readStatsByManga = MutableStateFlow<Map<String, Pair<Int, Long>>>(emptyMap())
    private val _cacheBytes = MutableStateFlow(0L)

    private val dataSliceFlow = combine(
        container.preferencesStore.preferences,
        container.repository.allManga,
        container.localComicRepository.allComics,
        container.cloudflareSessionManager.hasSession
    ) { prefs, manga, localComics, hasCf ->
        SettingsDataSlice(prefs, manga, localComics, hasCf)
    }

    private val uiSliceFlow = combine(
        _isImporting,
        _isCleaningCache,
        _status,
        _readStatsByManga,
        _cacheBytes
    ) { importing, cleaningCache, msg, readStats, cacheBytes ->
        SettingsUiSlice(importing, cleaningCache, msg, readStats, cacheBytes)
    }

    val uiState: StateFlow<SettingsUiState> = combine(
        dataSliceFlow,
        uiSliceFlow
    ) { data, ui ->
        val totalMangaBytes = data.manga.sumOf { it.storageBytes }
        val totalLocalBytes = data.localComics.sumOf { it.extractedSizeBytes }
        val totalReadChapters = ui.readStats.values.sumOf { it.first }
        val totalReadBytes = ui.readStats.values.sumOf { it.second }

        SettingsUiState(
            preferences = data.prefs,
            mangaStorageList = data.manga.sortedByDescending { it.storageBytes },
            readStatsByManga = ui.readStats,
            totalStorageBytes = totalMangaBytes,
            totalReadBytes = totalReadBytes,
            totalReadChapters = totalReadChapters,
            localComicsStorageBytes = totalLocalBytes,
            cacheTempBytes = ui.cacheBytes,
            hasCfSession = data.hasCf,
            isImporting = ui.importing,
            isCleaningCache = ui.cleaningCache,
            statusMessage = ui.msg
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), SettingsUiState())

    fun refreshStorageBreakdown(context: android.content.Context) {
        viewModelScope.launch {
            _readStatsByManga.value = container.repository.getReadStorageStatsByManga()
            _cacheBytes.value = container.repository.getCacheAndTempBytes(context)
        }
    }

    fun setWorkerCount(count: Int) {
        viewModelScope.launch { container.preferencesStore.setWorkerCount(count) }
    }

    fun setConcurrentChapters(count: Int) {
        viewModelScope.launch { container.preferencesStore.setConcurrentChapters(count) }
    }

    fun setAutoCheckUpdatesOnStart(enabled: Boolean) {
        viewModelScope.launch { container.preferencesStore.setAutoCheckUpdatesOnStart(enabled) }
    }

    fun setAutoDownloadNewChapters(enabled: Boolean) {
        viewModelScope.launch { container.preferencesStore.setAutoDownloadNewChapters(enabled) }
    }

    fun setBackgroundUpdateIntervalHours(context: android.content.Context, hours: Int) {
        viewModelScope.launch {
            container.preferencesStore.setBackgroundUpdateIntervalHours(hours)
            com.example.service.UpdateCheckScheduler.scheduleOrCancel(context, hours)
            _status.value = if (hours <= 0) {
                "Jadwal cek update otomatis di background dimatikan."
            } else {
                "Cek update otomatis dijadwalkan setiap $hours jam."
            }
        }
    }

    fun setThemeMode(mode: AppThemeMode) {
        viewModelScope.launch { container.preferencesStore.setThemeMode(mode) }
    }

    fun setReaderMode(mode: ReaderMode) {
        viewModelScope.launch { container.preferencesStore.setReaderMode(mode) }
    }

    fun setVolumeKeyNav(enabled: Boolean) {
        viewModelScope.launch { container.preferencesStore.setVolumeKeyNav(enabled) }
    }

    fun setAutoNextChapter(enabled: Boolean) {
        viewModelScope.launch { container.preferencesStore.setAutoNextChapter(enabled) }
    }

    fun setAutoNextChapterDelayMs(delayMs: Int) {
        viewModelScope.launch { container.preferencesStore.setAutoNextChapterDelayMs(delayMs) }
    }

    fun setAutoNextManhwa(enabled: Boolean) {
        viewModelScope.launch { container.preferencesStore.setAutoNextManhwa(enabled) }
    }

    fun setEyeCareFilter(filter: EyeCareFilter) {
        viewModelScope.launch { container.preferencesStore.setEyeCareFilter(filter) }
    }

    fun setReaderMargin(margin: ReaderMargin) {
        viewModelScope.launch { container.preferencesStore.setReaderMargin(margin) }
    }

    fun setTapZonesEnabled(enabled: Boolean) {
        viewModelScope.launch { container.preferencesStore.setTapZonesEnabled(enabled) }
    }

    fun setWifiOnlyDownload(enabled: Boolean) {
        viewModelScope.launch { container.preferencesStore.setWifiOnlyDownload(enabled) }
    }

    fun setMaxStorageLimitGb(limitGb: Int) {
        viewModelScope.launch { container.preferencesStore.setMaxStorageLimitGb(limitGb) }
    }

    fun setAutoDeleteLocalZipAfterImport(enabled: Boolean) {
        viewModelScope.launch { container.preferencesStore.setAutoDeleteLocalZipAfterImport(enabled) }
    }

    fun setLockTimeoutSeconds(seconds: Int) {
        viewModelScope.launch { container.preferencesStore.setLockTimeoutSeconds(seconds) }
    }

    fun setSecureScreenEnabled(enabled: Boolean) {
        viewModelScope.launch { container.preferencesStore.setSecureScreenEnabled(enabled) }
    }

    fun setBlurNsfwCovers(enabled: Boolean) {
        viewModelScope.launch { container.preferencesStore.setBlurNsfwCovers(enabled) }
    }

    fun setEnabledBrowserSources(sources: Set<String>) {
        viewModelScope.launch { container.preferencesStore.setEnabledBrowserSources(sources, markPickerCompleted = true) }
    }

    fun verifyCurrentPattern(pattern: List<Int>): Boolean {
        val prefs = uiState.value.preferences
        return com.example.util.PatternLockSecurity.verifyPattern(
            pattern = pattern,
            saltBase64 = prefs.patternSalt,
            expectedHashBase64 = prefs.patternHash
        )
    }

    fun saveNewPattern(pattern: List<Int>) {
        viewModelScope.launch {
            val salt = com.example.util.PatternLockSecurity.generateSalt()
            val hash = com.example.util.PatternLockSecurity.hashPattern(pattern, salt)
            container.preferencesStore.savePatternLock(hash = hash, salt = salt, enabled = true)
            _status.value = "Kunci pola aktif."
        }
    }

    fun disablePatternLock() {
        viewModelScope.launch {
            container.preferencesStore.clearPatternLock()
            _status.value = "Kunci pola dimatikan."
        }
    }

    fun replayOnboarding() {
        viewModelScope.launch {
            container.preferencesStore.setCatalogGuideCompleted(false)
            container.preferencesStore.setOnboardingCompleted(false)
        }
    }

    fun replayCatalogGuide() {
        viewModelScope.launch {
            container.preferencesStore.setCatalogGuideCompleted(false)
        }
    }

    fun deleteAllReadChapters(context: android.content.Context) {
        viewModelScope.launch {
            val (count, freed) = container.repository.deleteAllReadChapters()
            refreshStorageBreakdown(context)
            _status.value = if (count > 0) {
                "Berhasil menghapus $count chapter terbaca (${com.example.util.Formatters.formatBytes(freed)} dihemat)."
            } else {
                "Tidak ada chapter terunduh yang sudah dibaca."
            }
        }
    }

    fun deleteReadChaptersForManga(context: android.content.Context, mangaId: String, title: String) {
        viewModelScope.launch {
            val (count, freed) = container.repository.deleteReadChaptersForManga(mangaId)
            refreshStorageBreakdown(context)
            _status.value = if (count > 0) {
                "Hapus $count chapter terbaca dari \"$title\" (${com.example.util.Formatters.formatBytes(freed)} dihemat)."
            } else {
                "Tidak ada chapter terbaca di \"$title\"."
            }
        }
    }

    fun clearCacheAndTemp(context: android.content.Context) {
        viewModelScope.launch {
            _isCleaningCache.value = true
            val freed = container.repository.clearCacheAndTemp(context)
            _cacheBytes.value = container.repository.getCacheAndTempBytes(context)
            _isCleaningCache.value = false
            _status.value = "Cache & file sementara dibersihkan (${com.example.util.Formatters.formatBytes(freed)} dihemat)."
        }
    }

    fun deleteManga(context: android.content.Context, mangaId: String, title: String) {
        viewModelScope.launch {
            container.repository.deleteMangaCompletely(mangaId)
            refreshStorageBreakdown(context)
            _status.value = "\"$title\" dihapus dari penyimpanan lokal."
        }
    }

    fun importSafLibrary(treeUri: Uri) {
        viewModelScope.launch {
            _isImporting.value = true
            _status.value = "Membaca folder…"
            val res = container.repository.importSafLibrary(treeUri) { progress ->
                _status.value = progress
            }
            _isImporting.value = false
            res.onSuccess { count ->
                _status.value = if (count > 0) {
                    "Berhasil mengimpor $count judul manga dari folder PC."
                } else {
                    "Tidak ditemukan file meta.json valid di folder yang dipilih."
                }
            }.onFailure { err ->
                _status.value = "Impor gagal: ${err.message}"
            }
        }
    }

    fun openCfSolver(
        host: String = com.example.data.remote.CloudflareSessionManager.DEFAULT_SITE_HOST,
        explicitUrl: String? = null
    ) {
        container.cloudflareSessionManager.openManualSolver(host = host, explicitUrl = explicitUrl)
    }

    fun setBrowserHibernateMinutes(minutes: Int) {
        viewModelScope.launch {
            container.preferencesStore.setBrowserHibernateMinutes(minutes)
            _status.value = if (minutes <= 0) {
                "Hibernasi otomatis browser dimatikan."
            } else {
                "Browser akan dilepas otomatis setelah $minutes menit tidak dipakai (cookie tetap aman)."
            }
        }
    }

    fun hibernateBrowserNow() {
        container.browserSessionManager.hibernateNow()
        _status.value = "RAM WebView dilepas. Cookie tetap tersimpan aman."
    }

    val siteStatuses: StateFlow<Map<String, com.example.data.remote.SiteSessionStatus>> =
        container.cloudflareSessionManager.siteStatuses

    fun refreshSiteStatuses() {
        container.browserSessionManager.inspectAllSiteCookies(container.cloudflareSessionManager)
    }

    fun clearHostSession(host: String) {
        viewModelScope.launch {
            container.browserSessionManager.clearSiteCookiesFromWebView(host)
            container.cloudflareSessionManager.clearHostSession(host)
            refreshSiteStatuses()
            _status.value = "Cookie untuk $host dihapus."
        }
    }

    fun clearCfSession() {
        viewModelScope.launch {
            listOf("s2.shinigami.mx", "voratoon.co", "cdn.voratoon.com").forEach {
                container.browserSessionManager.clearSiteCookiesFromWebView(it)
            }
            container.cloudflareSessionManager.clearSession()
            refreshSiteStatuses()
            _status.value = "Semua cookie Cloudflare dihapus."
        }
    }

    fun setStatusMessage(message: String) {
        _status.value = message
    }

    fun clearStatus() { _status.value = null }
}

enum class BrowserBusyAction {
    NONE,
    ADD_CATALOG,
    OPEN_DOWNLOAD
}

data class BrowserUiState(
    val isBusy: Boolean = false,
    val busyAction: BrowserBusyAction = BrowserBusyAction.NONE,
    val statusMessage: String? = null,
    val isError: Boolean = false,
    val openMangaIdEvent: String? = null
)

class BrowserViewModel(private val container: AppContainer) : ViewModel() {
    private val _state = MutableStateFlow(BrowserUiState())
    val uiState: StateFlow<BrowserUiState> = _state.asStateFlow()

    val catalogMangaIds: StateFlow<Set<String>> = container.repository.allManga
        .map { list -> list.mapTo(hashSetOf()) { it.mangaId } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptySet())

    fun addCurrentUrlToCatalog(url: String, openAfter: Boolean = false) {
        if (_state.value.isBusy) return
        viewModelScope.launch {
            _state.value = BrowserUiState(
                isBusy = true,
                busyAction = BrowserBusyAction.ADD_CATALOG,
                statusMessage = "Menyimpan ke katalog…"
            )
            val res = container.repository.fetchSeriesFromInput(url)
            res.onSuccess { manga ->
                _state.value = BrowserUiState(
                    isBusy = false,
                    busyAction = BrowserBusyAction.NONE,
                    statusMessage = "\"${manga.title}\" masuk ke katalog (${manga.totalChapters} ch).",
                    isError = false,
                    openMangaIdEvent = if (openAfter) manga.mangaId else null
                )
            }.onFailure { err ->
                _state.value = BrowserUiState(
                    isBusy = false,
                    busyAction = BrowserBusyAction.NONE,
                    statusMessage = err.message ?: "Gagal menambahkan ke katalog.",
                    isError = true
                )
            }
        }
    }

    fun openComicDetailAndDownload(url: String) {
        if (_state.value.isBusy) return
        viewModelScope.launch {
            _state.value = BrowserUiState(
                isBusy = true,
                busyAction = BrowserBusyAction.OPEN_DOWNLOAD,
                statusMessage = "Membuka info komik & unduhan…"
            )
            val res = container.repository.fetchSeriesFromInput(url)
            res.onSuccess { manga ->
                _state.value = BrowserUiState(
                    isBusy = false,
                    busyAction = BrowserBusyAction.NONE,
                    statusMessage = null,
                    isError = false,
                    openMangaIdEvent = manga.mangaId
                )
            }.onFailure { err ->
                _state.value = BrowserUiState(
                    isBusy = false,
                    busyAction = BrowserBusyAction.NONE,
                    statusMessage = err.message ?: "Gagal membuka info komik.",
                    isError = true
                )
            }
        }
    }

    fun addAndDownloadFromUrl(url: String) = openComicDetailAndDownload(url)

    val adShieldEnabled: StateFlow<Boolean> =
        kotlinx.coroutines.flow.flow {
            container.preferencesStore.preferences.collect { emit(it.browserAdShieldEnabled) }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), true)

    val browserHibernateMinutes: StateFlow<Int> =
        kotlinx.coroutines.flow.flow {
            container.preferencesStore.preferences.collect { emit(it.browserHibernateMinutes) }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 5)

    val desktopMode: StateFlow<Boolean> =
        kotlinx.coroutines.flow.flow {
            container.preferencesStore.preferences.collect { emit(it.browserDesktopMode) }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    val enabledBrowserSources: StateFlow<Set<String>> =
        kotlinx.coroutines.flow.flow {
            container.preferencesStore.preferences.collect { emit(it.enabledBrowserSources) }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), com.example.data.local.DEFAULT_ENABLED_BROWSER_SOURCES)

    val browserSourcesPickerCompleted: StateFlow<Boolean?> =
        container.preferencesStore.preferences
            .map { it.browserSourcesPickerCompleted }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val catalogGuideCompleted: StateFlow<Boolean?> =
        container.preferencesStore.preferences
            .map { it.catalogGuideCompleted }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val localBookmarks: StateFlow<List<LocalBrowserBookmark>> =
        kotlinx.coroutines.flow.flow {
            container.preferencesStore.preferences.collect {
                emit(LocalBookmarksJsonCodec.parse(it.browserBookmarksJson))
            }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val siteStatuses: StateFlow<Map<String, com.example.data.remote.SiteSessionStatus>> =
        container.cloudflareSessionManager.siteStatuses

    fun setBrowserAdShieldEnabled(enabled: Boolean) {
        container.browserSessionManager.setAdShieldEnabled(enabled)
        viewModelScope.launch {
            container.preferencesStore.setBrowserAdShieldEnabled(enabled)
        }
    }

    fun setDesktopMode(enabled: Boolean) {
        container.browserSessionManager.setDesktopMode(enabled)
        viewModelScope.launch {
            container.preferencesStore.setBrowserDesktopMode(enabled)
        }
    }

    fun saveEnabledBrowserSources(sources: Set<String>) {
        viewModelScope.launch {
            container.preferencesStore.setEnabledBrowserSources(sources, markPickerCompleted = true)
        }
    }

    fun setCatalogGuideCompleted(completed: Boolean) {
        viewModelScope.launch {
            container.preferencesStore.setCatalogGuideCompleted(completed)
        }
    }

    fun refreshSiteStatuses() {
        container.browserSessionManager.inspectAllSiteCookies(container.cloudflareSessionManager)
    }

    fun clearHostSession(host: String) {
        viewModelScope.launch {
            container.browserSessionManager.clearSiteCookiesFromWebView(host)
            container.cloudflareSessionManager.clearHostSession(host)
            refreshSiteStatuses()
            _state.value = _state.value.copy(
                statusMessage = "Cookie untuk $host dihapus.",
                isError = false
            )
        }
    }

    fun verifyHostSession(host: String) {
        val cleanHost = host.trim().lowercase()
        val explicitUrl = when {
            cleanHost.contains("voratoon") -> "https://voratoon.co/"
            cleanHost.contains("shinigami") -> "https://s2.shinigami.mx/"
            else -> "https://$cleanHost/"
        }
        container.cloudflareSessionManager.openManualSolver(
            host = if (cleanHost.contains("voratoon")) "voratoon.co" else cleanHost,
            explicitUrl = explicitUrl
        )
    }

    fun addOrUpdateLocalBookmark(
        title: String,
        url: String,
        source: String
    ): LocalBrowserBookmark? {
        val cleanUrl = url.trim()
        if (!cleanUrl.startsWith("http://", ignoreCase = true) &&
            !cleanUrl.startsWith("https://", ignoreCase = true)
        ) {
            return null
        }
        val id = com.example.data.remote.CloudSyncRepository.bookmarkIdForUrl(cleanUrl)
        val parsedHost = runCatching { android.net.Uri.parse(cleanUrl).host.orEmpty() }
            .getOrDefault("")
            .removePrefix("www.")
        val normalizedSource = com.example.data.remote.CloudSyncRepository.normalizeBookmarkSource(source)
        val item = LocalBrowserBookmark(
            id = id,
            title = title.trim().ifBlank { parsedHost }.ifBlank { cleanUrl }.take(160),
            url = cleanUrl.take(1000),
            source = normalizedSource,
            host = parsedHost,
            updatedAtMs = System.currentTimeMillis()
        )
        viewModelScope.launch {
            val updated = (listOf(item) + localBookmarks.value.filterNot { it.id == item.id })
                .sortedByDescending { it.updatedAtMs }
            container.preferencesStore.setBrowserBookmarksJson(LocalBookmarksJsonCodec.serialize(updated))
        }
        return item
    }

    fun deleteLocalBookmark(idOrUrl: String) {
        val targetId = if (idOrUrl.startsWith("bm_")) {
            idOrUrl
        } else {
            com.example.data.remote.CloudSyncRepository.bookmarkIdForUrl(idOrUrl)
        }
        viewModelScope.launch {
            val updated = localBookmarks.value.filterNot { it.id == targetId || it.url == idOrUrl }
            container.preferencesStore.setBrowserBookmarksJson(LocalBookmarksJsonCodec.serialize(updated))
        }
    }

    fun syncShinigamiCookies(cookie: String, userAgent: String) {
        viewModelScope.launch {
            container.cloudflareSessionManager.saveSession(cookie, userAgent)
        }
    }

    fun syncSourceCookies(host: String, cookie: String, userAgent: String) {
        viewModelScope.launch {
            container.cloudflareSessionManager.saveSourceSession(host, cookie, userAgent)
            val label = when {
                host.contains("voratoon.com") -> "Voratoon CDN"
                host.contains("voratoon") -> "Voratoon"
                host.contains("shinigami") -> "Shinigami"
                host.contains("nhentai") -> "nhentai"
                host.contains("doujin") -> "DoujinDesu"
                host.contains("komiku") -> "Komiku"
                else -> host
            }
            container.cloudflareSessionManager.recordObservedHostCookies(host, label, cookie, userAgent)
        }
    }

    fun showStatusMessage(message: String, isError: Boolean = false) {
        _state.value = _state.value.copy(statusMessage = message, isError = isError)
    }

    fun consumeOpenMangaEvent() {
        _state.value = _state.value.copy(openMangaIdEvent = null)
    }

    fun clearStatus() {
        _state.value = _state.value.copy(statusMessage = null, isError = false)
    }
}

class AppViewModelFactory(
    private val container: AppContainer,
    private val mangaId: String? = null,
    private val chapterId: String? = null,
    private val isLocalComic: Boolean = false,
    private val cloudUid: String? = null
) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        return when {
            modelClass.isAssignableFrom(LibraryViewModel::class.java) ->
                LibraryViewModel(container) as T
            modelClass.isAssignableFrom(LocalComicsViewModel::class.java) ->
                LocalComicsViewModel(container) as T
            modelClass.isAssignableFrom(BrowserViewModel::class.java) ->
                BrowserViewModel(container) as T
            modelClass.isAssignableFrom(CloudBookmarksViewModel::class.java) ->
                CloudBookmarksViewModel(requireNotNull(cloudUid), container) as T
            modelClass.isAssignableFrom(SeriesDetailViewModel::class.java) ->
                SeriesDetailViewModel(container, requireNotNull(mangaId)) as T
            modelClass.isAssignableFrom(ActivityViewModel::class.java) ->
                ActivityViewModel(container) as T
            modelClass.isAssignableFrom(ReaderViewModel::class.java) ->
                ReaderViewModel(
                    container = container,
                    initialMangaId = mangaId.orEmpty(),
                    initialChapterId = requireNotNull(chapterId),
                    isLocalComic = isLocalComic
                ) as T
            modelClass.isAssignableFrom(SettingsViewModel::class.java) ->
                SettingsViewModel(container) as T
            else -> throw IllegalArgumentException("Unknown ViewModel class: ${modelClass.name}")
        }
    }
}
