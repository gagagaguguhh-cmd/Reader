package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.automirrored.rounded.ViewList
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoStories
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.local.MangaEntity
import com.example.data.local.ReadingHistoryEntity
import com.example.data.remote.MangaSource
import com.example.ui.components.AssignShelfDialog
import com.example.ui.components.EmptyStatePanel
import com.example.ui.components.ManageShelvesDialog
import com.example.ui.components.MangaCoverImage
import com.example.ui.components.SelectionActionBar
import com.example.ui.components.StatusPill
import com.example.ui.viewmodel.LibraryFilter
import com.example.ui.viewmodel.LibrarySort
import com.example.ui.viewmodel.LibraryViewModel
import com.example.ui.viewmodel.ReadStatusFilter
import com.example.util.Formatters
import kotlinx.coroutines.launch

@Composable
fun LibraryScreen(
    viewModel: LibraryViewModel,
    onOpenSeries: (String) -> Unit,
    onContinueReading: (mangaId: String, chapterId: String) -> Unit,
    onOpenSettingsImport: () -> Unit,
    onOpenBrowser: () -> Unit = {},
    onEnsureNotificationPermission: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    var urlInput by remember { mutableStateOf("") }
    var showOverflowMenu by remember { mutableStateOf(false) }
    var showFilterSheet by remember { mutableStateOf(false) }
    var showUrlBox by remember { mutableStateOf(false) }
    var selectedIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var showManageShelves by remember { mutableStateOf(false) }
    var showAssignShelf by remember { mutableStateOf(false) }
    var showBulkDeleteConfirm by remember { mutableStateOf(false) }
    var unblurredCoverIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    val selectionMode = selectedIds.isNotEmpty()
    val urlBoxVisible = !selectionMode && (showUrlBox || state.totalCatalogCount == 0 || state.isLoadingUrl || state.feedbackMessage != null)
    val isNsfwBlurrable: (MangaEntity) -> Boolean = { m ->
        state.blurNsfwCovers && m.source.lowercase() in com.example.data.local.NSFW_SOURCE_IDS
    }
    val shouldBlurManga: (MangaEntity) -> Boolean = { m ->
        isNsfwBlurrable(m) && m.mangaId !in unblurredCoverIds
    }
    val toggleCoverBlur: (String) -> Unit = { mangaId ->
        unblurredCoverIds = if (mangaId in unblurredCoverIds) {
            unblurredCoverIds - mangaId
        } else {
            unblurredCoverIds + mangaId
        }
    }

    BackHandler(enabled = selectionMode) {
        selectedIds = emptySet()
    }

    if (showManageShelves) {
        ManageShelvesDialog(
            title = "Kelola Rak Katalog",
            shelves = state.customShelves,
            itemCountByShelf = state.itemCountByShelf,
            onAddShelf = viewModel::addShelf,
            onDeleteShelfKeepItems = viewModel::deleteShelfKeepItems,
            onDeleteShelfWithItems = viewModel::deleteShelfWithItems,
            onDismiss = { showManageShelves = false }
        )
    }

    if (showFilterSheet) {
        LibraryFilterBottomSheet(
            selectedSource = state.selectedSource,
            sourceCounts = state.sourceCounts,
            totalCatalogCount = state.totalCatalogCount,
            readStatusFilter = state.readStatusFilter,
            readStatusCounts = state.readStatusCounts,
            libraryFilter = state.filter,
            selectedShelf = state.selectedShelf,
            customShelves = state.customShelves,
            itemCountByShelf = state.itemCountByShelf,
            sort = state.sort,
            onSelectSource = viewModel::selectSource,
            onSelectReadStatus = viewModel::setReadStatusFilter,
            onSelectLibraryFilter = viewModel::setFilter,
            onSelectShelf = viewModel::selectShelf,
            onSelectSort = viewModel::setSort,
            onManageShelves = {
                showFilterSheet = false
                showManageShelves = true
            },
            onResetAll = {
                viewModel.selectSource(null)
                viewModel.setReadStatusFilter(ReadStatusFilter.ALL)
                viewModel.setFilter(LibraryFilter.ALL)
                viewModel.selectShelf(null)
                viewModel.setSort(LibrarySort.LAST_READ)
            },
            onDismiss = { showFilterSheet = false }
        )
    }

    if (showAssignShelf && selectedIds.isNotEmpty()) {
        val currentCommonShelf = state.mangaList
            .filter { it.mangaId in selectedIds }
            .map { it.shelf }
            .distinct()
            .singleOrNull()
        AssignShelfDialog(
            title = "Pindahkan ${selectedIds.size} Judul ke Rak",
            currentShelf = currentCommonShelf,
            shelves = state.customShelves,
            onSelectShelf = { shelf ->
                viewModel.assignShelf(selectedIds.toList(), shelf)
                selectedIds = emptySet()
                showAssignShelf = false
            },
            onCreateAndAssign = { newShelf ->
                viewModel.assignShelf(selectedIds.toList(), newShelf)
                selectedIds = emptySet()
                showAssignShelf = false
            },
            onDismiss = { showAssignShelf = false }
        )
    }

    if (showBulkDeleteConfirm && selectedIds.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = { showBulkDeleteConfirm = false },
            title = { Text("Hapus ${selectedIds.size} Judul?") },
            text = { Text("Metadata dan file offline akan dihapus permanen.") },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.deleteMangaBatch(selectedIds.toList())
                        selectedIds = emptySet()
                        showBulkDeleteConfirm = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier.testTag("confirm_bulk_delete_manga")
                ) {
                    Text("Hapus")
                }
            },
            dismissButton = {
                TextButton(onClick = { showBulkDeleteConfirm = false }) { Text("Batal") }
            }
        )
    }

    LaunchedEffect(Unit) {
        viewModel.triggerStartupUpdateCheckIfNeeded(onNewChaptersQueued = onEnsureNotificationPermission)
    }

    LaunchedEffect(state.loadedMangaIdEvent) {
        val targetId = state.loadedMangaIdEvent
        if (targetId != null) {
            urlInput = ""
            viewModel.consumeOpenMangaEvent()
            onOpenSeries(targetId)
        }
    }

    val activeAdvancedFilterCount = remember(
        state.selectedSource,
        state.readStatusFilter,
        state.filter,
        state.selectedShelf,
        state.sort
    ) {
        var count = 0
        if (state.selectedSource != null) count++
        if (state.readStatusFilter != ReadStatusFilter.ALL) count++
        if (state.filter != LibraryFilter.ALL) count++
        if (state.selectedShelf != null) count++
        if (state.sort != LibrarySort.LAST_READ) count++
        count
    }

    val headerContent: @Composable () -> Unit = {
        Column(
            modifier = Modifier.fillMaxWidth()
        ) {
            Spacer(modifier = Modifier.height(10.dp))

            // Clean, spacious top header matching Setelan & Jelajah
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Katalog",
                        style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onBackground,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = if (state.totalCatalogCount > 0) {
                            val srcCount = state.sourceCounts.size
                            val chOffline = state.mangaList.sumOf { it.downloadedChapters }
                            val srcPart = if (srcCount > 1) " • $srcCount sumber" else ""
                            "${state.mangaList.size} judul • $chOffline ch offline$srcPart"
                        } else {
                            "Koleksi komik offline pribadimu"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(
                    onClick = { viewModel.checkAllUpdatesNow(onNewChaptersQueued = onEnsureNotificationPermission) },
                    enabled = !state.isCheckingUpdates && state.mangaList.isNotEmpty(),
                    modifier = Modifier.testTag("check_all_updates_button")
                ) {
                    if (state.isCheckingUpdates) {
                        CircularProgressIndicator(
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = "Cek update semua manhwa",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                IconButton(
                    onClick = { showUrlBox = !showUrlBox },
                    modifier = Modifier.testTag("toggle_url_input_button")
                ) {
                    Icon(
                        imageVector = if (urlBoxVisible && state.mangaList.isNotEmpty()) {
                            Icons.Rounded.Close
                        } else {
                            Icons.Rounded.Add
                        },
                        contentDescription = "Tambah URL atau ID manga",
                        tint = if (urlBoxVisible && state.mangaList.isNotEmpty()) {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        } else {
                            MaterialTheme.colorScheme.primary
                        }
                    )
                }
                Box {
                    IconButton(
                        onClick = { showOverflowMenu = true },
                        modifier = Modifier.testTag("library_more_menu_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.MoreVert,
                            contentDescription = "Menu lainnya",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    DropdownMenu(
                        expanded = showOverflowMenu,
                        onDismissRequest = { showOverflowMenu = false }
                    ) {
                        DropdownMenuItem(
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Rounded.Public,
                                    contentDescription = null,
                                    modifier = Modifier.size(20.dp)
                                )
                            },
                            text = { Text("Buka Jelajah Web") },
                            onClick = {
                                showOverflowMenu = false
                                onOpenBrowser()
                            },
                            modifier = Modifier.testTag("open_browser_button")
                        )
                        DropdownMenuItem(
                            leadingIcon = {
                                Icon(
                                    imageVector = if (state.isGridView) {
                                        Icons.AutoMirrored.Rounded.ViewList
                                    } else {
                                        Icons.Rounded.GridView
                                    },
                                    contentDescription = null,
                                    modifier = Modifier.size(20.dp)
                                )
                            },
                            text = {
                                Text(if (state.isGridView) "Tampilan Daftar" else "Tampilan Grid")
                            },
                            onClick = {
                                showOverflowMenu = false
                                viewModel.toggleGridView()
                            },
                            modifier = Modifier.testTag("toggle_grid_button")
                        )
                        DropdownMenuItem(
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.Sort,
                                    contentDescription = null,
                                    modifier = Modifier.size(20.dp)
                                )
                            },
                            text = { Text("Urutkan & Filter") },
                            onClick = {
                                showOverflowMenu = false
                                showFilterSheet = true
                            },
                            modifier = Modifier.testTag("sort_library_button")
                        )
                        DropdownMenuItem(
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Rounded.CreateNewFolder,
                                    contentDescription = null,
                                    modifier = Modifier.size(20.dp)
                                )
                            },
                            text = { Text("Kelola Rak") },
                            onClick = {
                                showOverflowMenu = false
                                showManageShelves = true
                            },
                            modifier = Modifier.testTag("manage_shelves_chip")
                        )
                    }
                }
            }

            // Live auto-update check status banner
            AnimatedVisibility(visible = state.updateStatusMessage != null) {
                state.updateStatusMessage?.let { msg ->
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 10.dp)
                            .testTag("library_update_status_banner")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (state.isCheckingUpdates) {
                                CircularProgressIndicator(
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(14.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                            }
                            Text(
                                text = msg,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.weight(1f),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (state.isCheckingUpdates) {
                                TextButton(
                                    onClick = viewModel::cancelUpdateCheck,
                                    modifier = Modifier.testTag("library_cancel_update_check_button")
                                ) {
                                    Text("Batal")
                                }
                            } else {
                                TextButton(onClick = viewModel::clearUpdateStatus) {
                                    Text("OK")
                                }
                            }
                        }
                    }
                }
            }

            // Quick URL / UUID input card (auto-collapsed once library has items for cleaner browsing)
            AnimatedVisibility(visible = urlBoxVisible) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 12.dp)
                        .border(
                            width = 1.dp,
                            color = MaterialTheme.colorScheme.outlineVariant,
                            shape = RoundedCornerShape(16.dp)
                        )
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                    OutlinedTextField(
                        value = urlInput,
                        onValueChange = { urlInput = it },
                        placeholder = {
                            Text(
                                text = stringResource(R.string.quick_input_hint),
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.Link,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                        },
                        trailingIcon = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (urlInput.isNotEmpty()) {
                                    IconButton(onClick = { urlInput = "" }) {
                                        Icon(
                                            imageVector = Icons.Rounded.Close,
                                            contentDescription = "Bersihkan input",
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                                IconButton(
                                    onClick = {
                                        scope.launch {
                                            val clip = clipboard.getClipEntry()?.clipData
                                            val text = if (clip != null && clip.itemCount > 0) {
                                                clip.getItemAt(0)?.text?.toString()
                                            } else null
                                            if (!text.isNullOrBlank()) {
                                                urlInput = text
                                            }
                                        }
                                    },
                                    modifier = Modifier.testTag("paste_url_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.ContentPaste,
                                        contentDescription = stringResource(R.string.action_paste),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = MaterialTheme.colorScheme.primary,
                            unfocusedBorderColor = MaterialTheme.colorScheme.outline
                        ),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                        keyboardActions = KeyboardActions(
                            onGo = { if (!state.isLoadingUrl) viewModel.loadFromInput(urlInput) }
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("quick_url_input")
                    )

                    Spacer(modifier = Modifier.height(10.dp))

                    Button(
                        onClick = { viewModel.loadFromInput(urlInput) },
                        enabled = !state.isLoadingUrl,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("load_url_button")
                    ) {
                        if (state.isLoadingUrl) {
                            CircularProgressIndicator(
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Mengambil data API…")
                        } else {
                            Text(
                                text = stringResource(R.string.action_load),
                                style = MaterialTheme.typography.labelLarge
                            )
                        }
                    }

                    AnimatedVisibility(visible = state.feedbackMessage != null) {
                        state.feedbackMessage?.let { msg ->
                            Text(
                                text = msg,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = 8.dp)
                            )
                        }
                    }
                }
            }
            }

            // "Lanjut Baca" Hero Card
            state.latestRead?.let { latest ->
                Spacer(modifier = Modifier.height(14.dp))
                val latestManga = state.mangaList.firstOrNull { it.mangaId == latest.mangaId }
                val latestBlurrable = latestManga != null && isNsfwBlurrable(latestManga)
                val latestBlurred = latestManga != null && shouldBlurManga(latestManga)
                ContinueReadingCard(
                    history = latest,
                    isBlurred = latestBlurred,
                    canToggleBlur = latestBlurrable,
                    onToggleBlur = { toggleCoverBlur(latest.mangaId) },
                    onClick = { onContinueReading(latest.mangaId, latest.chapterId) }
                )
            }

            Spacer(modifier = Modifier.height(14.dp))

            // Search Bar
            OutlinedTextField(
                value = state.searchQuery,
                onValueChange = viewModel::setSearch,
                placeholder = {
                    Text(
                        text = stringResource(R.string.search_library_hint),
                        style = MaterialTheme.typography.bodyMedium
                    )
                },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp)
                    )
                },
                trailingIcon = {
                    if (state.searchQuery.isNotEmpty()) {
                        IconButton(onClick = { viewModel.setSearch("") }) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Hapus pencarian",
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.55f),
                    unfocusedBorderColor = Color.Transparent,
                    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("search_library_input")
            )

            // Selection mode toolbar
            AnimatedVisibility(visible = selectionMode) {
                SelectionActionBar(
                    selectedCount = selectedIds.size,
                    totalCount = state.mangaList.size,
                    accentColor = MaterialTheme.colorScheme.primary,
                    onSelectAll = {
                        selectedIds = if (selectedIds.size == state.mangaList.size) {
                            emptySet()
                        } else {
                            state.mangaList.map { it.mangaId }.toSet()
                        }
                    },
                    onToggleFavoriteSelected = {
                        val allFav = state.mangaList
                            .filter { it.mangaId in selectedIds }
                            .all { it.isFavorite }
                        viewModel.setFavoriteBatch(selectedIds.toList(), !allFav)
                        selectedIds = emptySet()
                    },
                    onAssignShelf = { showAssignShelf = true },
                    onDeleteSelected = { showBulkDeleteConfirm = true },
                    onCancel = { selectedIds = emptySet() },
                    modifier = Modifier.padding(top = 10.dp)
                )
            }

            if (state.totalCatalogCount > 0 || activeAdvancedFilterCount > 0 || state.customShelves.isNotEmpty()) {
                Spacer(modifier = Modifier.height(10.dp))

                val isAllSelected = state.selectedSource == null &&
                    state.readStatusFilter == ReadStatusFilter.ALL &&
                    state.filter == LibraryFilter.ALL &&
                    state.selectedShelf == null
                val unreadCount = state.readStatusCounts[ReadStatusFilter.UNREAD] ?: 0
                val activeSourceLabel = state.selectedSource?.let { sourceDisplayName(it) }

                // Unified single-row filter bar (replaces 3 stacked conflicting chip rows)
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("unified_filter_row")
                ) {
                    item(key = "filter_sheet_trigger") {
                        TonalFilterChip(
                            label = if (activeAdvancedFilterCount > 0) {
                                "Filter ($activeAdvancedFilterCount)"
                            } else {
                                "Filter"
                            },
                            selected = activeAdvancedFilterCount > 0,
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Rounded.Tune,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                            },
                            onClick = { showFilterSheet = true },
                            modifier = Modifier.testTag("open_filter_sheet_button")
                        )
                    }

                    // Surface active source filter as removable chip when selected
                    if (activeSourceLabel != null) {
                        item(key = "active_source_chip") {
                            TonalFilterChip(
                                label = activeSourceLabel,
                                selected = true,
                                trailingIcon = {
                                    Icon(
                                        imageVector = Icons.Rounded.Close,
                                        contentDescription = "Hapus filter sumber",
                                        modifier = Modifier.size(14.dp)
                                    )
                                },
                                onClick = { viewModel.selectSource(null) },
                                modifier = Modifier.testTag("active_source_chip")
                            )
                        }
                    }

                    // Surface active non-default release filter (Ongoing/Tamat/Ada Baru)
                    if (state.filter != LibraryFilter.ALL && state.filter != LibraryFilter.FAVORITE) {
                        item(key = "active_lib_filter_chip") {
                            TonalFilterChip(
                                label = state.filter.label,
                                selected = true,
                                trailingIcon = {
                                    Icon(
                                        imageVector = Icons.Rounded.Close,
                                        contentDescription = "Hapus filter status",
                                        modifier = Modifier.size(14.dp)
                                    )
                                },
                                onClick = { viewModel.setFilter(LibraryFilter.ALL) },
                                modifier = Modifier.testTag("active_lib_filter_chip")
                            )
                        }
                    }

                    // Surface active read status if Lagi Dibaca / Selesai
                    if (state.readStatusFilter == ReadStatusFilter.READING || state.readStatusFilter == ReadStatusFilter.FINISHED) {
                        item(key = "active_read_status_chip") {
                            TonalFilterChip(
                                label = state.readStatusFilter.label,
                                selected = true,
                                trailingIcon = {
                                    Icon(
                                        imageVector = Icons.Rounded.Close,
                                        contentDescription = "Hapus filter baca",
                                        modifier = Modifier.size(14.dp)
                                    )
                                },
                                onClick = { viewModel.setReadStatusFilter(ReadStatusFilter.ALL) },
                                modifier = Modifier.testTag("active_read_status_chip")
                            )
                        }
                    }

                    item(key = "quick_all") {
                        TonalFilterChip(
                            label = "Semua",
                            selected = isAllSelected,
                            onClick = {
                                viewModel.selectSource(null)
                                viewModel.setReadStatusFilter(ReadStatusFilter.ALL)
                                viewModel.setFilter(LibraryFilter.ALL)
                                viewModel.selectShelf(null)
                            },
                            modifier = Modifier.testTag("filter_chip_all")
                        )
                    }

                    item(key = "quick_favorite") {
                        val favSelected = state.selectedShelf == null && state.filter == LibraryFilter.FAVORITE
                        TonalFilterChip(
                            label = "Favorit",
                            selected = favSelected,
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Rounded.Favorite,
                                    contentDescription = null,
                                    tint = if (favSelected) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    modifier = Modifier.size(15.dp)
                                )
                            },
                            onClick = {
                                viewModel.setFilter(
                                    if (favSelected) LibraryFilter.ALL else LibraryFilter.FAVORITE
                                )
                            },
                            modifier = Modifier.testTag("filter_chip_favorite")
                        )
                    }

                    item(key = "quick_unread") {
                        val unreadSelected = state.readStatusFilter == ReadStatusFilter.UNREAD
                        TonalFilterChip(
                            label = if (unreadCount > 0) "Belum Dibaca ($unreadCount)" else "Belum Dibaca",
                            selected = unreadSelected,
                            onClick = {
                                viewModel.setReadStatusFilter(
                                    if (unreadSelected) ReadStatusFilter.ALL else ReadStatusFilter.UNREAD
                                )
                            },
                            modifier = Modifier.testTag("read_status_chip_unread")
                        )
                    }

                    items(state.customShelves, key = { "shelf_$it" }) { shelf ->
                        val selected = state.selectedShelf == shelf
                        val count = state.itemCountByShelf[shelf] ?: 0
                        TonalFilterChip(
                            label = if (count > 0) "$shelf ($count)" else shelf,
                            selected = selected,
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Rounded.FolderOpen,
                                    contentDescription = null,
                                    modifier = Modifier.size(15.dp)
                                )
                            },
                            onClick = { viewModel.selectShelf(if (selected) null else shelf) },
                            modifier = Modifier.testTag("shelf_chip_$shelf")
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(6.dp))
        }
    }

    val toggleSelection: (String) -> Unit = { id ->
        selectedIds = if (id in selectedIds) selectedIds - id else selectedIds + id
    }

    if (state.isGridView) {
        LazyVerticalGrid(
            columns = GridCells.Adaptive(minSize = 152.dp),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 28.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            modifier = modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
        ) {
            item(span = { GridItemSpan(maxLineSpan) }) { headerContent() }

            if (state.mangaList.isEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    EmptyStatePanel(
                        icon = Icons.Rounded.AutoStories,
                        title = stringResource(R.string.empty_library_title),
                        description = stringResource(R.string.empty_library_desc),
                        action = {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Button(
                                    onClick = onOpenBrowser,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .height(48.dp)
                                        .testTag("empty_open_browser_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Public,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text("Buka Jelajah Web")
                                }
                                TextButton(
                                    onClick = onOpenSettingsImport,
                                    modifier = Modifier
                                        .height(48.dp)
                                        .testTag("empty_import_button")
                                ) {
                                    Text(stringResource(R.string.import_saf_library))
                                }
                            }
                        }
                    )
                }
            } else {
                items(
                    items = state.mangaList,
                    key = { it.mangaId },
                    contentType = { "manga_grid_card" }
                ) { manga ->
                    val isSelected = manga.mangaId in selectedIds
                    val blurrable = isNsfwBlurrable(manga)
                    val isBlurred = shouldBlurManga(manga)
                    MangaGridCard(
                        manga = manga,
                        isSelected = isSelected,
                        isBlurred = isBlurred,
                        canToggleBlur = blurrable && !selectionMode,
                        onToggleBlur = { toggleCoverBlur(manga.mangaId) },
                        onClick = {
                            if (selectionMode) {
                                toggleSelection(manga.mangaId)
                            } else {
                                onOpenSeries(manga.mangaId)
                            }
                        },
                        onLongClick = { toggleSelection(manga.mangaId) },
                        onToggleFavorite = { viewModel.toggleFavorite(manga) }
                    )
                }
            }
        }
    } else {
        LazyColumn(
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
        ) {
            item(key = "header", contentType = "header") { headerContent() }
            if (state.mangaList.isEmpty()) {
                item(key = "empty", contentType = "empty") {
                    EmptyStatePanel(
                        icon = Icons.Rounded.AutoStories,
                        title = stringResource(R.string.empty_library_title),
                        description = stringResource(R.string.empty_library_desc),
                        action = {
                            Button(
                                onClick = onOpenBrowser,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("empty_list_open_browser_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Public,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Buka Jelajah Web")
                            }
                        }
                    )
                }
            } else {
                items(
                    items = state.mangaList,
                    key = { it.mangaId },
                    contentType = { "manga_list_row" }
                ) { manga ->
                    val isSelected = manga.mangaId in selectedIds
                    val blurrable = isNsfwBlurrable(manga)
                    val isBlurred = shouldBlurManga(manga)
                    MangaListRow(
                        manga = manga,
                        isSelected = isSelected,
                        isBlurred = isBlurred,
                        canToggleBlur = blurrable && !selectionMode,
                        onToggleBlur = { toggleCoverBlur(manga.mangaId) },
                        onClick = {
                            if (selectionMode) {
                                toggleSelection(manga.mangaId)
                            } else {
                                onOpenSeries(manga.mangaId)
                            }
                        },
                        onLongClick = { toggleSelection(manga.mangaId) },
                        onToggleFavorite = { viewModel.toggleFavorite(manga) }
                    )
                }
            }
        }
    }
}

@Composable
private fun ContinueReadingCard(
    history: ReadingHistoryEntity,
    isBlurred: Boolean = false,
    canToggleBlur: Boolean = false,
    onToggleBlur: () -> Unit = {},
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(
                width = 0.75.dp,
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
                shape = RoundedCornerShape(16.dp)
            )
            .testTag("continue_reading_card")
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.horizontalGradient(
                        listOf(
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.12f),
                            Color.Transparent
                        )
                    )
                )
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                MangaCoverImage(
                    localPath = history.mangaCoverPath,
                    remoteUrl = history.mangaCoverPath,
                    contentDescription = history.mangaTitle,
                    cornerRadius = 10.dp,
                    isBlurred = isBlurred,
                    showBlurHint = false,
                    showReblurHint = canToggleBlur && !isBlurred,
                    modifier = Modifier
                        .width(56.dp)
                        .height(78.dp)
                        .then(if (canToggleBlur) Modifier.clickable(onClick = onToggleBlur) else Modifier)
                )
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.continue_reading).uppercase(),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = history.mangaTitle,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "Chapter ${Formatters.formatChapterNumber(history.chapterNumber)} • Hal ${history.currentPage}/${history.totalPages}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    LinearProgressIndicator(
                        progress = { history.readPercent.coerceIn(0f, 1f) },
                        color = MaterialTheme.colorScheme.primary,
                        trackColor = MaterialTheme.colorScheme.outline,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(4.dp)
                            .clip(CircleShape)
                    )
                }
                Spacer(modifier = Modifier.width(10.dp))
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                        contentDescription = "Lanjut membaca",
                        tint = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MangaGridCard(
    manga: MangaEntity,
    isSelected: Boolean,
    isBlurred: Boolean,
    canToggleBlur: Boolean,
    onToggleBlur: () -> Unit,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onToggleFavorite: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .border(
                width = if (isSelected) 2.dp else 0.dp,
                color = if (isSelected) MaterialTheme.colorScheme.primary else Color.Transparent,
                shape = RoundedCornerShape(14.dp)
            )
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick
            )
            .testTag("manga_card_${manga.mangaId}")
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(0.70f)
                .clip(RoundedCornerShape(14.dp))
                .then(
                    if (!isSelected) {
                        Modifier.border(
                            width = 0.5.dp,
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f),
                            shape = RoundedCornerShape(14.dp)
                        )
                    } else {
                        Modifier
                    }
                )
                .then(
                    if (canToggleBlur) {
                        Modifier
                            .combinedClickable(
                                onClick = onToggleBlur,
                                onLongClick = onLongClick
                            )
                            .testTag("manga_cover_blur_toggle_${manga.mangaId}")
                    } else {
                        Modifier
                    }
                )
        ) {
            MangaCoverImage(
                localPath = manga.localCoverPath,
                remoteUrl = manga.coverPortraitUrl.ifBlank { manga.coverImageUrl },
                contentDescription = manga.title,
                cornerRadius = 14.dp,
                isBlurred = isBlurred,
                showBlurHint = true,
                showReblurHint = canToggleBlur && !isBlurred,
                modifier = Modifier.fillMaxSize()
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            0.60f to Color.Transparent,
                            1f to Color.Black.copy(alpha = 0.78f)
                        )
                    )
            )
            val sourceBadge = MangaSource.shortBadge(manga.source)
            if (isSelected) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.28f))
                )
                Icon(
                    imageVector = Icons.Rounded.CheckCircle,
                    contentDescription = "Dipilih",
                    tint = Color.White,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(8.dp)
                        .size(24.dp)
                )
            } else {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(6.dp)
                ) {
                    if (sourceBadge != null) {
                        StatusPill(
                            label = sourceBadge,
                            containerColor = com.example.ui.components.sourceBadgeSolidColor(manga.source).copy(alpha = 0.90f),
                            contentColor = Color.White
                        )
                    }
                    if (manga.unreadNewChapters > 0) {
                        StatusPill(
                            label = "${manga.unreadNewChapters} Baru",
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = Color.White
                        )
                    }
                }
            }
            // Top-right always-visible Favorite toggle with full 48dp accessible touch target
            if (!isSelected) {
                IconButton(
                    onClick = onToggleFavorite,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .testTag("favorite_toggle_${manga.mangaId}")
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(30.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.58f))
                    ) {
                        Icon(
                            imageVector = if (manga.isFavorite) {
                                Icons.Rounded.Favorite
                            } else {
                                Icons.Outlined.FavoriteBorder
                            },
                            contentDescription = if (manga.isFavorite) {
                                "Hapus dari favorit"
                            } else {
                                "Tambah ke favorit"
                            },
                            tint = if (manga.isFavorite) Color(0xFFF43F5E) else Color.White.copy(alpha = 0.9f),
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }
            // Bottom downloaded & shelf indicator (left) + ON/END status pill (right)
            Row(
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(8.dp)
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    if (manga.shelf.isNotBlank()) {
                        Text(
                            text = manga.shelf,
                            style = MaterialTheme.typography.labelSmall,
                            color = Color(0xFF93C5FD),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Rounded.DownloadDone,
                            contentDescription = null,
                            tint = if (manga.downloadedChapters > 0) Color(0xFF34D399) else Color.White.copy(alpha = 0.6f),
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "${manga.downloadedChapters}/${manga.totalChapters} Ch",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White,
                            maxLines = 1
                        )
                    }
                }
                StatusPill(
                    label = if (manga.status == 1) "ON" else "END",
                    containerColor = Color.Black.copy(alpha = 0.65f),
                    contentColor = if (manga.status == 1) Color(0xFF6EE7B7) else Color(0xFFFCD34D)
                )
            }
        }
        Box(
            contentAlignment = Alignment.TopStart,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clickable(onClick = onClick)
                .padding(start = 2.dp, end = 2.dp, top = 8.dp, bottom = 4.dp)
        ) {
            Text(
                text = manga.title,
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                color = MaterialTheme.colorScheme.onBackground
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MangaListRow(
    manga: MangaEntity,
    isSelected: Boolean,
    isBlurred: Boolean,
    canToggleBlur: Boolean,
    onToggleBlur: () -> Unit,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onToggleFavorite: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        color = if (isSelected) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow
        },
        shape = RoundedCornerShape(14.dp),
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .border(
                width = if (isSelected) 1.5.dp else 0.5.dp,
                color = if (isSelected) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f)
                },
                shape = RoundedCornerShape(14.dp)
            )
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick
            )
            .testTag("manga_row_${manga.mangaId}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (isSelected) {
                Icon(
                    imageVector = Icons.Rounded.CheckCircle,
                    contentDescription = "Dipilih",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .padding(end = 8.dp)
                        .size(22.dp)
                )
            }
            MangaCoverImage(
                localPath = manga.localCoverPath,
                remoteUrl = manga.coverPortraitUrl.ifBlank { manga.coverImageUrl },
                contentDescription = manga.title,
                cornerRadius = 10.dp,
                isBlurred = isBlurred,
                showBlurHint = false,
                showReblurHint = canToggleBlur && !isBlurred,
                modifier = Modifier
                    .width(58.dp)
                    .height(82.dp)
                    .then(
                        if (canToggleBlur) {
                            Modifier
                                .combinedClickable(
                                    onClick = onToggleBlur,
                                    onLongClick = onLongClick
                                )
                                .testTag("manga_list_cover_blur_toggle_${manga.mangaId}")
                        } else {
                            Modifier
                        }
                    )
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = manga.title,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val sourceBadge = MangaSource.shortBadge(manga.source)
                    if (sourceBadge != null) {
                        StatusPill(
                            label = sourceBadge,
                            containerColor = com.example.ui.components.sourceBadgeSolidColor(manga.source).copy(alpha = 0.90f),
                            contentColor = Color.White
                        )
                    }
                    StatusPill(
                        label = if (manga.status == 1) "Ongoing" else "Selesai",
                        containerColor = if (manga.status == 1) {
                            MaterialTheme.colorScheme.secondaryContainer
                        } else {
                            MaterialTheme.colorScheme.tertiaryContainer
                        },
                        contentColor = if (manga.status == 1) {
                            MaterialTheme.colorScheme.onSecondaryContainer
                        } else {
                            MaterialTheme.colorScheme.onTertiaryContainer
                        }
                    )
                    if (manga.shelf.isNotBlank()) {
                        StatusPill(
                            label = manga.shelf,
                            containerColor = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.primary
                        )
                    }
                    Text(
                        text = "${manga.downloadedChapters}/${manga.totalChapters} ch",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (manga.storageBytes > 0L) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = Formatters.formatBytes(manga.storageBytes),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                    )
                }
            }
            IconButton(onClick = onToggleFavorite) {
                Icon(
                    imageVector = Icons.Rounded.Favorite,
                    contentDescription = if (manga.isFavorite) "Hapus dari favorit" else "Tambah ke favorit",
                    tint = if (manga.isFavorite) Color(0xFFF43F5E) else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f),
                    modifier = Modifier.size(20.dp)
                )
            }
            if (manga.unreadNewChapters > 0) {
                StatusPill(
                    label = "${manga.unreadNewChapters}",
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = Color.White
                )
            }
        }
    }
}

private fun sourceDisplayName(source: String): String = when (source) {
    MangaSource.SHINIGAMI -> "Shinigami"
    MangaSource.KOMIKU -> "Komiku"
    MangaSource.VORATOON -> "Voratoon"
    MangaSource.NHENTAI -> "nhentai"
    MangaSource.DOUJINDESU -> "DoujinDesu"
    else -> source
}

@Composable
private fun TonalFilterChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    leadingIcon: (@Composable () -> Unit)? = null,
    trailingIcon: (@Composable () -> Unit)? = null
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(999.dp))
            .clickable(onClick = onClick)
    ) {
        Surface(
            shape = RoundedCornerShape(999.dp),
            color = if (selected) {
                MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
            } else {
                MaterialTheme.colorScheme.surfaceContainerLow
            },
            contentColor = if (selected) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
            modifier = Modifier.then(
                if (selected) {
                    Modifier.border(
                        width = 0.75.dp,
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.45f),
                        shape = RoundedCornerShape(999.dp)
                    )
                } else {
                    Modifier
                }
            )
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
            ) {
                leadingIcon?.invoke()
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
                    ),
                    maxLines = 1,
                    softWrap = false
                )
                trailingIcon?.invoke()
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun LibraryFilterBottomSheet(
    selectedSource: String?,
    sourceCounts: Map<String, Int>,
    totalCatalogCount: Int,
    readStatusFilter: ReadStatusFilter,
    readStatusCounts: Map<ReadStatusFilter, Int>,
    libraryFilter: LibraryFilter,
    selectedShelf: String?,
    customShelves: List<String>,
    itemCountByShelf: Map<String, Int>,
    sort: LibrarySort,
    onSelectSource: (String?) -> Unit,
    onSelectReadStatus: (ReadStatusFilter) -> Unit,
    onSelectLibraryFilter: (LibraryFilter) -> Unit,
    onSelectShelf: (String?) -> Unit,
    onSelectSort: (LibrarySort) -> Unit,
    onManageShelves: () -> Unit,
    onResetAll: () -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val hasActiveFilter = selectedSource != null ||
        readStatusFilter != ReadStatusFilter.ALL ||
        libraryFilter != LibraryFilter.ALL ||
        selectedShelf != null ||
        sort != LibrarySort.LAST_READ

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.testTag("library_filter_sheet")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Filter & Urutkan",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurface
                )
                if (hasActiveFilter) {
                    TextButton(
                        onClick = onResetAll,
                        modifier = Modifier.testTag("reset_all_filters_button")
                    ) {
                        Text("Reset")
                    }
                }
            }

            // Sort section
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Urutkan",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    LibrarySort.entries.forEach { option ->
                        val selected = sort == option
                        TonalFilterChip(
                            label = option.label,
                            selected = selected,
                            leadingIcon = if (selected) {
                                {
                                    Icon(
                                        imageVector = Icons.Rounded.Check,
                                        contentDescription = null,
                                        modifier = Modifier.size(15.dp)
                                    )
                                }
                            } else null,
                            onClick = { onSelectSort(option) }
                        )
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))

            // Source section (shown when >=2 sources or a source filter is active)
            if (sourceCounts.size >= 2 || selectedSource != null) {
                val sourceOptions = listOf(
                    null to "Semua ($totalCatalogCount)",
                    MangaSource.SHINIGAMI to "Shinigami (${sourceCounts[MangaSource.SHINIGAMI] ?: 0})",
                    MangaSource.KOMIKU to "Komiku (${sourceCounts[MangaSource.KOMIKU] ?: 0})",
                    MangaSource.VORATOON to "Voratoon (${sourceCounts[MangaSource.VORATOON] ?: 0})",
                    MangaSource.NHENTAI to "nhentai (${sourceCounts[MangaSource.NHENTAI] ?: 0})",
                    MangaSource.DOUJINDESU to "DoujinDesu (${sourceCounts[MangaSource.DOUJINDESU] ?: 0})"
                ).filter { (src, _) ->
                    src == null || (sourceCounts[src] ?: 0) > 0 || selectedSource == src
                }
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Sumber",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        sourceOptions.forEach { (src, label) ->
                            TonalFilterChip(
                                label = label,
                                selected = selectedSource == src,
                                onClick = { onSelectSource(src) },
                                modifier = Modifier.testTag("source_chip_${src ?: "all"}")
                            )
                        }
                    }
                }
            }

            // Read status section
            if (totalCatalogCount > 0) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Status Baca",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        ReadStatusFilter.entries.forEach { status ->
                            val count = if (status == ReadStatusFilter.ALL) {
                                totalCatalogCount
                            } else {
                                readStatusCounts[status] ?: 0
                            }
                            TonalFilterChip(
                                label = "${status.label} ($count)",
                                selected = readStatusFilter == status,
                                onClick = { onSelectReadStatus(status) }
                            )
                        }
                    }
                }
            }

            // Release / favorite filter section
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Kategori & Rilis",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    LibraryFilter.entries.forEach { filter ->
                        val selected = selectedShelf == null && libraryFilter == filter
                        TonalFilterChip(
                            label = filter.label,
                            selected = selected,
                            onClick = { onSelectLibraryFilter(filter) }
                        )
                    }
                }
            }

            // Custom shelves section
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Rak Kustom",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    TextButton(onClick = onManageShelves) {
                        Text(if (customShelves.isEmpty()) "+ Buat Rak" else "Kelola Rak")
                    }
                }
                if (customShelves.isNotEmpty()) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        customShelves.forEach { shelf ->
                            val count = itemCountByShelf[shelf] ?: 0
                            val selected = selectedShelf == shelf
                            TonalFilterChip(
                                label = if (count > 0) "$shelf ($count)" else shelf,
                                selected = selected,
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Rounded.FolderOpen,
                                        contentDescription = null,
                                        modifier = Modifier.size(15.dp)
                                    )
                                },
                                onClick = { onSelectShelf(if (selected) null else shelf) }
                            )
                        }
                    }
                }
            }

            Button(
                onClick = onDismiss,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
            ) {
                Text("Terapkan")
            }
        }
    }
}

