package com.example

import android.content.Context
import android.database.sqlite.SQLiteConstraintException
import androidx.room.Room
import androidx.room.withTransaction
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.ChapterEntity
import com.example.data.local.DownloadStatus
import com.example.data.local.DownloadTaskEntity
import com.example.data.local.MangaEntity
import com.example.data.local.ReadingHistoryEntity
import com.example.data.local.ShinigamiDatabase
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DatabaseIntegrityTest {
    private lateinit var db: ShinigamiDatabase

    @Before
    fun setup() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, ShinigamiDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun childInsertWithoutParentManga_failsForeignKey() = runBlocking {
        val orphanChapter = ChapterEntity(
            chapterId = "sh_ch_orphan",
            mangaId = "sh_missing_parent",
            sortIndex = 1,
            folderName = "0001_sh_ch_orphan",
            chapterNumber = 1.0,
            source = "shinigami"
        )
        try {
            db.chapterDao().upsert(orphanChapter)
            fail("Expected SQLiteConstraintException for missing parent manga")
        } catch (_: SQLiteConstraintException) {
            // Expected
        }

        val orphanTask = DownloadTaskEntity(
            chapterId = "nh_ch_123",
            mangaId = "nh_123",
            mangaTitle = "Orphan",
            chapterNumber = 1.0,
            chapterTitle = "Ch 1",
            folderName = "0001_nh_ch_123",
            status = DownloadStatus.QUEUED.name,
            source = "nhentai"
        )
        try {
            db.downloadTaskDao().upsert(orphanTask)
            fail("Expected SQLiteConstraintException for orphan download task")
        } catch (_: SQLiteConstraintException) {
            // Expected
        }
    }

    @Test
    fun parentUpsert_doesNotCascadeDeleteChildren() = runBlocking {
        val manga = MangaEntity(
            mangaId = "sh_series_1",
            title = "Initial Title",
            source = "shinigami"
        )
        val chapters = listOf(
            ChapterEntity(
                chapterId = "sh_ch_2",
                mangaId = "sh_series_1",
                sortIndex = 2,
                folderName = "0002_sh_ch_2",
                chapterNumber = 2.0,
                title = "Chapter 2",
                source = "shinigami"
            ),
            ChapterEntity(
                chapterId = "sh_ch_1",
                mangaId = "sh_series_1",
                sortIndex = 1,
                folderName = "0001_sh_ch_1",
                chapterNumber = 1.0,
                title = "Chapter 1",
                source = "shinigami"
            )
        )
        val task = DownloadTaskEntity(
            chapterId = "sh_ch_1",
            mangaId = "sh_series_1",
            mangaTitle = "Initial Title",
            chapterNumber = 1.0,
            chapterTitle = "Chapter 1",
            folderName = "0001_sh_ch_1",
            source = "shinigami"
        )
        val history = ReadingHistoryEntity(
            chapterId = "sh_ch_1",
            mangaId = "sh_series_1",
            mangaTitle = "Initial Title",
            mangaCoverPath = "",
            chapterNumber = 1.0,
            chapterTitle = "Chapter 1",
            currentPage = 1,
            totalPages = 10,
            readPercent = 0.1f,
            source = "shinigami"
        )

        db.withTransaction {
            db.mangaDao().upsert(manga)
            db.chapterDao().upsertAll(chapters)
            db.downloadTaskDao().upsert(task)
            db.historyDao().upsert(history)
        }

        // Updating parent manga with @Upsert must NEVER trigger ON DELETE CASCADE
        db.mangaDao().upsert(manga.copy(title = "Updated Title", totalChapters = 2))

        val loadedManga = db.mangaDao().getMangaOnce("sh_series_1")
        assertEquals("Updated Title", loadedManga?.title)

        val loadedChapters = db.chapterDao().getChaptersOnce("sh_series_1")
        assertEquals(listOf("sh_ch_1", "sh_ch_2"), loadedChapters.map { it.chapterId })

        assertEquals(1, db.downloadTaskDao().getAllOnce().size)
        assertEquals(1, db.historyDao().observeHistory().first().size)
    }

    @Test
    fun deletingManga_cascadesAllChildTables() = runBlocking {
        val manga = MangaEntity(
            mangaId = "dd_test_slug",
            title = "Doujin Test",
            source = "doujindesu"
        )
        db.withTransaction {
            db.mangaDao().upsert(manga)
            db.chapterDao().upsert(
                ChapterEntity(
                    chapterId = "dd_ch_1",
                    mangaId = "dd_test_slug",
                    sortIndex = 1,
                    folderName = "0001_dd_ch_1",
                    chapterNumber = 1.0,
                    source = "doujindesu"
                )
            )
            db.downloadTaskDao().upsert(
                DownloadTaskEntity(
                    chapterId = "dd_ch_1",
                    mangaId = "dd_test_slug",
                    mangaTitle = "Doujin Test",
                    chapterNumber = 1.0,
                    chapterTitle = "Ch 1",
                    folderName = "0001_dd_ch_1",
                    source = "doujindesu"
                )
            )
            db.historyDao().upsert(
                ReadingHistoryEntity(
                    chapterId = "dd_ch_1",
                    mangaId = "dd_test_slug",
                    mangaTitle = "Doujin Test",
                    mangaCoverPath = "",
                    chapterNumber = 1.0,
                    chapterTitle = "Ch 1",
                    currentPage = 1,
                    totalPages = 5,
                    readPercent = 0.2f,
                    source = "doujindesu"
                )
            )
        }

        db.mangaDao().deleteById("dd_test_slug")

        assertTrue(db.chapterDao().getChaptersOnce("dd_test_slug").isEmpty())
        assertTrue(db.downloadTaskDao().getAllOnce().isEmpty())
        assertTrue(db.historyDao().observeHistory().first().isEmpty())
    }

    @Test
    fun newChapterBadge_diffAgainstCacheAndSelfHealsLegacyBug() {
        val repoClass = com.example.data.repository.MangaRepository
        // Initial add with 100 chapters must NOT show "100 Baru"
        assertEquals(0, repoClass.computeNewChapterBadgeCount(false, 0, 0, 0))
        // Reopening app with 100 cached chapters and 0 newly added stays 0
        assertEquals(0, repoClass.computeNewChapterBadgeCount(true, 100, 0, 0))
        // Legacy buggy DB value (100/100 marked "Baru") self-heals to 0 when 0 new chapters found
        assertEquals(0, repoClass.computeNewChapterBadgeCount(true, 100, 100, 0))
        // Genuine new chapter discovery increments accurately
        assertEquals(2, repoClass.computeNewChapterBadgeCount(true, 100, 0, 2))
        assertEquals(5, repoClass.computeNewChapterBadgeCount(true, 102, 2, 3))
    }

    @Test
    fun readSummariesAndClearBadge_workAccurately() = runBlocking {
        val manga = MangaEntity(
            mangaId = "sh_summary_1",
            title = "Summary Manga",
            unreadNewChapters = 4,
            source = "shinigami"
        )
        db.mangaDao().upsert(manga)
        db.chapterDao().upsertAll(
            listOf(
                ChapterEntity(
                    chapterId = "sh_sum_ch1",
                    mangaId = "sh_summary_1",
                    sortIndex = 1,
                    folderName = "0001_sh_sum_ch1",
                    chapterNumber = 1.0,
                    isRead = true,
                    lastReadPercent = 1f,
                    source = "shinigami"
                ),
                ChapterEntity(
                    chapterId = "sh_sum_ch2",
                    mangaId = "sh_summary_1",
                    sortIndex = 2,
                    folderName = "0002_sh_sum_ch2",
                    chapterNumber = 2.0,
                    isRead = false,
                    lastReadPercent = 0.4f,
                    lastReadAt = 1000L,
                    source = "shinigami"
                ),
                ChapterEntity(
                    chapterId = "sh_sum_ch3",
                    mangaId = "sh_summary_1",
                    sortIndex = 3,
                    folderName = "0003_sh_sum_ch3",
                    chapterNumber = 3.0,
                    isRead = false,
                    source = "shinigami"
                )
            )
        )

        val summary = db.chapterDao().observeReadSummaries().first().first { it.mangaId == "sh_summary_1" }
        assertEquals(3, summary.totalCount)
        assertEquals(1, summary.readCount)
        assertEquals(1, summary.inProgressCount)

        db.mangaDao().clearNewChaptersCount("sh_summary_1")
        assertEquals(0, db.mangaDao().getMangaOnce("sh_summary_1")?.unreadNewChapters)
    }
}
