package com.example.ui.screens

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Feedback
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Logout
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.example.BuildConfig
import com.example.data.local.AppThemeMode
import com.example.data.local.EyeCareFilter
import com.example.data.local.ReaderMargin
import com.example.data.local.ReaderMode
import com.example.data.remote.AppUpdateInfo
import com.example.ui.components.DebugLogSheet
import com.example.ui.components.PatternSetupDialog
import com.example.ui.components.PatternVerifyDialog
import com.example.ui.viewmodel.SettingsViewModel
import com.example.util.AppDebugLogger
import com.example.util.Formatters
import com.google.firebase.auth.FirebaseUser

private enum class PendingPatternAction {
    NONE,
    ENABLE_NEW,
    VERIFY_TO_DISABLE,
    VERIFY_TO_CHANGE,
    SETUP_AFTER_VERIFY
}

private enum class SettingsPickerSheet {
    NONE,
    THEME,
    READER_MODE,
    EYE_CARE,
    MARGIN,
    AUTO_NEXT_DELAY,
    LOCK_TIMEOUT,
    STORAGE_LIMIT,
    BG_UPDATE,
    CONCURRENT_CHAPTERS,
    HIBERNATE,
    WORKER_COUNT,
    CF_SOLVER,
    BROWSER_SOURCES
}

@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
    currentUser: FirebaseUser? = null,
    cloudBookmarkCount: Int = 0,
    appVersion: String = BuildConfig.VERSION_NAME,
    updateInfo: AppUpdateInfo? = null,
    isCheckingUpdate: Boolean = false,
    onCheckUpdateNow: () -> Unit = {},
    onOpenChangelog: () -> Unit = {},
    onOpenSuggest: () -> Unit = {},
    onGoogleSignIn: () -> Unit = {},
    onGoogleSignOut: () -> Unit = {},
    onLockAppNow: () -> Unit = {},
    onReplayCatalogGuide: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val siteStatuses by viewModel.siteStatuses.collectAsStateWithLifecycle()
    val context = LocalContext.current

    var activeSheet by remember { mutableStateOf(SettingsPickerSheet.NONE) }
    var showCleanConfirm by remember { mutableStateOf(false) }
    var showDebugLog by remember { mutableStateOf(false) }
    var showStorageBreakdown by remember { mutableStateOf(false) }
    var showAdvanced by remember { mutableStateOf(false) }
    var patternAction by remember { mutableStateOf(PendingPatternAction.NONE) }
    val debugEntries by AppDebugLogger.entries.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) {
        viewModel.refreshStorageBreakdown(context)
        viewModel.refreshSiteStatuses()
    }

    val safLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
            viewModel.importSafLibrary(uri)
        }
    }

    if (showDebugLog) {
        DebugLogSheet(onDismiss = { showDebugLog = false })
    }

    if (showCleanConfirm) {
        AlertDialog(
            onDismissRequest = { showCleanConfirm = false },
            title = { Text("Hapus Chapter Terbaca?") },
            text = { Text("Gambar chapter yang sudah dibaca akan dihapus dari HP. Riwayat bacamu tetap aman.") },
            confirmButton = {
                Button(
                    onClick = {
                        showCleanConfirm = false
                        viewModel.deleteAllReadChapters(context)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    Text("Hapus")
                }
            },
            dismissButton = {
                TextButton(onClick = { showCleanConfirm = false }) { Text("Batal") }
            }
        )
    }

    when (patternAction) {
        PendingPatternAction.ENABLE_NEW, PendingPatternAction.SETUP_AFTER_VERIFY -> {
            PatternSetupDialog(
                title = if (patternAction == PendingPatternAction.SETUP_AFTER_VERIFY) "Pola Baru" else "Aktifkan Kunci Pola",
                onPatternSaved = { pattern ->
                    viewModel.saveNewPattern(pattern)
                    patternAction = PendingPatternAction.NONE
                },
                onDismiss = { patternAction = PendingPatternAction.NONE }
            )
        }
        PendingPatternAction.VERIFY_TO_DISABLE -> {
            PatternVerifyDialog(
                title = "Matikan Kunci Pola",
                subtitle = "Verifikasi pola saat ini",
                onVerify = viewModel::verifyCurrentPattern,
                onVerified = {
                    viewModel.disablePatternLock()
                    patternAction = PendingPatternAction.NONE
                },
                onDismiss = { patternAction = PendingPatternAction.NONE }
            )
        }
        PendingPatternAction.VERIFY_TO_CHANGE -> {
            PatternVerifyDialog(
                title = "Verifikasi Pola Lama",
                subtitle = "Gambar pola saat ini dulu",
                onVerify = viewModel::verifyCurrentPattern,
                onVerified = { patternAction = PendingPatternAction.SETUP_AFTER_VERIFY },
                onDismiss = { patternAction = PendingPatternAction.NONE }
            )
        }
        PendingPatternAction.NONE -> Unit
    }

    val prefs = state.preferences
    val lockActive = prefs.patternLockEnabled && prefs.patternHash.isNotBlank()
    val totalUsedBytes = state.totalStorageBytes + state.localComicsStorageBytes

    // Option Picker Bottom Sheets
    when (activeSheet) {
        SettingsPickerSheet.THEME -> {
            OptionPickerSheet(
                title = "Tema Aplikasi",
                options = AppThemeMode.entries.map { Triple(it, it.label, when (it) {
                    AppThemeMode.AMOLED -> "Hitam pekat, hemat baterai OLED"
                    AppThemeMode.DARK -> "Abu-abu gelap lembut di mata"
                    AppThemeMode.LIGHT -> "Bersih untuk ruangan terang"
                }) },
                selected = prefs.themeMode,
                onSelect = {
                    viewModel.setThemeMode(it)
                    activeSheet = SettingsPickerSheet.NONE
                },
                onDismiss = { activeSheet = SettingsPickerSheet.NONE }
            )
        }
        SettingsPickerSheet.READER_MODE -> {
            OptionPickerSheet(
                title = "Mode Baca Bawaan",
                options = ReaderMode.entries.map { Triple(it, it.label, when (it) {
                    ReaderMode.WEBTOON -> "Gulir vertikal mulus (manhwa)"
                    ReaderMode.PAGED_RTL -> "Geser kanan ke kiri (manga)"
                    ReaderMode.PAGED_LTR -> "Geser kiri ke kanan (komik)"
                }) },
                selected = prefs.readerMode,
                onSelect = {
                    viewModel.setReaderMode(it)
                    activeSheet = SettingsPickerSheet.NONE
                },
                onDismiss = { activeSheet = SettingsPickerSheet.NONE }
            )
        }
        SettingsPickerSheet.EYE_CARE -> {
            OptionPickerSheet(
                title = "Filter Kenyamanan Mata",
                options = EyeCareFilter.entries.map { Triple(it, it.label, when (it) {
                    EyeCareFilter.NONE -> "Warna asli tanpa lapisan"
                    EyeCareFilter.WARM -> "Nuansa hangat kurangi silau"
                    EyeCareFilter.EXTRA_DIM -> "Lebih redup untuk malam hari"
                }) },
                selected = prefs.eyeCareFilter,
                onSelect = {
                    viewModel.setEyeCareFilter(it)
                    activeSheet = SettingsPickerSheet.NONE
                },
                onDismiss = { activeSheet = SettingsPickerSheet.NONE }
            )
        }
        SettingsPickerSheet.AUTO_NEXT_DELAY -> {
            OptionPickerSheet(
                title = "Jeda Auto Lanjut Chapter",
                options = listOf(
                    Triple(300, "300ms", "Sangat cepat begitu sampai akhir gambar"),
                    Triple(1000, "1 dtk", "Cepat dan tetap terlihat bar loading"),
                    Triple(2000, "2 dtk", "Seimbang, nyaman untuk membatalkan"),
                    Triple(5000, "5 dtk", "Santai sebelum lanjut ke chapter berikut")
                ),
                selected = prefs.autoNextChapterDelayMs,
                onSelect = {
                    viewModel.setAutoNextChapterDelayMs(it)
                    activeSheet = SettingsPickerSheet.NONE
                },
                onDismiss = { activeSheet = SettingsPickerSheet.NONE }
            )
        }
        SettingsPickerSheet.MARGIN -> {
            OptionPickerSheet(
                title = "Margin Webtoon",
                options = ReaderMargin.entries.map { Triple(it, it.label, when (it) {
                    ReaderMargin.FULL -> "Gambar memenuhi lebar layar"
                    ReaderMargin.MEDIUM -> "Tepi kiri-kanan sedang"
                    ReaderMargin.FOCUS -> "Lebih fokus di tengah layar"
                }) },
                selected = prefs.readerMargin,
                onSelect = {
                    viewModel.setReaderMargin(it)
                    activeSheet = SettingsPickerSheet.NONE
                },
                onDismiss = { activeSheet = SettingsPickerSheet.NONE }
            )
        }
        SettingsPickerSheet.LOCK_TIMEOUT -> {
            OptionPickerSheet(
                title = "Jeda Kunci Otomatis",
                options = listOf(
                    Triple(0, "Segera", "Langsung kunci saat keluar aplikasi"),
                    Triple(30, "30 detik", "Aman untuk pindah aplikasi sebentar"),
                    Triple(60, "1 menit", "Kunci setelah 1 menit di latar belakang"),
                    Triple(300, "5 menit", "Kunci setelah 5 menit tidak dibuka")
                ),
                selected = prefs.lockTimeoutSeconds,
                onSelect = {
                    viewModel.setLockTimeoutSeconds(it)
                    activeSheet = SettingsPickerSheet.NONE
                },
                onDismiss = { activeSheet = SettingsPickerSheet.NONE }
            )
        }
        SettingsPickerSheet.STORAGE_LIMIT -> {
            OptionPickerSheet(
                title = "Batas Memori Unduhan",
                options = listOf(
                    Triple(0, "Bebas", "Tanpa batas ukuran otomatis"),
                    Triple(2, "2 GB", "Cocok untuk HP memori terbatas"),
                    Triple(5, "5 GB", "Seimbang untuk puluhan judul"),
                    Triple(10, "10 GB", "Koleksi offline menengah"),
                    Triple(20, "20 GB", "Koleksi offline besar")
                ),
                selected = prefs.maxStorageLimitGb,
                onSelect = {
                    viewModel.setMaxStorageLimitGb(it)
                    activeSheet = SettingsPickerSheet.NONE
                },
                onDismiss = { activeSheet = SettingsPickerSheet.NONE }
            )
        }
        SettingsPickerSheet.BG_UPDATE -> {
            OptionPickerSheet(
                title = "Jadwal Cek Update Otomatis",
                options = listOf(
                    Triple(0, "Mati", "Cek hanya saat diminta atau dibuka"),
                    Triple(6, "Tiap 6 jam", "Notifikasi chapter baru lebih cepat"),
                    Triple(12, "Tiap 12 jam", "Dua kali sehari, hemat baterai"),
                    Triple(24, "Tiap 24 jam", "Sekali sehari di latar belakang")
                ),
                selected = prefs.backgroundUpdateIntervalHours,
                onSelect = {
                    viewModel.setBackgroundUpdateIntervalHours(context, it)
                    activeSheet = SettingsPickerSheet.NONE
                },
                onDismiss = { activeSheet = SettingsPickerSheet.NONE }
            )
        }
        SettingsPickerSheet.CONCURRENT_CHAPTERS -> {
            OptionPickerSheet(
                title = "Chapter Paralel",
                options = (1..5).map { c ->
                    Triple(c, "$c chapter", if (c == 2) "Rekomendasi stabil" else "Unduh $c chapter sekaligus")
                },
                selected = prefs.concurrentChapters,
                onSelect = {
                    viewModel.setConcurrentChapters(it)
                    activeSheet = SettingsPickerSheet.NONE
                },
                onDismiss = { activeSheet = SettingsPickerSheet.NONE }
            )
        }
        SettingsPickerSheet.HIBERNATE -> {
            OptionPickerSheet(
                title = "Hibernasi Browser Otomatis",
                options = listOf(
                    Triple(0, "Mati", "Tab browser selalu aktif di RAM"),
                    Triple(2, "2 menit", "Paling hemat RAM"),
                    Triple(5, "5 menit", "Seimbang (Rekomendasi)"),
                    Triple(10, "10 menit", "Simpan halaman lebih lama")
                ),
                selected = prefs.browserHibernateMinutes,
                onSelect = {
                    viewModel.setBrowserHibernateMinutes(it)
                    activeSheet = SettingsPickerSheet.NONE
                },
                onDismiss = { activeSheet = SettingsPickerSheet.NONE }
            )
        }
        SettingsPickerSheet.WORKER_COUNT -> {
            WorkerCountSheet(
                currentCount = prefs.workerCount,
                onChange = viewModel::setWorkerCount,
                onDismiss = { activeSheet = SettingsPickerSheet.NONE }
            )
        }
        SettingsPickerSheet.CF_SOLVER -> {
            CfSolverPickerSheet(
                hasSession = state.hasCfSession,
                siteStatuses = siteStatuses.mapValues { it.value.cookieCount },
                onOpenSite = { host ->
                    activeSheet = SettingsPickerSheet.NONE
                    viewModel.openCfSolver(host = host, explicitUrl = "https://$host/")
                },
                onClearSession = {
                    viewModel.clearCfSession()
                    activeSheet = SettingsPickerSheet.NONE
                },
                onDismiss = { activeSheet = SettingsPickerSheet.NONE }
            )
        }
        SettingsPickerSheet.BROWSER_SOURCES -> {
            BrowserSourcePickerSheet(
                selectedSources = prefs.enabledBrowserSources,
                isFirstTime = false,
                onSave = { selected ->
                    viewModel.setEnabledBrowserSources(selected)
                    activeSheet = SettingsPickerSheet.NONE
                },
                onDismiss = { activeSheet = SettingsPickerSheet.NONE }
            )
        }
        SettingsPickerSheet.NONE -> Unit
    }

    LazyColumn(
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        // Minimal Header
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Setelan",
                    style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.weight(1f)
                )
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    shape = RoundedCornerShape(999.dp)
                ) {
                    Text(
                        text = Formatters.formatBytes(totalUsedBytes),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                    )
                }
            }
        }

        // Transient Status Feedback
        item {
            AnimatedVisibility(
                visible = state.statusMessage != null,
                enter = fadeIn(),
                exit = fadeOut()
            ) {
                state.statusMessage?.let { msg ->
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 14.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = msg,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(onClick = viewModel::clearStatus) { Text("OK") }
                        }
                    }
                }
            }
        }

        // COMPACT ACCOUNT CARD
        item {
            SettingsGroupContainer {
                if (currentUser == null) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.AccountCircle,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(26.dp)
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Sinkronisasi Akun",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "Simpan bookmark Jelajah ke cloud",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Button(
                            onClick = onGoogleSignIn,
                            shape = RoundedCornerShape(999.dp),
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 0.dp),
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("settings_google_signin_button")
                        ) {
                            Text("Masuk", style = MaterialTheme.typography.labelLarge)
                        }
                    }
                } else {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        val photo = currentUser.photoUrl?.toString().orEmpty()
                        if (photo.isNotBlank()) {
                            AsyncImage(
                                model = photo,
                                contentDescription = "Foto profil Google",
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(CircleShape)
                            )
                        } else {
                            Box(
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primaryContainer),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.AccountCircle,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(26.dp)
                                )
                            }
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = currentUser.displayName?.ifBlank { "Akun Google" } ?: "Akun Google",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${currentUser.email.orEmpty()} • $cloudBookmarkCount bookmark",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        IconButton(
                            onClick = onGoogleSignOut,
                            modifier = Modifier.testTag("settings_google_signout_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Logout,
                                contentDescription = "Keluar dari akun Google",
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }
            }
        }

        // GROUP: TAMPILAN & BACA
        item {
            SettingsSectionBlock(title = "TAMPILAN & BACA") {
                SettingsValueRow(
                    title = "Tema Aplikasi",
                    value = prefs.themeMode.label,
                    onClick = { activeSheet = SettingsPickerSheet.THEME },
                    testTag = "settings_row_theme"
                )
                SettingsRowDivider()
                SettingsValueRow(
                    title = "Mode Baca Bawaan",
                    value = prefs.readerMode.label,
                    onClick = { activeSheet = SettingsPickerSheet.READER_MODE },
                    testTag = "settings_row_reader_mode"
                )
                SettingsRowDivider()
                SettingsValueRow(
                    title = "Filter Kenyamanan Mata",
                    value = prefs.eyeCareFilter.label,
                    onClick = { activeSheet = SettingsPickerSheet.EYE_CARE },
                    testTag = "settings_row_eye_care"
                )
                SettingsRowDivider()
                SettingsValueRow(
                    title = "Margin Webtoon",
                    value = prefs.readerMargin.label,
                    onClick = { activeSheet = SettingsPickerSheet.MARGIN },
                    testTag = "settings_row_margin"
                )
                SettingsRowDivider()
                SettingsFlatToggleRow(
                    title = "Auto Chapter Berikutnya",
                    subtitle = "Lanjut otomatis di akhir chapter",
                    checked = prefs.autoNextChapter,
                    onCheckedChange = viewModel::setAutoNextChapter,
                    switchTestTag = "auto_next_chapter_switch"
                )
                SettingsRowDivider()
                SettingsValueRow(
                    title = "Jeda Auto Chapter",
                    subtitle = "Durasi bar loading sebelum pindah bab",
                    value = when (prefs.autoNextChapterDelayMs) {
                        300 -> "300ms"
                        1000 -> "1 dtk"
                        2000 -> "2 dtk"
                        else -> "5 dtk"
                    },
                    onClick = { activeSheet = SettingsPickerSheet.AUTO_NEXT_DELAY },
                    testTag = "settings_row_auto_next_delay"
                )
                SettingsRowDivider()
                SettingsFlatToggleRow(
                    title = "Auto Judul Berikutnya",
                    subtitle = "Pindah ke komik offline lain",
                    checked = prefs.autoNextManhwa,
                    onCheckedChange = viewModel::setAutoNextManhwa,
                    switchTestTag = "auto_next_manhwa_switch"
                )
                SettingsRowDivider()
                SettingsFlatToggleRow(
                    title = "Tombol Volume",
                    subtitle = "Pindah halaman pakai Vol +/-",
                    checked = prefs.volumeKeyNav,
                    onCheckedChange = viewModel::setVolumeKeyNav,
                    switchTestTag = "volume_nav_switch"
                )
                SettingsRowDivider()
                SettingsFlatToggleRow(
                    title = "Tap Tepi Layar",
                    subtitle = "Kiri/kanan pindah halaman, tengah menu",
                    checked = prefs.tapZonesEnabled,
                    onCheckedChange = viewModel::setTapZonesEnabled,
                    switchTestTag = "tap_zones_switch"
                )
            }
        }

        // GROUP: SUMBER & JELAJAH
        item {
            SettingsSectionBlock(title = "SUMBER & JELAJAH") {
                SettingsValueRow(
                    title = "Sumber Jelajah Aktif",
                    subtitle = "Pilih situs yang tampil di tab Jelajah",
                    value = "${prefs.enabledBrowserSources.size}/${BROWSER_SITES.size}",
                    leadingIcon = Icons.Rounded.Public,
                    onClick = { activeSheet = SettingsPickerSheet.BROWSER_SOURCES },
                    testTag = "settings_row_browser_sources"
                )
            }
        }

        // GROUP: PRIVASI & KEAMANAN
        item {
            SettingsSectionBlock(title = "PRIVASI & KEAMANAN") {
                SettingsFlatToggleRow(
                    title = "Blur Cover 18+",
                    subtitle = "Samarkan cover dewasa di Katalog, ketuk untuk lihat",
                    checked = prefs.blurNsfwCovers,
                    onCheckedChange = viewModel::setBlurNsfwCovers,
                    leadingIcon = Icons.Rounded.VisibilityOff,
                    switchTestTag = "blur_nsfw_switch"
                )
                SettingsRowDivider()
                SettingsFlatToggleRow(
                    title = "Kunci Pola 3×3",
                    subtitle = if (lockActive) "Aktif saat aplikasi dibuka" else "Kunci aplikasi dengan pola",
                    checked = lockActive,
                    onCheckedChange = { wantEnable ->
                        patternAction = if (wantEnable) {
                            PendingPatternAction.ENABLE_NEW
                        } else {
                            PendingPatternAction.VERIFY_TO_DISABLE
                        }
                    },
                    leadingIcon = Icons.Rounded.Lock,
                    switchTestTag = "pattern_lock_switch"
                )
                if (lockActive) {
                    SettingsRowDivider()
                    SettingsValueRow(
                        title = "Jeda Kunci Otomatis",
                        value = formatLockTimeout(prefs.lockTimeoutSeconds),
                        onClick = { activeSheet = SettingsPickerSheet.LOCK_TIMEOUT },
                        testTag = "settings_row_lock_timeout"
                    )
                    SettingsRowDivider()
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            onClick = { patternAction = PendingPatternAction.VERIFY_TO_CHANGE },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("change_pattern_button")
                        ) {
                            Text("Ganti Pola", maxLines = 1)
                        }
                        Button(
                            onClick = onLockAppNow,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("lock_now_button")
                        ) {
                            Text("Kunci Sekarang", maxLines = 1)
                        }
                    }
                }
                SettingsRowDivider()
                SettingsFlatToggleRow(
                    title = "Blokir Screenshot",
                    subtitle = "Sembunyikan layar dari Recent Apps",
                    checked = prefs.secureScreenEnabled,
                    onCheckedChange = viewModel::setSecureScreenEnabled,
                    switchTestTag = "secure_screen_switch"
                )
            }
        }

        // GROUP: UNDUHAN & UPDATE
        item {
            SettingsSectionBlock(title = "UNDUHAN & UPDATE") {
                SettingsFlatToggleRow(
                    title = "Khusus Wi-Fi",
                    subtitle = "Tunda unduhan saat memakai data seluler",
                    checked = prefs.wifiOnlyDownload,
                    onCheckedChange = viewModel::setWifiOnlyDownload,
                    switchTestTag = "wifi_only_download_switch"
                )
                SettingsRowDivider()
                SettingsValueRow(
                    title = "Batas Memori",
                    value = if (prefs.maxStorageLimitGb == 0) "Bebas" else "${prefs.maxStorageLimitGb} GB",
                    onClick = { activeSheet = SettingsPickerSheet.STORAGE_LIMIT },
                    testTag = "settings_row_storage_limit"
                )
                SettingsRowDivider()
                SettingsFlatToggleRow(
                    title = "Cek Update Saat Dibuka",
                    subtitle = "Cari chapter baru saat aplikasi mulai",
                    checked = prefs.autoCheckUpdatesOnStart,
                    onCheckedChange = viewModel::setAutoCheckUpdatesOnStart,
                    switchTestTag = "auto_check_updates_switch"
                )
                SettingsRowDivider()
                SettingsFlatToggleRow(
                    title = "Auto Unduh Baru",
                    subtitle = "Langsung unduh chapter terbaru",
                    checked = prefs.autoDownloadNewChapters,
                    onCheckedChange = viewModel::setAutoDownloadNewChapters,
                    switchTestTag = "auto_download_new_chapters_switch"
                )
                SettingsRowDivider()
                SettingsValueRow(
                    title = "Jadwal Cek Background",
                    value = if (prefs.backgroundUpdateIntervalHours == 0) "Mati" else "Tiap ${prefs.backgroundUpdateIntervalHours} jam",
                    onClick = { activeSheet = SettingsPickerSheet.BG_UPDATE },
                    testTag = "settings_row_bg_update"
                )
            }
        }

        // GROUP: MEMORI & ARSIP
        item {
            SettingsSectionBlock(title = "MEMORI & ARSIP") {
                // Compact 3-column summary inside flat surface
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    StorageStatInline("Katalog", Formatters.formatBytes(state.totalStorageBytes), Modifier.weight(1f))
                    StorageStatInline("Terbaca", Formatters.formatBytes(state.totalReadBytes), Modifier.weight(1f))
                    StorageStatInline("Cache", Formatters.formatBytes(state.cacheTempBytes), Modifier.weight(1f))
                }
                SettingsRowDivider()
                SettingsActionRow(
                    title = if (state.totalReadChapters > 0) {
                        "Hapus ${state.totalReadChapters} Ch. Terbaca"
                    } else {
                        "Hapus Chapter Terbaca"
                    },
                    subtitle = if (state.totalReadChapters > 0) {
                        "Hemat ${Formatters.formatBytes(state.totalReadBytes)}, riwayat tetap aman"
                    } else {
                        "Belum ada unduhan yang selesai dibaca"
                    },
                    icon = Icons.Rounded.CleaningServices,
                    enabled = state.totalReadChapters > 0,
                    onClick = { showCleanConfirm = true },
                    testTag = "delete_read_chapters_button"
                )
                SettingsRowDivider()
                SettingsActionRow(
                    title = if (state.isCleaningCache) "Membersihkan cache…" else "Bersihkan Cache",
                    subtitle = "${Formatters.formatBytes(state.cacheTempBytes)} file sementara",
                    icon = Icons.Rounded.DeleteOutline,
                    enabled = !state.isCleaningCache && state.cacheTempBytes > 0L,
                    trailing = if (state.isCleaningCache) {
                        { CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(18.dp)) }
                    } else null,
                    onClick = { viewModel.clearCacheAndTemp(context) },
                    testTag = "clear_cache_button"
                )
                SettingsRowDivider()
                SettingsActionRow(
                    title = if (state.isImporting) "Mengimpor folder…" else "Impor Folder Library",
                    subtitle = "Baca koleksi dari folder lokal (SAF)",
                    icon = Icons.Rounded.FolderOpen,
                    enabled = !state.isImporting,
                    trailing = if (state.isImporting) {
                        { CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(18.dp)) }
                    } else null,
                    onClick = { safLauncher.launch(null) },
                    testTag = "import_saf_button"
                )
                if (state.mangaStorageList.isNotEmpty()) {
                    SettingsRowDivider()
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { showStorageBreakdown = !showStorageBreakdown }
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Rincian per Judul (${state.mangaStorageList.size})",
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.weight(1f)
                        )
                        Icon(
                            imageVector = if (showStorageBreakdown) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                            contentDescription = if (showStorageBreakdown) "Sembunyikan rincian" else "Tampilkan rincian",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
        }

        if (showStorageBreakdown && state.mangaStorageList.isNotEmpty()) {
            item {
                SettingsGroupContainer {
                    state.mangaStorageList.forEachIndexed { idx, manga ->
                        val readStat = state.readStatsByManga[manga.mangaId]
                        val readCount = readStat?.first ?: 0
                        val readBytes = readStat?.second ?: 0L
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 16.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = manga.title,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${manga.downloadedChapters} ch • ${Formatters.formatBytes(manga.storageBytes)}" +
                                        if (readCount > 0) " • Terbaca: $readCount" else "",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            if (readCount > 0) {
                                IconButton(
                                    onClick = { viewModel.deleteReadChaptersForManga(context, manga.mangaId, manga.title) },
                                    modifier = Modifier.testTag("clean_read_${manga.mangaId}")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.CleaningServices,
                                        contentDescription = "Hapus terbaca (${Formatters.formatBytes(readBytes)})",
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(19.dp)
                                    )
                                }
                            }
                            IconButton(
                                onClick = { viewModel.deleteManga(context, manga.mangaId, manga.title) }
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.DeleteOutline,
                                    contentDescription = "Hapus judul",
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(19.dp)
                                )
                            }
                        }
                        if (idx < state.mangaStorageList.lastIndex) {
                            SettingsRowDivider()
                        }
                    }
                }
            }
        }

        // GROUP: COLLAPSIBLE LANJUTAN (TEKNIS)
        item {
            SettingsSectionBlock(title = "LANJUTAN & PANDUAN") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { showAdvanced = !showAdvanced }
                        .padding(horizontal = 16.dp, vertical = 14.dp)
                        .testTag("settings_advanced_toggle"),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Pengaturan Teknis",
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "Worker unduhan, Cloudflare, hibernasi browser, & log",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Icon(
                        imageVector = if (showAdvanced) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = if (showAdvanced) "Tutup" else "Buka",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                AnimatedVisibility(visible = showAdvanced) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        SettingsRowDivider()
                        SettingsValueRow(
                            title = "Worker Paralel",
                            subtitle = "Koneksi gambar bersamaan",
                            value = "${prefs.workerCount}",
                            leadingIcon = Icons.Rounded.Speed,
                            onClick = { activeSheet = SettingsPickerSheet.WORKER_COUNT },
                            testTag = "worker_count_slider"
                        )
                        SettingsRowDivider()
                        SettingsValueRow(
                            title = "Chapter Paralel",
                            subtitle = "Chapter diunduh bersamaan",
                            value = "${prefs.concurrentChapters}",
                            onClick = { activeSheet = SettingsPickerSheet.CONCURRENT_CHAPTERS },
                            testTag = "settings_row_concurrent"
                        )
                        SettingsRowDivider()
                        SettingsValueRow(
                            title = "Sesi Cloudflare",
                            subtitle = if (state.hasCfSession) "Cookie aktif tersimpan" else "Belum ada cookie tersimpan",
                            value = if (state.hasCfSession) "Aktif" else "Atur",
                            leadingIcon = Icons.Rounded.Shield,
                            onClick = { activeSheet = SettingsPickerSheet.CF_SOLVER },
                            testTag = "open_cf_solver_button"
                        )
                        SettingsRowDivider()
                        SettingsValueRow(
                            title = "Hibernasi Browser",
                            subtitle = "Lepas RAM saat tab tidak dipakai",
                            value = if (prefs.browserHibernateMinutes == 0) "Mati" else "${prefs.browserHibernateMinutes} mnt",
                            leadingIcon = Icons.Rounded.Memory,
                            onClick = { activeSheet = SettingsPickerSheet.HIBERNATE },
                            testTag = "settings_row_hibernate"
                        )
                        SettingsRowDivider()
                        SettingsActionRow(
                            title = "Lepas RAM Browser Sekarang",
                            subtitle = "Tutup engine WebView di latar belakang",
                            icon = Icons.Rounded.CleaningServices,
                            onClick = viewModel::hibernateBrowserNow,
                            testTag = "hibernate_browser_now_button"
                        )
                        SettingsRowDivider()
                        SettingsActionRow(
                            title = "Log Diagnostik",
                            subtitle = "${debugEntries.size} catatan aktivitas aplikasi",
                            icon = Icons.Rounded.BugReport,
                            onClick = { showDebugLog = true },
                            testTag = "settings_debug_log_button"
                        )
                    }
                }

                SettingsRowDivider()
                SettingsActionRow(
                    title = "Putar Ulang Tur Tambah Komik",
                    subtitle = "Buka panduan cari & simpan komik di Jelajah",
                    icon = Icons.Rounded.Public,
                    onClick = onReplayCatalogGuide,
                    testTag = "replay_catalog_guide_button"
                )
                SettingsRowDivider()
                SettingsActionRow(
                    title = "Putar Ulang Tur Pengenalan",
                    subtitle = "Buka kembali panduan awal aplikasi",
                    icon = Icons.Rounded.AutoAwesome,
                    onClick = viewModel::replayOnboarding,
                    testTag = "replay_onboarding_button"
                )
            }
        }

        // GROUP: TENTANG & MASUKAN (Backend Vercel)
        item {
            SettingsSectionBlock(title = "TENTANG & MASUKAN") {
                SettingsActionRow(
                    title = "Usulan ke Developer",
                    subtitle = "Minta sumber komik baru, fitur, atau lapor bug",
                    icon = Icons.Rounded.Feedback,
                    onClick = onOpenSuggest,
                    testTag = "settings_open_suggest_button"
                )
                SettingsRowDivider()
                SettingsValueRow(
                    title = if (updateInfo?.updateAvailable == true) {
                        "Pembaruan Tersedia"
                    } else {
                        "Cek Pembaruan"
                    },
                    subtitle = when {
                        isCheckingUpdate -> "Memeriksa versi terbaru…"
                        updateInfo?.updateAvailable == true -> "Tersedia v${updateInfo.latest} (terpasang v$appVersion)"
                        else -> "Versi terpasang v$appVersion"
                    },
                    value = when {
                        isCheckingUpdate -> "…"
                        updateInfo?.updateAvailable == true -> "v${updateInfo.latest}"
                        else -> "v$appVersion"
                    },
                    leadingIcon = Icons.Rounded.SystemUpdate,
                    onClick = onCheckUpdateNow,
                    testTag = "settings_check_update_button"
                )
                SettingsRowDivider()
                SettingsActionRow(
                    title = "Catatan Rilis",
                    subtitle = "Lihat perubahan versi aplikasi",
                    icon = Icons.Rounded.History,
                    onClick = onOpenChangelog,
                    testTag = "settings_changelog_button"
                )
            }
        }

        item { Spacer(modifier = Modifier.height(16.dp)) }
    }
}

private fun formatLockTimeout(seconds: Int): String = when (seconds) {
    0 -> "Segera"
    30 -> "30 dtk"
    60 -> "1 mnt"
    300 -> "5 mnt"
    else -> "${seconds} dtk"
}

@Composable
private fun SettingsSectionBlock(
    title: String,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 4.dp)
        )
        SettingsGroupContainer(content = content)
    }
}

@Composable
private fun SettingsGroupContainer(
    content: @Composable ColumnScope.() -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            content = content
        )
    }
}

@Composable
private fun SettingsRowDivider() {
    HorizontalDivider(
        thickness = 0.75.dp,
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
        modifier = Modifier.padding(horizontal = 16.dp)
    )
}

@Composable
private fun SettingsValueRow(
    title: String,
    value: String,
    onClick: () -> Unit,
    subtitle: String? = null,
    leadingIcon: ImageVector? = null,
    testTag: String? = null
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp)
            .then(if (testTag != null) Modifier.testTag(testTag) else Modifier),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (leadingIcon != null) {
            Icon(
                imageVector = leadingIcon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp)
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = value,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Icon(
                imageVector = Icons.Rounded.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

@Composable
private fun SettingsFlatToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    leadingIcon: ImageVector? = null,
    switchTestTag: String? = null
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = 16.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (leadingIcon != null) {
            Icon(
                imageVector = leadingIcon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp)
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = if (switchTestTag != null) Modifier.testTag(switchTestTag) else Modifier
        )
    }
}

@Composable
private fun SettingsActionRow(
    title: String,
    subtitle: String,
    icon: ImageVector,
    onClick: () -> Unit,
    enabled: Boolean = true,
    trailing: (@Composable () -> Unit)? = null,
    testTag: String? = null
) {
    val contentAlpha = if (enabled) 1f else 0.45f
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp)
            .then(if (testTag != null) Modifier.testTag(testTag) else Modifier),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = contentAlpha),
            modifier = Modifier.size(20.dp)
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = contentAlpha)
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = contentAlpha),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (trailing != null) {
            trailing()
        } else {
            Icon(
                imageVector = Icons.Rounded.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f * contentAlpha),
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

@Composable
private fun StorageStatInline(
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun <T> OptionPickerSheet(
    title: String,
    options: List<Triple<T, String, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurface
            )
            SettingsGroupContainer {
                options.forEachIndexed { idx, (value, label, desc) ->
                    val isSelected = value == selected
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelect(value) }
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.bodyLarge.copy(
                                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal
                                ),
                                color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = desc,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (isSelected) {
                            Icon(
                                imageVector = Icons.Rounded.Check,
                                contentDescription = "Terpilih",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                    if (idx < options.lastIndex) {
                        SettingsRowDivider()
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun WorkerCountSheet(
    currentCount: Int,
    onChange: (Int) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Worker Paralel",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = "$currentCount koneksi",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            Text(
                text = "Jumlah gambar yang diunduh bersamaan. Rekomendasi: 8 untuk keseimbangan kecepatan dan stabilitas.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Slider(
                value = currentCount.toFloat(),
                onValueChange = { onChange(it.toInt().coerceIn(1, 16)) },
                valueRange = 1f..16f,
                steps = 14,
                modifier = Modifier.fillMaxWidth()
            )
            Button(
                onClick = onDismiss,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
            ) {
                Text("Selesai")
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CfSolverPickerSheet(
    hasSession: Boolean,
    siteStatuses: Map<String, Int>,
    onOpenSite: (String) -> Unit,
    onClearSession: () -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "Verifikasi Cloudflare",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
            )
            Text(
                text = "Buka halaman verifikasi manual jika salah satu situs gagal memuat gambar atau daftar chapter.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            SettingsGroupContainer {
                listOf(
                    "s2.shinigami.mx" to "Shinigami",
                    "voratoon.co" to "Voratoon"
                ).forEachIndexed { idx, (host, label) ->
                    val cookies = siteStatuses[host] ?: 0
                    SettingsActionRow(
                        title = "Buka Solver $label",
                        subtitle = if (cookies > 0) "$cookies cookie aktif ($host)" else host,
                        icon = Icons.Rounded.Shield,
                        onClick = { onOpenSite(host) }
                    )
                    if (idx == 0) SettingsRowDivider()
                }
            }
            if (hasSession) {
                OutlinedButton(
                    onClick = onClearSession,
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                ) {
                    Text("Hapus Semua Cookie Cloudflare")
                }
            }
        }
    }
}
