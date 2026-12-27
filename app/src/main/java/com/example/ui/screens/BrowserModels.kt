package com.example.ui.screens

import com.example.data.remote.MangaSource
import com.example.data.remote.ParsedSourceTarget
import com.example.data.remote.UrlParser

internal data class BrowserSourceSite(
    val source: String,
    val label: String,
    val subtitle: String,
    val description: String,
    val homeUrl: String,
    val statusHost: String,
    val badgeText: String,
    val isAdult: Boolean = false
)

internal val BROWSER_SITES = listOf(
    BrowserSourceSite(
        source = MangaSource.SHINIGAMI,
        label = "Shinigami",
        subtitle = "s2.shinigami.mx",
        description = "Manhwa & manhua populer terjemahan Indonesia",
        homeUrl = "https://s2.shinigami.mx/",
        statusHost = "s2.shinigami.mx",
        badgeText = "SG",
        isAdult = false
    ),
    BrowserSourceSite(
        source = MangaSource.KOMIKU,
        label = "Komiku",
        subtitle = "komiku.to",
        description = "Manga, manhwa & komik umum lengkap",
        homeUrl = "https://komiku.to/",
        statusHost = "komiku.to",
        badgeText = "KM",
        isAdult = false
    ),
    BrowserSourceSite(
        source = MangaSource.VORATOON,
        label = "Voratoon",
        subtitle = "voratoon.co",
        description = "Webtoon & manhwa update cepat",
        homeUrl = "https://voratoon.co/",
        statusHost = "voratoon.co",
        badgeText = "VT",
        isAdult = false
    ),
    BrowserSourceSite(
        source = MangaSource.NHENTAI,
        label = "nhentai",
        subtitle = "nhentai.net",
        description = "Galeri doujinshi dewasa (kode & tag)",
        homeUrl = "https://nhentai.net/",
        statusHost = "nhentai.net",
        badgeText = "NH",
        isAdult = true
    ),
    BrowserSourceSite(
        source = MangaSource.DOUJINDESU,
        label = "DoujinDesu",
        subtitle = "doujin.desu.xxx",
        description = "Komik & doujin dewasa bahasa Indonesia",
        homeUrl = "https://doujin.desu.xxx/",
        statusHost = "doujin.desu.xxx",
        badgeText = "DD",
        isAdult = true
    )
)

internal fun cleanSiteTitle(rawTitle: String, target: ParsedSourceTarget?): String {
    val cleaned = rawTitle
        .replace(Regex("\\s*[»|–—-]\\s*nhentai.*$", RegexOption.IGNORE_CASE), "")
        .replace(Regex("\\s*[»|–—-]\\s*Shinigami.*$", RegexOption.IGNORE_CASE), "")
        .replace(Regex("\\s*[»|–—-]\\s*Doujin\\s*Desu.*$", RegexOption.IGNORE_CASE), "")
        .replace(Regex("\\s*[»|–—-]\\s*Komiku.*$", RegexOption.IGNORE_CASE), "")
        .replace(Regex("\\s*[»|–—-]\\s*Voratoon.*$", RegexOption.IGNORE_CASE), "")
        .trim()
    return cleaned.takeIf { it.isNotBlank() && it.length < 72 }
        ?: target?.shortLabel.orEmpty()
}

internal fun buildNavigationUrl(raw: String): String? {
    val trimmed = UrlParser.clean(raw)
    if (trimmed.isEmpty()) return null
    return when {
        trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true) -> trimmed
        trimmed.all { it.isDigit() } -> "https://nhentai.net/g/$trimmed/"
        else -> {
            val detected = UrlParser.detectTarget(trimmed)
            when (detected) {
                is ParsedSourceTarget.NhentaiGallery -> "https://nhentai.net/g/${detected.galleryId}/"
                is ParsedSourceTarget.DoujinDesuManga -> "https://doujin.desu.xxx/manga/${detected.slug}/"
                is ParsedSourceTarget.DoujinDesuChapter -> "https://doujin.desu.xxx/reader/${detected.chapterUuid}"
                is ParsedSourceTarget.KomikuManga -> "https://komiku.to/manga/${detected.slug}"
                is ParsedSourceTarget.KomikuChapter -> "https://komiku.to/${detected.slug}-chapter-${detected.chapterNumber}"
                is ParsedSourceTarget.VoratoonSeries -> "https://voratoon.co/series/${detected.slug}"
                is ParsedSourceTarget.VoratoonChapter -> "https://voratoon.co/series/${detected.slug}/chapter/${detected.chapterIndex}"
                is ParsedSourceTarget.ShinigamiSeries -> "https://s2.shinigami.mx/series/${detected.uuid}"
                is ParsedSourceTarget.ShinigamiChapter -> "https://s2.shinigami.mx/chapter/${detected.uuid}"
                null -> if (trimmed.contains('.')) "https://$trimmed" else null
            }
        }
    }
}

internal fun inferSourceFromUrl(url: String): String {
    val low = url.lowercase()
    return when {
        low.contains("shinigami") || low.contains("shngm.id") -> MangaSource.SHINIGAMI
        low.contains("nhentai") -> MangaSource.NHENTAI
        low.contains("doujin") -> MangaSource.DOUJINDESU
        low.contains("komiku") -> MangaSource.KOMIKU
        low.contains("voratoon") -> MangaSource.VORATOON
        else -> "web"
    }
}
