package com.example.ui.screens

import android.app.Activity
import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BrokenImage
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.ZoomOutMap
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import coil.imageLoader
import coil.memory.MemoryCache
import coil.request.CachePolicy
import coil.request.ImageRequest
import coil.size.Dimension
import coil.size.Precision
import coil.size.Size
import java.io.File
import com.example.R
import com.example.data.local.EyeCareFilter
import com.example.data.local.ReaderMode
import com.example.ui.components.QuickChapterSwitcherSheet
import com.example.ui.components.QuickLocalComicSwitcherSheet
import com.example.ui.components.ReaderHudOverlay
import com.example.ui.components.ReaderSettingsSheet
import com.example.ui.components.ReaderTourOverlay
import com.example.ui.viewmodel.NextManhwaTarget
import com.example.ui.viewmodel.ReaderPageModel
import com.example.ui.viewmodel.ReaderViewModel
import com.example.util.Formatters
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

@OptIn(FlowPreview::class)
@Composable
fun ReaderScreen(
    viewModel: ReaderViewModel,
    volumeKeyChannel: kotlinx.coroutines.flow.SharedFlow<Int>,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val prefs by viewModel.preferences.collectAsStateWithLifecycle()
    val readerTourCompleted by viewModel.readerTourCompleted.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val activity = context as? Activity
    val scope = rememberCoroutineScope()

    var hudVisible by remember { mutableStateOf(false) }
    var showChapterSheet by remember { mutableStateOf(false) }
    var showSettingsSheet by remember { mutableStateOf(false) }
    var showTour by remember { mutableStateOf(false) }
    var tourStep by remember { mutableIntStateOf(0) }
    var tourAutoTriggered by remember { mutableStateOf(false) }
    var autoScrolling by remember { mutableStateOf(false) }
    var zoomScale by remember { mutableFloatStateOf(1f) }
    var zoomOffset by remember { mutableStateOf(Offset.Zero) }
    val activeItemKey = if (state.isLocalComic) state.localComic?.comicId else state.chapter?.chapterId
    var autoJumpCancelledForChapter by remember(activeItemKey) { mutableStateOf(false) }
    val currentZoomScale by rememberUpdatedState(zoomScale)
    val currentZoomOffset by rememberUpdatedState(zoomOffset)

    // Trigger the interactive guided tour once on the reader's very first loaded story
    LaunchedEffect(readerTourCompleted, state.isLoading, state.pages.isNotEmpty()) {
        if (!tourAutoTriggered && readerTourCompleted == false && !state.isLoading && state.pages.isNotEmpty()) {
            tourAutoTriggered = true
            tourStep = 0
            hudVisible = false
            showTour = true
        }
    }

    fun openTour() {
        autoScrolling = false
        showSettingsSheet = false
        showChapterSheet = false
        tourStep = 0
        hudVisible = false
        showTour = true
    }

    fun handleTourStepChange(nextStep: Int) {
        tourStep = nextStep
        hudVisible = nextStep >= 1
    }

    fun completeTour() {
        showTour = false
        hudVisible = false
        viewModel.setReaderTourCompleted(true)
    }

    fun cycleEyeCare() {
        val all = EyeCareFilter.entries
        val next = all[(all.indexOf(prefs.eyeCareFilter) + 1) % all.size]
        viewModel.setEyeCareFilter(next)
    }

    fun cyclePagedMode() {
        val next = when (prefs.readerMode) {
            ReaderMode.PAGED_RTL -> ReaderMode.PAGED_LTR
            ReaderMode.PAGED_LTR -> ReaderMode.PAGED_RTL
            ReaderMode.WEBTOON -> ReaderMode.PAGED_RTL
        }
        autoScrolling = false
        viewModel.setReaderMode(next)
    }

    fun openAdjacentChapter(targetId: String?) {
        if (targetId == null) return
        autoScrolling = false
        if (state.isLocalComic) {
            viewModel.loadLocalComic(targetId)
        } else {
            viewModel.loadChapter(targetId)
        }
    }

    LaunchedEffect(activeItemKey) {
        zoomScale = 1f
        zoomOffset = Offset.Zero
    }

    // Keep screen awake, manage reader brightness & orientation lock
    DisposableEffect(prefs.readerBrightness, prefs.lockRotation) {
        val window = activity?.window
        val originalBrightness = window?.attributes?.screenBrightness ?: WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        if (window != null) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            val lp = window.attributes
            lp.screenBrightness = if (prefs.readerBrightness < 0f) {
                WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
            } else {
                prefs.readerBrightness.coerceIn(0.05f, 1f)
            }
            window.attributes = lp
        }
        activity?.requestedOrientation = if (prefs.lockRotation) {
            ActivityInfo.SCREEN_ORIENTATION_LOCKED
        } else {
            ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }

        onDispose {
            if (window != null) {
                window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                val lp = window.attributes
                lp.screenBrightness = originalBrightness
                window.attributes = lp
            }
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }

    // Immersive full-bleed mode: hide system bars while reading, restore when HUD opens or exiting
    DisposableEffect(hudVisible) {
        val window = activity?.window
        if (window != null) {
            val controller = WindowCompat.getInsetsController(window, window.decorView)
            controller.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            if (hudVisible) {
                controller.show(WindowInsetsCompat.Type.systemBars())
            } else {
                controller.hide(WindowInsetsCompat.Type.systemBars())
            }
        }
        onDispose {
            val w = activity?.window
            if (w != null) {
                WindowCompat.getInsetsController(w, w.decorView)
                    .show(WindowInsetsCompat.Type.systemBars())
            }
        }
    }

    if (showChapterSheet) {
        if (state.isLocalComic) {
            QuickLocalComicSwitcherSheet(
                comics = state.localComicsList,
                currentComicId = state.localComic?.comicId,
                onSelectComic = { comicId ->
                    autoScrolling = false
                    viewModel.loadLocalComic(comicId)
                },
                onDismiss = { showChapterSheet = false }
            )
        } else {
            QuickChapterSwitcherSheet(
                title = state.mangaTitle,
                chapters = state.availableChapters,
                currentChapterId = state.chapter?.chapterId,
                onSelectChapter = { chId ->
                    autoScrolling = false
                    viewModel.loadChapter(chId)
                },
                onDismiss = { showChapterSheet = false }
            )
        }
    }

    if (showSettingsSheet) {
        ReaderSettingsSheet(
            readerMode = prefs.readerMode,
            brightness = prefs.readerBrightness,
            lockRotation = prefs.lockRotation,
            autoNextChapter = prefs.autoNextChapter,
            autoNextChapterDelayMs = prefs.autoNextChapterDelayMs,
            autoNextManhwa = prefs.autoNextManhwa,
            eyeCareFilter = prefs.eyeCareFilter,
            readerMargin = prefs.readerMargin,
            autoScrolling = autoScrolling,
            autoScrollSpeed = prefs.autoScrollSpeed,
            tapZonesEnabled = prefs.tapZonesEnabled,
            volumeKeyNav = prefs.volumeKeyNav,
            onChangeMode = {
                autoScrolling = false
                viewModel.setReaderMode(it)
            },
            onChangeBrightness = viewModel::setBrightness,
            onToggleLockRotation = { viewModel.setLockRotation(!prefs.lockRotation) },
            onToggleAutoNextChapter = { viewModel.setAutoNextChapter(!prefs.autoNextChapter) },
            onChangeAutoNextChapterDelay = viewModel::setAutoNextChapterDelayMs,
            onToggleAutoNextManhwa = { viewModel.setAutoNextManhwa(!prefs.autoNextManhwa) },
            onChangeEyeCare = viewModel::setEyeCareFilter,
            onChangeMargin = viewModel::setReaderMargin,
            onToggleAutoScroll = {
                autoScrolling = !autoScrolling
                if (autoScrolling) hudVisible = false
            },
            onChangeAutoScrollSpeed = viewModel::setAutoScrollSpeed,
            onToggleTapZones = { viewModel.setTapZonesEnabled(!prefs.tapZonesEnabled) },
            onToggleVolumeKeyNav = { viewModel.setVolumeKeyNav(!prefs.volumeKeyNav) },
            onReplayTour = { openTour() },
            onDismiss = { showSettingsSheet = false }
        )
    }

    BackHandler {
        when {
            showTour -> completeTour()
            showSettingsSheet -> showSettingsSheet = false
            showChapterSheet -> showChapterSheet = false
            hudVisible -> hudVisible = false
            else -> onBack()
        }
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        val density = LocalDensity.current
        val isLowRam = remember(context) {
            (context.getSystemService(android.content.Context.ACTIVITY_SERVICE) as? android.app.ActivityManager)
                ?.isLowRamDevice == true
        }
        val maxDecodeWidthPx = if (isLowRam) 1080 else 1440
        val containerWidthPx = with(density) { maxWidth.roundToPx() }.coerceIn(360, maxDecodeWidthPx)
        val containerHeightPx = with(density) { maxHeight.roundToPx() }.coerceAtLeast(480)
        val sidePadDp = maxWidth * prefs.readerMargin.fraction
        val contentWidthPx = with(density) { (maxWidth - sidePadDp * 2).roundToPx() }.coerceIn(320, maxDecodeWidthPx)

        fun applyDoubleTapZoom(tap: Offset) {
            autoScrolling = false
            if (currentZoomScale > 1.05f) {
                zoomScale = 1f
                zoomOffset = Offset.Zero
            } else {
                val targetScale = 2.2f
                val center = Offset(containerWidthPx / 2f, containerHeightPx / 2f)
                zoomScale = targetScale
                zoomOffset = clampReaderZoomOffset(
                    offset = (center - tap) * (targetScale - 1f),
                    scale = targetScale,
                    widthPx = containerWidthPx.toFloat(),
                    heightPx = containerHeightPx.toFloat()
                )
            }
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(containerWidthPx, containerHeightPx) {
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                        var isPinching = false
                        do {
                            val event = awaitPointerEvent(pass = PointerEventPass.Initial)
                            val pressedCount = event.changes.count { it.pressed }
                            if (pressedCount >= 2) {
                                isPinching = true
                                autoScrolling = false
                                val zoomChange = event.calculateZoom()
                                val panChange = event.calculatePan()
                                val newScale = (currentZoomScale * zoomChange).coerceIn(1f, 3.5f)
                                val newOffset = if (newScale > 1.02f) {
                                    clampReaderZoomOffset(
                                        offset = currentZoomOffset + panChange,
                                        scale = newScale,
                                        widthPx = containerWidthPx.toFloat(),
                                        heightPx = containerHeightPx.toFloat()
                                    )
                                } else {
                                    Offset.Zero
                                }
                                zoomScale = newScale
                                zoomOffset = newOffset
                                event.changes.forEach { if (it.positionChanged()) it.consume() }
                            } else if (pressedCount == 1 && !isPinching && currentZoomScale > 1.04f) {
                                val panChange = event.calculatePan()
                                if (panChange != Offset.Zero) {
                                    zoomOffset = clampReaderZoomOffset(
                                        offset = currentZoomOffset + panChange,
                                        scale = currentZoomScale,
                                        widthPx = containerWidthPx.toFloat(),
                                        heightPx = containerHeightPx.toFloat()
                                    )
                                    event.changes.forEach { if (it.positionChanged()) it.consume() }
                                }
                            }
                        } while (event.changes.any { it.pressed })
                        if (currentZoomScale <= 1.02f) {
                            zoomScale = 1f
                            zoomOffset = Offset.Zero
                        }
                    }
                }
        ) {
            when {
                state.isLoading -> {
                    CircularProgressIndicator(
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.align(Alignment.Center)
                    )
                }

                state.error != null || state.pages.isEmpty() -> {
                    Column(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .padding(28.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = state.error ?: "Halaman tidak ditemukan.",
                            style = MaterialTheme.typography.bodyLarge,
                            color = Color.White,
                            textAlign = TextAlign.Center
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                        if (state.nextManhwa != null) {
                            Button(onClick = { viewModel.loadNextManhwa() }) {
                                Text("Loncat ke ${state.nextManhwa!!.mangaTitle.take(24)}")
                            }
                            Spacer(modifier = Modifier.height(10.dp))
                        }
                        OutlinedButton(onClick = onBack) {
                            Text("Kembali ke Detail")
                        }
                    }
                }

                else -> {
                    val pages = state.pages
                    val savedPercent = if (state.isLocalComic) {
                        state.localComic?.lastReadPercent ?: 0f
                    } else {
                        state.chapter?.lastReadPercent ?: 0f
                    }
                    val rawInitialPage = (if (state.isLocalComic) state.localComic?.lastReadPage else state.chapter?.lastReadPage)
                        ?.coerceIn(0, (pages.size - 1).coerceAtLeast(0)) ?: 0
                    val rawInitialOffset = (if (state.isLocalComic) state.localComic?.lastReadScrollOffset else state.chapter?.lastReadScrollOffset) ?: 0
                    val alreadyFinished = savedPercent >= 0.90f || (pages.size > 1 && rawInitialPage >= pages.lastIndex)
                    val initialPage = if (alreadyFinished) 0 else rawInitialPage
                    val initialOffset = if (alreadyFinished) 0 else rawInitialOffset
                    val currentChapterId = activeItemKey.orEmpty()
                    val currentMangaId = state.mangaId
                    val readerSubtitle = if (state.isLocalComic) {
                        "Arsip ZIP • ${pages.size} Halaman"
                    } else {
                        "Chapter ${Formatters.formatChapterNumber(state.chapter?.chapterNumber ?: 0.0)}"
                    }
                    val overlayBlockingAutoAdvance = hudVisible || showChapterSheet || showSettingsSheet || showTour

                    androidx.compose.runtime.key(currentChapterId) {
                    var hasUserInteractedWithChapter by remember(currentChapterId) { mutableStateOf(false) }
                    var chapterReadyForAutoAdvance by remember(currentChapterId) { mutableStateOf(false) }
                    LaunchedEffect(currentChapterId) {
                        chapterReadyForAutoAdvance = false
                        delay(500L)
                        chapterReadyForAutoAdvance = true
                    }

                    if (prefs.readerMode == ReaderMode.WEBTOON) {
                        val listState = rememberLazyListState(
                            initialFirstVisibleItemIndex = initialPage,
                            initialFirstVisibleItemScrollOffset = initialOffset
                        )

                        LaunchedEffect(listState, currentChapterId) {
                            snapshotFlow { listState.isScrollInProgress }
                                .collect { scrolling ->
                                    if (scrolling) hasUserInteractedWithChapter = true
                                }
                        }
                        LaunchedEffect(autoScrolling, currentChapterId) {
                            if (autoScrolling) hasUserInteractedWithChapter = true
                        }

                        val currentPageIndex by remember {
                            derivedStateOf {
                                listState.firstVisibleItemIndex.coerceIn(0, (pages.size - 1).coerceAtLeast(0))
                            }
                        }

                        val atChapterEnd by remember {
                            derivedStateOf {
                                val layoutInfo = listState.layoutInfo
                                val footerItem = layoutInfo.visibleItemsInfo.firstOrNull { it.key == "chapter_footer" }
                                    ?: return@derivedStateOf false
                                val visiblePx = (layoutInfo.viewportEndOffset - footerItem.offset).coerceAtLeast(0)
                                val thresholdPx = minOf((footerItem.size / 4).coerceAtLeast(48), 96)
                                visiblePx >= thresholdPx
                            }
                        }

                        // Butter-smooth frame-synced Auto-Scroll (60/120Hz via withFrameNanos)
                        LaunchedEffect(autoScrolling, prefs.autoScrollSpeed, atChapterEnd, activeItemKey) {
                            if (!autoScrolling || atChapterEnd) return@LaunchedEffect
                            var lastFrame = withFrameNanos { it }
                            while (autoScrolling && !atChapterEnd) {
                                val now = withFrameNanos { it }
                                val dtSec = ((now - lastFrame) / 1_000_000_000f).coerceIn(0f, 0.05f)
                                lastFrame = now
                                val delta = prefs.autoScrollSpeed * dtSec
                                listState.scrollBy(delta)
                            }
                        }

                        val nextChapterPrefetchCount = if (isLowRam) 2 else 4

                        // Balanced RAM-only prefetch (3 ahead + 1 behind) + Stage 1/2 next-chapter preload
                        LaunchedEffect(currentPageIndex, contentWidthPx, activeItemKey) {
                            val imageLoader = context.imageLoader
                            val memCache = imageLoader.memoryCache
                            for (offset in listOf(1, 2, 3, -1)) {
                                val p = pages.getOrNull(currentPageIndex + offset) ?: continue
                                if (p.file == null || p.isFailed) continue
                                val cacheKey = p.memoryCacheKey(contentWidthPx)
                                if (memCache?.get(MemoryCache.Key(cacheKey)) != null) continue
                                imageLoader.enqueue(
                                    buildReaderImageRequest(context, p, contentWidthPx)
                                )
                            }
                            val remaining = (pages.size - 1) - currentPageIndex
                            val progressFrac = (currentPageIndex + 1f) / pages.size.coerceAtLeast(1)
                            if (progressFrac >= 0.60f || remaining <= 5) {
                                viewModel.triggerNextChapterPreload(nextChapterPrefetchCount)
                            }
                        }

                        // Stage 2: warm first pages of next chapter directly into Coil RAM MemoryCache
                        LaunchedEffect(state.nextChapterPrefetchPages, contentWidthPx, activeItemKey, currentPageIndex) {
                            val nextPages = state.nextChapterPrefetchPages
                            if (nextPages.isEmpty()) return@LaunchedEffect
                            val remaining = (pages.size - 1) - currentPageIndex
                            val progressFrac = (currentPageIndex + 1f) / pages.size.coerceAtLeast(1)
                            if (progressFrac < 0.70f && remaining > 4) return@LaunchedEffect
                            val imageLoader = context.imageLoader
                            val memCache = imageLoader.memoryCache
                            for (np in nextPages) {
                                if (np.file == null || np.isFailed) continue
                                val key = np.memoryCacheKey(contentWidthPx)
                                if (memCache?.get(MemoryCache.Key(key)) != null) continue
                                imageLoader.enqueue(
                                    buildReaderImageRequest(context, np, contentWidthPx)
                                )
                            }
                        }

                        // Auto-save reading progress (scoped strictly to currentChapterId/currentMangaId)
                        LaunchedEffect(listState, currentChapterId) {
                            snapshotFlow {
                                val idx = listState.firstVisibleItemIndex
                                val offset = listState.firstVisibleItemScrollOffset
                                val lastVisible = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: idx
                                val total = pages.size.coerceAtLeast(1)
                                val pct = ((lastVisible + 1).toFloat() / total.toFloat()).coerceIn(0f, 1f)
                                Triple(idx, offset, pct)
                            }
                                .distinctUntilChanged()
                                .debounce(1200L)
                                .collect { (idx, offset, pct) ->
                                    if (hasUserInteractedWithChapter) {
                                        viewModel.saveProgress(
                                            pageIndex = idx,
                                            scrollOffset = offset,
                                            percent = pct,
                                            chapterId = currentChapterId,
                                            mangaId = currentMangaId,
                                            totalPages = pages.size
                                        )
                                    }
                                }
                        }

                        DisposableEffect(currentChapterId) {
                            val totalCount = pages.size
                            val capturedChapterId = currentChapterId
                            val capturedMangaId = currentMangaId
                            onDispose {
                                if (hasUserInteractedWithChapter) {
                                    val idx = listState.firstVisibleItemIndex
                                    val offset = listState.firstVisibleItemScrollOffset
                                    val lastVisible = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: idx
                                    val total = totalCount.coerceAtLeast(1)
                                    val pct = ((lastVisible + 1).toFloat() / total.toFloat()).coerceIn(0f, 1f)
                                    viewModel.saveProgress(
                                        pageIndex = idx,
                                        scrollOffset = offset,
                                        percent = pct,
                                        chapterId = capturedChapterId,
                                        mangaId = capturedMangaId,
                                        totalPages = totalCount
                                    )
                                }
                            }
                        }

                        // Volume key scrolling
                        LaunchedEffect(volumeKeyChannel, prefs.volumeKeyNav) {
                            if (!prefs.volumeKeyNav) return@LaunchedEffect
                            volumeKeyChannel.collect { direction ->
                                autoScrolling = false
                                val target = (listState.firstVisibleItemIndex + direction)
                                    .coerceIn(0, pages.size)
                                listState.animateScrollToItem(target)
                            }
                        }

                        LazyColumn(
                            state = listState,
                            contentPadding = PaddingValues(horizontal = sidePadDp),
                            verticalArrangement = Arrangement.spacedBy(0.dp),
                            modifier = Modifier
                                .fillMaxSize()
                                .pointerInput(prefs.tapZonesEnabled, containerWidthPx, containerHeightPx) {
                                    detectTapGestures(
                                        onDoubleTap = { tap -> applyDoubleTapZoom(tap) },
                                        onTap = { tap ->
                                            if (autoScrolling) {
                                                autoScrolling = false
                                                return@detectTapGestures
                                            }
                                            if (!prefs.tapZonesEnabled || currentZoomScale > 1.05f) {
                                                hudVisible = !hudVisible
                                                return@detectTapGestures
                                            }
                                            val frac = tap.x / containerWidthPx.toFloat()
                                            when {
                                                frac < 0.28f -> scope.launch {
                                                    listState.animateScrollToItem(
                                                        (listState.firstVisibleItemIndex - 1).coerceAtLeast(0)
                                                    )
                                                }
                                                frac > 0.72f -> scope.launch {
                                                    listState.animateScrollToItem(
                                                        (listState.firstVisibleItemIndex + 1).coerceAtMost(pages.size)
                                                    )
                                                }
                                                else -> hudVisible = !hudVisible
                                            }
                                        }
                                    )
                                }
                                .graphicsLayer {
                                    scaleX = zoomScale
                                    scaleY = zoomScale
                                    translationX = zoomOffset.x
                                    translationY = zoomOffset.y
                                }
                        ) {
                            itemsIndexed(
                                items = pages,
                                key = { _, p -> "${activeItemKey}_${p.index}" },
                                contentType = { _, _ -> "webtoon_page" }
                            ) { _, page ->
                                WebtoonPageItem(
                                    page = page,
                                    targetWidthPx = contentWidthPx,
                                    onRetryPage = { viewModel.retryPage(page.index) }
                                )
                            }

                            item(key = "chapter_end_buffer", contentType = "end_buffer") {
                                val autoEnabledHere = (state.nextChapterId != null && prefs.autoNextChapter) ||
                                    (state.nextChapterId == null && state.nextManhwa != null && prefs.autoNextManhwa)
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(180.dp)
                                        .background(Color(0xFF06070A))
                                        .padding(horizontal = 24.dp)
                                        .testTag("chapter_end_buffer"),
                                    verticalArrangement = Arrangement.Center,
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    Surface(
                                        color = Color.White.copy(alpha = 0.08f),
                                        shape = CircleShape,
                                        modifier = Modifier.size(36.dp)
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Icon(
                                                imageVector = Icons.Rounded.KeyboardArrowDown,
                                                contentDescription = null,
                                                tint = Color.White.copy(alpha = 0.75f),
                                                modifier = Modifier.size(22.dp)
                                            )
                                        }
                                    }
                                    Spacer(modifier = Modifier.height(12.dp))
                                    Text(
                                        text = "Gambar terakhir selesai",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = Color.White.copy(alpha = 0.9f),
                                        textAlign = TextAlign.Center
                                    )
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Text(
                                        text = if (autoEnabledHere) {
                                            "Geser ke bawah lagi untuk mulai auto-lanjut"
                                        } else {
                                            "Geser ke bawah lagi untuk navigasi chapter"
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = Color.White.copy(alpha = 0.58f),
                                        textAlign = TextAlign.Center
                                    )
                                }
                            }

                            item(key = "chapter_footer", contentType = "footer") {
                                ChapterTransitionFooter(
                                    chapterKey = currentChapterId,
                                    isLocalComic = state.isLocalComic,
                                    chapterNumber = state.chapter?.chapterNumber ?: 0.0,
                                    hasPrev = state.prevChapterId != null,
                                    hasNext = state.nextChapterId != null,
                                    nextManhwa = state.nextManhwa,
                                    autoAdvanceActive = atChapterEnd &&
                                        chapterReadyForAutoAdvance &&
                                        hasUserInteractedWithChapter &&
                                        !overlayBlockingAutoAdvance &&
                                        !autoJumpCancelledForChapter && (
                                        (state.nextChapterId != null && prefs.autoNextChapter) ||
                                            (state.nextChapterId == null && state.nextManhwa != null && prefs.autoNextManhwa)
                                        ),
                                    autoNextDelayMs = prefs.autoNextChapterDelayMs,
                                    onCancelAutoAdvance = { autoJumpCancelledForChapter = true },
                                    onPrev = {
                                        autoScrolling = false
                                        state.prevChapterId?.let { viewModel.loadChapter(it) }
                                    },
                                    onNext = {
                                        autoScrolling = false
                                        state.nextChapterId?.let { viewModel.loadChapter(it) }
                                    },
                                    onNextManhwa = {
                                        autoScrolling = false
                                        viewModel.loadNextManhwa()
                                    },
                                    onBack = onBack
                                )
                            }
                        }

                        if (!hudVisible && !showTour) {
                            MinimalProgressChrome(
                                progress = (currentPageIndex + 1f) / pages.size.coerceAtLeast(1),
                                label = "${currentPageIndex + 1}/${pages.size}",
                                autoScrolling = autoScrolling,
                                onStopAutoScroll = { autoScrolling = false }
                            )
                        }

                        val prevCh = state.availableChapters.firstOrNull { it.chapterId == state.prevChapterId }
                        val nextCh = state.availableChapters.firstOrNull { it.chapterId == state.nextChapterId }
                        val prevLabel = if (state.isLocalComic) "Sebelumnya" else prevCh?.let { "Ch. ${Formatters.formatChapterNumber(it.chapterNumber)}" } ?: "Awal"
                        val nextLabel = if (state.isLocalComic) "Berikutnya" else nextCh?.let { "Ch. ${Formatters.formatChapterNumber(it.chapterNumber)}" } ?: "Akhir"
                        val curLabel = if (state.isLocalComic) "Daftar" else "Ch. ${Formatters.formatChapterNumber(state.chapter?.chapterNumber ?: 0.0)}"
                        ReaderHudOverlay(
                            visible = hudVisible,
                            title = state.mangaTitle,
                            subtitle = readerSubtitle,
                            currentPage = currentPageIndex,
                            totalPages = pages.size,
                            hasPrevChapter = state.prevChapterId != null,
                            hasNextChapter = state.nextChapterId != null,
                            prevChapterLabel = prevLabel,
                            currentChapterLabel = curLabel,
                            nextChapterLabel = nextLabel,
                            readerMode = prefs.readerMode,
                            lockRotation = prefs.lockRotation,
                            eyeCareFilter = prefs.eyeCareFilter,
                            autoScrolling = autoScrolling,
                            onBack = onBack,
                            onOpenTour = { openTour() },
                            onOpenChapterSheet = { showChapterSheet = true },
                            onOpenSettingsSheet = { showSettingsSheet = true },
                            onJumpTop = {
                                autoScrolling = false
                                scope.launch { listState.scrollToItem(0) }
                            },
                            onPrevChapter = { openAdjacentChapter(state.prevChapterId) },
                            onNextChapter = { openAdjacentChapter(state.nextChapterId) },
                            onSeekPage = { target ->
                                autoScrolling = false
                                scope.launch { listState.scrollToItem(target) }
                            },
                            onCycleEyeCare = { cycleEyeCare() },
                            onCycleMode = { cyclePagedMode() },
                            onToggleLockRotation = { viewModel.setLockRotation(!prefs.lockRotation) },
                            onToggleAutoScroll = {
                                autoScrolling = !autoScrolling
                                if (autoScrolling) hudVisible = false
                            }
                        )
                    } else {
                        // Paged Mode (RTL Manga or LTR Comic)
                        val pagerState = rememberPagerState(
                            initialPage = initialPage,
                            pageCount = { pages.size + 1 }
                        )
                        LaunchedEffect(pagerState, currentChapterId) {
                            snapshotFlow { pagerState.isScrollInProgress }
                                .collect { scrolling ->
                                    if (scrolling) hasUserInteractedWithChapter = true
                                }
                        }
                        val onFooterPage = pagerState.currentPage >= pages.size
                        val isRtl = prefs.readerMode == ReaderMode.PAGED_RTL

                        val nextChapterPrefetchCount = if (isLowRam) 2 else 4

                        LaunchedEffect(pagerState.currentPage, containerWidthPx, activeItemKey) {
                            val imageLoader = context.imageLoader
                            val memCache = imageLoader.memoryCache
                            for (offset in listOf(1, 2, 3, -1)) {
                                val p = pages.getOrNull(pagerState.currentPage + offset) ?: continue
                                if (p.file == null || p.isFailed) continue
                                val cacheKey = p.memoryCacheKey(containerWidthPx)
                                if (memCache?.get(MemoryCache.Key(cacheKey)) != null) continue
                                imageLoader.enqueue(
                                    buildReaderImageRequest(context, p, containerWidthPx)
                                )
                            }
                            val remaining = (pages.size - 1) - pagerState.currentPage
                            val progressFrac = (pagerState.currentPage + 1f) / pages.size.coerceAtLeast(1)
                            if (progressFrac >= 0.60f || remaining <= 5) {
                                viewModel.triggerNextChapterPreload(nextChapterPrefetchCount)
                            }
                        }

                        LaunchedEffect(state.nextChapterPrefetchPages, containerWidthPx, activeItemKey, pagerState.currentPage) {
                            val nextPages = state.nextChapterPrefetchPages
                            if (nextPages.isEmpty()) return@LaunchedEffect
                            val remaining = (pages.size - 1) - pagerState.currentPage
                            val progressFrac = (pagerState.currentPage + 1f) / pages.size.coerceAtLeast(1)
                            if (progressFrac < 0.70f && remaining > 4) return@LaunchedEffect
                            val imageLoader = context.imageLoader
                            val memCache = imageLoader.memoryCache
                            for (np in nextPages) {
                                if (np.file == null || np.isFailed) continue
                                val key = np.memoryCacheKey(containerWidthPx)
                                if (memCache?.get(MemoryCache.Key(key)) != null) continue
                                imageLoader.enqueue(
                                    buildReaderImageRequest(context, np, containerWidthPx)
                                )
                            }
                        }

                        LaunchedEffect(pagerState, currentChapterId) {
                            snapshotFlow { pagerState.currentPage }
                                .distinctUntilChanged()
                                .debounce(900L)
                                .collect { pageIdx ->
                                    if (hasUserInteractedWithChapter) {
                                        val clamped = pageIdx.coerceIn(0, (pages.size - 1).coerceAtLeast(0))
                                        val pct = ((clamped + 1).toFloat() / pages.size.coerceAtLeast(1)).coerceIn(0f, 1f)
                                        viewModel.saveProgress(
                                            pageIndex = clamped,
                                            scrollOffset = 0,
                                            percent = pct,
                                            chapterId = currentChapterId,
                                            mangaId = currentMangaId,
                                            totalPages = pages.size
                                        )
                                    }
                                }
                        }

                        DisposableEffect(currentChapterId) {
                            val totalCount = pages.size
                            val capturedChapterId = currentChapterId
                            val capturedMangaId = currentMangaId
                            onDispose {
                                if (hasUserInteractedWithChapter) {
                                    val clamped = pagerState.currentPage.coerceIn(0, (totalCount - 1).coerceAtLeast(0))
                                    val pct = ((clamped + 1).toFloat() / totalCount.coerceAtLeast(1)).coerceIn(0f, 1f)
                                    viewModel.saveProgress(
                                        pageIndex = clamped,
                                        scrollOffset = 0,
                                        percent = pct,
                                        chapterId = capturedChapterId,
                                        mangaId = capturedMangaId,
                                        totalPages = totalCount
                                    )
                                }
                            }
                        }

                        LaunchedEffect(volumeKeyChannel, prefs.volumeKeyNav) {
                            if (!prefs.volumeKeyNav) return@LaunchedEffect
                            volumeKeyChannel.collect { direction ->
                                val target = (pagerState.currentPage + direction).coerceIn(0, pages.size)
                                pagerState.animateScrollToPage(target)
                            }
                        }

                        HorizontalPager(
                            state = pagerState,
                            reverseLayout = isRtl,
                            beyondViewportPageCount = 1,
                            modifier = Modifier
                                .fillMaxSize()
                                .pointerInput(prefs.tapZonesEnabled, isRtl, containerWidthPx, containerHeightPx) {
                                    detectTapGestures(
                                        onDoubleTap = { tap -> applyDoubleTapZoom(tap) },
                                        onTap = { tap ->
                                            if (!prefs.tapZonesEnabled || currentZoomScale > 1.05f) {
                                                hudVisible = !hudVisible
                                                return@detectTapGestures
                                            }
                                            val frac = tap.x / containerWidthPx.toFloat()
                                            val delta = when {
                                                frac < 0.28f -> if (isRtl) 1 else -1
                                                frac > 0.72f -> if (isRtl) -1 else 1
                                                else -> 0
                                            }
                                            if (delta == 0) {
                                                hudVisible = !hudVisible
                                            } else {
                                                scope.launch {
                                                    val target = (pagerState.currentPage + delta).coerceIn(0, pages.size)
                                                    pagerState.animateScrollToPage(target)
                                                }
                                            }
                                        }
                                    )
                                }
                                .graphicsLayer {
                                    scaleX = zoomScale
                                    scaleY = zoomScale
                                    translationX = zoomOffset.x
                                    translationY = zoomOffset.y
                                }
                        ) { pageIndex ->
                            if (pageIndex < pages.size) {
                                val p = pages[pageIndex]
                                PagedPageItem(
                                    page = p,
                                    targetWidthPx = containerWidthPx,
                                    onRetryPage = { viewModel.retryPage(p.index) }
                                )
                            } else {
                                Box(
                                    modifier = Modifier.fillMaxSize(),
                                    contentAlignment = Alignment.Center
                                ) {
                                    ChapterTransitionFooter(
                                        chapterKey = currentChapterId,
                                        isLocalComic = state.isLocalComic,
                                        chapterNumber = state.chapter?.chapterNumber ?: 0.0,
                                        hasPrev = state.prevChapterId != null,
                                        hasNext = state.nextChapterId != null,
                                        nextManhwa = state.nextManhwa,
                                        autoAdvanceActive = onFooterPage &&
                                            chapterReadyForAutoAdvance &&
                                            hasUserInteractedWithChapter &&
                                            !overlayBlockingAutoAdvance &&
                                            !autoJumpCancelledForChapter && (
                                            (state.nextChapterId != null && prefs.autoNextChapter) ||
                                                (state.nextChapterId == null && state.nextManhwa != null && prefs.autoNextManhwa)
                                            ),
                                        autoNextDelayMs = prefs.autoNextChapterDelayMs,
                                        onCancelAutoAdvance = { autoJumpCancelledForChapter = true },
                                        onPrev = {
                                            autoScrolling = false
                                            state.prevChapterId?.let { viewModel.loadChapter(it) }
                                        },
                                        onNext = {
                                            autoScrolling = false
                                            state.nextChapterId?.let { viewModel.loadChapter(it) }
                                        },
                                        onNextManhwa = {
                                            autoScrolling = false
                                            viewModel.loadNextManhwa()
                                        },
                                        onBack = onBack
                                    )
                                }
                            }
                        }

                        val displayPage = pagerState.currentPage.coerceIn(0, (pages.size - 1).coerceAtLeast(0))
                        if (!hudVisible && !showTour) {
                            MinimalProgressChrome(
                                progress = (displayPage + 1f) / pages.size.coerceAtLeast(1),
                                label = "${displayPage + 1}/${pages.size}",
                                autoScrolling = false,
                                onStopAutoScroll = {}
                            )
                        }

                        val prevCh = state.availableChapters.firstOrNull { it.chapterId == state.prevChapterId }
                        val nextCh = state.availableChapters.firstOrNull { it.chapterId == state.nextChapterId }
                        val prevLabel = if (state.isLocalComic) "Sebelumnya" else prevCh?.let { "Ch. ${Formatters.formatChapterNumber(it.chapterNumber)}" } ?: "Awal"
                        val nextLabel = if (state.isLocalComic) "Berikutnya" else nextCh?.let { "Ch. ${Formatters.formatChapterNumber(it.chapterNumber)}" } ?: "Akhir"
                        val curLabel = if (state.isLocalComic) "Daftar" else "Ch. ${Formatters.formatChapterNumber(state.chapter?.chapterNumber ?: 0.0)}"
                        ReaderHudOverlay(
                            visible = hudVisible,
                            title = state.mangaTitle,
                            subtitle = readerSubtitle,
                            currentPage = displayPage,
                            totalPages = pages.size,
                            hasPrevChapter = state.prevChapterId != null,
                            hasNextChapter = state.nextChapterId != null,
                            prevChapterLabel = prevLabel,
                            currentChapterLabel = curLabel,
                            nextChapterLabel = nextLabel,
                            readerMode = prefs.readerMode,
                            lockRotation = prefs.lockRotation,
                            eyeCareFilter = prefs.eyeCareFilter,
                            autoScrolling = false,
                            onBack = onBack,
                            onOpenTour = { openTour() },
                            onOpenChapterSheet = { showChapterSheet = true },
                            onOpenSettingsSheet = { showSettingsSheet = true },
                            onJumpTop = { scope.launch { pagerState.scrollToPage(0) } },
                            onPrevChapter = { openAdjacentChapter(state.prevChapterId) },
                            onNextChapter = { openAdjacentChapter(state.nextChapterId) },
                            onSeekPage = { target -> scope.launch { pagerState.scrollToPage(target) } },
                            onCycleEyeCare = { cycleEyeCare() },
                            onCycleMode = { cyclePagedMode() },
                            onToggleLockRotation = { viewModel.setLockRotation(!prefs.lockRotation) },
                            onToggleAutoScroll = {}
                        )
                    }
                    }

                    // Zoom reset pill
                    if (zoomScale > 1.05f) {
                        Surface(
                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.9f),
                            shape = CircleShape,
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .statusBarsPadding()
                                .padding(top = 12.dp)
                                .clickable {
                                    zoomScale = 1f
                                    zoomOffset = Offset.Zero
                                }
                                .testTag("zoom_reset_pill")
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                            ) {
                                Icon(Icons.Rounded.ZoomOutMap, "Reset zoom", tint = Color.White, modifier = Modifier.size(14.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "${String.format(java.util.Locale.US, "%.1f", zoomScale)}x • Reset",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.White
                                )
                            }
                        }
                    }
                }
            }

            // Eye-care overlay (non-intercepting tint above images)
            when (prefs.eyeCareFilter) {
                EyeCareFilter.NONE -> Unit
                EyeCareFilter.WARM -> Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color(0x33FF9800))
                )
                EyeCareFilter.EXTRA_DIM -> Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color(0x66000000))
                )
            }

            // First-time guided tour overlay sits cleanly above eye-care tint and comic content
            ReaderTourOverlay(
                visible = showTour,
                step = tourStep,
                readerMode = prefs.readerMode,
                tapZonesEnabled = prefs.tapZonesEnabled,
                onStepChange = ::handleTourStepChange,
                onComplete = ::completeTour
            )
        }
    }
}

@Composable
private fun MinimalProgressChrome(
    progress: Float,
    label: String,
    autoScrolling: Boolean,
    onStopAutoScroll: () -> Unit
) {
    Box(modifier = Modifier.fillMaxSize()) {
        LinearProgressIndicator(
            progress = { progress.coerceIn(0f, 1f) },
            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.85f),
            trackColor = Color.Transparent,
            modifier = Modifier
                .fillMaxWidth()
                .height(2.5.dp)
                .align(Alignment.TopCenter)
        )
        Row(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .navigationBarsPadding()
                .padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (autoScrolling) {
                Surface(
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.9f),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier
                        .clickable(onClick = onStopAutoScroll)
                        .testTag("stop_auto_scroll_pill")
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        Icon(Icons.Rounded.Pause, "Stop auto-scroll", tint = Color.White, modifier = Modifier.size(14.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Auto", style = MaterialTheme.typography.labelSmall, color = Color.White)
                    }
                }
            }
            Surface(
                color = Color.Black.copy(alpha = 0.6f),
                shape = RoundedCornerShape(8.dp)
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }
        }
    }
}

private fun clampReaderZoomOffset(
    offset: Offset,
    scale: Float,
    widthPx: Float,
    heightPx: Float
): Offset {
    val maxX = ((widthPx * (scale - 1f)) / 2f).coerceAtLeast(0f)
    val maxY = ((heightPx * (scale - 1f)) / 2f).coerceAtLeast(0f)
    return Offset(
        x = offset.x.coerceIn(-maxX, maxX),
        y = offset.y.coerceIn(-maxY, maxY)
    )
}

private fun buildReaderImageRequest(
    context: android.content.Context,
    page: ReaderPageModel,
    targetWidthPx: Int
): ImageRequest = ImageRequest.Builder(context)
    .data(page.file)
    .memoryCacheKey(page.memoryCacheKey(targetWidthPx))
    .size(Size(targetWidthPx, Dimension.Undefined))
    .diskCachePolicy(CachePolicy.DISABLED) // Already local; skip redundant disk cache copy!
    .bitmapConfig(Bitmap.Config.RGB_565)
    .precision(Precision.INEXACT)
    .crossfade(false)
    .build()

@Composable
private fun FailedPagePlaceholder(
    page: ReaderPageModel,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .background(Color(0xFF141418))
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = Icons.Rounded.BrokenImage,
            contentDescription = "Halaman ${page.index} gagal dimuat",
            tint = MaterialTheme.colorScheme.error,
            modifier = Modifier.size(40.dp)
        )
        Spacer(modifier = Modifier.height(10.dp))
        Text(
            text = "Halaman ${page.index} gagal dimuat",
            style = MaterialTheme.typography.titleSmall,
            color = Color.White
        )
        if (!page.error.isNullOrBlank()) {
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = page.error,
                style = MaterialTheme.typography.bodySmall,
                color = Color.White.copy(alpha = 0.7f),
                textAlign = TextAlign.Center
            )
        }
        Spacer(modifier = Modifier.height(14.dp))
        if (page.isRetrying) {
            CircularProgressIndicator(
                modifier = Modifier.size(28.dp),
                strokeWidth = 2.5.dp,
                color = MaterialTheme.colorScheme.primary
            )
        } else if (page.srcUrl.isNotBlank()) {
            OutlinedButton(
                onClick = onRetry,
                modifier = Modifier
                    .height(48.dp)
                    .testTag("retry_page_${page.index}_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Refresh,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text("Muat Ulang Halaman ${page.index}")
            }
        }
    }
}

@Composable
private fun WebtoonPageItem(
    page: ReaderPageModel,
    targetWidthPx: Int,
    onRetryPage: () -> Unit
) {
    val file = page.file
    if (file == null || page.isFailed) {
        FailedPagePlaceholder(
            page = page,
            onRetry = onRetryPage,
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(page.aspectRatio.coerceAtLeast(0.75f))
        )
        return
    }
    val context = LocalContext.current
    val request = remember(file.absolutePath, page.fileModified, page.fileSize, targetWidthPx) {
        buildReaderImageRequest(context, page, targetWidthPx)
    }
    var resolvedRatio by remember(file.absolutePath, page.fileModified, page.fileSize, page.width, page.height) {
        mutableStateOf(if (page.hasKnownBounds) page.aspectRatio else null)
    }
    var isLoaded by remember(file.absolutePath, page.fileModified, page.fileSize) {
        mutableStateOf(false)
    }
    val ratio = resolvedRatio
    val sizeModifier = if (ratio != null) {
        Modifier
            .fillMaxWidth()
            .aspectRatio(ratio)
    } else {
        Modifier
            .fillMaxWidth()
            .wrapContentHeight()
            .heightIn(min = 120.dp)
    }
    Box(
        modifier = sizeModifier.then(
            if (isLoaded) Modifier else Modifier.background(Color(0xFF0A0A0C))
        ),
        contentAlignment = Alignment.Center
    ) {
        AsyncImage(
            model = request,
            contentDescription = "Halaman ${page.index}",
            contentScale = ContentScale.FillWidth,
            onSuccess = { success ->
                isLoaded = true
                val drawable = success.result.drawable
                val iw = drawable.intrinsicWidth
                val ih = drawable.intrinsicHeight
                if (iw > 0 && ih > 0) {
                    val trueRatio = (iw.toFloat() / ih.toFloat()).coerceIn(0.05f, 10.0f)
                    val current = resolvedRatio
                    if (current == null || kotlin.math.abs(trueRatio - current) > 0.015f) {
                        resolvedRatio = trueRatio
                    }
                }
            },
            modifier = if (ratio != null) Modifier.fillMaxSize() else Modifier.fillMaxWidth().wrapContentHeight()
        )
    }
}

@Composable
private fun PagedPageItem(
    page: ReaderPageModel,
    targetWidthPx: Int,
    onRetryPage: () -> Unit
) {
    val file = page.file
    if (file == null || page.isFailed) {
        FailedPagePlaceholder(
            page = page,
            onRetry = onRetryPage,
            modifier = Modifier.fillMaxSize()
        )
        return
    }
    val context = LocalContext.current
    val request = remember(file.absolutePath, page.fileModified, page.fileSize, targetWidthPx) {
        buildReaderImageRequest(context, page, targetWidthPx)
    }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black),
        contentAlignment = Alignment.Center
    ) {
        AsyncImage(
            model = request,
            contentDescription = "Halaman ${page.index}",
            contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxSize()
        )
    }
}

@Composable
private fun ChapterTransitionFooter(
    chapterKey: String,
    isLocalComic: Boolean,
    chapterNumber: Double,
    hasPrev: Boolean,
    hasNext: Boolean,
    nextManhwa: NextManhwaTarget?,
    autoAdvanceActive: Boolean,
    autoNextDelayMs: Int,
    onCancelAutoAdvance: () -> Unit,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onNextManhwa: () -> Unit,
    onBack: () -> Unit
) {
    val safeDelayMs = autoNextDelayMs.coerceIn(300, 10_000)
    var progress by remember(autoAdvanceActive, safeDelayMs, chapterKey) { mutableFloatStateOf(0f) }
    var remainingMs by remember(autoAdvanceActive, safeDelayMs, chapterKey) { mutableIntStateOf(safeDelayMs) }
    var jumpFiredForChapter by remember(chapterKey) { mutableStateOf(false) }
    val currentOnNext by rememberUpdatedState(onNext)
    val currentOnNextManhwa by rememberUpdatedState(onNextManhwa)

    LaunchedEffect(autoAdvanceActive, safeDelayMs, chapterKey, hasNext, nextManhwa?.chapterId) {
        if (!autoAdvanceActive || jumpFiredForChapter) {
            progress = 0f
            remainingMs = safeDelayMs
            return@LaunchedEffect
        }
        val totalNanos = safeDelayMs * 1_000_000L
        val startNanos = withFrameNanos { it }
        remainingMs = safeDelayMs
        while (true) {
            val nowNanos = withFrameNanos { it }
            val elapsedNanos = (nowNanos - startNanos).coerceAtLeast(0L)
            val frac = (elapsedNanos.toFloat() / totalNanos.toFloat()).coerceIn(0f, 1f)
            progress = frac
            val leftMs = ((totalNanos - elapsedNanos) / 1_000_000L).toInt().coerceAtLeast(0)
            remainingMs = leftMs
            if (elapsedNanos >= totalNanos) break
        }
        if (!jumpFiredForChapter) {
            jumpFiredForChapter = true
            progress = 1f
            if (hasNext) {
                currentOnNext()
            } else if (nextManhwa != null) {
                currentOnNextManhwa()
            }
        }
    }

    val delayBadge = if (safeDelayMs < 1000) {
        "${safeDelayMs}ms"
    } else {
        "${kotlin.math.ceil(remainingMs / 1000.0).toInt().coerceAtLeast(1)} dtk"
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(Color(0xFF0D0E12))
    ) {
        // Dedicated full-width auto-chapter loading bar glued right under the last image
        if (autoAdvanceActive || hasNext || nextManhwa != null) {
            LinearProgressIndicator(
                progress = { if (autoAdvanceActive) progress else 0f },
                color = MaterialTheme.colorScheme.primary,
                trackColor = Color.White.copy(alpha = if (autoAdvanceActive) 0.18f else 0.08f),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .testTag("auto_next_loading_bar")
            )
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = if (isLocalComic) {
                    "Akhir Komik"
                } else {
                    "Akhir Chapter ${Formatters.formatChapterNumber(chapterNumber)}"
                },
                style = MaterialTheme.typography.titleMedium,
                color = Color.White
            )

            if (autoAdvanceActive) {
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AutoAwesome,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = if (hasNext) {
                            "Otomatis lanjut dalam $delayBadge…"
                        } else if (isLocalComic) {
                            "Otomatis ke komik berikut ($delayBadge): ${nextManhwa?.mangaTitle?.take(22).orEmpty()}"
                        } else {
                            "Otomatis ke manhwa berikut ($delayBadge): ${nextManhwa?.mangaTitle?.take(22).orEmpty()}"
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                Spacer(modifier = Modifier.height(6.dp))
            OutlinedButton(
                onClick = onCancelAutoAdvance,
                modifier = Modifier
                    .height(48.dp)
                    .testTag("cancel_auto_advance_button")
            ) {
                Icon(Icons.Rounded.Close, null, tint = Color.White, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Batal Auto-Loncat", color = Color.White)
            }
        }

        Spacer(modifier = Modifier.height(16.dp))
        if (hasNext) {
            Button(
                onClick = onNext,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp)
                    .testTag("next_chapter_button")
            ) {
                Text(
                    text = stringResource(R.string.next_chapter_cta),
                    style = MaterialTheme.typography.titleSmall
                )
                Spacer(modifier = Modifier.width(8.dp))
                Icon(Icons.AutoMirrored.Rounded.ArrowForward, contentDescription = null)
            }
            Spacer(modifier = Modifier.height(10.dp))
        } else if (nextManhwa != null) {
            Button(
                onClick = onNextManhwa,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(58.dp)
                    .testTag("next_manhwa_button")
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (isLocalComic) "Komik Lokal Berikutnya" else "Manhwa Berikutnya",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White.copy(alpha = 0.85f)
                    )
                    Text(
                        text = if (isLocalComic) {
                            nextManhwa.mangaTitle
                        } else {
                            "${nextManhwa.mangaTitle} • Ch. ${Formatters.formatChapterNumber(nextManhwa.chapterNumber)}"
                        },
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Icon(Icons.AutoMirrored.Rounded.ArrowForward, contentDescription = null)
            }
            Spacer(modifier = Modifier.height(10.dp))
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (hasPrev) {
                OutlinedButton(
                    onClick = onPrev,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("prev_chapter_button")
                ) {
                    Text(
                        text = if (isLocalComic) "Sebelumnya" else stringResource(R.string.prev_chapter_cta),
                        color = Color.White
                    )
                }
            }
            OutlinedButton(
                onClick = onBack,
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
            ) {
                Text(if (isLocalComic) "Katalog Lokal" else "Daftar Chapter", color = Color.White)
            }
        }
        }
    }
}
