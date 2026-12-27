package com.example.data.remote

import com.squareup.moshi.Moshi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.net.URLEncoder

class NonRetryableHttpException(val code: Int, message: String) : IOException(message)

data class ResolvedPage(
    val index: Int,
    val originalFilename: String,
    val url: String,
    val width: Int,
    val height: Int
)

data class ResolvedChapterDetail(
    val chapterId: String,
    val mangaId: String?,
    val title: String,
    val chapterNumber: Double?,
    val prevChapterId: String?,
    val nextChapterId: String?,
    val pages: List<ResolvedPage>
)

class ShinigamiApiClient(
    val okHttpClient: OkHttpClient,
    private val moshi: Moshi,
    private val cloudflareSessionManager: CloudflareSessionManager,
    val circuitBreaker: SourceCircuitBreaker = SourceCircuitBreaker(MangaSource.SHINIGAMI),
    val imageDownloader: SourceImageDownloader = SourceImageDownloader(
        sourceId = MangaSource.SHINIGAMI,
        okHttpClient = okHttpClient,
        circuitBreaker = circuitBreaker,
        cloudflareSessionManager = cloudflareSessionManager
    )
) {
    private val mangaDetailAdapter = moshi.adapter(MangaDetailResponse::class.java)
    private val chapterListAdapter = moshi.adapter(ChapterListResponse::class.java)
    private val chapterDetailAdapter = moshi.adapter(ChapterDetailResponse::class.java)

    suspend fun getMangaDetail(mangaId: String): MangaDetailDto {
        val rawId = MangaSource.parseShinigamiUuid(mangaId)
        val url = "$API_BASE/manga/detail/$rawId"
        val body = executeWithCloudflareRetry(url = url, mangaIdHint = rawId)
        val parsed = mangaDetailAdapter.fromJson(body)
            ?: throw IOException("Gagal mem-parsing respons detail manga.")
        if (parsed.retcode != null && parsed.retcode != 0) {
            throw IOException("Shinigami mengembalikan retcode=${parsed.retcode}: ${parsed.message.orEmpty()}")
        }
        val dto = parsed.data ?: throw IOException(parsed.message ?: "Data manga tidak ditemukan.")
        if (dto.title.isNullOrBlank()) {
            throw IOException("Respons detail manga tidak valid (judul kosong).")
        }
        return dto
    }

    /**
     * Fetches ALL chapters with cursor pagination, deduplicates by chapter_id,
     * and sorts ascending by chapter_number.
     */
    suspend fun getAllChapters(mangaId: String): List<ChapterSummaryDto> {
        val rawId = MangaSource.parseShinigamiUuid(mangaId)
        val collected = LinkedHashMap<String, ChapterSummaryDto>()
        var url = "$API_BASE/chapter/$rawId/list?sort_by=chapter_number&sort_order=desc&limit=2000"
        var guardPages = 0

        while (guardPages < 50) {
            guardPages++
            val body = executeWithCloudflareRetry(url = url, mangaIdHint = rawId)
            val parsed = chapterListAdapter.fromJson(body)
                ?: throw IOException("Gagal mem-parsing daftar chapter.")
            if (parsed.retcode != null && parsed.retcode != 0) {
                throw IOException("Shinigami daftar chapter gagal (retcode=${parsed.retcode}): ${parsed.message.orEmpty()}")
            }

            for (item in parsed.data) {
                collected[item.chapterId] = item
            }

            val meta = parsed.meta
            val nextCursor = meta?.nextCursor
            if (meta?.hasNext == true && !nextCursor.isNullOrBlank()) {
                val encodedCursor = URLEncoder.encode(nextCursor, "UTF-8")
                url = "$API_BASE/chapter/$rawId/list?sort_by=chapter_number&sort_order=desc&limit=100&cursor=$encodedCursor"
            } else {
                break
            }
        }

        if (collected.isEmpty()) {
            throw IOException("Daftar chapter dari Shinigami kosong.")
        }

        return collected.values.sortedWith(
            compareBy<ChapterSummaryDto> {
                com.example.util.OrderingUtils.resolveChapterNumber(it.chapterNumber, it.chapterTitle)
            }.thenBy {
                it.releaseDate.orEmpty().ifBlank { "9999-99-99" }
            }.thenComparator { a, b ->
                com.example.data.local.NaturalOrderComparator.compare(a.chapterTitle.orEmpty(), b.chapterTitle.orEmpty())
            }.thenBy {
                it.chapterId
            }
        )
    }

    suspend fun getChapterDetail(chapterId: String, mangaIdHint: String? = null): ResolvedChapterDetail {
        val rawChapterId = MangaSource.parseShinigamiUuid(chapterId)
        val rawMangaHint = mangaIdHint?.let { MangaSource.parseShinigamiUuid(it) }
        val url = "$API_BASE/chapter/detail/$rawChapterId"
        val body = executeWithCloudflareRetry(url = url, mangaIdHint = rawMangaHint)
        val parsed = chapterDetailAdapter.fromJson(body)
            ?: throw IOException("Gagal mem-parsing detail chapter.")
        if (parsed.retcode != null && parsed.retcode != 0) {
            throw IOException("Shinigami detail chapter gagal (retcode=${parsed.retcode}): ${parsed.message.orEmpty()}")
        }
        val dto = parsed.data ?: throw IOException(parsed.message ?: "Data chapter tidak ditemukan.")

        val baseUrl = dto.baseUrl?.takeIf { it.isNotBlank() } ?: DEFAULT_CDN_BASE
        val normalizedBase = baseUrl.trimEnd('/')
        val rawPath = dto.chapter?.path.orEmpty()
        val normalizedPath = when {
            rawPath.isBlank() -> "/"
            rawPath.startsWith("/") && rawPath.endsWith("/") -> rawPath
            rawPath.startsWith("/") -> "$rawPath/"
            rawPath.endsWith("/") -> "/$rawPath"
            else -> "/$rawPath/"
        }

        val filenames = dto.chapter?.data.orEmpty()
        if (filenames.isEmpty()) {
            throw IOException("Detail chapter dari Shinigami tidak memiliki daftar halaman.")
        }
        val dims = dto.chapter?.dims.orEmpty()

        val pairedEntries = filenames.mapIndexed { idx, filename ->
            filename to dims.getOrNull(idx)
        }
        val orderedEntries = com.example.util.OrderingUtils.sortPagesBySequentialFilenameIfApplicable(
            items = pairedEntries,
            nameOrUrlSelector = { it.first }
        )

        val pages = orderedEntries.mapIndexed { idx, (filename, dim) ->
            val encodedName = URLEncoder.encode(filename, "UTF-8").replace("+", "%20")
            val w = dim?.getOrNull(0) ?: 0
            val h = dim?.getOrNull(1) ?: 0
            ResolvedPage(
                index = idx + 1,
                originalFilename = filename,
                url = "$normalizedBase$normalizedPath$encodedName",
                width = w,
                height = h
            )
        }

        return ResolvedChapterDetail(
            chapterId = MangaSource.shinigamiChapterId(dto.chapterId ?: rawChapterId),
            mangaId = dto.mangaId?.takeIf { it.isNotBlank() }?.let { MangaSource.shinigamiMangaId(it) },
            title = dto.chapterTitle.orEmpty(),
            chapterNumber = dto.chapterNumber,
            prevChapterId = dto.prevChapterId?.takeIf { it.isNotBlank() }?.let { MangaSource.shinigamiChapterId(it) },
            nextChapterId = dto.nextChapterId?.takeIf { it.isNotBlank() }?.let { MangaSource.shinigamiChapterId(it) },
            pages = pages
        )
    }

    suspend fun downloadBytes(
        url: String,
        mangaIdHint: String? = null,
        extraHeaders: Map<String, String> = emptyMap()
    ): ByteArray = imageDownloader.downloadBytes(
        url = url,
        extraHeaders = extraHeaders,
        mangaIdHint = mangaIdHint?.let { MangaSource.parseShinigamiUuid(it) }
    )

    suspend fun downloadToFile(
        url: String,
        targetFile: java.io.File,
        mangaIdHint: String? = null,
        extraHeaders: Map<String, String> = emptyMap(),
        jobTag: String = java.util.UUID.randomUUID().toString()
    ): Long = imageDownloader.downloadToFile(
        url = url,
        targetFile = targetFile,
        extraHeaders = extraHeaders,
        mangaIdHint = mangaIdHint?.let { MangaSource.parseShinigamiUuid(it) },
        jobTag = jobTag
    )

    private suspend fun executeWithCloudflareRetry(url: String, mangaIdHint: String?): String {
        var solvedOnce = false
        while (true) {
            circuitBreaker.checkAllowed()
            try {
                val result = withContext(Dispatchers.IO) {
                    val request = Request.Builder()
                        .url(url)
                        .header("Accept", "application/json")
                        .header(CloudflareInterceptor.HEADER_MANGA_ID_HINT, mangaIdHint.orEmpty())
                        .build()

                    okHttpClient.newCall(request).execute().use { response ->
                        val bodyString = response.body?.string().orEmpty()
                        if (!response.isSuccessful) {
                            val code = response.code
                            val retryAfter = RetryPolicy.parseRetryAfterMs(response.header("Retry-After"))
                            if (code == 429 || code == 503) {
                                circuitBreaker.recordFailure(transient = true, retryAfterMs = retryAfter)
                                throw RateLimitHttpException(code, retryAfter, "Shinigami HTTP $code")
                            }
                            if (code == 400 || code == 404 || code == 410) {
                                throw NonRetryableHttpException(code, "Permintaan API gagal (HTTP $code)")
                            }
                            circuitBreaker.recordFailure(transient = code >= 500 || code == 403)
                            throw IOException("Permintaan API gagal (HTTP $code)")
                        }
                        val contentType = response.header("Content-Type").orEmpty().lowercase()
                        if (contentType.contains("text/html") || contentType.contains("application/xhtml")) {
                            circuitBreaker.recordFailure(transient = true)
                            throw IOException("Shinigami mengembalikan HTML (kemungkinan challenge/error upstream).")
                        }
                        val trimmed = bodyString.trim()
                        if (trimmed.isEmpty() || trimmed == "{}") {
                            throw IOException("Respons API Shinigami kosong.")
                        }
                        bodyString
                    }
                }
                circuitBreaker.recordSuccess()
                return result
            } catch (cf: CloudflareChallengeException) {
                if (solvedOnce) throw cf
                val solved = cloudflareSessionManager.requestSolveAndAwait(
                    host = cf.host,
                    mangaId = cf.mangaId ?: mangaIdHint,
                    targetUrl = cf.targetUrl,
                    reason = cf.message ?: "Challenge Cloudflare terdeteksi"
                )
                if (!solved) {
                    throw IOException("Verifikasi Cloudflare dibatalkan pengguna.")
                }
                solvedOnce = true
            } catch (e: NonRetryableHttpException) {
                throw e
            } catch (e: RateLimitHttpException) {
                throw e
            } catch (e: CircuitOpenException) {
                throw e
            } catch (e: IOException) {
                circuitBreaker.recordFailure(transient = true)
                throw e
            }
        }
    }

    companion object {
        const val API_BASE = "https://api.shinigami.io/v1"
        const val DEFAULT_CDN_BASE = "https://cdn.shinigami.gg"
    }
}
