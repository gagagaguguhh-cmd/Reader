package com.example.data.remote

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.IOException
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.UUID
import kotlin.math.abs

data class DoujinChapterSummary(
    val chapterUuid: String,
    val number: Double,
    val title: String,
    val releaseDate: String = ""
)

data class DoujinMangaMeta(
    val slug: String,
    val title: String,
    val description: String,
    val coverUrl: String,
    val status: Int,
    val chapters: List<DoujinChapterSummary>,
    val sourceUrl: String
)

/**
 * Native Kotlin port of `DoujinDesuClient` from `app_2981d78e.py`, including
 * the exact time-windowed XOR response decoder (`_enc_resp_`).
 */
class DoujinDesuApiClient(
    private val okHttpClient: OkHttpClient,
    private val apiBase: String = DEFAULT_API_BASE,
    private val salt: String = DEFAULT_SALT,
    private val appSecret: String = DEFAULT_APP_SECRET,
    val circuitBreaker: SourceCircuitBreaker = SourceCircuitBreaker(MangaSource.DOUJINDESU),
    val imageDownloader: SourceImageDownloader = SourceImageDownloader(
        sourceId = MangaSource.DOUJINDESU,
        okHttpClient = okHttpClient,
        circuitBreaker = circuitBreaker
    )
) {
    private val deviceId: String =
        "dev_${UUID.randomUUID().toString().replace("-", "").take(11)}_${java.lang.Long.toHexString(System.currentTimeMillis())}"

    suspend fun downloadBytes(
        url: String,
        extraHeaders: Map<String, String> = defaultHeaders()
    ): ByteArray = imageDownloader.downloadBytes(url = url, extraHeaders = extraHeaders)

    suspend fun downloadToFile(
        url: String,
        targetFile: java.io.File,
        extraHeaders: Map<String, String> = defaultHeaders(),
        jobTag: String = UUID.randomUUID().toString()
    ): Long = imageDownloader.downloadToFile(
        url = url,
        targetFile = targetFile,
        extraHeaders = extraHeaders,
        jobTag = jobTag
    )

    suspend fun getManga(slug: String): DoujinMangaMeta = withContext(Dispatchers.IO) {
        val cleanSlug = slug.trim()
        val encodedSlug = URLEncoder.encode(cleanSlug, "UTF-8")
        val json = getDecodedJson("/api/manga/$encodedSlug")

        val title = json.optString("title").takeIf { it.isNotBlank() }
            ?: throw IOException("Metadata doujin.desu.xxx untuk '$cleanSlug' tidak memiliki judul.")
        val description = com.example.util.Formatters.cleanSynopsis(json.optString("description").orEmpty())
        val coverUrl = json.optString("cover_url").orEmpty()
        val statusText = json.optString("status").lowercase()
        val statusInt = if (statusText.contains("complet") || statusText.contains("end") || statusText.contains("tamat")) 0 else 1

        val chaptersById = LinkedHashMap<String, DoujinChapterSummary>()
        val rawChapters = json.optJSONArray("chapters")
        if (rawChapters != null) {
            for (i in 0 until rawChapters.length()) {
                val item = rawChapters.optJSONObject(i) ?: continue
                val chUuid = item.optString("id").trim()
                if (chUuid.isBlank()) continue
                val chTitle = item.optString("title").orEmpty()
                val releaseDate = item.optString("release_date")
                    .ifBlank { item.optString("published_at") }
                    .ifBlank { item.optString("created_at") }
                    .trim()
                val num = com.example.util.OrderingUtils.parseChapterNumberOrTitle(
                    raw = item.opt("chapter_number"),
                    title = chTitle,
                    fallback = (i + 1).toDouble()
                )
                chaptersById[chUuid] = DoujinChapterSummary(
                    chapterUuid = chUuid,
                    number = num,
                    title = chTitle,
                    releaseDate = releaseDate
                )
            }
        }
        if (chaptersById.isEmpty()) {
            throw IOException("Daftar chapter doujin.desu.xxx untuk '$cleanSlug' kosong.")
        }
        val chapters = chaptersById.values.sortedWith(
            compareBy<DoujinChapterSummary> { it.number }
                .thenBy { it.releaseDate.ifBlank { "9999-99-99" } }
                .thenComparator { a, b ->
                    com.example.data.local.NaturalOrderComparator.compare(a.title, b.title)
                }
                .thenBy { it.chapterUuid }
        )

        DoujinMangaMeta(
            slug = cleanSlug,
            title = title,
            description = description,
            coverUrl = coverUrl,
            status = statusInt,
            chapters = chapters,
            sourceUrl = "${apiBase.trimEnd('/')}/manga/$cleanSlug/"
        )
    }

    suspend fun getChapterDetail(chapterUuid: String): ResolvedChapterDetail = withContext(Dispatchers.IO) {
        val cleanId = MangaSource.parseDoujinChapterUuid(chapterUuid).trim()
        val encoded = URLEncoder.encode(cleanId, "UTF-8")
        val json = getDecodedJson("/api/chapters/$encoded")

        val rawUrls = json.optJSONArray("content_urls")
        val collectedUrls = mutableListOf<String>()
        if (rawUrls != null) {
            for (i in 0 until rawUrls.length()) {
                val url = rawUrls.optString(i).trim()
                if (!url.startsWith("http://") && !url.startsWith("https://")) continue
                collectedUrls.add(url)
            }
        }
        if (collectedUrls.isEmpty()) {
            throw IOException("Chapter doujin.desu.xxx ($cleanId) tidak memiliki daftar halaman.")
        }
        val orderedUrls = com.example.util.OrderingUtils.sortPagesBySequentialFilenameIfApplicable(
            items = collectedUrls,
            nameOrUrlSelector = { it }
        )
        val pages = orderedUrls.mapIndexed { idx, url ->
            val ext = url.substringBefore('?').substringAfterLast('.', "webp").lowercase()
                .takeIf { it in SUPPORTED_EXTS } ?: "webp"
            val pageNum = idx + 1
            ResolvedPage(
                index = pageNum,
                originalFilename = "$pageNum.$ext",
                url = url,
                width = 0,
                height = 0
            )
        }

        val mangaSlug = json.optString("manga_slug").trim().takeIf { it.isNotBlank() }
        val chTitle = json.optString("title").takeIf { it.isNotBlank() }
            ?: json.optString("manga_title").orEmpty()
        val chNumber = com.example.util.OrderingUtils.parseChapterNumberOrTitle(
            raw = json.opt("chapter_number"),
            title = chTitle,
            fallback = 1.0
        )

        ResolvedChapterDetail(
            chapterId = MangaSource.doujinChapterId(cleanId),
            mangaId = mangaSlug?.let { MangaSource.doujinMangaId(it) },
            title = chTitle,
            chapterNumber = chNumber,
            prevChapterId = null,
            nextChapterId = null,
            pages = pages
        )
    }

    private fun getDecodedJson(path: String): JSONObject {
        circuitBreaker.checkAllowed()
        val base = apiBase.trimEnd('/')
        val req = Request.Builder()
            .url("$base$path")
            .header("User-Agent", BROWSER_UA)
            .header("Accept", "application/json, text/plain, */*")
            .header("Referer", "$base/")
            .header("X-App-Secret", appSecret)
            .header("X-Device-ID", deviceId)
            .build()

        val body = try {
            okHttpClient.newCall(req).execute().use { res ->
                when (res.code) {
                    404 -> throw NonRetryableHttpException(404, "Data tidak ditemukan di doujin.desu.xxx (HTTP 404).")
                    429, 503 -> {
                        val retryAfter = RetryPolicy.parseRetryAfterMs(res.header("Retry-After"))
                        circuitBreaker.recordFailure(transient = true, retryAfterMs = retryAfter)
                        throw RateLimitHttpException(
                            res.code,
                            retryAfter,
                            "doujin.desu.xxx membatasi permintaan (HTTP ${res.code}). Coba lagi sebentar."
                        )
                    }
                    403 -> {
                        circuitBreaker.recordFailure(transient = true)
                        throw IOException("doujin.desu.xxx menolak permintaan (HTTP 403).")
                    }
                }
                if (!res.isSuccessful) {
                    circuitBreaker.recordFailure(transient = res.code >= 500)
                    throw IOException("doujin.desu.xxx mengembalikan HTTP ${res.code}.")
                }
                val ct = res.header("Content-Type").orEmpty().lowercase()
                if (ct.contains("text/html") || ct.contains("application/xhtml")) {
                    circuitBreaker.recordFailure(transient = true)
                    throw IOException("doujin.desu.xxx mengembalikan HTML, bukan JSON.")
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
            throw IOException("Respons doujin.desu.xxx kosong.")
        }

        val payload = runCatching { JSONObject(trimmed) }.getOrElse {
            throw IOException("Respons JSON doujin.desu.xxx tidak valid.")
        }
        val encHex = payload.optString("_enc_resp_")
        val decoded = if (encHex.isNotBlank()) {
            decryptPayload(encHex)
                ?: throw IOException("Gagal mendekripsi respons doujin.desu.xxx (window waktu berubah?).")
        } else {
            payload
        }
        if (decoded.length() == 0) {
            throw IOException("Payload doujin.desu.xxx kosong setelah dekripsi.")
        }
        if (decoded.has("error") && decoded.optString("error").isNotBlank()) {
            throw IOException(decoded.optString("error"))
        }
        circuitBreaker.recordSuccess()
        return decoded
    }

    internal fun hashKey(windowIndex: Long): String {
        val seed = "${salt}_$windowIndex"
        var r = 0
        for (ch in seed) {
            r = r * 31 + ch.code
        }
        // Handle Int.MIN_VALUE safely via Long before abs
        var s = abs(r.toLong())
        if (s == 0L) s = 123456789L
        val out = StringBuilder(32)
        repeat(32) {
            s = (s * 1664525L + 1013904223L) % 4294967296L
            val code = 33 + (s % 93).toInt()
            out.append(code.toChar())
        }
        return out.toString()
    }

    internal fun decryptPayload(hexPayload: String, nowMs: Long = System.currentTimeMillis()): JSONObject? {
        if (hexPayload.length % 2 != 0) return null
        val bytes = runCatching { hexToBytes(hexPayload) }.getOrNull() ?: return null
        val window = nowMs / WINDOW_MS
        for (delta in listOf(0L, -1L, 1L)) {
            val key = hashKey(window + delta)
            val decoded = runCatching {
                val latin = xorBytes(bytes, key)
                val uriDecoded = URLDecoder.decode(latin.replace("+", "%2B"), "UTF-8")
                JSONObject(uriDecoded)
            }.getOrNull()
            if (decoded != null) return decoded
        }
        return null
    }

    internal fun xorBytes(data: ByteArray, key: String): String {
        val out = CharArray(data.size)
        var rolling = 42
        val keyLen = key.length
        for (i in data.indices) {
            val b = data[i].toInt() and 0xFF
            val plain = b xor key[i % keyLen].code xor ((i * 13) and 0xFF) xor rolling
            out[i] = (plain and 0xFF).toChar()
            rolling = (rolling + b) and 0xFF
        }
        return String(out)
    }

    internal fun hexToBytes(hex: String): ByteArray {
        val len = hex.length
        val out = ByteArray(len / 2)
        var i = 0
        while (i < len) {
            val hi = hex[i].digitToInt(16)
            val lo = hex[i + 1].digitToInt(16)
            out[i / 2] = ((hi shl 4) + lo).toByte()
            i += 2
        }
        return out
    }


    companion object {
        const val DEFAULT_API_BASE = "https://doujin.desu.xxx"
        const val DEFAULT_SALT = "doujindesu-scrapers-cannot-read-this-super-secret-salt-2026-v2"
        const val DEFAULT_APP_SECRET = "dfdf72051dbfdc7d76889ebd31324e74"
        private const val WINDOW_MS = 3_600_000L
        const val BROWSER_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

        private val SUPPORTED_EXTS = setOf("webp", "jpg", "jpeg", "png", "gif", "avif")

        fun defaultHeaders(): Map<String, String> = mapOf(
            "Referer" to "$DEFAULT_API_BASE/",
            "User-Agent" to BROWSER_UA
        )
    }
}
