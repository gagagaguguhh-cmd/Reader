package com.example

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoStories
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.AutoStories
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import android.view.WindowManager
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.Button
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.example.data.local.DownloadStatus
import com.example.data.local.UserPreferences
import com.example.data.remote.AppBackendApiClient
import com.example.data.remote.AppUpdateInfo
import com.example.data.remote.SuggestType
import com.example.ui.components.AppUpdateDialog
import com.example.ui.components.ChangelogDialog
import com.example.ui.components.CloudflareSolverSheet
import com.example.ui.components.PatternLockGateOverlay
import com.example.ui.components.SuggestFeedbackSheet
import com.example.util.PatternLockSecurity
import com.example.ui.screens.ActivityScreen
import com.example.ui.screens.BrowserScreen
import com.example.ui.screens.LibraryScreen
import com.example.ui.screens.ReaderScreen
import com.example.ui.screens.SeriesDetailScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.theme.ShinigamiTheme
import com.example.ui.viewmodel.ActivityViewModel
import com.example.ui.viewmodel.AppViewModelFactory
import com.example.ui.viewmodel.BrowserViewModel
import com.example.ui.viewmodel.LibraryViewModel
import com.example.ui.viewmodel.ReaderViewModel
import com.example.ui.viewmodel.SeriesDetailViewModel
import com.example.ui.viewmodel.SettingsViewModel
import android.os.SystemClock
import androidx.compose.foundation.background
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.zIndex
import androidx.credentials.CredentialManager
import com.example.data.remote.CloudBrowserBookmark
import com.example.data.remote.attemptAutoSignIn
import com.example.data.remote.onGoogleSignInClicked
import com.example.data.remote.signOutGoogle
import com.example.ui.screens.OnboardingScreen
import com.example.ui.screens.OnboardingSetupCallbacks
import com.example.ui.viewmodel.CloudBookmarksViewModel
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.auth
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

private const val ROUTE_LIBRARY = "library"
private const val ROUTE_BROWSER = "browser"
private const val ROUTE_ACTIVITY = "activity"
private const val ROUTE_SETTINGS = "settings"
private const val ROUTE_SERIES = "series/{mangaId}"
private const val ROUTE_READER = "reader/{mangaId}/{chapterId}"

private data class BottomTabItem(
    val route: String,
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
)

class MainActivity : ComponentActivity() {

    private val volumeKeyFlow = MutableSharedFlow<Int>(extraBufferCapacity = 8)
    private val backgroundTimestampFlow = MutableStateFlow<Long?>(null)
    private val forceLockFlow = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    @Volatile
    private var readerActive: Boolean = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val container = (application as ShinigamiApp).container

        setContent {
            val prefsOrNull by container.preferencesStore.preferences
                .collectAsStateWithLifecycle(initialValue = null)
            val activeChallenges by container.cloudflareSessionManager.activeChallenges
                .collectAsStateWithLifecycle()
            var solvingChallengeHost by remember { mutableStateOf<String?>(null) }
            val scope = rememberCoroutineScope()

            LaunchedEffect(activeChallenges) {
                if (solvingChallengeHost != null && activeChallenges.none { it.host == solvingChallengeHost }) {
                    solvingChallengeHost = null
                }
            }

            // Wait for real DataStore prefs before rendering app content or deciding lock/onboarding
            val prefs = prefsOrNull
            val lockConfigured = prefs != null && prefs.patternLockEnabled && prefs.patternHash.isNotBlank()

            var isAppLocked by rememberSaveable { mutableStateOf(false) }
            var lockInitializedFromPrefs by rememberSaveable { mutableStateOf(false) }
            var hasUnlockedOrNoLock by rememberSaveable { mutableStateOf(false) }
            val lifecycleOwner = LocalLifecycleOwner.current

            // Compute lock state synchronously so Frame 1 after DataStore loads NEVER flashes the dashboard
            val effectiveLocked = if (lockInitializedFromPrefs) {
                isAppLocked && lockConfigured
            } else {
                lockConfigured
            }

            // Cold-start lock check: syncs state flags cleanly after real prefs load from DataStore
            LaunchedEffect(prefs != null, lockConfigured) {
                if (prefs != null && !lockInitializedFromPrefs) {
                    lockInitializedFromPrefs = true
                    if (lockConfigured) {
                        isAppLocked = true
                    } else {
                        isAppLocked = false
                        hasUnlockedOrNoLock = true
                    }
                } else if (prefs != null && !lockConfigured) {
                    isAppLocked = false
                    hasUnlockedOrNoLock = true
                }
            }

            // Manual "Lock Now" trigger from Settings
            LaunchedEffect(Unit) {
                forceLockFlow.collect {
                    isAppLocked = true
                }
            }

            // Enforce FLAG_SECURE synchronously on every frame whenever Anti-Screenshot is ON or locked
            SideEffect {
                val shouldSecure = (prefs?.secureScreenEnabled == true) || effectiveLocked
                if (shouldSecure) {
                    window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                } else {
                    window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
                }
            }

            // Strict background/foreground lock using Activity lifecycle + persistent timestamp
            DisposableEffect(lifecycleOwner, lockConfigured, prefs?.lockTimeoutSeconds) {
                val timeoutMs = ((prefs?.lockTimeoutSeconds ?: 0).coerceAtLeast(0)) * 1000L
                val observer = LifecycleEventObserver { _, event ->
                    when (event) {
                        Lifecycle.Event.ON_STOP -> {
                            if (lockConfigured) {
                                backgroundTimestampFlow.value = SystemClock.elapsedRealtime()
                                // Immediate lock before returning from background so zero content flashes
                                if (timeoutMs == 0L) {
                                    isAppLocked = true
                                }
                            }
                        }
                        Lifecycle.Event.ON_START -> {
                            val leftAt = backgroundTimestampFlow.value
                            if (lockConfigured && leftAt != null) {
                                val elapsed = SystemClock.elapsedRealtime() - leftAt
                                if (elapsed >= timeoutMs) {
                                    isAppLocked = true
                                }
                            }
                            backgroundTimestampFlow.value = null
                        }
                        else -> Unit
                    }
                }
                lifecycleOwner.lifecycle.addObserver(observer)
                onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
            }

            val activeTheme = prefs?.themeMode ?: com.example.data.local.AppThemeMode.AMOLED
            ShinigamiTheme(themeMode = activeTheme) {
                if (prefs == null) {
                    // Clean blank themed frame while DataStore loads so private content never flashes
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(MaterialTheme.colorScheme.background)
                    )
                    return@ShinigamiTheme
                }

                if (!prefs.onboardingCompleted) {
                    val onboardingCallbacks = remember(container, scope) {
                        OnboardingSetupCallbacks(
                            onThemeMode = { mode ->
                                scope.launch { container.preferencesStore.setThemeMode(mode) }
                            },
                            onReaderMode = { mode ->
                                scope.launch { container.preferencesStore.setReaderMode(mode) }
                            },
                            onEnabledBrowserSources = { sources ->
                                scope.launch {
                                    container.preferencesStore.setEnabledBrowserSources(
                                        sources = sources,
                                        markPickerCompleted = true
                                    )
                                }
                            },
                            onBlurNsfwCovers = { enabled ->
                                scope.launch { container.preferencesStore.setBlurNsfwCovers(enabled) }
                            },
                            onOpenPatternSetup = {},
                            onDisablePatternLock = {
                                scope.launch { container.preferencesStore.clearPatternLock() }
                            }
                        )
                    }
                    OnboardingScreen(
                        prefs = prefs,
                        callbacks = onboardingCallbacks,
                        onPatternSaved = { pattern ->
                            scope.launch {
                                val salt = PatternLockSecurity.generateSalt()
                                val hash = PatternLockSecurity.hashPattern(pattern, salt)
                                container.preferencesStore.savePatternLock(
                                    hash = hash,
                                    salt = salt,
                                    enabled = true
                                )
                            }
                        },
                        onFinish = {
                            scope.launch {
                                container.preferencesStore.setBrowserSourcesPickerCompleted(true)
                                container.preferencesStore.setCatalogGuideCompleted(false)
                                container.preferencesStore.setOnboardingCompleted(true)
                            }
                        }
                    )
                } else {
                    val shouldMountApp = hasUnlockedOrNoLock || !effectiveLocked
                    if (shouldMountApp) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer {
                                    alpha = if (effectiveLocked) 0f else 1f
                                }
                        ) {
                            ShinigamiRootApp(
                                container = container,
                                volumeKeyFlow = volumeKeyFlow,
                                onReaderActiveChanged = {
                                    readerActive = it && !effectiveLocked
                                },
                                onLockAppNow = {
                                    if (prefs.patternLockEnabled && prefs.patternHash.isNotBlank()) {
                                        forceLockFlow.tryEmit(Unit)
                                    }
                                }
                            )
                        }
                    }
                }

                if (!effectiveLocked) {
                    val firstChallenge = activeChallenges.firstOrNull()
                    if (firstChallenge != null && solvingChallengeHost == null) {
                        Surface(
                            color = MaterialTheme.colorScheme.tertiaryContainer,
                            tonalElevation = 4.dp,
                            shadowElevation = 6.dp,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .windowInsetsPadding(WindowInsets.statusBars)
                                .padding(horizontal = 12.dp, vertical = 8.dp)
                                .fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Shield,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onTertiaryContainer,
                                    modifier = Modifier.size(20.dp)
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Verifikasi Cloudflare (${firstChallenge.host})",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (activeChallenges.size > 1) {
                                        Text(
                                            text = "+${activeChallenges.size - 1} host lain menunggu",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.8f)
                                        )
                                    }
                                }
                                TextButton(
                                    onClick = {
                                        container.cloudflareSessionManager.dismissChallenge(firstChallenge.host)
                                    }
                                ) {
                                    Text("Tutup")
                                }
                                Button(
                                    onClick = { solvingChallengeHost = firstChallenge.host },
                                    modifier = Modifier.testTag("cf_banner_verify_button")
                                ) {
                                    Text("Verifikasi")
                                }
                            }
                        }
                    }

                    val solvingChallenge = activeChallenges.firstOrNull { it.host == solvingChallengeHost }
                    solvingChallenge?.let { challenge ->
                        CloudflareSolverSheet(
                            challenge = challenge,
                            sessionManager = container.cloudflareSessionManager
                        )
                    }
                }

                if (effectiveLocked) {
                    PatternLockGateOverlay(
                        onVerify = { drawn ->
                            PatternLockSecurity.verifyPattern(
                                pattern = drawn,
                                saltBase64 = prefs.patternSalt,
                                expectedHashBase64 = prefs.patternHash
                            )
                        },
                        onUnlocked = {
                            lockInitializedFromPrefs = true
                            isAppLocked = false
                            hasUnlockedOrNoLock = true
                        },
                        modifier = Modifier.zIndex(100f)
                    )
                }
            }
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (readerActive) {
            when (keyCode) {
                KeyEvent.KEYCODE_VOLUME_DOWN -> {
                    volumeKeyFlow.tryEmit(1)
                    return true
                }
                KeyEvent.KEYCODE_VOLUME_UP -> {
                    volumeKeyFlow.tryEmit(-1)
                    return true
                }
            }
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onPause() {
        super.onPause()
        runCatching { (application as ShinigamiApp).container.browserSessionManager.flushCookies() }
    }

    override fun onStop() {
        super.onStop()
        runCatching { (application as ShinigamiApp).container.browserSessionManager.flushCookies() }
    }
}

@Composable
private fun ShinigamiRootApp(
    container: AppContainer,
    volumeKeyFlow: MutableSharedFlow<Int>,
    onReaderActiveChanged: (Boolean) -> Unit,
    onLockAppNow: () -> Unit
) {
    val navController = rememberNavController()
    val backStack by navController.currentBackStackEntryAsState()
    val currentRoute = backStack?.destination?.route ?: ROUTE_LIBRARY
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }

    var currentUser by remember { mutableStateOf(Firebase.auth.currentUser) }
    var autoSignInAttempted by rememberSaveable { mutableStateOf(false) }

    DisposableEffect(Unit) {
        val auth = Firebase.auth
        val listener = FirebaseAuth.AuthStateListener { firebaseAuth ->
            currentUser = firebaseAuth.currentUser
        }
        auth.addAuthStateListener(listener)
        onDispose { auth.removeAuthStateListener(listener) }
    }

    var appUpdateInfo by remember { mutableStateOf<AppUpdateInfo?>(null) }
    var showUpdateDialog by remember { mutableStateOf(false) }
    var showChangelogDialog by remember { mutableStateOf(false) }
    var showSuggestSheet by remember { mutableStateOf(false) }
    var suggestInitialType by remember { mutableStateOf(SuggestType.FITUR) }
    var isCheckingAppUpdate by remember { mutableStateOf(false) }
    var startupUpdateChecked by rememberSaveable { mutableStateOf(false) }
    var settingsStatusOverride by remember { mutableStateOf<String?>(null) }

    fun checkBackendAppUpdate(showResultWhenUpToDate: Boolean) {
        if (isCheckingAppUpdate) return
        if (!com.example.util.NetworkUtils.hasAnyInternetConnection(context)) {
            if (showResultWhenUpToDate) {
                settingsStatusOverride = "Tidak ada koneksi internet. Cek pembaruan dilewati."
            }
            return
        }
        isCheckingAppUpdate = true
        scope.launch {
            val result = AppBackendApiClient.checkForUpdate(BuildConfig.VERSION_NAME)
            isCheckingAppUpdate = false
            result.onSuccess { info ->
                appUpdateInfo = info
                if (info.updateAvailable) {
                    showUpdateDialog = true
                } else if (showResultWhenUpToDate) {
                    settingsStatusOverride = "Aplikasi sudah versi terbaru (v${BuildConfig.VERSION_NAME})."
                }
            }.onFailure { err ->
                if (showResultWhenUpToDate) {
                    settingsStatusOverride = err.message ?: "Gagal memeriksa pembaruan."
                }
            }
        }
    }

    LaunchedEffect(Unit) {
        if (!startupUpdateChecked) {
            startupUpdateChecked = true
            checkBackendAppUpdate(showResultWhenUpToDate = false)
        }
    }

    val currentUpdateInfo = appUpdateInfo
    if (showUpdateDialog && currentUpdateInfo != null) {
        AppUpdateDialog(
            updateInfo = currentUpdateInfo,
            isRechecking = isCheckingAppUpdate,
            onRecheck = { checkBackendAppUpdate(showResultWhenUpToDate = true) },
            onDismiss = { showUpdateDialog = false }
        )
    }

    if (showChangelogDialog) {
        ChangelogDialog(
            currentVersion = BuildConfig.VERSION_NAME,
            changelog = appUpdateInfo?.changelog.orEmpty(),
            isLoading = isCheckingAppUpdate,
            onRefresh = { checkBackendAppUpdate(showResultWhenUpToDate = false) },
            onDismiss = { showChangelogDialog = false }
        )
    }

    if (showSuggestSheet) {
        SuggestFeedbackSheet(
            appVersion = BuildConfig.VERSION_NAME,
            initialType = suggestInitialType,
            onDismiss = { showSuggestSheet = false }
        )
    }

    LaunchedEffect(Unit) {
        if (!autoSignInAttempted && Firebase.auth.currentUser == null) {
            autoSignInAttempted = true
            if (com.example.util.NetworkUtils.hasAnyInternetConnection(context)) {
                attemptAutoSignIn(
                    context = context,
                    credentialManager = credentialManager,
                    scope = scope,
                    onAuthSuccess = { user -> currentUser = user }
                )
            }
        }
    }

    val activeUid = currentUser?.uid.orEmpty()
    var activeCloudVm by remember { mutableStateOf<CloudBookmarksViewModel?>(null) }
    var cloudBookmarks by remember { mutableStateOf<List<CloudBrowserBookmark>>(emptyList()) }
    var isCloudSyncing by remember { mutableStateOf(false) }
    var hasLoadedCloudSnapshot by remember { mutableStateOf(false) }
    var cloudSyncMessage by remember { mutableStateOf<String?>(null) }
    var cloudSyncIsError by remember { mutableStateOf(false) }

    if (currentUser != null && activeUid.isNotBlank()) {
        androidx.compose.runtime.key(activeUid) {
            val cloudVm: CloudBookmarksViewModel = viewModel(
                key = "cloud_bm_$activeUid",
                factory = AppViewModelFactory(container, cloudUid = activeUid)
            )
            val liveBookmarks by cloudVm.cloudBookmarks.collectAsStateWithLifecycle()
            val liveSyncing by cloudVm.isSyncing.collectAsStateWithLifecycle()
            val liveLoaded by cloudVm.hasLoadedSnapshot.collectAsStateWithLifecycle()
            val liveMessage by cloudVm.syncMessage.collectAsStateWithLifecycle()
            val liveIsError by cloudVm.syncIsError.collectAsStateWithLifecycle()

            LaunchedEffect(activeUid) {
                activeCloudVm = cloudVm
                currentUser?.let { cloudVm.syncUserProfile(it) }
            }
            LaunchedEffect(liveBookmarks, liveSyncing, liveLoaded) {
                cloudBookmarks = liveBookmarks
                isCloudSyncing = liveSyncing
                hasLoadedCloudSnapshot = liveLoaded
            }
            LaunchedEffect(liveMessage, liveIsError) {
                if (!liveMessage.isNullOrBlank()) {
                    cloudSyncMessage = liveMessage
                    cloudSyncIsError = liveIsError
                }
            }
            DisposableEffect(activeUid) {
                onDispose {
                    if (activeCloudVm === cloudVm) activeCloudVm = null
                }
            }
        }
    } else {
        LaunchedEffect(Unit) {
            activeCloudVm = null
            cloudBookmarks = emptyList()
            isCloudSyncing = false
            hasLoadedCloudSnapshot = false
        }
    }

    fun triggerGoogleSignIn() {
        onGoogleSignInClicked(
            context = context,
            credentialManager = credentialManager,
            scope = scope,
            onAuthSuccess = { user ->
                currentUser = user
                cloudSyncIsError = false
                cloudSyncMessage = "Masuk sebagai ${user.displayName ?: user.email ?: "Google User"}."
            },
            onAuthError = { msg ->
                cloudSyncIsError = true
                cloudSyncMessage = msg
            },
            onAuthCancelled = {
                cloudSyncIsError = true
                cloudSyncMessage = "Login Google dibatalkan atau sidik jari SHA-1 aplikasi belum cocok dengan Firebase."
            }
        )
    }

    fun triggerGoogleSignOut() {
        signOutGoogle(
            credentialManager = credentialManager,
            scope = scope,
            onBeforeSignOut = {
                activeCloudVm?.prepareForSignOut()
                cloudBookmarks = emptyList()
                isCloudSyncing = false
                hasLoadedCloudSnapshot = false
                currentUser = null
            },
            onSignOutComplete = {
                cloudSyncIsError = false
                cloudSyncMessage = "Keluar dari akun Google."
            }
        )
    }

    val activeDownloadCount by remember(container) {
        container.repository.activeDownloadCount.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = 0)

    val notifPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { /* Gracefully continue downloading even if notifications are denied */ }

    fun ensureNotificationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    val tabs = remember {
        listOf(
            BottomTabItem(
                route = ROUTE_LIBRARY,
                labelRes = R.string.tab_library,
                selectedIcon = Icons.Rounded.AutoStories,
                unselectedIcon = Icons.Outlined.AutoStories,
                testTag = "nav_tab_library"
            ),
            BottomTabItem(
                route = ROUTE_BROWSER,
                labelRes = R.string.tab_browser,
                selectedIcon = Icons.Rounded.Public,
                unselectedIcon = Icons.Outlined.Public,
                testTag = "nav_tab_browser"
            ),
            BottomTabItem(
                route = ROUTE_ACTIVITY,
                labelRes = R.string.tab_activity,
                selectedIcon = Icons.Rounded.History,
                unselectedIcon = Icons.Outlined.History,
                testTag = "nav_tab_activity"
            ),
            BottomTabItem(
                route = ROUTE_SETTINGS,
                labelRes = R.string.tab_settings,
                selectedIcon = Icons.Rounded.Settings,
                unselectedIcon = Icons.Outlined.Settings,
                testTag = "nav_tab_settings"
            )
        )
    }
    val tabRoutes = remember(tabs) { tabs.mapTo(hashSetOf()) { it.route } }

    val showBottomBar = currentRoute in tabRoutes
    LaunchedEffect(currentRoute) {
        onReaderActiveChanged(currentRoute == ROUTE_READER)
    }

    // Force-guide new users straight into Tab Jelajah once until the follow-up catalog guide is done/skipped
    val prefsForGuide by container.preferencesStore.preferences.collectAsStateWithLifecycle(initialValue = null)
    var autoRoutedToBrowserGuide by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(prefsForGuide?.onboardingCompleted, prefsForGuide?.catalogGuideCompleted) {
        val p = prefsForGuide ?: return@LaunchedEffect
        if (p.onboardingCompleted && !p.catalogGuideCompleted && !autoRoutedToBrowserGuide) {
            autoRoutedToBrowserGuide = true
            if (currentRoute != ROUTE_BROWSER) {
                runCatching {
                    navController.navigate(ROUTE_BROWSER) {
                        popUpTo(ROUTE_LIBRARY) { saveState = true }
                        launchSingleTop = true
                        restoreState = true
                    }
                }
            }
        } else if (p.catalogGuideCompleted) {
            autoRoutedToBrowserGuide = false
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        bottomBar = {
            if (showBottomBar) {
                Column {
                    HorizontalDivider(
                        thickness = 0.75.dp,
                        color = MaterialTheme.colorScheme.outlineVariant
                    )
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surface,
                        tonalElevation = 0.dp,
                        windowInsets = WindowInsets.navigationBars
                    ) {
                        tabs.forEach { tab ->
                            val selected = currentRoute == tab.route
                            NavigationBarItem(
                                selected = selected,
                                alwaysShowLabel = true,
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = MaterialTheme.colorScheme.primary,
                                    selectedTextColor = MaterialTheme.colorScheme.primary,
                                    indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                                ),
                                onClick = {
                                    if (!selected) {
                                        navController.navigate(tab.route) {
                                            popUpTo(ROUTE_LIBRARY) { saveState = true }
                                            launchSingleTop = true
                                            restoreState = true
                                        }
                                    }
                                },
                                icon = {
                                    val icon = if (selected) tab.selectedIcon else tab.unselectedIcon
                                    if (tab.route == ROUTE_ACTIVITY && activeDownloadCount > 0) {
                                        BadgedBox(
                                            badge = {
                                                Badge { Text("$activeDownloadCount") }
                                            }
                                        ) {
                                            Icon(icon, contentDescription = stringResource(tab.labelRes))
                                        }
                                    } else {
                                        Icon(icon, contentDescription = stringResource(tab.labelRes))
                                    }
                                },
                                label = { Text(stringResource(tab.labelRes), maxLines = 1) },
                                modifier = Modifier.testTag(tab.testTag)
                            )
                        }
                    }
                }
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(bottom = innerPadding.calculateBottomPadding())
        ) {
            NavHost(
                navController = navController,
                startDestination = ROUTE_LIBRARY,
                enterTransition = { fadeIn(animationSpec = tween(160)) },
                exitTransition = { fadeOut(animationSpec = tween(120)) }
            ) {
                composable(ROUTE_LIBRARY) {
                    val vm: LibraryViewModel = viewModel(factory = AppViewModelFactory(container))
                    LibraryScreen(
                        viewModel = vm,
                        onOpenSeries = { mangaId -> navController.navigate("series/$mangaId") },
                        onContinueReading = { mangaId, chapterId ->
                            navController.navigate("reader/$mangaId/$chapterId")
                        },
                        onOpenSettingsImport = {
                            navController.navigate(ROUTE_SETTINGS) {
                                popUpTo(ROUTE_LIBRARY) { saveState = true }
                                launchSingleTop = true
                                restoreState = true
                            }
                        },
                        onOpenBrowser = {
                            navController.navigate(ROUTE_BROWSER) {
                                popUpTo(ROUTE_LIBRARY) { saveState = true }
                                launchSingleTop = true
                                restoreState = true
                            }
                        },
                        onEnsureNotificationPermission = { ensureNotificationPermission() },
                        modifier = Modifier.windowInsetsPadding(WindowInsets.statusBars)
                    )
                }

                composable(ROUTE_BROWSER) {
                    val vm: BrowserViewModel = viewModel(factory = AppViewModelFactory(container))
                    BrowserScreen(
                        viewModel = vm,
                        sessionManager = container.browserSessionManager,
                        currentUser = currentUser,
                        cloudBookmarks = cloudBookmarks,
                        isCloudSyncing = isCloudSyncing,
                        hasLoadedCloudSnapshot = hasLoadedCloudSnapshot,
                        cloudSyncMessage = cloudSyncMessage,
                        cloudSyncIsError = cloudSyncIsError,
                        onClearCloudMessage = {
                            cloudSyncMessage = null
                            cloudSyncIsError = false
                            activeCloudVm?.clearMessage()
                        },
                        onGoogleSignIn = ::triggerGoogleSignIn,
                        onGoogleSignOut = ::triggerGoogleSignOut,
                        onUpsertCloudBookmark = { title, url, source, host ->
                            activeCloudVm?.upsertBookmark(title, url, source, host)
                        },
                        onDeleteCloudBookmark = { bookmarkId ->
                            activeCloudVm?.deleteBookmark(bookmarkId)
                        },
                        onSyncLocalBookmarksToCloud = { localItems ->
                            activeCloudVm?.syncLocalBookmarksToCloud(localItems, silentWhenNothingToUpload = false)
                        },
                        onAutoSyncLocalBookmarksToCloud = { localItems ->
                            activeCloudVm?.syncLocalBookmarksToCloud(localItems, silentWhenNothingToUpload = true)
                        },
                        onOpenSeries = { mangaId -> navController.navigate("series/$mangaId") },
                        onOpenSuggest = {
                            suggestInitialType = SuggestType.FITUR
                            showSuggestSheet = true
                        },
                        onEnsureNotificationPermission = { ensureNotificationPermission() },
                        modifier = Modifier.windowInsetsPadding(WindowInsets.statusBars)
                    )
                }

                composable(ROUTE_ACTIVITY) {
                    val vm: ActivityViewModel = viewModel(factory = AppViewModelFactory(container))
                    ActivityScreen(
                        viewModel = vm,
                        initialSubTab = if (activeDownloadCount > 0) 1 else 0,
                        onOpenReader = { mangaId, chapterId ->
                            navController.navigate("reader/$mangaId/$chapterId")
                        },
                        modifier = Modifier.windowInsetsPadding(WindowInsets.statusBars)
                    )
                }

                composable(ROUTE_SETTINGS) {
                    val vm: SettingsViewModel = viewModel(factory = AppViewModelFactory(container))
                    LaunchedEffect(cloudSyncMessage) {
                        val msg = cloudSyncMessage
                        if (!msg.isNullOrBlank()) {
                            vm.setStatusMessage(msg)
                            cloudSyncMessage = null
                            cloudSyncIsError = false
                            activeCloudVm?.clearMessage()
                        }
                    }
                    LaunchedEffect(settingsStatusOverride) {
                        val msg = settingsStatusOverride
                        if (!msg.isNullOrBlank()) {
                            vm.setStatusMessage(msg)
                            settingsStatusOverride = null
                        }
                    }
                    SettingsScreen(
                        viewModel = vm,
                        currentUser = currentUser,
                        cloudBookmarkCount = cloudBookmarks.size,
                        appVersion = BuildConfig.VERSION_NAME,
                        updateInfo = appUpdateInfo,
                        isCheckingUpdate = isCheckingAppUpdate,
                        onCheckUpdateNow = { checkBackendAppUpdate(showResultWhenUpToDate = true) },
                        onOpenChangelog = {
                            if (appUpdateInfo == null && !isCheckingAppUpdate) {
                                checkBackendAppUpdate(showResultWhenUpToDate = false)
                            }
                            showChangelogDialog = true
                        },
                        onOpenSuggest = {
                            suggestInitialType = SuggestType.FITUR
                            showSuggestSheet = true
                        },
                        onGoogleSignIn = ::triggerGoogleSignIn,
                        onGoogleSignOut = ::triggerGoogleSignOut,
                        onLockAppNow = onLockAppNow,
                        onReplayCatalogGuide = {
                            vm.replayCatalogGuide()
                            navController.navigate(ROUTE_BROWSER) {
                                popUpTo(ROUTE_LIBRARY) { saveState = true }
                                launchSingleTop = true
                                restoreState = true
                            }
                        },
                        modifier = Modifier.windowInsetsPadding(WindowInsets.statusBars)
                    )
                }

                composable(
                    route = ROUTE_SERIES,
                    arguments = listOf(navArgument("mangaId") { type = NavType.StringType })
                ) { entry ->
                    val mangaId = entry.arguments?.getString("mangaId").orEmpty()
                    val vm: SeriesDetailViewModel = viewModel(
                        factory = AppViewModelFactory(container, mangaId = mangaId)
                    )
                    SeriesDetailScreen(
                        viewModel = vm,
                        onBack = { navController.popBackStack() },
                        onReadChapter = { mId, chId ->
                            navController.navigate("reader/$mId/$chId")
                        },
                        onEnsureNotificationPermission = { ensureNotificationPermission() }
                    )
                }

                composable(
                    route = ROUTE_READER,
                    arguments = listOf(
                        navArgument("mangaId") { type = NavType.StringType },
                        navArgument("chapterId") { type = NavType.StringType }
                    )
                ) { entry ->
                    val mangaId = entry.arguments?.getString("mangaId").orEmpty()
                    val chapterId = entry.arguments?.getString("chapterId").orEmpty()
                    val vm: ReaderViewModel = viewModel(
                        factory = AppViewModelFactory(container, mangaId = mangaId, chapterId = chapterId)
                    )
                    ReaderScreen(
                        viewModel = vm,
                        volumeKeyChannel = volumeKeyFlow,
                        onBack = { navController.popBackStack() }
                    )
                }
            }
        }
    }
}
