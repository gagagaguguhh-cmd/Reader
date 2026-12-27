package com.example.ui.browser

import android.annotation.SuppressLint
import android.content.Context
import android.content.MutableContextWrapper
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.util.Base64
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import com.example.data.remote.CloudflareSessionManager
import com.example.data.remote.MangaSource
import com.example.data.remote.ParsedSourceTarget
import com.example.data.remote.UrlParser
import com.example.data.remote.VoratoonApiClient
import com.example.util.AppDebugLogger
import com.example.util.ImageValidator
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import org.json.JSONTokener
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

data class BrowserPageSnapshot(
    val currentUrl: String = BrowserSessionManager.DEFAULT_HOME_URL,
    val pageTitle: String = "",
    val canonicalOrApiHint: String = "",
    val progress: Int = 0,
    val canGoBack: Boolean = false,
    val canGoForward: Boolean = false,
    val detectedTarget: ParsedSourceTarget? = null,
    val detectedUrl: String = "",
    val adShieldEnabled: Boolean = true,
    val blockedPopupCount: Int = 0,
    val lastBlockedMessage: String? = null,
    val lastBlockedNonce: Long = 0L,
    val isHibernated: Boolean = false,
    val isOnStartPage: Boolean = true,
    val desktopMode: Boolean = false,
    val findActive: Boolean = false,
    val findQuery: String = "",
    val findMatchIndex: Int = 0,
    val findMatchCount: Int = 0,
    val oauthPopupUrlHint: String = ""
)

data class BrowserPopupRequest(
    val id: Long = System.nanoTime(),
    val resultMsg: Message,
    val hintUrl: String
)

/**
 * Retains a persistent WebView across tab switches so disk cache, DOM storage, cookies,
 * Desktop Mode, Find-in-Page, OAuth popups, and Start Page switching stay seamless.
 */
class BrowserSessionManager(
    appContext: Context
) {
    private val applicationContext = appContext.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private var contextWrapper: MutableContextWrapper? = null
    private var retainedWebView: WebView? = null
    private var defaultMobileUa: String = CloudflareSessionManager.DEFAULT_MOBILE_UA
    private var onShinigamiCookies: ((cookie: String, userAgent: String) -> Unit)? = null
    private var onSourceCookies: ((host: String, cookie: String, userAgent: String) -> Unit)? = null
    private var hibernateRunnable: Runnable? = null

    @Volatile
    private var shieldEnabled: Boolean = true

    @Volatile
    private var desktopModeEnabled: Boolean = false

    private val pendingWebViewFetches = ConcurrentHashMap<String, CompletableDeferred<Pair<Int, String>>>()
    private val pendingWebViewImages = ConcurrentHashMap<String, CompletableDeferred<Pair<Int, ByteArray?>>>()
    private val cdnImageMutex = Mutex()
    private var cdnImageWebView: WebView? = null

    private val userApprovedHosts = mutableSetOf<String>()

    val lastUrlBySource = mutableMapOf(
        MangaSource.SHINIGAMI to "https://s2.shinigami.mx/",
        MangaSource.NHENTAI to "https://nhentai.net/",
        MangaSource.DOUJINDESU to "https://doujin.desu.xxx/",
        MangaSource.KOMIKU to "https://komiku.to/",
        MangaSource.VORATOON to "https://voratoon.co/"
    )

    private val _snapshot = MutableStateFlow(BrowserPageSnapshot())
    val snapshot: StateFlow<BrowserPageSnapshot> = _snapshot.asStateFlow()

    private val _oauthPopup = MutableStateFlow<BrowserPopupRequest?>(null)
    val oauthPopup: StateFlow<BrowserPopupRequest?> = _oauthPopup.asStateFlow()

    @SuppressLint("SetJavaScriptEnabled", "JavascriptInterface")
    fun obtainWebView(
        hostContext: Context,
        onShinigamiCookiesCaptured: (cookie: String, userAgent: String) -> Unit,
        onSourceCookiesCaptured: ((host: String, cookie: String, userAgent: String) -> Unit)? = null
    ): WebView {
        cancelIdleHibernate()
        onShinigamiCookies = onShinigamiCookiesCaptured
        if (onSourceCookiesCaptured != null) {
            onSourceCookies = onSourceCookiesCaptured
        }
        val existing = retainedWebView
        if (existing != null) {
            contextWrapper?.baseContext = hostContext
            (existing.parent as? ViewGroup)?.removeView(existing)
            existing.onResume()
            pushShieldStateToJs(existing)
            _snapshot.value = _snapshot.value.copy(isHibernated = false)
            return existing
        }

        val wrapper = MutableContextWrapper(hostContext)
        contextWrapper = wrapper

        val wv = WebView(wrapper).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )

            settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                cacheMode = WebSettings.LOAD_DEFAULT
                builtInZoomControls = true
                displayZoomControls = false
                loadWithOverviewMode = true
                useWideViewPort = true
                allowFileAccess = false
                allowContentAccess = true
                setSupportMultipleWindows(true)
                javaScriptCanOpenWindowsAutomatically = false
                mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                mediaPlaybackRequiresUserGesture = true
                defaultMobileUa = CloudflareSessionManager.cleanWebViewUserAgent(userAgentString)
                userAgentString = if (desktopModeEnabled) {
                    CloudflareSessionManager.DEFAULT_DESKTOP_UA
                } else {
                    defaultMobileUa
                }
            }

            setFindListener { activeMatchOrdinal, numberOfMatches, _ ->
                _snapshot.value = _snapshot.value.copy(
                    findMatchIndex = if (numberOfMatches > 0) activeMatchOrdinal + 1 else 0,
                    findMatchCount = numberOfMatches
                )
            }

            val cookieManager = CookieManager.getInstance()
            cookieManager.setAcceptCookie(true)
            cookieManager.setAcceptThirdPartyCookies(this, true)

            addJavascriptInterface(ReaderUrlBridge(), BrowserWebBridge.BRIDGE_NAME)

            webChromeClient = object : WebChromeClient() {
                override fun onProgressChanged(view: WebView?, newProgress: Int) {
                    _snapshot.value = _snapshot.value.copy(progress = newProgress)
                }

                override fun onReceivedTitle(view: WebView?, title: String?) {
                    if (!title.isNullOrBlank()) {
                        _snapshot.value = _snapshot.value.copy(pageTitle = title)
                    }
                }

                override fun onCreateWindow(
                    view: WebView?,
                    isDialog: Boolean,
                    isUserGesture: Boolean,
                    resultMsg: Message?
                ): Boolean {
                    val hit = view?.hitTestResult
                    val extraUrl = hit?.extra.orEmpty()
                    if (isUserGesture && resultMsg != null &&
                        (extraUrl.isBlank() || BrowserWebBridge.isOAuthPopupHost(extraUrl))
                    ) {
                        _oauthPopup.value = BrowserPopupRequest(
                            resultMsg = resultMsg,
                            hintUrl = extraUrl
                        )
                        return true
                    }
                    if (shieldEnabled) {
                        if (isUserGesture && extraUrl.startsWith("http", ignoreCase = true) &&
                            BrowserWebBridge.isAllowedNavigationHost(extraUrl, _snapshot.value.currentUrl, userApprovedHosts)
                        ) {
                            view?.loadUrl(extraUrl)
                            return false
                        }
                        recordBlocked(
                            if (extraUrl.isNotBlank()) "Popup iklan diblokir (${BrowserWebBridge.extractHostLabel(extraUrl)})"
                            else "Popup iklan diblokir"
                        )
                        return false
                    }
                    if (extraUrl.startsWith("http", ignoreCase = true)) {
                        view?.loadUrl(extraUrl)
                    }
                    return false
                }
            }

            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(
                    view: WebView?,
                    request: WebResourceRequest?
                ): Boolean {
                    val reqUrl = request?.url?.toString().orEmpty()
                    val isHttp = reqUrl.startsWith("http://", ignoreCase = true) ||
                        reqUrl.startsWith("https://", ignoreCase = true)
                    if (!isHttp) {
                        if (reqUrl.isNotBlank() && !reqUrl.startsWith("about:", ignoreCase = true)) {
                            recordBlocked("Redirect aplikasi luar diblokir")
                        }
                        return true
                    }

                    val isMainFrame = request?.isForMainFrame == true
                    if (shieldEnabled && isMainFrame &&
                        !BrowserWebBridge.isAllowedNavigationHost(reqUrl, _snapshot.value.currentUrl, userApprovedHosts)
                    ) {
                        val hostLabel = BrowserWebBridge.extractHostLabel(reqUrl)
                        recordBlocked("Redirect iklan diblokir ($hostLabel)")
                        return true
                    }

                    flushCookies()
                    return false
                }

                override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                    updateUrlState(
                        url = url.orEmpty(),
                        clearHint = true,
                        canGoBack = view?.canGoBack() == true,
                        canGoForward = view?.canGoForward() == true
                    )
                }

                override fun onPageCommitVisible(view: WebView?, url: String?) {
                    injectDetectionAndShieldObserver(view)
                    if (!url.isNullOrBlank()) {
                        updateUrlState(
                            url = url,
                            clearHint = false,
                            canGoBack = view?.canGoBack() == true,
                            canGoForward = view?.canGoForward() == true
                        )
                        captureCookiesForUrl(url, view?.title.orEmpty(), view?.settings?.userAgentString.orEmpty())
                    }
                }

                override fun doUpdateVisitedHistory(view: WebView?, url: String?, isReload: Boolean) {
                    if (!url.isNullOrBlank()) {
                        val isChanged = url != _snapshot.value.currentUrl
                        updateUrlState(
                            url = url,
                            clearHint = isChanged && !isReload,
                            canGoBack = view?.canGoBack() == true,
                            canGoForward = view?.canGoForward() == true
                        )
                        injectDetectionAndShieldObserver(view)
                        flushCookies()
                    }
                }

                override fun onPageFinished(view: WebView?, url: String?) {
                    flushCookies()
                    if (!url.isNullOrBlank()) {
                        updateUrlState(
                            url = url,
                            clearHint = false,
                            canGoBack = view?.canGoBack() == true,
                            canGoForward = view?.canGoForward() == true
                        )
                        injectDetectionAndShieldObserver(view)
                        captureCookiesForUrl(url, view?.title.orEmpty(), view?.settings?.userAgentString.orEmpty())
                    }
                }
            }

            if (!_snapshot.value.isOnStartPage) {
                loadUrl(_snapshot.value.currentUrl)
            }
        }

        retainedWebView = wv
        _snapshot.value = _snapshot.value.copy(isHibernated = false)
        return wv
    }

    private fun captureCookiesForUrl(url: String, title: String, rawUa: String) {
        val host = BrowserWebBridge.extractHost(url).orEmpty()
        val ua = if (desktopModeEnabled) {
            CloudflareSessionManager.DEFAULT_DESKTOP_UA
        } else {
            CloudflareSessionManager.cleanWebViewUserAgent(rawUa)
        }
        val titleLow = title.lowercase()
        val isChallengePage = titleLow.contains("just a moment") || titleLow.contains("attention required")

        when {
            CloudflareSessionManager.isShinigamiHost(host) || url.lowercase().contains("shinigami") -> {
                val merged = BrowserWebBridge.readMergedCookies(url, "https://s2.shinigami.mx/")
                if ((!isChallengePage || merged.contains("cf_clearance=")) && merged.isNotBlank()) {
                    onShinigamiCookies?.invoke(merged, ua)
                }
            }
            CloudflareSessionManager.isVoratoonSiteHost(host) -> {
                val merged = BrowserWebBridge.readMergedCookies(url, "https://voratoon.co/", "https://voratoon.me/")
                if ((!isChallengePage || merged.contains("cf_clearance=")) && (merged.isNotBlank() || ua.isNotBlank())) {
                    onSourceCookies?.invoke(host, merged, ua)
                }
            }
            CloudflareSessionManager.isVoratoonCdnHost(host) -> {
                val merged = BrowserWebBridge.readMergedCookies(url, "https://cdn.voratoon.com/")
                if ((!isChallengePage || merged.contains("cf_clearance=")) && merged.isNotBlank()) {
                    onSourceCookies?.invoke(host, merged, ua)
                }
            }
            host.contains("nhentai") || host.contains("doujin") || host.contains("komiku.to") -> {
                val merged = BrowserWebBridge.readMergedCookies(url)
                if (merged.isNotBlank()) {
                    onSourceCookies?.invoke(host, merged, ua)
                }
            }
        }
    }

    fun dismissOAuthPopup() {
        _oauthPopup.value = null
    }

    fun setAdShieldEnabled(enabled: Boolean) {
        shieldEnabled = enabled
        _snapshot.value = _snapshot.value.copy(adShieldEnabled = enabled)
        retainedWebView?.let { pushShieldStateToJs(it) }
    }

    fun setDesktopMode(enabled: Boolean) {
        desktopModeEnabled = enabled
        _snapshot.value = _snapshot.value.copy(desktopMode = enabled)
        val wv = retainedWebView ?: return
        wv.settings.apply {
            userAgentString = if (enabled) {
                CloudflareSessionManager.DEFAULT_DESKTOP_UA
            } else {
                defaultMobileUa
            }
            useWideViewPort = true
            loadWithOverviewMode = true
        }
        if (!_snapshot.value.isOnStartPage) {
            wv.reload()
        }
    }

    fun openStartPage() {
        _snapshot.value = _snapshot.value.copy(
            isOnStartPage = true,
            findActive = false
        )
    }

    fun resumeWebPage() {
        _snapshot.value = _snapshot.value.copy(isOnStartPage = false)
        val wv = retainedWebView ?: return
        if (wv.url.isNullOrBlank()) {
            wv.loadUrl(_snapshot.value.currentUrl)
        }
    }

    fun toggleFindInPage(open: Boolean) {
        _snapshot.value = _snapshot.value.copy(
            findActive = open,
            findQuery = if (open) _snapshot.value.findQuery else "",
            findMatchIndex = 0,
            findMatchCount = 0
        )
        if (!open) {
            retainedWebView?.clearMatches()
        }
    }

    fun updateFindQuery(query: String) {
        _snapshot.value = _snapshot.value.copy(findQuery = query)
        val wv = retainedWebView ?: return
        if (query.isBlank()) {
            wv.clearMatches()
            _snapshot.value = _snapshot.value.copy(findMatchIndex = 0, findMatchCount = 0)
        } else {
            wv.findAllAsync(query)
        }
    }

    fun findNext(forward: Boolean) {
        retainedWebView?.findNext(forward)
    }

    fun clearBlockedToast() {
        _snapshot.value = _snapshot.value.copy(lastBlockedMessage = null)
    }

    fun clearSiteCookiesFromWebView(host: String) {
        runCatching {
            val cm = CookieManager.getInstance()
            val urls = when {
                CloudflareSessionManager.isVoratoonCdnHost(host) -> listOf("https://cdn.voratoon.com/")
                CloudflareSessionManager.isVoratoonSiteHost(host) -> listOf("https://voratoon.co/", "https://voratoon.me/")
                CloudflareSessionManager.isShinigamiHost(host) -> listOf("https://s2.shinigami.mx/")
                else -> listOf("https://$host/")
            }
            urls.forEach { targetUrl ->
                val domainCookie = cm.getCookie(targetUrl).orEmpty()
                domainCookie.split(";").map { it.trim().substringBefore("=") }.filter { it.isNotBlank() }.forEach { name ->
                    cm.setCookie(targetUrl, "$name=; Max-Age=0; path=/")
                }
            }
            cm.flush()
        }
    }

    fun inspectAllSiteCookies(
        cloudflareSessionManager: CloudflareSessionManager
    ) {
        val currentUa = retainedWebView?.settings?.userAgentString?.let {
            CloudflareSessionManager.cleanWebViewUserAgent(it)
        }.orEmpty().ifBlank { CloudflareSessionManager.DEFAULT_MOBILE_UA }

        val targets = listOf(
            Triple("s2.shinigami.mx", "Shinigami", arrayOf("https://s2.shinigami.mx/")),
            Triple("voratoon.co", "Voratoon", arrayOf("https://voratoon.co/", "https://voratoon.me/")),
            Triple("cdn.voratoon.com", "Voratoon CDN", arrayOf("https://cdn.voratoon.com/")),
            Triple("nhentai.net", "nhentai", arrayOf("https://nhentai.net/")),
            Triple("doujin.desu.xxx", "DoujinDesu", arrayOf("https://doujin.desu.xxx/")),
            Triple("komiku.to", "Komiku", arrayOf("https://komiku.to/"))
        )
        targets.forEach { (host, label, urls) ->
            val liveCookie = BrowserWebBridge.readMergedCookies(*urls)
            val savedCookie = cloudflareSessionManager.getCookieForHost(host)
            val merged = listOf(liveCookie, savedCookie)
                .filter { it.isNotBlank() }
                .flatMap { it.split(";") }
                .map { it.trim() }
                .filter { it.contains("=") }
                .distinct()
                .joinToString("; ")
            val ua = cloudflareSessionManager.getUserAgentForHost(host).ifBlank {
                if (host != "cdn.voratoon.com") currentUa else ""
            }
            cloudflareSessionManager.recordObservedHostCookies(host, label, merged, ua)
        }
    }

    fun detachFromHost(hibernateAfterMinutes: Int = 0) {
        flushCookies()
        retainedWebView?.let { wv ->
            (wv.parent as? ViewGroup)?.removeView(wv)
            wv.onPause()
        }
        contextWrapper?.baseContext = applicationContext
        scheduleIdleHibernate(hibernateAfterMinutes)
    }

    fun cancelIdleHibernate() {
        hibernateRunnable?.let { mainHandler.removeCallbacks(it) }
        hibernateRunnable = null
    }

    fun scheduleIdleHibernate(minutes: Int) {
        cancelIdleHibernate()
        if (minutes <= 0 || retainedWebView == null) return
        val runnable = Runnable { hibernateNow() }
        hibernateRunnable = runnable
        mainHandler.postDelayed(runnable, minutes * 60_000L)
    }

    fun hibernateNow() {
        cancelIdleHibernate()
        val wv = retainedWebView ?: return
        flushCookies()
        val preservedUrl = wv.url?.takeIf { it.isNotBlank() } ?: _snapshot.value.currentUrl
        runCatching {
            wv.stopLoading()
            wv.onPause()
            (wv.parent as? ViewGroup)?.removeView(wv)
            wv.removeAllViews()
            wv.destroy()
        }
        retainedWebView = null
        contextWrapper = null
        cdnImageWebView?.let { cdnWv ->
            runCatching {
                cdnWv.stopLoading()
                cdnWv.loadUrl("about:blank")
                cdnWv.removeAllViews()
                cdnWv.destroy()
            }
        }
        cdnImageWebView = null
        _snapshot.value = _snapshot.value.copy(
            currentUrl = preservedUrl,
            progress = 0,
            isHibernated = true
        )
    }

    fun loadUrl(url: String, approveHost: Boolean = false) {
        if (approveHost) {
            BrowserWebBridge.extractHost(url)?.let { host ->
                userApprovedHosts.add(host)
            }
        }
        flushCookies()
        updateUrlState(
            url = url,
            clearHint = true,
            canGoBack = retainedWebView?.canGoBack() == true,
            canGoForward = retainedWebView?.canGoForward() == true,
            exitStartPage = true
        )
        retainedWebView?.loadUrl(url)
    }

    fun openSourceSite(source: String, defaultHomeUrl: String, forceHome: Boolean = false) {
        val current = _snapshot.value.currentUrl.lowercase()
        val alreadyOnSite = !_snapshot.value.isOnStartPage && when (source) {
            MangaSource.SHINIGAMI -> current.contains("shinigami")
            MangaSource.NHENTAI -> current.contains("nhentai")
            MangaSource.DOUJINDESU -> current.contains("doujin")
            MangaSource.KOMIKU -> current.contains("komiku.to")
            MangaSource.VORATOON -> current.contains("voratoon.")
            else -> false
        }
        val target = if (forceHome || alreadyOnSite) defaultHomeUrl else (lastUrlBySource[source] ?: defaultHomeUrl)
        loadUrl(target, approveHost = true)
    }

    fun goBack() {
        val wv = retainedWebView
        if (!_snapshot.value.isOnStartPage && wv?.canGoBack() == true) {
            wv.goBack()
        } else {
            openStartPage()
        }
    }

    fun goForward() {
        retainedWebView?.goForward()
    }

    fun reloadOrStop() {
        if (_snapshot.value.isOnStartPage) return
        val wv = retainedWebView ?: return
        if (_snapshot.value.progress in 1..99) {
            wv.stopLoading()
        } else {
            flushCookies()
            wv.reload()
        }
    }

    fun flushCookies() {
        runCatching { CookieManager.getInstance().flush() }
    }

    private fun recordBlocked(message: String) {
        mainHandler.post {
            val prev = _snapshot.value
            _snapshot.value = prev.copy(
                blockedPopupCount = prev.blockedPopupCount + 1,
                lastBlockedMessage = message,
                lastBlockedNonce = System.nanoTime()
            )
        }
    }

    private fun updateUrlState(
        url: String,
        clearHint: Boolean,
        canGoBack: Boolean,
        canGoForward: Boolean,
        exitStartPage: Boolean = false
    ) {
        val prev = _snapshot.value
        val nextUrl = url.ifBlank { prev.currentUrl }
        val lower = nextUrl.lowercase()
        when {
            lower.contains("shinigami") -> lastUrlBySource[MangaSource.SHINIGAMI] = nextUrl
            lower.contains("nhentai") -> lastUrlBySource[MangaSource.NHENTAI] = nextUrl
            lower.contains("doujin") -> lastUrlBySource[MangaSource.DOUJINDESU] = nextUrl
            lower.contains("komiku.to") -> lastUrlBySource[MangaSource.KOMIKU] = nextUrl
            lower.contains("voratoon.") -> lastUrlBySource[MangaSource.VORATOON] = nextUrl
        }

        val hint = if (clearHint) "" else prev.canonicalOrApiHint
        val directTarget = UrlParser.detectTarget(nextUrl)
        val hintTarget = if (directTarget == null && hint.isNotBlank()) UrlParser.detectTarget(hint) else null
        val resolvedTarget = directTarget ?: hintTarget
        val resolvedUrl = if (directTarget != null) nextUrl else if (hintTarget != null) hint else nextUrl

        _snapshot.value = prev.copy(
            currentUrl = nextUrl,
            canonicalOrApiHint = hint,
            canGoBack = canGoBack,
            canGoForward = canGoForward,
            detectedTarget = resolvedTarget,
            detectedUrl = resolvedUrl,
            isOnStartPage = if (exitStartPage) false else prev.isOnStartPage
        )
    }

    private fun applyHint(hintUrl: String, title: String) {
        val prev = _snapshot.value
        val cleanedHint = UrlParser.clean(hintUrl)
        val directTarget = UrlParser.detectTarget(prev.currentUrl)
        val hintTarget = if (cleanedHint.isNotBlank()) UrlParser.detectTarget(cleanedHint) else null
        val bestTarget = directTarget ?: hintTarget
        val bestUrl = when {
            directTarget != null -> prev.currentUrl
            hintTarget != null -> cleanedHint
            else -> prev.currentUrl
        }

        _snapshot.value = prev.copy(
            canonicalOrApiHint = cleanedHint.ifBlank { prev.canonicalOrApiHint },
            pageTitle = title.ifBlank { prev.pageTitle },
            detectedTarget = bestTarget,
            detectedUrl = bestUrl
        )
    }

    suspend fun fetchUrlTextViaChromium(
        targetUrl: String,
        headers: Map<String, String> = emptyMap(),
        userAgentHint: String = "",
        timeoutMs: Long = 16_000L
    ): Pair<Int, String>? {
        if (!com.example.util.NetworkUtils.hasAnyInternetConnection(applicationContext)) {
            return null
        }
        val activeFetch = fetchSameOriginIfReady(targetUrl, headers, timeoutMs)
        if (activeFetch != null) {
            val (status, body) = activeFetch
            if (status in 200..299 && body.isNotBlank() &&
                !CloudflareSessionManager.looksLikeCfChallenge(body) &&
                !CloudflareSessionManager.looksLikeHardWafBlock(body)
            ) {
                return activeFetch
            }
            if (CloudflareSessionManager.looksLikeHardWafBlock(body)) {
                return VoratoonApiClient.HTTP_WAF_BLOCKED to body
            }
            if (status == 403 || CloudflareSessionManager.looksLikeCfChallenge(body)) {
                return 403 to body
            }
        }
        return fetchPageHtmlOffscreen(targetUrl, userAgentHint, timeoutMs)
    }

    private suspend fun fetchSameOriginIfReady(
        targetUrl: String,
        headers: Map<String, String>,
        timeoutMs: Long
    ): Pair<Int, String>? {
        val wv = retainedWebView ?: return null
        val targetHost = BrowserWebBridge.extractHost(targetUrl) ?: return null
        val targetRoot = BrowserWebBridge.rootDomain(targetHost)

        val reqId = UUID.randomUUID().toString()
        val deferred = CompletableDeferred<Pair<Int, String>>()
        pendingWebViewFetches[reqId] = deferred

        val safeHeaders = JSONObject().apply {
            headers.forEach { (k, v) ->
                if (v.isNotBlank() &&
                    !k.equals("Cookie", ignoreCase = true) &&
                    !k.equals("User-Agent", ignoreCase = true) &&
                    !k.equals("Referer", ignoreCase = true)
                ) {
                    put(k, v)
                }
            }
        }.toString()

        mainHandler.post {
            val curHost = BrowserWebBridge.extractHost(wv.url.orEmpty())
            val curRoot = curHost?.let(BrowserWebBridge::rootDomain).orEmpty()
            val curTitle = wv.title.orEmpty().lowercase()
            if (curRoot != targetRoot || curTitle.contains("just a moment") || curTitle.contains("attention required")) {
                pendingWebViewFetches.remove(reqId)
                deferred.complete(-1 to "")
                return@post
            }
            val qUrl = JSONObject.quote(targetUrl)
            val qId = JSONObject.quote(reqId)
            val js = """
                (function() {
                  var id = $qId;
                  fetch($qUrl, {
                    method: 'GET',
                    credentials: 'include',
                    headers: $safeHeaders
                  }).then(function(res) {
                    return res.text().then(function(txt) {
                      if (window.${BrowserWebBridge.BRIDGE_NAME} && window.${BrowserWebBridge.BRIDGE_NAME}.onFetchResult) {
                        window.${BrowserWebBridge.BRIDGE_NAME}.onFetchResult(id, res.status, txt || '');
                      }
                    });
                  }).catch(function(err) {
                    if (window.${BrowserWebBridge.BRIDGE_NAME} && window.${BrowserWebBridge.BRIDGE_NAME}.onFetchResult) {
                      window.${BrowserWebBridge.BRIDGE_NAME}.onFetchResult(id, -2, String(err));
                    }
                  });
                })();
            """.trimIndent()
            runCatching { wv.evaluateJavascript(js, null) }.onFailure { err ->
                pendingWebViewFetches.remove(reqId)
                deferred.complete(-3 to err.message.orEmpty())
            }
        }

        val result = withTimeoutOrNull(timeoutMs) { deferred.await() }
        pendingWebViewFetches.remove(reqId)
        return result?.takeIf { it.first > 0 }
    }

    private suspend fun fetchPageHtmlOffscreen(
        targetUrl: String,
        userAgentHint: String,
        timeoutMs: Long
    ): Pair<Int, String>? {
        val deferred = CompletableDeferred<Pair<Int, String>?>()
        var tempWv: WebView? = null
        var cancelled = false
        val startedAt = System.currentTimeMillis()

        fun cleanup() {
            mainHandler.post {
                tempWv?.let { wv ->
                    runCatching {
                        wv.stopLoading()
                        wv.loadUrl("about:blank")
                        wv.removeAllViews()
                        wv.destroy()
                    }
                }
                tempWv = null
            }
        }

        mainHandler.post {
            try {
                val wv = WebView(applicationContext).apply {
                    val cm = CookieManager.getInstance()
                    cm.setAcceptCookie(true)
                    cm.setAcceptThirdPartyCookies(this, true)
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.cacheMode = WebSettings.LOAD_DEFAULT
                    settings.loadsImagesAutomatically = false
                    settings.blockNetworkImage = true
                    settings.allowFileAccess = false
                    settings.allowContentAccess = false
                    settings.userAgentString = CloudflareSessionManager.cleanWebViewUserAgent(
                        userAgentHint.ifBlank { settings.userAgentString }
                    )
                    webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                            val reqUrl = request?.url?.toString().orEmpty()
                            return !BrowserWebBridge.isAllowedNavigationHost(reqUrl, targetUrl, userApprovedHosts)
                        }
                    }
                }
                tempWv = wv
                wv.loadUrl(targetUrl)

                val poll = object : Runnable {
                    override fun run() {
                        if (cancelled || deferred.isCompleted) return
                        val elapsed = System.currentTimeMillis() - startedAt
                        val wvNow = tempWv ?: run {
                            deferred.complete(null)
                            return
                        }
                        wvNow.evaluateJavascript(
                            "(function(){return JSON.stringify({title:document.title||'',html:(document.documentElement&&document.documentElement.outerHTML)||''});})();"
                        ) { raw ->
                            if (cancelled || deferred.isCompleted) return@evaluateJavascript
                            val decoded = runCatching {
                                if (raw.isNullOrBlank() || raw == "null") null
                                else JSONTokener(raw).nextValue() as? String
                            }.getOrNull()
                            val obj = decoded?.let { runCatching { JSONObject(it) }.getOrNull() }
                            val title = obj?.optString("title").orEmpty()
                            val html = obj?.optString("html").orEmpty()
                            val isWaf = CloudflareSessionManager.looksLikeHardWafBlock(title) ||
                                CloudflareSessionManager.looksLikeHardWafBlock(html.take(2500))
                            val isCf = !isWaf && (
                                CloudflareSessionManager.looksLikeCfChallenge(title) ||
                                    CloudflareSessionManager.looksLikeCfChallenge(html.take(2500))
                                )

                            when {
                                isWaf && elapsed >= 1_200L -> {
                                    deferred.complete(VoratoonApiClient.HTTP_WAF_BLOCKED to html)
                                }
                                !isWaf && !isCf && html.length > 500 && (html.contains("__next_f") || elapsed >= 1_800L) -> {
                                    AppDebugLogger.info(
                                        tag = "ChromiumFetch",
                                        message = "Offscreen HTML OK (${html.length} char, ${elapsed}ms)",
                                        details = "url=$targetUrl"
                                    )
                                    deferred.complete(200 to html)
                                }
                                isCf && elapsed >= 4_500L -> {
                                    deferred.complete(403 to html)
                                }
                                elapsed >= timeoutMs -> {
                                    deferred.complete(if (isWaf) (VoratoonApiClient.HTTP_WAF_BLOCKED to html) else if (isCf) (403 to html) else null)
                                }
                                else -> mainHandler.postDelayed(this, 450L)
                            }
                        }
                    }
                }
                mainHandler.postDelayed(poll, 700L)
            } catch (e: Exception) {
                AppDebugLogger.error("ChromiumFetch", "Gagal membuat offscreen WebView: ${e.message}", "url=$targetUrl")
                deferred.complete(null)
            }
        }

        return try {
            withTimeoutOrNull(timeoutMs + 1_500L) { deferred.await() }
        } finally {
            cancelled = true
            cleanup()
        }
    }

    /**
     * Fetches image bytes through Chromium's TLS/HTTP2/Cookie stack cleanly.
     * Detects hard WAF blocks ("Sorry, you have been blocked") immediately so the app
     * never triggers CloudflareSolverSheet on an unsolvable WAF screen.
     */
    suspend fun fetchImageBytesViaChromium(
        imageUrl: String,
        referer: String? = "https://voratoon.co/",
        userAgentHint: String = "",
        timeoutMs: Long = 16_000L
    ): Pair<Int, ByteArray?>? = cdnImageMutex.withLock {
        val targetHost = BrowserWebBridge.extractHost(imageUrl) ?: return@withLock null
        val ready = ensureCdnOriginReady(
            imageUrl = imageUrl,
            targetHost = targetHost,
            referer = referer,
            userAgentHint = userAgentHint,
            timeoutMs = 8_000L
        )
        if (ready == VoratoonApiClient.HTTP_WAF_BLOCKED) {
            return@withLock VoratoonApiClient.HTTP_WAF_BLOCKED to null
        }
        if (ready == 403) {
            return@withLock 403 to null
        }
        if (ready !in 200..299) {
            return@withLock null
        }

        val firstFetch = executeCdnSameOriginFetch(imageUrl, timeoutMs)
        if (firstFetch != null && firstFetch.first in 200..299 && firstFetch.second != null) {
            return@withLock firstFetch
        }

        val navAndRead = loadDirectImageAndReadBytes(imageUrl, referer, timeoutMs)
        if (navAndRead != null) {
            return@withLock navAndRead
        }
        firstFetch
    }

    @SuppressLint("SetJavaScriptEnabled", "JavascriptInterface")
    private fun obtainOrCreateCdnWebView(userAgentHint: String): WebView {
        val cleanUa = CloudflareSessionManager.cleanWebViewUserAgent(userAgentHint)
        val existing = cdnImageWebView
        if (existing != null) {
            if (cleanUa.isNotBlank() && existing.settings.userAgentString != cleanUa) {
                existing.settings.userAgentString = cleanUa
            }
            return existing
        }
        return WebView(applicationContext).apply {
            val cm = CookieManager.getInstance()
            cm.setAcceptCookie(true)
            cm.setAcceptThirdPartyCookies(this, true)
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.cacheMode = WebSettings.LOAD_DEFAULT
            settings.loadsImagesAutomatically = true
            settings.blockNetworkImage = false
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            settings.userAgentString = CloudflareSessionManager.cleanWebViewUserAgent(
                userAgentHint.ifBlank { settings.userAgentString }
            )
            addJavascriptInterface(ReaderUrlBridge(), BrowserWebBridge.BRIDGE_NAME)
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                    val reqUrl = request?.url?.toString().orEmpty()
                    return !BrowserWebBridge.isAllowedNavigationHost(reqUrl, "https://voratoon.co/", userApprovedHosts)
                }
            }
        }.also { cdnImageWebView = it }
    }

    private suspend fun ensureCdnOriginReady(
        imageUrl: String,
        targetHost: String,
        referer: String?,
        userAgentHint: String,
        timeoutMs: Long
    ): Int {
        val deferred = CompletableDeferred<Int>()
        val startedAt = System.currentTimeMillis()
        var cancelled = false

        mainHandler.post {
            try {
                val wv = obtainOrCreateCdnWebView(userAgentHint)
                val curHost = BrowserWebBridge.extractHost(wv.url.orEmpty())
                val curTitle = wv.title.orEmpty()
                if (curHost == targetHost &&
                    !CloudflareSessionManager.looksLikeCfChallenge(curTitle) &&
                    !CloudflareSessionManager.looksLikeHardWafBlock(curTitle)
                ) {
                    deferred.complete(200)
                    return@post
                }
                val extraHeaders = buildMap {
                    if (!referer.isNullOrBlank()) put("Referer", referer)
                }
                if (extraHeaders.isNotEmpty()) wv.loadUrl(imageUrl, extraHeaders) else wv.loadUrl(imageUrl)

                val poll = object : Runnable {
                    override fun run() {
                        if (cancelled || deferred.isCompleted) return
                        val elapsed = System.currentTimeMillis() - startedAt
                        wv.evaluateJavascript(
                            "(function(){return JSON.stringify({host:location.hostname||'',title:document.title||'',text:((document.body&&document.body.innerText)||'').slice(0,500),hasImg:(document.images&&document.images.length>0&&document.images[0].naturalWidth>0)});})();"
                        ) { raw ->
                            if (cancelled || deferred.isCompleted) return@evaluateJavascript
                            val decoded = runCatching {
                                if (raw.isNullOrBlank() || raw == "null") null
                                else JSONTokener(raw).nextValue() as? String
                            }.getOrNull()
                            val obj = decoded?.let { runCatching { JSONObject(it) }.getOrNull() }
                            val host = obj?.optString("host").orEmpty().lowercase()
                            val title = obj?.optString("title").orEmpty()
                            val text = obj?.optString("text").orEmpty()
                            val hasImg = obj?.optBoolean("hasImg", false) == true
                            val isWaf = CloudflareSessionManager.looksLikeHardWafBlock(title) ||
                                CloudflareSessionManager.looksLikeHardWafBlock(text)
                            val isCf = !isWaf && (
                                CloudflareSessionManager.looksLikeCfChallenge(title) ||
                                    CloudflareSessionManager.looksLikeCfChallenge(text)
                                )

                            when {
                                isWaf -> {
                                    deferred.complete(VoratoonApiClient.HTTP_WAF_BLOCKED)
                                }
                                hasImg || (host == targetHost && !isCf && elapsed >= 600L) -> {
                                    flushCookies()
                                    val cdnCookie = CookieManager.getInstance().getCookie("https://$targetHost/").orEmpty()
                                    val ua = CloudflareSessionManager.cleanWebViewUserAgent(wv.settings.userAgentString)
                                    if (cdnCookie.isNotBlank() || ua.isNotBlank()) {
                                        onSourceCookies?.invoke(targetHost, cdnCookie, ua)
                                    }
                                    deferred.complete(200)
                                }
                                isCf && elapsed >= 5_500L -> {
                                    deferred.complete(403)
                                }
                                elapsed >= timeoutMs -> {
                                    deferred.complete(if (isWaf) VoratoonApiClient.HTTP_WAF_BLOCKED else if (isCf) 403 else -1)
                                }
                                else -> mainHandler.postDelayed(this, 350L)
                            }
                        }
                    }
                }
                mainHandler.postDelayed(poll, 450L)
            } catch (e: Exception) {
                AppDebugLogger.error("ChromiumImg", "Gagal warmup CDN WebView: ${e.message}", "url=$imageUrl")
                deferred.complete(-1)
            }
        }

        return try {
            withTimeoutOrNull(timeoutMs + 1_000L) { deferred.await() } ?: -1
        } finally {
            cancelled = true
        }
    }

    private suspend fun executeCdnSameOriginFetch(
        imageUrl: String,
        timeoutMs: Long
    ): Pair<Int, ByteArray?>? {
        val reqId = UUID.randomUUID().toString()
        val deferred = CompletableDeferred<Pair<Int, ByteArray?>>()
        pendingWebViewImages[reqId] = deferred

        mainHandler.post {
            val wv = cdnImageWebView
            if (wv == null) {
                pendingWebViewImages.remove(reqId)
                deferred.complete(-1 to null)
                return@post
            }
            val qUrl = JSONObject.quote(imageUrl)
            val qId = JSONObject.quote(reqId)
            val bridge = BrowserWebBridge.BRIDGE_NAME
            val js = """
                (function() {
                  var id = $qId;
                  fetch($qUrl, {
                    method: 'GET',
                    credentials: 'include',
                    cache: 'force-cache'
                  }).then(function(res) {
                    var ct = (res.headers && res.headers.get('content-type')) || '';
                    if (!res.ok) {
                      if (window.$bridge) window.$bridge.onImageError(id, res.status, 'HTTP ' + res.status);
                      return;
                    }
                    if (ct && ct.toLowerCase().indexOf('image/') !== 0 && ct.toLowerCase().indexOf('octet-stream') === -1) {
                      return res.text().then(function(t) {
                        var statusOut = /sorry, you have been blocked|unable to access/i.test(t || '') ? ${VoratoonApiClient.HTTP_WAF_BLOCKED} : 403;
                        if (window.$bridge) window.$bridge.onImageError(id, statusOut, 'non-image:' + ct + ' ' + (t || '').slice(0, 100));
                      });
                    }
                    return res.arrayBuffer().then(function(buf) {
                      var bytes = new Uint8Array(buf);
                      var bin = '';
                      var chunk = 0x8000;
                      for (var i = 0; i < bytes.length; i += chunk) {
                        bin += String.fromCharCode.apply(null, bytes.subarray(i, i + chunk));
                      }
                      if (window.$bridge) window.$bridge.onImageBytes(id, res.status, ct, btoa(bin));
                    });
                  }).catch(function(err) {
                    if (window.$bridge) window.$bridge.onImageError(id, -2, String(err));
                  });
                })();
            """.trimIndent()
            runCatching { wv.evaluateJavascript(js, null) }.onFailure {
                pendingWebViewImages.remove(reqId)
                deferred.complete(-3 to null)
            }
        }

        val res = withTimeoutOrNull(timeoutMs) { deferred.await() }
        pendingWebViewImages.remove(reqId)
        return res
    }

    private suspend fun loadDirectImageAndReadBytes(
        imageUrl: String,
        referer: String?,
        timeoutMs: Long
    ): Pair<Int, ByteArray?>? {
        val deferred = CompletableDeferred<Pair<Int, ByteArray?>?>()
        val startedAt = System.currentTimeMillis()
        var cancelled = false

        mainHandler.post {
            val wv = cdnImageWebView ?: run {
                deferred.complete(null)
                return@post
            }
            val extraHeaders = buildMap {
                if (!referer.isNullOrBlank()) put("Referer", referer)
            }
            if (extraHeaders.isNotEmpty()) wv.loadUrl(imageUrl, extraHeaders) else wv.loadUrl(imageUrl)

            val poll = object : Runnable {
                override fun run() {
                    if (cancelled || deferred.isCompleted) return
                    val elapsed = System.currentTimeMillis() - startedAt
                    wv.evaluateJavascript(
                        """
                        (function() {
                          var t = (document.title || '') + ' ' + ((document.body && document.body.innerText) || '').slice(0, 400);
                          if (/sorry, you have been blocked|unable to access|error 1020|error 1010/i.test(t)) return 'WAF';
                          if (/just a moment|attention required|cf-chl/i.test(t)) return 'CF';
                          var img = document.images && document.images[0];
                          if (!img || !img.complete || img.naturalWidth <= 0) return 'WAIT';
                          try {
                            var c = document.createElement('canvas');
                            c.width = img.naturalWidth;
                            c.height = img.naturalHeight;
                            c.getContext('2d').drawImage(img, 0, 0);
                            return 'DATA:' + c.toDataURL('image/webp', 0.95);
                          } catch (e) {
                            return 'ERR:' + String(e);
                          }
                        })();
                        """.trimIndent()
                    ) { raw ->
                        if (cancelled || deferred.isCompleted) return@evaluateJavascript
                        val decoded = runCatching {
                            if (raw.isNullOrBlank() || raw == "null") ""
                            else (JSONTokener(raw).nextValue() as? String).orEmpty()
                        }.getOrDefault("")
                        when {
                            decoded == "WAF" -> deferred.complete(VoratoonApiClient.HTTP_WAF_BLOCKED to null)
                            decoded.startsWith("DATA:") -> {
                                val b64 = decoded.substringAfter("base64,", "")
                                val bytes = if (b64.isNotBlank()) runCatching { Base64.decode(b64, Base64.DEFAULT) }.getOrNull() else null
                                if (bytes != null && ImageValidator.hasValidImageMagicBytes(bytes)) {
                                    deferred.complete(200 to bytes)
                                } else {
                                    deferred.complete(null)
                                }
                            }
                            decoded == "CF" && elapsed >= 5_500L -> deferred.complete(403 to null)
                            decoded.startsWith("ERR:") || elapsed >= timeoutMs -> deferred.complete(null)
                            else -> mainHandler.postDelayed(this, 250L)
                        }
                    }
                }
            }
            mainHandler.postDelayed(poll, 350L)
        }

        return try {
            withTimeoutOrNull(timeoutMs + 500L) { deferred.await() }
        } finally {
            cancelled = true
        }
    }

    private fun pushShieldStateToJs(view: WebView) {
        val flag = if (shieldEnabled) "true" else "false"
        runCatching {
            view.evaluateJavascript(
                "window.__readerShieldEnabled = $flag; if ($flag && window.__readerCleanFloatingAds) window.__readerCleanFloatingAds();",
                null
            )
        }
    }

    private fun injectDetectionAndShieldObserver(view: WebView?) {
        view ?: return
        val flag = if (shieldEnabled) "true" else "false"
        runCatching {
            view.evaluateJavascript("window.__readerShieldEnabled = $flag;\n${BrowserWebBridge.SPA_AND_SHIELD_JS}", null)
        }
    }

    private inner class ReaderUrlBridge {
        @JavascriptInterface
        fun onUrlChanged(url: String?, title: String?) {
            if (url.isNullOrBlank()) return
            mainHandler.post {
                val wv = retainedWebView
                updateUrlState(
                    url = url,
                    clearHint = url != _snapshot.value.currentUrl,
                    canGoBack = wv?.canGoBack() == true,
                    canGoForward = wv?.canGoForward() == true
                )
                if (!title.isNullOrBlank()) {
                    _snapshot.value = _snapshot.value.copy(pageTitle = title)
                }
            }
        }

        @JavascriptInterface
        fun onMetaHint(hintUrl: String?, title: String?) {
            if (hintUrl.isNullOrBlank() && title.isNullOrBlank()) return
            mainHandler.post { applyHint(hintUrl.orEmpty(), title.orEmpty()) }
        }

        @JavascriptInterface
        fun onAdBlocked(reason: String?) {
            recordBlocked(reason?.takeIf { it.isNotBlank() } ?: "Iklan popup diblokir")
        }

        @JavascriptInterface
        fun onFetchResult(reqId: String?, status: Int, body: String?) {
            if (reqId.isNullOrBlank()) return
            pendingWebViewFetches.remove(reqId)?.complete(status to body.orEmpty())
        }

        @JavascriptInterface
        fun onImageBytes(reqId: String?, status: Int, mime: String?, base64Data: String?) {
            if (reqId.isNullOrBlank()) return
            val bytes = if (!base64Data.isNullOrBlank()) {
                runCatching { Base64.decode(base64Data, Base64.DEFAULT) }.getOrNull()
            } else null
            pendingWebViewImages.remove(reqId)?.complete(status to bytes)
        }

        @JavascriptInterface
        fun onImageError(reqId: String?, status: Int, detail: String?) {
            if (reqId.isNullOrBlank()) return
            AppDebugLogger.warn("ChromiumImg", "WebView fetch gagal: HTTP $status", detail.orEmpty())
            pendingWebViewImages.remove(reqId)?.complete(status to null)
        }
    }

    companion object {
        const val DEFAULT_HOME_URL = "https://s2.shinigami.mx/"
    }
}
