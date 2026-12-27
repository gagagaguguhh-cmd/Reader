package com.example.data.remote

import com.example.util.AppDebugLogger
import com.example.util.AtomicFileWriter
import com.example.util.Formatters
import com.example.util.ImageValidator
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

data class VoratoonChapterSummary(
    val id: String,
    val number: Double,
    val indexToken: String,
    val title: String,
    val isDraft: Boolean,
    val createdAt: String
)

data class VoratoonSeriesMeta(
    val seriesId: String,
    val slug: String,
    val title: String,
    val nativeTitle: String,
    val description: String,
    val author: String,
    val coverUrl: String,
    val status: Int,
    val format: String,
    val genres: List<String>,
    val totalChaptersReported: Int,
    val chapters: List<VoratoonChapterSummary>,
    val sourceUrl: String
)

/**
 * Clean Kotlin client for voratoon.co based on Next.js App Router RSC payload extraction
 * (`self.__next_f.push([1,"..."])` in HTML, falling back to `RSC: 1` `text/x-component`).
 * Handles AWS S3 presigned URLs safely by omitting `Referer` on signed requests.
 */
class VoratoonApiClient(
    private val okHttpClient: OkHttpClient,
    private val baseUrl: String = DEFAULT_BASE_URL,
    private val cloudflareSessionManager: CloudflareSessionManager? = null,
    private val webFallbackFetcher: (suspend (url: String, headers: Map<String, String>) -> Pair<Int, String>?)? = null,
    private val webImageFallbackFetcher: (suspend (url: String, referer: String?) -> Pair<Int, ByteArray?>?)? = null,
    val circuitBreaker: SourceCircuitBreaker = SourceCircuitBreaker(MangaSource.VORATOON),
    val imageDownloader: SourceImageDownloader = SourceImageDownloader(
        sourceId = MangaSource.VORATOON,
        okHttpClient = okHttpClient,
        circuitBreaker = circuitBreaker,
        recordForbiddenAsBreakerFailure = false
    )
) {
    fun dynamicImageHeadersFor(url: String): Map<String, String> {
        val headers = imageHeadersFor(url).toMutableMap()
        if (!isS3Presigned(url)) {
            val host = url.toHttpUrlOrNull()?.host?.lowercase().orEmpty()
            if (host.isNotBlank()) {
                // Only attach cookies & WebView UA scoped to this specific host zone (never send .voratoon.co cookies to cdn.voratoon.com)
                val cookie = cloudflareSessionManager?.getCookieForHost(host).orEmpty()
                if (cookie.isNotBlank()) {
                    headers["Cookie"] = cookie
                    val ua = cloudflareSessionManager?.getUserAgentForHost(host).orEmpty()
                    if (ua.isNotBlank()) headers["User-Agent"] = ua
                }
            }
        }
        return headers
    }

    suspend fun downloadBytes(
        url: String,
        extraHeaders: Map<String, String> = dynamicImageHeadersFor(url)
    ): ByteArray {
        val firstErr = try {
            return imageDownloader.downloadBytes(url = url, extraHeaders = extraHeaders)
        } catch (e: IOException) {
            if (!shouldFallbackImageError(e)) throw e
            e
        }

        tryCleanImageHeaderRetries(
            url = url,
            initialHeaders = extraHeaders,
            download = { hdrs -> imageDownloader.downloadBytes(url = url, extraHeaders = hdrs) }
        )?.let { return it }

        val webBytes = tryChromiumImageFallback(url)
        if (webBytes != null) return webBytes

        circuitBreaker.recordFailure(transient = true)
        throw firstErr
    }

    suspend fun downloadToFile(
        url: String,
        targetFile: File,
        extraHeaders: Map<String, String> = dynamicImageHeadersFor(url),
        jobTag: String = UUID.randomUUID().toString()
    ): Long {
        val firstErr = try {
            return imageDownloader.downloadToFile(
                url = url,
                targetFile = targetFile,
                extraHeaders = extraHeaders,
                jobTag = jobTag
            )
        } catch (e: IOException) {
            if (!shouldFallbackImageError(e)) throw e
            e
        }

        tryCleanImageHeaderRetries(
            url = url,
            initialHeaders = extraHeaders,
            download = { hdrs ->
                imageDownloader.downloadToFile(
                    url = url,
                    targetFile = targetFile,
                    extraHeaders = hdrs,
                    jobTag = jobTag
                )
            }
        )?.let { return it }

        val webBytes = tryChromiumImageFallback(url)
        if (webBytes != null) {
            withContext(Dispatchers.IO) {
                AtomicFileWriter.atomicWriteBytes(targetFile, webBytes, jobTag = jobTag)
            }
            return webBytes.size.toLong()
        }

        circuitBreaker.recordFailure(transient = true)
        throw firstErr
    }

    private fun shouldFallbackImageError(e: IOException): Boolean {
        if (e is NonRetryableHttpException || e is RateLimitHttpException) return false
        if (e is HttpStatusException) return e.code == 403
        val msg = e.message.orEmpty()
        return msg.contains("HTTP 403") || msg.contains("Content-Type bukan image/*")
    }

    private suspend fun <T> tryCleanImageHeaderRetries(
        url: String,
        initialHeaders: Map<String, String>,
        download: suspend (Map<String, String>) -> T
    ): T? {
        if (initialHeaders.containsKey("Cookie")) {
            val cleanWithRef = imageHeadersFor(url)
            val res = runCatching { download(cleanWithRef) }.getOrNull()
            if (res != null) return res
        }
        if (!isS3Presigned(url) && initialHeaders.containsKey("Referer")) {
            val noRef = imageHeadersWithoutReferer()
            val res = runCatching { download(noRef) }.getOrNull()
            if (res != null) return res
        }
        return null
    }

    private suspend fun tryChromiumImageFallback(url: String): ByteArray? {
        val fetcher = webImageFallbackFetcher ?: return null
        val referer = if (isS3Presigned(url)) null else "$baseUrl/"
        val first = fetcher.invoke(url, referer)
        if (first != null && first.first in 200..299) {
            val bytes = first.second
            if (bytes != null && ImageValidator.hasValidImageMagicBytes(bytes)) {
                circuitBreaker.recordSuccess()
                return bytes
            }
        }
        // Status 498 signals a hard WAF block ("Sorry, you have been blocked") that CloudflareSolverSheet cannot solve.
        if (first?.first == HTTP_WAF_BLOCKED) {
            AppDebugLogger.warn(
                tag = "VoratoonImg",
                message = "CDN Voratoon memblokir akses langsung (WAF), solver dilewati.",
                details = "url=${url.take(120)}"
            )
            return null
        }
        if (first?.first == 403) {
            val solver = cloudflareSessionManager
            if (solver != null) {
                val solved = solver.requestSolveAndAwait(
                    host = "voratoon.co",
                    mangaId = null,
                    targetUrl = "$baseUrl/",
                    reason = "Verifikasi Cloudflare Voratoon"
                )
                if (solved) {
                    val retryOkHttp = runCatching {
                        imageDownloader.downloadBytes(url = url, extraHeaders = dynamicImageHeadersFor(url))
                    }.getOrNull()
                    if (retryOkHttp != null && ImageValidator.hasValidImageMagicBytes(retryOkHttp)) {
                        circuitBreaker.recordSuccess()
                        return retryOkHttp
                    }
                    val afterSolve = fetcher.invoke(url, referer)
                    val solvedBytes = afterSolve?.second
                    if (afterSolve?.first in 200..299 && solvedBytes != null &&
                        ImageValidator.hasValidImageMagicBytes(solvedBytes)
                    ) {
                        circuitBreaker.recordSuccess()
                        return solvedBytes
                    }
                }
            }
        }
        return null
    }

    suspend fun getSeries(slug: String): VoratoonSeriesMeta = withContext(Dispatchers.IO) {
        val cleanSlug = slug.trim().trim('/').lowercase()
        val encodedSlug = URLEncoder.encode(cleanSlug, "UTF-8")
        val seriesUrl = "$baseUrl/series/$encodedSlug"

        val html = httpGetText(seriesUrl, rsc = false)
        val rsc = extractRscText(html)
        val metaWrap = findSeriesMetadata(rsc, cleanSlug)
            ?: throw IOException("Metadata series voratoon.co untuk '$cleanSlug' tidak ditemukan di RSC.")

        val data = metaWrap.optJSONObject("data") ?: JSONObject()
        val title = data.optString("title").takeIf { it.isNotBlank() && it != "null" }
            ?: throw IOException("Series voratoon.co '$cleanSlug' tidak memiliki judul.")
        val nativeTitle = data.optString("nativeTitle").takeIf { it != "null" }.orEmpty()
        val author = data.optString("author").takeIf { it != "null" }.orEmpty()
        val format = data.optString("format").takeIf { it != "null" }.orEmpty()
        val statusText = data.optString("status").lowercase()
        val statusInt = if (statusText.contains("complet") || statusText.contains("tamat") || statusText.contains("end")) 0 else 1

        val rawDesc = data.optString("description")
            .ifBlank { data.optString("synopsis") }
            .takeIf { it != "null" }
            .orEmpty()
        val description = Formatters.cleanSynopsis(rawDesc)
            .ifBlank { nativeTitle }

        val coverUrl = data.optString("coverImage").takeIf { it.startsWith("http") }.orEmpty()
        val genres = extractGenres(data)
        val chapters = findChaptersInRsc(rsc, metaWrap)
        val totalReported = data.optInt("totalChapters", chapters.size)
        val seriesId = metaWrap.opt("id")?.toString()?.takeIf { it != "null" }.orEmpty()

        AppDebugLogger.info(
            tag = "Voratoon",
            message = "Metadata OK: $title (${chapters.size}/$totalReported ch)",
            details = "slug=$cleanSlug | id=$seriesId | s3Cover=${isS3Presigned(coverUrl)}"
        )

        VoratoonSeriesMeta(
            seriesId = seriesId,
            slug = cleanSlug,
            title = title,
            nativeTitle = nativeTitle,
            description = description,
            author = author,
            coverUrl = coverUrl,
            status = statusInt,
            format = format,
            genres = genres,
            totalChaptersReported = totalReported,
            chapters = chapters,
            sourceUrl = "$baseUrl/series/$cleanSlug"
        )
    }

    suspend fun getChapterDetail(slug: String, chapterIndex: String): ResolvedChapterDetail = withContext(Dispatchers.IO) {
        val cleanSlug = slug.trim().trim('/').lowercase()
        val token = normalizeChapterToken(chapterIndex)
        if (cleanSlug.isBlank() || token.isBlank()) {
            throw IOException("Parameter chapter voratoon.co tidak valid (slug='$slug', ch='$chapterIndex').")
        }
        val encodedSlug = URLEncoder.encode(cleanSlug, "UTF-8")
        val encodedCh = URLEncoder.encode(token, "UTF-8")
        val chUrl = "$baseUrl/series/$encodedSlug/chapter/$encodedCh"

        val html = httpGetText(chUrl, rsc = false)
        val htmlRsc = extractRscText(html)
        var (chMetaId, images) = findChapterImagesInRsc(htmlRsc, token)

        if (images.isEmpty()) {
            AppDebugLogger.info("Voratoon", "HTML tanpa images[], mencoba ulang dengan header RSC: 1", "url=$chUrl")
            val rawRsc = httpGetText(chUrl, rsc = true)
            val fallbackRsc = extractRscText(rawRsc)
            val retryResult = findChapterImagesInRsc(fallbackRsc, token)
            chMetaId = retryResult.first
            images = retryResult.second
        }

        if (images.isEmpty()) {
            AppDebugLogger.warn("Voratoon", "Daftar gambar chapter kosong di RSC", "url=$chUrl")
            throw IOException("Daftar gambar chapter $token voratoon.co kosong.")
        }

        val resolvedPages = images.mapIndexed { idx, imgUrl ->
            val pageNumber = idx + 1
            ResolvedPage(
                index = pageNumber,
                url = imgUrl,
                originalFilename = fileNameFromUrl(imgUrl, pageNumber),
                width = 0,
                height = 0
            )
        }

        val s3Count = images.count { isS3Presigned(it) }
        AppDebugLogger.info(
            tag = "Voratoon",
            message = "Chapter $token OK: ${resolvedPages.size} gambar",
            details = "slug=$cleanSlug | chId=${chMetaId ?: "-"} | s3Signed=$s3Count/${images.size} | sample=${images.first().substringBefore('?').take(85)}"
        )

        ResolvedChapterDetail(
            chapterId = MangaSource.voratoonChapterId(cleanSlug, token),
            mangaId = MangaSource.voratoonMangaId(cleanSlug),
            title = "Chapter $token",
            chapterNumber = token.toDoubleOrNull() ?: 0.0,
            pages = resolvedPages,
            prevChapterId = null,
            nextChapterId = null
        )
    }

    private suspend fun httpGetText(url: String, rsc: Boolean): String {
        circuitBreaker.checkAllowed()
        val host = url.toHttpUrlOrNull()?.host?.lowercase() ?: "voratoon.co"
        val accept = if (rsc) "text/x-component" else "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8"

        fun executeOkHttp(): Triple<Int, String, String> {
            val ua = cloudflareSessionManager?.getUserAgentForHost(host)
                ?.takeIf { it.isNotBlank() } ?: DEFAULT_USER_AGENT
            val cookie = cloudflareSessionManager?.getCookieForHost(host).orEmpty()
            val builder = Request.Builder()
                .url(url)
                .header("User-Agent", ua)
                .header("Accept", accept)
                .header("Referer", "$baseUrl/")
            if (cookie.isNotBlank()) {
                builder.header("Cookie", cookie)
            }
            if (rsc) {
                builder.header("RSC", "1")
            }
            return okHttpClient.newCall(builder.build()).execute().use { res ->
                val cfMit = res.header("cf-mitigated").orEmpty()
                val body = res.body?.string().orEmpty()
                Triple(res.code, cfMit, body)
            }
        }

        val reqHeaders = buildMap {
            put("Accept", accept)
            if (rsc) put("RSC", "1")
        }

        try {
            val (code, cfMit, body) = executeOkHttp()
            if (code in 200..299 && !looksLikeCfChallenge(body, cfMit)) {
                circuitBreaker.recordSuccess()
                return body
            }

            val isHardWaf = CloudflareSessionManager.looksLikeHardWafBlock(body)
            val isCfChallenge = !isHardWaf && (
                CloudflareSessionManager.looksLikeCfChallenge(body, cfMit) ||
                    (code == 403 && !body.trimStart().startsWith("{"))
                )

            if (isCfChallenge || isHardWaf) {
                AppDebugLogger.warn(
                    tag = "Voratoon",
                    message = if (isHardWaf) "WAF blokir HTTP $code (rsc=$rsc), mencoba fallback WebView"
                    else "Cloudflare challenge HTTP $code (rsc=$rsc), mencoba fallback WebView",
                    details = "url=$url\ncf-mitigated=${cfMit.ifBlank { "-" }}"
                )
                val firstWeb = webFallbackFetcher?.invoke(url, reqHeaders)
                if (firstWeb != null && firstWeb.first in 200..299 &&
                    firstWeb.second.isNotBlank() &&
                    !CloudflareSessionManager.looksLikeCfChallenge(firstWeb.second) &&
                    !CloudflareSessionManager.looksLikeHardWafBlock(firstWeb.second)
                ) {
                    circuitBreaker.recordSuccess()
                    return firstWeb.second
                }

                val webWafBlocked = firstWeb?.let {
                    CloudflareSessionManager.looksLikeHardWafBlock(it.second)
                } == true

                val solver = cloudflareSessionManager
                if (solver != null && !isHardWaf && !webWafBlocked) {
                    val solved = solver.requestSolveAndAwait(
                        host = host,
                        mangaId = null,
                        targetUrl = url,
                        reason = "Verifikasi Cloudflare untuk $host"
                    )
                    if (!solved) {
                        throw IOException("Verifikasi Cloudflare $host dibatalkan.")
                    }
                    val (retryCode, retryMit, retryBody) = executeOkHttp()
                    if (retryCode in 200..299 &&
                        !CloudflareSessionManager.looksLikeCfChallenge(retryBody, retryMit) &&
                        !CloudflareSessionManager.looksLikeHardWafBlock(retryBody)
                    ) {
                        circuitBreaker.recordSuccess()
                        return retryBody
                    }
                    val afterSolveWeb = webFallbackFetcher?.invoke(url, reqHeaders)
                    if (afterSolveWeb != null && afterSolveWeb.first in 200..299 &&
                        afterSolveWeb.second.isNotBlank() &&
                        !CloudflareSessionManager.looksLikeCfChallenge(afterSolveWeb.second) &&
                        !CloudflareSessionManager.looksLikeHardWafBlock(afterSolveWeb.second)
                    ) {
                        circuitBreaker.recordSuccess()
                        return afterSolveWeb.second
                    }
                }
            }

            AppDebugLogger.error(
                tag = "Voratoon",
                message = "HTTP $code saat GET (rsc=$rsc)",
                details = "url=$url\ncf-mitigated=${cfMit.ifBlank { "-" }}\nbody=${AppDebugLogger.compactBodySnippet(body, 220)}"
            )
            if (code == 400 || code == 404 || code == 410 || code == 451) {
                throw NonRetryableHttpException(code, "voratoon.co mengembalikan HTTP $code untuk URL ini.")
            }
            if (code == 429 || code == 503) {
                circuitBreaker.recordFailure(transient = true, retryAfterMs = null)
                throw RateLimitHttpException(code, null, "voratoon.co HTTP $code")
            }
            circuitBreaker.recordFailure(transient = code >= 500 || code == 403)
            throw IOException("voratoon.co mengembalikan HTTP $code")
        } catch (e: NonRetryableHttpException) {
            throw e
        } catch (e: RateLimitHttpException) {
            throw e
        } catch (e: IOException) {
            circuitBreaker.recordFailure(transient = true)
            throw e
        }
    }

    private fun looksLikeCfChallenge(body: String, cfMitigated: String): Boolean =
        CloudflareSessionManager.looksLikeCfChallenge(body, cfMitigated)

    private fun fileNameFromUrl(url: String, fallbackIndex: Int): String {
        val path = url.toHttpUrlOrNull()?.encodedPath.orEmpty()
        val raw = path.substringAfterLast('/').takeIf { it.contains('.') }.orEmpty()
        if (raw.isNotBlank()) return raw
        return "${fallbackIndex.toString().padStart(3, '0')}.jpg"
    }

    companion object {
        const val DEFAULT_BASE_URL = "https://voratoon.co"
        const val HTTP_WAF_BLOCKED = 498
        const val DEFAULT_USER_AGENT =
            "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

        private val NEXT_F_PUSH_REGEX = Regex("""self\.__next_f\.push\(\[\s*1\s*,\s*("(?:\\.|[^"\\])*")\s*]\)""")
        private val SERIES_WRAP_REGEX = Regex("""\{"id":\d+[^}]{0,250}"data":\{"title":""")
        private val CHAPTER_ITEM_REGEX = Regex("""\{"id":\d+,"seriesId":\d+,"chapterIndex":[0-9.]+""")
        private val CHAPTER_INDEX_FIELD_REGEX = Regex(""""chapterIndex":([0-9.]+)""")
        private val ID_FIELD_REGEX = Regex(""""id":(\d+)""")

        fun baseHeaders(): Map<String, String> = mapOf(
            "User-Agent" to DEFAULT_USER_AGENT,
            "Accept-Language" to "id-ID,id;q=0.9,en-US;q=0.8,en;q=0.7"
        )

        fun isS3Presigned(url: String): Boolean =
            url.contains("X-Amz-Signature=") || url.contains("X-Amz-Algorithm=")

        /**
         * AWS S3 Presigned GetObject URLs reject extra Referer headers in some SigV4 setups,
         * so Referer and Fetch metadata headers are sent only for public/unsigned CDN URLs.
         */
        fun imageHeadersFor(url: String): Map<String, String> {
            val headers = LinkedHashMap<String, String>(7)
            headers["User-Agent"] = DEFAULT_USER_AGENT
            headers["Accept"] = "image/avif,image/webp,image/apng,image/svg+xml,image/*,*/*;q=0.8"
            headers["Accept-Language"] = "id-ID,id;q=0.9,en-US;q=0.8,en;q=0.7"
            if (!isS3Presigned(url)) {
                headers["Referer"] = "$DEFAULT_BASE_URL/"
                headers["Sec-Fetch-Dest"] = "image"
                headers["Sec-Fetch-Mode"] = "no-cors"
                headers["Sec-Fetch-Site"] = "cross-site"
            }
            return headers
        }

        fun imageHeadersWithoutReferer(): Map<String, String> = mapOf(
            "User-Agent" to DEFAULT_USER_AGENT,
            "Accept" to "image/avif,image/webp,image/apng,image/*,*/*;q=0.8",
            "Accept-Language" to "id-ID,id;q=0.9,en-US;q=0.8,en;q=0.7"
        )

        fun normalizeChapterToken(raw: String): String {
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
         * Extracts and concatenates Next.js `self.__next_f.push([1,"..."])` chunks from HTML.
         * If input is already raw RSC (`text/x-component`), returns it untouched.
         */
        fun extractRscText(htmlOrRsc: String): String {
            if (!htmlOrRsc.contains("self.__next_f.push")) return htmlOrRsc
            val sb = StringBuilder()
            for (match in NEXT_F_PUSH_REGEX.findAll(htmlOrRsc)) {
                val quoted = match.groupValues.getOrNull(1) ?: continue
                val unescaped = runCatching { JSONArray("[$quoted]").getString(0) }.getOrNull()
                if (unescaped != null) {
                    sb.append(unescaped)
                }
            }
            return if (sb.isNotEmpty()) sb.toString() else htmlOrRsc
        }

        /**
         * Slices a balanced JSON object (`{...}`) or array (`[...]`) from `text` starting at `startIdx`,
         * respecting quoted strings and backslash escapes (equivalent to Python's `json.JSONDecoder().raw_decode`).
         */
        private fun extractBalancedJsonSlice(
            text: String,
            startIdx: Int,
            openChar: Char,
            closeChar: Char
        ): String? {
            if (startIdx < 0 || startIdx >= text.length || text[startIdx] != openChar) return null
            var depth = 0
            var inString = false
            var escaped = false
            for (i in startIdx until text.length) {
                val c = text[i]
                if (inString) {
                    if (escaped) {
                        escaped = false
                    } else if (c == '\\') {
                        escaped = true
                    } else if (c == '"') {
                        inString = false
                    }
                } else {
                    when (c) {
                        '"' -> inString = true
                        openChar -> depth++
                        closeChar -> {
                            depth--
                            if (depth == 0) {
                                return text.substring(startIdx, i + 1)
                            }
                        }
                    }
                }
            }
            return null
        }

        private fun findJsonObjectAt(text: String, startIdx: Int): JSONObject? {
            val slice = extractBalancedJsonSlice(text, startIdx, '{', '}') ?: return null
            return runCatching { JSONObject(slice) }.getOrNull()
        }

        private fun findJsonArrayAt(text: String, startIdx: Int): JSONArray? {
            val slice = extractBalancedJsonSlice(text, startIdx, '[', ']') ?: return null
            return runCatching { JSONArray(slice) }.getOrNull()
        }

        fun findSeriesMetadata(rsc: String, slug: String): JSONObject? {
            for (m in SERIES_WRAP_REGEX.findAll(rsc)) {
                val obj = findJsonObjectAt(rsc, m.range.first) ?: continue
                val data = obj.optJSONObject("data") ?: continue
                if (data.optString("slug").equals(slug, ignoreCase = true)) {
                    return obj
                }
            }

            // Fallback: locate object with matching slug and coverImage
            val needle = "\"slug\":\"$slug\""
            var pos = rsc.indexOf(needle, ignoreCase = true)
            while (pos != -1) {
                val searchStart = (pos - 400).coerceAtLeast(0)
                val brace = rsc.lastIndexOf('{', pos)
                if (brace >= searchStart) {
                    val obj = findJsonObjectAt(rsc, brace)
                    if (obj != null && obj.has("coverImage")) {
                        return JSONObject().apply {
                            put("id", JSONObject.NULL)
                            put("data", obj)
                        }
                    }
                }
                pos = rsc.indexOf(needle, pos + needle.length, ignoreCase = true)
            }
            return null
        }

        fun findChaptersInRsc(rsc: String, metaWrap: JSONObject? = null): List<VoratoonChapterSummary> {
            val seen = LinkedHashMap<String, VoratoonChapterSummary>()

            fun addChapterItem(item: JSONObject) {
                if (!item.has("chapterIndex")) return
                val rawIdx = item.opt("chapterIndex")?.toString().orEmpty()
                val token = normalizeChapterToken(rawIdx)
                if (token.isBlank()) return
                val num = token.toDoubleOrNull() ?: return
                val chId = item.opt("id")?.toString()?.takeIf { it != "null" }.orEmpty()
                val key = chId.ifBlank { token }
                if (seen.containsKey(key)) return
                val rawTitle = item.optString("title").takeIf { it.isNotBlank() && it != "null" }.orEmpty()
                val isDraft = item.optBoolean("isDraft", false)
                val createdAt = item.optString("createdAt").takeIf { it != "null" }.orEmpty()
                seen[key] = VoratoonChapterSummary(
                    id = chId.ifBlank { token },
                    number = num,
                    indexToken = token,
                    title = rawTitle.ifBlank { "Chapter $token" },
                    isDraft = isDraft,
                    createdAt = createdAt
                )
            }

            metaWrap?.optJSONArray("chapters")?.let { arr ->
                for (i in 0 until arr.length()) {
                    arr.optJSONObject(i)?.let(::addChapterItem)
                }
            }

            if (seen.isEmpty()) {
                val needle = "\"chapters\":["
                var pos = rsc.indexOf(needle)
                while (pos != -1) {
                    val arr = findJsonArrayAt(rsc, pos + needle.length - 1)
                    if (arr != null) {
                        for (i in 0 until arr.length()) {
                            arr.optJSONObject(i)?.let(::addChapterItem)
                        }
                    }
                    pos = rsc.indexOf(needle, pos + needle.length)
                }
            }

            if (seen.isEmpty()) {
                for (m in CHAPTER_ITEM_REGEX.findAll(rsc)) {
                    findJsonObjectAt(rsc, m.range.first)?.let(::addChapterItem)
                }
            }

            return seen.values.sortedBy { it.number }
        }

        fun findChapterImagesInRsc(rsc: String, chapterNum: String? = null): Pair<String?, List<String>> {
            var bestId: String? = null
            var bestImages: List<String> = emptyList()
            val targetNum = chapterNum?.toDoubleOrNull()

            val needle = "\"images\":["
            var pos = rsc.indexOf(needle)
            while (pos != -1) {
                val arr = findJsonArrayAt(rsc, pos + needle.length - 1)
                if (arr != null && arr.length() > 0) {
                    val urls = ArrayList<String>(arr.length())
                    for (i in 0 until arr.length()) {
                        val s = arr.optString(i).trim()
                        if (s.startsWith("http://") || s.startsWith("https://")) {
                            urls.add(s)
                        }
                    }
                    if (urls.isNotEmpty()) {
                        val snippetStart = (pos - 500).coerceAtLeast(0)
                        val snippet = rsc.substring(snippetStart, pos)
                        val chIdxMatch = CHAPTER_INDEX_FIELD_REGEX.findAll(snippet).lastOrNull()?.groupValues?.getOrNull(1)
                        val idMatch = ID_FIELD_REGEX.findAll(snippet).lastOrNull()?.groupValues?.getOrNull(1)

                        if (targetNum != null && chIdxMatch != null) {
                            val parsedIdx = chIdxMatch.toDoubleOrNull()
                            if (parsedIdx != null && parsedIdx == targetNum) {
                                return idMatch to urls
                            }
                        }
                        if (urls.size > bestImages.size) {
                            bestId = idMatch
                            bestImages = urls
                        }
                    }
                }
                pos = rsc.indexOf(needle, pos + needle.length)
            }
            return bestId to bestImages
        }

        private fun extractGenres(meta: JSONObject): List<String> {
            val out = mutableListOf<String>()
            val arr = meta.optJSONArray("genres") ?: return out
            for (i in 0 until arr.length()) {
                val g = arr.optJSONObject(i) ?: continue
                val name = g.optJSONObject("data")?.optString("name")?.takeIf { it.isNotBlank() && it != "null" }
                    ?: g.optString("name").takeIf { it.isNotBlank() && it != "null" }
                if (!name.isNullOrBlank()) out.add(name)
            }
            return out
        }
    }
}
