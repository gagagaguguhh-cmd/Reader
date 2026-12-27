package com.example.data.local

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface MangaDao {
    @Query("SELECT * FROM manga ORDER BY lastReadAt DESC, updatedAt DESC")
    fun observeAllManga(): Flow<List<MangaEntity>>

    @Query("SELECT * FROM manga")
    suspend fun getAllMangaOnce(): List<MangaEntity>

    @Query("SELECT * FROM manga WHERE mangaId = :mangaId LIMIT 1")
    fun observeManga(mangaId: String): Flow<MangaEntity?>

    @Query("SELECT * FROM manga WHERE mangaId = :mangaId LIMIT 1")
    suspend fun getMangaOnce(mangaId: String): MangaEntity?

    @Upsert
    suspend fun upsert(manga: MangaEntity)

    @Query("DELETE FROM manga WHERE mangaId = :mangaId")
    suspend fun deleteById(mangaId: String)

    @Query("UPDATE manga SET downloadedChapters = :downloaded, unreadNewChapters = :unread, storageBytes = :bytes, lastDownloadedAt = :lastDownloadedAt, updatedAt = :updatedAt WHERE mangaId = :mangaId")
    suspend fun updateStats(
        mangaId: String,
        downloaded: Int,
        unread: Int,
        bytes: Long,
        lastDownloadedAt: Long,
        updatedAt: Long = System.currentTimeMillis()
    )

    @Query("UPDATE manga SET lastReadChapterId = :chapterId, lastReadAt = :readAt WHERE mangaId = :mangaId")
    suspend fun updateLastRead(mangaId: String, chapterId: String, readAt: Long)

    @Query("UPDATE manga SET unreadNewChapters = 0 WHERE mangaId = :mangaId")
    suspend fun clearNewChaptersCount(mangaId: String)

    @Query("UPDATE manga SET localCoverPath = :coverPath WHERE mangaId = :mangaId")
    suspend fun updateLocalCover(mangaId: String, coverPath: String)

    @Query("UPDATE manga SET isFavorite = :isFavorite WHERE mangaId = :mangaId")
    suspend fun setFavorite(mangaId: String, isFavorite: Boolean)

    @Query("UPDATE manga SET isFavorite = :isFavorite WHERE mangaId IN (:mangaIds)")
    suspend fun setFavoriteBatch(mangaIds: List<String>, isFavorite: Boolean)

    @Query("UPDATE manga SET shelf = :shelf WHERE mangaId = :mangaId")
    suspend fun setShelf(mangaId: String, shelf: String)

    @Query("UPDATE manga SET shelf = :shelf WHERE mangaId IN (:mangaIds)")
    suspend fun setShelfBatch(mangaIds: List<String>, shelf: String)

    @Query("UPDATE manga SET shelf = '' WHERE shelf = :shelfName")
    suspend fun clearShelfByName(shelfName: String)

    @Query("SELECT * FROM manga WHERE shelf = :shelfName")
    suspend fun getByShelf(shelfName: String): List<MangaEntity>
}

data class MangaReadSummary(
    val mangaId: String,
    val totalCount: Int,
    val readCount: Int,
    val inProgressCount: Int
)

@Dao
interface ChapterDao {
    @Query("SELECT * FROM chapters WHERE mangaId = :mangaId ORDER BY chapterNumber ASC, sortIndex ASC, chapterId ASC")
    fun observeChapters(mangaId: String): Flow<List<ChapterEntity>>

    @Query("""
        SELECT mangaId,
               COUNT(*) AS totalCount,
               SUM(CASE WHEN isRead = 1 THEN 1 ELSE 0 END) AS readCount,
               SUM(CASE WHEN isRead = 0 AND (lastReadPercent > 0 OR lastReadAt > 0) THEN 1 ELSE 0 END) AS inProgressCount
        FROM chapters
        GROUP BY mangaId
    """)
    fun observeReadSummaries(): Flow<List<MangaReadSummary>>

    @Query("SELECT * FROM chapters WHERE mangaId = :mangaId ORDER BY chapterNumber ASC, sortIndex ASC, chapterId ASC")
    suspend fun getChaptersOnce(mangaId: String): List<ChapterEntity>

    @Query("SELECT * FROM chapters WHERE chapterId = :chapterId LIMIT 1")
    suspend fun getChapterOnce(chapterId: String): ChapterEntity?

    @Query("SELECT * FROM chapters WHERE chapterId = :chapterId LIMIT 1")
    fun observeChapter(chapterId: String): Flow<ChapterEntity?>

    @Query("SELECT * FROM chapters WHERE isRead = 1 AND isDownloaded = 1")
    suspend fun getReadDownloadedChapters(): List<ChapterEntity>

    @Query("SELECT * FROM chapters WHERE mangaId = :mangaId AND isRead = 1 AND isDownloaded = 1")
    suspend fun getReadDownloadedChaptersByManga(mangaId: String): List<ChapterEntity>

    @Upsert
    suspend fun upsertAll(chapters: List<ChapterEntity>)

    @Upsert
    suspend fun upsert(chapter: ChapterEntity)

    @Query("DELETE FROM chapters WHERE mangaId = :mangaId")
    suspend fun deleteByManga(mangaId: String)

    @Query("UPDATE chapters SET isRead = :isRead, lastReadPage = :page, lastReadScrollOffset = :offset, lastReadPercent = :percent, lastReadAt = :readAt WHERE chapterId = :chapterId")
    suspend fun updateReadingProgress(
        chapterId: String,
        isRead: Boolean,
        page: Int,
        offset: Int,
        percent: Float,
        readAt: Long
    )

    @Query("UPDATE chapters SET isRead = :isRead WHERE chapterId = :chapterId")
    suspend fun setReadStatus(chapterId: String, isRead: Boolean)

    @Query("UPDATE chapters SET isRead = :isRead WHERE mangaId = :mangaId")
    suspend fun setAllReadStatusForManga(mangaId: String, isRead: Boolean)

    @Query("UPDATE chapters SET totalPages = :totalPages, downloadedPages = :downloadedPages, failedPages = :failedPages, isDownloaded = :isDownloaded, downloadedAt = :downloadedAt, sizeBytes = :sizeBytes, prevChapterId = COALESCE(:prevId, prevChapterId), nextChapterId = COALESCE(:nextId, nextChapterId) WHERE chapterId = :chapterId")
    suspend fun updateDownloadResult(
        chapterId: String,
        totalPages: Int,
        downloadedPages: Int,
        failedPages: Int,
        isDownloaded: Boolean,
        downloadedAt: Long,
        sizeBytes: Long,
        prevId: String?,
        nextId: String?
    )

    @Query("UPDATE chapters SET downloadedPages = 0, isDownloaded = 0, failedPages = 0, sizeBytes = 0, downloadedAt = 0 WHERE chapterId = :chapterId")
    suspend fun markDeleted(chapterId: String)
}

@Dao
interface HistoryDao {
    @Query("SELECT * FROM reading_history ORDER BY readAt DESC LIMIT 200")
    fun observeHistory(): Flow<List<ReadingHistoryEntity>>

    @Query("SELECT * FROM reading_history ORDER BY readAt DESC LIMIT 1")
    fun observeLatestHistory(): Flow<ReadingHistoryEntity?>

    @Upsert
    suspend fun upsert(entry: ReadingHistoryEntity)

    @Query("DELETE FROM reading_history WHERE chapterId = :chapterId")
    suspend fun deleteByChapter(chapterId: String)

    @Query("DELETE FROM reading_history WHERE mangaId = :mangaId")
    suspend fun deleteByManga(mangaId: String)

    @Query("DELETE FROM reading_history")
    suspend fun clearAll()
}

@Dao
interface DownloadTaskDao {
    @Query("SELECT * FROM download_tasks ORDER BY addedAt ASC")
    fun observeAll(): Flow<List<DownloadTaskEntity>>

    @Query("SELECT COUNT(*) FROM download_tasks WHERE status IN ('QUEUED', 'FETCHING_META', 'DOWNLOADING')")
    fun observeActiveCount(): Flow<Int>

    @Query("SELECT * FROM download_tasks WHERE mangaId = :mangaId ORDER BY addedAt ASC")
    fun observeByManga(mangaId: String): Flow<List<DownloadTaskEntity>>

    @Query("SELECT * FROM download_tasks ORDER BY addedAt ASC")
    suspend fun getAllOnce(): List<DownloadTaskEntity>

    @Query("SELECT * FROM download_tasks WHERE chapterId = :chapterId LIMIT 1")
    suspend fun getById(chapterId: String): DownloadTaskEntity?

    @Query("UPDATE download_tasks SET status = 'QUEUED', errorMessage = NULL, updatedAt = :now WHERE chapterId = :chapterId")
    suspend fun requeueTask(chapterId: String, now: Long = System.currentTimeMillis())

    @Query("SELECT * FROM download_tasks WHERE status IN ('INCOMPLETE', 'PARTIAL_FAILED', 'FAILED')")
    suspend fun getFailedTasks(): List<DownloadTaskEntity>

    @Query("SELECT * FROM download_tasks WHERE status IN ('QUEUED', 'FETCHING_META', 'DOWNLOADING', 'PAUSED') ORDER BY addedAt ASC")
    suspend fun getActiveTasks(): List<DownloadTaskEntity>

    @Upsert
    suspend fun upsertAll(tasks: List<DownloadTaskEntity>)

    @Upsert
    suspend fun upsert(task: DownloadTaskEntity)

    @Query("UPDATE download_tasks SET status = :status, completedPages = :completed, totalPages = :total, failedPages = :failed, bytesDownloaded = :bytes, errorMessage = :error, updatedAt = :updatedAt WHERE chapterId = :chapterId")
    suspend fun updateProgress(
        chapterId: String,
        status: String,
        completed: Int,
        total: Int,
        failed: Int,
        bytes: Long,
        error: String? = null,
        updatedAt: Long = System.currentTimeMillis()
    )

    @Query("SELECT * FROM download_tasks WHERE status = 'QUEUED' ORDER BY addedAt ASC LIMIT :limit")
    suspend fun getNextQueuedTasks(limit: Int = 2): List<DownloadTaskEntity>

    @Query("SELECT COUNT(*) FROM download_tasks WHERE status = 'QUEUED'")
    suspend fun countQueuedTasks(): Int

    @Query("UPDATE download_tasks SET status = 'QUEUED', errorMessage = NULL, updatedAt = :now WHERE status IN ('DOWNLOADING', 'FETCHING_META')")
    suspend fun requeueStaleActiveTasks(now: Long = System.currentTimeMillis())

    @Query("UPDATE download_tasks SET status = 'QUEUED', errorMessage = NULL, updatedAt = :now WHERE status IN ('PAUSED', 'INCOMPLETE', 'PARTIAL_FAILED', 'FAILED')")
    suspend fun requeuePausedOrFailed(now: Long = System.currentTimeMillis())

    @Query("DELETE FROM download_tasks WHERE status IN ('COMPLETED', 'CANCELLED')")
    suspend fun clearFinished()

    @Query("DELETE FROM download_tasks WHERE chapterId = :chapterId")
    suspend fun deleteById(chapterId: String)

    @Query("DELETE FROM download_tasks WHERE mangaId = :mangaId")
    suspend fun deleteByManga(mangaId: String)

    @Query("SELECT MIN(addedAt) FROM download_tasks WHERE status = 'QUEUED'")
    suspend fun getMinAddedAt(): Long?

    @Query("UPDATE download_tasks SET addedAt = :addedAt WHERE chapterId = :chapterId")
    suspend fun updateAddedAt(chapterId: String, addedAt: Long)

    @Query("DELETE FROM download_tasks")
    suspend fun clearAll()
}

@Dao
interface LocalComicDao {
    @Query("SELECT * FROM local_comics ORDER BY lastReadAt DESC, importedAt DESC")
    fun observeAll(): Flow<List<LocalComicEntity>>

    @Query("SELECT * FROM local_comics WHERE lastReadAt > 0 ORDER BY lastReadAt DESC LIMIT 1")
    fun observeLatestRead(): Flow<LocalComicEntity?>

    @Query("SELECT * FROM local_comics ORDER BY title COLLATE NOCASE ASC")
    suspend fun getAllOnce(): List<LocalComicEntity>

    @Query("SELECT * FROM local_comics WHERE comicId = :comicId LIMIT 1")
    suspend fun getById(comicId: String): LocalComicEntity?

    @Query("SELECT * FROM local_comics WHERE sourceFileName = :fileName AND sourceSizeBytes = :sizeBytes LIMIT 1")
    suspend fun findByFileSignature(fileName: String, sizeBytes: Long): LocalComicEntity?

    @Upsert
    suspend fun upsert(comic: LocalComicEntity)

    @Query("UPDATE local_comics SET isRead = :isRead, lastReadPage = :page, lastReadScrollOffset = :offset, lastReadPercent = :percent, lastReadAt = :readAt WHERE comicId = :comicId")
    suspend fun updateReadingProgress(
        comicId: String,
        isRead: Boolean,
        page: Int,
        offset: Int,
        percent: Float,
        readAt: Long
    )

    @Query("UPDATE local_comics SET isRead = :isRead WHERE comicId = :comicId")
    suspend fun setReadStatus(comicId: String, isRead: Boolean)

    @Query("DELETE FROM local_comics WHERE comicId = :comicId")
    suspend fun deleteById(comicId: String)

    @Query("UPDATE local_comics SET isFavorite = :isFavorite WHERE comicId = :comicId")
    suspend fun setFavorite(comicId: String, isFavorite: Boolean)

    @Query("UPDATE local_comics SET shelf = :shelf WHERE comicId = :comicId")
    suspend fun setShelf(comicId: String, shelf: String)

    @Query("UPDATE local_comics SET shelf = :shelf WHERE comicId IN (:comicIds)")
    suspend fun setShelfBatch(comicIds: List<String>, shelf: String)

    @Query("UPDATE local_comics SET shelf = '' WHERE shelf = :shelfName")
    suspend fun clearShelfByName(shelfName: String)

    @Query("SELECT * FROM local_comics WHERE shelf = :shelfName")
    suspend fun getByShelf(shelfName: String): List<LocalComicEntity>
}

