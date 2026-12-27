package com.example.data.remote

import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

data class AppChangelogEntry(
    val version: String,
    val date: String,
    val items: List<String>
)

data class AppUpdateInfo(
    val app: String = "Reader",
    val current: String = "",
    val updateAvailable: Boolean = false,
    val required: Boolean = false,
    val latest: String = "",
    val minSupported: String = "",
    val downloadUrl: String = "",
    val changelog: List<AppChangelogEntry> = emptyList(),
    val updatedAt: String = ""
)

data class SuggestResult(
    val ok: Boolean,
    val id: String
)

enum class SuggestType(
    val apiValue: String,
    val label: String,
    val placeholder: String
) {
    FITUR(
        apiValue = "fitur",
        label = "Fitur / Sumber",
        placeholder = "Contoh: Tolong tambahin situs komik baru atau fitur baca..."
    ),
    BUG(
        apiValue = "bug",
        label = "Lapor Bug",
        placeholder = "Ceritakan error yang terjadi dan cara mengulangnya..."
    ),
    USULAN(
        apiValue = "usulan",
        label = "Usulan Umum",
        placeholder = "Saran tampilan, navigasi, atau pengalaman membaca..."
    ),
    LAIN(
        apiValue = "lain",
        label = "Lainnya",
        placeholder = "Tulis masukanmu untuk developer..."
    )
}

/**
 * Public client for Reader's Vercel backend (update checker & user suggestions).
 * Intentionally only uses zero-auth public endpoints — no admin keys live in the app.
 */
object AppBackendApiClient {
    private const val BASE_URL = "https://reader-pi-ebon.vercel.app"
    private const val TIMEOUT_MS = 10_000

    fun deviceLabel(): String =
        "${Build.MANUFACTURER.orEmpty()} ${Build.MODEL.orEmpty()}"
            .trim()
            .ifBlank { "Android" }
            .take(80)

    suspend fun checkForUpdate(currentVersion: String): Result<AppUpdateInfo> = withContext(Dispatchers.IO) {
        runCatching {
            val encoded = URLEncoder.encode(currentVersion.trim(), "UTF-8")
            val url = URL("$BASE_URL/api/update?current=$encoded")
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                setRequestProperty("Accept", "application/json")
                connectTimeout = TIMEOUT_MS
                readTimeout = TIMEOUT_MS
            }
            try {
                val code = conn.responseCode
                val raw = readStreamText(
                    if (code in 200..299) conn.inputStream else conn.errorStream
                )
                if (code !in 200..299) {
                    val serverErr = runCatching { JSONObject(raw).optString("error") }.getOrDefault("")
                    throw IllegalStateException(
                        serverErr.ifBlank { "Gagal mengecek pembaruan (HTTP $code)." }
                    )
                }
                val json = JSONObject(raw)
                val logArray = json.optJSONArray("changelog") ?: JSONArray()
                val changelog = buildList {
                    for (i in 0 until logArray.length()) {
                        val obj = logArray.optJSONObject(i) ?: continue
                        val version = obj.optString("version").trim()
                        val date = obj.optString("date").trim()
                        val itemsArr = obj.optJSONArray("items") ?: JSONArray()
                        val items = buildList {
                            for (j in 0 until itemsArr.length()) {
                                val text = itemsArr.optString(j).trim()
                                if (text.isNotEmpty()) add(text)
                            }
                        }
                        if (version.isNotEmpty() || items.isNotEmpty()) {
                            add(AppChangelogEntry(version = version, date = date, items = items))
                        }
                    }
                }
                val rawDownloadUrl = json.optString("downloadUrl").trim()
                val safeDownloadUrl = if (rawDownloadUrl.startsWith("https://", ignoreCase = true)) {
                    rawDownloadUrl
                } else {
                    ""
                }
                AppUpdateInfo(
                    app = json.optString("app", "Reader"),
                    current = json.optString("current", currentVersion),
                    updateAvailable = json.optBoolean("updateAvailable", false),
                    required = json.optBoolean("required", false),
                    latest = json.optString("latest", currentVersion),
                    minSupported = json.optString("minSupported", ""),
                    downloadUrl = safeDownloadUrl,
                    changelog = changelog,
                    updatedAt = json.optString("updatedAt", "")
                )
            } finally {
                conn.disconnect()
            }
        }
    }

    suspend fun submitSuggestion(
        type: SuggestType,
        message: String,
        contact: String,
        appVersion: String,
        device: String = deviceLabel()
    ): Result<SuggestResult> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanMsg = message.trim()
            require(cleanMsg.length >= 3) { "Pesan minimal 3 karakter." }
            require(cleanMsg.length <= 1000) { "Pesan maksimal 1000 karakter." }
            val cleanContact = contact.trim().take(200)

            val payload = JSONObject().apply {
                put("type", type.apiValue)
                put("message", cleanMsg)
                if (cleanContact.isNotEmpty()) {
                    put("contact", cleanContact)
                }
                put("appVersion", appVersion.trim().take(20))
                put("device", device.trim().take(80))
            }.toString()

            val url = URL("$BASE_URL/api/suggest")
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                setRequestProperty("Accept", "application/json")
                connectTimeout = TIMEOUT_MS
                readTimeout = TIMEOUT_MS
                doOutput = true
            }
            try {
                conn.outputStream.use { out ->
                    out.write(payload.toByteArray(Charsets.UTF_8))
                }
                val code = conn.responseCode
                val raw = readStreamText(
                    if (code in 200..299) conn.inputStream else conn.errorStream
                )
                if (code !in 200..299) {
                    val serverErr = runCatching { JSONObject(raw).optString("error") }.getOrDefault("")
                    throw IllegalStateException(
                        serverErr.ifBlank { "Gagal mengirim usulan (HTTP $code)." }
                    )
                }
                val json = JSONObject(raw)
                val ok = json.optBoolean("ok", code == 201)
                val id = json.optString("id").trim()
                if (!ok) {
                    throw IllegalStateException(
                        json.optString("error").ifBlank { "Server menolak usulan." }
                    )
                }
                SuggestResult(ok = true, id = id)
            } finally {
                conn.disconnect()
            }
        }
    }

    private fun readStreamText(stream: java.io.InputStream?): String {
        if (stream == null) return ""
        return BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).use { reader ->
            val sb = StringBuilder()
            var line: String? = reader.readLine()
            while (line != null) {
                sb.append(line)
                line = reader.readLine()
            }
            sb.toString()
        }
    }
}
