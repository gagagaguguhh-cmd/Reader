package com.example.util

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong

enum class DebugLogLevel {
    INFO,
    WARN,
    ERROR
}

data class DebugLogEntry(
    val id: Long,
    val timestamp: String,
    val level: DebugLogLevel,
    val tag: String,
    val message: String,
    val details: String = ""
)

/**
 * Lightweight in-memory ring buffer for runtime network, Cloudflare, and scraper diagnostics.
 * Cookie values are intentionally redacted (only cookie names are logged).
 */
object AppDebugLogger {
    private const val MAX_ENTRIES = 120
    private val nextId = AtomicLong(1L)
    private val lock = Any()
    private val buffer = ArrayDeque<DebugLogEntry>(MAX_ENTRIES)
    private val _entries = MutableStateFlow<List<DebugLogEntry>>(emptyList())
    val entries: StateFlow<List<DebugLogEntry>> = _entries.asStateFlow()

    private val timestampFormat = object : ThreadLocal<SimpleDateFormat>() {
        override fun initialValue(): SimpleDateFormat =
            SimpleDateFormat("HH:mm:ss.SSS", Locale.US)
    }

    private val sensitiveHeaderRegex = Regex(
        pattern = "(?i)(authorization|cookie|set-cookie|x-api-key)(\\s*[:=]\\s*)([^\\n;]+)"
    )
    private val bearerRegex = Regex("(?i)(bearer\\s+)[A-Za-z0-9\\-._~+/]+=*")
    private val cfTokenRegex = Regex("(?i)(cf_clearance|__cf_bm|cf_chl_[^=\\s]+)=[^;\\s]+")

    fun info(tag: String, message: String, details: String = "") =
        log(DebugLogLevel.INFO, tag, message, details)

    fun warn(tag: String, message: String, details: String = "") =
        log(DebugLogLevel.WARN, tag, message, details)

    fun error(tag: String, message: String, details: String = "") =
        log(DebugLogLevel.ERROR, tag, message, details)

    fun log(level: DebugLogLevel, tag: String, message: String, details: String = "") {
        val ts = runCatching {
            timestampFormat.get()?.format(Date())
        }.getOrNull() ?: "--:--:--.---"
        val safeMessage = redactSensitiveValues(message)
        val safeDetails = redactSensitiveValues(details.trim())
        val entry = DebugLogEntry(
            id = nextId.getAndIncrement(),
            timestamp = ts,
            level = level,
            tag = tag.ifBlank { "App" },
            message = safeMessage,
            details = safeDetails
        )
        synchronized(lock) {
            if (buffer.size >= MAX_ENTRIES) {
                buffer.removeFirst()
            }
            buffer.addLast(entry)
            _entries.value = buffer.toList().asReversed()
        }
    }

    fun clear() {
        synchronized(lock) {
            buffer.clear()
            _entries.value = emptyList()
        }
    }

    fun formatAsText(entries: List<DebugLogEntry> = _entries.value): String {
        if (entries.isEmpty()) return "Belum ada log."
        return entries.joinToString("\n\n") { e -> formatSingleEntry(e) }
    }

    fun formatSingleEntry(e: DebugLogEntry): String = buildString {
        append("[${e.timestamp}] [${e.level.name}] [${e.tag}] ${e.message}")
        if (e.details.isNotBlank()) {
            append("\n  ").append(e.details.replace("\n", "\n  "))
        }
    }

    /**
     * Masks cookie values so logs show only which keys exist (e.g. "cf_clearance, __cf_bm").
     */
    fun cookieNamesSummary(rawCookie: String?): String {
        if (rawCookie.isNullOrBlank()) return "(none)"
        val names = rawCookie.split(";")
            .map { it.substringBefore("=").trim() }
            .filter { it.isNotBlank() }
            .distinct()
        return if (names.isEmpty()) "(none)" else names.joinToString(", ")
    }

    fun compactBodySnippet(raw: String?, maxLen: Int = 320): String {
        if (raw.isNullOrBlank()) return "(empty)"
        val singleLine = redactSensitiveValues(
            raw.replace(Regex("\\s+"), " ").trim()
        )
        return if (singleLine.length > maxLen) {
            singleLine.take(maxLen) + "…"
        } else {
            singleLine
        }
    }

    fun redactSensitiveValues(raw: String): String {
        if (raw.isBlank()) return raw
        return raw
            .replace(sensitiveHeaderRegex) { m -> "${m.groupValues[1]}${m.groupValues[2]}[REDACTED]" }
            .replace(bearerRegex) { m -> "${m.groupValues[1]}[REDACTED]" }
            .replace(cfTokenRegex) { m -> "${m.groupValues[1]}=[REDACTED]" }
    }
}
