package com.example.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.shinigamiDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "shinigami_prefs"
)

enum class AppThemeMode(val label: String) {
    AMOLED("AMOLED"),
    DARK("Gelap"),
    LIGHT("Terang")
}

enum class ReaderMode(val label: String) {
    WEBTOON("Webtoon"),
    PAGED_RTL("Manga (RTL)"),
    PAGED_LTR("Komik (LTR)")
}

enum class EyeCareFilter(val label: String) {
    NONE("Normal"),
    WARM("Hangat"),
    EXTRA_DIM("Redup")
}

enum class ReaderMargin(val fraction: Float, val label: String) {
    FULL(0f, "Penuh"),
    MEDIUM(0.06f, "Sedang"),
    FOCUS(0.12f, "Fokus")
}

data class UserPreferences(
    val workerCount: Int = 8,
    val concurrentChapters: Int = 5,
    val autoCheckUpdatesOnStart: Boolean = true,
    val autoDownloadNewChapters: Boolean = false,
    val backgroundUpdateIntervalHours: Int = 0, // 0 = Mati, 6, 12, 24
    val customMangaShelves: Set<String> = emptySet(),
    val customLocalShelves: Set<String> = emptySet(),
    val themeMode: AppThemeMode = AppThemeMode.AMOLED,
    val readerMode: ReaderMode = ReaderMode.WEBTOON,
    val readerBrightness: Float = -1f, // -1f = ikut sistem
    val volumeKeyNav: Boolean = true,
    val lockRotation: Boolean = false,
    val autoNextChapter: Boolean = true,
    val autoNextChapterDelayMs: Int = 1000, // 300, 1000, 2000, 5000 ms
    val autoNextManhwa: Boolean = true,
    val chapterSortDescending: Boolean = true,
    val libraryGridView: Boolean = true,
    val eyeCareFilter: EyeCareFilter = EyeCareFilter.NONE,
    val readerMargin: ReaderMargin = ReaderMargin.FULL,
    val autoScrollSpeed: Float = 220f, // px/sec
    val tapZonesEnabled: Boolean = true,
    val localComicsFolderUri: String = "",
    val localComicsGridView: Boolean = true,
    val autoDeleteLocalZipAfterImport: Boolean = false,
    val wifiOnlyDownload: Boolean = false,
    val maxStorageLimitGb: Int = 0, // 0 = Tidak dibatasi
    val patternLockEnabled: Boolean = false,
    val patternHash: String = "",
    val patternSalt: String = "",
    val lockTimeoutSeconds: Int = 0, // 0 = Segera, 30, 60, 300
    val secureScreenEnabled: Boolean = false,
    val onboardingCompleted: Boolean = false,
    val catalogGuideCompleted: Boolean = false,
    val readerTourCompleted: Boolean = false,
    val browserAdShieldEnabled: Boolean = true,
    val browserHibernateMinutes: Int = 5, // 0 = Mati, 2, 5, 10
    val browserDesktopMode: Boolean = false,
    val blurNsfwCovers: Boolean = true,
    val browserSourcesPickerCompleted: Boolean = false,
    val enabledBrowserSources: Set<String> = DEFAULT_ENABLED_BROWSER_SOURCES,
    val browserBookmarksJson: String = "",
    val cfCookie: String = "",
    val cfUserAgent: String = "",
    val voratoonCookie: String = "",
    val voratoonUserAgent: String = "",
    val voratoonCdnCookie: String = "",
    val voratoonCdnUserAgent: String = ""
)

val DEFAULT_ENABLED_BROWSER_SOURCES: Set<String> = setOf("shinigami", "komiku", "voratoon")
val ALL_BROWSER_SOURCE_IDS: Set<String> = setOf("shinigami", "komiku", "voratoon", "nhentai", "doujindesu")
val NSFW_SOURCE_IDS: Set<String> = setOf("nhentai", "doujindesu")
val ALLOWED_AUTO_NEXT_DELAYS_MS: Set<Int> = setOf(300, 1000, 2000, 5000)

class PreferencesStore(private val context: Context) {
    private object Keys {
        val WORKER_COUNT = intPreferencesKey("worker_count")
        val CONCURRENT_CHAPTERS = intPreferencesKey("concurrent_chapters")
        val AUTO_CHECK_UPDATES_ON_START = booleanPreferencesKey("auto_check_updates_on_start")
        val AUTO_DOWNLOAD_NEW_CHAPTERS = booleanPreferencesKey("auto_download_new_chapters")
        val BG_UPDATE_INTERVAL_HOURS = intPreferencesKey("bg_update_interval_hours")
        val CUSTOM_MANGA_SHELVES = stringSetPreferencesKey("custom_manga_shelves")
        val CUSTOM_LOCAL_SHELVES = stringSetPreferencesKey("custom_local_shelves")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val READER_MODE = stringPreferencesKey("reader_mode")
        val READER_BRIGHTNESS = floatPreferencesKey("reader_brightness")
        val VOLUME_KEY_NAV = booleanPreferencesKey("volume_key_nav")
        val LOCK_ROTATION = booleanPreferencesKey("lock_rotation")
        val AUTO_NEXT_CHAPTER = booleanPreferencesKey("auto_next_chapter")
        val AUTO_NEXT_CHAPTER_DELAY_SEC = intPreferencesKey("auto_next_chapter_delay_sec")
        val AUTO_NEXT_CHAPTER_DELAY_MS = intPreferencesKey("auto_next_chapter_delay_ms")
        val AUTO_NEXT_MANHWA = booleanPreferencesKey("auto_next_manhwa")
        val CHAPTER_SORT_DESC = booleanPreferencesKey("chapter_sort_desc")
        val LIBRARY_GRID_VIEW = booleanPreferencesKey("library_grid_view")
        val EYE_CARE_FILTER = stringPreferencesKey("eye_care_filter")
        val READER_MARGIN = stringPreferencesKey("reader_margin")
        val AUTO_SCROLL_SPEED = floatPreferencesKey("auto_scroll_speed")
        val TAP_ZONES_ENABLED = booleanPreferencesKey("tap_zones_enabled")
        val LOCAL_COMICS_FOLDER_URI = stringPreferencesKey("local_comics_folder_uri")
        val LOCAL_COMICS_GRID_VIEW = booleanPreferencesKey("local_comics_grid_view")
        val AUTO_DELETE_LOCAL_ZIP = booleanPreferencesKey("auto_delete_local_zip")
        val WIFI_ONLY_DOWNLOAD = booleanPreferencesKey("wifi_only_download")
        val MAX_STORAGE_LIMIT_GB = intPreferencesKey("max_storage_limit_gb")
        val PATTERN_LOCK_ENABLED = booleanPreferencesKey("pattern_lock_enabled")
        val PATTERN_HASH = stringPreferencesKey("pattern_hash")
        val PATTERN_SALT = stringPreferencesKey("pattern_salt")
        val LOCK_TIMEOUT_SECONDS = intPreferencesKey("lock_timeout_seconds")
        val SECURE_SCREEN_ENABLED = booleanPreferencesKey("secure_screen_enabled")
        val ONBOARDING_COMPLETED = booleanPreferencesKey("onboarding_completed")
        val CATALOG_GUIDE_COMPLETED = booleanPreferencesKey("catalog_guide_completed")
        val READER_TOUR_COMPLETED = booleanPreferencesKey("reader_tour_completed")
        val BROWSER_AD_SHIELD_ENABLED = booleanPreferencesKey("browser_ad_shield_enabled")
        val BROWSER_HIBERNATE_MINUTES = intPreferencesKey("browser_hibernate_minutes")
        val BROWSER_DESKTOP_MODE = booleanPreferencesKey("browser_desktop_mode")
        val BLUR_NSFW_COVERS = booleanPreferencesKey("blur_nsfw_covers")
        val BROWSER_SOURCES_PICKER_COMPLETED = booleanPreferencesKey("browser_sources_picker_completed")
        val ENABLED_BROWSER_SOURCES = stringSetPreferencesKey("enabled_browser_sources")
        val BROWSER_BOOKMARKS_JSON = stringPreferencesKey("browser_bookmarks_json")
        val CF_COOKIE = stringPreferencesKey("cf_cookie")
        val CF_USER_AGENT = stringPreferencesKey("cf_user_agent")
        val VORATOON_COOKIE = stringPreferencesKey("voratoon_cookie")
        val VORATOON_USER_AGENT = stringPreferencesKey("voratoon_user_agent")
        val VORATOON_CDN_COOKIE = stringPreferencesKey("voratoon_cdn_cookie")
        val VORATOON_CDN_USER_AGENT = stringPreferencesKey("voratoon_cdn_user_agent")
    }

    val preferences: Flow<UserPreferences> = context.shinigamiDataStore.data.map { prefs ->
        UserPreferences(
            workerCount = (prefs[Keys.WORKER_COUNT] ?: 8).coerceIn(1, 16),
            concurrentChapters = (prefs[Keys.CONCURRENT_CHAPTERS] ?: 5).coerceIn(1, 5),
            autoCheckUpdatesOnStart = prefs[Keys.AUTO_CHECK_UPDATES_ON_START] ?: true,
            autoDownloadNewChapters = prefs[Keys.AUTO_DOWNLOAD_NEW_CHAPTERS] ?: false,
            backgroundUpdateIntervalHours = prefs[Keys.BG_UPDATE_INTERVAL_HOURS] ?: 0,
            customMangaShelves = prefs[Keys.CUSTOM_MANGA_SHELVES].orEmpty(),
            customLocalShelves = prefs[Keys.CUSTOM_LOCAL_SHELVES].orEmpty(),
            themeMode = runCatching {
                AppThemeMode.valueOf(prefs[Keys.THEME_MODE] ?: AppThemeMode.AMOLED.name)
            }.getOrDefault(AppThemeMode.AMOLED),
            readerMode = runCatching {
                ReaderMode.valueOf(prefs[Keys.READER_MODE] ?: ReaderMode.WEBTOON.name)
            }.getOrDefault(ReaderMode.WEBTOON),
            readerBrightness = prefs[Keys.READER_BRIGHTNESS] ?: -1f,
            volumeKeyNav = prefs[Keys.VOLUME_KEY_NAV] ?: true,
            lockRotation = prefs[Keys.LOCK_ROTATION] ?: false,
            autoNextChapter = prefs[Keys.AUTO_NEXT_CHAPTER] ?: true,
            autoNextChapterDelayMs = run {
                val explicitMs = prefs[Keys.AUTO_NEXT_CHAPTER_DELAY_MS]
                when {
                    explicitMs in ALLOWED_AUTO_NEXT_DELAYS_MS -> explicitMs!!
                    else -> when (prefs[Keys.AUTO_NEXT_CHAPTER_DELAY_SEC]) {
                        0 -> 300
                        2 -> 2000
                        5 -> 5000
                        else -> 1000
                    }
                }
            },
            autoNextManhwa = prefs[Keys.AUTO_NEXT_MANHWA] ?: true,
            chapterSortDescending = prefs[Keys.CHAPTER_SORT_DESC] ?: true,
            libraryGridView = prefs[Keys.LIBRARY_GRID_VIEW] ?: true,
            eyeCareFilter = runCatching {
                EyeCareFilter.valueOf(prefs[Keys.EYE_CARE_FILTER] ?: EyeCareFilter.NONE.name)
            }.getOrDefault(EyeCareFilter.NONE),
            readerMargin = runCatching {
                ReaderMargin.valueOf(prefs[Keys.READER_MARGIN] ?: ReaderMargin.FULL.name)
            }.getOrDefault(ReaderMargin.FULL),
            autoScrollSpeed = (prefs[Keys.AUTO_SCROLL_SPEED] ?: 220f).coerceIn(80f, 700f),
            tapZonesEnabled = prefs[Keys.TAP_ZONES_ENABLED] ?: true,
            localComicsFolderUri = prefs[Keys.LOCAL_COMICS_FOLDER_URI].orEmpty(),
            localComicsGridView = prefs[Keys.LOCAL_COMICS_GRID_VIEW] ?: true,
            autoDeleteLocalZipAfterImport = prefs[Keys.AUTO_DELETE_LOCAL_ZIP] ?: false,
            wifiOnlyDownload = prefs[Keys.WIFI_ONLY_DOWNLOAD] ?: false,
            maxStorageLimitGb = prefs[Keys.MAX_STORAGE_LIMIT_GB] ?: 0,
            patternLockEnabled = prefs[Keys.PATTERN_LOCK_ENABLED] ?: false,
            patternHash = prefs[Keys.PATTERN_HASH].orEmpty(),
            patternSalt = prefs[Keys.PATTERN_SALT].orEmpty(),
            lockTimeoutSeconds = prefs[Keys.LOCK_TIMEOUT_SECONDS] ?: 0,
            secureScreenEnabled = prefs[Keys.SECURE_SCREEN_ENABLED] ?: false,
            onboardingCompleted = prefs[Keys.ONBOARDING_COMPLETED] ?: false,
            catalogGuideCompleted = prefs[Keys.CATALOG_GUIDE_COMPLETED] ?: false,
            readerTourCompleted = prefs[Keys.READER_TOUR_COMPLETED] ?: false,
            browserAdShieldEnabled = prefs[Keys.BROWSER_AD_SHIELD_ENABLED] ?: true,
            browserHibernateMinutes = prefs[Keys.BROWSER_HIBERNATE_MINUTES] ?: 5,
            browserDesktopMode = prefs[Keys.BROWSER_DESKTOP_MODE] ?: false,
            blurNsfwCovers = prefs[Keys.BLUR_NSFW_COVERS] ?: true,
            browserSourcesPickerCompleted = prefs[Keys.BROWSER_SOURCES_PICKER_COMPLETED] ?: false,
            enabledBrowserSources = prefs[Keys.ENABLED_BROWSER_SOURCES]
                ?.filter { it in ALL_BROWSER_SOURCE_IDS }
                ?.toSet()
                ?.takeIf { it.isNotEmpty() }
                ?: DEFAULT_ENABLED_BROWSER_SOURCES,
            browserBookmarksJson = prefs[Keys.BROWSER_BOOKMARKS_JSON].orEmpty(),
            cfCookie = prefs[Keys.CF_COOKIE].orEmpty(),
            cfUserAgent = prefs[Keys.CF_USER_AGENT].orEmpty(),
            voratoonCookie = prefs[Keys.VORATOON_COOKIE].orEmpty(),
            voratoonUserAgent = prefs[Keys.VORATOON_USER_AGENT].orEmpty(),
            voratoonCdnCookie = prefs[Keys.VORATOON_CDN_COOKIE].orEmpty(),
            voratoonCdnUserAgent = prefs[Keys.VORATOON_CDN_USER_AGENT].orEmpty()
        )
    }

    suspend fun setWorkerCount(count: Int) {
        context.shinigamiDataStore.edit { it[Keys.WORKER_COUNT] = count.coerceIn(1, 16) }
    }

    suspend fun setConcurrentChapters(count: Int) {
        context.shinigamiDataStore.edit { it[Keys.CONCURRENT_CHAPTERS] = count.coerceIn(1, 5) }
    }

    suspend fun setAutoCheckUpdatesOnStart(enabled: Boolean) {
        context.shinigamiDataStore.edit { it[Keys.AUTO_CHECK_UPDATES_ON_START] = enabled }
    }

    suspend fun setAutoDownloadNewChapters(enabled: Boolean) {
        context.shinigamiDataStore.edit { it[Keys.AUTO_DOWNLOAD_NEW_CHAPTERS] = enabled }
    }

    suspend fun setBackgroundUpdateIntervalHours(hours: Int) {
        val allowed = if (hours in setOf(0, 6, 12, 24)) hours else 0
        context.shinigamiDataStore.edit { it[Keys.BG_UPDATE_INTERVAL_HOURS] = allowed }
    }

    suspend fun addMangaShelf(name: String) {
        val clean = name.trim()
        if (clean.isEmpty()) return
        context.shinigamiDataStore.edit { prefs ->
            prefs[Keys.CUSTOM_MANGA_SHELVES] = prefs[Keys.CUSTOM_MANGA_SHELVES].orEmpty() + clean
        }
    }

    suspend fun removeMangaShelf(name: String) {
        context.shinigamiDataStore.edit { prefs ->
            prefs[Keys.CUSTOM_MANGA_SHELVES] = prefs[Keys.CUSTOM_MANGA_SHELVES].orEmpty() - name
        }
    }

    suspend fun addLocalShelf(name: String) {
        val clean = name.trim()
        if (clean.isEmpty()) return
        context.shinigamiDataStore.edit { prefs ->
            prefs[Keys.CUSTOM_LOCAL_SHELVES] = prefs[Keys.CUSTOM_LOCAL_SHELVES].orEmpty() + clean
        }
    }

    suspend fun removeLocalShelf(name: String) {
        context.shinigamiDataStore.edit { prefs ->
            prefs[Keys.CUSTOM_LOCAL_SHELVES] = prefs[Keys.CUSTOM_LOCAL_SHELVES].orEmpty() - name
        }
    }

    suspend fun setThemeMode(mode: AppThemeMode) {
        context.shinigamiDataStore.edit { it[Keys.THEME_MODE] = mode.name }
    }

    suspend fun setReaderMode(mode: ReaderMode) {
        context.shinigamiDataStore.edit { it[Keys.READER_MODE] = mode.name }
    }

    suspend fun setReaderBrightness(brightness: Float) {
        context.shinigamiDataStore.edit {
            it[Keys.READER_BRIGHTNESS] = if (brightness < 0f) -1f else brightness.coerceIn(0.05f, 1f)
        }
    }

    suspend fun setVolumeKeyNav(enabled: Boolean) {
        context.shinigamiDataStore.edit { it[Keys.VOLUME_KEY_NAV] = enabled }
    }

    suspend fun setLockRotation(locked: Boolean) {
        context.shinigamiDataStore.edit { it[Keys.LOCK_ROTATION] = locked }
    }

    suspend fun setAutoNextChapter(enabled: Boolean) {
        context.shinigamiDataStore.edit { it[Keys.AUTO_NEXT_CHAPTER] = enabled }
    }

    suspend fun setAutoNextChapterDelayMs(delayMs: Int) {
        val allowed = if (delayMs in ALLOWED_AUTO_NEXT_DELAYS_MS) delayMs else 1000
        context.shinigamiDataStore.edit { it[Keys.AUTO_NEXT_CHAPTER_DELAY_MS] = allowed }
    }

    suspend fun setAutoNextManhwa(enabled: Boolean) {
        context.shinigamiDataStore.edit { it[Keys.AUTO_NEXT_MANHWA] = enabled }
    }

    suspend fun setChapterSortDescending(descending: Boolean) {
        context.shinigamiDataStore.edit { it[Keys.CHAPTER_SORT_DESC] = descending }
    }

    suspend fun setLibraryGridView(isGrid: Boolean) {
        context.shinigamiDataStore.edit { it[Keys.LIBRARY_GRID_VIEW] = isGrid }
    }

    suspend fun setEyeCareFilter(filter: EyeCareFilter) {
        context.shinigamiDataStore.edit { it[Keys.EYE_CARE_FILTER] = filter.name }
    }

    suspend fun setReaderMargin(margin: ReaderMargin) {
        context.shinigamiDataStore.edit { it[Keys.READER_MARGIN] = margin.name }
    }

    suspend fun setAutoScrollSpeed(speed: Float) {
        context.shinigamiDataStore.edit { it[Keys.AUTO_SCROLL_SPEED] = speed.coerceIn(80f, 700f) }
    }

    suspend fun setTapZonesEnabled(enabled: Boolean) {
        context.shinigamiDataStore.edit { it[Keys.TAP_ZONES_ENABLED] = enabled }
    }

    suspend fun setLocalComicsFolderUri(uri: String) {
        context.shinigamiDataStore.edit { it[Keys.LOCAL_COMICS_FOLDER_URI] = uri }
    }

    suspend fun setLocalComicsGridView(isGrid: Boolean) {
        context.shinigamiDataStore.edit { it[Keys.LOCAL_COMICS_GRID_VIEW] = isGrid }
    }

    suspend fun setAutoDeleteLocalZipAfterImport(enabled: Boolean) {
        context.shinigamiDataStore.edit { it[Keys.AUTO_DELETE_LOCAL_ZIP] = enabled }
    }

    suspend fun setWifiOnlyDownload(enabled: Boolean) {
        context.shinigamiDataStore.edit { it[Keys.WIFI_ONLY_DOWNLOAD] = enabled }
    }

    suspend fun setMaxStorageLimitGb(limitGb: Int) {
        val allowed = if (limitGb in setOf(0, 2, 5, 10, 20)) limitGb else 0
        context.shinigamiDataStore.edit { it[Keys.MAX_STORAGE_LIMIT_GB] = allowed }
    }

    suspend fun savePatternLock(hash: String, salt: String, enabled: Boolean = true) {
        context.shinigamiDataStore.edit {
            it[Keys.PATTERN_HASH] = hash
            it[Keys.PATTERN_SALT] = salt
            it[Keys.PATTERN_LOCK_ENABLED] = enabled
        }
    }

    suspend fun setPatternLockEnabled(enabled: Boolean) {
        context.shinigamiDataStore.edit {
            it[Keys.PATTERN_LOCK_ENABLED] = enabled
        }
    }

    suspend fun clearPatternLock() {
        context.shinigamiDataStore.edit {
            it[Keys.PATTERN_LOCK_ENABLED] = false
            it.remove(Keys.PATTERN_HASH)
            it.remove(Keys.PATTERN_SALT)
        }
    }

    suspend fun setLockTimeoutSeconds(seconds: Int) {
        val allowed = if (seconds in setOf(0, 30, 60, 300)) seconds else 0
        context.shinigamiDataStore.edit { it[Keys.LOCK_TIMEOUT_SECONDS] = allowed }
    }

    suspend fun setSecureScreenEnabled(enabled: Boolean) {
        context.shinigamiDataStore.edit { it[Keys.SECURE_SCREEN_ENABLED] = enabled }
    }

    suspend fun setOnboardingCompleted(completed: Boolean) {
        context.shinigamiDataStore.edit { it[Keys.ONBOARDING_COMPLETED] = completed }
    }

    suspend fun setCatalogGuideCompleted(completed: Boolean) {
        context.shinigamiDataStore.edit { it[Keys.CATALOG_GUIDE_COMPLETED] = completed }
    }

    suspend fun setReaderTourCompleted(completed: Boolean) {
        context.shinigamiDataStore.edit { it[Keys.READER_TOUR_COMPLETED] = completed }
    }

    suspend fun setBrowserAdShieldEnabled(enabled: Boolean) {
        context.shinigamiDataStore.edit { it[Keys.BROWSER_AD_SHIELD_ENABLED] = enabled }
    }

    suspend fun setBrowserHibernateMinutes(minutes: Int) {
        val allowed = if (minutes in setOf(0, 2, 5, 10)) minutes else 5
        context.shinigamiDataStore.edit { it[Keys.BROWSER_HIBERNATE_MINUTES] = allowed }
    }

    suspend fun setBrowserDesktopMode(enabled: Boolean) {
        context.shinigamiDataStore.edit { it[Keys.BROWSER_DESKTOP_MODE] = enabled }
    }

    suspend fun setBlurNsfwCovers(enabled: Boolean) {
        context.shinigamiDataStore.edit { it[Keys.BLUR_NSFW_COVERS] = enabled }
    }

    suspend fun setEnabledBrowserSources(sources: Set<String>, markPickerCompleted: Boolean = true) {
        val cleaned = sources.filter { it in ALL_BROWSER_SOURCE_IDS }.toSet()
            .ifEmpty { DEFAULT_ENABLED_BROWSER_SOURCES }
        context.shinigamiDataStore.edit {
            it[Keys.ENABLED_BROWSER_SOURCES] = cleaned
            if (markPickerCompleted) {
                it[Keys.BROWSER_SOURCES_PICKER_COMPLETED] = true
            }
        }
    }

    suspend fun setBrowserSourcesPickerCompleted(completed: Boolean) {
        context.shinigamiDataStore.edit { it[Keys.BROWSER_SOURCES_PICKER_COMPLETED] = completed }
    }

    suspend fun setBrowserBookmarksJson(json: String) {
        context.shinigamiDataStore.edit { it[Keys.BROWSER_BOOKMARKS_JSON] = json }
    }

    suspend fun saveCloudflareSession(cookie: String, userAgent: String) {
        context.shinigamiDataStore.edit {
            it[Keys.CF_COOKIE] = cookie
            it[Keys.CF_USER_AGENT] = userAgent
        }
    }

    suspend fun clearCloudflareSession() {
        context.shinigamiDataStore.edit {
            it.remove(Keys.CF_COOKIE)
            it.remove(Keys.CF_USER_AGENT)
            it.remove(Keys.VORATOON_COOKIE)
            it.remove(Keys.VORATOON_USER_AGENT)
            it.remove(Keys.VORATOON_CDN_COOKIE)
            it.remove(Keys.VORATOON_CDN_USER_AGENT)
        }
    }

    suspend fun clearSourceSession(sourceKey: String) {
        context.shinigamiDataStore.edit {
            when (sourceKey.lowercase()) {
                "voratoon" -> {
                    it.remove(Keys.VORATOON_COOKIE)
                    it.remove(Keys.VORATOON_USER_AGENT)
                }
                "voratoon_cdn" -> {
                    it.remove(Keys.VORATOON_CDN_COOKIE)
                    it.remove(Keys.VORATOON_CDN_USER_AGENT)
                }
                else -> {
                    it.remove(Keys.CF_COOKIE)
                    it.remove(Keys.CF_USER_AGENT)
                }
            }
        }
    }

    suspend fun saveSourceSession(sourceKey: String, cookie: String, userAgent: String) {
        context.shinigamiDataStore.edit {
            when (sourceKey.lowercase()) {
                "voratoon_cdn" -> {
                    if (cookie.isNotBlank()) it[Keys.VORATOON_CDN_COOKIE] = cookie
                    if (userAgent.isNotBlank()) it[Keys.VORATOON_CDN_USER_AGENT] = userAgent
                }
                "voratoon" -> {
                    if (cookie.isNotBlank()) it[Keys.VORATOON_COOKIE] = cookie
                    if (userAgent.isNotBlank()) it[Keys.VORATOON_USER_AGENT] = userAgent
                }
                else -> {
                    if (cookie.isNotBlank()) it[Keys.CF_COOKIE] = cookie
                    if (userAgent.isNotBlank()) it[Keys.CF_USER_AGENT] = userAgent
                }
            }
        }
    }
}
