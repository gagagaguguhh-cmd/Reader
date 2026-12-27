package com.example.data.remote

import com.example.util.AppDebugLogger
import com.example.util.Formatters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.URLEncoder
import java.util.UUID

data class KomikuChapterSummary(
    val id: String,
    val number: Double,
    val numberToken: String,
    val title: String,
    val pageCount: Int,
    val isPremium: Boolean,
    val publishedAt: String
)

data class KomikuMangaMeta(
    val id: String,
    val slug: String,
    val title: String,
    val description: String,
    val coverUrl: String,
    val status: Int,
    val type: String,
    val genres: List<String>,
    val chapters: List<KomikuChapterSummary>,
    val sourceUrl: String
)

/**
 * Clean Kotlin client for komiku.to based on its SvelteKit devalue `__data.json`
 * endpoints and `/api/comics/{slug}/chapters` JSON API.
 */
class KomikuApiClient(
    private val okHttpClient: OkHttpClient,
    private val baseUrl: String = DEFAULT_BASE_URL,
    val circuitBreaker: SourceCircuitBreaker = SourceCircuitBreaker(MangaSource.KOMIKU),
    val imageDownloader: SourceImageDownloader = SourceImageDownloader(
        sourceId = MangaSource.KOMIKU,
        okHttpClient = okHttpClient,
        circuitBreaker = circuitBreaker
    )
) {
    suspend fun downloadBytes(
        url: String,
        extraHeaders: Map<String, String> = imageHeadersFor(url)
    ): ByteArray = imageDownloader.downloadBytes(url = url, extraHeaders = extraHeaders)

    suspend fun downloadToFile(
        url: String,
        targetFile: File,
        extraHeaders: Map<String, String> = imageHeadersFor(url),
        jobTag: String = UUID.randomUUID().toString()
    ): Long = imageDownloader.downloadToFile(
        url = url,
        targetFile = targetFile,
        extraHeaders = extraHeaders,
        jobTag = jobTag
    )

    suspend fun getManga(slug: String): KomikuMangaMeta = withContext(Dispatchers.IO) {
        val cleanSlug = slug.trim().trim('/').lowercase()
        val encodedSlug = URLEncoder.encode(cleanSlug, "UTF-8")

        val metaUrl = "$baseUrl/manga/$encodedSlug/__data.json?x-sveltekit-invalidated=0001"
        val metaRaw = httpGetText(metaUrl)
        val metaData = parseSvelteKitData(metaRaw)

        @Suppress("UNCHECKED_CAST")
        val comic = metaData["comic"] as? Map<String, Any?>
            ?: throw IOException("Data komik tidak ditemukan di komiku.to untuk '$cleanSlug'.")

        val id = comic["id"]?.toString().orEmpty()
        val title = comic["title"]?.toString()?.trim().takeIf { !it.isNullOrBlank() }
            ?: throw IOException("Metadata komiku.to untuk '$cleanSlug' tidak memiliki judul.")

        val rawDesc = comic["synopsis"]?.toString()
            ?: comic["description"]?.toString()
            ?: ""
        val description = Formatters.cleanSynopsis(rawDesc)

        @Suppress("UNCHECKED_CAST")
        val thumb = comic["thumbnail"] as? Map<String, Any?>
        @Suppress("UNCHECKED_CAST")
        val variants = thumb?.get("variants") as? Map<String, Any?>
        val coverUrl = variants?.values
            ?.mapNotNull { it?.toString()?.trim() }
            ?.firstOrNull { it.startsWith("http") }
            .orEmpty()

        @Suppress("UNCHECKED_CAST")
        val typeName = (comic["type"] as? Map<String, Any?>)?.get("name")?.toString().orEmpty()
        @Suppress("UNCHECKED_CAST")
        val statusName = (comic["status"] as? Map<String, Any?>)?.get("name")?.toString().orEmpty().lowercase()
        val statusInt = if (statusName.contains("complet") || statusName.contains("tamat") || statusName.contains("end")) 0 else 1

        @Suppress("UNCHECKED_CAST")
        val genres = (comic["genres"] as? List<Any?>)
            ?.mapNotNull { (it as? Map<String, Any?>)?.get("name")?.toString()?.trim() }
            ?.filter { it.isNotBlank() }
            .orEmpty()

        val chaptersUrl = "$baseUrl/api/comics/$encodedSlug/chapters"
        val chaptersRaw = httpGetText(chaptersUrl)
        val chaptersObj = JSONObject(chaptersRaw)
        val rawChapters = chaptersObj.optJSONArray("chapters") ?: JSONArray()

        val chaptersByToken = LinkedHashMap<String, KomikuChapterSummary>()
        for (i in 0 until rawChapters.length()) {
            val item = rawChapters.optJSONObject(i) ?: continue
            val chId = item.opt("id")?.toString()?.takeIf { it != "null" }.orEmpty()
            val rawNum = item.opt("number")
            val token = normalizeNumberToken(rawNum?.toString().orEmpty())
            if (token.isBlank()) continue
            val num = token.toDoubleOrNull() ?: (i + 1).toDouble()
            val isPremium = item.optBoolean("is_premium", false)
            val rawTitle = item.optString("title").takeIf { it.isNotBlank() && it != "null" }.orEmpty()
            val titleLabel = when {
                rawTitle.isNotBlank() -> rawTitle
                isPremium -> "Chapter $token (Premium)"
                else -> "Chapter $token"
            }
            val publishedAt = item.optString("published_at").takeIf { it != "null" }.orEmpty()
            val pageCount = item.optInt("page_count", 0)

            chaptersByToken[token] = KomikuChapterSummary(
                id = chId.ifBlank { token },
                number = num,
                numberToken = token,
                title = titleLabel,
                pageCount = pageCount,
                isPremium = isPremium,
                publishedAt = publishedAt
            )
        }

        val orderedChapters = chaptersByToken.values.sortedBy { it.number }

        AppDebugLogger.info(
            tag = "Komiku",
            message = "Metadata OK: $title (${orderedChapters.size} ch)",
            details = "slug=$cleanSlug | type=$typeName | status=$statusName | cover=${coverUrl.take(80)}"
        )

        KomikuMangaMeta(
            id = id,
            slug = cleanSlug,
            title = title,
            description = description,
            coverUrl = coverUrl,
            status = statusInt,
            type = typeName,
            genres = genres,
            chapters = orderedChapters,
            sourceUrl = "$baseUrl/manga/$cleanSlug"
        )
    }

    suspend fun getChapterDetail(slug: String, chapterNumber: String): ResolvedChapterDetail = withContext(Dispatchers.IO) {
        val cleanSlug = slug.trim().trim('/').lowercase()
        val token = normalizeNumberToken(chapterNumber)
        if (cleanSlug.isBlank() || token.isBlank()) {
            throw IOException("Parameter chapter komiku.to tidak valid (slug='$slug', ch='$chapterNumber').")
        }
        val encodedSlug = URLEncoder.encode(cleanSlug, "UTF-8")
        val encodedCh = URLEncoder.encode(token, "UTF-8")
        val chUrl = "$baseUrl/$encodedSlug-chapter-$encodedCh/__data.json?x-sveltekit-invalidated=0001"

        val raw = httpGetText(chUrl)
        val parsed = parseSvelteKitData(raw)

        val gated = parsed["gated"] == true
        val locked = parsed["locked"] == true

        @Suppress("UNCHECKED_CAST")
        val chObj = parsed["chapter"] as? Map<String, Any?>
        @Suppress("UNCHECKED_CAST")
        val pagesObj = parsed["pages"] as? Map<String, Any?>
        val isPremium = pagesObj?.get("is_premium") == true

        @Suppress("UNCHECKED_CAST")
        val rawPages = (pagesObj?.get("pages") as? List<Any?>).orEmpty()

        val resolvedPages = rawPages.mapIndexedNotNull { idx, entry ->
            @Suppress("UNCHECKED_CAST")
            val pageMap = entry as? Map<String, Any?> ?: return@mapIndexedNotNull null
            val src = pageMap["src"]?.toString()?.trim().orEmpty()
            if (!src.startsWith("http://") && !src.startsWith("https://")) return@mapIndexedNotNull null
            val pageNum = (pageMap["page_number"] as? Number)?.toInt() ?: (idx + 1)
            val width = (pageMap["width"] as? Number)?.toInt()?.coerceAtLeast(0) ?: 0
            val height = (pageMap["height"] as? Number)?.toInt()?.coerceAtLeast(0) ?: 0
            val fileName = fileNameFromUrl(src, pageNum)
            ResolvedPage(
                index = pageNum,
                url = src,
                originalFilename = fileName,
                width = width,
                height = height
            )
        }

        if (resolvedPages.isEmpty()) {
            val reason = when {
                isPremium -> "Chapter premium di komiku.to"
                locked -> "Chapter terkunci di komiku.to"
                gated -> "Chapter memerlukan akses khusus (gated) di komiku.to"
                else -> "Daftar halaman kosong di komiku.to (__data.json)"
            }
            AppDebugLogger.warn("Komiku", reason, "url=$chUrl")
            throw IOException(reason)
        }

        AppDebugLogger.info(
            tag = "Komiku",
            message = "Chapter $token OK: ${resolvedPages.size} gambar",
            details = "slug=$cleanSlug | chId=${chObj?.get("id")} | sample=${resolvedPages.first().url.take(90)}"
        )

        ResolvedChapterDetail(
            chapterId = MangaSource.komikuChapterId(cleanSlug, token),
            mangaId = MangaSource.komikuMangaId(cleanSlug),
            title = chObj?.get("title")?.toString()?.takeIf { it.isNotBlank() && it != "null" } ?: "Chapter $token",
            chapterNumber = token.toDoubleOrNull() ?: 0.0,
            pages = resolvedPages,
            prevChapterId = null,
            nextChapterId = null
        )
    }

    private fun httpGetText(url: String): String {
        circuitBreaker.checkAllowed()
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", DEFAULT_USER_AGENT)
            .header("Accept", "application/json, text/plain, */*")
            .header("Referer", "$baseUrl/")
            .build()
        return try {
            okHttpClient.newCall(req).execute().use { res ->
                val body = res.body?.string().orEmpty()
                if (!res.isSuccessful) {
                    val code = res.code
                    val cfMit = res.header("cf-mitigated").orEmpty()
                    AppDebugLogger.error(
                        tag = "Komiku",
                        message = "HTTP $code saat GET",
                        details = "url=$url\ncf-mitigated=${cfMit.ifBlank { "-" }}\nbody=${AppDebugLogger.compactBodySnippet(body, 220)}"
                    )
                    val retryAfter = RetryPolicy.parseRetryAfterMs(res.header("Retry-After"))
                    if (code == 400 || code == 404 || code == 410 || code == 451) {
                        throw NonRetryableHttpException(code, "komiku.to mengembalikan HTTP $code untuk URL ini.")
                    }
                    if (code == 429 || code == 503) {
                        circuitBreaker.recordFailure(transient = true, retryAfterMs = retryAfter)
                        throw RateLimitHttpException(code, retryAfter, "komiku.to HTTP $code")
                    }
                    circuitBreaker.recordFailure(transient = code >= 500 || code == 403)
                    throw IOException("komiku.to mengembalikan HTTP $code")
                }
                circuitBreaker.recordSuccess()
                body
            }
        } catch (e: NonRetryableHttpException) {
            throw e
        } catch (e: RateLimitHttpException) {
            throw e
        } catch (e: IOException) {
            circuitBreaker.recordFailure(transient = true)
            throw e
        }
    }

    private fun fileNameFromUrl(url: String, fallbackIndex: Int): String {
        val path = url.toHttpUrlOrNull()?.encodedPath.orEmpty()
        val raw = path.substringAfterLast('/').takeIf { it.contains('.') }.orEmpty()
        if (raw.isNotBlank()) return raw
        return "${fallbackIndex.toString().padStart(3, '0')}.webp"
    }

    companion object {
        const val DEFAULT_BASE_URL = "https://komiku.to"
        const val DEFAULT_USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

        fun baseHeaders(): Map<String, String> = mapOf(
            "User-Agent" to DEFAULT_USER_AGENT,
            "Accept-Language" to "id-ID,id;q=0.9,en-US;q=0.8,en;q=0.7"
        )

        /**
         * `mangaku.top` rejects unnecessary referers; `img.komiku.to` expects `https://komiku.to/`.
         */
        fun imageHeadersFor(url: String): Map<String, String> {
            val host = url.toHttpUrlOrNull()?.host?.lowercase().orEmpty()
            val headers = LinkedHashMap<String, String>(3)
            headers["User-Agent"] = DEFAULT_USER_AGENT
            headers["Accept"] = "image/avif,image/webp,image/*,*/*;q=0.8"
            if (!host.contains("mangaku.top")) {
                headers["Referer"] = "$DEFAULT_BASE_URL/"
            }
            return headers
        }

        fun normalizeNumberToken(raw: String): String {
            val clean = raw.trim()
            if (clean.isEmpty() || clean.equals("null", ignoreCase = true)) return ""
            val asDouble = clean.toDoubleOrNull() ?: return clean
            return if (asDouble % 1.0 == 0.0) {
                asDouble.toLong().toString()
            } else {
                asDouble.toBigDecimal().stripTrailingZeros().toPlainString()
            }
        }

        /**
         * Parses a SvelteKit `__data.json` response by selecting the last node with `type == "data"`
         * and resolving its devalue pointer array.
         */
        fun parseSvelteKitData(text: String): Map<String, Any?> {
            val root = JSONObject(text)
            if (root.optString("type") != "data" || !root.has("nodes")) {
                throw IOException("Format __data.json komiku.to tidak dikenali (type=${root.optString("type")}).")
            }
            val nodes = root.optJSONArray("nodes") ?: throw IOException("nodes tidak ada di __data.json.")
            var lastDataNode: JSONObject? = null
            for (i in 0 until nodes.length()) {
                val node = nodes.optJSONObject(i) ?: continue
                if (node.optString("type") == "data" && node.has("data")) {
                    lastDataNode = node
                }
            }
            val dataArr = lastDataNode?.optJSONArray("data")
                ?: throw IOException("Tidak ada node type='data' di __data.json komiku.to.")
            @Suppress("UNCHECKED_CAST")
            return devalueParse(dataArr, 0) as? Map<String, Any?>
                ?: throw IOException("Root data SvelteKit bukan objek.")
        }

        /**
         * Resolves a SvelteKit devalue flat pointer array into standard Kotlin maps/lists/primitives.
         */
        fun devalueParse(dataArr: JSONArray, rootIndex: Int = 0): Any? {
            val cache = HashMap<Int, Any?>()
            val len = dataArr.length()

            fun resolve(value: Any?): Any? {
                if (value == null || value === JSONObject.NULL) return null
                if (value is Int || value is Long) {
                    val idx = (value as Number).toInt()
                    return when {
                        idx == -1 -> null
                        idx == -2 -> Double.NaN
                        idx == -3 -> Double.POSITIVE_INFINITY
                        idx == -4 -> Double.NEGATIVE_INFINITY
                        idx == -5 -> -0.0
                        idx < 0 || idx >= len -> value
                        cache.containsKey(idx) -> cache[idx]
                        else -> {
                            val raw = dataArr.opt(idx)
                            when (raw) {
                                null, JSONObject.NULL -> null
                                is JSONArray -> {
                                    val out = ArrayList<Any?>(raw.length())
                                    cache[idx] = out
                                    for (i in 0 until raw.length()) {
                                        out.add(resolve(raw.opt(i)))
                                    }
                                    out
                                }
                                is JSONObject -> {
                                    val out = LinkedHashMap<String, Any?>(raw.length())
                                    cache[idx] = out
                                    val keys = raw.keys()
                                    while (keys.hasNext()) {
                                        val k = keys.next()
                                        out[k] = resolve(raw.opt(k))
                                    }
                                    out
                                }
                                else -> raw
                            }
                        }
                    }
                }
                return value
            }

            return resolve(rootIndex)
        }
    }
}
