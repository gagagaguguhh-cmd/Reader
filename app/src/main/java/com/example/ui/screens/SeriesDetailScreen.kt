package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DoneAll
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Tag
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.local.ChapterEntity
import com.example.data.local.DownloadStatus
import com.example.data.local.DownloadTaskEntity
import com.example.data.remote.MangaSource
import com.example.ui.components.MangaCoverImage
import com.example.ui.components.StatusPill
import com.example.ui.components.sourceBadgeColors
import com.example.ui.viewmodel.SeriesDetailViewModel
import com.example.util.Formatters
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private enum class ChapterFilter(val label: String) {
    ALL("Semua"),
    UNREAD("Belum"),
    DOWNLOADED("Unduh")
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SeriesDetailScreen(
    viewModel: SeriesDetailViewModel,
    onBack: () -> Unit,
    onReadChapter: (mangaId: String, chapterId: String) -> Unit,
    onEnsureNotificationPermission: () -> Unit,
    modifier: Modifier = Modifier
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()

    var expandSynopsis by remember { mutableStateOf(false) }
    var showBatchPanel by remember { mutableStateOf(false) }
    var showSearchBar by remember { mutableStateOf(false) }
    var showMoreMenu by remember { mutableStateOf(false) }
    var showJumpDialog by remember { mutableStateOf(false) }
    var jumpInput by remember { mutableStateOf("") }
    var chapterFilter by remember { mutableStateOf(ChapterFilter.ALL) }
    var chapterSearch by remember { mutableStateOf("") }
    var rangeFrom by remember { mutableStateOf("") }
    var rangeTo by remember { mutableStateOf("") }
    var pendingDeleteChapter by remember { mutableStateOf<ChapterEntity?>(null) }

    // Auto-dismiss status toast so it never jumps the layout
    LaunchedEffect(state.message) {
        if (state.message != null) {
            delay(3200)
            viewModel.clearMessage()
        }
    }

    val isScrolledPastHero by remember {
        derivedStateOf {
            listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 140
        }
    }
    val topBarBgAlpha by animateFloatAsState(
        targetValue = if (isScrolledPastHero) 1f else 0f,
        label = "detailTopBarBg"
    )
    val showFloatingResume by remember {
        derivedStateOf {
            listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 280
        }
    }

    pendingDeleteChapter?.let { ch ->
        AlertDialog(
            onDismissRequest = { pendingDeleteChapter = null },
            title = { Text("Hapus Unduhan?") },
            text = {
                Text(
                    "File offline untuk Chapter ${Formatters.formatChapterNumber(ch.chapterNumber)} akan dihapus dari perangkat. Riwayat baca tetap aman."
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.deleteDownload(ch)
                        pendingDeleteChapter = null
                    },
                    modifier = Modifier.testTag("confirm_delete_chapter_button")
                ) {
                    Text("Hapus", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteChapter = null }) {
                    Text("Batal")
                }
            }
        )
    }

    val manga = state.manga
    val cleanSynopsis = remember(manga?.description) {
        Formatters.cleanSynopsis(manga?.description.orEmpty())
    }

    val filteredChapters = remember(state.chapters, chapterFilter, chapterSearch) {
        val q = chapterSearch.trim()
        state.chapters.filter { ch ->
            val matchFilter = when (chapterFilter) {
                ChapterFilter.ALL -> true
                ChapterFilter.UNREAD -> !ch.isRead
                ChapterFilter.DOWNLOADED -> ch.isDownloaded
            }
            val matchSearch = q.isEmpty() ||
                Formatters.formatChapterNumber(ch.chapterNumber).contains(q, ignoreCase = true) ||
                ch.title.contains(q, ignoreCase = true)
            matchFilter && matchSearch
        }
    }

    val unreadCount = remember(state.chapters) { state.chapters.count { !it.isRead } }
    val downloadedCount = remember(state.chapters) { state.chapters.count { it.isDownloaded } }

    val resumeChapter = remember(state.chapters, manga?.lastReadChapterId) {
        state.chapters.firstOrNull { it.chapterId == manga?.lastReadChapterId }
            ?: state.chapters.filter { !it.isRead }.minByOrNull { it.chapterNumber }
            ?: state.chapters.filter { it.isDownloaded }.minByOrNull { it.chapterNumber }
            ?: state.chapters.minByOrNull { it.chapterNumber }
    }

    // Quick Jump to Chapter Number Dialog
    if (showJumpDialog) {
        val doJump: () -> Unit = {
            val targetNum = jumpInput.trim().replace(',', '.').toDoubleOrNull()
            if (targetNum != null && state.chapters.isNotEmpty()) {
                val nearest = state.chapters.minByOrNull { kotlin.math.abs(it.chapterNumber - targetNum) }
                if (nearest != null) {
                    val idxInFiltered = filteredChapters.indexOfFirst { it.chapterId == nearest.chapterId }
                    if (idxInFiltered >= 0) {
                        scope.launch {
                            // item 0 is hero header
                            listState.animateScrollToItem(idxInFiltered + 1)
                        }
                    } else {
                        chapterFilter = ChapterFilter.ALL
                        chapterSearch = ""
                        val idxAll = state.chapters.indexOfFirst { it.chapterId == nearest.chapterId }
                        if (idxAll >= 0) {
                            scope.launch { listState.animateScrollToItem(idxAll + 1) }
                        }
                    }
                }
            }
            showJumpDialog = false
            jumpInput = ""
        }

        AlertDialog(
            onDismissRequest = { showJumpDialog = false },
            title = { Text("Lompat ke Chapter") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Masukkan nomor chapter untuk langsung menuju barisnya.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = jumpInput,
                        onValueChange = { jumpInput = it },
                        placeholder = { Text("Contoh: 45") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Decimal,
                            imeAction = ImeAction.Go
                        ),
                        keyboardActions = KeyboardActions(onGo = { doJump() }),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("jump_chapter_input")
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = doJump,
                    modifier = Modifier.testTag("jump_chapter_confirm_button")
                ) {
                    Text("Lompat")
                }
            },
            dismissButton = {
                TextButton(onClick = { showJumpDialog = false }) { Text("Batal") }
            }
        )
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        LazyColumn(
            state = listState,
            contentPadding = PaddingValues(bottom = 96.dp),
            modifier = Modifier.fillMaxSize()
        ) {
            item {
                Box(modifier = Modifier.fillMaxWidth()) {
                    // Atmospheric backdrop extending behind transparent pinned top bar
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(250.dp)
                            .background(
                                Brush.verticalGradient(
                                    listOf(
                                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.42f),
                                        MaterialTheme.colorScheme.background
                                    )
                                )
                            )
                    )

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .statusBarsPadding()
                            .padding(top = 60.dp, start = 16.dp, end = 16.dp)
                    ) {
                        if (manga != null) {
                            // Hero header
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.Top
                            ) {
                                MangaCoverImage(
                                    localPath = manga.localCoverPath,
                                    remoteUrl = manga.coverPortraitUrl.ifBlank { manga.coverImageUrl },
                                    contentDescription = manga.title,
                                    cornerRadius = 14.dp,
                                    modifier = Modifier
                                        .width(108.dp)
                                        .height(156.dp)
                                )
                                Spacer(modifier = Modifier.width(14.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = manga.title,
                                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                                        color = MaterialTheme.colorScheme.onBackground,
                                        maxLines = 3,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Spacer(modifier = Modifier.height(8.dp))
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        val (srcBg, srcFg) = sourceBadgeColors(manga.source)
                                        StatusPill(
                                            label = MangaSource.label(manga.source),
                                            containerColor = srcBg,
                                            contentColor = srcFg
                                        )
                                        StatusPill(
                                            label = if (manga.status == 1) "Ongoing" else "Tamat",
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
                                        if (manga.userRate > 0.0) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                modifier = Modifier.padding(top = 2.dp)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Rounded.Star,
                                                    contentDescription = null,
                                                    tint = MaterialTheme.colorScheme.tertiary,
                                                    modifier = Modifier.size(14.dp)
                                                )
                                                Spacer(modifier = Modifier.width(2.dp))
                                                Text(
                                                    text = String.format(java.util.Locale.US, "%.1f", manga.userRate),
                                                    style = MaterialTheme.typography.labelMedium,
                                                    color = MaterialTheme.colorScheme.onBackground
                                                )
                                            }
                                        }
                                    }
                                    Spacer(modifier = Modifier.height(10.dp))
                                    val sizePart = if (manga.storageBytes > 0L) {
                                        " • ${Formatters.formatBytes(manga.storageBytes)}"
                                    } else ""
                                    Text(
                                        text = "${manga.downloadedChapters}/${manga.totalChapters} ch$sizePart",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    if (unreadCount > 0 && unreadCount < state.chapters.size) {
                                        Text(
                                            text = "$unreadCount belum dibaca",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                }
                            }

                            Spacer(modifier = Modifier.height(14.dp))

                            // Clear Primary CTA + Labeled Batch Download Button
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (resumeChapter != null) {
                                    val chNum = Formatters.formatChapterNumber(resumeChapter.chapterNumber)
                                    Button(
                                        onClick = { onReadChapter(manga.mangaId, resumeChapter.chapterId) },
                                        shape = RoundedCornerShape(14.dp),
                                        contentPadding = PaddingValues(horizontal = 16.dp),
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(48.dp)
                                            .testTag("detail_quick_read_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.PlayArrow,
                                            contentDescription = null,
                                            modifier = Modifier.size(19.dp)
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = if (manga.lastReadChapterId != null) {
                                                "Lanjut Ch. $chNum"
                                            } else {
                                                "Baca Ch. $chNum"
                                            },
                                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                                OutlinedButton(
                                    onClick = { showBatchPanel = !showBatchPanel },
                                    shape = RoundedCornerShape(14.dp),
                                    contentPadding = PaddingValues(horizontal = 14.dp),
                                    modifier = Modifier
                                        .height(48.dp)
                                        .testTag("toggle_batch_panel_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Download,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = if (showBatchPanel) "Tutup" else "Unduh",
                                        style = MaterialTheme.typography.labelLarge
                                    )
                                }
                            }

                            // Clean HTML-stripped synopsis
                            if (cleanSynopsis.isNotBlank()) {
                                Spacer(modifier = Modifier.height(14.dp))
                                Surface(
                                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                                    shape = RoundedCornerShape(14.dp),
                                    onClick = { expandSynopsis = !expandSynopsis },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("synopsis_toggle")
                                ) {
                                    Column(modifier = Modifier.padding(14.dp)) {
                                        Text(
                                            text = cleanSynopsis,
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = if (expandSynopsis) 40 else 3,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        if (cleanSynopsis.length > 110 || cleanSynopsis.contains('\n')) {
                                            Spacer(modifier = Modifier.height(4.dp))
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.End,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text(
                                                    text = if (expandSynopsis) "Ringkas" else "Selengkapnya",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.primary
                                                )
                                                Icon(
                                                    imageVector = if (expandSynopsis) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                                    contentDescription = null,
                                                    tint = MaterialTheme.colorScheme.primary,
                                                    modifier = Modifier.size(16.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        // Collapsible Batch Download Panel
                        AnimatedVisibility(visible = showBatchPanel) {
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                shape = RoundedCornerShape(16.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 12.dp)
                            ) {
                                Column(modifier = Modifier.padding(14.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = "Unduh Massal",
                                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                            modifier = Modifier.weight(1f)
                                        )
                                        IconButton(onClick = { showBatchPanel = false }) {
                                            Icon(Icons.Rounded.Close, contentDescription = "Tutup", modifier = Modifier.size(18.dp))
                                        }
                                    }
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        AssistChip(
                                            onClick = {
                                                onEnsureNotificationPermission()
                                                viewModel.enqueueChapters(
                                                    state.chapters.sortedWith(
                                                        compareBy<ChapterEntity> { it.chapterNumber }.thenBy { it.sortIndex }
                                                    )
                                                )
                                            },
                                            label = { Text("Semua") },
                                            modifier = Modifier.testTag("batch_all_chip")
                                        )
                                        AssistChip(
                                            onClick = {
                                                onEnsureNotificationPermission()
                                                viewModel.enqueueChapters(
                                                    state.chapters.sortedWith(
                                                        compareBy<ChapterEntity> { it.chapterNumber }.thenBy { it.sortIndex }
                                                    ).takeLast(10)
                                                )
                                            },
                                            label = { Text("10 Akhir") },
                                            modifier = Modifier.testTag("batch_last_10_chip")
                                        )
                                        AssistChip(
                                            onClick = {
                                                onEnsureNotificationPermission()
                                                viewModel.enqueueChapters(
                                                    state.chapters.sortedWith(
                                                        compareBy<ChapterEntity> { it.chapterNumber }.thenBy { it.sortIndex }
                                                    ).takeLast(50)
                                                )
                                            },
                                            label = { Text("50 Akhir") },
                                            modifier = Modifier.testTag("batch_last_50_chip")
                                        )
                                        AssistChip(
                                            onClick = {
                                                onEnsureNotificationPermission()
                                                viewModel.enqueueChapters(
                                                    state.chapters.filter { !it.isDownloaded }.sortedWith(
                                                        compareBy<ChapterEntity> { it.chapterNumber }.thenBy { it.sortIndex }
                                                    )
                                                )
                                            },
                                            label = { Text("Belum Unduh") },
                                            modifier = Modifier.testTag("batch_undownloaded_chip")
                                        )
                                    }
                                    Spacer(modifier = Modifier.height(10.dp))
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        OutlinedTextField(
                                            value = rangeFrom,
                                            onValueChange = { rangeFrom = it },
                                            label = { Text("Dari") },
                                            singleLine = true,
                                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                            modifier = Modifier
                                                .weight(1f)
                                                .testTag("range_from_input")
                                        )
                                        OutlinedTextField(
                                            value = rangeTo,
                                            onValueChange = { rangeTo = it },
                                            label = { Text("Ke") },
                                            singleLine = true,
                                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                            modifier = Modifier
                                                .weight(1f)
                                                .testTag("range_to_input")
                                        )
                                        Button(
                                            onClick = {
                                                val from = rangeFrom.toDoubleOrNull()
                                                val to = rangeTo.toDoubleOrNull()
                                                if (from != null && to != null) {
                                                    onEnsureNotificationPermission()
                                                    viewModel.enqueueRange(from, to)
                                                }
                                            },
                                            shape = RoundedCornerShape(12.dp),
                                            modifier = Modifier
                                                .height(52.dp)
                                                .testTag("batch_range_button")
                                        ) {
                                            Text("Unduh")
                                        }
                                    }
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(18.dp))

                        // Chapter header + Jump + Search + Sort
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Chapter (${filteredChapters.size})",
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(
                                onClick = { showJumpDialog = true },
                                modifier = Modifier.testTag("chapter_jump_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Tag,
                                    contentDescription = "Lompat ke chapter",
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                            IconButton(
                                onClick = {
                                    showSearchBar = !showSearchBar
                                    if (!showSearchBar) chapterSearch = ""
                                },
                                modifier = Modifier.testTag("chapter_search_toggle")
                            ) {
                                Icon(
                                    imageVector = if (showSearchBar) Icons.Rounded.Close else Icons.Rounded.Search,
                                    contentDescription = "Cari chapter",
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                            AssistChip(
                                onClick = { viewModel.toggleChapterSort() },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Rounded.Sort,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                },
                                label = {
                                    Text(if (state.sortDescending) "Terbaru" else "Terlama")
                                },
                                modifier = Modifier.testTag("chapter_sort_toggle")
                            )
                        }

                        AnimatedVisibility(visible = showSearchBar) {
                            OutlinedTextField(
                                value = chapterSearch,
                                onValueChange = { chapterSearch = it },
                                placeholder = { Text("Cari nomor atau judul chapter…") },
                                singleLine = true,
                                leadingIcon = { Icon(Icons.Rounded.Search, null, Modifier.size(18.dp)) },
                                trailingIcon = {
                                    if (chapterSearch.isNotEmpty()) {
                                        IconButton(onClick = { chapterSearch = "" }) {
                                            Icon(Icons.Rounded.Close, contentDescription = "Hapus", modifier = Modifier.size(18.dp))
                                        }
                                    }
                                },
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(bottom = 8.dp)
                                    .testTag("chapter_search_input")
                            )
                        }

                        // Filter chips
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.padding(bottom = 6.dp)
                        ) {
                            ChapterFilter.entries.forEach { filter ->
                                val count = when (filter) {
                                    ChapterFilter.ALL -> state.chapters.size
                                    ChapterFilter.UNREAD -> unreadCount
                                    ChapterFilter.DOWNLOADED -> downloadedCount
                                }
                                FilterChip(
                                    selected = chapterFilter == filter,
                                    onClick = { chapterFilter = filter },
                                    label = { Text("${filter.label} ($count)", maxLines = 1) },
                                    modifier = Modifier.testTag("chapter_filter_${filter.name.lowercase()}")
                                )
                            }
                        }
                    }
                }
            }

            items(filteredChapters, key = { it.chapterId }) { chapter ->
                val task = state.tasksByChapter[chapter.chapterId]
                val isLastRead = manga?.lastReadChapterId == chapter.chapterId
                ChapterListRow(
                    chapter = chapter,
                    task = task,
                    isLastRead = isLastRead,
                    onRead = { onReadChapter(chapter.mangaId, chapter.chapterId) },
                    onDownload = {
                        onEnsureNotificationPermission()
                        viewModel.enqueueChapters(listOf(chapter))
                    },
                    onToggleRead = { viewModel.toggleRead(chapter) },
                    onDelete = { pendingDeleteChapter = chapter },
                    modifier = Modifier.padding(horizontal = 16.dp)
                )
                HorizontalDivider(
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                    thickness = 0.75.dp,
                    modifier = Modifier.padding(horizontal = 16.dp)
                )
            }
        }

        // PINNED TOP APP BAR (fixes status bar collision completely!)
        Surface(
            color = MaterialTheme.colorScheme.surface.copy(alpha = topBarBgAlpha),
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter)
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .height(56.dp)
                        .padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("detail_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Kembali",
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    Text(
                        text = manga?.title.orEmpty(),
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 4.dp)
                            .alpha(topBarBgAlpha)
                    )
                    if (manga != null) {
                        IconButton(
                            onClick = { viewModel.toggleFavorite() },
                            modifier = Modifier.testTag("detail_favorite_button")
                        ) {
                            Icon(
                                imageVector = if (manga.isFavorite) {
                                    Icons.Rounded.Favorite
                                } else {
                                    Icons.Outlined.FavoriteBorder
                                },
                                contentDescription = if (manga.isFavorite) "Hapus favorit" else "Favoritkan",
                                tint = if (manga.isFavorite) {
                                    Color(0xFFF43F5E)
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                }
                            )
                        }
                    }
                    IconButton(
                        onClick = { viewModel.checkUpdates() },
                        enabled = !state.isRefreshing,
                        modifier = Modifier.testTag("check_updates_button")
                    ) {
                        if (state.isRefreshing) {
                            CircularProgressIndicator(
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(20.dp)
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = "Cek update",
                                tint = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                    Box {
                        IconButton(
                            onClick = { showMoreMenu = true },
                            modifier = Modifier.testTag("detail_more_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.MoreVert,
                                contentDescription = "Opsi lain",
                                tint = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        DropdownMenu(
                            expanded = showMoreMenu,
                            onDismissRequest = { showMoreMenu = false }
                        ) {
                            DropdownMenuItem(
                                text = { Text("Tandai semua dibaca") },
                                leadingIcon = { Icon(Icons.Rounded.DoneAll, null) },
                                onClick = {
                                    showMoreMenu = false
                                    viewModel.markAllRead()
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Tandai belum dibaca") },
                                leadingIcon = { Icon(Icons.Rounded.VisibilityOff, null) },
                                onClick = {
                                    showMoreMenu = false
                                    viewModel.markAllUnread()
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Hapus unduhan terbaca") },
                                leadingIcon = { Icon(Icons.Rounded.CleaningServices, null) },
                                onClick = {
                                    showMoreMenu = false
                                    viewModel.deleteReadDownloads()
                                }
                            )
                        }
                    }
                }
                if (topBarBgAlpha > 0.5f) {
                    HorizontalDivider(
                        thickness = 0.75.dp,
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f * topBarBgAlpha)
                    )
                }
            }
        }

        // Floating Resume Chapter Pill when scrolled down the list
        AnimatedVisibility(
            visible = showFloatingResume && manga != null && resumeChapter != null,
            enter = fadeIn() + slideInVertically { it },
            exit = fadeOut() + slideOutVertically { it },
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .navigationBarsPadding()
                .padding(end = 16.dp, bottom = 18.dp)
        ) {
            if (manga != null && resumeChapter != null) {
                val chNum = Formatters.formatChapterNumber(resumeChapter.chapterNumber)
                ExtendedFloatingActionButton(
                    onClick = { onReadChapter(manga.mangaId, resumeChapter.chapterId) },
                    icon = {
                        Icon(
                            imageVector = Icons.Rounded.PlayArrow,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp)
                        )
                    },
                    text = {
                        Text(
                            text = if (manga.lastReadChapterId != null) "Lanjut Ch. $chNum" else "Baca Ch. $chNum",
                            fontWeight = FontWeight.SemiBold
                        )
                    },
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                    shape = RoundedCornerShape(999.dp),
                    modifier = Modifier.testTag("detail_floating_resume_fab")
                )
            }
        }

        // Floating auto-dismissing status toast (doesn't jump layout!)
        AnimatedVisibility(
            visible = state.message != null,
            enter = fadeIn() + slideInVertically { it },
            exit = fadeOut() + slideOutVertically { it },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 18.dp)
        ) {
            state.message?.let { msg ->
                Surface(
                    color = MaterialTheme.colorScheme.inverseSurface,
                    shape = RoundedCornerShape(14.dp),
                    shadowElevation = 6.dp,
                    onClick = viewModel::clearMessage
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = msg,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.inverseOnSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Tutup",
                            tint = MaterialTheme.colorScheme.inverseOnSurface.copy(alpha = 0.7f),
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ChapterListRow(
    chapter: ChapterEntity,
    task: DownloadTaskEntity?,
    isLastRead: Boolean,
    onRead: () -> Unit,
    onDownload: () -> Unit,
    onToggleRead: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier
) {
    val activeDownload = task != null && (
        task.status == DownloadStatus.DOWNLOADING.name ||
            task.status == DownloadStatus.QUEUED.name ||
            task.status == DownloadStatus.FETCHING_META.name
        )
    val contentAlpha = if (chapter.isRead && !isLastRead) 0.52f else 1f
    val showPartialProgress = !chapter.isRead && chapter.lastReadPercent > 0.01f && chapter.lastReadPercent < 0.99f

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onRead)
            .padding(vertical = 8.dp)
            .testTag("chapter_row_${chapter.chapterId}")
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (isLastRead) {
                Icon(
                    imageVector = Icons.Rounded.Bookmark,
                    contentDescription = "Terakhir dibaca",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .padding(end = 8.dp)
                        .size(16.dp)
                )
            } else if (!chapter.isRead) {
                Box(
                    modifier = Modifier
                        .padding(end = 10.dp, start = 4.dp)
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary)
                )
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .alpha(contentAlpha)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "Ch. ${Formatters.formatChapterNumber(chapter.chapterNumber)}",
                        style = MaterialTheme.typography.titleSmall.copy(
                            fontWeight = if (isLastRead) FontWeight.Bold else FontWeight.Medium
                        ),
                        color = if (isLastRead) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onBackground
                    )
                    if (chapter.isDownloaded) {
                        Icon(
                            imageVector = Icons.Rounded.DownloadDone,
                            contentDescription = "Terunduh",
                            tint = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.size(15.dp)
                        )
                    } else if (chapter.isRead) {
                        Icon(
                            imageVector = Icons.Rounded.CheckCircle,
                            contentDescription = "Dibaca",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                    if (isLastRead) {
                        Text(
                            text = "Terakhir",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
                if (chapter.title.isNotBlank() &&
                    !chapter.title.equals("Chapter ${Formatters.formatChapterNumber(chapter.chapterNumber)}", ignoreCase = true)
                ) {
                    Text(
                        text = chapter.title,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                val metaParts = buildList {
                    if (chapter.totalPages > 0) add("${chapter.downloadedPages}/${chapter.totalPages} hal")
                    if (chapter.sizeBytes > 0L) add(Formatters.formatBytes(chapter.sizeBytes))
                    if (chapter.failedPages > 0) add("${chapter.failedPages} gagal")
                    if (showPartialProgress) add("${(chapter.lastReadPercent * 100).toInt()}%")
                }
                if (metaParts.isNotEmpty()) {
                    Text(
                        text = metaParts.joinToString(" • "),
                        style = MaterialTheme.typography.labelSmall,
                        color = if (chapter.failedPages > 0) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                }
            }

            IconButton(onClick = onToggleRead) {
                Icon(
                    imageVector = if (chapter.isRead) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                    contentDescription = if (chapter.isRead) "Tandai belum dibaca" else "Tandai dibaca",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp)
                )
            }

            if (chapter.isDownloaded) {
                IconButton(onClick = onDelete) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = "Hapus unduhan",
                        tint = MaterialTheme.colorScheme.error.copy(alpha = 0.85f),
                        modifier = Modifier.size(20.dp)
                    )
                }
            } else {
                IconButton(onClick = onDownload) {
                    Icon(
                        imageVector = Icons.Rounded.Download,
                        contentDescription = "Unduh",
                        tint = if (activeDownload) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
        }

        if (showPartialProgress && task == null) {
            Spacer(modifier = Modifier.height(4.dp))
            LinearProgressIndicator(
                progress = { chapter.lastReadPercent.coerceIn(0f, 1f) },
                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.7f),
                trackColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.dp)
                    .clip(CircleShape)
            )
        }

        if (task != null) {
            Spacer(modifier = Modifier.height(6.dp))
            val fraction = if (task.totalPages > 0) {
                task.completedPages.toFloat() / task.totalPages.toFloat()
            } else 0f
            if (task.totalPages > 0) {
                LinearProgressIndicator(
                    progress = { fraction.coerceIn(0f, 1f) },
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.outlineVariant,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(3.dp)
                        .clip(CircleShape)
                )
            } else {
                LinearProgressIndicator(
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.outlineVariant,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(3.dp)
                        .clip(CircleShape)
                )
            }
        }
    }
}
