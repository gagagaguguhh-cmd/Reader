package com.example.data.remote

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.UUID

data class NhentaiGalleryMeta(
    val galleryId: Int,
    val title: String,
    val titleNative: String,
    val mediaId: String,
    val coverUrl: String,
    val pages: List<ResolvedPage>,
    val sourceUrl: String
)

/**
 * Isolated nhentai v2 API client with its own circuit breaker, two-gate image downloader,
 * mutex-protected CDN server cache, and negative TTL on upstream failures.
 */
class NhentaiApiClient(
    private val okHttpClient: OkHttpClient,
    val circuitBreaker: SourceCircuitBreaker = SourceCircuitBreaker(MangaSource.NHENTAI),
    val imageDownloader: SourceImageDownloader = SourceImageDownloader(
        sourceId = MangaSource.NHENTAI,
        okHttpClient = okHttpClient,
        circuitBreaker = circuitBreaker
    )
) {
    private val serverCacheMutex = Mutex()

    @Volatile
    private var cachedServers: List<String> = emptyList()

    @Volatile
    private var cachedServersAt: Long = 0L

    @Volatile
    private var usingFallbackServers: Boolean = false

    suspend fun getImageServers(): List<String> = serverCacheMutex.withLock {
        val now = System.currentTimeMillis()
        val ttl = if (usingFallbackServers) FALLBACK_CACHE_TTL_MS else SERVER_CACHE_TTL_MS
        if (cachedServers.isNotEmpty() && now - cachedServersAt < ttl) {
            return@withLock cachedServers
        }
        val fetched = withContext(Dispatchers.IO) {
            runCatching {
                val req = Request.Builder()
                    .url("$API_BASE/cdn")
                    .header("Accept", "application/json")
                    .header("Referer", REFERER)
                    .header("User-Agent", USER_AGENT)
                    .build()
                okHttpClient.newCall(req).execute().use { res ->
                    if (!res.isSuccessful) return@use emptyList<String>()
                    val ct = res.header("Content-Type").orEmpty().lowercase()
                    if (ct.contains("text/html") || ct.contains("application/xhtml")) return@use emptyList<String>()
                    val raw = res.body?.string().orEmpty()
                    if (raw.isBlank()) return@use emptyList<String>()
                    val json = JSONObject(raw)
                    val arr = json.optJSONArray("image_servers") ?: return@use emptyList<String>()
                    buildList {
                        for (i in 0 until arr.length()) {
                            val s = arr.optString(i).trim().trimEnd('/')
                            if (s.startsWith("http://") || s.startsWith("https://")) {
                                add(s)
                            }
                        }
                    }
                }
            }.getOrDefault(emptyList())
        }

        if (fetched.isNotEmpty()) {
            cachedServers = fetched
            usingFallbackServers = false
            cachedServersAt = now
            fetched
        } else {
            cachedServers = DEFAULT_IMAGE_SERVERS
            usingFallbackServers = true
            cachedServersAt = now
            DEFAULT_IMAGE_SERVERS
        }
    }

    suspend fun downloadBytes(
        url: String,
        extraHeaders: Map<String, String> = defaultHeaders()
    ): ByteArray = imageDownloader.downloadBytes(url = url, extraHeaders = extraHeaders)

    suspend fun downloadToFile(
        url: String,
        targetFile: File,
        extraHeaders: Map<String, String> = defaultHeaders(),
        jobTag: String = UUID.randomUUID().toString()
    ): Long = imageDownloader.downloadToFile(
        url = url,
        targetFile = targetFile,
        extraHeaders = extraHeaders,
        jobTag = jobTag
    )

    suspend fun getGalleryMeta(galleryId: Int): NhentaiGalleryMeta = withContext(Dispatchers.IO) {
        circuitBreaker.checkAllowed()
        val req = Request.Builder()
            .url("$API_BASE/galleries/$galleryId")
            .header("Accept", "application/json")
            .header("Referer", REFERER)
            .header("User-Agent", USER_AGENT)
            .build()

        val body = try {
            okHttpClient.newCall(req).execute().use { res ->
                when (res.code) {
                    404 -> throw NonRetryableHttpException(404, "Galeri #$galleryId tidak ditemukan di nhentai (HTTP 404).")
                    429, 503 -> {
                        val retryAfter = RetryPolicy.parseRetryAfterMs(res.header("Retry-After"))
                        circuitBreaker.recordFailure(transient = true, retryAfterMs = retryAfter)
                        throw RateLimitHttpException(
                            res.code,
                            retryAfter,
                            "nhentai membatasi permintaan (HTTP ${res.code}). Coba lagi sebentar."
                        )
                    }
                    403 -> {
                        circuitBreaker.recordFailure(transient = true)
                        throw IOException("nhentai menolak akses (HTTP 403). Buka tab Jelajah untuk verifikasi.")
                    }
                }
                if (!res.isSuccessful) {
                    circuitBreaker.recordFailure(transient = res.code >= 500)
                    throw IOException("nhentai API mengembalikan HTTP ${res.code}.")
                }
                val ct = res.header("Content-Type").orEmpty().lowercase()
                if (ct.contains("text/html") || ct.contains("application/xhtml")) {
                    circuitBreaker.recordFailure(transient = true)
                    throw IOException("nhentai mengembalikan halaman HTML, bukan JSON.")
                }
                res.body?.string().orEmpty()
            }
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

        val trimmed = body.trim()
        if (trimmed.isEmpty() || trimmed == "{}") {
            throw IOException("Respons galeri #$galleryId dari nhentai kosong.")
        }

        val json = runCatching { JSONObject(trimmed) }.getOrElse {
            throw IOException("Respons JSON nhentai tidak valid untuk galeri #$galleryId.")
        }
        val titleObj = json.optJSONObject("title")
        val title = titleObj?.optString("english")?.takeIf { it.isNotBlank() }
            ?: titleObj?.optString("pretty")?.takeIf { it.isNotBlank() }
            ?: titleObj?.optString("japanese")?.takeIf { it.isNotBlank() }
            ?: throw IOException("Metadata nhentai #$galleryId tidak memiliki judul yang valid.")
        val titleNative = titleObj?.optString("japanese").orEmpty()
        val mediaId = json.optString("media_id").orEmpty()

        val servers = getImageServers()
        val primaryServer = servers.firstOrNull() ?: DEFAULT_IMAGE_SERVERS.first()

        val rawPages = json.optJSONArray("pages")
        data class RawNhPage(val path: String, val explicitNumber: Int?, val width: Int, val height: Int)
        val seenPaths = HashSet<String>()
        val rawEntries = mutableListOf<RawNhPage>()
        if (rawPages != null) {
            for (i in 0 until rawPages.length()) {
                val p = rawPages.optJSONObject(i) ?: continue
                val path = p.optString("path").trim().trimStart('/')
                if (path.isBlank() || !seenPaths.add(path)) continue
                val numCandidate = when {
                    p.has("number") -> p.optInt("number", -1)
                    p.has("page") -> p.optInt("page", -1)
                    else -> -1
                }.takeIf { it > 0 }
                rawEntries.add(
                    RawNhPage(
                        path = path,
                        explicitNumber = numCandidate,
                        width = p.optInt("w", 0),
                        height = p.optInt("h", 0)
                    )
                )
            }
        }
        if (rawEntries.isEmpty()) {
            throw IOException("Galeri nhentai #$galleryId tidak memiliki daftar halaman.")
        }

        val allHaveUniqueExplicitNumbers = rawEntries.all { it.explicitNumber != null } &&
            rawEntries.map { it.explicitNumber }.toSet().size == rawEntries.size

        val orderedRaw = if (allHaveUniqueExplicitNumbers) {
            rawEntries.sortedBy { it.explicitNumber!! }
        } else {
            com.example.util.OrderingUtils.sortPagesBySequentialFilenameIfApplicable(
                items = rawEntries,
                nameOrUrlSelector = { it.path }
            )
        }

        val pages = orderedRaw.mapIndexed { idx, entry ->
            val ext = entry.path.substringAfterLast('.', "jpg").lowercase()
                .takeIf { it in SUPPORTED_EXTS } ?: "jpg"
            val pageNumber = idx + 1
            ResolvedPage(
                index = pageNumber,
                originalFilename = "${pageNumber}.$ext",
                url = "$primaryServer/${entry.path}",
                width = entry.width,
                height = entry.height
            )
        }

        val coverLetter = json.optJSONObject("images")
            ?.optJSONObject("cover")
            ?.optString("t")
            ?.trim()
            ?.lowercase()
            .orEmpty()
        val coverExt = COVER_TYPE_BY_LETTER[coverLetter] ?: "jpg"
        val coverUrl = if (mediaId.isNotBlank()) {
            "$primaryServer/galleries/$mediaId/cover.$coverExt"
        } else {
            pages.firstOrNull()?.url.orEmpty()
        }

        circuitBreaker.recordSuccess()
        NhentaiGalleryMeta(
            galleryId = galleryId,
            title = title,
            titleNative = titleNative,
            mediaId = mediaId,
            coverUrl = coverUrl,
            pages = pages,
            sourceUrl = "https://nhentai.net/g/$galleryId/"
        )
    }

    suspend fun getGalleryAsChapterDetail(galleryId: Int): ResolvedChapterDetail {
        val meta = getGalleryMeta(galleryId)
        return ResolvedChapterDetail(
            chapterId = MangaSource.nhentaiChapterId(galleryId),
            mangaId = MangaSource.nhentaiMangaId(galleryId),
            title = meta.title,
            chapterNumber = 1.0,
            prevChapterId = null,
            nextChapterId = null,
            pages = meta.pages
        )
    }

    /**
     * Rotates the CDN host when retrying a failed nhentai page URL.
     */
    suspend fun rotatePageUrl(originalUrl: String, attemptIndex: Int): String {
        val servers = getImageServers()
        if (servers.size <= 1) return originalUrl
        val path = originalUrl.substringAfter("://", "").substringAfter("/", "")
        if (path.isBlank()) return originalUrl
        val server = servers[attemptIndex % servers.size]
        return "$server/$path"
    }

    companion object {
        const val API_BASE = "https://nhentai.net/api/v2"
        const val REFERER = "https://nhentai.net/"
        const val USER_AGENT = "LocalNHentaiDownloader/1.0 (personal offline reader)"
        private const val SERVER_CACHE_TTL_MS = 60L * 60L * 1000L
        private const val FALLBACK_CACHE_TTL_MS = 60L * 1000L

        val DEFAULT_IMAGE_SERVERS = listOf(
            "https://i1.nhentai.net",
            "https://i2.nhentai.net",
            "https://i3.nhentai.net",
            "https://i4.nhentai.net"
        )

        private val SUPPORTED_EXTS = setOf("jpg", "jpeg", "png", "webp", "gif", "avif")

        private val COVER_TYPE_BY_LETTER = mapOf(
            "j" to "jpg",
            "p" to "png",
            "g" to "gif",
            "w" to "webp",
            "a" to "avif"
        )

        fun defaultHeaders(): Map<String, String> = mapOf(
            "Referer" to REFERER,
            "User-Agent" to USER_AGENT
        )
    }
}
