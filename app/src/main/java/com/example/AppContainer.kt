package com.example

import android.content.Context
import com.example.data.local.LocalZipComicStorage
import com.example.data.local.PreferencesStore
import com.example.data.local.ShinigamiDatabase
import com.example.data.local.ShinigamiLibraryStorage
import com.example.data.remote.CloudflareInterceptor
import com.example.data.remote.CloudflareSessionManager
import com.example.data.remote.DoujinDesuApiClient
import com.example.data.remote.IsolatedCookieJar
import com.example.data.remote.KomikuApiClient
import com.example.data.remote.MangaSource
import com.example.data.remote.NhentaiApiClient
import com.example.data.remote.ShinigamiApiClient
import com.example.data.remote.SourceCircuitBreaker
import com.example.data.remote.SourceHeaderInterceptor
import com.example.data.remote.SourceHttpClientFactory
import com.example.data.remote.SourceImageDownloader
import com.example.data.remote.VoratoonApiClient
import com.example.data.repository.LocalComicRepository
import com.example.data.repository.MangaRepository
import com.example.service.DownloadEngine
import com.squareup.moshi.Moshi
import okhttp3.OkHttpClient

/**
 * Lean manual DI container for instant cold start without reflection or Hilt overhead.
 */
class AppContainer(context: Context) {
    private val appContext = context.applicationContext

    val moshi: Moshi by lazy { Moshi.Builder().build() }
    val preferencesStore: PreferencesStore by lazy { PreferencesStore(appContext) }
    val database: ShinigamiDatabase by lazy { ShinigamiDatabase.create(appContext) }
    val storage: ShinigamiLibraryStorage by lazy { ShinigamiLibraryStorage(appContext, moshi) }
    val localComicStorage: LocalZipComicStorage by lazy { LocalZipComicStorage(appContext, moshi) }
    val cloudflareSessionManager: CloudflareSessionManager by lazy {
        CloudflareSessionManager(preferencesStore)
    }
    val cloudSyncRepository: com.example.data.remote.CloudSyncRepository by lazy {
        com.example.data.remote.CloudSyncRepository(appContext)
    }
    val browserSessionManager: com.example.ui.browser.BrowserSessionManager by lazy {
        com.example.ui.browser.BrowserSessionManager(appContext)
    }
    val startupUpdateCheckTriggered = java.util.concurrent.atomic.AtomicBoolean(false)

    fun hasInternetConnection(): Boolean =
        com.example.util.NetworkUtils.hasAnyInternetConnection(appContext)

    private val sharedConnectionPool: okhttp3.ConnectionPool by lazy {
        okhttp3.ConnectionPool(28, 3, java.util.concurrent.TimeUnit.MINUTES)
    }

    val shinigamiOkHttpClient: OkHttpClient by lazy {
        SourceHttpClientFactory.buildClient(
            maxRequests = 32,
            maxRequestsPerHost = 16,
            cookieJar = IsolatedCookieJar(),
            interceptor = CloudflareInterceptor(cloudflareSessionManager),
            connectionPool = sharedConnectionPool
        )
    }

    val nhentaiOkHttpClient: OkHttpClient by lazy {
        SourceHttpClientFactory.buildClient(
            maxRequests = 32,
            maxRequestsPerHost = 16,
            cookieJar = IsolatedCookieJar(),
            interceptor = SourceHeaderInterceptor { NhentaiApiClient.defaultHeaders() },
            connectionPool = sharedConnectionPool
        )
    }

    val doujinDesuOkHttpClient: OkHttpClient by lazy {
        SourceHttpClientFactory.buildClient(
            maxRequests = 32,
            maxRequestsPerHost = 16,
            cookieJar = IsolatedCookieJar(),
            interceptor = SourceHeaderInterceptor { DoujinDesuApiClient.defaultHeaders() },
            connectionPool = sharedConnectionPool
        )
    }

    val komikuOkHttpClient: OkHttpClient by lazy {
        SourceHttpClientFactory.buildClient(
            maxRequests = 32,
            maxRequestsPerHost = 16,
            cookieJar = IsolatedCookieJar(),
            interceptor = SourceHeaderInterceptor { KomikuApiClient.baseHeaders() },
            connectionPool = sharedConnectionPool
        )
    }

    val voratoonOkHttpClient: OkHttpClient by lazy {
        SourceHttpClientFactory.buildClient(
            maxRequests = 32,
            maxRequestsPerHost = 16,
            cookieJar = IsolatedCookieJar(),
            interceptor = SourceHeaderInterceptor { VoratoonApiClient.baseHeaders() },
            connectionPool = sharedConnectionPool
        )
    }

    val coilOkHttpClient: OkHttpClient by lazy {
        SourceHttpClientFactory.buildClient(
            maxRequests = 24,
            maxRequestsPerHost = 12,
            cookieJar = IsolatedCookieJar(),
            connectionPool = sharedConnectionPool
        )
    }

    val shinigamiCircuitBreaker: SourceCircuitBreaker by lazy {
        SourceCircuitBreaker(MangaSource.SHINIGAMI)
    }

    val nhentaiCircuitBreaker: SourceCircuitBreaker by lazy {
        SourceCircuitBreaker(MangaSource.NHENTAI)
    }

    val doujinDesuCircuitBreaker: SourceCircuitBreaker by lazy {
        SourceCircuitBreaker(MangaSource.DOUJINDESU)
    }

    val komikuCircuitBreaker: SourceCircuitBreaker by lazy {
        SourceCircuitBreaker(MangaSource.KOMIKU)
    }

    val voratoonCircuitBreaker: SourceCircuitBreaker by lazy {
        SourceCircuitBreaker(MangaSource.VORATOON)
    }

    val apiClient: ShinigamiApiClient by lazy {
        ShinigamiApiClient(
            okHttpClient = shinigamiOkHttpClient,
            moshi = moshi,
            cloudflareSessionManager = cloudflareSessionManager,
            circuitBreaker = shinigamiCircuitBreaker,
            imageDownloader = SourceImageDownloader(
                sourceId = MangaSource.SHINIGAMI,
                okHttpClient = shinigamiOkHttpClient,
                circuitBreaker = shinigamiCircuitBreaker,
                cloudflareSessionManager = cloudflareSessionManager
            )
        )
    }

    val nhentaiApiClient: NhentaiApiClient by lazy {
        NhentaiApiClient(
            okHttpClient = nhentaiOkHttpClient,
            circuitBreaker = nhentaiCircuitBreaker,
            imageDownloader = SourceImageDownloader(
                sourceId = MangaSource.NHENTAI,
                okHttpClient = nhentaiOkHttpClient,
                circuitBreaker = nhentaiCircuitBreaker
            )
        )
    }

    val doujinDesuApiClient: DoujinDesuApiClient by lazy {
        DoujinDesuApiClient(
            okHttpClient = doujinDesuOkHttpClient,
            circuitBreaker = doujinDesuCircuitBreaker,
            imageDownloader = SourceImageDownloader(
                sourceId = MangaSource.DOUJINDESU,
                okHttpClient = doujinDesuOkHttpClient,
                circuitBreaker = doujinDesuCircuitBreaker
            )
        )
    }

    val komikuApiClient: KomikuApiClient by lazy {
        KomikuApiClient(
            okHttpClient = komikuOkHttpClient,
            circuitBreaker = komikuCircuitBreaker,
            imageDownloader = SourceImageDownloader(
                sourceId = MangaSource.KOMIKU,
                okHttpClient = komikuOkHttpClient,
                circuitBreaker = komikuCircuitBreaker
            )
        )
    }

    val voratoonApiClient: VoratoonApiClient by lazy {
        VoratoonApiClient(
            okHttpClient = voratoonOkHttpClient,
            cloudflareSessionManager = cloudflareSessionManager,
            webFallbackFetcher = { url, headers ->
                if (!hasInternetConnection()) {
                    null
                } else {
                    browserSessionManager.fetchUrlTextViaChromium(
                        targetUrl = url,
                        headers = headers,
                        userAgentHint = cloudflareSessionManager.getUserAgentForHost("voratoon.co")
                    )
                }
            },
            webImageFallbackFetcher = { url, referer ->
                if (!hasInternetConnection()) {
                    null
                } else {
                    val host = runCatching { java.net.URI(url).host.orEmpty() }.getOrDefault("cdn.voratoon.com")
                    browserSessionManager.fetchImageBytesViaChromium(
                        imageUrl = url,
                        referer = referer,
                        userAgentHint = cloudflareSessionManager.getUserAgentForHost(host)
                    )
                }
            },
            circuitBreaker = voratoonCircuitBreaker,
            imageDownloader = SourceImageDownloader(
                sourceId = MangaSource.VORATOON,
                okHttpClient = voratoonOkHttpClient,
                circuitBreaker = voratoonCircuitBreaker,
                recordForbiddenAsBreakerFailure = false
            )
        )
    }

    val repository: MangaRepository by lazy {
        MangaRepository(
            database = database,
            api = apiClient,
            nhentaiApi = nhentaiApiClient,
            doujinDesuApi = doujinDesuApiClient,
            komikuApi = komikuApiClient,
            voratoonApi = voratoonApiClient,
            mangaDao = database.mangaDao(),
            chapterDao = database.chapterDao(),
            historyDao = database.historyDao(),
            downloadTaskDao = database.downloadTaskDao(),
            storage = storage
        )
    }

    val localComicRepository: LocalComicRepository by lazy {
        LocalComicRepository(
            dao = database.localComicDao(),
            storage = localComicStorage,
            database = database
        )
    }

    val downloadEngine: DownloadEngine by lazy {
        DownloadEngine(
            context = appContext,
            api = apiClient,
            nhentaiApi = nhentaiApiClient,
            doujinDesuApi = doujinDesuApiClient,
            komikuApi = komikuApiClient,
            voratoonApi = voratoonApiClient,
            storage = storage,
            chapterDao = database.chapterDao(),
            taskDao = database.downloadTaskDao(),
            repository = repository,
            preferencesStore = preferencesStore
        )
    }
}
