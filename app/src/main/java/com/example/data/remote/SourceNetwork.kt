package com.example.data.remote

import com.example.util.AppDebugLogger
import com.example.util.AtomicFileWriter
import com.example.util.ImageValidator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.ConnectionPool
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.Dispatcher
import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.random.Random

class CircuitOpenException(
    val sourceId: String,
    val retryAfterMs: Long,
    message: String = "Sumber $sourceId sementara diputus sementara (circuit breaker terbuka, coba lagi ${retryAfterMs / 1000}s)."
) : IOException(message)

class RateLimitHttpException(
    val code: Int,
    val retryAfterMs: Long?,
    message: String
) : IOException(message)

class HttpStatusException(
    val code: Int,
    val contentType: String = "",
    val cfMitigated: String = "",
    val bodySnippet: String = "",
    message: String
) : IOException(message)

enum class CircuitState {
    CLOSED,
    OPEN,
    HALF_OPEN
}

/**
 * Lightweight per-source circuit breaker so failures on one upstream site never cascade
 * or hammer the degraded host across concurrent workers.
 */
class SourceCircuitBreaker(
    val sourceId: String,
    private val failureThreshold: Int = 5,
    private val openDurationMs: Long = 30_000L,
    private val nowProvider: () -> Long = { System.currentTimeMillis() }
) {
    @Volatile
    private var state: CircuitState = CircuitState.CLOSED
    private var consecutiveFailures: Int = 0
    private var openedAtMs: Long = 0L

    @Synchronized
    fun currentState(): CircuitState {
        if (state == CircuitState.OPEN && nowProvider() - openedAtMs >= openDurationMs) {
            state = CircuitState.HALF_OPEN
        }
        return state
    }

    @Synchronized
    fun checkAllowed() {
        val now = nowProvider()
        if (state == CircuitState.OPEN) {
            val elapsed = now - openedAtMs
            if (elapsed >= openDurationMs) {
                state = CircuitState.HALF_OPEN
            } else {
                throw CircuitOpenException(sourceId, (openDurationMs - elapsed).coerceAtLeast(1_000L))
            }
        }
    }

    @Synchronized
    fun recordSuccess() {
        consecutiveFailures = 0
        state = CircuitState.CLOSED
        openedAtMs = 0L
    }

    @Synchronized
    fun recordFailure(transient: Boolean = true, retryAfterMs: Long? = null) {
        if (!transient) return
        val now = nowProvider()
        if (state == CircuitState.HALF_OPEN) {
            state = CircuitState.OPEN
            openedAtMs = if (retryAfterMs != null && retryAfterMs > 0L) {
                now + retryAfterMs - openDurationMs
            } else now
            return
        }
        consecutiveFailures++
        if (consecutiveFailures >= failureThreshold) {
            state = CircuitState.OPEN
            openedAtMs = if (retryAfterMs != null && retryAfterMs > 0L) {
                now + retryAfterMs - openDurationMs
            } else now
        }
    }
}

/**
 * Isolated per-source in-memory CookieJar so cookies from one site never bleed into another.
 */
class IsolatedCookieJar : CookieJar {
    private val store = ConcurrentHashMap<String, MutableList<Cookie>>()

    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        if (cookies.isEmpty()) return
        val host = url.host.lowercase(Locale.US)
        val bucket = store.computeIfAbsent(host) { ArrayList() }
        synchronized(bucket) {
            val now = System.currentTimeMillis()
            bucket.removeAll { it.expiresAt < now || cookies.any { incoming -> incoming.name == it.name && incoming.path == it.path } }
            bucket.addAll(cookies.filter { it.expiresAt >= now })
        }
    }

    override fun loadForRequest(url: HttpUrl): List<Cookie> {
        val host = url.host.lowercase(Locale.US)
        val now = System.currentTimeMillis()
        val result = ArrayList<Cookie>()
        for ((cookieHost, list) in store) {
            if (host == cookieHost || host.endsWith(".$cookieHost")) {
                synchronized(list) {
                    list.removeAll { it.expiresAt < now }
                    result.addAll(list.filter { it.matches(url) })
                }
            }
        }
        return result
    }

    fun clear() {
        store.clear()
    }
}

/**
 * Adds fixed source headers (Referer / User-Agent / Accept-Language) strictly for one source's
 * OkHttpClient without ever injecting headers from another source.
 */
class SourceHeaderInterceptor(
    private val defaultHeaders: () -> Map<String, String>
) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val original = chain.request()
        val builder = original.newBuilder()
        for ((k, v) in defaultHeaders()) {
            if (original.header(k).isNullOrBlank() && v.isNotBlank()) {
                builder.header(k, v)
            }
        }
        return chain.proceed(builder.build())
    }
}

/**
 * Shared retry/backoff helpers supporting `Retry-After` headers and full random jitter.
 */
object RetryPolicy {
    private val httpDateFormats = ThreadLocal.withInitial {
        listOf(
            "EEE, dd MMM yyyy HH:mm:ss zzz",
            "EEEE, dd-MMM-yy HH:mm:ss zzz",
            "EEE MMM d HH:mm:ss yyyy"
        ).map { pattern ->
            SimpleDateFormat(pattern, Locale.US).apply {
                timeZone = TimeZone.getTimeZone("GMT")
            }
        }
    }

    fun parseRetryAfterMs(header: String?, nowMs: Long = System.currentTimeMillis()): Long? {
        val raw = header?.trim().orEmpty()
        if (raw.isEmpty()) return null
        raw.toLongOrNull()?.let { seconds ->
            return (seconds * 1000L).coerceIn(500L, 60_000L)
        }
        val formatters = httpDateFormats.get().orEmpty()
        for (formatter in formatters) {
            val parsed = runCatching { formatter.parse(raw)?.time }.getOrNull()
            if (parsed != null) {
                return (parsed - nowMs).coerceIn(500L, 60_000L)
            }
        }
        return null
    }

    fun computeBackoffWithJitterMs(
        attempt: Int,
        baseMs: Long = 300L,
        maxMs: Long = 15_000L,
        retryAfterMs: Long? = null,
        random: Random = Random.Default
    ): Long {
        if (retryAfterMs != null && retryAfterMs > 0L) {
            val jitter = random.nextLong(0L, 400L)
            return (retryAfterMs + jitter).coerceIn(500L, 60_000L)
        }
        val exp = (baseMs * (1L shl (attempt - 1).coerceIn(0, 6))).coerceAtMost(maxMs)
        val half = (exp / 2L).coerceAtLeast(1L)
        return half + random.nextLong(0L, half + 1L)
    }
}

/**
 * Factory creating completely isolated OkHttpClient instances per source:
 * dedicated Dispatcher, ConnectionPool, CookieJar, callTimeout, and Interceptor.
 */
object SourceHttpClientFactory {
    fun buildClient(
        maxRequests: Int,
        maxRequestsPerHost: Int,
        cookieJar: IsolatedCookieJar = IsolatedCookieJar(),
        interceptor: Interceptor? = null,
        connectionPool: ConnectionPool = ConnectionPool(8, 2, TimeUnit.MINUTES)
    ): OkHttpClient {
        val dispatcher = Dispatcher().apply {
            this.maxRequests = maxRequests
            this.maxRequestsPerHost = maxRequestsPerHost
        }
        val builder = OkHttpClient.Builder()
            .dispatcher(dispatcher)
            .connectionPool(connectionPool)
            .cookieJar(cookieJar)
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .writeTimeout(25, TimeUnit.SECONDS)
            .callTimeout(35, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
        if (interceptor != null) {
            builder.addInterceptor(interceptor)
        }
        return builder.build()
    }
}

/**
 * Shared two-gate image downloader bound to a SINGLE source's OkHttpClient & circuit breaker.
 * Validates both `Content-Type: image/<type>` and image magic bytes before atomic move to disk.
 */
class SourceImageDownloader(
    val sourceId: String,
    private val okHttpClient: OkHttpClient,
    val circuitBreaker: SourceCircuitBreaker,
    private val cloudflareSessionManager: CloudflareSessionManager? = null,
    private val recordForbiddenAsBreakerFailure: Boolean = true
) {
    private suspend fun <T> executeImageRequest(
        url: String,
        extraHeaders: Map<String, String>,
        mangaIdHint: String?,
        nonRetryableMessage: (Int) -> String,
        reader: (Response) -> T
    ): T {
        var attempt = 0
        while (true) {
            circuitBreaker.checkAllowed()
            try {
                val result = withContext(Dispatchers.IO) {
                    val builder = Request.Builder().url(url)
                    if (sourceId == MangaSource.SHINIGAMI && !mangaIdHint.isNullOrBlank()) {
                        builder.header(CloudflareInterceptor.HEADER_MANGA_ID_HINT, mangaIdHint)
                    }
                    extraHeaders.forEach { (k, v) -> builder.header(k, v) }
                    executeCancellable(okHttpClient.newCall(builder.build())).use { res ->
                        if (!res.isSuccessful) {
                            val code = res.code
                            val cfMit = res.header("cf-mitigated").orEmpty()
                            val ct = res.header("Content-Type").orEmpty()
                            val isText = ct.isBlank() ||
                                ct.contains("text", ignoreCase = true) ||
                                ct.contains("html", ignoreCase = true) ||
                                ct.contains("json", ignoreCase = true) ||
                                ct.contains("xml", ignoreCase = true)
                            val snippet = if (isText) {
                                runCatching {
                                    AppDebugLogger.compactBodySnippet(res.body?.string().orEmpty(), 220)
                                }.getOrDefault("")
                            } else ""
                            AppDebugLogger.warn(
                                tag = "ImageDL",
                                message = "Gagal unduh gambar ($sourceId): HTTP $code",
                                details = buildString {
                                    append("url=${url.take(120)}\n")
                                    append("ct=${ct.ifBlank { "-" }}\n")
                                    append("cfMit=${cfMit.ifBlank { "-" }}\n")
                                    append("referer=${extraHeaders["Referer"] ?: "-"}")
                                    if (snippet.isNotBlank()) append("\nbody=$snippet")
                                }
                            )
                            val retryAfter = RetryPolicy.parseRetryAfterMs(res.header("Retry-After"))
                            if (code == 400 || code == 404 || code == 410 || code == 451) {
                                throw NonRetryableHttpException(code, nonRetryableMessage(code))
                            }
                            if (code == 429 || code == 503) {
                                circuitBreaker.recordFailure(transient = true, retryAfterMs = retryAfter)
                                throw RateLimitHttpException(code, retryAfter, "HTTP $code dari $sourceId")
                            }
                            if (code != 403 || recordForbiddenAsBreakerFailure) {
                                circuitBreaker.recordFailure(transient = code >= 500 || code == 403)
                            }
                            throw HttpStatusException(
                                code = code,
                                contentType = ct,
                                cfMitigated = cfMit,
                                bodySnippet = snippet,
                                message = "HTTP $code saat mengunduh gambar ($sourceId)"
                            )
                        }
                        val contentType = res.header("Content-Type")
                        if (!ImageValidator.isValidImageContentType(contentType)) {
                            AppDebugLogger.warn(
                                tag = "ImageDL",
                                message = "Content-Type bukan image/* ($sourceId): $contentType",
                                details = "url=${url.take(120)}"
                            )
                            throw IOException("Content-Type bukan image/* ($contentType)")
                        }
                        reader(res)
                    }
                }
                circuitBreaker.recordSuccess()
                return result
            } catch (cf: CloudflareChallengeException) {
                val solver = cloudflareSessionManager ?: throw cf
                if (attempt >= 1) throw cf
                val solved = solver.requestSolveAndAwait(
                    host = cf.host,
                    mangaId = cf.mangaId ?: mangaIdHint,
                    targetUrl = cf.targetUrl,
                    reason = cf.message ?: "Challenge Cloudflare terdeteksi"
                )
                if (!solved) throw IOException("Verifikasi Cloudflare dibatalkan.")
                attempt++
            } catch (e: CancellationException) {
                throw e
            } catch (e: NonRetryableHttpException) {
                throw e
            } catch (e: RateLimitHttpException) {
                throw e
            } catch (e: CircuitOpenException) {
                throw e
            } catch (e: HttpStatusException) {
                if (e.code != 403 || recordForbiddenAsBreakerFailure) {
                    circuitBreaker.recordFailure(transient = true)
                }
                throw e
            } catch (e: IOException) {
                circuitBreaker.recordFailure(transient = true)
                throw e
            }
        }
    }

    private suspend fun executeCancellable(call: Call): Response =
        suspendCancellableCoroutine { cont ->
            cont.invokeOnCancellation { runCatching { call.cancel() } }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (cont.isActive) {
                        cont.resumeWithException(e)
                    }
                }

                override fun onResponse(call: Call, response: Response) {
                    if (!cont.isActive) {
                        runCatching { response.close() }
                        return
                    }
                    cont.resume(response) {
                        runCatching { response.close() }
                    }
                }
            })
        }

    suspend fun downloadBytes(
        url: String,
        extraHeaders: Map<String, String> = emptyMap(),
        mangaIdHint: String? = null
    ): ByteArray = executeImageRequest(
        url = url,
        extraHeaders = extraHeaders,
        mangaIdHint = mangaIdHint,
        nonRetryableMessage = { code -> "HTTP $code saat mengunduh gambar ($sourceId)" }
    ) { res ->
        val bodyBytes = res.body?.bytes() ?: throw IOException("Body gambar kosong")
        if (!ImageValidator.hasValidImageMagicBytes(bodyBytes)) {
            throw IOException("Magic bytes gambar tidak valid ($sourceId)")
        }
        bodyBytes
    }

    suspend fun downloadToFile(
        url: String,
        targetFile: File,
        extraHeaders: Map<String, String> = emptyMap(),
        mangaIdHint: String? = null,
        jobTag: String = UUID.randomUUID().toString()
    ): Long = executeImageRequest(
        url = url,
        extraHeaders = extraHeaders,
        mangaIdHint = mangaIdHint,
        nonRetryableMessage = { code -> "HTTP $code (gambar tidak tersedia)" }
    ) { res ->
        val body = res.body ?: throw IOException("Body gambar kosong")
        val partFile = AtomicFileWriter.uniquePartFile(targetFile, jobTag)
        var total = 0L
        var succeeded = false
        val headerBuf = ByteArray(16)
        var headerFilled = 0
        try {
            body.byteStream().use { input ->
                BufferedOutputStream(FileOutputStream(partFile), 64 * 1024).use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read == -1) break
                        if (headerFilled < headerBuf.size) {
                            val toCopy = minOf(read, headerBuf.size - headerFilled)
                            System.arraycopy(buffer, 0, headerBuf, headerFilled, toCopy)
                            headerFilled += toCopy
                        }
                        output.write(buffer, 0, read)
                        total += read
                    }
                    output.flush()
                }
            }
            if (total < 4L || !ImageValidator.hasValidImageMagicBytes(headerBuf, headerFilled)) {
                throw IOException("Magic bytes gambar tidak valid ($sourceId)")
            }
            AtomicFileWriter.atomicMove(partFile, targetFile)
            succeeded = true
            total
        } finally {
            if (!succeeded && partFile.exists()) {
                runCatching { partFile.delete() }
            }
        }
    }
}
