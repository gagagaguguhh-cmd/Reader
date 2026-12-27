package com.example.data.remote

import com.example.data.local.PreferencesStore
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.net.URI
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

data class CloudflareChallenge(
    val id: Long = System.currentTimeMillis(),
    val host: String,
    val targetUrl: String,
    val mangaId: String?,
    val reason: String
)

data class SiteSessionStatus(
    val host: String,
    val label: String,
    val hasCfClearance: Boolean = false,
    val cookieCount: Int = 0,
    val userAgentReady: Boolean = false,
    val lastSyncedAtMs: Long = 0L
)

class CloudflareChallengeException(
    val host: String,
    val targetUrl: String,
    val mangaId: String?,
    message: String
) : IOException(message)

/**
 * Manages Cloudflare clearance cookies & User-Agent with:
 * - Unified non-`; wv` User-Agent normalization across WebView, Solver, and OkHttp
 * - Live synchronization between WebView CookieManager, RAM, and DataStore
 * - Per-host challenge coalescing and WAF hard-block detection
 */
class CloudflareSessionManager(
    private val preferencesStore: PreferencesStore
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    var cookieHeader: String = ""
        private set

    @Volatile
    var userAgent: String = DEFAULT_MOBILE_UA
        private set

    @Volatile
    var voratoonCookieHeader: String = ""
        private set

    @Volatile
    var voratoonUserAgent: String = DEFAULT_MOBILE_UA
        private set

    @Volatile
    var voratoonCdnCookieHeader: String = ""
        private set

    @Volatile
    var voratoonCdnUserAgent: String = ""
        private set

    private val _hasSession = MutableStateFlow(false)
    val hasSession: StateFlow<Boolean> = _hasSession.asStateFlow()

    private val _activeChallenges = MutableStateFlow<List<CloudflareChallenge>>(emptyList())
    val activeChallenges: StateFlow<List<CloudflareChallenge>> = _activeChallenges.asStateFlow()

    private val _siteStatuses = MutableStateFlow<Map<String, SiteSessionStatus>>(emptyMap())
    val siteStatuses: StateFlow<Map<String, SiteSessionStatus>> = _siteStatuses.asStateFlow()

    private val solveMutex = Mutex()
    private val pendingDeferreds = ConcurrentHashMap<String, CompletableDeferred<Boolean>>()

    init {
        scope.launch {
            preferencesStore.preferences.collectLatest { prefs ->
                cookieHeader = prefs.cfCookie.trim()
                userAgent = cleanWebViewUserAgent(prefs.cfUserAgent)
                voratoonCookieHeader = prefs.voratoonCookie.trim()
                voratoonUserAgent = cleanWebViewUserAgent(prefs.voratoonUserAgent)
                voratoonCdnCookieHeader = prefs.voratoonCdnCookie.trim()
                voratoonCdnUserAgent = prefs.voratoonCdnUserAgent.trim().let {
                    if (it.isBlank()) "" else cleanWebViewUserAgent(it)
                }
                _hasSession.value = cookieHeader.isNotBlank() ||
                    voratoonCookieHeader.isNotBlank() ||
                    voratoonCdnCookieHeader.isNotBlank()
                refreshStatusMap()
            }
        }
    }

    private fun refreshStatusMap() {
        val current = _siteStatuses.value.toMutableMap()
        fun updateEntry(host: String, label: String, cookie: String, ua: String) {
            val parts = cookie.split(";").map { it.trim() }.filter { it.contains("=") }
            val existing = current[host]
            current[host] = SiteSessionStatus(
                host = host,
                label = label,
                hasCfClearance = cookie.contains("cf_clearance="),
                cookieCount = maxOf(parts.size, existing?.cookieCount ?: 0).let {
                    if (cookie.isBlank()) 0 else parts.size
                },
                userAgentReady = ua.isNotBlank(),
                lastSyncedAtMs = existing?.lastSyncedAtMs ?: 0L
            )
        }
        updateEntry("s2.shinigami.mx", "Shinigami", cookieHeader, userAgent)
        updateEntry("voratoon.co", "Voratoon", voratoonCookieHeader, voratoonUserAgent)
        updateEntry("cdn.voratoon.com", "Voratoon CDN", voratoonCdnCookieHeader, voratoonCdnUserAgent)
        _siteStatuses.value = current
    }

    fun recordObservedHostCookies(host: String, label: String, cookie: String, ua: String) {
        val cleanHost = normalizeHost(host)
        val cleanCookie = cookie.trim()
        val parts = cleanCookie.split(";").map { it.trim() }.filter { it.contains("=") }
        val current = _siteStatuses.value.toMutableMap()
        current[cleanHost] = SiteSessionStatus(
            host = cleanHost,
            label = label,
            hasCfClearance = cleanCookie.contains("cf_clearance="),
            cookieCount = parts.size,
            userAgentReady = ua.isNotBlank(),
            lastSyncedAtMs = if (cleanCookie.isNotBlank()) System.currentTimeMillis() else 0L
        )
        _siteStatuses.value = current
    }

    fun getCookieForHost(host: String): String = when {
        isVoratoonCdnHost(host) -> voratoonCdnCookieHeader
        isVoratoonSiteHost(host) -> voratoonCookieHeader
        else -> cookieHeader
    }

    fun getUserAgentForHost(host: String): String = when {
        isVoratoonCdnHost(host) -> voratoonCdnUserAgent
        isVoratoonSiteHost(host) -> voratoonUserAgent
        else -> userAgent
    }

    suspend fun saveSession(cookie: String, ua: String) {
        val cleanCookie = cookie.trim()
        val cleanUa = if (ua.isBlank()) "" else cleanWebViewUserAgent(ua)
        if (cleanCookie.isNotBlank()) {
            cookieHeader = cleanCookie
        }
        if (cleanUa.isNotBlank()) {
            userAgent = cleanUa
        }
        _hasSession.value = cookieHeader.isNotBlank() || voratoonCookieHeader.isNotBlank() || voratoonCdnCookieHeader.isNotBlank()
        preferencesStore.saveCloudflareSession(cookieHeader, userAgent)
        refreshStatusMap()
        recordObservedHostCookies("s2.shinigami.mx", "Shinigami", cookieHeader, userAgent)
    }

    suspend fun saveSourceSession(host: String, cookie: String, ua: String) {
        val cleanHost = normalizeHost(host)
        val cleanCookie = cookie.trim()
        val cleanUa = if (ua.isBlank()) "" else cleanWebViewUserAgent(ua)
        when {
            isVoratoonCdnHost(cleanHost) -> {
                if (cleanCookie.isNotBlank()) voratoonCdnCookieHeader = cleanCookie
                if (cleanUa.isNotBlank()) voratoonCdnUserAgent = cleanUa
                preferencesStore.saveSourceSession("voratoon_cdn", voratoonCdnCookieHeader, voratoonCdnUserAgent)
                recordObservedHostCookies("cdn.voratoon.com", "Voratoon CDN", voratoonCdnCookieHeader, voratoonCdnUserAgent)
            }
            isVoratoonSiteHost(cleanHost) -> {
                if (cleanCookie.isNotBlank()) voratoonCookieHeader = cleanCookie
                if (cleanUa.isNotBlank()) voratoonUserAgent = cleanUa
                preferencesStore.saveSourceSession("voratoon", voratoonCookieHeader, voratoonUserAgent)
                recordObservedHostCookies("voratoon.co", "Voratoon", voratoonCookieHeader, voratoonUserAgent)
            }
            isShinigamiHost(cleanHost) -> {
                saveSession(cleanCookie, cleanUa)
            }
        }
        _hasSession.value = cookieHeader.isNotBlank() ||
            voratoonCookieHeader.isNotBlank() ||
            voratoonCdnCookieHeader.isNotBlank()
    }

    suspend fun clearHostSession(host: String) {
        val cleanHost = normalizeHost(host)
        when {
            isVoratoonCdnHost(cleanHost) -> {
                voratoonCdnCookieHeader = ""
                voratoonCdnUserAgent = ""
                preferencesStore.clearSourceSession("voratoon_cdn")
                recordObservedHostCookies("cdn.voratoon.com", "Voratoon CDN", "", "")
            }
            isVoratoonSiteHost(cleanHost) -> {
                voratoonCookieHeader = ""
                voratoonUserAgent = DEFAULT_MOBILE_UA
                preferencesStore.clearSourceSession("voratoon")
                recordObservedHostCookies("voratoon.co", "Voratoon", "", DEFAULT_MOBILE_UA)
            }
            isShinigamiHost(cleanHost) -> {
                cookieHeader = ""
                userAgent = DEFAULT_MOBILE_UA
                preferencesStore.clearSourceSession("shinigami")
                recordObservedHostCookies("s2.shinigami.mx", "Shinigami", "", DEFAULT_MOBILE_UA)
            }
        }
        _hasSession.value = cookieHeader.isNotBlank() ||
            voratoonCookieHeader.isNotBlank() ||
            voratoonCdnCookieHeader.isNotBlank()
    }

    suspend fun clearSession() {
        cookieHeader = ""
        userAgent = DEFAULT_MOBILE_UA
        voratoonCookieHeader = ""
        voratoonUserAgent = DEFAULT_MOBILE_UA
        voratoonCdnCookieHeader = ""
        voratoonCdnUserAgent = ""
        _hasSession.value = false
        preferencesStore.clearCloudflareSession()
        refreshStatusMap()
    }

    fun openManualSolver(
        mangaId: String? = null,
        host: String = DEFAULT_SITE_HOST,
        explicitUrl: String? = null
    ) {
        val cleanHost = normalizeHost(host)
        val rawUuid = mangaId?.let { MangaSource.parseShinigamiUuid(it) }.orEmpty()
        val url = when {
            !explicitUrl.isNullOrBlank() -> explicitUrl.trim()
            isShinigamiHost(cleanHost) && rawUuid.isNotBlank() -> "$SITE_BASE/series/$rawUuid"
            isShinigamiHost(cleanHost) -> "$SITE_BASE/"
            isVoratoonHost(cleanHost) -> "https://voratoon.co/"
            else -> "https://$cleanHost/"
        }
        val effectiveHost = if (isVoratoonCdnHost(cleanHost)) "voratoon.co" else cleanHost
        com.example.util.AppDebugLogger.info(
            tag = "Cloudflare",
            message = "Membuka solver untuk $effectiveHost",
            details = "url=$url\nmangaId=${mangaId ?: "-"}"
        )
        scope.launch {
            solveMutex.withLock {
                pendingDeferreds.computeIfAbsent(effectiveHost) { CompletableDeferred() }
                upsertChallengeLocked(
                    CloudflareChallenge(
                        host = effectiveHost,
                        targetUrl = url,
                        mangaId = mangaId,
                        reason = "Verifikasi manual Cloudflare ($effectiveHost)"
                    )
                )
            }
        }
    }

    /**
     * Suspends calling API/download coroutines for a SPECIFIC host until the user solves
     * that host's WebView challenge. Coalesces concurrent triggers per host only.
     */
    suspend fun requestSolveAndAwait(
        host: String,
        mangaId: String?,
        targetUrl: String,
        reason: String
    ): Boolean {
        val rawHost = normalizeHost(host.ifBlank { extractHost(targetUrl) })
        // Never navigate solver sheet directly to a CDN image URL (triggers CF WAF block).
        val cleanHost = if (isVoratoonCdnHost(rawHost)) "voratoon.co" else rawHost
        val deferred = solveMutex.withLock {
            val existing = pendingDeferreds[cleanHost]
            if (existing != null && !existing.isCompleted) {
                existing
            } else {
                val created = CompletableDeferred<Boolean>()
                pendingDeferreds[cleanHost] = created
                val rawUuid = mangaId?.let { MangaSource.parseShinigamiUuid(it) }.orEmpty()
                val solverUrl = when {
                    rawUuid.isNotBlank() && isShinigamiHost(cleanHost) -> "$SITE_BASE/series/$rawUuid"
                    isShinigamiHost(cleanHost) -> "$SITE_BASE/"
                    isVoratoonHost(rawHost) && isVoratoonCdnHost(rawHost) -> "https://voratoon.co/"
                    else -> targetUrl
                }
                com.example.util.AppDebugLogger.warn(
                    tag = "Cloudflare",
                    message = "Challenge diminta untuk $cleanHost",
                    details = "solverUrl=$solverUrl\nreason=$reason"
                )
                upsertChallengeLocked(
                    CloudflareChallenge(
                        host = cleanHost,
                        targetUrl = solverUrl,
                        mangaId = mangaId,
                        reason = reason
                    )
                )
                created
            }
        }
        return withTimeoutOrNull(CHALLENGE_TIMEOUT_MS) { deferred.await() } ?: run {
            dismissChallenge(cleanHost)
            false
        }
    }

    suspend fun completeChallenge(host: String, cookie: String, ua: String) {
        val cleanHost = normalizeHost(host)
        com.example.util.AppDebugLogger.info(
            tag = "Cloudflare",
            message = "Solver selesai untuk $cleanHost",
            details = "cookies=${com.example.util.AppDebugLogger.cookieNamesSummary(cookie)}"
        )
        if (cookie.isNotBlank() || ua.isNotBlank()) {
            saveSourceSession(cleanHost, cookie, ua)
        }
        solveMutex.withLock {
            removeChallengeLocked(cleanHost)
            pendingDeferreds.remove(cleanHost)?.complete(true)
        }
    }

    fun dismissChallenge(host: String) {
        val cleanHost = normalizeHost(host)
        com.example.util.AppDebugLogger.info("Cloudflare", "Solver ditutup untuk $cleanHost")
        scope.launch {
            solveMutex.withLock {
                removeChallengeLocked(cleanHost)
                pendingDeferreds.remove(cleanHost)?.complete(false)
            }
        }
    }

    private fun upsertChallengeLocked(challenge: CloudflareChallenge) {
        val current = _activeChallenges.value.filterNot { it.host == challenge.host }
        _activeChallenges.value = current + challenge
    }

    private fun removeChallengeLocked(host: String) {
        _activeChallenges.value = _activeChallenges.value.filterNot { it.host == host }
    }

    companion object {
        const val SITE_BASE = "https://s2.shinigami.mx"
        const val DEFAULT_SITE_HOST = "s2.shinigami.mx"
        private const val CHALLENGE_TIMEOUT_MS = 180_000L
        const val DEFAULT_MOBILE_UA =
            "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
        const val DEFAULT_DESKTOP_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

        fun cleanWebViewUserAgent(rawUa: String?): String {
            val cleaned = rawUa.orEmpty()
                .replace("; wv", "")
                .replace(Regex("Version/\\d+\\.\\d+\\s*"), "")
                .replace(Regex("\\s{2,}"), " ")
                .trim()
            return cleaned.ifBlank { DEFAULT_MOBILE_UA }
        }

        /**
         * Detects hard Cloudflare WAF IP/header blocks (e.g. "Sorry, you have been blocked",
         * Error 1020/1010) that cannot be solved by opening CloudflareSolverSheet.
         */
        fun looksLikeHardWafBlock(text: String): Boolean {
            if (text.isBlank()) return false
            val low = text.lowercase(Locale.US)
            return low.contains("sorry, you have been blocked") ||
                low.contains("you are unable to access") ||
                low.contains("error 1020") ||
                low.contains("error 1010") ||
                (low.contains("access denied") && low.contains("cloudflare"))
        }

        /**
         * Detects interactive JS / Turnstile Cloudflare challenges (excludes hard WAF blocks).
         */
        fun looksLikeCfChallenge(text: String, cfMitigated: String = ""): Boolean {
            if (looksLikeHardWafBlock(text)) return false
            if (cfMitigated.equals("challenge", ignoreCase = true)) return true
            if (text.isBlank()) return false
            val low = text.take(3000).lowercase(Locale.US)
            return low.contains("just a moment") ||
                low.contains("cf-chl") ||
                low.contains("challenge-platform") ||
                low.contains("verify you are human") ||
                low.contains("attention required")
        }

        val SHINIGAMI_ALLOWED_SUFFIXES = setOf(
            "shinigami.mx",
            "shinigami.io",
            "shinigami.gg",
            "shinigami.to",
            "shinigami.asia",
            "shngm.id"
        )

        val VORATOON_SITE_SUFFIXES = setOf(
            "voratoon.co",
            "voratoon.me"
        )

        val VORATOON_CDN_SUFFIXES = setOf(
            "voratoon.com"
        )

        val VORATOON_ALLOWED_SUFFIXES = VORATOON_SITE_SUFFIXES + VORATOON_CDN_SUFFIXES

        fun isShinigamiHost(host: String): Boolean {
            val h = normalizeHost(host)
            return SHINIGAMI_ALLOWED_SUFFIXES.any { suffix ->
                h == suffix || h.endsWith(".$suffix")
            }
        }

        fun isVoratoonSiteHost(host: String): Boolean {
            val h = normalizeHost(host)
            return VORATOON_SITE_SUFFIXES.any { suffix ->
                h == suffix || h.endsWith(".$suffix")
            }
        }

        fun isVoratoonCdnHost(host: String): Boolean {
            val h = normalizeHost(host)
            return VORATOON_CDN_SUFFIXES.any { suffix ->
                h == suffix || h.endsWith(".$suffix")
            }
        }

        fun isVoratoonHost(host: String): Boolean =
            isVoratoonSiteHost(host) || isVoratoonCdnHost(host)

        fun normalizeHost(raw: String): String =
            raw.trim().lowercase(Locale.US).ifBlank { DEFAULT_SITE_HOST }

        fun extractHost(url: String): String =
            runCatching { URI(url).host.orEmpty() }.getOrDefault("")
                .trim().lowercase(Locale.US)
                .ifBlank { DEFAULT_SITE_HOST }
    }
}
