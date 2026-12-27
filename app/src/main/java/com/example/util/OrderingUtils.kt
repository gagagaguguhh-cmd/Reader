package com.example.util

import java.net.URI
import java.net.URLDecoder
import java.util.Locale

/**
 * Shared deterministic ordering helpers for chapter lists and page image lists
 * across Shinigami, nhentai, and doujin.desu.xxx.
 */
object OrderingUtils {
    private val CHAPTER_NUMBER_PATTERNS = listOf(
        Regex(
            pattern = """(?i)(?:^|\b)(?:chapter|chap|ch|bab|episode|eps|ep|bagian|part)\.?\s*(\d+(?:[.,]\d+)?)"""
        ),
        Regex(
            pattern = """(?i)(?:^|\s)#\s*(\d+(?:[.,]\d+)?)"""
        ),
        Regex(
            pattern = """^\s*(\d+(?:[.,]\d+)?)\s*$"""
        )
    )

    private val TRAILING_NUMBER_PATTERN = Regex("""^(.*?)(\d+)$""")
    private val MULTI_PART_NUMERIC_PATTERN = Regex("""^(.*?)(\d+(?:[_-]\d+)+)$""")
    private val PROLOGUE_PATTERN = Regex("""(?i)\b(?:prolog|prologue|oneshot|one[\s-]?shot)\b""")

    /**
     * Resolves an authoritative chapter number when API values are missing/zero or strings.
     * Preserves 0.0 for explicit prologues/chapter 0, and preserves positive API numbers verbatim.
     */
    fun resolveChapterNumber(apiNumber: Double?, title: String?): Double {
        if (apiNumber != null && apiNumber.isFinite() && apiNumber > 0.0) {
            return apiNumber
        }
        val extracted = extractChapterNumberFromTitle(title)
        if (extracted != null) {
            return extracted
        }
        if (apiNumber != null && apiNumber.isFinite() && apiNumber == 0.0) {
            return 0.0
        }
        return if (!title.isNullOrBlank() && PROLOGUE_PATTERN.containsMatchIn(title)) 0.0 else 0.0
    }

    /**
     * Extracts a chapter number from titles like "Chapter 12.5", "Ch. 03", "Bab 10,5", "#42".
     * Returns null when the title has no clear chapter number marker.
     */
    fun extractChapterNumberFromTitle(title: String?): Double? {
        val trimmed = title?.trim().orEmpty()
        if (trimmed.isEmpty()) return null
        for (pattern in CHAPTER_NUMBER_PATTERNS) {
            val match = pattern.find(trimmed) ?: continue
            val rawNum = match.groupValues.getOrNull(1)?.replace(',', '.') ?: continue
            val parsed = rawNum.toDoubleOrNull()
            if (parsed != null && parsed.isFinite() && parsed >= 0.0) {
                return parsed
            }
        }
        return null
    }

    /**
     * Parses a raw JSON value (Number, String, or null) into a chapter number,
     * falling back to the title before resorting to the caller's positional fallback.
     */
    fun parseChapterNumberOrTitle(raw: Any?, title: String?, fallback: Double): Double {
        val fromRaw = when (raw) {
            is Number -> raw.toDouble().takeIf { it.isFinite() && it >= 0.0 }
            is String -> {
                val clean = raw.trim().replace(',', '.')
                clean.toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0.0 }
                    ?: extractChapterNumberFromTitle(clean)
            }
            else -> null
        }
        if (fromRaw != null) {
            // If API explicitly returned 0 but title says e.g. "Chapter 12", trust the title.
            if (fromRaw == 0.0) {
                val fromTitle = extractChapterNumberFromTitle(title)
                if (fromTitle != null && fromTitle > 0.0) return fromTitle
            }
            return fromRaw
        }
        return extractChapterNumberFromTitle(title) ?: fallback
    }

    /**
     * Reorders page entries by their embedded numeric filename ONLY when every entry shares
     * the exact same directory + non-digit prefix and forms a unique, dense sequential series.
     *
     * Fixes CDNs/APIs that return lexicographically sorted page lists (e.g. 1, 10, 11, 2, 3)
     * while preserving exact API order for hash/UUID/random-ID filenames.
     */
    fun <T> sortPagesBySequentialFilenameIfApplicable(
        items: List<T>,
        nameOrUrlSelector: (T) -> String
    ): List<T> {
        if (items.size <= 1) return items

        val normalizedKeys = items.map { extractDirAndStem(nameOrUrlSelector(it)) }

        // Strategy 1: single trailing integer with shared directory + prefix (e.g. page_1, page_10, page_2)
        val singleMatches = normalizedKeys.map { (dir, stem) ->
            val m = TRAILING_NUMBER_PATTERN.matchEntire(stem) ?: return@map null
            val prefix = "$dir/${m.groupValues[1].lowercase(Locale.US)}"
            val num = m.groupValues[2].toLongOrNull() ?: return@map null
            prefix to num
        }

        if (singleMatches.all { it != null }) {
            val nonNull = singleMatches.filterNotNull()
            val sharedPrefix = nonNull.first().first
            if (nonNull.all { it.first == sharedPrefix }) {
                val nums = nonNull.map { it.second }
                if (isDenseSequentialSeries(nums)) {
                    val alreadySorted = nums.zipWithNext().all { (a, b) -> a <= b }
                    if (alreadySorted) return items
                    return items.zip(nums)
                        .sortedBy { it.second }
                        .map { it.first }
                }
            }
        }

        // Strategy 2: multi-part numeric stem with shared prefix & equal segment count (e.g. 01_1, 01_10, 01_2, 02_1)
        val multiMatches = normalizedKeys.map { (dir, stem) ->
            val m = MULTI_PART_NUMERIC_PATTERN.matchEntire(stem) ?: return@map null
            val prefix = "$dir/${m.groupValues[1].lowercase(Locale.US)}"
            val parts = m.groupValues[2].split('_', '-').mapNotNull { it.toLongOrNull() }
            if (parts.size < 2) return@map null
            prefix to parts
        }

        if (multiMatches.all { it != null }) {
            val nonNull = multiMatches.filterNotNull()
            val sharedPrefix = nonNull.first().first
            val segCount = nonNull.first().second.size
            if (nonNull.all { it.first == sharedPrefix && it.second.size == segCount }) {
                val tuples = nonNull.map { it.second }
                val allDistinct = tuples.toSet().size == tuples.size
                val allSmallSequential = (0 until segCount).all { segIdx ->
                    val col = tuples.map { it[segIdx] }
                    val minVal = col.minOrNull() ?: return@all false
                    val maxVal = col.maxOrNull() ?: return@all false
                    minVal in 0L..5L && maxVal <= (items.size.toLong() * 2L + 10L)
                }
                if (allDistinct && allSmallSequential) {
                    val cmp = Comparator<List<Long>> { a, b ->
                        for (k in 0 until segCount) {
                            val d = a[k].compareTo(b[k])
                            if (d != 0) return@Comparator d
                        }
                        0
                    }
                    val alreadySorted = tuples.zipWithNext().all { (a, b) -> cmp.compare(a, b) <= 0 }
                    if (alreadySorted) return items
                    return items.zip(tuples)
                        .sortedWith { x, y -> cmp.compare(x.second, y.second) }
                        .map { it.first }
                }
            }
        }

        return items
    }

    private fun isDenseSequentialSeries(nums: List<Long>): Boolean {
        if (nums.isEmpty()) return false
        if (nums.toSet().size != nums.size) return false
        val minVal = nums.minOrNull() ?: return false
        val maxVal = nums.maxOrNull() ?: return false
        if (minVal < 0L || minVal > 5L) return false
        // Reject random sparse IDs (e.g. 12938471, 83920192) while allowing minor page gaps.
        return maxVal <= (nums.size.toLong() * 2L + 10L)
    }

    private fun extractDirAndStem(nameOrUrl: String): Pair<String, String> {
        val rawPath = if (nameOrUrl.startsWith("http://", ignoreCase = true) ||
            nameOrUrl.startsWith("https://", ignoreCase = true)
        ) {
            runCatching { URI(nameOrUrl).rawPath }.getOrNull()
                ?: nameOrUrl.substringAfter("://").substringAfter('/', "").substringBefore('?').substringBefore('#')
        } else {
            nameOrUrl.substringBefore('?').substringBefore('#')
        }
        val decoded = runCatching {
            URLDecoder.decode(rawPath.replace("+", "%2B"), "UTF-8")
        }.getOrDefault(rawPath).replace('\\', '/')

        val dir = decoded.substringBeforeLast('/', "").trimEnd('/').lowercase(Locale.US)
        val fileName = decoded.substringAfterLast('/')
        val stem = fileName.substringBeforeLast('.', fileName).trim()
        return dir to stem
    }
}
