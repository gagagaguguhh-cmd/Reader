package com.example.data.repository

import android.net.Uri
import androidx.room.withTransaction
import com.example.data.local.ChapterDao
import com.example.data.local.ChapterEntity
import com.example.data.local.DownloadStatus
import com.example.data.local.DownloadTaskDao
import com.example.data.local.DownloadTaskEntity
import com.example.data.local.HistoryDao
import com.example.data.local.MangaDao
import com.example.data.local.MangaEntity
import com.example.data.local.MangaReadSummary
import com.example.data.local.NaturalOrderComparator
import com.example.data.local.ReadingHistoryEntity
import com.example.data.local.ShinigamiDatabase
import com.example.data.local.ShinigamiLibraryStorage
import com.example.data.remote.DoujinDesuApiClient
import com.example.data.remote.KomikuApiClient
import com.example.data.remote.KomikuChapterSummary
import com.example.data.remote.MangaSource
import com.example.data.remote.NhentaiApiClient
import com.example.data.remote.OfflineChapterListItemJson
import com.example.data.remote.OfflineMangaMetaJson
import com.example.data.remote.ParsedSourceTarget
import com.example.data.remote.ShinigamiApiClient
import com.example.data.remote.UrlParser
import com.example.data.remote.VoratoonApiClient
import com.example.data.remote.VoratoonChapterSummary
import com.example.util.AtomicFileWriter
import com.example.util.OrderingUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicInteger

data class SeriesSyncResult(
    val manga: MangaEntity,
    val newChapters: List<ChapterEntity>
)

data class LibraryUpdateCheckSummary(
    val checkedSeries: Int,
    val failedSeries: Int,
    val updatedSeriesTitles: List<String>,
    val queuedNewChapters: List<Pair<MangaEntity, List<ChapterEntity>>>,
    val totalNewChapters: Int,
    val errorsBySource: Map<String, Int> = emptyMap(),
    val lastErrorSample: String? = null
)

class MangaRepository(
    private val database: ShinigamiDatabase,
    private val api: ShinigamiApiClient,
    private val nhentaiApi: NhentaiApiClient,
    private val doujinDesuApi: DoujinDesuApiClient,
    private val komikuApi: KomikuApiClient,
    private val voratoonApi: VoratoonApiClient,
    private val mangaDao: MangaDao,
    private val chapterDao: ChapterDao,
    private val historyDao: HistoryDao,
    private val downloadTaskDao: DownloadTaskDao,
    val storage: ShinigamiLibraryStorage
) {
    private val syncMutexes = ConcurrentHashMap<String, Mutex>()
    val allManga: Flow<List<MangaEntity>> = mangaDao.observeAllManga()
    val readSummaries: Flow<List<MangaReadSummary>> = chapterDao.observeReadSummaries()
    val history: Flow<List<ReadingHistoryEntity>> = historyDao.observeHistory()
    val latestHistory: Flow<ReadingHistoryEntity?> = historyDao.observeLatestHistory()
    val downloadTasks: Flow<List<DownloadTaskEntity>> = downloadTaskDao.observeAll()
    val activeDownloadCount: Flow<Int> = downloadTaskDao.observeActiveCount()

    fun observeDownloadTasksForManga(mangaId: String): Flow<List<DownloadTaskEntity>> =
        downloadTaskDao.observeByManga(mangaId)
    fun observeManga(mangaId: String): Flow<MangaEntity?> = mangaDao.observeManga(mangaId)
    fun observeChapters(mangaId: String): Flow<List<ChapterEntity>> = chapterDao.observeChapters(mangaId)
    fun observeChapter(chapterId: String): Flow<ChapterEntity?> = chapterDao.observeChapter(chapterId)

    suspend fun clearNewChaptersBadge(mangaId: String) = withContext(Dispatchers.IO) {
        mangaDao.clearNewChaptersCount(mangaId)
    }

    suspend fun getAllMangaOnce(): List<MangaEntity> = mangaDao.getAllMangaOnce()
    suspend fun getMangaOnce(mangaId: String): MangaEntity? = mangaDao.getMangaOnce(mangaId)
    suspend fun getChapterOnce(chapterId: String): ChapterEntity? = chapterDao.getChapterOnce(chapterId)
    suspend fun getChaptersOnce(mangaId: String): List<ChapterEntity> = chapterDao.getChaptersOnce(mangaId)

    /**
     * Parses a user-supplied URL or UUID, resolves mangaId (via chapter detail if needed),
     * fetches manga detail + full paginated chapter list, downloads portrait cover,
     * writes PC-compatible JSON files, and persists into Room.
     */
    suspend fun fetchSeriesFromInput(rawInput: String): Result<MangaEntity> = withContext(Dispatchers.IO) {
        runCatching {
            val target = UrlParser.detectTarget(rawInput)
                ?: throw IOException("URL tidak dikenali. Gunakan Shinigami, nhentai, doujin.desu.xxx, komiku.to, atau voratoon.co.")

            when (target) {
                is ParsedSourceTarget.ShinigamiSeries -> {
                    val nsId = MangaSource.shinigamiMangaId(target.uuid)
                    syncMutexes.computeIfAbsent(nsId) { Mutex() }.withLock {
                        syncSeriesWithDiff(nsId, writeLibraryIndex = true).manga
                    }
                }
                is ParsedSourceTarget.ShinigamiChapter -> {
                    val chDetail = api.getChapterDetail(target.uuid)
                    val mId = chDetail.mangaId?.let { MangaSource.shinigamiMangaId(it) }
                        ?: throw IOException("manga_id tidak ditemukan pada detail chapter ini.")
                    syncMutexes.computeIfAbsent(mId) { Mutex() }.withLock {
                        syncSeriesWithDiff(mId, writeLibraryIndex = true).manga
                    }
                }
                is ParsedSourceTarget.NhentaiGallery -> {
                    val nsId = MangaSource.nhentaiMangaId(target.galleryId)
                    syncMutexes.computeIfAbsent(nsId) { Mutex() }.withLock {
                        syncNhentaiGallery(target.galleryId, writeLibraryIndex = true).manga
                    }
                }
                is ParsedSourceTarget.DoujinDesuManga -> {
                    val nsId = MangaSource.doujinMangaId(target.slug)
                    syncMutexes.computeIfAbsent(nsId) { Mutex() }.withLock {
                        syncDoujinDesuManga(target.slug, writeLibraryIndex = true).manga
                    }
                }
                is ParsedSourceTarget.DoujinDesuChapter -> {
                    val chDetail = doujinDesuApi.getChapterDetail(target.chapterUuid)
                    val slug = chDetail.mangaId?.let { MangaSource.parseDoujinSlug(it) }
                        ?: throw IOException("Slug manga induk tidak ditemukan pada chapter ini.")
                    val nsId = MangaSource.doujinMangaId(slug)
                    syncMutexes.computeIfAbsent(nsId) { Mutex() }.withLock {
                        syncDoujinDesuManga(slug, writeLibraryIndex = true).manga
                    }
                }
                is ParsedSourceTarget.KomikuManga -> {
                    val nsId = MangaSource.komikuMangaId(target.slug)
                    syncMutexes.computeIfAbsent(nsId) { Mutex() }.withLock {
                        syncKomikuManga(target.slug, writeLibraryIndex = true).manga
                    }
                }
                is ParsedSourceTarget.KomikuChapter -> {
                    val nsId = MangaSource.komikuMangaId(target.slug)
                    syncMutexes.computeIfAbsent(nsId) { Mutex() }.withLock {
                        syncKomikuManga(
                            slug = target.slug,
                            writeLibraryIndex = true,
                            ensureChapterNumber = target.chapterNumber
                        ).manga
                    }
                }
                is ParsedSourceTarget.VoratoonSeries -> {
                    val nsId = MangaSource.voratoonMangaId(target.slug)
                    syncMutexes.computeIfAbsent(nsId) { Mutex() }.withLock {
                        syncVoratoonSeries(target.slug, writeLibraryIndex = true).manga
                    }
                }
                is ParsedSourceTarget.VoratoonChapter -> {
                    val nsId = MangaSource.voratoonMangaId(target.slug)
                    syncMutexes.computeIfAbsent(nsId) { Mutex() }.withLock {
                        syncVoratoonSeries(
                            slug = target.slug,
                            writeLibraryIndex = true,
                            ensureChapterIndex = target.chapterIndex
                        ).manga
                    }
                }
            }
        }
    }

    suspend fun refreshSeries(mangaId: String): Result<MangaEntity> = withContext(Dispatchers.IO) {
        runCatching { dispatchSyncByMangaId(mangaId, writeLibraryIndex = true).manga }
    }

    suspend fun refreshSeriesWithNewChapters(
        mangaId: String,
        writeLibraryIndex: Boolean = true
    ): Result<SeriesSyncResult> = withContext(Dispatchers.IO) {
        runCatching { dispatchSyncByMangaId(mangaId, writeLibraryIndex = writeLibraryIndex) }
    }

    private suspend fun dispatchSyncByMangaId(mangaId: String, writeLibraryIndex: Boolean): SeriesSyncResult {
        val source = MangaSource.resolveSource(mangaId)
            ?: throw IOException("Sumber tidak dikenali untuk mangaId '$mangaId'. Diperlukan prefix sh_, nh_, dd_, km_, atau vt_.")
        val mutex = syncMutexes.computeIfAbsent(mangaId) { Mutex() }
        return mutex.withLock {
            when (source) {
                MangaSource.NHENTAI -> {
                    val galleryId = MangaSource.parseNhentaiGalleryId(mangaId)
                        ?: throw IOException("ID galeri nhentai tidak valid.")
                    syncNhentaiGallery(galleryId, writeLibraryIndex = writeLibraryIndex)
                }
                MangaSource.DOUJINDESU -> {
                    val slug = MangaSource.parseDoujinSlug(mangaId)
                    syncDoujinDesuManga(slug, writeLibraryIndex = writeLibraryIndex)
                }
                MangaSource.KOMIKU -> {
                    val slug = MangaSource.parseKomikuSlug(mangaId)
                    syncKomikuManga(slug, writeLibraryIndex = writeLibraryIndex)
                }
                MangaSource.VORATOON -> {
                    val slug = MangaSource.parseVoratoonSlug(mangaId)
                    syncVoratoonSeries(slug, writeLibraryIndex = writeLibraryIndex)
                }
                MangaSource.SHINIGAMI -> {
                    syncSeriesWithDiff(mangaId, writeLibraryIndex = writeLibraryIndex)
                }
                else -> throw IOException("Sumber '$source' tidak didukung.")
            }
        }
    }

    private suspend fun syncNhentaiGallery(galleryId: Int, writeLibraryIndex: Boolean): SeriesSyncResult {
        val meta = nhentaiApi.getGalleryMeta(galleryId)
        val mangaId = MangaSource.nhentaiMangaId(galleryId)
        val chapterId = MangaSource.nhentaiChapterId(galleryId)
        val existingManga = mangaDao.getMangaOnce(mangaId)
        val existingChapter = chapterDao.getChapterOnce(chapterId)
        val localCover = storage.coverFile(mangaId)
        if (meta.coverUrl.isNotBlank() && (!localCover.exists() || !com.example.util.ImageValidator.isValidImageFile(localCover))) {
            runCatching {
                val bytes = nhentaiApi.downloadBytes(
                    url = meta.coverUrl,
                    extraHeaders = NhentaiApiClient.defaultHeaders()
                )
                if (bytes.isNotEmpty()) {
                    AtomicFileWriter.atomicWriteBytes(localCover, bytes, jobTag = "cover")
                }
            }
        }
        val now = System.currentTimeMillis()
        val folderName = existingChapter?.folderName ?: storage.formatChapterFolderName(1, chapterId)
        val stats = resolveChapterSyncStats(mangaId, folderName, existingChapter, minExpectedPages = meta.pages.size)
        val validCount = stats.validCount
        val expectedPages = stats.expectedPages
        val failedCount = stats.failedCount
        val diskBytes = stats.diskBytes
        val isDownloaded = stats.isDownloaded
        val chapterEntity = ChapterEntity(
            chapterId = chapterId,
            mangaId = mangaId,
            sortIndex = 1,
            folderName = folderName,
            chapterNumber = 1.0,
            title = meta.title,
            releaseDate = "",
            totalPages = expectedPages,
            downloadedPages = validCount,
            failedPages = failedCount,
            isDownloaded = isDownloaded,
            isRead = existingChapter?.isRead ?: false,
            lastReadPage = existingChapter?.lastReadPage ?: 0,
            lastReadScrollOffset = existingChapter?.lastReadScrollOffset ?: 0,
            lastReadPercent = existingChapter?.lastReadPercent ?: 0f,
            lastReadAt = existingChapter?.lastReadAt ?: 0L,
            downloadedAt = existingChapter?.downloadedAt ?: if (isDownloaded) now else 0L,
            sizeBytes = diskBytes,
            source = MangaSource.NHENTAI
        )
        val coverBytes = if (localCover.exists() && localCover.length() > 0L) localCover.length() else 0L
        val mangaEntity = MangaEntity(
            mangaId = mangaId,
            title = meta.title,
            description = meta.titleNative,
            coverPortraitUrl = meta.coverUrl,
            coverImageUrl = meta.coverUrl,
            localCoverPath = if (localCover.exists() && localCover.length() > 0L) localCover.absolutePath else "",
            status = 0, // Single gallery is always complete
            userRate = existingManga?.userRate ?: 0.0,
            totalChapters = 1,
            downloadedChapters = if (isDownloaded) 1 else 0,
            unreadNewChapters = 0,
            storageBytes = diskBytes + coverBytes,
            lastReadChapterId = existingManga?.lastReadChapterId,
            lastReadAt = existingManga?.lastReadAt ?: 0L,
            lastDownloadedAt = existingManga?.lastDownloadedAt ?: 0L,
            updatedAt = now,
            isFavorite = existingManga?.isFavorite ?: false,
            shelf = existingManga?.shelf.orEmpty(),
            source = MangaSource.NHENTAI,
            sourceUrl = meta.sourceUrl
        )
        database.withTransaction {
            mangaDao.upsert(mangaEntity)
            chapterDao.upsert(chapterEntity)
        }
        storage.writeMangaMeta(
            OfflineMangaMetaJson(
                mangaId = mangaEntity.mangaId,
                title = mangaEntity.title,
                description = mangaEntity.description,
                coverPortraitUrl = mangaEntity.coverPortraitUrl,
                coverImageUrl = mangaEntity.coverImageUrl,
                status = mangaEntity.status,
                userRate = mangaEntity.userRate,
                source = mangaEntity.source,
                sourceUrl = mangaEntity.sourceUrl,
                isFavorite = mangaEntity.isFavorite,
                shelf = mangaEntity.shelf,
                updatedAt = now
            )
        )
        if (writeLibraryIndex) refreshLibraryIndex()
        return SeriesSyncResult(manga = mangaEntity, newChapters = emptyList())
    }

    private suspend fun syncDoujinDesuManga(slug: String, writeLibraryIndex: Boolean): SeriesSyncResult {
        val meta = doujinDesuApi.getManga(slug)
        val mangaId = MangaSource.doujinMangaId(meta.slug)
        val existingManga = mangaDao.getMangaOnce(mangaId)
        val existingChapters = chapterDao.getChaptersOnce(mangaId).associateBy { it.chapterId }
        val hadExistingChapters = existingChapters.isNotEmpty()
        if (meta.chapters.isEmpty() && hadExistingChapters) {
            throw IOException("Upstream doujin.desu.xxx mengembalikan 0 chapter; data lokal dipertahankan.")
        }

        val localCover = storage.coverFile(mangaId)
        if (meta.coverUrl.isNotBlank() && (!localCover.exists() || !com.example.util.ImageValidator.isValidImageFile(localCover))) {
            runCatching {
                val bytes = doujinDesuApi.downloadBytes(
                    url = meta.coverUrl,
                    extraHeaders = DoujinDesuApiClient.defaultHeaders()
                )
                if (bytes.isNotEmpty()) {
                    AtomicFileWriter.atomicWriteBytes(localCover, bytes, jobTag = "cover")
                }
            }
        }

        val now = System.currentTimeMillis()
        val newlyAddedChapters = mutableListOf<ChapterEntity>()
        val orderedChapters = meta.chapters
            .distinctBy { it.chapterUuid }
            .sortedWith(
                compareBy<com.example.data.remote.DoujinChapterSummary> {
                    OrderingUtils.resolveChapterNumber(it.number, it.title)
                }
                    .thenBy { it.releaseDate.ifBlank { "9999-99-99" } }
                    .thenBy(NaturalOrderComparator) { it.title }
                    .thenBy { it.chapterUuid }
            )
        val chapterEntities = orderedChapters.mapIndexed { idx, ch ->
            val chapterId = MangaSource.doujinChapterId(ch.chapterUuid)
            val prev = existingChapters[chapterId]
            val sortIndex = idx + 1
            val folderName = prev?.folderName ?: storage.formatChapterFolderName(sortIndex, chapterId)
            val prevId = orderedChapters.getOrNull(idx - 1)?.let { MangaSource.doujinChapterId(it.chapterUuid) }
            val nextId = orderedChapters.getOrNull(idx + 1)?.let { MangaSource.doujinChapterId(it.chapterUuid) }

            val stats = resolveChapterSyncStats(mangaId, folderName, prev)
            val validCount = stats.validCount
            val expectedPages = stats.expectedPages
            val failedCount = stats.failedCount
            val diskBytes = stats.diskBytes
            val isDownloaded = stats.isDownloaded

            val entity = ChapterEntity(
                chapterId = chapterId,
                mangaId = mangaId,
                sortIndex = sortIndex,
                folderName = folderName,
                chapterNumber = OrderingUtils.resolveChapterNumber(ch.number, ch.title),
                title = ch.title,
                releaseDate = ch.releaseDate,
                prevChapterId = prevId,
                nextChapterId = nextId,
                totalPages = expectedPages,
                downloadedPages = validCount,
                failedPages = failedCount,
                isDownloaded = isDownloaded,
                isRead = prev?.isRead ?: false,
                lastReadPage = prev?.lastReadPage ?: 0,
                lastReadScrollOffset = prev?.lastReadScrollOffset ?: 0,
                lastReadPercent = prev?.lastReadPercent ?: 0f,
                lastReadAt = prev?.lastReadAt ?: 0L,
                downloadedAt = prev?.downloadedAt ?: if (isDownloaded) now else 0L,
                sizeBytes = diskBytes,
                source = MangaSource.DOUJINDESU
            )
            if (hadExistingChapters && prev == null && !isDownloaded) {
                newlyAddedChapters.add(entity)
            }
            entity
        }
        val downloadedCount = chapterEntities.count { it.isDownloaded }
        val newBadgeCount = computeNewChapterBadgeCount(
            hadExistingChapters = hadExistingChapters,
            existingChapterCount = existingChapters.size,
            previousBadgeCount = existingManga?.unreadNewChapters ?: 0,
            newlyAddedCount = newlyAddedChapters.size
        )
        val coverBytes = if (localCover.exists() && localCover.length() > 0L) localCover.length() else 0L
        val totalBytes = chapterEntities.sumOf { it.sizeBytes } + coverBytes

        val mangaEntity = MangaEntity(
            mangaId = mangaId,
            title = meta.title,
            description = meta.description,
            coverPortraitUrl = meta.coverUrl,
            coverImageUrl = meta.coverUrl,
            localCoverPath = if (localCover.exists() && localCover.length() > 0L) localCover.absolutePath else "",
            status = meta.status,
            userRate = existingManga?.userRate ?: 0.0,
            totalChapters = chapterEntities.size,
            downloadedChapters = downloadedCount,
            unreadNewChapters = newBadgeCount,
            storageBytes = totalBytes,
            lastReadChapterId = existingManga?.lastReadChapterId,
            lastReadAt = existingManga?.lastReadAt ?: 0L,
            lastDownloadedAt = existingManga?.lastDownloadedAt ?: 0L,
            updatedAt = now,
            isFavorite = existingManga?.isFavorite ?: false,
            shelf = existingManga?.shelf.orEmpty(),
            source = MangaSource.DOUJINDESU,
            sourceUrl = meta.sourceUrl
        )
        database.withTransaction {
            mangaDao.upsert(mangaEntity)
            if (chapterEntities.isNotEmpty()) {
                chapterDao.upsertAll(chapterEntities)
            }
        }
        storage.writeMangaMeta(
            OfflineMangaMetaJson(
                mangaId = mangaEntity.mangaId,
                title = mangaEntity.title,
                description = mangaEntity.description,
                coverPortraitUrl = mangaEntity.coverPortraitUrl,
                coverImageUrl = mangaEntity.coverImageUrl,
                status = mangaEntity.status,
                userRate = mangaEntity.userRate,
                source = mangaEntity.source,
                sourceUrl = mangaEntity.sourceUrl,
                isFavorite = mangaEntity.isFavorite,
                shelf = mangaEntity.shelf,
                updatedAt = now
            )
        )
        storage.writeChaptersJson(
            mangaId,
            chapterEntities.map {
                OfflineChapterListItemJson(
                    chapterId = it.chapterId,
                    index = it.sortIndex,
                    folderName = it.folderName,
                    chapterNumber = it.chapterNumber,
                    title = it.title,
                    releaseDate = it.releaseDate,
                    prevChapterId = it.prevChapterId,
                    nextChapterId = it.nextChapterId
                )
            }
        )
        if (writeLibraryIndex) refreshLibraryIndex()
        return SeriesSyncResult(manga = mangaEntity, newChapters = newlyAddedChapters)
    }

    private suspend fun syncKomikuManga(
        slug: String,
        writeLibraryIndex: Boolean,
        ensureChapterNumber: String? = null
    ): SeriesSyncResult {
        val meta = komikuApi.getManga(slug)
        val mangaId = MangaSource.komikuMangaId(meta.slug)
        val existingManga = mangaDao.getMangaOnce(mangaId)
        val existingChapters = chapterDao.getChaptersOnce(mangaId).associateBy { it.chapterId }
        val hadExistingChapters = existingChapters.isNotEmpty()
        if (meta.chapters.isEmpty() && hadExistingChapters && ensureChapterNumber == null) {
            throw IOException("Upstream komiku.to mengembalikan 0 chapter; data lokal dipertahankan.")
        }

        val localCover = storage.coverFile(mangaId)
        if (meta.coverUrl.isNotBlank() && (!localCover.exists() || !com.example.util.ImageValidator.isValidImageFile(localCover))) {
            runCatching {
                val bytes = komikuApi.downloadBytes(
                    url = meta.coverUrl,
                    extraHeaders = KomikuApiClient.imageHeadersFor(meta.coverUrl)
                )
                if (bytes.isNotEmpty()) {
                    AtomicFileWriter.atomicWriteBytes(localCover, bytes, jobTag = "cover")
                }
            }
        }

        val combined = LinkedHashMap<String, KomikuChapterSummary>()
        meta.chapters.forEach { combined[it.numberToken] = it }
        if (!ensureChapterNumber.isNullOrBlank()) {
            val token = KomikuApiClient.normalizeNumberToken(ensureChapterNumber)
            if (token.isNotBlank() && !combined.containsKey(token)) {
                val num = token.toDoubleOrNull() ?: 0.0
                combined[token] = KomikuChapterSummary(
                    id = token,
                    number = num,
                    numberToken = token,
                    title = "Chapter $token",
                    pageCount = 0,
                    isPremium = false,
                    publishedAt = ""
                )
            }
        }

        val now = System.currentTimeMillis()
        val newlyAddedChapters = mutableListOf<ChapterEntity>()
        val orderedChapters = combined.values.sortedWith(
            compareBy<KomikuChapterSummary> { it.number }
                .thenBy(NaturalOrderComparator) { it.title }
                .thenBy { it.numberToken }
        )
        val chapterEntities = orderedChapters.mapIndexed { idx, ch ->
            val chapterId = MangaSource.komikuChapterId(meta.slug, ch.numberToken)
            val prev = existingChapters[chapterId]
            val sortIndex = idx + 1
            val folderName = prev?.folderName ?: storage.formatChapterFolderName(sortIndex, chapterId)
            val prevId = orderedChapters.getOrNull(idx - 1)?.let {
                MangaSource.komikuChapterId(meta.slug, it.numberToken)
            }
            val nextId = orderedChapters.getOrNull(idx + 1)?.let {
                MangaSource.komikuChapterId(meta.slug, it.numberToken)
            }

            val stats = resolveChapterSyncStats(mangaId, folderName, prev, minExpectedPages = ch.pageCount)
            val entity = ChapterEntity(
                chapterId = chapterId,
                mangaId = mangaId,
                sortIndex = sortIndex,
                folderName = folderName,
                chapterNumber = ch.number,
                title = ch.title,
                releaseDate = ch.publishedAt,
                prevChapterId = prevId,
                nextChapterId = nextId,
                totalPages = stats.expectedPages,
                downloadedPages = stats.validCount,
                failedPages = stats.failedCount,
                isDownloaded = stats.isDownloaded,
                isRead = prev?.isRead ?: false,
                lastReadPage = prev?.lastReadPage ?: 0,
                lastReadScrollOffset = prev?.lastReadScrollOffset ?: 0,
                lastReadPercent = prev?.lastReadPercent ?: 0f,
                lastReadAt = prev?.lastReadAt ?: 0L,
                downloadedAt = prev?.downloadedAt ?: if (stats.isDownloaded) now else 0L,
                sizeBytes = stats.diskBytes,
                source = MangaSource.KOMIKU
            )
            if (hadExistingChapters && prev == null && !stats.isDownloaded) {
                newlyAddedChapters.add(entity)
            }
            entity
        }

        val downloadedCount = chapterEntities.count { it.isDownloaded }
        val newBadgeCount = computeNewChapterBadgeCount(
            hadExistingChapters = hadExistingChapters,
            existingChapterCount = existingChapters.size,
            previousBadgeCount = existingManga?.unreadNewChapters ?: 0,
            newlyAddedCount = newlyAddedChapters.size
        )
        val coverBytes = if (localCover.exists() && localCover.length() > 0L) localCover.length() else 0L
        val totalBytes = chapterEntities.sumOf { it.sizeBytes } + coverBytes

        val mangaEntity = MangaEntity(
            mangaId = mangaId,
            title = meta.title,
            description = meta.description,
            coverPortraitUrl = meta.coverUrl,
            coverImageUrl = meta.coverUrl,
            localCoverPath = if (localCover.exists() && localCover.length() > 0L) localCover.absolutePath else "",
            status = meta.status,
            userRate = existingManga?.userRate ?: 0.0,
            totalChapters = chapterEntities.size,
            downloadedChapters = downloadedCount,
            unreadNewChapters = newBadgeCount,
            storageBytes = totalBytes,
            lastReadChapterId = existingManga?.lastReadChapterId,
            lastReadAt = existingManga?.lastReadAt ?: 0L,
            lastDownloadedAt = existingManga?.lastDownloadedAt ?: 0L,
            updatedAt = now,
            isFavorite = existingManga?.isFavorite ?: false,
            shelf = existingManga?.shelf.orEmpty(),
            source = MangaSource.KOMIKU,
            sourceUrl = meta.sourceUrl
        )
        database.withTransaction {
            mangaDao.upsert(mangaEntity)
            if (chapterEntities.isNotEmpty()) {
                chapterDao.upsertAll(chapterEntities)
            }
        }
        storage.writeMangaMeta(
            OfflineMangaMetaJson(
                mangaId = mangaEntity.mangaId,
                title = mangaEntity.title,
                description = mangaEntity.description,
                coverPortraitUrl = mangaEntity.coverPortraitUrl,
                coverImageUrl = mangaEntity.coverImageUrl,
                status = mangaEntity.status,
                userRate = mangaEntity.userRate,
                source = mangaEntity.source,
                sourceUrl = mangaEntity.sourceUrl,
                isFavorite = mangaEntity.isFavorite,
                shelf = mangaEntity.shelf,
                updatedAt = now
            )
        )
        storage.writeChaptersJson(
            mangaId,
            chapterEntities.map {
                OfflineChapterListItemJson(
                    chapterId = it.chapterId,
                    index = it.sortIndex,
                    folderName = it.folderName,
                    chapterNumber = it.chapterNumber,
                    title = it.title,
                    releaseDate = it.releaseDate,
                    prevChapterId = it.prevChapterId,
                    nextChapterId = it.nextChapterId
                )
            }
        )
        if (writeLibraryIndex) refreshLibraryIndex()
        return SeriesSyncResult(manga = mangaEntity, newChapters = newlyAddedChapters)
    }

    private suspend fun syncVoratoonSeries(
        slug: String,
        writeLibraryIndex: Boolean,
        ensureChapterIndex: String? = null
    ): SeriesSyncResult {
        val meta = voratoonApi.getSeries(slug)
        val mangaId = MangaSource.voratoonMangaId(meta.slug)
        val existingManga = mangaDao.getMangaOnce(mangaId)
        val existingChapters = chapterDao.getChaptersOnce(mangaId).associateBy { it.chapterId }
        val hadExistingChapters = existingChapters.isNotEmpty()
        if (meta.chapters.isEmpty() && hadExistingChapters && ensureChapterIndex == null) {
            throw IOException("Upstream voratoon.co mengembalikan 0 chapter; data lokal dipertahankan.")
        }

        val localCover = storage.coverFile(mangaId)
        if (meta.coverUrl.isNotBlank() && (!localCover.exists() || !com.example.util.ImageValidator.isValidImageFile(localCover))) {
            runCatching {
                val bytes = voratoonApi.downloadBytes(
                    url = meta.coverUrl,
                    extraHeaders = voratoonApi.dynamicImageHeadersFor(meta.coverUrl)
                )
                if (bytes.isNotEmpty()) {
                    AtomicFileWriter.atomicWriteBytes(localCover, bytes, jobTag = "cover")
                }
            }
        }

        // Preserve any previously synced/manually added chapters if RSC series page returns only a subset
        val combined = LinkedHashMap<String, VoratoonChapterSummary>()
        existingChapters.values.forEach { old ->
            val ref = MangaSource.parseVoratoonChapterRef(old.chapterId)
            val token = ref?.second ?: VoratoonApiClient.normalizeChapterToken(old.chapterNumber.toString())
            if (token.isNotBlank()) {
                combined[token] = VoratoonChapterSummary(
                    id = old.chapterId,
                    number = old.chapterNumber,
                    indexToken = token,
                    title = old.title,
                    isDraft = false,
                    createdAt = old.releaseDate
                )
            }
        }
        meta.chapters.forEach { combined[it.indexToken] = it }
        if (!ensureChapterIndex.isNullOrBlank()) {
            val token = VoratoonApiClient.normalizeChapterToken(ensureChapterIndex)
            if (token.isNotBlank() && !combined.containsKey(token)) {
                val num = token.toDoubleOrNull() ?: 0.0
                combined[token] = VoratoonChapterSummary(
                    id = token,
                    number = num,
                    indexToken = token,
                    title = "Chapter $token",
                    isDraft = false,
                    createdAt = ""
                )
            }
        }

        val now = System.currentTimeMillis()
        val newlyAddedChapters = mutableListOf<ChapterEntity>()
        val orderedChapters = combined.values.sortedWith(
            compareBy<VoratoonChapterSummary> { it.number }
                .thenBy(NaturalOrderComparator) { it.title }
                .thenBy { it.indexToken }
        )
        val chapterEntities = orderedChapters.mapIndexed { idx, ch ->
            val chapterId = MangaSource.voratoonChapterId(meta.slug, ch.indexToken)
            val prev = existingChapters[chapterId]
            val sortIndex = idx + 1
            val folderName = prev?.folderName ?: storage.formatChapterFolderName(sortIndex, chapterId)
            val prevId = orderedChapters.getOrNull(idx - 1)?.let {
                MangaSource.voratoonChapterId(meta.slug, it.indexToken)
            }
            val nextId = orderedChapters.getOrNull(idx + 1)?.let {
                MangaSource.voratoonChapterId(meta.slug, it.indexToken)
            }

            val stats = resolveChapterSyncStats(mangaId, folderName, prev)
            val entity = ChapterEntity(
                chapterId = chapterId,
                mangaId = mangaId,
                sortIndex = sortIndex,
                folderName = folderName,
                chapterNumber = ch.number,
                title = ch.title,
                releaseDate = ch.createdAt,
                prevChapterId = prevId,
                nextChapterId = nextId,
                totalPages = stats.expectedPages,
                downloadedPages = stats.validCount,
                failedPages = stats.failedCount,
                isDownloaded = stats.isDownloaded,
                isRead = prev?.isRead ?: false,
                lastReadPage = prev?.lastReadPage ?: 0,
                lastReadScrollOffset = prev?.lastReadScrollOffset ?: 0,
                lastReadPercent = prev?.lastReadPercent ?: 0f,
                lastReadAt = prev?.lastReadAt ?: 0L,
                downloadedAt = prev?.downloadedAt ?: if (stats.isDownloaded) now else 0L,
                sizeBytes = stats.diskBytes,
                source = MangaSource.VORATOON
            )
            if (hadExistingChapters && prev == null && !stats.isDownloaded) {
                newlyAddedChapters.add(entity)
            }
            entity
        }

        val downloadedCount = chapterEntities.count { it.isDownloaded }
        val newBadgeCount = computeNewChapterBadgeCount(
            hadExistingChapters = hadExistingChapters,
            existingChapterCount = existingChapters.size,
            previousBadgeCount = existingManga?.unreadNewChapters ?: 0,
            newlyAddedCount = newlyAddedChapters.size
        )
        val coverBytes = if (localCover.exists() && localCover.length() > 0L) localCover.length() else 0L
        val totalBytes = chapterEntities.sumOf { it.sizeBytes } + coverBytes

        val mangaEntity = MangaEntity(
            mangaId = mangaId,
            title = meta.title,
            description = meta.description,
            coverPortraitUrl = meta.coverUrl,
            coverImageUrl = meta.coverUrl,
            localCoverPath = if (localCover.exists() && localCover.length() > 0L) localCover.absolutePath else "",
            status = meta.status,
            userRate = existingManga?.userRate ?: 0.0,
            totalChapters = maxOf(chapterEntities.size, meta.totalChaptersReported),
            downloadedChapters = downloadedCount,
            unreadNewChapters = newBadgeCount,
            storageBytes = totalBytes,
            lastReadChapterId = existingManga?.lastReadChapterId,
            lastReadAt = existingManga?.lastReadAt ?: 0L,
            lastDownloadedAt = existingManga?.lastDownloadedAt ?: 0L,
            updatedAt = now,
            isFavorite = existingManga?.isFavorite ?: false,
            shelf = existingManga?.shelf.orEmpty(),
            source = MangaSource.VORATOON,
            sourceUrl = meta.sourceUrl
        )
        database.withTransaction {
            mangaDao.upsert(mangaEntity)
            if (chapterEntities.isNotEmpty()) {
                chapterDao.upsertAll(chapterEntities)
            }
        }
        storage.writeMangaMeta(
            OfflineMangaMetaJson(
                mangaId = mangaEntity.mangaId,
                title = mangaEntity.title,
                description = mangaEntity.description,
                coverPortraitUrl = mangaEntity.coverPortraitUrl,
                coverImageUrl = mangaEntity.coverImageUrl,
                status = mangaEntity.status,
                userRate = mangaEntity.userRate,
                source = mangaEntity.source,
                sourceUrl = mangaEntity.sourceUrl,
                isFavorite = mangaEntity.isFavorite,
                shelf = mangaEntity.shelf,
                updatedAt = now
            )
        )
        storage.writeChaptersJson(
            mangaId,
            chapterEntities.map {
                OfflineChapterListItemJson(
                    chapterId = it.chapterId,
                    index = it.sortIndex,
                    folderName = it.folderName,
                    chapterNumber = it.chapterNumber,
                    title = it.title,
                    releaseDate = it.releaseDate,
                    prevChapterId = it.prevChapterId,
                    nextChapterId = it.nextChapterId
                )
            }
        )
        if (writeLibraryIndex) refreshLibraryIndex()
        return SeriesSyncResult(manga = mangaEntity, newChapters = newlyAddedChapters)
    }

    suspend fun checkAllLibraryUpdates(
        autoDownload: Boolean,
        hasInternet: () -> Boolean = { true },
        onProgress: (checked: Int, total: Int, foundNewChapters: Int) -> Unit
    ): LibraryUpdateCheckSummary = withContext(Dispatchers.IO) {
        val all = mangaDao.getAllMangaOnce()
        if (all.isEmpty() || !hasInternet()) {
            return@withContext LibraryUpdateCheckSummary(
                checkedSeries = 0,
                failedSeries = if (all.isNotEmpty() && !hasInternet()) all.size else 0,
                updatedSeriesTitles = emptyList(),
                queuedNewChapters = emptyList(),
                totalNewChapters = 0,
                lastErrorSample = if (!hasInternet()) "Tidak ada koneksi internet." else null
            )
        }

        val ordered = all.sortedWith(
            compareByDescending<MangaEntity> { it.status == 1 }
                .thenByDescending { it.lastReadAt }
        )
        val semaphore = Semaphore(3)
        val checkedCount = AtomicInteger(0)
        val failedCount = AtomicInteger(0)
        val newChaptersTotal = AtomicInteger(0)
        val updatedTitles = ConcurrentLinkedQueue<String>()
        val queuedPairs = ConcurrentLinkedQueue<Pair<MangaEntity, List<ChapterEntity>>>()
        val errorsBySource = ConcurrentHashMap<String, AtomicInteger>()
        val errorSamples = ConcurrentLinkedQueue<String>()
        val abortOffline = java.util.concurrent.atomic.AtomicBoolean(false)

        coroutineScope {
            ordered.map { manga ->
                async(Dispatchers.IO) {
                    semaphore.withPermit {
                        if (abortOffline.get() || !hasInternet()) {
                            abortOffline.set(true)
                            return@withPermit
                        }
                        val res = try {
                            Result.success(dispatchSyncByMangaId(manga.mangaId, writeLibraryIndex = false))
                        } catch (ce: kotlinx.coroutines.CancellationException) {
                            throw ce
                        } catch (t: Throwable) {
                            Result.failure(t)
                        }
                        val done = checkedCount.incrementAndGet()
                        res.onSuccess { sync ->
                            if (sync.newChapters.isNotEmpty()) {
                                updatedTitles.add(sync.manga.title)
                                newChaptersTotal.addAndGet(sync.newChapters.size)
                                if (autoDownload) {
                                    enqueueDownloads(sync.manga, sync.newChapters)
                                    queuedPairs.add(sync.manga to sync.newChapters)
                                }
                            }
                        }.onFailure { err ->
                            failedCount.incrementAndGet()
                            val isOfflineErr = err is java.net.UnknownHostException ||
                                err is java.net.ConnectException ||
                                err is java.net.NoRouteToHostException ||
                                !hasInternet()
                            if (isOfflineErr) {
                                abortOffline.set(true)
                            }
                            val src = MangaSource.resolveSource(manga.mangaId) ?: manga.source
                            errorsBySource.computeIfAbsent(src) { AtomicInteger(0) }.incrementAndGet()
                            if (errorSamples.size < 3) {
                                errorSamples.add(
                                    if (isOfflineErr) {
                                        "Tidak ada koneksi internet"
                                    } else {
                                        "${MangaSource.label(src)}: ${err.message ?: "error"}"
                                    }
                                )
                            }
                        }
                        onProgress(done, ordered.size, newChaptersTotal.get())
                    }
                }
            }.awaitAll()
        }

        if (checkedCount.get() > failedCount.get()) {
            refreshLibraryIndex()
        }
        LibraryUpdateCheckSummary(
            checkedSeries = checkedCount.get(),
            failedSeries = failedCount.get(),
            updatedSeriesTitles = updatedTitles.toList(),
            queuedNewChapters = queuedPairs.toList(),
            totalNewChapters = newChaptersTotal.get(),
            errorsBySource = errorsBySource.mapValues { it.value.get() },
            lastErrorSample = errorSamples.firstOrNull()
        )
    }

    private suspend fun syncSeriesWithDiff(
        mangaId: String,
        writeLibraryIndex: Boolean
    ): SeriesSyncResult {
        val nsMangaId = MangaSource.shinigamiMangaId(mangaId)
        val rawMangaId = MangaSource.parseShinigamiUuid(mangaId)
        val detail = api.getMangaDetail(rawMangaId)
        val remoteChapters = api.getAllChapters(rawMangaId)
        val existingManga = mangaDao.getMangaOnce(nsMangaId)
        val existingChapters = chapterDao.getChaptersOnce(nsMangaId).associateBy { it.chapterId }
        val hadExistingChapters = existingChapters.isNotEmpty()
        if (remoteChapters.isEmpty() && hadExistingChapters) {
            throw IOException("Upstream Shinigami mengembalikan 0 chapter; data lokal dipertahankan.")
        }

        val coverUrl = detail.coverPortraitUrl?.takeIf { it.isNotBlank() }
            ?: detail.coverImageUrl.orEmpty()
        val localCover = storage.coverFile(nsMangaId)
        if (coverUrl.isNotBlank() && (!localCover.exists() || !com.example.util.ImageValidator.isValidImageFile(localCover))) {
            runCatching {
                val bytes = api.downloadBytes(coverUrl, mangaIdHint = rawMangaId)
                if (bytes.isNotEmpty()) {
                    AtomicFileWriter.atomicWriteBytes(localCover, bytes, jobTag = "cover")
                }
            }
        }

        val now = System.currentTimeMillis()
        val newlyAddedChapters = mutableListOf<ChapterEntity>()
        val chapterEntities = remoteChapters.mapIndexed { idx, dto ->
            val nsChapterId = MangaSource.shinigamiChapterId(dto.chapterId)
            val prev = existingChapters[nsChapterId]
            val sortIndex = idx + 1
            val folderName = prev?.folderName ?: storage.formatChapterFolderName(sortIndex, nsChapterId)
            val prevId = remoteChapters.getOrNull(idx - 1)?.chapterId?.let { MangaSource.shinigamiChapterId(it) }
            val nextId = remoteChapters.getOrNull(idx + 1)?.chapterId?.let { MangaSource.shinigamiChapterId(it) }

            val stats = resolveChapterSyncStats(nsMangaId, folderName, prev)
            val validCount = stats.validCount
            val expectedPages = stats.expectedPages
            val failedCount = stats.failedCount
            val diskBytes = stats.diskBytes
            val isDownloaded = stats.isDownloaded

            val entity = ChapterEntity(
                chapterId = nsChapterId,
                mangaId = nsMangaId,
                sortIndex = sortIndex,
                folderName = folderName,
                chapterNumber = OrderingUtils.resolveChapterNumber(dto.chapterNumber, dto.chapterTitle),
                title = dto.chapterTitle.orEmpty(),
                releaseDate = dto.releaseDate.orEmpty(),
                prevChapterId = prevId,
                nextChapterId = nextId,
                totalPages = expectedPages,
                downloadedPages = validCount,
                failedPages = failedCount,
                isDownloaded = isDownloaded,
                isRead = prev?.isRead ?: false,
                lastReadPage = prev?.lastReadPage ?: 0,
                lastReadScrollOffset = prev?.lastReadScrollOffset ?: 0,
                lastReadPercent = prev?.lastReadPercent ?: 0f,
                lastReadAt = prev?.lastReadAt ?: 0L,
                downloadedAt = prev?.downloadedAt ?: if (isDownloaded) now else 0L,
                sizeBytes = diskBytes,
                source = MangaSource.SHINIGAMI
            )
            if (hadExistingChapters && prev == null && !isDownloaded) {
                newlyAddedChapters.add(entity)
            }
            entity
        }

        val dedupedChapters = chapterEntities.distinctBy { it.chapterId }
        val downloadedCount = dedupedChapters.count { it.isDownloaded }
        val newBadgeCount = computeNewChapterBadgeCount(
            hadExistingChapters = hadExistingChapters,
            existingChapterCount = existingChapters.size,
            previousBadgeCount = existingManga?.unreadNewChapters ?: 0,
            newlyAddedCount = newlyAddedChapters.size
        )
        val coverBytes = if (localCover.exists() && localCover.length() > 0L) localCover.length() else 0L
        val totalBytes = dedupedChapters.sumOf { it.sizeBytes } + coverBytes

        val mangaEntity = MangaEntity(
            mangaId = nsMangaId,
            title = detail.title?.takeIf { it.isNotBlank() } ?: existingManga?.title ?: throw IOException("Judul Shinigami kosong."),
            description = detail.description?.takeIf { it.isNotBlank() } ?: existingManga?.description.orEmpty(),
            coverPortraitUrl = detail.coverPortraitUrl ?: existingManga?.coverPortraitUrl.orEmpty(),
            coverImageUrl = detail.coverImageUrl ?: existingManga?.coverImageUrl.orEmpty(),
            localCoverPath = if (localCover.exists() && localCover.length() > 0L) localCover.absolutePath else "",
            status = detail.status ?: existingManga?.status ?: 1,
            userRate = detail.userRate ?: existingManga?.userRate ?: 0.0,
            totalChapters = dedupedChapters.size,
            downloadedChapters = downloadedCount,
            unreadNewChapters = newBadgeCount,
            storageBytes = totalBytes,
            lastReadChapterId = existingManga?.lastReadChapterId,
            lastReadAt = existingManga?.lastReadAt ?: 0L,
            lastDownloadedAt = existingManga?.lastDownloadedAt ?: 0L,
            updatedAt = now,
            isFavorite = existingManga?.isFavorite ?: false,
            shelf = existingManga?.shelf.orEmpty(),
            source = MangaSource.SHINIGAMI,
            sourceUrl = "https://s2.shinigami.mx/series/$rawMangaId"
        )
        database.withTransaction {
            mangaDao.upsert(mangaEntity)
            if (dedupedChapters.isNotEmpty()) {
                chapterDao.upsertAll(dedupedChapters)
            }
        }

        // Write PC-compatible offline metadata files
        storage.writeMangaMeta(
            OfflineMangaMetaJson(
                mangaId = mangaEntity.mangaId,
                title = mangaEntity.title,
                description = mangaEntity.description,
                coverPortraitUrl = mangaEntity.coverPortraitUrl,
                coverImageUrl = mangaEntity.coverImageUrl,
                status = mangaEntity.status,
                userRate = mangaEntity.userRate,
                source = mangaEntity.source,
                sourceUrl = mangaEntity.sourceUrl,
                isFavorite = mangaEntity.isFavorite,
                shelf = mangaEntity.shelf,
                updatedAt = now
            )
        )
        storage.writeChaptersJson(
            nsMangaId,
            dedupedChapters.map {
                OfflineChapterListItemJson(
                    chapterId = it.chapterId,
                    index = it.sortIndex,
                    folderName = it.folderName,
                    chapterNumber = it.chapterNumber,
                    title = it.title,
                    releaseDate = it.releaseDate,
                    prevChapterId = it.prevChapterId,
                    nextChapterId = it.nextChapterId
                )
            }
        )
        if (writeLibraryIndex) {
            refreshLibraryIndex()
        }
        return SeriesSyncResult(manga = mangaEntity, newChapters = newlyAddedChapters)
    }

    suspend fun enqueueDownloads(manga: MangaEntity, chapters: List<ChapterEntity>) = withContext(Dispatchers.IO) {
        if (chapters.isEmpty()) return@withContext
        database.withTransaction {
            if (mangaDao.getMangaOnce(manga.mangaId) == null) {
                mangaDao.upsert(manga)
            }
            val existingById = downloadTaskDao.getAllOnce().associateBy { it.chapterId }
            val activeStatuses = setOf(
                DownloadStatus.QUEUED.name,
                DownloadStatus.FETCHING_META.name,
                DownloadStatus.DOWNLOADING.name
            )
            val now = System.currentTimeMillis()
            val tasks = chapters
                .distinctBy { it.chapterId }
                .filter { ch -> existingById[ch.chapterId]?.status !in activeStatuses }
                .mapIndexed { idx, ch ->
                    val existing = existingById[ch.chapterId]
                    DownloadTaskEntity(
                        chapterId = ch.chapterId,
                        mangaId = manga.mangaId,
                        mangaTitle = manga.title,
                        chapterNumber = ch.chapterNumber,
                        chapterTitle = ch.title,
                        folderName = ch.folderName,
                        status = DownloadStatus.QUEUED.name,
                        completedPages = maxOf(ch.downloadedPages, existing?.completedPages ?: 0),
                        totalPages = maxOf(ch.totalPages, existing?.totalPages ?: 0),
                        failedPages = 0,
                        bytesDownloaded = maxOf(ch.sizeBytes, existing?.bytesDownloaded ?: 0L),
                        errorMessage = null,
                        addedAt = now + idx,
                        updatedAt = now,
                        source = ch.source.ifBlank { manga.source }
                    )
                }
            if (tasks.isNotEmpty()) {
                downloadTaskDao.upsertAll(tasks)
            }
        }
    }

    suspend fun updateReadingProgress(
        mangaId: String,
        chapterId: String,
        pageIndex: Int,
        scrollOffset: Int,
        totalPages: Int,
        percent: Float
    ) = withContext(Dispatchers.IO) {
        val clamped = percent.coerceIn(0f, 1f)
        val now = System.currentTimeMillis()
        database.withTransaction {
            val existingChapter = chapterDao.getChapterOnce(chapterId) ?: return@withTransaction
            val markRead = existingChapter.isRead || clamped >= 0.90f

            chapterDao.updateReadingProgress(
                chapterId = chapterId,
                isRead = markRead,
                page = pageIndex,
                offset = scrollOffset,
                percent = clamped,
                readAt = now
            )
            mangaDao.updateLastRead(mangaId = mangaId, chapterId = chapterId, readAt = now)

            val manga = mangaDao.getMangaOnce(mangaId)
            if (manga != null) {
                historyDao.upsert(
                    ReadingHistoryEntity(
                        chapterId = chapterId,
                        mangaId = mangaId,
                        mangaTitle = manga.title,
                        mangaCoverPath = manga.localCoverPath.ifBlank { manga.coverPortraitUrl },
                        chapterNumber = existingChapter.chapterNumber,
                        chapterTitle = existingChapter.title,
                        currentPage = pageIndex + 1,
                        totalPages = maxOf(totalPages, 1),
                        readPercent = clamped,
                        readAt = now,
                        source = existingChapter.source.ifBlank { manga.source }
                    )
                )
            }
        }
    }

    private data class ChapterSyncStats(
        val validCount: Int,
        val expectedPages: Int,
        val failedCount: Int,
        val diskBytes: Long,
        val isDownloaded: Boolean
    )

    private fun resolveChapterSyncStats(
        mangaId: String,
        folderName: String,
        prev: ChapterEntity?,
        minExpectedPages: Int = 0
    ): ChapterSyncStats {
        // Fast path: reuse verified stats for already-downloaded chapters instead of walkTopDown() + magic-byte reads
        if (prev != null &&
            prev.isDownloaded &&
            prev.sizeBytes > 0L &&
            prev.totalPages > 0 &&
            prev.totalPages >= minExpectedPages &&
            storage.chapterJsonFile(mangaId, folderName).exists()
        ) {
            return ChapterSyncStats(
                validCount = prev.downloadedPages,
                expectedPages = prev.totalPages,
                failedCount = prev.failedPages,
                diskBytes = prev.sizeBytes,
                isDownloaded = true
            )
        }
        val (chJson, manifestEntries) = storage.getManifestPagesForChapter(
            mangaId = mangaId,
            folderName = folderName,
            fastVerifyOnly = true
        )
        val validCount = manifestEntries.count { it.isValid }
        val expectedPages = maxOf(minExpectedPages, chJson?.pages?.size ?: 0, prev?.totalPages ?: 0, manifestEntries.size)
        val failedCount = if (manifestEntries.isNotEmpty() && expectedPages > 0) {
            (expectedPages - validCount).coerceAtLeast(0)
        } else {
            prev?.failedPages ?: 0
        }
        val diskBytes = if (validCount > 0) {
            storage.computeDirectorySize(storage.chapterDir(mangaId, folderName))
        } else {
            prev?.sizeBytes ?: 0L
        }
        val isDownloaded = expectedPages > 0 && validCount == expectedPages
        return ChapterSyncStats(
            validCount = validCount,
            expectedPages = expectedPages,
            failedCount = failedCount,
            diskBytes = diskBytes,
            isDownloaded = isDownloaded
        )
    }

    suspend fun setChapterRead(chapterId: String, mangaId: String, isRead: Boolean) = withContext(Dispatchers.IO) {
        chapterDao.setReadStatus(chapterId, isRead)
        recomputeMangaStats(mangaId)
    }

    suspend fun setAllChaptersRead(mangaId: String, isRead: Boolean) = withContext(Dispatchers.IO) {
        chapterDao.setAllReadStatusForManga(mangaId, isRead)
        recomputeMangaStats(mangaId)
    }

    suspend fun deleteChapterDownload(chapter: ChapterEntity) = withContext(Dispatchers.IO) {
        storage.deleteChapterFiles(chapter.mangaId, chapter.folderName)
        chapterDao.markDeleted(chapter.chapterId)
        downloadTaskDao.deleteById(chapter.chapterId)
        recomputeMangaStats(chapter.mangaId)
    }

    /**
     * Deletes all downloaded chapter folders that have been marked as Read to reclaim device storage.
     * Returns pair of (deletedCount, bytesFreed).
     */
    suspend fun deleteAllReadChapters(): Pair<Int, Long> = withContext(Dispatchers.IO) {
        val readChapters = chapterDao.getReadDownloadedChapters()
        if (readChapters.isEmpty()) return@withContext 0 to 0L
        var deleted = 0
        var freed = 0L
        val touchedManga = mutableSetOf<String>()
        for (ch in readChapters) {
            freed += ch.sizeBytes
            storage.deleteChapterFiles(ch.mangaId, ch.folderName)
            touchedManga.add(ch.mangaId)
            deleted++
        }
        database.withTransaction {
            for (ch in readChapters) {
                chapterDao.markDeleted(ch.chapterId)
                downloadTaskDao.deleteById(ch.chapterId)
            }
        }
        touchedManga.forEach { recomputeMangaStats(it) }
        refreshLibraryIndex()
        deleted to freed
    }

    suspend fun deleteReadChaptersForManga(mangaId: String): Pair<Int, Long> = withContext(Dispatchers.IO) {
        val readChapters = chapterDao.getReadDownloadedChaptersByManga(mangaId)
        if (readChapters.isEmpty()) return@withContext 0 to 0L
        var deleted = 0
        var freed = 0L
        for (ch in readChapters) {
            freed += ch.sizeBytes
            storage.deleteChapterFiles(ch.mangaId, ch.folderName)
            deleted++
        }
        database.withTransaction {
            for (ch in readChapters) {
                chapterDao.markDeleted(ch.chapterId)
                downloadTaskDao.deleteById(ch.chapterId)
            }
        }
        recomputeMangaStats(mangaId)
        refreshLibraryIndex()
        deleted to freed
    }

    suspend fun getTotalMangaStorageBytes(): Long = withContext(Dispatchers.IO) {
        mangaDao.getAllMangaOnce().sumOf { it.storageBytes }
    }

    suspend fun getReadStorageStatsByManga(): Map<String, Pair<Int, Long>> = withContext(Dispatchers.IO) {
        chapterDao.getReadDownloadedChapters()
            .groupBy { it.mangaId }
            .mapValues { (_, chapters) -> chapters.size to chapters.sumOf { it.sizeBytes } }
    }

    suspend fun getCacheAndTempBytes(context: android.content.Context): Long = withContext(Dispatchers.IO) {
        val coilDir = File(context.cacheDir, "coil_image_cache")
        val coilBytes = if (coilDir.exists()) storage.computeDirectorySize(coilDir) else 0L
        val importTmpBytes = context.cacheDir.listFiles()
            ?.filter { it.isFile && (it.name.startsWith("comic_import_") || it.name.endsWith(".tmp") || it.name.endsWith(".part")) }
            ?.sumOf { it.length() } ?: 0L
        val libraryTmpBytes = countTmpBytesRecursively(storage.rootDir)
        coilBytes + importTmpBytes + libraryTmpBytes
    }

    suspend fun clearCacheAndTemp(context: android.content.Context): Long = withContext(Dispatchers.IO) {
        val before = getCacheAndTempBytes(context)
        val coilDir = File(context.cacheDir, "coil_image_cache")
        if (coilDir.exists()) {
            runCatching { coilDir.deleteRecursively() }
        }
        context.cacheDir.listFiles()?.forEach { f ->
            if (f.isFile && (f.name.startsWith("comic_import_") || f.name.endsWith(".tmp") || f.name.endsWith(".part"))) {
                runCatching { f.delete() }
            }
        }
        deleteTmpFilesRecursively(storage.rootDir)
        before
    }

    private fun countTmpBytesRecursively(dir: File): Long {
        if (!dir.exists()) return 0L
        var total = 0L
        dir.walkTopDown().forEach { f ->
            if (f.isFile && (f.name.endsWith(".tmp") || f.name.endsWith(".part"))) total += f.length()
        }
        return total
    }

    private fun deleteTmpFilesRecursively(dir: File) {
        if (!dir.exists()) return
        dir.walkTopDown().forEach { f ->
            if (f.isFile && (f.name.endsWith(".tmp") || f.name.endsWith(".part"))) {
                runCatching { f.delete() }
            }
        }
    }

    suspend fun deleteMangaCompletely(mangaId: String) = withContext(Dispatchers.IO) {
        storage.deleteMangaFiles(mangaId)
        database.withTransaction {
            downloadTaskDao.deleteByManga(mangaId)
            historyDao.deleteByManga(mangaId)
            chapterDao.deleteByManga(mangaId)
            mangaDao.deleteById(mangaId)
        }
        refreshLibraryIndex()
    }

    suspend fun deleteMangaBatch(mangaIds: List<String>) = withContext(Dispatchers.IO) {
        if (mangaIds.isEmpty()) return@withContext
        mangaIds.forEach { id -> storage.deleteMangaFiles(id) }
        database.withTransaction {
            mangaIds.forEach { id ->
                downloadTaskDao.deleteByManga(id)
                historyDao.deleteByManga(id)
                chapterDao.deleteByManga(id)
                mangaDao.deleteById(id)
            }
        }
        refreshLibraryIndex()
    }

    suspend fun setFavorite(mangaId: String, isFavorite: Boolean) = withContext(Dispatchers.IO) {
        mangaDao.setFavorite(mangaId, isFavorite)
    }

    suspend fun setFavoriteBatch(mangaIds: List<String>, isFavorite: Boolean) = withContext(Dispatchers.IO) {
        if (mangaIds.isEmpty()) return@withContext
        mangaDao.setFavoriteBatch(mangaIds, isFavorite)
    }

    suspend fun setShelf(mangaId: String, shelf: String) = withContext(Dispatchers.IO) {
        mangaDao.setShelf(mangaId, shelf.trim())
    }

    suspend fun setShelfBatch(mangaIds: List<String>, shelf: String) = withContext(Dispatchers.IO) {
        if (mangaIds.isEmpty()) return@withContext
        mangaDao.setShelfBatch(mangaIds, shelf.trim())
    }

    suspend fun clearShelfKeepManga(shelfName: String) = withContext(Dispatchers.IO) {
        mangaDao.clearShelfByName(shelfName)
    }

    suspend fun deleteShelfWithManga(shelfName: String): Int = withContext(Dispatchers.IO) {
        val items = mangaDao.getByShelf(shelfName)
        items.forEach { m -> storage.deleteMangaFiles(m.mangaId) }
        database.withTransaction {
            items.forEach { m ->
                downloadTaskDao.deleteByManga(m.mangaId)
                historyDao.deleteByManga(m.mangaId)
                chapterDao.deleteByManga(m.mangaId)
                mangaDao.deleteById(m.mangaId)
            }
        }
        if (items.isNotEmpty()) refreshLibraryIndex()
        items.size
    }

    suspend fun deleteHistoryItem(chapterId: String) = withContext(Dispatchers.IO) {
        historyDao.deleteByChapter(chapterId)
    }

    suspend fun clearHistory() = withContext(Dispatchers.IO) {
        historyDao.clearAll()
    }

    suspend fun recomputeMangaStats(mangaId: String) = withContext(Dispatchers.IO) {
        val manga = mangaDao.getMangaOnce(mangaId) ?: return@withContext
        val chapters = chapterDao.getChaptersOnce(mangaId)
        val downloadedCount = chapters.count { it.isDownloaded }
        val newBadge = if (chapters.isEmpty() || chapters.all { it.isRead }) 0 else manga.unreadNewChapters
        val lastDl = chapters.maxOfOrNull { it.downloadedAt } ?: manga.lastDownloadedAt
        val coverBytes = manga.localCoverPath
            .takeIf { it.isNotBlank() }
            ?.let { path -> File(path).takeIf { it.exists() }?.length() ?: 0L }
            ?: 0L
        val bytes = chapters.sumOf { it.sizeBytes } + coverBytes
        mangaDao.updateStats(
            mangaId = mangaId,
            downloaded = downloadedCount,
            unread = newBadge,
            bytes = bytes,
            lastDownloadedAt = lastDl
        )
    }

    companion object {
        /**
         * Computes the "Baru" badge count by diffing against cached DB chapters.
         * - Initial add (`!hadExistingChapters`) always shows 0.
         * - Stale legacy badges that counted every unread chapter (e.g. 100/100) self-heal to 0
         *   when no new chapters are actually discovered.
         */
        internal fun computeNewChapterBadgeCount(
            hadExistingChapters: Boolean,
            existingChapterCount: Int,
            previousBadgeCount: Int,
            newlyAddedCount: Int
        ): Int {
            if (!hadExistingChapters) return 0
            val sanitizedPrev = if (
                newlyAddedCount == 0 &&
                existingChapterCount >= 3 &&
                previousBadgeCount >= existingChapterCount
            ) {
                0
            } else {
                previousBadgeCount.coerceAtLeast(0)
            }
            return sanitizedPrev + newlyAddedCount.coerceAtLeast(0)
        }
    }

    suspend fun refreshLibraryIndex() = withContext(Dispatchers.IO) {
        runCatching {
            storage.writeLibraryIndex(mangaDao.getAllMangaOnce())
        }
    }

    suspend fun importSafLibrary(treeUri: Uri, onProgress: (String) -> Unit): Result<Int> =
        withContext(Dispatchers.IO) {
            runCatching {
                val imported = storage.importFromSafTree(treeUri, onProgress)
                val now = System.currentTimeMillis()
                for (item in imported) {
                    val rawMangaId = item.meta.mangaId
                    val existingManga = mangaDao.getMangaOnce(rawMangaId)
                    val resolvedSource = item.meta.source.takeIf { it.isNotBlank() }
                        ?: existingManga?.source?.takeIf { it.isNotBlank() }
                        ?: MangaSource.inferSourceFromId(rawMangaId)
                        ?: MangaSource.SHINIGAMI
                    val resolvedSourceUrl = item.meta.sourceUrl.takeIf { it.isNotBlank() }
                        ?: existingManga?.sourceUrl.orEmpty()
                    val resolvedIsFavorite = if (item.meta.isFavorite) true else (existingManga?.isFavorite ?: false)
                    val resolvedShelf = item.meta.shelf.takeIf { it.isNotBlank() } ?: existingManga?.shelf.orEmpty()

                    val mangaId = rawMangaId
                    val existingChapters = chapterDao.getChaptersOnce(mangaId).associateBy { it.chapterId }
                    val sortedChapters = item.chapters
                        .distinctBy { it.chapterId }
                        .sortedWith(
                            compareBy<OfflineChapterListItemJson> {
                                OrderingUtils.resolveChapterNumber(it.chapterNumber, it.title)
                            }
                                .thenBy { if (it.index > 0) it.index else Int.MAX_VALUE }
                                .thenBy(NaturalOrderComparator) { it.title }
                                .thenBy { it.chapterId }
                        )
                    val chapterEntities = sortedChapters.mapIndexed { idx, ch ->
                        val (json, manifestEntries) = storage.getManifestPagesForChapter(mangaId, ch.folderName)
                        val validCount = manifestEntries.count { it.isValid }
                        val expectedPages = maxOf(json?.pages?.size ?: 0, manifestEntries.size)
                        val failedCount = (expectedPages - validCount).coerceAtLeast(0)
                        val isComplete = expectedPages > 0 && validCount == expectedPages
                        val prev = existingChapters[ch.chapterId]
                        val bytes = if (validCount > 0) {
                            storage.computeDirectorySize(storage.chapterDir(mangaId, ch.folderName))
                        } else 0L
                        ChapterEntity(
                            chapterId = ch.chapterId,
                            mangaId = mangaId,
                            sortIndex = idx + 1,
                            folderName = ch.folderName,
                            chapterNumber = OrderingUtils.resolveChapterNumber(ch.chapterNumber, ch.title),
                            title = ch.title,
                            releaseDate = ch.releaseDate,
                            prevChapterId = sortedChapters.getOrNull(idx - 1)?.chapterId,
                            nextChapterId = sortedChapters.getOrNull(idx + 1)?.chapterId,
                            totalPages = expectedPages,
                            downloadedPages = validCount,
                            failedPages = failedCount,
                            isDownloaded = isComplete,
                            isRead = prev?.isRead ?: false,
                            lastReadPage = prev?.lastReadPage ?: 0,
                            lastReadScrollOffset = prev?.lastReadScrollOffset ?: 0,
                            lastReadPercent = prev?.lastReadPercent ?: 0f,
                            lastReadAt = prev?.lastReadAt ?: 0L,
                            downloadedAt = if (isComplete) now else (prev?.downloadedAt ?: 0L),
                            sizeBytes = bytes,
                            source = resolvedSource
                        )
                    }
                    val downloadedCount = chapterEntities.count { it.isDownloaded }
                    val newBadgeCount = existingManga?.unreadNewChapters ?: 0
                    val totalBytes = storage.computeDirectorySize(storage.mangaDir(mangaId))
                    val importedManga = MangaEntity(
                        mangaId = mangaId,
                        title = item.meta.title,
                        description = item.meta.description,
                        coverPortraitUrl = item.meta.coverPortraitUrl,
                        coverImageUrl = item.meta.coverImageUrl,
                        localCoverPath = item.coverFile?.absolutePath ?: existingManga?.localCoverPath.orEmpty(),
                        status = item.meta.status,
                        userRate = item.meta.userRate,
                        totalChapters = chapterEntities.size,
                        downloadedChapters = downloadedCount,
                        unreadNewChapters = newBadgeCount,
                        storageBytes = totalBytes,
                        lastReadChapterId = existingManga?.lastReadChapterId,
                        lastReadAt = existingManga?.lastReadAt ?: 0L,
                        lastDownloadedAt = now,
                        updatedAt = now,
                        isFavorite = resolvedIsFavorite,
                        shelf = resolvedShelf,
                        source = resolvedSource,
                        sourceUrl = resolvedSourceUrl
                    )
                    database.withTransaction {
                        mangaDao.upsert(importedManga)
                        if (chapterEntities.isNotEmpty()) {
                            chapterDao.upsertAll(chapterEntities)
                        }
                    }
                }
                refreshLibraryIndex()
                imported.size
            }
        }
}
