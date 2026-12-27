package com.example.data.remote

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.net.Uri
import android.util.Log
import androidx.annotation.Keep
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.NoCredentialException
import com.example.R
import com.example.util.AppDebugLogger
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential.Companion.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
import com.google.firebase.Firebase
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.ServerTimestamp
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.security.MessageDigest

@Keep
@IgnoreExtraProperties
data class CloudUserProfile(
    @DocumentId val id: String = "",
    val userId: String = "",
    val displayName: String = "",
    val email: String = "",
    val photoUrl: String? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class CloudBrowserBookmark(
    @DocumentId val id: String = "",
    val userId: String = "",
    val title: String = "",
    val url: String = "",
    val source: String = "web",
    val faviconHost: String? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

tailrec fun Context?.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

fun attemptAutoSignIn(
    context: Context,
    credentialManager: CredentialManager,
    scope: CoroutineScope,
    onAuthSuccess: (FirebaseUser) -> Unit,
    onUnauthenticated: () -> Unit = {}
) {
    val existing = Firebase.auth.currentUser
    if (existing != null) {
        onAuthSuccess(existing)
        return
    }
    val activity = context.findActivity() ?: run {
        onUnauthenticated()
        return
    }
    val clientId = try {
        context.getString(R.string.default_web_client_id)
    } catch (_: Exception) {
        onUnauthenticated()
        return
    }
    val googleIdOption = GetGoogleIdOption.Builder()
        .setFilterByAuthorizedAccounts(true)
        .setServerClientId(clientId)
        .setAutoSelectEnabled(true)
        .build()
    val request = GetCredentialRequest.Builder()
        .addCredentialOption(googleIdOption)
        .build()
    scope.launch {
        try {
            val cred = credentialManager.getCredential(activity, request).credential
            if (cred is CustomCredential && cred.type == TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                val token = GoogleIdTokenCredential.createFrom(cred.data).idToken
                val authResult = Firebase.auth
                    .signInWithCredential(GoogleAuthProvider.getCredential(token, null))
                    .await()
                val user = authResult.user
                if (user != null) {
                    AppDebugLogger.info("Auth", "Auto sign-in Google berhasil (${user.email ?: user.uid})")
                    onAuthSuccess(user)
                } else {
                    onUnauthenticated()
                }
            } else {
                onUnauthenticated()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppDebugLogger.warn("Auth", "Auto sign-in Google dilewati", e.localizedMessage.orEmpty())
            onUnauthenticated()
        }
    }
}

fun onGoogleSignInClicked(
    context: Context,
    credentialManager: CredentialManager,
    scope: CoroutineScope,
    onAuthSuccess: (FirebaseUser) -> Unit,
    onAuthError: (String) -> Unit,
    onAuthCancelled: () -> Unit = {}
) {
    val activity = context.findActivity() ?: run {
        val msg = "Tidak dapat membuka Google Sign-In tanpa konteks Activity."
        AppDebugLogger.error("Auth", msg)
        onAuthError(msg)
        return
    }
    val clientId = try {
        context.getString(R.string.default_web_client_id)
    } catch (_: Exception) {
        val msg = "Konfigurasi Google Sign-In (default_web_client_id) belum tersedia."
        AppDebugLogger.error("Auth", msg)
        onAuthError(msg)
        return
    }
    AppDebugLogger.info("Auth", "Memulai Google Sign-In interaktif")
    val signInOption = GetSignInWithGoogleOption.Builder(serverClientId = clientId).build()
    val request = GetCredentialRequest.Builder()
        .addCredentialOption(signInOption)
        .build()
    scope.launch {
        try {
            val cred = credentialManager.getCredential(activity, request).credential
            if (cred is CustomCredential && cred.type == TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                val token = GoogleIdTokenCredential.createFrom(cred.data).idToken
                val authResult = Firebase.auth
                    .signInWithCredential(GoogleAuthProvider.getCredential(token, null))
                    .await()
                val user = authResult.user
                if (user != null) {
                    AppDebugLogger.info("Auth", "Google Sign-In berhasil (${user.email ?: user.uid})")
                    onAuthSuccess(user)
                } else {
                    val msg = "Autentikasi Google berhasil tanpa sesi pengguna."
                    AppDebugLogger.error("Auth", msg)
                    onAuthError(msg)
                }
            } else {
                val msg = "Tipe kredensial Google tidak dikenali."
                AppDebugLogger.error("Auth", msg)
                onAuthError(msg)
            }
        } catch (e: GetCredentialCancellationException) {
            Log.w("Auth", "Google Sign-In flow cancelled or dismissed: ${e.message}", e)
            AppDebugLogger.warn(
                "Auth",
                "Google Sign-In dibatalkan atau SHA-1 APK belum cocok di Firebase",
                e.message.orEmpty()
            )
            onAuthCancelled()
        } catch (e: NoCredentialException) {
            val msg = "Tidak ada akun Google tersedia di perangkat ini."
            Log.w("Auth", msg, e)
            AppDebugLogger.warn("Auth", msg, e.message.orEmpty())
            onAuthError(msg)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e("Auth", "Google Sign-In failed", e)
            val msg = e.localizedMessage?.ifBlank { null } ?: "Gagal masuk dengan akun Google."
            AppDebugLogger.error("Auth", "Google Sign-In gagal", "${e::class.java.simpleName}: $msg")
            onAuthError(msg)
        }
    }
}

fun signOutGoogle(
    credentialManager: CredentialManager,
    scope: CoroutineScope,
    onBeforeSignOut: () -> Unit = {},
    onSignOutComplete: () -> Unit = {}
) {
    onBeforeSignOut()
    scope.launch {
        withContext(NonCancellable) {
            try {
                credentialManager.clearCredentialState(ClearCredentialStateRequest())
            } catch (e: Exception) {
                Log.w("Auth", "Failed to clear credential state: ${e.message}")
            } finally {
                Firebase.auth.signOut()
                onSignOutComplete()
            }
        }
    }
}

class CloudSyncRepository(private val db: FirebaseFirestore) {

    constructor(context: Context) : this(
        context.applicationContext.getString(R.string.firestore_database_id)
            .trim()
            .takeIf { it.isNotEmpty() && it != "(default)" }
            ?.let { FirebaseFirestore.getInstance(it) }
            ?: FirebaseFirestore.getInstance()
    )

    private val auth = Firebase.auth

    private fun requireUserId(): String {
        val uid = auth.currentUser?.uid
        require(!uid.isNullOrBlank()) {
            "User must be signed in with Google before accessing Firestore."
        }
        return uid
    }

    fun observeBookmarks(uid: String): Flow<List<CloudBrowserBookmark>> = flow {
        val activeUid = auth.currentUser?.uid
        if (uid.isBlank() || activeUid != uid) {
            emit(emptyList())
            return@flow
        }
        val path = "users/$uid/bookmarks"
        emitAll(
            db.collection("users")
                .document(uid)
                .collection("bookmarks")
                .orderBy("updatedAt", Query.Direction.DESCENDING)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        CloudBrowserBookmark::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    suspend fun upsertUserProfile(user: FirebaseUser): Result<Unit> {
        var docPath = "users/${user.uid}"
        return try {
            val uid = requireUserId()
            require(uid == user.uid) { "Authenticated UID mismatch." }
            val docRef = db.collection("users").document(uid)
            docPath = docRef.path
            val safeName = (user.displayName?.trim().orEmpty())
                .ifBlank { user.email?.substringBefore('@').orEmpty() }
                .ifBlank { "Reader" }
                .take(80)
            val safeEmail = user.email?.trim().orEmpty().take(200)
            val safePhoto = user.photoUrl?.toString()?.trim()?.take(500)?.takeIf { it.isNotBlank() }

            val existing = docRef.get().await()
            if (existing.exists()) {
                val updateMap = buildMap<String, Any?> {
                    put("displayName", safeName)
                    put("email", safeEmail)
                    put("photoUrl", safePhoto)
                    put("updatedAt", FieldValue.serverTimestamp())
                }.filterValues { it != null }
                docRef.update(updateMap).await()
            } else {
                val createMap = buildMap<String, Any?> {
                    put("userId", uid)
                    put("displayName", safeName)
                    put("email", safeEmail)
                    put("photoUrl", safePhoto)
                    put("createdAt", FieldValue.serverTimestamp())
                    put("updatedAt", FieldValue.serverTimestamp())
                }.filterValues { it != null }
                docRef.set(createMap).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }

    suspend fun upsertBookmark(
        title: String,
        url: String,
        source: String,
        faviconHost: String? = null
    ): Result<Unit> {
        val cleanUrl = url.trim().take(1000)
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/bookmarks"
        return try {
            val uid = requireUserId()
            require(cleanUrl.length >= 8 && (cleanUrl.startsWith("http://") || cleanUrl.startsWith("https://"))) {
                "URL bookmark harus diawali http:// atau https://"
            }
            val parsedHost = runCatching { Uri.parse(cleanUrl).host.orEmpty() }
                .getOrDefault("")
                .removePrefix("www.")
            val safeHost = (faviconHost?.trim().orEmpty().ifBlank { parsedHost })
                .take(160)
                .takeIf { it.isNotBlank() }
            val safeTitle = title.trim()
                .ifBlank { parsedHost }
                .ifBlank { cleanUrl }
                .take(160)
            val safeSource = normalizeBookmarkSource(source)
            val bookmarkId = bookmarkIdForUrl(cleanUrl)

            val docRef = db.collection("users")
                .document(uid)
                .collection("bookmarks")
                .document(bookmarkId)
            docPath = docRef.path

            val existing = docRef.get().await()
            if (existing.exists()) {
                val updateMap = buildMap<String, Any?> {
                    put("title", safeTitle)
                    put("url", cleanUrl)
                    put("source", safeSource)
                    put("faviconHost", safeHost)
                    put("updatedAt", FieldValue.serverTimestamp())
                }.filterValues { it != null }
                docRef.update(updateMap).await()
            } else {
                val createMap = buildMap<String, Any?> {
                    put("userId", uid)
                    put("title", safeTitle)
                    put("url", cleanUrl)
                    put("source", safeSource)
                    put("faviconHost", safeHost)
                    put("createdAt", FieldValue.serverTimestamp())
                    put("updatedAt", FieldValue.serverTimestamp())
                }.filterValues { it != null }
                docRef.set(createMap).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }

    suspend fun deleteBookmark(bookmarkId: String): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/bookmarks/$bookmarkId"
        return try {
            val uid = requireUserId()
            require(bookmarkId.isNotBlank() && ID_REGEX.matches(bookmarkId)) {
                "ID bookmark tidak valid."
            }
            val docRef = db.collection("users")
                .document(uid)
                .collection("bookmarks")
                .document(bookmarkId)
            docPath = docRef.path
            docRef.delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }

    companion object {
        private val ID_REGEX = Regex("^[a-zA-Z0-9_\\-]+$")
        private val ALLOWED_SOURCES = setOf("shinigami", "nhentai", "doujindesu", "komiku", "voratoon", "web")

        fun normalizeBookmarkSource(raw: String): String {
            val clean = raw.trim().lowercase()
            return if (clean in ALLOWED_SOURCES) clean else "web"
        }

        fun bookmarkIdForUrl(url: String): String {
            val normalized = url.trim().removeSuffix("/").lowercase()
            val digest = MessageDigest.getInstance("SHA-256").digest(normalized.toByteArray(Charsets.UTF_8))
            val hex = digest.joinToString("") { "%02x".format(it) }
            return "bm_${hex.take(24)}"
        }
    }
}
