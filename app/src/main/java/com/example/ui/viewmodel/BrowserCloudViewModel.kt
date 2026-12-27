package com.example.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.AppContainer
import com.example.data.remote.CloudBrowserBookmark
import com.example.data.remote.CloudSyncRepository
import com.example.util.AppDebugLogger
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

data class LocalBrowserBookmark(
    val id: String,
    val title: String,
    val url: String,
    val source: String,
    val host: String,
    val updatedAtMs: Long
)

data class BrowserBookmarkUi(
    val id: String,
    val title: String,
    val url: String,
    val source: String,
    val host: String,
    val updatedAtMs: Long,
    val isCloudSynced: Boolean
)

object LocalBookmarksJsonCodec {
    fun parse(raw: String): List<LocalBrowserBookmark> {
        if (raw.isBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val url = obj.optString("url").trim()
                    if (url.isBlank()) continue
                    add(
                        LocalBrowserBookmark(
                            id = obj.optString("id").ifBlank { CloudSyncRepository.bookmarkIdForUrl(url) },
                            title = obj.optString("title").ifBlank { url },
                            url = url,
                            source = CloudSyncRepository.normalizeBookmarkSource(obj.optString("source")),
                            host = obj.optString("host"),
                            updatedAtMs = obj.optLong("updatedAtMs", 0L)
                        )
                    )
                }
            }.sortedByDescending { it.updatedAtMs }
        }.getOrDefault(emptyList())
    }

    fun serialize(items: List<LocalBrowserBookmark>): String {
        val arr = JSONArray()
        items.distinctBy { it.id }.take(200).forEach { item ->
            arr.put(
                JSONObject().apply {
                    put("id", item.id)
                    put("title", item.title)
                    put("url", item.url)
                    put("source", item.source)
                    put("host", item.host)
                    put("updatedAtMs", item.updatedAtMs)
                }
            )
        }
        return arr.toString()
    }
}

private fun friendlyFirestoreError(error: Throwable, fallback: String): String {
    val fe = generateSequence(error) { it.cause }
        .filterIsInstance<FirebaseFirestoreException>()
        .firstOrNull()
    return when (fe?.code) {
        FirebaseFirestoreException.Code.PERMISSION_DENIED ->
            "Akses Firestore ditolak. Pastikan login Google aktif & aturan database terpasang."
        FirebaseFirestoreException.Code.UNAVAILABLE ->
            "Koneksi ke Firestore sedang tidak tersedia. Coba lagi saat online."
        FirebaseFirestoreException.Code.UNAUTHENTICATED ->
            "Sesi login Google berakhir. Silakan masuk ulang."
        else -> fe?.localizedMessage?.ifBlank { null }
            ?: error.localizedMessage?.ifBlank { null }
            ?: fallback
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class CloudBookmarksViewModel(
    private val uid: String,
    private val container: AppContainer
) : ViewModel() {

    private val _syncActive = MutableStateFlow(uid.isNotBlank())
    private val _isSyncing = MutableStateFlow(false)
    val isSyncing: StateFlow<Boolean> = _isSyncing.asStateFlow()

    private val _syncMessage = MutableStateFlow<String?>(null)
    val syncMessage: StateFlow<String?> = _syncMessage.asStateFlow()

    private val _syncIsError = MutableStateFlow(false)
    val syncIsError: StateFlow<Boolean> = _syncIsError.asStateFlow()

    private val _hasLoadedSnapshot = MutableStateFlow(false)
    val hasLoadedSnapshot: StateFlow<Boolean> = _hasLoadedSnapshot.asStateFlow()

    val cloudBookmarks: StateFlow<List<CloudBrowserBookmark>> = _syncActive
        .flatMapLatest { active ->
            if (!active || uid.isBlank()) {
                flowOf(emptyList())
            } else {
                container.cloudSyncRepository.observeBookmarks(uid)
                    .onEach { _hasLoadedSnapshot.value = true }
                    .catch { error ->
                        val fe = generateSequence(error) { it.cause }
                            .filterIsInstance<FirebaseFirestoreException>()
                            .firstOrNull()
                        if (fe == null && error is CancellationException) throw error
                        val msg = friendlyFirestoreError(error, "Sinkronisasi cloud tertunda.")
                        AppDebugLogger.error("Firestore", "Gagal memuat bookmark cloud", msg)
                        _syncIsError.value = true
                        _syncMessage.value = msg
                        emit(emptyList())
                    }
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun prepareForSignOut() {
        _syncActive.value = false
        _hasLoadedSnapshot.value = false
    }

    fun syncUserProfile(user: FirebaseUser) {
        if (user.uid != uid || uid.isBlank()) return
        viewModelScope.launch {
            val res = container.cloudSyncRepository.upsertUserProfile(user)
            res.onSuccess {
                AppDebugLogger.info("Firestore", "Profil akun disinkronkan (${user.email ?: user.uid})")
            }.onFailure { err ->
                val msg = friendlyFirestoreError(err, "Gagal menyinkronkan profil akun ke Firestore.")
                AppDebugLogger.error("Firestore", "Gagal sinkron profil akun", msg)
                _syncIsError.value = true
                _syncMessage.value = msg
            }
        }
    }

    fun upsertBookmark(title: String, url: String, source: String, host: String? = null) {
        if (!_syncActive.value || uid.isBlank()) return
        viewModelScope.launch {
            _isSyncing.value = true
            val res = container.cloudSyncRepository.upsertBookmark(
                title = title,
                url = url,
                source = source,
                faviconHost = host
            )
            _isSyncing.value = false
            res.onFailure { err ->
                val msg = friendlyFirestoreError(err, "Gagal menyimpan bookmark ke cloud.")
                AppDebugLogger.error("Firestore", "Gagal simpan bookmark", msg)
                _syncIsError.value = true
                _syncMessage.value = msg
            }
        }
    }

    fun deleteBookmark(bookmarkId: String) {
        if (!_syncActive.value || uid.isBlank()) return
        viewModelScope.launch {
            val res = container.cloudSyncRepository.deleteBookmark(bookmarkId)
            res.onFailure { err ->
                val msg = friendlyFirestoreError(err, "Gagal menghapus bookmark dari cloud.")
                AppDebugLogger.error("Firestore", "Gagal hapus bookmark", msg)
                _syncIsError.value = true
                _syncMessage.value = msg
            }
        }
    }

    fun syncLocalBookmarksToCloud(
        localItems: List<LocalBrowserBookmark>,
        silentWhenNothingToUpload: Boolean = false
    ) {
        if (!_syncActive.value || uid.isBlank() || _isSyncing.value) return
        viewModelScope.launch {
            val existingIds = cloudBookmarks.value.mapTo(hashSetOf()) {
                it.id.ifBlank { CloudSyncRepository.bookmarkIdForUrl(it.url) }
            }
            val pending = localItems.filterNot { it.id in existingIds }
            if (pending.isEmpty()) {
                if (!silentWhenNothingToUpload) {
                    _syncIsError.value = false
                    _syncMessage.value = "Bookmark cloud sudah sinkron (${cloudBookmarks.value.size} item)."
                }
                return@launch
            }
            _isSyncing.value = true
            var uploaded = 0
            var failed = 0
            var lastErr: Throwable? = null
            pending.forEach { item ->
                val res = container.cloudSyncRepository.upsertBookmark(
                    title = item.title,
                    url = item.url,
                    source = item.source,
                    faviconHost = item.host
                )
                if (res.isSuccess) {
                    uploaded++
                } else {
                    failed++
                    lastErr = res.exceptionOrNull()
                }
            }
            _isSyncing.value = false
            when {
                failed > 0 && uploaded == 0 -> {
                    val msg = lastErr?.let { friendlyFirestoreError(it, "Gagal menyinkronkan bookmark ke cloud.") }
                        ?: "Gagal menyinkronkan $failed bookmark ke cloud."
                    AppDebugLogger.error("Firestore", "Sinkron bookmark gagal ($failed item)", msg)
                    _syncIsError.value = true
                    _syncMessage.value = msg
                }
                failed > 0 -> {
                    _syncIsError.value = true
                    _syncMessage.value = "$uploaded bookmark tersinkron, $failed gagal."
                }
                uploaded > 0 -> {
                    AppDebugLogger.info("Firestore", "$uploaded bookmark lokal berhasil disinkronkan")
                    _syncIsError.value = false
                    _syncMessage.value = "$uploaded bookmark berhasil disinkronkan ke akun Google."
                }
            }
        }
    }

    fun clearMessage() {
        _syncMessage.value = null
        _syncIsError.value = false
    }
}
