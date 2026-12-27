package com.example.data.remote

object MangaSource {
    const val SHINIGAMI = "shinigami"
    const val NHENTAI = "nhentai"
    const val DOUJINDESU = "doujindesu"
    const val KOMIKU = "komiku"
    const val VORATOON = "voratoon"

    fun label(source: String): String = when (source) {
        NHENTAI -> "nhentai"
        DOUJINDESU -> "DoujinDesu"
        KOMIKU -> "Komiku"
        VORATOON -> "Voratoon"
        else -> "Shinigami"
    }

    fun shortBadge(source: String): String? = when (source) {
        NHENTAI -> "NH"
        DOUJINDESU -> "DD"
        KOMIKU -> "KM"
        VORATOON -> "VT"
        else -> null
    }

    fun isShinigamiId(id: String): Boolean = id.startsWith("sh_")
    fun isNhentaiId(id: String): Boolean = id.startsWith("nh_")
    fun isDoujinId(id: String): Boolean = id.startsWith("dd_")
    fun isKomikuId(id: String): Boolean = id.startsWith("km_")
    fun isVoratoonId(id: String): Boolean = id.startsWith("vt_")

    fun resolveSource(id: String): String? = when {
        isShinigamiId(id) -> SHINIGAMI
        isNhentaiId(id) -> NHENTAI
        isDoujinId(id) -> DOUJINDESU
        isKomikuId(id) -> KOMIKU
        isVoratoonId(id) -> VORATOON
        else -> null
    }

    fun inferSourceFromId(id: String): String? {
        resolveSource(id)?.let { return it }
        val clean = id.trim()
        val uuidPattern = Regex("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$")
        return if (uuidPattern.matches(clean)) SHINIGAMI else null
    }

    fun shinigamiMangaId(uuid: String): String {
        val clean = uuid.trim().lowercase().removePrefix("sh_ch_").removePrefix("sh_")
        return "sh_$clean"
    }

    fun shinigamiChapterId(chapterUuid: String): String {
        val clean = chapterUuid.trim().lowercase().removePrefix("sh_ch_").removePrefix("sh_")
        return "sh_ch_$clean"
    }

    fun parseShinigamiUuid(id: String): String =
        id.trim().lowercase().removePrefix("sh_ch_").removePrefix("sh_")

    fun nhentaiMangaId(galleryId: Int): String = "nh_$galleryId"
    fun nhentaiChapterId(galleryId: Int): String = "nh_ch_$galleryId"
    fun parseNhentaiGalleryId(id: String): Int? =
        id.removePrefix("nh_ch_").removePrefix("nh_").toIntOrNull()

    fun doujinMangaId(slug: String): String = "dd_${slug.trim().lowercase()}"
    fun doujinChapterId(chapterUuid: String): String = "dd_ch_${chapterUuid.trim().lowercase()}"
    fun parseDoujinSlug(mangaId: String): String = mangaId.removePrefix("dd_")
    fun parseDoujinChapterUuid(chapterId: String): String = chapterId.removePrefix("dd_ch_")

    fun komikuMangaId(slug: String): String = "km_${slug.trim().lowercase()}"
    fun komikuChapterId(slug: String, chapterNumber: String): String {
        val token = KomikuApiClient.normalizeNumberToken(chapterNumber)
        return "km_ch_${slug.trim().lowercase()}_$token"
    }
    fun parseKomikuSlug(mangaId: String): String = mangaId.removePrefix("km_")
    fun parseKomikuChapterRef(chapterId: String): Pair<String, String>? {
        val body = chapterId.removePrefix("km_ch_")
        val sep = body.lastIndexOf('_')
        if (sep <= 0 || sep >= body.lastIndex) return null
        return body.substring(0, sep) to body.substring(sep + 1)
    }

    fun voratoonMangaId(slug: String): String = "vt_${slug.trim().lowercase()}"
    fun voratoonChapterId(slug: String, chapterIndex: String): String {
        val token = VoratoonApiClient.normalizeChapterToken(chapterIndex)
        return "vt_ch_${slug.trim().lowercase()}_$token"
    }
    fun parseVoratoonSlug(mangaId: String): String = mangaId.removePrefix("vt_")
    fun parseVoratoonChapterRef(chapterId: String): Pair<String, String>? {
        val body = chapterId.removePrefix("vt_ch_")
        val sep = body.lastIndexOf('_')
        if (sep <= 0 || sep >= body.lastIndex) return null
        return body.substring(0, sep) to body.substring(sep + 1)
    }
}

sealed interface ParsedShinigamiInput {
    val uuid: String

    data class Series(override val uuid: String) : ParsedShinigamiInput
    data class Chapter(override val uuid: String) : ParsedShinigamiInput
    data class RawUuid(override val uuid: String) : ParsedShinigamiInput
}

sealed interface ParsedSourceTarget {
    val source: String
    val shortLabel: String

    data class ShinigamiSeries(val uuid: String) : ParsedSourceTarget {
        override val source: String = MangaSource.SHINIGAMI
        override val shortLabel: String = "Series Shinigami"
    }

    data class ShinigamiChapter(val uuid: String) : ParsedSourceTarget {
        override val source: String = MangaSource.SHINIGAMI
        override val shortLabel: String = "Chapter Shinigami"
    }

    data class NhentaiGallery(val galleryId: Int) : ParsedSourceTarget {
        override val source: String = MangaSource.NHENTAI
        override val shortLabel: String = "Galeri #$galleryId"
    }

    data class DoujinDesuManga(val slug: String) : ParsedSourceTarget {
        override val source: String = MangaSource.DOUJINDESU
        override val shortLabel: String = slug.replace('-', ' ').take(28)
    }

    data class DoujinDesuChapter(val chapterUuid: String) : ParsedSourceTarget {
        override val source: String = MangaSource.DOUJINDESU
        override val shortLabel: String = "Chapter DoujinDesu"
    }

    data class KomikuManga(val slug: String) : ParsedSourceTarget {
        override val source: String = MangaSource.KOMIKU
        override val shortLabel: String = slug.replace('-', ' ').take(28)
    }

    data class KomikuChapter(val slug: String, val chapterNumber: String) : ParsedSourceTarget {
        override val source: String = MangaSource.KOMIKU
        override val shortLabel: String = "Ch. $chapterNumber Komiku"
    }

    data class VoratoonSeries(val slug: String) : ParsedSourceTarget {
        override val source: String = MangaSource.VORATOON
        override val shortLabel: String = slug.replace('-', ' ').take(28)
    }

    data class VoratoonChapter(val slug: String, val chapterIndex: String) : ParsedSourceTarget {
        override val source: String = MangaSource.VORATOON
        override val shortLabel: String = "Ch. $chapterIndex Voratoon"
    }
}

object UrlParser {
    private val INVISIBLE_CHARS = Regex("[\\u200b\\u200c\\u200d\\u2060\\ufeff]")

    private val UUID_REGEX = Regex(
        pattern = "[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}"
    )

    private val SERIES_PATH_REGEX = Regex(
        pattern = "/(?:series|manga)/([0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12})",
        option = RegexOption.IGNORE_CASE
    )

    private val CHAPTER_PATH_REGEX = Regex(
        pattern = "/(?:chapter|read)/([0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12})",
        option = RegexOption.IGNORE_CASE
    )

    private val QUERY_ID_UUID_REGEX = Regex(
        pattern = "[?&](?:manga_id|series_id|id)=([0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12})",
        option = RegexOption.IGNORE_CASE
    )

    private val QUERY_CHAPTER_UUID_REGEX = Regex(
        pattern = "[?&]chapter_id=([0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12})",
        option = RegexOption.IGNORE_CASE
    )

    private val NHENTAI_GALLERY_PATH_REGEX = Regex(
        pattern = "/(?:g|gallery|api/v2/galleries)/([0-9]+)(?:[/?#]|$)",
        option = RegexOption.IGNORE_CASE
    )

    private val DOUJIN_HOST_REGEX = Regex(
        pattern = "^(?:[a-z0-9-]+\\.)*(?:doujin\\.desu\\.[a-z]{2,10}|doujin-desu\\.[a-z]{2,10}|doujindesu\\.[a-z]{2,10})$",
        option = RegexOption.IGNORE_CASE
    )

    private val SHINIGAMI_HOST_REGEX = Regex(
        pattern = "^(?:[a-z0-9-]+\\.)*(?:shinigami\\.[a-z]{2,10}|shngm\\.id)$",
        option = RegexOption.IGNORE_CASE
    )

    private val KOMIKU_HOST_REGEX = Regex(
        pattern = "^(?:[a-z0-9-]+\\.)*komiku\\.to$",
        option = RegexOption.IGNORE_CASE
    )

    private val KOMIKU_MANGA_PATH_REGEX = Regex(
        pattern = "^/manga/([A-Za-z0-9-]+)(?:[/?#]|$)",
        option = RegexOption.IGNORE_CASE
    )

    private val KOMIKU_CHAPTER_PATH_REGEX = Regex(
        pattern = "^/([A-Za-z0-9-]+)-chapter-([0-9]+(?:\\.[0-9]+)?)(?:[/?#]|$)",
        option = RegexOption.IGNORE_CASE
    )

    private val VORATOON_HOST_REGEX = Regex(
        pattern = "^(?:[a-z0-9-]+\\.)*voratoon\\.(?:co|me)$",
        option = RegexOption.IGNORE_CASE
    )

    private val VORATOON_CHAPTER_PATH_REGEX = Regex(
        pattern = "^/series/([A-Za-z0-9-]+)/chapter/([0-9]+(?:\\.[0-9]+)?)(?:[/?#]|$)",
        option = RegexOption.IGNORE_CASE
    )

    private val VORATOON_SERIES_PATH_REGEX = Regex(
        pattern = "^/series/([A-Za-z0-9-]+)(?:[/?#]|$)",
        option = RegexOption.IGNORE_CASE
    )

    private val DOUJIN_DOMAIN_HINT_REGEX = Regex(
        pattern = "(?:^|[^a-z0-9])(?:doujin[.-]desu|doujindesu)(?:[^a-z0-9]|$)",
        option = RegexOption.IGNORE_CASE
    )

    private val DOUJIN_API_CHAPTER_REGEX = Regex(
        pattern = "/api/chapters/([A-Za-z0-9][A-Za-z0-9-]{0,64})",
        option = RegexOption.IGNORE_CASE
    )

    private val DOUJIN_API_MANGA_REGEX = Regex(
        pattern = "/api/manga/([A-Za-z0-9-]+)",
        option = RegexOption.IGNORE_CASE
    )

    private val DOUJIN_MANGA_PATH_REGEX = Regex(
        pattern = "/(?:manga|series|doujin|komik)/([A-Za-z0-9-]+)",
        option = RegexOption.IGNORE_CASE
    )

    private val DOUJIN_READER_PATH_REGEX = Regex(
        pattern = "/(?:reader|chapter)/([A-Za-z0-9][A-Za-z0-9-]{0,64})",
        option = RegexOption.IGNORE_CASE
    )

    private val DOUJIN_RESERVED_SLUGS = setOf(
        "page", "genre", "genres", "tag", "tags", "search", "latest", "popular",
        "update", "list", "bookmarks", "history", "login", "register", "dmca",
        "privacy", "terms", "contact", "faq", "api", "assets", "static", "cdn"
    )

    private val DOUJIN_SLUG_REGEX = Regex(
        pattern = "[A-Za-z0-9][A-Za-z0-9-]{1,120}"
    )

    fun clean(rawInput: String): String {
        return INVISIBLE_CHARS.replace(rawInput, "")
            .replace('\u00a0', ' ')
            .trim()
            .trim('"', '\'')
            .trim()
    }

    fun parse(rawInput: String): ParsedShinigamiInput? {
        val cleaned = clean(rawInput)
        if (cleaned.isEmpty()) return null

        CHAPTER_PATH_REGEX.find(cleaned)?.groupValues?.getOrNull(1)?.let { id ->
            return ParsedShinigamiInput.Chapter(id.lowercase())
        }
        QUERY_CHAPTER_UUID_REGEX.find(cleaned)?.groupValues?.getOrNull(1)?.let { id ->
            return ParsedShinigamiInput.Chapter(id.lowercase())
        }

        SERIES_PATH_REGEX.find(cleaned)?.groupValues?.getOrNull(1)?.let { id ->
            return ParsedShinigamiInput.Series(id.lowercase())
        }
        QUERY_ID_UUID_REGEX.find(cleaned)?.groupValues?.getOrNull(1)?.let { id ->
            return ParsedShinigamiInput.Series(id.lowercase())
        }

        UUID_REGEX.find(cleaned)?.value?.let { id ->
            return ParsedShinigamiInput.RawUuid(id.lowercase())
        }

        return null
    }

    private fun extractHost(input: String): String? {
        if (!input.startsWith("http://", ignoreCase = true) && !input.startsWith("https://", ignoreCase = true)) {
            return null
        }
        return runCatching { java.net.URI(input).host?.lowercase()?.trim() }
            .getOrNull()
            ?.takeIf { it.isNotBlank() }
    }

    private fun extractPathAndQuery(input: String, host: String?): String {
        if (host.isNullOrBlank()) return input
        val idx = input.indexOf(host, ignoreCase = true)
        return if (idx >= 0) input.substring(idx + host.length) else ""
    }

    /**
     * Detects supported comic/gallery/chapter pages across Shinigami (incl. shngm.id),
     * nhentai, DoujinDesu, Komiku (komiku.to), and Voratoon (voratoon.co / voratoon.me).
     */
    fun detectTarget(rawInput: String): ParsedSourceTarget? {
        val cleaned = clean(rawInput)
        if (cleaned.isEmpty()) return null

        val lower = cleaned.lowercase()
        val isHttpUrl = lower.startsWith("http://") || lower.startsWith("https://")
        val host = extractHost(cleaned)

        // 1. nhentai: pure numeric id, /g/<id>/, /g/<id>/<page>/, /gallery/<id>, or /api/v2/galleries/<id>
        if (cleaned.all { it.isDigit() }) {
            val id = cleaned.toIntOrNull()
            if (id != null && id > 0) return ParsedSourceTarget.NhentaiGallery(id)
        }
        val isNhentaiHost = host != null && (host == "nhentai.net" || host.endsWith(".nhentai.net") ||
            host == "nhentai.xxx" || host.endsWith(".nhentai.xxx") ||
            host == "nhentai.to" || host.endsWith(".nhentai.to"))
        if (isNhentaiHost || !isHttpUrl) {
            val pathOrRaw = if (isHttpUrl) extractPathAndQuery(cleaned, host) else cleaned
            NHENTAI_GALLERY_PATH_REGEX.find(pathOrRaw)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let { id ->
                if (id > 0) return ParsedSourceTarget.NhentaiGallery(id)
            }
        }

        // 2. komiku.to: /manga/<slug> or /<slug>-chapter-<number>
        val isKomikuHost = host != null && KOMIKU_HOST_REGEX.matches(host)
        val hasKomikuPrefix = !isHttpUrl && (lower.startsWith("km:") || lower.startsWith("komiku:"))
        if (isKomikuHost || hasKomikuPrefix) {
            val path = when {
                isHttpUrl -> extractPathAndQuery(cleaned, host)
                else -> "/" + cleaned.substringAfter(':').trim().trim('/')
            }
            KOMIKU_CHAPTER_PATH_REGEX.find(path)?.let { match ->
                val slug = match.groupValues[1].lowercase()
                val num = KomikuApiClient.normalizeNumberToken(match.groupValues[2])
                if (slug.isNotBlank() && num.isNotBlank()) {
                    return ParsedSourceTarget.KomikuChapter(slug, num)
                }
            }
            KOMIKU_MANGA_PATH_REGEX.find(path)?.groupValues?.getOrNull(1)?.let { slug ->
                if (slug.isNotBlank()) {
                    return ParsedSourceTarget.KomikuManga(slug.lowercase())
                }
            }
            if (hasKomikuPrefix) {
                val bareSlug = path.trim('/').lowercase()
                if (bareSlug.isNotBlank() && DOUJIN_SLUG_REGEX.matches(bareSlug)) {
                    return ParsedSourceTarget.KomikuManga(bareSlug)
                }
            }
            return null
        }

        // 3. voratoon.co / voratoon.me: /series/<slug> or /series/<slug>/chapter/<index>
        val isVoratoonHost = host != null && VORATOON_HOST_REGEX.matches(host)
        val hasVoratoonPrefix = !isHttpUrl && (lower.startsWith("vt:") || lower.startsWith("voratoon:"))
        if (isVoratoonHost || hasVoratoonPrefix) {
            val path = when {
                isHttpUrl -> extractPathAndQuery(cleaned, host)
                else -> {
                    val body = cleaned.substringAfter(':').trim().trim('/')
                    if (body.startsWith("series/")) "/$body" else "/series/$body"
                }
            }
            VORATOON_CHAPTER_PATH_REGEX.find(path)?.let { match ->
                val slug = match.groupValues[1].lowercase()
                val idx = VoratoonApiClient.normalizeChapterToken(match.groupValues[2])
                if (slug.isNotBlank() && idx.isNotBlank()) {
                    return ParsedSourceTarget.VoratoonChapter(slug, idx)
                }
            }
            VORATOON_SERIES_PATH_REGEX.find(path)?.groupValues?.getOrNull(1)?.let { slug ->
                if (slug.isNotBlank()) {
                    return ParsedSourceTarget.VoratoonSeries(slug.lowercase())
                }
            }
            return null
        }

        // 4. doujin.desu.xxx: API hints, /reader/<uuid>, /chapter/<uuid>, /manga/<slug>, /series/<slug>, /doujin/<slug>
        val isDoujinHost = host != null && DOUJIN_HOST_REGEX.matches(host)
        val hasDoujinPrefix = !isHttpUrl && (lower.startsWith("dd:") || lower.startsWith("doujin:"))
        if (isDoujinHost || hasDoujinPrefix || (!isHttpUrl && (DOUJIN_DOMAIN_HINT_REGEX.containsMatchIn(cleaned) ||
                lower.startsWith("/api/manga/") || lower.startsWith("/api/chapters/")))) {
            val pathOrRaw = when {
                isHttpUrl -> extractPathAndQuery(cleaned, host)
                hasDoujinPrefix -> cleaned.substringAfter(':').trim()
                else -> cleaned
            }
            DOUJIN_API_CHAPTER_REGEX.find(pathOrRaw)?.groupValues?.getOrNull(1)?.let { chId ->
                return ParsedSourceTarget.DoujinDesuChapter(chId)
            }
            DOUJIN_API_MANGA_REGEX.find(pathOrRaw)?.groupValues?.getOrNull(1)?.let { slug ->
                if (slug.lowercase() !in DOUJIN_RESERVED_SLUGS) {
                    return ParsedSourceTarget.DoujinDesuManga(slug)
                }
            }
            DOUJIN_READER_PATH_REGEX.find(pathOrRaw)?.groupValues?.getOrNull(1)?.let { chId ->
                if (UUID_REGEX.matches(chId)) {
                    return ParsedSourceTarget.DoujinDesuChapter(chId.lowercase())
                }
                if (chId.lowercase() !in DOUJIN_RESERVED_SLUGS) {
                    return ParsedSourceTarget.DoujinDesuChapter(chId)
                }
            }
            DOUJIN_MANGA_PATH_REGEX.find(pathOrRaw)?.groupValues?.getOrNull(1)?.let { slug ->
                if (slug.lowercase() !in DOUJIN_RESERVED_SLUGS) {
                    return ParsedSourceTarget.DoujinDesuManga(slug)
                }
            }
            UUID_REGEX.find(pathOrRaw)?.value?.let { id ->
                return ParsedSourceTarget.DoujinDesuChapter(id.lowercase())
            }
            if (hasDoujinPrefix && pathOrRaw.isNotBlank() && DOUJIN_SLUG_REGEX.matches(pathOrRaw) &&
                pathOrRaw.lowercase() !in DOUJIN_RESERVED_SLUGS
            ) {
                return ParsedSourceTarget.DoujinDesuManga(pathOrRaw.lowercase())
            }
            return null
        }

        // 5. Shinigami: /chapter/<uuid>, /read/<uuid>, /series/<uuid>, /manga/<uuid>, query params, or raw UUID
        val isShinigamiHost = host != null && SHINIGAMI_HOST_REGEX.matches(host)
        if (isShinigamiHost || !isHttpUrl) {
            val pathOrRaw = if (isHttpUrl) extractPathAndQuery(cleaned, host) else cleaned
            CHAPTER_PATH_REGEX.find(pathOrRaw)?.groupValues?.getOrNull(1)?.let { id ->
                return ParsedSourceTarget.ShinigamiChapter(id.lowercase())
            }
            QUERY_CHAPTER_UUID_REGEX.find(pathOrRaw)?.groupValues?.getOrNull(1)?.let { id ->
                return ParsedSourceTarget.ShinigamiChapter(id.lowercase())
            }
            SERIES_PATH_REGEX.find(pathOrRaw)?.groupValues?.getOrNull(1)?.let { id ->
                return ParsedSourceTarget.ShinigamiSeries(id.lowercase())
            }
            QUERY_ID_UUID_REGEX.find(pathOrRaw)?.groupValues?.getOrNull(1)?.let { id ->
                return ParsedSourceTarget.ShinigamiSeries(id.lowercase())
            }
            if (isShinigamiHost || UUID_REGEX.matches(pathOrRaw)) {
                UUID_REGEX.find(pathOrRaw)?.value?.let { id ->
                    return ParsedSourceTarget.ShinigamiSeries(id.lowercase())
                }
            }
        }

        // 6. Bare slug fallback (strict: only hyphenated slugs >= 4 chars to avoid misrouting plain words)
        if (!isHttpUrl && !cleaned.contains('/') && !cleaned.contains('.') &&
            !cleaned.contains(' ') && cleaned.length >= 4 && cleaned.contains('-') &&
            DOUJIN_SLUG_REGEX.matches(cleaned) && cleaned.lowercase() !in DOUJIN_RESERVED_SLUGS
        ) {
            return ParsedSourceTarget.DoujinDesuManga(cleaned)
        }

        return null
    }
}
