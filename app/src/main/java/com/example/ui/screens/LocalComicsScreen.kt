package com.example.ui.screens

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.automirrored.rounded.ViewList
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DoneAll
import androidx.compose.material.icons.rounded.DriveFileMove
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.local.LocalComicEntity
import com.example.ui.components.AssignShelfDialog
import com.example.ui.components.EmptyStatePanel
import com.example.ui.components.ManageShelvesDialog
import com.example.ui.components.MangaCoverImage
import com.example.ui.components.SelectionActionBar
import com.example.ui.components.StatusPill
import com.example.ui.viewmodel.LocalComicFilter
import com.example.ui.viewmodel.LocalComicSort
import com.example.ui.viewmodel.LocalComicsViewModel
import com.example.util.Formatters

@Composable
fun LocalComicsScreen(
    viewModel: LocalComicsViewModel,
    onOpenComic: (comicId: String) -> Unit,
    modifier: Modifier = Modifier
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var showSortMenu by remember { mutableStateOf(false) }
    var pendingDelete by remember { mutableStateOf<LocalComicEntity?>(null) }
    var selectedIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var showManageShelves by remember { mutableStateOf(false) }
    var showAssignShelf by remember { mutableStateOf(false) }
    var assignTargetIds by remember { mutableStateOf<List<String>>(emptyList()) }
    var showBulkDeleteConfirm by remember { mutableStateOf(false) }
    val selectionMode = selectedIds.isNotEmpty()

    BackHandler(enabled = selectionMode) {
        selectedIds = emptySet()
    }

    val pickZipFilesLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) {
            viewModel.importZipFiles(uris)
        }
    }

    val pickFolderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { treeUri ->
        if (treeUri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    treeUri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                )
            }.onFailure {
                runCatching {
                    context.contentResolver.takePersistableUriPermission(
                        treeUri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION
                    )
                }
            }
            viewModel.scanAndSaveFolder(treeUri)
        }
    }

    val launchZipPicker = {
        pickZipFilesLauncher.launch(
            arrayOf(
                "application/zip",
                "application/x-zip-compressed",
                "application/x-cbz",
                "application/vnd.comicbook+zip",
                "application/octet-stream"
            )
        )
    }

    if (showManageShelves) {
        ManageShelvesDialog(
            title = "Kelola Rak Komik Lokal",
            shelves = state.customShelves,
            itemCountByShelf = state.itemCountByShelf,
            onAddShelf = viewModel::addShelf,
            onDeleteShelfKeepItems = viewModel::deleteShelfKeepItems,
            onDeleteShelfWithItems = viewModel::deleteShelfWithItems,
            onDismiss = { showManageShelves = false }
        )
    }

    if (showAssignShelf && assignTargetIds.isNotEmpty()) {
        val commonShelf = state.comics
            .filter { it.comicId in assignTargetIds }
            .map { it.shelf }
            .distinct()
            .singleOrNull()
        AssignShelfDialog(
            title = "Atur Rak (${assignTargetIds.size} Komik)",
            currentShelf = commonShelf,
            shelves = state.customShelves,
            onSelectShelf = { shelf ->
                viewModel.assignShelf(assignTargetIds, shelf)
                assignTargetIds = emptyList()
                selectedIds = emptySet()
                showAssignShelf = false
            },
            onCreateAndAssign = { newShelf ->
                viewModel.assignShelf(assignTargetIds, newShelf)
                assignTargetIds = emptyList()
                selectedIds = emptySet()
                showAssignShelf = false
            },
            onDismiss = {
                assignTargetIds = emptyList()
                showAssignShelf = false
            }
        )
    }

    if (showBulkDeleteConfirm && selectedIds.isNotEmpty()) {
        val targets = state.comics.filter { it.comicId in selectedIds }
        AlertDialog(
            onDismissRequest = { showBulkDeleteConfirm = false },
            title = { Text("Hapus ${targets.size} Komik Lokal?") },
            text = {
                Text("Salinan komik lokal di dalam aplikasi akan dihapus untuk menghemat memori.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.deleteComicsBatch(targets)
                        selectedIds = emptySet()
                        showBulkDeleteConfirm = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier.testTag("confirm_bulk_delete_local")
                ) {
                    Text("Hapus")
                }
            },
            dismissButton = {
                TextButton(onClick = { showBulkDeleteConfirm = false }) { Text("Batal") }
            }
        )
    }

    pendingDelete?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("Hapus dari Katalog Lokal?") },
            text = {
                Text("Salinan di dalam aplikasi untuk \"${target.title}\" akan dihapus.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.deleteComic(target)
                        pendingDelete = null
                    },
                    modifier = Modifier.testTag("confirm_delete_local_comic")
                ) {
                    Text("Hapus")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) {
                    Text("Batal")
                }
            }
        )
    }

    val headerContent: @Composable () -> Unit = {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
        ) {
            Spacer(modifier = Modifier.height(10.dp))

            // Distinct Local ZIP Catalog Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.size(36.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.FolderZip,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
                Spacer(modifier = Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Komik Lokal",
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Text(
                        text = if (state.totalCount > 0) {
                            "${state.totalCount} arsip ZIP • ${Formatters.formatBytes(state.totalStorageBytes)}"
                        } else {
                            "Arsip ZIP / CBZ • Terpisah dari Shinigami"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(
                    onClick = { viewModel.toggleGridView() },
                    modifier = Modifier.testTag("local_toggle_grid_button")
                ) {
                    Icon(
                        imageVector = if (state.isGridView) {
                            Icons.AutoMirrored.Rounded.ViewList
                        } else {
                            Icons.Rounded.GridView
                        },
                        contentDescription = "Ganti tampilan grid atau daftar",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Box {
                    IconButton(
                        onClick = { showSortMenu = true },
                        modifier = Modifier.testTag("local_sort_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.Sort,
                            contentDescription = "Urutkan komik lokal",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    DropdownMenu(
                        expanded = showSortMenu,
                        onDismissRequest = { showSortMenu = false }
                    ) {
                        LocalComicSort.entries.forEach { option ->
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = option.label,
                                        color = if (option == state.sort) {
                                            MaterialTheme.colorScheme.secondary
                                        } else {
                                            MaterialTheme.colorScheme.onSurface
                                        }
                                    )
                                },
                                onClick = {
                                    viewModel.setSort(option)
                                    showSortMenu = false
                                }
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            // Import Card (Zero-permission SAF file & folder picker)
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainer,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(
                        width = 1.dp,
                        color = MaterialTheme.colorScheme.secondary.copy(alpha = 0.28f),
                        shape = RoundedCornerShape(16.dp)
                    )
            ) {
                Column(modifier = Modifier.padding(if (state.totalCount > 0 && !state.isImporting && state.feedbackMessage == null) 10.dp else 14.dp)) {
                    if (state.totalCount == 0 || state.isImporting || state.feedbackMessage != null) {
                        Text(
                            text = "Muat Komik ZIP dari Download",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Format: namakomik.zip berisi gambar berurutan (001.webp = cover, 002.webp, dst). Katalog ini terpisah dari Shinigami.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = launchZipPicker,
                            enabled = !state.isImporting,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("pick_zip_files_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.UploadFile,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "Pilih ZIP",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        if (state.savedFolderUri.isNotBlank()) {
                            OutlinedButton(
                                onClick = { viewModel.rescanSavedFolder() },
                                enabled = !state.isImporting,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("rescan_local_folder_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Refresh,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "Pindai Ulang",
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            IconButton(
                                onClick = { pickFolderLauncher.launch(null) },
                                enabled = !state.isImporting,
                                modifier = Modifier.testTag("change_local_folder_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.CreateNewFolder,
                                    contentDescription = "Ganti folder ZIP",
                                    tint = MaterialTheme.colorScheme.secondary
                                )
                            }
                        } else {
                            OutlinedButton(
                                onClick = { pickFolderLauncher.launch(null) },
                                enabled = !state.isImporting,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("pick_local_folder_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.CreateNewFolder,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "Pilih Folder",
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Auto-hapus ZIP asli setelah diimpor",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "Hemat ruang setelah gambar tersimpan aman di aplikasi",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = state.autoDeleteSourceZip,
                            onCheckedChange = viewModel::setAutoDeleteSourceZip,
                            modifier = Modifier.testTag("local_auto_delete_zip_switch")
                        )
                    }

                    AnimatedVisibility(visible = state.isImporting) {
                        Column(modifier = Modifier.padding(top = 12.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = state.importLabel.ifBlank { "Memproses…" },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.secondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "${(state.importProgress * 100).toInt()}%",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.secondary
                                )
                            }
                            Spacer(modifier = Modifier.height(6.dp))
                            LinearProgressIndicator(
                                progress = { state.importProgress.coerceIn(0f, 1f) },
                                color = MaterialTheme.colorScheme.secondary,
                                trackColor = MaterialTheme.colorScheme.outlineVariant,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(5.dp)
                                    .clip(CircleShape)
                            )
                        }
                    }

                    AnimatedVisibility(visible = state.feedbackMessage != null && !state.isImporting) {
                        state.feedbackMessage?.let { msg ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = msg,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.weight(1f)
                                )
                                IconButton(onClick = { viewModel.clearFeedback() }) {
                                    Icon(
                                        imageVector = Icons.Rounded.Close,
                                        contentDescription = "Tutup pesan",
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Continue Reading Hero Card (Local ZIP only)
            state.latestRead?.let { latest ->
                Spacer(modifier = Modifier.height(14.dp))
                ContinueLocalComicCard(
                    comic = latest,
                    fastCoverPath = state.fastCoverPaths[latest.comicId] ?: latest.coverPath,
                    onClick = {
                        viewModel.prewarmComicForReading(context, latest)
                        onOpenComic(latest.comicId)
                    }
                )
            }

            Spacer(modifier = Modifier.height(14.dp))

            // Search bar
            OutlinedTextField(
                value = state.searchQuery,
                onValueChange = viewModel::setSearch,
                placeholder = {
                    Text(
                        text = "Cari judul atau nama file .zip…",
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
                    focusedBorderColor = MaterialTheme.colorScheme.secondary,
                    unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
                    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainer
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("local_search_input")
            )

            Spacer(modifier = Modifier.height(10.dp))

            // Selection mode bar
            AnimatedVisibility(visible = selectionMode) {
                SelectionActionBar(
                    selectedCount = selectedIds.size,
                    totalCount = state.comics.size,
                    accentColor = MaterialTheme.colorScheme.secondary,
                    onSelectAll = {
                        selectedIds = if (selectedIds.size == state.comics.size) {
                            emptySet()
                        } else {
                            state.comics.map { it.comicId }.toSet()
                        }
                    },
                    onAssignShelf = {
                        assignTargetIds = selectedIds.toList()
                        showAssignShelf = true
                    },
                    onDeleteSelected = { showBulkDeleteConfirm = true },
                    onCancel = { selectedIds = emptySet() },
                    modifier = Modifier.padding(top = 8.dp)
                )
            }

            // Filter & Custom Shelf Chips
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = if (selectionMode) 8.dp else 0.dp)
            ) {
                items(LocalComicFilter.entries) { filter ->
                    val selected = state.selectedShelf == null && filter == state.filter
                    FilterChip(
                        selected = selected,
                        onClick = { viewModel.setFilter(filter) },
                        leadingIcon = if (filter == LocalComicFilter.FAVORITE) {
                            {
                                Icon(
                                    imageVector = Icons.Rounded.Favorite,
                                    contentDescription = null,
                                    tint = if (selected) MaterialTheme.colorScheme.secondary else Color(0xFFF43F5E),
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        } else null,
                        label = {
                            Text(
                                text = filter.label,
                                style = MaterialTheme.typography.labelLarge
                            )
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                            selectedLabelColor = MaterialTheme.colorScheme.secondary
                        ),
                        modifier = Modifier.testTag("local_filter_${filter.name.lowercase()}")
                    )
                }
                items(state.customShelves, key = { "local_shelf_$it" }) { shelf ->
                    val selected = state.selectedShelf == shelf
                    val count = state.itemCountByShelf[shelf] ?: 0
                    FilterChip(
                        selected = selected,
                        onClick = { viewModel.selectShelf(if (selected) null else shelf) },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.FolderOpen,
                                contentDescription = null,
                                modifier = Modifier.size(15.dp)
                            )
                        },
                        label = {
                            Text(
                                text = if (count > 0) "$shelf ($count)" else shelf,
                                style = MaterialTheme.typography.labelLarge,
                                maxLines = 1
                            )
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                            selectedLabelColor = MaterialTheme.colorScheme.secondary
                        ),
                        modifier = Modifier.testTag("local_shelf_chip_$shelf")
                    )
                }
                item(key = "manage_local_shelves_chip") {
                    FilterChip(
                        selected = false,
                        onClick = { showManageShelves = true },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.CreateNewFolder,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                        },
                        label = {
                            Text(
                                text = if (state.customShelves.isEmpty()) "+ Rak" else "Kelola Rak",
                                style = MaterialTheme.typography.labelLarge
                            )
                        },
                        modifier = Modifier.testTag("manage_local_shelves_chip")
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))
        }
    }

    val toggleSelection: (String) -> Unit = { id ->
        selectedIds = if (id in selectedIds) selectedIds - id else selectedIds + id
    }

    if (state.isGridView) {
        LazyVerticalGrid(
            columns = GridCells.Adaptive(minSize = 152.dp),
            contentPadding = PaddingValues(bottom = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            modifier = modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
        ) {
            item(span = { GridItemSpan(maxLineSpan) }) { headerContent() }

            if (state.comics.isEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    EmptyStatePanel(
                        icon = Icons.Rounded.FolderZip,
                        title = "Belum ada komik ZIP lokal",
                        description = "Pilih file namakomik.zip dari folder Download atau pilih foldernya untuk dipindai otomatis. Gambar 001.webp otomatis jadi cover.",
                        action = {
                            Button(
                                onClick = launchZipPicker,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("empty_pick_zip_button")
                            ) {
                                Text("Pilih File ZIP")
                            }
                        }
                    )
                }
            } else {
                items(
                    items = state.comics,
                    key = { it.comicId },
                    contentType = { "local_comic_grid_card" }
                ) { comic ->
                    val isSelected = comic.comicId in selectedIds
                    LocalComicGridCard(
                        comic = comic,
                        fastCoverPath = state.fastCoverPaths[comic.comicId] ?: comic.coverPath,
                        isSelected = isSelected,
                        onClick = {
                            if (selectionMode) {
                                toggleSelection(comic.comicId)
                            } else {
                                viewModel.prewarmComicForReading(context, comic)
                                onOpenComic(comic.comicId)
                            }
                        },
                        onLongClick = { toggleSelection(comic.comicId) },
                        onToggleFavorite = { viewModel.toggleFavorite(comic) },
                        onAssignShelf = {
                            assignTargetIds = listOf(comic.comicId)
                            showAssignShelf = true
                        },
                        onToggleRead = { viewModel.toggleRead(comic) },
                        onRequestDelete = { pendingDelete = comic },
                        modifier = Modifier.padding(horizontal = 4.dp)
                    )
                }
            }
        }
    } else {
        LazyColumn(
            contentPadding = PaddingValues(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
        ) {
            item(key = "header", contentType = "header") { headerContent() }

            if (state.comics.isEmpty()) {
                item(key = "empty", contentType = "empty") {
                    EmptyStatePanel(
                        icon = Icons.Rounded.FolderZip,
                        title = "Belum ada komik ZIP lokal",
                        description = "Pilih file namakomik.zip dari folder Download atau pilih foldernya untuk dipindai otomatis.",
                        action = {
                            Button(
                                onClick = launchZipPicker,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.height(48.dp)
                            ) {
                                Text("Pilih File ZIP")
                            }
                        }
                    )
                }
            } else {
                items(
                    items = state.comics,
                    key = { it.comicId },
                    contentType = { "local_comic_row" }
                ) { comic ->
                    val isSelected = comic.comicId in selectedIds
                    LocalComicListRow(
                        comic = comic,
                        fastCoverPath = state.fastCoverPaths[comic.comicId] ?: comic.coverPath,
                        isSelected = isSelected,
                        onClick = {
                            if (selectionMode) {
                                toggleSelection(comic.comicId)
                            } else {
                                viewModel.prewarmComicForReading(context, comic)
                                onOpenComic(comic.comicId)
                            }
                        },
                        onLongClick = { toggleSelection(comic.comicId) },
                        onToggleFavorite = { viewModel.toggleFavorite(comic) },
                        onAssignShelf = {
                            assignTargetIds = listOf(comic.comicId)
                            showAssignShelf = true
                        },
                        onToggleRead = { viewModel.toggleRead(comic) },
                        onRequestDelete = { pendingDelete = comic },
                        modifier = Modifier.padding(horizontal = 16.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun ContinueLocalComicCard(
    comic: LocalComicEntity,
    fastCoverPath: String,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(
                width = 1.dp,
                color = MaterialTheme.colorScheme.secondary.copy(alpha = 0.35f),
                shape = RoundedCornerShape(16.dp)
            )
            .testTag("continue_local_comic_card")
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.horizontalGradient(
                        listOf(
                            MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f),
                            MaterialTheme.colorScheme.surfaceContainer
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
                    localPath = fastCoverPath,
                    remoteUrl = "",
                    contentDescription = comic.title,
                    cornerRadius = 10.dp,
                    modifier = Modifier
                        .width(56.dp)
                        .height(78.dp)
                )
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "LANJUT BACA ZIP",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.secondary
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = comic.title,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "Hal ${(comic.lastReadPage + 1).coerceAtMost(comic.totalPages.coerceAtLeast(1))}/${comic.totalPages} • ${(comic.lastReadPercent * 100).toInt()}%",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    LinearProgressIndicator(
                        progress = { comic.lastReadPercent.coerceIn(0f, 1f) },
                        color = MaterialTheme.colorScheme.secondary,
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
                        .background(MaterialTheme.colorScheme.secondary),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                        contentDescription = "Lanjut membaca komik lokal",
                        tint = MaterialTheme.colorScheme.onSecondary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun LocalComicGridCard(
    comic: LocalComicEntity,
    fastCoverPath: String,
    isSelected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onToggleFavorite: () -> Unit,
    onAssignShelf: () -> Unit,
    onToggleRead: () -> Unit,
    onRequestDelete: () -> Unit,
    modifier: Modifier = Modifier
) {
    var menuExpanded by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .border(
                width = if (isSelected) 2.dp else 0.dp,
                color = if (isSelected) MaterialTheme.colorScheme.secondary else Color.Transparent,
                shape = RoundedCornerShape(14.dp)
            )
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick
            )
            .testTag("local_comic_card_${comic.comicId}")
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(0.70f)
                .clip(RoundedCornerShape(14.dp))
        ) {
            MangaCoverImage(
                localPath = fastCoverPath,
                remoteUrl = "",
                contentDescription = comic.title,
                cornerRadius = 14.dp,
                modifier = Modifier.fillMaxSize()
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            0.52f to Color.Transparent,
                            1f to Color.Black.copy(alpha = 0.88f)
                        )
                    )
            )
            if (isSelected) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.secondary.copy(alpha = 0.28f))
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
                StatusPill(
                    label = comic.sourceFileName.substringAfterLast('.', "ZIP").uppercase(),
                    containerColor = MaterialTheme.colorScheme.secondary.copy(alpha = 0.92f),
                    contentColor = Color.Black,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(8.dp)
                )
            }
            // Top-right favorite + overflow menu
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.align(Alignment.TopEnd)
            ) {
                if (comic.isFavorite) {
                    Icon(
                        imageVector = Icons.Rounded.Favorite,
                        contentDescription = "Favorit",
                        tint = Color(0xFFF43F5E),
                        modifier = Modifier.size(16.dp)
                    )
                }
                Box {
                    IconButton(onClick = { menuExpanded = true }) {
                        Surface(
                            color = Color.Black.copy(alpha = 0.55f),
                            shape = CircleShape
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.MoreVert,
                                contentDescription = "Opsi komik",
                                tint = Color.White,
                                modifier = Modifier
                                    .padding(4.dp)
                                    .size(16.dp)
                            )
                        }
                    }
                    DropdownMenu(
                        expanded = menuExpanded,
                        onDismissRequest = { menuExpanded = false }
                    ) {
                        DropdownMenuItem(
                            text = { Text(if (comic.isFavorite) "Hapus Favorit" else "Tambah Favorit") },
                            leadingIcon = { Icon(Icons.Rounded.Favorite, contentDescription = null) },
                            onClick = {
                                menuExpanded = false
                                onToggleFavorite()
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Atur Rak") },
                            leadingIcon = { Icon(Icons.Rounded.DriveFileMove, contentDescription = null) },
                            onClick = {
                                menuExpanded = false
                                onAssignShelf()
                            }
                        )
                        DropdownMenuItem(
                            text = { Text(if (comic.isRead) "Tandai Belum Dibaca" else "Tandai Sudah Dibaca") },
                            leadingIcon = { Icon(Icons.Rounded.DoneAll, contentDescription = null) },
                            onClick = {
                                menuExpanded = false
                                onToggleRead()
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Hapus dari Katalog") },
                            leadingIcon = { Icon(Icons.Rounded.DeleteOutline, contentDescription = null) },
                            onClick = {
                                menuExpanded = false
                                onRequestDelete()
                            }
                        )
                    }
                }
            }
            // Bottom info
            Column(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .padding(8.dp)
            ) {
                if (comic.shelf.isNotBlank()) {
                    Text(
                        text = comic.shelf,
                        style = MaterialTheme.typography.labelSmall,
                        color = Color(0xFF6EE7B7),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "${comic.totalPages} hal",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White
                    )
                    if (comic.isRead) {
                        Text(
                            text = "SELESAI",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color(0xFF6EE7B7)
                        )
                    } else if (comic.lastReadPercent > 0f) {
                        Text(
                            text = "${(comic.lastReadPercent * 100).toInt()}%",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color(0xFFFCD34D)
                        )
                    }
                }
                if (comic.lastReadPercent > 0f && !comic.isRead) {
                    Spacer(modifier = Modifier.height(4.dp))
                    LinearProgressIndicator(
                        progress = { comic.lastReadPercent.coerceIn(0f, 1f) },
                        color = MaterialTheme.colorScheme.secondary,
                        trackColor = Color.White.copy(alpha = 0.25f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(3.dp)
                            .clip(CircleShape)
                    )
                }
            }
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = comic.title,
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            color = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.padding(horizontal = 2.dp)
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun LocalComicListRow(
    comic: LocalComicEntity,
    fastCoverPath: String,
    isSelected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onToggleFavorite: () -> Unit,
    onAssignShelf: () -> Unit,
    onToggleRead: () -> Unit,
    onRequestDelete: () -> Unit,
    modifier: Modifier = Modifier
) {
    var menuExpanded by remember { mutableStateOf(false) }

    Surface(
        color = if (isSelected) {
            MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f)
        } else {
            MaterialTheme.colorScheme.surfaceContainer
        },
        shape = RoundedCornerShape(14.dp),
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .border(
                width = if (isSelected) 1.5.dp else 0.dp,
                color = if (isSelected) MaterialTheme.colorScheme.secondary else Color.Transparent,
                shape = RoundedCornerShape(14.dp)
            )
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick
            )
            .testTag("local_comic_row_${comic.comicId}")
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
                    tint = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier
                        .padding(end = 8.dp)
                        .size(22.dp)
                )
            }
            MangaCoverImage(
                localPath = fastCoverPath,
                remoteUrl = "",
                contentDescription = comic.title,
                cornerRadius = 10.dp,
                modifier = Modifier
                    .width(58.dp)
                    .height(82.dp)
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = comic.title,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(4.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    StatusPill(
                        label = comic.sourceFileName.substringAfterLast('.', "ZIP").uppercase(),
                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.secondary
                    )
                    if (comic.shelf.isNotBlank()) {
                        StatusPill(
                            label = comic.shelf,
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            contentColor = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    Text(
                        text = "${comic.totalPages} hal • ${Formatters.formatBytes(comic.extractedSizeBytes)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (comic.lastReadPercent > 0f) {
                    Spacer(modifier = Modifier.height(6.dp))
                    LinearProgressIndicator(
                        progress = { comic.lastReadPercent.coerceIn(0f, 1f) },
                        color = if (comic.isRead) Color(0xFF34D399) else MaterialTheme.colorScheme.secondary,
                        trackColor = MaterialTheme.colorScheme.outlineVariant,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(3.dp)
                            .clip(CircleShape)
                    )
                }
            }
            if (comic.isFavorite) {
                Icon(
                    imageVector = Icons.Rounded.Favorite,
                    contentDescription = "Favorit",
                    tint = Color(0xFFF43F5E),
                    modifier = Modifier.size(16.dp)
                )
            }
            Box {
                IconButton(onClick = { menuExpanded = true }) {
                    Icon(
                        imageVector = Icons.Rounded.MoreVert,
                        contentDescription = "Opsi komik",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                DropdownMenu(
                    expanded = menuExpanded,
                    onDismissRequest = { menuExpanded = false }
                ) {
                    DropdownMenuItem(
                        text = { Text(if (comic.isFavorite) "Hapus Favorit" else "Tambah Favorit") },
                        leadingIcon = { Icon(Icons.Rounded.Favorite, contentDescription = null) },
                        onClick = {
                            menuExpanded = false
                            onToggleFavorite()
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("Atur Rak") },
                        leadingIcon = { Icon(Icons.Rounded.DriveFileMove, contentDescription = null) },
                        onClick = {
                            menuExpanded = false
                            onAssignShelf()
                        }
                    )
                    DropdownMenuItem(
                        text = { Text(if (comic.isRead) "Tandai Belum Dibaca" else "Tandai Sudah Dibaca") },
                        leadingIcon = { Icon(Icons.Rounded.DoneAll, contentDescription = null) },
                        onClick = {
                            menuExpanded = false
                            onToggleRead()
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("Hapus dari Katalog") },
                        leadingIcon = { Icon(Icons.Rounded.DeleteOutline, contentDescription = null) },
                        onClick = {
                            menuExpanded = false
                            onRequestDelete()
                        }
                    )
                }
            }
        }
    }
}
