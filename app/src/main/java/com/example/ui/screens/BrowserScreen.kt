package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import android.view.ViewGroup
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.Bookmarks
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DesktopWindows
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Feedback
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.example.data.remote.CloudBrowserBookmark
import com.example.data.remote.CloudSyncRepository
import com.example.data.remote.MangaSource
import com.example.data.remote.ParsedSourceTarget
import com.example.ui.browser.BrowserSessionManager
import com.example.ui.components.BrowserCatalogGuideCard
import com.example.ui.components.CATALOG_GUIDE_STEP_ADD_CATALOG
import com.example.ui.components.CATALOG_GUIDE_STEP_BROWSE_DETAIL
import com.example.ui.components.CATALOG_GUIDE_STEP_PICK_SOURCE
import com.example.ui.components.DebugLogSheet
import com.example.ui.viewmodel.BrowserBookmarkUi
import com.example.ui.viewmodel.BrowserBusyAction
import com.example.ui.viewmodel.BrowserViewModel
import com.example.ui.viewmodel.LocalBrowserBookmark
import com.example.util.AppDebugLogger
import com.example.util.DebugLogLevel
import com.google.firebase.auth.FirebaseUser

@Composable
fun BrowserScreen(
    viewModel: BrowserViewModel,
    sessionManager: BrowserSessionManager,
    currentUser: FirebaseUser? = null,
    cloudBookmarks: List<CloudBrowserBookmark> = emptyList(),
    isCloudSyncing: Boolean = false,
    hasLoadedCloudSnapshot: Boolean = false,
    cloudSyncMessage: String? = null,
    cloudSyncIsError: Boolean = false,
    onClearCloudMessage: () -> Unit = {},
    onGoogleSignIn: () -> Unit = {},
    onGoogleSignOut: () -> Unit = {},
    onUpsertCloudBookmark: (title: String, url: String, source: String, host: String?) -> Unit = { _, _, _, _ -> },
    onDeleteCloudBookmark: (bookmarkId: String) -> Unit = {},
    onSyncLocalBookmarksToCloud: (List<LocalBrowserBookmark>) -> Unit = {},
    onAutoSyncLocalBookmarksToCloud: (List<LocalBrowserBookmark>) -> Unit = {},
    initialUrl: String? = null,
    onOpenSeries: (String) -> Unit,
    onOpenSuggest: () -> Unit = {},
    onEnsureNotificationPermission: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snap by sessionManager.snapshot.collectAsStateWithLifecycle()
    val oauthPopup by sessionManager.oauthPopup.collectAsStateWithLifecycle()
    val shieldPrefEnabled by viewModel.adShieldEnabled.collectAsStateWithLifecycle()
    val desktopModePref by viewModel.desktopMode.collectAsStateWithLifecycle()
    val hibernateMinutesPref by viewModel.browserHibernateMinutes.collectAsStateWithLifecycle()
    val enabledSources by viewModel.enabledBrowserSources.collectAsStateWithLifecycle()
    val sourcesPickerCompleted by viewModel.browserSourcesPickerCompleted.collectAsStateWithLifecycle()
    val catalogGuideCompleted by viewModel.catalogGuideCompleted.collectAsStateWithLifecycle()
    val catalogMangaIds by viewModel.catalogMangaIds.collectAsStateWithLifecycle()
    val localBookmarks by viewModel.localBookmarks.collectAsStateWithLifecycle()
    val siteStatuses by viewModel.siteStatuses.collectAsStateWithLifecycle()
    val latestHibernateMinutes by rememberUpdatedState(hibernateMinutesPref)

    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val debugEntries by AppDebugLogger.entries.collectAsStateWithLifecycle()
    val errorLogCount = remember(debugEntries) { debugEntries.count { it.level == DebugLogLevel.ERROR } }

    var urlInput by remember { mutableStateOf("") }
    var isEditingUrl by remember { mutableStateOf(false) }
    var showToolsMenu by remember { mutableStateOf(false) }
    var showDebugLog by remember { mutableStateOf(false) }
    var showBookmarksSheet by remember { mutableStateOf(false) }
    var showSessionsSheet by remember { mutableStateOf(false) }
    var showAccountSheet by remember { mutableStateOf(false) }
    var showSourcePicker by remember { mutableStateOf(false) }
    var sourcePickerAutoShown by remember { mutableStateOf(false) }
    var guideStep by remember { mutableStateOf(CATALOG_GUIDE_STEP_PICK_SOURCE) }
    val showCatalogGuide = catalogGuideCompleted == false

    LaunchedEffect(sourcesPickerCompleted, catalogGuideCompleted) {
        if (!sourcePickerAutoShown && sourcesPickerCompleted == false && catalogGuideCompleted == true) {
            sourcePickerAutoShown = true
            showSourcePicker = true
        }
    }

    LaunchedEffect(showCatalogGuide, snap.isOnStartPage, snap.detectedTarget) {
        if (showCatalogGuide) {
            when {
                snap.detectedTarget != null -> guideStep = CATALOG_GUIDE_STEP_ADD_CATALOG
                !snap.isOnStartPage && guideStep == CATALOG_GUIDE_STEP_PICK_SOURCE -> {
                    guideStep = CATALOG_GUIDE_STEP_BROWSE_DETAIL
                }
            }
        }
    }

    LaunchedEffect(showCatalogGuide) {
        if (showCatalogGuide && snap.isOnStartPage) {
            guideStep = CATALOG_GUIDE_STEP_PICK_SOURCE
        }
    }

    val mergedBookmarks = remember(localBookmarks, cloudBookmarks, currentUser) {
        if (currentUser == null) {
            localBookmarks.map {
                BrowserBookmarkUi(
                    id = it.id,
                    title = it.title,
                    url = it.url,
                    source = it.source,
                    host = it.host,
                    updatedAtMs = it.updatedAtMs,
                    isCloudSynced = false
                )
            }
        } else {
            val cloudById = cloudBookmarks.associateBy { it.id.ifBlank { CloudSyncRepository.bookmarkIdForUrl(it.url) } }
            val cloudItems = cloudBookmarks.map {
                val id = it.id.ifBlank { CloudSyncRepository.bookmarkIdForUrl(it.url) }
                BrowserBookmarkUi(
                    id = id,
                    title = it.title.ifBlank { it.url },
                    url = it.url,
                    source = it.source,
                    host = it.faviconHost.orEmpty(),
                    updatedAtMs = it.updatedAt?.toDate()?.time ?: System.currentTimeMillis(),
                    isCloudSynced = true
                )
            }
            val localOnly = localBookmarks
                .filterNot { it.id in cloudById }
                .map {
                    BrowserBookmarkUi(
                        id = it.id,
                        title = it.title,
                        url = it.url,
                        source = it.source,
                        host = it.host,
                        updatedAtMs = it.updatedAtMs,
                        isCloudSynced = false
                    )
                }
            (cloudItems + localOnly).distinctBy { it.id }
        }
    }

    val currentBookmarkId = remember(snap.currentUrl) {
        if (snap.currentUrl.startsWith("http")) CloudSyncRepository.bookmarkIdForUrl(snap.currentUrl) else ""
    }
    val isCurrentBookmarked = remember(mergedBookmarks, currentBookmarkId, snap.isOnStartPage) {
        !snap.isOnStartPage && currentBookmarkId.isNotBlank() && mergedBookmarks.any { it.id == currentBookmarkId }
    }

    fun toggleCurrentBookmark() {
        val url = snap.currentUrl
        if (!url.startsWith("http")) return
        val bmId = CloudSyncRepository.bookmarkIdForUrl(url)
        if (isCurrentBookmarked) {
            viewModel.deleteLocalBookmark(bmId)
            if (currentUser != null) onDeleteCloudBookmark(bmId)
            viewModel.showStatusMessage("Bookmark dihapus.")
        } else {
            val src = snap.detectedTarget?.source ?: inferSourceFromUrl(url)
            val title = cleanSiteTitle(snap.pageTitle, snap.detectedTarget).ifBlank { url }
            val saved = viewModel.addOrUpdateLocalBookmark(title = title, url = url, source = src)
            if (saved != null && currentUser != null) {
                onUpsertCloudBookmark(saved.title, saved.url, saved.source, saved.host.ifBlank { null })
            }
            viewModel.showStatusMessage("Disimpan ke bookmark.")
        }
    }

    fun deleteBookmark(bm: BrowserBookmarkUi) {
        viewModel.deleteLocalBookmark(bm.id)
        if (currentUser != null) onDeleteCloudBookmark(bm.id)
    }

    fun navigateInput(raw: String) {
        val targetUrl = buildNavigationUrl(raw) ?: return
        isEditingUrl = false
        urlInput = targetUrl
        focusManager.clearFocus()
        sessionManager.loadUrl(targetUrl, approveHost = true)
    }

    LaunchedEffect(Unit) {
        viewModel.refreshSiteStatuses()
        runCatching {
            coil.Coil.imageLoader(context).memoryCache?.trimMemory(android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW)
        }
    }

    LaunchedEffect(shieldPrefEnabled) {
        sessionManager.setAdShieldEnabled(shieldPrefEnabled)
    }

    LaunchedEffect(desktopModePref) {
        if (snap.desktopMode != desktopModePref) {
            sessionManager.setDesktopMode(desktopModePref)
        }
    }

    LaunchedEffect(snap.lastBlockedNonce) {
        if (snap.lastBlockedMessage != null) {
            kotlinx.coroutines.delay(2200L)
            sessionManager.clearBlockedToast()
        }
    }

    LaunchedEffect(snap.currentUrl, snap.isOnStartPage, isEditingUrl) {
        if (!isEditingUrl) {
            urlInput = if (snap.isOnStartPage) "" else snap.currentUrl
        }
    }

    LaunchedEffect(initialUrl) {
        if (!initialUrl.isNullOrBlank()) {
            sessionManager.loadUrl(initialUrl, approveHost = true)
        }
    }

    LaunchedEffect(state.openMangaIdEvent) {
        val targetId = state.openMangaIdEvent
        if (targetId != null) {
            viewModel.consumeOpenMangaEvent()
            onOpenSeries(targetId)
        }
    }

    var autoSyncedUid by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(currentUser?.uid, hasLoadedCloudSnapshot, localBookmarks.size) {
        val uid = currentUser?.uid
        if (uid == null) {
            autoSyncedUid = null
        } else if (hasLoadedCloudSnapshot && localBookmarks.isNotEmpty() && autoSyncedUid != uid) {
            autoSyncedUid = uid
            onAutoSyncLocalBookmarksToCloud(localBookmarks)
        }
    }

    BackHandler(enabled = !snap.isOnStartPage || snap.findActive) {
        if (snap.findActive) {
            sessionManager.toggleFindInPage(false)
        } else {
            sessionManager.goBack()
        }
    }

    DisposableEffect(sessionManager) {
        onDispose {
            sessionManager.detachFromHost(latestHibernateMinutes)
        }
    }

    if (showDebugLog) {
        DebugLogSheet(onDismiss = { showDebugLog = false })
    }

    if (showBookmarksSheet) {
        BrowserBookmarksSheet(
            bookmarks = mergedBookmarks,
            canBookmarkCurrentPage = !snap.isOnStartPage && snap.currentUrl.startsWith("http"),
            currentPageTitle = cleanSiteTitle(snap.pageTitle, snap.detectedTarget),
            currentPageUrl = snap.currentUrl,
            isCurrentBookmarked = isCurrentBookmarked,
            onToggleCurrentBookmark = ::toggleCurrentBookmark,
            onOpenBookmark = { bm ->
                isEditingUrl = false
                sessionManager.loadUrl(bm.url, approveHost = true)
            },
            onDeleteBookmark = ::deleteBookmark,
            onDismiss = { showBookmarksSheet = false }
        )
    }

    if (showSessionsSheet) {
        BrowserSessionsSheet(
            siteStatuses = siteStatuses,
            desktopMode = desktopModePref,
            onVerifyHost = viewModel::verifyHostSession,
            onClearHost = viewModel::clearHostSession,
            onDismiss = { showSessionsSheet = false }
        )
    }

    if (showAccountSheet) {
        BrowserAccountSheet(
            currentUser = currentUser,
            isCloudSyncing = isCloudSyncing,
            localBookmarksCount = localBookmarks.size,
            cloudBookmarksCount = cloudBookmarks.size,
            syncMessage = cloudSyncMessage,
            syncIsError = cloudSyncIsError,
            onSignInClicked = {
                showAccountSheet = false
                onGoogleSignIn()
            },
            onSyncLocalToCloud = { onSyncLocalBookmarksToCloud(localBookmarks) },
            onSignOutClicked = {
                showAccountSheet = false
                onGoogleSignOut()
            },
            onDismiss = { showAccountSheet = false }
        )
    }

    if (showSourcePicker) {
        BrowserSourcePickerSheet(
            selectedSources = enabledSources,
            isFirstTime = sourcesPickerCompleted == false,
            onSave = { selected ->
                viewModel.saveEnabledBrowserSources(selected)
                showSourcePicker = false
            },
            onDismiss = {
                if (sourcesPickerCompleted == false) {
                    viewModel.saveEnabledBrowserSources(enabledSources)
                }
                showSourcePicker = false
            }
        )
    }

    oauthPopup?.let { popupReq ->
        BrowserOAuthPopupDialog(
            popupRequest = popupReq,
            desktopMode = desktopModePref,
            onDismiss = {
                sessionManager.flushCookies()
                viewModel.refreshSiteStatuses()
                sessionManager.dismissOAuthPopup()
            }
        )
    }

    val detectedTarget = snap.detectedTarget
    val actionUrl = snap.detectedUrl.ifBlank { snap.currentUrl }
    val bannerMessage = state.statusMessage ?: cloudSyncMessage
    val isBannerError = (state.statusMessage != null && state.isError) ||
        (state.statusMessage == null && cloudSyncIsError && !cloudSyncMessage.isNullOrBlank())

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        // Single-row compact smart omnibar
        Surface(
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 1.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 6.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                IconButton(
                    onClick = {
                        isEditingUrl = false
                        focusManager.clearFocus()
                        if (snap.isOnStartPage) sessionManager.resumeWebPage() else sessionManager.openStartPage()
                    },
                    modifier = Modifier.testTag("browser_home_button")
                ) {
                    Icon(
                        imageVector = if (snap.isOnStartPage) Icons.Rounded.Public else Icons.Rounded.Home,
                        contentDescription = if (snap.isOnStartPage) "Kembali ke web" else "Beranda Jelajah",
                        tint = if (snap.isOnStartPage) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(21.dp)
                    )
                }

                OutlinedTextField(
                    value = urlInput,
                    onValueChange = {
                        isEditingUrl = true
                        urlInput = it
                    },
                    singleLine = true,
                    placeholder = {
                        Text(
                            text = "Cari URL atau kode komik…",
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = if (!snap.isOnStartPage && snap.currentUrl.startsWith("https://")) {
                                Icons.Rounded.Lock
                            } else {
                                Icons.Rounded.Search
                            },
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                            tint = if (!snap.isOnStartPage && snap.currentUrl.startsWith("https://")) {
                                MaterialTheme.colorScheme.secondary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                    },
                    trailingIcon = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (isEditingUrl && urlInput.isNotBlank()) {
                                IconButton(onClick = { urlInput = "" }) {
                                    Icon(Icons.Rounded.Close, contentDescription = "Kosongkan URL", modifier = Modifier.size(16.dp))
                                }
                            } else if (!snap.isOnStartPage && snap.currentUrl.startsWith("http")) {
                                IconButton(
                                    onClick = ::toggleCurrentBookmark,
                                    modifier = Modifier.testTag("browser_bookmark_toggle")
                                ) {
                                    Icon(
                                        imageVector = if (isCurrentBookmarked) Icons.Rounded.Bookmark else Icons.Outlined.BookmarkBorder,
                                        contentDescription = if (isCurrentBookmarked) "Hapus bookmark" else "Simpan bookmark",
                                        tint = if (isCurrentBookmarked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    },
                    textStyle = MaterialTheme.typography.bodySmall,
                    shape = RoundedCornerShape(14.dp),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                    keyboardActions = KeyboardActions(onGo = { navigateInput(urlInput) }),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = MaterialTheme.colorScheme.primary,
                        unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
                        focusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainer
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("browser_url_input")
                )

                IconButton(
                    onClick = { showAccountSheet = true },
                    modifier = Modifier.testTag("browser_account_button")
                ) {
                    val photoUrl = currentUser?.photoUrl?.toString().orEmpty()
                    if (photoUrl.isNotBlank()) {
                        AsyncImage(
                            model = photoUrl,
                            contentDescription = "Akun Google",
                            modifier = Modifier
                                .size(26.dp)
                                .clip(CircleShape)
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.AccountCircle,
                            contentDescription = if (currentUser != null) "Akun Google aktif" else "Masuk akun Google",
                            tint = if (currentUser != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }

                Box {
                    IconButton(
                        onClick = { showToolsMenu = true },
                        modifier = Modifier.testTag("browser_more_menu_button")
                    ) {
                        BadgedBox(
                            badge = {
                                if (errorLogCount > 0) {
                                    Badge(containerColor = MaterialTheme.colorScheme.error) {
                                        Text(if (errorLogCount > 9) "9+" else "$errorLogCount")
                                    }
                                }
                            }
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.MoreVert,
                                contentDescription = "Menu alat browser",
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }

                    DropdownMenu(
                        expanded = showToolsMenu,
                        onDismissRequest = { showToolsMenu = false }
                    ) {
                        DropdownMenuItem(
                            leadingIcon = {
                                Icon(
                                    imageVector = if (snap.adShieldEnabled) Icons.Rounded.Shield else Icons.Outlined.Shield,
                                    contentDescription = null,
                                    tint = if (snap.adShieldEnabled) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            },
                            text = {
                                val countSuffix = if (snap.blockedPopupCount > 0) " (${snap.blockedPopupCount})" else ""
                                Text("Proteksi Iklan$countSuffix")
                            },
                            trailingIcon = {
                                Switch(checked = snap.adShieldEnabled, onCheckedChange = null)
                            },
                            onClick = { viewModel.setBrowserAdShieldEnabled(!snap.adShieldEnabled) },
                            modifier = Modifier.testTag("menu_ad_shield")
                        )
                        DropdownMenuItem(
                            leadingIcon = { Icon(Icons.Rounded.DesktopWindows, contentDescription = null) },
                            text = { Text("Mode Desktop") },
                            trailingIcon = {
                                Switch(checked = desktopModePref, onCheckedChange = null)
                            },
                            onClick = { viewModel.setDesktopMode(!desktopModePref) },
                            modifier = Modifier.testTag("menu_desktop_mode")
                        )
                        if (!snap.isOnStartPage) {
                            DropdownMenuItem(
                                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                                text = { Text("Cari di Halaman") },
                                onClick = {
                                    showToolsMenu = false
                                    sessionManager.toggleFindInPage(true)
                                },
                                modifier = Modifier.testTag("menu_find_in_page")
                            )
                        }
                        DropdownMenuItem(
                            leadingIcon = { Icon(Icons.Rounded.Bookmarks, contentDescription = null) },
                            text = { Text("Bookmark (${mergedBookmarks.size})") },
                            onClick = {
                                showToolsMenu = false
                                showBookmarksSheet = true
                            },
                            modifier = Modifier.testTag("menu_bookmarks")
                        )
                        DropdownMenuItem(
                            leadingIcon = { Icon(Icons.Rounded.Public, contentDescription = null) },
                            text = { Text("Atur Sumber Komik") },
                            onClick = {
                                showToolsMenu = false
                                showSourcePicker = true
                            },
                            modifier = Modifier.testTag("menu_manage_sources")
                        )
                        DropdownMenuItem(
                            leadingIcon = { Icon(Icons.Rounded.VerifiedUser, contentDescription = null) },
                            text = { Text("Sesi & Cloudflare") },
                            onClick = {
                                showToolsMenu = false
                                viewModel.refreshSiteStatuses()
                                showSessionsSheet = true
                            },
                            modifier = Modifier.testTag("menu_sessions")
                        )
                        DropdownMenuItem(
                            leadingIcon = { Icon(Icons.Rounded.Feedback, contentDescription = null) },
                            text = { Text("Usulkan Sumber Baru") },
                            onClick = {
                                showToolsMenu = false
                                onOpenSuggest()
                            },
                            modifier = Modifier.testTag("menu_suggest_source")
                        )
                        if (!snap.isOnStartPage && snap.currentUrl.startsWith("http")) {
                            DropdownMenuItem(
                                leadingIcon = { Icon(Icons.Rounded.OpenInBrowser, contentDescription = null) },
                                text = { Text("Buka di Browser Luar") },
                                onClick = {
                                    showToolsMenu = false
                                    runCatching {
                                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(snap.currentUrl)))
                                    }
                                },
                                modifier = Modifier.testTag("menu_open_external")
                            )
                        }
                        HorizontalDivider()
                        DropdownMenuItem(
                            leadingIcon = {
                                Icon(
                                    Icons.Rounded.BugReport,
                                    contentDescription = null,
                                    tint = if (errorLogCount > 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            },
                            text = {
                                Text(if (errorLogCount > 0) "Log Diagnostik ($errorLogCount err)" else "Log Diagnostik")
                            },
                            onClick = {
                                showToolsMenu = false
                                showDebugLog = true
                            },
                            modifier = Modifier.testTag("browser_debug_log_button")
                        )
                    }
                }
            }
        }

        if (!snap.isOnStartPage && snap.progress in 1..99) {
            LinearProgressIndicator(
                progress = { (snap.progress / 100f).coerceIn(0f, 1f) },
                color = MaterialTheme.colorScheme.primary,
                trackColor = MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.5.dp)
            )
        }

        AnimatedVisibility(visible = snap.findActive && !snap.isOnStartPage) {
            BrowserFindInPageBar(
                query = snap.findQuery,
                matchIndex = snap.findMatchIndex,
                matchCount = snap.findMatchCount,
                onQueryChange = sessionManager::updateFindQuery,
                onFindPrev = { sessionManager.findNext(false) },
                onFindNext = { sessionManager.findNext(true) },
                onClose = { sessionManager.toggleFindInPage(false) }
            )
        }

        AnimatedVisibility(visible = bannerMessage != null) {
            bannerMessage?.let { msg ->
                Surface(
                    color = if (isBannerError) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = msg,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (isBannerError) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.weight(1f)
                        )
                        if (isBannerError) {
                            TextButton(
                                onClick = { showDebugLog = true },
                                modifier = Modifier.testTag("browser_error_log_button")
                            ) {
                                Text("Log")
                            }
                        }
                        TextButton(onClick = {
                            viewModel.clearStatus()
                            onClearCloudMessage()
                        }) {
                            Text("OK")
                        }
                    }
                }
            }
        }

        // Main Body: Start Page Dashboard or Active Persistent WebView
        Box(modifier = Modifier.weight(1f)) {
            if (snap.isOnStartPage) {
                BrowserStartPage(
                    enabledSources = enabledSources,
                    siteStatuses = siteStatuses,
                    lastUrlBySource = sessionManager.lastUrlBySource,
                    bookmarks = mergedBookmarks,
                    hasActiveWebTab = !snap.isHibernated && snap.currentUrl.startsWith("http") && snap.pageTitle.isNotBlank(),
                    activeWebTitle = snap.pageTitle,
                    activeWebUrl = snap.currentUrl,
                    onResumeWebTab = { sessionManager.resumeWebPage() },
                    onOpenSourcePicker = { showSourcePicker = true },
                    onOpenSite = { site, forceHome ->
                        isEditingUrl = false
                        sessionManager.openSourceSite(site.source, site.homeUrl, forceHome = forceHome)
                    },
                    onOpenBookmark = { bm ->
                        isEditingUrl = false
                        sessionManager.loadUrl(bm.url, approveHost = true)
                    },
                    onDeleteBookmark = ::deleteBookmark,
                    onOpenAllBookmarks = { showBookmarksSheet = true },
                    onOpenSuggest = onOpenSuggest,
                    highlightedSourceId = if (showCatalogGuide && guideStep == CATALOG_GUIDE_STEP_PICK_SOURCE) {
                        MangaSource.KOMIKU
                    } else null
                )
            } else {
                AndroidView(
                    factory = {
                        sessionManager.obtainWebView(
                            hostContext = context,
                            onShinigamiCookiesCaptured = { cookie, ua ->
                                viewModel.syncShinigamiCookies(cookie, ua)
                            },
                            onSourceCookiesCaptured = { host, cookie, ua ->
                                viewModel.syncSourceCookies(host, cookie, ua)
                            }
                        ).also { wv ->
                            (wv.parent as? ViewGroup)?.removeView(wv)
                        }
                    },
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag("browser_webview")
                )

                androidx.compose.animation.AnimatedVisibility(
                    visible = snap.lastBlockedMessage != null,
                    enter = fadeIn() + slideInVertically(initialOffsetY = { -it }),
                    exit = fadeOut() + slideOutVertically(targetOffsetY = { -it }),
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 10.dp, start = 16.dp, end = 16.dp)
                ) {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.96f),
                        shape = RoundedCornerShape(999.dp),
                        shadowElevation = 4.dp,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.5f))
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Shield,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.secondary,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = snap.lastBlockedMessage.orEmpty(),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                // Compact Floating Detection Pill
                androidx.compose.animation.AnimatedVisibility(
                    visible = detectedTarget != null || state.isBusy,
                    enter = slideInVertically(initialOffsetY = { it }),
                    exit = slideOutVertically(targetOffsetY = { it }),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                ) {
                    val target = detectedTarget
                    val cleanTitle = remember(snap.pageTitle, target) { cleanSiteTitle(snap.pageTitle, target) }
                    val kindBadge = remember(target) {
                        when (target) {
                            is ParsedSourceTarget.NhentaiGallery -> "#${target.galleryId}"
                            is ParsedSourceTarget.KomikuChapter -> "CH ${target.chapterNumber}"
                            is ParsedSourceTarget.VoratoonChapter -> "CH ${target.chapterIndex}"
                            is ParsedSourceTarget.ShinigamiChapter,
                            is ParsedSourceTarget.DoujinDesuChapter -> "CHAPTER"
                            null -> ""
                            else -> "SERIES"
                        }
                    }

                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        shape = RoundedCornerShape(18.dp),
                        shadowElevation = 6.dp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f), RoundedCornerShape(18.dp))
                    ) {
                        val expectedMangaId = remember(target) {
                            expectedMangaIdForTarget(target)
                        }
                        val isAlreadyInCatalog = expectedMangaId != null && expectedMangaId in catalogMangaIds
                        val isAddingCatalog = state.isBusy && state.busyAction == BrowserBusyAction.ADD_CATALOG
                        val isOpeningDownload = state.isBusy && state.busyAction == BrowserBusyAction.OPEN_DOWNLOAD

                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Column(modifier = Modifier.fillMaxWidth()) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Surface(
                                        color = MaterialTheme.colorScheme.primaryContainer,
                                        shape = RoundedCornerShape(6.dp)
                                    ) {
                                        Text(
                                            text = MangaSource.label(target?.source.orEmpty()).uppercase(),
                                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                            color = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                        )
                                    }
                                    if (kindBadge.isNotBlank()) {
                                        Surface(
                                            color = MaterialTheme.colorScheme.secondaryContainer,
                                            shape = RoundedCornerShape(6.dp)
                                        ) {
                                            Text(
                                                text = kindBadge,
                                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                                maxLines = 1,
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                            )
                                        }
                                    }
                                }
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = cleanTitle,
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedButton(
                                    onClick = {
                                        sessionManager.flushCookies()
                                        if (showCatalogGuide) viewModel.setCatalogGuideCompleted(true)
                                        viewModel.addCurrentUrlToCatalog(actionUrl, openAfter = false)
                                    },
                                    enabled = !state.isBusy && target != null,
                                    shape = RoundedCornerShape(12.dp),
                                    colors = if (isAlreadyInCatalog) {
                                        ButtonDefaults.outlinedButtonColors(
                                            contentColor = MaterialTheme.colorScheme.secondary
                                        )
                                    } else {
                                        ButtonDefaults.outlinedButtonColors()
                                    },
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("browser_add_catalog_button")
                                ) {
                                    if (isAddingCatalog) {
                                        CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                                    } else {
                                        Icon(
                                            imageVector = if (isAlreadyInCatalog) Icons.Rounded.Check else Icons.Rounded.Add,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(if (isAlreadyInCatalog) "Tersimpan" else "Katalog", maxLines = 1)
                                    }
                                }
                                Button(
                                    onClick = {
                                        sessionManager.flushCookies()
                                        if (showCatalogGuide) viewModel.setCatalogGuideCompleted(true)
                                        onEnsureNotificationPermission()
                                        viewModel.openComicDetailAndDownload(actionUrl)
                                    },
                                    enabled = !state.isBusy && target != null,
                                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("browser_download_now_button")
                                ) {
                                    if (isOpeningDownload) {
                                        CircularProgressIndicator(
                                            strokeWidth = 2.dp,
                                            color = MaterialTheme.colorScheme.onPrimary,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    } else {
                                        Icon(Icons.Rounded.Download, null, Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Unduh", maxLines = 1)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Guided Follow-Up Walkthrough Card ("Tur Lanjutan")
            val guideBottomPadding = if (!snap.isOnStartPage && (detectedTarget != null || state.isBusy)) 144.dp else 12.dp
            BrowserCatalogGuideCard(
                visible = showCatalogGuide,
                step = guideStep,
                hasDetectedTarget = detectedTarget != null,
                onOpenKomiku = {
                    val komiku = BROWSER_SITES.firstOrNull { it.source == MangaSource.KOMIKU }
                    if (komiku != null) {
                        isEditingUrl = false
                        guideStep = CATALOG_GUIDE_STEP_BROWSE_DETAIL
                        sessionManager.openSourceSite(komiku.source, komiku.homeUrl, forceHome = true)
                    }
                },
                onNextStep = {
                    guideStep = (guideStep + 1).coerceAtMost(CATALOG_GUIDE_STEP_ADD_CATALOG)
                },
                onSkip = { viewModel.setCatalogGuideCompleted(true) },
                onFinish = { viewModel.setCatalogGuideCompleted(true) },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = 12.dp)
                    .padding(bottom = guideBottomPadding)
            )
        }

        // Ergonomic Bottom Browser Action Strip
        HorizontalDivider(thickness = 0.75.dp, color = MaterialTheme.colorScheme.outlineVariant)
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = { sessionManager.goBack() },
                    enabled = !snap.isOnStartPage,
                    modifier = Modifier.testTag("browser_back_button")
                ) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Mundur")
                }
                IconButton(
                    onClick = { sessionManager.goForward() },
                    enabled = !snap.isOnStartPage && snap.canGoForward,
                    modifier = Modifier.testTag("browser_forward_button")
                ) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowForward, contentDescription = "Maju")
                }
                IconButton(
                    onClick = {
                        isEditingUrl = false
                        sessionManager.openStartPage()
                    },
                    modifier = Modifier.testTag("browser_startpage_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Home,
                        contentDescription = "Beranda Jelajah",
                        tint = if (snap.isOnStartPage) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                    )
                }
                IconButton(
                    onClick = { showBookmarksSheet = true },
                    modifier = Modifier.testTag("browser_bookmarks_button")
                ) {
                    Icon(Icons.Rounded.Bookmarks, contentDescription = "Buka Bookmark")
                }
                IconButton(
                    onClick = {
                        isEditingUrl = false
                        if (snap.isOnStartPage) {
                            viewModel.refreshSiteStatuses()
                            showSessionsSheet = true
                        } else {
                            sessionManager.reloadOrStop()
                        }
                    },
                    modifier = Modifier.testTag("browser_reload_button")
                ) {
                    Icon(
                        imageVector = when {
                            snap.isOnStartPage -> Icons.Rounded.Shield
                            snap.progress in 1..99 -> Icons.Rounded.Close
                            else -> Icons.Rounded.Refresh
                        },
                        contentDescription = when {
                            snap.isOnStartPage -> "Status Sesi & Cloudflare"
                            snap.progress in 1..99 -> "Berhenti memuat"
                            else -> "Muat ulang"
                        }
                    )
                }
            }
        }
    }
}

private fun expectedMangaIdForTarget(target: ParsedSourceTarget?): String? = when (target) {
    is ParsedSourceTarget.ShinigamiSeries -> MangaSource.shinigamiMangaId(target.uuid)
    is ParsedSourceTarget.NhentaiGallery -> MangaSource.nhentaiMangaId(target.galleryId)
    is ParsedSourceTarget.DoujinDesuManga -> MangaSource.doujinMangaId(target.slug)
    is ParsedSourceTarget.KomikuManga -> MangaSource.komikuMangaId(target.slug)
    is ParsedSourceTarget.KomikuChapter -> MangaSource.komikuMangaId(target.slug)
    is ParsedSourceTarget.VoratoonSeries -> MangaSource.voratoonMangaId(target.slug)
    is ParsedSourceTarget.VoratoonChapter -> MangaSource.voratoonMangaId(target.slug)
    else -> null
}
