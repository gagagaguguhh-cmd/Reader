package com.example.data.repository

import android.net.Uri
import androidx.room.withTransaction
import com.example.data.local.LocalComicDao
import com.example.data.local.LocalComicEntity
import com.example.data.local.LocalComicPageFile
import com.example.data.local.LocalZipComicStorage
import com.example.data.local.ShinigamiDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.io.File

data class LocalImportSummary(
    val importedCount: Int,
    val skippedCount: Int,
    val failedCount: Int,
    val deletedSourceCount: Int = 0,
    val freedSourceBytes: Long = 0L,
    val deleteFailedCount: Int = 0,
    val lastError: String? = null
)

/**
 * Isolated repository for user-imported ZIP/CBZ comics.
 * Never reads or writes Shinigami manga, chapters, history, or download queues.
 */
class LocalComicRepository(
    private val dao: LocalComicDao,
    private val storage: LocalZipComicStorage,
    private val database: ShinigamiDatabase? = null
) {
    val allComics: Flow<List<LocalComicEntity>> = dao.observeAll()
    val latestRead: Flow<LocalComicEntity?> = dao.observeLatestRead()

    suspend fun getAllOnce(): List<LocalComicEntity> = dao.getAllOnce()

    suspend fun getComicOnce(comicId: String): LocalComicEntity? = dao.getById(comicId)

    suspend fun getPagesForComic(folderPath: String): List<LocalComicPageFile> =
        withContext(Dispatchers.IO) { storage.getPagesForComic(folderPath) }

    fun getFastCoverPath(comic: LocalComicEntity): String =
        storage.getFastCoverPath(comic.folderPath, comic.coverPath)

    suspend fun ensureCoverThumbnail(comic: LocalComicEntity): String =
        storage.ensureCoverThumbnail(comic.folderPath, comic.coverPath)

    suspend fun importZipUris(
        uris: List<Uri>,
        deleteSourceAfterImport: Boolean = false,
        onProgress: (label: String, fraction: Float) -> Unit
    ): LocalImportSummary = withContext(Dispatchers.IO) {
        val sources = uris.mapNotNull { storage.resolveDocumentMeta(it) }
            .filter { storage.isSupportedArchiveName(it.fileName) }

        if (sources.isEmpty()) {
            return@withContext LocalImportSummary(
                importedCount = 0,
                skippedCount = 0,
                failedCount = uris.size,
                lastError = "File yang dipilih bukan arsip .zip atau .cbz."
            )
        }
        importDiscovered(sources, deleteSourceAfterImport, onProgress)
    }

    suspend fun scanFolderAndImport(
        treeUri: Uri,
        deleteSourceAfterImport: Boolean = false,
        onProgress: (label: String, fraction: Float) -> Unit
    ): LocalImportSummary = withContext(Dispatchers.IO) {
        onProgress("Memindai file .zip/.cbz di folder…", 0f)
        val discovered = storage.listZipFilesInTree(treeUri)
        if (discovered.isEmpty()) {
            return@withContext LocalImportSummary(
                importedCount = 0,
                skippedCount = 0,
                failedCount = 0,
                lastError = "Tidak ditemukan file .zip atau .cbz di folder tersebut."
            )
        }
        importDiscovered(discovered, deleteSourceAfterImport, onProgress)
    }

    private suspend fun importDiscovered(
        sources: List<LocalZipComicStorage.DiscoveredZip>,
        deleteSourceAfterImport: Boolean,
        onProgress: (label: String, fraction: Float) -> Unit
    ): LocalImportSummary {
        var imported = 0
        var skipped = 0
        var failed = 0
        var deletedSources = 0
        var freedBytes = 0L
        var deleteFailed = 0
        var lastError: String? = null
        val totalFiles = sources.size

        sources.forEachIndexed { fileIdx, source ->
            val existing = if (source.sizeBytes > 0L) {
                dao.findByFileSignature(source.fileName, source.sizeBytes)
            } else null

            if (existing != null && File(existing.folderPath).exists() && existing.totalPages > 0) {
                skipped++
                if (deleteSourceAfterImport) {
                    if (storage.deleteSourceDocument(source.uri)) {
                        deletedSources++
                        freedBytes += source.sizeBytes
                    } else {
                        deleteFailed++
                    }
                }
                onProgress(
                    "Lewati (${fileIdx + 1}/$totalFiles): ${source.fileName}",
                    (fileIdx + 1).toFloat() / totalFiles
                )
                return@forEachIndexed
            }

            onProgress(
                "Menyiapkan (${fileIdx + 1}/$totalFiles): ${source.fileName}",
                fileIdx.toFloat() / totalFiles
            )
            val result = storage.extractZipComic(source) { page, pageTotal ->
                val subProgress = if (pageTotal > 0) page.toFloat() / pageTotal else 0f
                val overall = ((fileIdx + subProgress) / totalFiles).coerceIn(0f, 1f)
                onProgress(
                    "Mengekstrak (${fileIdx + 1}/$totalFiles) ${source.fileName} • $page/$pageTotal hal",
                    overall
                )
            }

            result.onSuccess { entity ->
                dao.upsert(entity)
                imported++
                if (deleteSourceAfterImport && entity.totalPages > 0 && File(entity.folderPath).exists()) {
                    if (storage.deleteSourceDocument(source.uri)) {
                        deletedSources++
                        freedBytes += source.sizeBytes.takeIf { it > 0L } ?: entity.sourceSizeBytes
                    } else {
                        deleteFailed++
                    }
                }
            }.onFailure { err ->
                failed++
                lastError = err.message ?: "Gagal mengekstrak ${source.fileName}"
            }
        }

        return LocalImportSummary(
            importedCount = imported,
            skippedCount = skipped,
            failedCount = failed,
            deletedSourceCount = deletedSources,
            freedSourceBytes = freedBytes,
            deleteFailedCount = deleteFailed,
            lastError = lastError
        )
    }

    suspend fun updateReadingProgress(
        comicId: String,
        pageIndex: Int,
        scrollOffset: Int,
        percent: Float
    ) {
        val current = dao.getById(comicId) ?: return
        val markRead = current.isRead || percent >= 0.9f
        dao.updateReadingProgress(
            comicId = comicId,
            isRead = markRead,
            page = pageIndex,
            offset = scrollOffset,
            percent = percent.coerceIn(0f, 1f),
            readAt = System.currentTimeMillis()
        )
    }

    suspend fun setReadStatus(comicId: String, isRead: Boolean) {
        dao.setReadStatus(comicId, isRead)
    }

    suspend fun deleteComic(comic: LocalComicEntity) = withContext(Dispatchers.IO) {
        dao.deleteById(comic.comicId)
        storage.deleteComicFolder(comic.folderPath)
    }

    suspend fun deleteComicsBatch(comics: List<LocalComicEntity>) = withContext(Dispatchers.IO) {
        if (comics.isEmpty()) return@withContext
        val deleteDbRows: suspend () -> Unit = {
            comics.forEach { comic -> dao.deleteById(comic.comicId) }
        }
        if (database != null) {
            database.withTransaction { deleteDbRows() }
        } else {
            deleteDbRows()
        }
        comics.forEach { comic ->
            storage.deleteComicFolder(comic.folderPath)
        }
    }

    suspend fun setFavorite(comicId: String, isFavorite: Boolean) = withContext(Dispatchers.IO) {
        dao.setFavorite(comicId, isFavorite)
    }

    suspend fun setShelf(comicId: String, shelf: String) = withContext(Dispatchers.IO) {
        dao.setShelf(comicId, shelf.trim())
    }

    suspend fun setShelfBatch(comicIds: List<String>, shelf: String) = withContext(Dispatchers.IO) {
        if (comicIds.isEmpty()) return@withContext
        dao.setShelfBatch(comicIds, shelf.trim())
    }

    suspend fun clearShelfKeepComics(shelfName: String) = withContext(Dispatchers.IO) {
        dao.clearShelfByName(shelfName)
    }

    suspend fun deleteShelfWithComics(shelfName: String): Int = withContext(Dispatchers.IO) {
        val items = dao.getByShelf(shelfName)
        if (items.isEmpty()) return@withContext 0
        val deleteDbRows: suspend () -> Unit = {
            items.forEach { comic -> dao.deleteById(comic.comicId) }
        }
        if (database != null) {
            database.withTransaction { deleteDbRows() }
        } else {
            deleteDbRows()
        }
        items.forEach { comic ->
            storage.deleteComicFolder(comic.folderPath)
        }
        items.size
    }
}
