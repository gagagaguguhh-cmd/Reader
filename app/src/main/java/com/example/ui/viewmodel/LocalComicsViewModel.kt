package com.example.ui.viewmodel

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import coil.imageLoader
import coil.request.CachePolicy
import coil.request.ImageRequest
import coil.size.Dimension
import coil.size.Precision
import coil.size.Size
import com.example.AppContainer
import com.example.data.local.LocalComicEntity
import com.example.data.local.UserPreferences
import com.example.data.repository.LocalImportSummary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

enum class LocalComicFilter(val label: String) {
    ALL("Semua"),
    FAVORITE("Favorit"),
    UNREAD("Belum Dibaca"),
    READ("Sudah Dibaca")
}

enum class LocalComicSort(val label: String) {
    LAST_READ("Terakhir Dibaca"),
    NEWEST_IMPORTED("Terbaru Ditambahkan"),
    ALPHABETICAL("Abjad")
}

data class LocalComicsUiState(
    val comics: List<LocalComicEntity> = emptyList(),
    val fastCoverPaths: Map<String, String> = emptyMap(),
    val latestRead: LocalComicEntity? = null,
    val totalCount: Int = 0,
    val totalStorageBytes: Long = 0L,
    val savedFolderUri: String = "",
    val isGridView: Boolean = true,
    val autoDeleteSourceZip: Boolean = false,
    val searchQuery: String = "",
    val filter: LocalComicFilter = LocalComicFilter.ALL,
    val selectedShelf: String? = null,
    val customShelves: List<String> = emptyList(),
    val itemCountByShelf: Map<String, Int> = emptyMap(),
    val sort: LocalComicSort = LocalComicSort.LAST_READ,
    val isImporting: Boolean = false,
    val importProgress: Float = 0f,
    val importLabel: String = "",
    val feedbackMessage: String? = null
)

class LocalComicsViewModel(private val container: AppContainer) : ViewModel() {
    private val _search = MutableStateFlow("")
    private val _filter = MutableStateFlow(LocalComicFilter.ALL)
    private val _selectedShelf = MutableStateFlow<String?>(null)
    private val _sort = MutableStateFlow(LocalComicSort.LAST_READ)
    private val _isImporting = MutableStateFlow(false)
    private val _importProgress = MutableStateFlow(0f)
    private val _importLabel = MutableStateFlow("")
    private val _feedback = MutableStateFlow<String?>(null)

    val uiState: StateFlow<LocalComicsUiState> = combine(
        container.localComicRepository.allComics,
        container.localComicRepository.latestRead,
        container.preferencesStore.preferences,
        _search,
        _filter,
        _selectedShelf,
        _sort,
        _isImporting,
        _importProgress,
        _importLabel,
        _feedback
    ) { values ->
        @Suppress("UNCHECKED_CAST")
        val all = values[0] as List<LocalComicEntity>
        val latest = values[1] as LocalComicEntity?
        val prefs = values[2] as UserPreferences
        val query = values[3] as String
        val filter = values[4] as LocalComicFilter
        val activeShelf = values[5] as String?
        val sort = values[6] as LocalComicSort
        val importing = values[7] as Boolean
        val progress = values[8] as Float
        val label = values[9] as String
        val feedback = values[10] as String?

        val discoveredShelves = (prefs.customLocalShelves + all.map { it.shelf }.filter { it.isNotBlank() })
            .distinct()
            .sortedBy { it.lowercase() }
        val counts = all.filter { it.shelf.isNotBlank() }
            .groupingBy { it.shelf }
            .eachCount()
        val effectiveShelf = activeShelf?.takeIf { it in discoveredShelves }

        val filtered = all
            .filter { c ->
                val matchesQuery = query.isBlank() ||
                    c.title.contains(query, ignoreCase = true) ||
                    c.sourceFileName.contains(query, ignoreCase = true)
                val matchesShelf = effectiveShelf == null || c.shelf == effectiveShelf
                val matchesFilter = when {
                    effectiveShelf != null -> true
                    filter == LocalComicFilter.ALL -> true
                    filter == LocalComicFilter.FAVORITE -> c.isFavorite
                    filter == LocalComicFilter.UNREAD -> !c.isRead
                    else -> c.isRead
                }
                matchesQuery && matchesShelf && matchesFilter
            }
            .let { list ->
                when (sort) {
                    LocalComicSort.LAST_READ -> list.sortedWith(
                        compareByDescending<LocalComicEntity> { it.isFavorite }
                            .thenByDescending { it.lastReadAt }
                            .thenByDescending { it.importedAt }
                    )
                    LocalComicSort.NEWEST_IMPORTED -> list.sortedByDescending { it.importedAt }
                    LocalComicSort.ALPHABETICAL -> list.sortedBy { it.title.lowercase() }
                }
            }

        val fastCovers = all.associate { c ->
            c.comicId to container.localComicStorage.getFastCoverPath(c.folderPath, c.coverPath)
        }

        LocalComicsUiState(
            comics = filtered,
            fastCoverPaths = fastCovers,
            latestRead = latest,
            totalCount = all.size,
            totalStorageBytes = all.sumOf { it.extractedSizeBytes },
            savedFolderUri = prefs.localComicsFolderUri,
            isGridView = prefs.localComicsGridView,
            autoDeleteSourceZip = prefs.autoDeleteLocalZipAfterImport,
            searchQuery = query,
            filter = filter,
            selectedShelf = effectiveShelf,
            customShelves = discoveredShelves,
            itemCountByShelf = counts,
            sort = sort,
            isImporting = importing,
            importProgress = progress,
            importLabel = label,
            feedbackMessage = feedback
        )
    }.flowOn(Dispatchers.IO)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), LocalComicsUiState())

    fun setSearch(query: String) { _search.value = query }
    fun setFilter(filter: LocalComicFilter) {
        _selectedShelf.value = null
        _filter.value = filter
    }
    fun selectShelf(shelf: String?) { _selectedShelf.value = shelf }
    fun setSort(sort: LocalComicSort) { _sort.value = sort }

    fun toggleFavorite(comic: LocalComicEntity) {
        viewModelScope.launch {
            container.localComicRepository.setFavorite(comic.comicId, !comic.isFavorite)
        }
    }

    fun assignShelf(comicIds: List<String>, shelf: String) {
        viewModelScope.launch {
            if (shelf.isNotBlank()) container.preferencesStore.addLocalShelf(shelf)
            container.localComicRepository.setShelfBatch(comicIds, shelf)
            _feedback.value = if (shelf.isBlank()) {
                "${comicIds.size} komik dilepas dari rak lokal."
            } else {
                "${comicIds.size} komik dipindahkan ke rak \"$shelf\"."
            }
        }
    }

    fun addShelf(name: String) {
        viewModelScope.launch { container.preferencesStore.addLocalShelf(name) }
    }

    fun deleteShelfKeepItems(shelfName: String) {
        viewModelScope.launch {
            container.localComicRepository.clearShelfKeepComics(shelfName)
            container.preferencesStore.removeLocalShelf(shelfName)
            if (_selectedShelf.value == shelfName) _selectedShelf.value = null
            _feedback.value = "Rak lokal \"$shelfName\" dihapus (komik & file ZIP tetap aman)."
        }
    }

    fun deleteShelfWithItems(shelfName: String) {
        viewModelScope.launch {
            val count = container.localComicRepository.deleteShelfWithComics(shelfName)
            container.preferencesStore.removeLocalShelf(shelfName)
            if (_selectedShelf.value == shelfName) _selectedShelf.value = null
            _feedback.value = "Rak \"$shelfName\" & $count komik lokal dihapus (file asli di Download tetap aman)."
        }
    }

    fun deleteComicsBatch(comics: List<LocalComicEntity>) {
        if (comics.isEmpty()) return
        viewModelScope.launch {
            container.localComicRepository.deleteComicsBatch(comics)
            _feedback.value = "${comics.size} komik lokal dihapus (file asli di Download tetap aman)."
        }
    }

    fun toggleGridView() {
        viewModelScope.launch {
            container.preferencesStore.setLocalComicsGridView(!uiState.value.isGridView)
        }
    }

    fun setAutoDeleteSourceZip(enabled: Boolean) {
        viewModelScope.launch {
            container.preferencesStore.setAutoDeleteLocalZipAfterImport(enabled)
        }
    }

    fun importZipFiles(uris: List<Uri>) {
        if (uris.isEmpty() || _isImporting.value) return
        viewModelScope.launch {
            _isImporting.value = true
            _importProgress.value = 0f
            _importLabel.value = "Membaca file ZIP…"
            _feedback.value = null

            val shouldDelete = uiState.value.autoDeleteSourceZip
            val summary = container.localComicRepository.importZipUris(
                uris = uris,
                deleteSourceAfterImport = shouldDelete
            ) { label, frac ->
                _importLabel.value = label
                _importProgress.value = frac
            }
            finishImport(summary)
        }
    }

    fun scanAndSaveFolder(treeUri: Uri) {
        if (_isImporting.value) return
        viewModelScope.launch {
            container.preferencesStore.setLocalComicsFolderUri(treeUri.toString())
            scanFolderInternal(treeUri)
        }
    }

    fun rescanSavedFolder() {
        val rawUri = uiState.value.savedFolderUri
        if (rawUri.isBlank() || _isImporting.value) return
        viewModelScope.launch {
            val uri = runCatching { Uri.parse(rawUri) }.getOrNull()
            if (uri == null) {
                _feedback.value = "Folder tersimpan tidak valid. Silakan pilih ulang."
                return@launch
            }
            scanFolderInternal(uri)
        }
    }

    private suspend fun scanFolderInternal(treeUri: Uri) {
        _isImporting.value = true
        _importProgress.value = 0f
        _importLabel.value = "Memindai folder…"
        _feedback.value = null

        val shouldDelete = uiState.value.autoDeleteSourceZip
        val summary = container.localComicRepository.scanFolderAndImport(
            treeUri = treeUri,
            deleteSourceAfterImport = shouldDelete
        ) { label, frac ->
            _importLabel.value = label
            _importProgress.value = frac
        }
        finishImport(summary)
    }

    private fun finishImport(summary: LocalImportSummary) {
        _isImporting.value = false
        _importProgress.value = 1f
        _importLabel.value = ""
        val base = when {
            summary.importedCount > 0 && summary.skippedCount > 0 && summary.failedCount > 0 ->
                "Selesai: ${summary.importedCount} baru, ${summary.skippedCount} sudah ada, ${summary.failedCount} gagal."
            summary.importedCount > 0 && summary.skippedCount > 0 ->
                "Berhasil memuat ${summary.importedCount} komik baru (${summary.skippedCount} sudah ada)."
            summary.importedCount > 0 && summary.failedCount > 0 ->
                "Berhasil memuat ${summary.importedCount} komik (${summary.failedCount} gagal: ${summary.lastError.orEmpty()})."
            summary.importedCount > 0 ->
                "Berhasil memuat ${summary.importedCount} komik ZIP ke katalog lokal."
            summary.skippedCount > 0 ->
                "Semua ${summary.skippedCount} komik ZIP di folder sudah ada di katalog."
            else ->
                summary.lastError ?: "Tidak ada komik ZIP valid yang ditemukan."
        }
        val deleteSuffix = when {
            summary.deletedSourceCount > 0 && summary.deleteFailedCount > 0 ->
                " • ${summary.deletedSourceCount} ZIP asli dihapus (hemat ${com.example.util.Formatters.formatBytes(summary.freedSourceBytes)}), ${summary.deleteFailedCount} butuh izin tulis folder."
            summary.deletedSourceCount > 0 ->
                " • ${summary.deletedSourceCount} ZIP asli dihapus otomatis (hemat ${com.example.util.Formatters.formatBytes(summary.freedSourceBytes)})."
            summary.deleteFailedCount > 0 ->
                " • ZIP asli belum terhapus (pilih ulang folder untuk izin tulis/hapus)."
            else -> ""
        }
        _feedback.value = base + deleteSuffix
    }

    fun toggleRead(comic: LocalComicEntity) {
        viewModelScope.launch {
            container.localComicRepository.setReadStatus(comic.comicId, !comic.isRead)
        }
    }

    fun deleteComic(comic: LocalComicEntity) {
        viewModelScope.launch {
            container.localComicRepository.deleteComic(comic)
            _feedback.value = "\"${comic.title}\" dihapus dari katalog lokal."
        }
    }

    fun clearFeedback() { _feedback.value = null }

    /**
     * Pre-warms LRU page cache and decodes the resume page into RAM during tap-to-open transition.
     */
    fun prewarmComicForReading(context: Context, comic: LocalComicEntity) {
        val targetWidthPx = context.resources.displayMetrics.widthPixels.coerceAtLeast(720)
        viewModelScope.launch(Dispatchers.IO) {
            val pages = container.localComicRepository.getPagesForComic(comic.folderPath)
            if (pages.isEmpty()) return@launch
            val startIdx = comic.lastReadPage.coerceIn(0, pages.lastIndex)
            val loader = context.applicationContext.imageLoader
            for (offset in 0..2) {
                val page = pages.getOrNull(startIdx + offset) ?: continue
                val key = "reader_${page.file.absolutePath}_$targetWidthPx"
                loader.enqueue(
                    ImageRequest.Builder(context.applicationContext)
                        .data(page.file)
                        .memoryCacheKey(key)
                        .size(Size(targetWidthPx, Dimension.Undefined))
                        .diskCachePolicy(CachePolicy.DISABLED)
                        .bitmapConfig(Bitmap.Config.RGB_565)
                        .precision(Precision.INEXACT)
                        .crossfade(false)
                        .build()
                )
            }
        }
    }
}
