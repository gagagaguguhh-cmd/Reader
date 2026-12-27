package com.example.util

import java.text.DecimalFormat
import java.util.Calendar
import java.util.Locale

object Formatters {
    private val chapterNumFormat = DecimalFormat("0.##")

    fun formatChapterNumber(number: Double): String {
        return chapterNumFormat.format(number)
    }

    fun formatBytes(bytes: Long): String {
        if (bytes <= 0L) return "0 B"
        val kb = 1024.0
        val mb = kb * 1024.0
        val gb = mb * 1024.0
        return when {
            bytes >= gb -> String.format(Locale.US, "%.2f GB", bytes / gb)
            bytes >= mb -> String.format(Locale.US, "%.1f MB", bytes / mb)
            bytes >= kb -> String.format(Locale.US, "%.0f KB", bytes / kb)
            else -> "$bytes B"
        }
    }

    fun formatSpeed(bytesPerSecond: Long): String {
        if (bytesPerSecond <= 0L) return "0 KB/s"
        return "${formatBytes(bytesPerSecond)}/s"
    }

    fun dayBucketLabel(timestamp: Long): String {
        val now = Calendar.getInstance()
        val target = Calendar.getInstance().apply { timeInMillis = timestamp }

        val sameYear = now.get(Calendar.YEAR) == target.get(Calendar.YEAR)
        val dayDiff = now.get(Calendar.DAY_OF_YEAR) - target.get(Calendar.DAY_OF_YEAR)

        return when {
            sameYear && dayDiff == 0 -> "Hari Ini"
            sameYear && dayDiff == 1 -> "Kemarin"
            else -> "Lebih Lama"
        }
    }

    fun formatClock(timestamp: Long): String {
        val cal = Calendar.getInstance().apply { timeInMillis = timestamp }
        return String.format(
            Locale.US,
            "%02d:%02d",
            cal.get(Calendar.HOUR_OF_DAY),
            cal.get(Calendar.MINUTE)
        )
    }

    private val HTML_TAG_REGEX = Regex("<[^>]+>")
    private val HTML_BREAK_REGEX = Regex("(?i)<br\\s*/?>|</p\\s*>|</div\\s*>|</li\\s*>")
    private val HTML_NUMERIC_DEC_REGEX = Regex("&#(\\d+);")
    private val HTML_NUMERIC_HEX_REGEX = Regex("&#[xX]([0-9a-fA-F]+);")
    private val LEADING_SYNOPSIS_REGEX = Regex("(?i)^(sinopsis|synopsis|ringkasan|deskripsi)\\s*[:\\-]?\\s*")
    private val MULTI_SPACE_REGEX = Regex("[ \\t\\x0B\\f\\r]+")
    private val MULTI_NEWLINE_REGEX = Regex("\\n{3,}")

    /**
     * Decodes single- or double-escaped HTML entities, strips HTML tags,
     * removes redundant leading "Sinopsis:" headings, and normalizes whitespace.
     */
    fun cleanSynopsis(raw: String): String {
        if (raw.isBlank()) return ""
        var text = raw

        // Unescape up to 3 passes to handle double-escaped payloads like &amp;lt;p&amp;gt;
        repeat(3) {
            val prev = text
            text = decodeHtmlEntities(text)
            if (text == prev) return@repeat
        }

        // Convert structural closing/break tags to newlines before stripping all tags
        text = HTML_BREAK_REGEX.replace(text, "\n")
        text = HTML_TAG_REGEX.replace(text, "")

        // Decode once more in case tags wrapped entities
        text = decodeHtmlEntities(text)

        // Normalize whitespace per line and collapse excessive blank lines
        text = text.lines()
            .map { line -> MULTI_SPACE_REGEX.replace(line.replace('\u00A0', ' '), " ").trim() }
            .joinToString("\n")
        text = MULTI_NEWLINE_REGEX.replace(text, "\n\n").trim()

        // Strip redundant leading "Sinopsis:" label
        text = LEADING_SYNOPSIS_REGEX.replace(text, "").trim()
        return text
    }

    private fun decodeHtmlEntities(input: String): String {
        var out = input
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&apos;", "'")
            .replace("&#39;", "'")
            .replace("&nbsp;", " ")
            .replace("&ndash;", "–")
            .replace("&mdash;", "—")
            .replace("&hellip;", "…")
            .replace("&lsquo;", "‘")
            .replace("&rsquo;", "’")
            .replace("&ldquo;", "“")
            .replace("&rdquo;", "”")
        out = HTML_NUMERIC_DEC_REGEX.replace(out) { match ->
            val code = match.groupValues[1].toIntOrNull()
            if (code != null && code in 1..0x10FFFF) {
                runCatching { String(Character.toChars(code)) }.getOrDefault(match.value)
            } else match.value
        }
        out = HTML_NUMERIC_HEX_REGEX.replace(out) { match ->
            val code = match.groupValues[1].toIntOrNull(16)
            if (code != null && code in 1..0x10FFFF) {
                runCatching { String(Character.toChars(code)) }.getOrDefault(match.value)
            } else match.value
        }
        // Decode &amp; last so &amp;lt; becomes &lt; cleanly on the next pass
        out = out.replace("&amp;", "&")
        return out
    }
}

