package com.example.data.remote

import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass

@JsonClass(generateAdapter = true)
data class MangaDetailResponse(
    val retcode: Int? = null,
    val message: String? = null,
    val data: MangaDetailDto? = null
)

@JsonClass(generateAdapter = true)
data class MangaDetailDto(
    @Json(name = "manga_id") val mangaId: String? = null,
    val title: String? = null,
    val description: String? = null,
    @Json(name = "cover_portrait_url") val coverPortraitUrl: String? = null,
    @Json(name = "cover_image_url") val coverImageUrl: String? = null,
    val status: Int? = null,
    @Json(name = "user_rate") val userRate: Double? = null
)

@JsonClass(generateAdapter = true)
data class ChapterListResponse(
    val retcode: Int? = null,
    val message: String? = null,
    val data: List<ChapterSummaryDto> = emptyList(),
    val meta: ChapterListMetaDto? = null
)

@JsonClass(generateAdapter = true)
data class ChapterListMetaDto(
    @Json(name = "has_next") val hasNext: Boolean = false,
    @Json(name = "next_cursor") val nextCursor: String? = null
)

@JsonClass(generateAdapter = true)
data class ChapterSummaryDto(
    @Json(name = "chapter_id") val chapterId: String,
    @Json(name = "manga_id") val mangaId: String? = null,
    @Json(name = "chapter_title") val chapterTitle: String? = null,
    @Json(name = "chapter_number") val chapterNumber: Double = 0.0,
    @Json(name = "release_date") val releaseDate: String? = null,
    @Json(name = "thumbnail_image_url") val thumbnailImageUrl: String? = null
)

@JsonClass(generateAdapter = true)
data class ChapterDetailResponse(
    val retcode: Int? = null,
    val message: String? = null,
    val data: ChapterDetailDto? = null
)

@JsonClass(generateAdapter = true)
data class ChapterDetailDto(
    @Json(name = "chapter_id") val chapterId: String? = null,
    @Json(name = "manga_id") val mangaId: String? = null,
    @Json(name = "chapter_title") val chapterTitle: String? = null,
    @Json(name = "chapter_number") val chapterNumber: Double? = null,
    @Json(name = "base_url") val baseUrl: String? = null,
    @Json(name = "prev_chapter_id") val prevChapterId: String? = null,
    @Json(name = "next_chapter_id") val nextChapterId: String? = null,
    val chapter: ChapterPagesDto? = null
)

@JsonClass(generateAdapter = true)
data class ChapterPagesDto(
    val path: String? = null,
    val data: List<String> = emptyList(),
    val dims: List<List<Int>>? = null
)

// ==================== PC-COMPATIBLE OFFLINE JSON SCHEMAS ====================

@JsonClass(generateAdapter = true)
data class OfflineLibraryJson(
    val updatedAt: Long = System.currentTimeMillis(),
    val items: List<OfflineLibraryItem> = emptyList()
)

@JsonClass(generateAdapter = true)
data class OfflineLibraryItem(
    val mangaId: String,
    val title: String,
    val status: Int,
    val userRate: Double,
    val coverFile: String = "cover_portrait.jpg",
    val totalChapters: Int = 0,
    val downloadedChapters: Int = 0,
    val updatedAt: Long = System.currentTimeMillis()
)

@JsonClass(generateAdapter = true)
data class OfflineMangaMetaJson(
    val mangaId: String,
    val title: String,
    val description: String = "",
    val coverPortraitUrl: String = "",
    val coverImageUrl: String = "",
    val status: Int = 1,
    val userRate: Double = 0.0,
    val source: String = "",
    val sourceUrl: String = "",
    val isFavorite: Boolean = false,
    val shelf: String = "",
    val updatedAt: Long = System.currentTimeMillis()
)

@JsonClass(generateAdapter = true)
data class OfflineChapterListItemJson(
    val chapterId: String,
    val index: Int,
    val folderName: String,
    val chapterNumber: Double,
    val title: String = "",
    val releaseDate: String = "",
    val prevChapterId: String? = null,
    val nextChapterId: String? = null
)

@JsonClass(generateAdapter = true)
data class OfflineChapterJson(
    val mangaId: String = "",
    val chapterId: String = "",
    val chapterNumber: Double = 0.0,
    val title: String = "",
    val prevChapterId: String? = null,
    val nextChapterId: String? = null,
    val pages: List<OfflinePageJson> = emptyList()
)

@JsonClass(generateAdapter = true)
data class OfflinePageJson(
    val i: Int,
    val file: String,
    val src: String,
    val w: Int = 0,
    val h: Int = 0,
    val prevChapterId: String? = null,
    val nextChapterId: String? = null
)

@JsonClass(generateAdapter = true)
data class FailuresJson(
    val mangaId: String,
    val chapterId: String,
    val folderName: String,
    val failedPages: List<FailedPageEntry> = emptyList(),
    val updatedAt: Long = System.currentTimeMillis()
)

@JsonClass(generateAdapter = true)
data class FailedPageEntry(
    val i: Int,
    val file: String,
    val src: String,
    val w: Int = 0,
    val h: Int = 0,
    val error: String = ""
)
