package com.example.data.local

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "manga",
    indices = [
        Index(value = ["lastReadAt"]),
        Index(value = ["updatedAt"]),
        Index(value = ["shelf"])
    ]
)
data class MangaEntity(
    @PrimaryKey val mangaId: String,
    val title: String,
    val description: String = "",
    val coverPortraitUrl: String = "",
    val coverImageUrl: String = "",
    val localCoverPath: String = "",
    val status: Int = 1, // 1 = Ongoing, lainnya = Selesai
    val userRate: Double = 0.0,
    val totalChapters: Int = 0,
    val downloadedChapters: Int = 0,
    val unreadNewChapters: Int = 0,
    val storageBytes: Long = 0L,
    val lastReadChapterId: String? = null,
    val lastReadAt: Long = 0L,
    val lastDownloadedAt: Long = 0L,
    val updatedAt: Long = System.currentTimeMillis(),
    val isFavorite: Boolean = false,
    val shelf: String = "",
    val source: String = "shinigami",
    val sourceUrl: String = ""
)

@Entity(
    tableName = "chapters",
    primaryKeys = ["source", "chapterId"],
    foreignKeys = [
        ForeignKey(
            entity = MangaEntity::class,
            parentColumns = ["mangaId"],
            childColumns = ["mangaId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["mangaId"]),
        Index(value = ["mangaId", "chapterNumber"]),
        Index(value = ["mangaId", "isDownloaded"]),
        Index(value = ["isRead", "isDownloaded"])
    ]
)
data class ChapterEntity(
    val chapterId: String,
    val mangaId: String,
    val sortIndex: Int, // 1-based ascending index for {NNNN}_{chapterId}
    val folderName: String,
    val chapterNumber: Double,
    val title: String = "",
    val releaseDate: String = "",
    val prevChapterId: String? = null,
    val nextChapterId: String? = null,
    val totalPages: Int = 0,
    val downloadedPages: Int = 0,
    val failedPages: Int = 0,
    val isDownloaded: Boolean = false,
    val isRead: Boolean = false,
    val lastReadPage: Int = 0,
    val lastReadScrollOffset: Int = 0,
    val lastReadPercent: Float = 0f,
    val lastReadAt: Long = 0L,
    val downloadedAt: Long = 0L,
    val sizeBytes: Long = 0L,
    val source: String = "shinigami"
)

@Entity(
    tableName = "reading_history",
    primaryKeys = ["source", "chapterId"],
    foreignKeys = [
        ForeignKey(
            entity = MangaEntity::class,
            parentColumns = ["mangaId"],
            childColumns = ["mangaId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["mangaId"]),
        Index(value = ["readAt"])
    ]
)
data class ReadingHistoryEntity(
    val chapterId: String,
    val mangaId: String,
    val mangaTitle: String,
    val mangaCoverPath: String,
    val chapterNumber: Double,
    val chapterTitle: String,
    val currentPage: Int,
    val totalPages: Int,
    val readPercent: Float,
    val readAt: Long = System.currentTimeMillis(),
    val source: String = "shinigami"
)

enum class DownloadStatus {
    QUEUED,
    FETCHING_META,
    DOWNLOADING,
    PAUSED,
    COMPLETED,
    INCOMPLETE,
    PARTIAL_FAILED,
    FAILED,
    CANCELLED
}

@Entity(
    tableName = "download_tasks",
    primaryKeys = ["source", "chapterId"],
    foreignKeys = [
        ForeignKey(
            entity = MangaEntity::class,
            parentColumns = ["mangaId"],
            childColumns = ["mangaId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["mangaId"]),
        Index(value = ["status"]),
        Index(value = ["mangaId", "status"])
    ]
)
data class DownloadTaskEntity(
    val chapterId: String,
    val mangaId: String,
    val mangaTitle: String,
    val chapterNumber: Double,
    val chapterTitle: String,
    val folderName: String,
    val status: String = DownloadStatus.QUEUED.name,
    val completedPages: Int = 0,
    val totalPages: Int = 0,
    val failedPages: Int = 0,
    val bytesDownloaded: Long = 0L,
    val errorMessage: String? = null,
    val addedAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val source: String = "shinigami"
)

@Entity(
    tableName = "local_comics",
    indices = [
        Index(value = ["sourceFileName", "sourceSizeBytes"]),
        Index(value = ["lastReadAt"]),
        Index(value = ["importedAt"])
    ]
)
data class LocalComicEntity(
    @PrimaryKey val comicId: String,
    val title: String,
    val sourceFileName: String,
    val sourceSizeBytes: Long,
    val folderPath: String,
    val coverPath: String,
    val totalPages: Int = 0,
    val extractedSizeBytes: Long = 0L,
    val isRead: Boolean = false,
    val lastReadPage: Int = 0,
    val lastReadScrollOffset: Int = 0,
    val lastReadPercent: Float = 0f,
    val lastReadAt: Long = 0L,
    val importedAt: Long = System.currentTimeMillis(),
    val isFavorite: Boolean = false,
    val shelf: String = ""
)

