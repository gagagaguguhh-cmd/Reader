package com.example.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material.icons.automirrored.rounded.List
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.Brightness6
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.ScreenLockRotation
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.VerticalAlignTop
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.local.ChapterEntity
import com.example.data.local.EyeCareFilter
import com.example.data.local.LocalComicEntity
import com.example.data.local.ReaderMargin
import com.example.data.local.ReaderMode
import com.example.util.Formatters

private val ReaderHudSurface = Color(0xF5101218)
private val ReaderHudBorder = Color.White.copy(alpha = 0.09f)

/**
 * Clean, distraction-free reader chrome: compact top bar + sleek floating bottom dock
 * with separated Page Slider, explicit Chapter Navigation bar, and 4 quick actions.
 */
@Composable
fun ReaderHudOverlay(
    visible: Boolean,
    title: String,
    subtitle: String,
    currentPage: Int,
    totalPages: Int,
    hasPrevChapter: Boolean,
    hasNextChapter: Boolean,
    prevChapterLabel: String = "Sebelumnya",
    currentChapterLabel: String = "Daftar",
    nextChapterLabel: String = "Berikutnya",
    readerMode: ReaderMode,
    lockRotation: Boolean,
    eyeCareFilter: EyeCareFilter,
    autoScrolling: Boolean,
    onBack: () -> Unit,
    onOpenTour: () -> Unit,
    onOpenChapterSheet: () -> Unit,
    onOpenSettingsSheet: () -> Unit,
    onJumpTop: () -> Unit,
    onPrevChapter: () -> Unit,
    onNextChapter: () -> Unit,
    onSeekPage: (Int) -> Unit,
    onCycleEyeCare: () -> Unit,
    onCycleMode: () -> Unit,
    onToggleLockRotation: () -> Unit,
    onToggleAutoScroll: () -> Unit
) {
    val primary = MaterialTheme.colorScheme.primary
    val safeTotal = totalPages.coerceAtLeast(1)
    val safeCurrent = currentPage.coerceIn(0, safeTotal - 1)
    var isScrubbing by remember { mutableStateOf(false) }

    Box(modifier = Modifier.fillMaxSize()) {
        // Compact Top Bar
        AnimatedVisibility(
            visible = visible,
            enter = fadeIn() + slideInVertically { -it / 2 },
            exit = fadeOut() + slideOutVertically { -it / 2 },
            modifier = Modifier.align(Alignment.TopCenter)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(Color(0xF50C0E13), Color(0xCC0C0E13), Color.Transparent)
                        )
                    )
            ) {
                Surface(
                    color = ReaderHudSurface,
                    shape = RoundedCornerShape(bottomStart = 18.dp, bottomEnd = 18.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(
                            width = 0.75.dp,
                            color = ReaderHudBorder,
                            shape = RoundedCornerShape(bottomStart = 18.dp, bottomEnd = 18.dp)
                        )
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .statusBarsPadding()
                            .padding(horizontal = 4.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(
                            onClick = onBack,
                            modifier = Modifier.testTag("reader_back_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                contentDescription = "Kembali",
                                tint = Color.White
                            )
                        }
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 4.dp)
                        ) {
                            Text(
                                text = title,
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "$subtitle • Hal ${safeCurrent + 1}/$safeTotal",
                                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                color = Color.White.copy(alpha = 0.68f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        IconButton(
                            onClick = onOpenTour,
                            modifier = Modifier.testTag("reader_help_tour_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.HelpOutline,
                                contentDescription = "Panduan baca",
                                tint = Color.White.copy(alpha = 0.88f),
                                modifier = Modifier.size(21.dp)
                            )
                        }
                        IconButton(
                            onClick = onOpenChapterSheet,
                            modifier = Modifier.testTag("reader_chapter_sheet_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.List,
                                contentDescription = "Daftar chapter",
                                tint = Color.White
                            )
                        }
                        IconButton(
                            onClick = onToggleLockRotation,
                            modifier = Modifier.testTag("reader_lock_rotation_button")
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(CircleShape)
                                    .background(if (lockRotation) primary.copy(alpha = 0.22f) else Color.Transparent)
                            ) {
                                Icon(
                                    imageVector = if (lockRotation) {
                                        Icons.Rounded.ScreenLockRotation
                                    } else {
                                        Icons.Rounded.LockOpen
                                    },
                                    contentDescription = if (lockRotation) "Buka kunci rotasi" else "Kunci rotasi layar",
                                    tint = if (lockRotation) primary else Color.White,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                }
            }
        }

        // Bottom Floating Dock (3 clean layers: Page Scrubber | Chapter Nav Bar | 4 Quick Actions)
        AnimatedVisibility(
            visible = visible,
            enter = fadeIn() + slideInVertically { it / 2 },
            exit = fadeOut() + slideOutVertically { it / 2 },
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(Color.Transparent, Color(0xBB0A0B0F), Color(0xF50A0B0F))
                        )
                    )
                    .navigationBarsPadding()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // Floating page bubble shown only while dragging the slider
                AnimatedVisibility(
                    visible = isScrubbing,
                    enter = fadeIn(),
                    exit = fadeOut()
                ) {
                    Surface(
                        color = primary,
                        shape = RoundedCornerShape(999.dp),
                        shadowElevation = 6.dp
                    ) {
                        Text(
                            text = "Hal ${safeCurrent + 1} / $safeTotal",
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontWeight = FontWeight.Bold,
                                fontFeatureSettings = "tnum"
                            ),
                            color = Color.White,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                        )
                    }
                }

                Surface(
                    color = ReaderHudSurface,
                    shape = RoundedCornerShape(22.dp),
                    shadowElevation = 12.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 520.dp)
                        .border(0.75.dp, ReaderHudBorder, RoundedCornerShape(22.dp))
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        // Layer 1: Pure Page Slider (no confusing chapter arrows glued to page numbers!)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = "${safeCurrent + 1}",
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontWeight = FontWeight.SemiBold,
                                    fontFeatureSettings = "tnum"
                                ),
                                color = Color.White,
                                modifier = Modifier.widthIn(min = 22.dp),
                                textAlign = TextAlign.End
                            )

                            ReaderSlimSlider(
                                value = safeCurrent.toFloat(),
                                onValueChange = {
                                    isScrubbing = true
                                    onSeekPage(it.toInt().coerceIn(0, safeTotal - 1))
                                },
                                onValueChangeFinished = { isScrubbing = false },
                                valueRange = 0f..(safeTotal - 1).coerceAtLeast(1).toFloat(),
                                accent = primary,
                                trackColor = Color.White.copy(alpha = 0.18f),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("reader_page_slider")
                            )

                            Text(
                                text = "$safeTotal",
                                style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                                color = Color.White.copy(alpha = 0.65f),
                                modifier = Modifier.widthIn(min = 22.dp),
                                textAlign = TextAlign.Start
                            )
                        }

                        // Layer 2: Dedicated, unmistakable Prev / Chapter List / Next Bar
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            ChapterNavPill(
                                icon = Icons.Rounded.SkipPrevious,
                                label = prevChapterLabel,
                                enabled = hasPrevChapter,
                                leadingIcon = true,
                                onClick = onPrevChapter,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("reader_quick_prev_chapter")
                            )

                            Surface(
                                color = Color.White.copy(alpha = 0.08f),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable(onClick = onOpenChapterSheet)
                                    .testTag("reader_center_chapter_pill")
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.Center,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                                ) {
                                    Text(
                                        text = currentChapterLabel,
                                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                        color = Color.White,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Spacer(modifier = Modifier.width(2.dp))
                                    Icon(
                                        imageVector = Icons.Rounded.KeyboardArrowDown,
                                        contentDescription = "Pilih chapter",
                                        tint = Color.White.copy(alpha = 0.72f),
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }

                            ChapterNavPill(
                                icon = Icons.Rounded.SkipNext,
                                label = nextChapterLabel,
                                enabled = hasNextChapter,
                                leadingIcon = false,
                                onClick = onNextChapter,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("reader_quick_next_chapter")
                            )
                        }

                        HorizontalDivider(color = Color.White.copy(alpha = 0.07f))

                        // Layer 3: 4 Quick Actions
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            QuickDockAction(
                                icon = Icons.Rounded.VerticalAlignTop,
                                label = "Ke Atas",
                                active = false,
                                onClick = onJumpTop,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("reader_jump_top_button")
                            )

                            if (readerMode == ReaderMode.WEBTOON) {
                                QuickDockAction(
                                    icon = if (autoScrolling) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                    label = if (autoScrolling) "Berhenti" else "Auto-Scroll",
                                    active = autoScrolling,
                                    onClick = onToggleAutoScroll,
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("hud_auto_scroll_toggle")
                                )
                            } else {
                                QuickDockAction(
                                    icon = Icons.AutoMirrored.Rounded.MenuBook,
                                    label = if (readerMode == ReaderMode.PAGED_RTL) "RTL" else "LTR",
                                    active = true,
                                    onClick = onCycleMode,
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("reader_quick_mode_button")
                                )
                            }

                            val filterAccent = when (eyeCareFilter) {
                                EyeCareFilter.NONE -> Color.White.copy(alpha = 0.85f)
                                EyeCareFilter.WARM -> Color(0xFFFFB74D)
                                EyeCareFilter.EXTRA_DIM -> Color(0xFF90CAF9)
                            }
                            QuickDockAction(
                                icon = Icons.Rounded.Visibility,
                                label = eyeCareFilter.label,
                                active = eyeCareFilter != EyeCareFilter.NONE,
                                activeColor = filterAccent,
                                onClick = onCycleEyeCare,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("reader_quick_filter_button")
                            )

                            QuickDockAction(
                                icon = Icons.Rounded.Tune,
                                label = "Setelan",
                                active = false,
                                onClick = onOpenSettingsSheet,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("reader_settings_button")
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ChapterNavPill(
    icon: ImageVector,
    label: String,
    enabled: Boolean,
    leadingIcon: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val bg = if (enabled) Color.White.copy(alpha = 0.09f) else Color.White.copy(alpha = 0.03f)
    val fg = if (enabled) Color.White else Color.White.copy(alpha = 0.30f)
    Surface(
        color = bg,
        shape = RoundedCornerShape(12.dp),
        modifier = modifier
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(enabled = enabled, onClick = onClick)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 10.dp)
        ) {
            if (leadingIcon) {
                Icon(icon, contentDescription = null, tint = fg, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(3.dp))
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium.copy(
                    fontWeight = if (enabled) FontWeight.SemiBold else FontWeight.Normal,
                    fontFeatureSettings = "tnum"
                ),
                color = fg,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (!leadingIcon) {
                Spacer(modifier = Modifier.width(3.dp))
                Icon(icon, contentDescription = null, tint = fg, modifier = Modifier.size(18.dp))
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReaderSlimSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    valueRange: ClosedFloatingPointRange<Float>,
    accent: Color,
    trackColor: Color,
    modifier: Modifier = Modifier,
    onValueChangeFinished: (() -> Unit)? = null
) {
    val interactionSource = remember { MutableInteractionSource() }
    Slider(
        value = value,
        onValueChange = onValueChange,
        onValueChangeFinished = onValueChangeFinished,
        valueRange = valueRange,
        interactionSource = interactionSource,
        colors = SliderDefaults.colors(
            thumbColor = accent,
            activeTrackColor = accent,
            inactiveTrackColor = trackColor
        ),
        thumb = {
            Box(
                modifier = Modifier
                    .size(18.dp)
                    .clip(CircleShape)
                    .background(Color.White)
                    .border(2.5.dp, accent, CircleShape)
            )
        },
        track = { sliderState ->
            val range = (sliderState.valueRange.endInclusive - sliderState.valueRange.start).coerceAtLeast(0.001f)
            val fraction = ((sliderState.value - sliderState.valueRange.start) / range).coerceIn(0f, 1f)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(5.dp)
                    .clip(CircleShape)
                    .background(trackColor)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(fraction)
                        .height(5.dp)
                        .clip(CircleShape)
                        .background(accent)
                )
            }
        },
        modifier = modifier
    )
}

@Composable
private fun QuickDockAction(
    icon: ImageVector,
    label: String,
    active: Boolean,
    activeColor: Color = MaterialTheme.colorScheme.primary,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val contentTint = if (active) activeColor else Color.White.copy(alpha = 0.84f)
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        modifier = modifier
            .heightIn(min = 50.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(if (active) activeColor.copy(alpha = 0.14f) else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(vertical = 6.dp, horizontal = 4.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = contentTint,
            modifier = Modifier.size(20.dp)
        )
        Spacer(modifier = Modifier.height(3.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(
                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium
            ),
            color = contentTint,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * Clean, tabbed Reader Settings Bottom Sheet (Tampilan | Navigasi).
 * Uses unified segmented controls and slim sliders — zero card-in-card clutter.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReaderSettingsSheet(
    readerMode: ReaderMode,
    brightness: Float,
    lockRotation: Boolean,
    autoNextChapter: Boolean,
    autoNextChapterDelayMs: Int,
    autoNextManhwa: Boolean,
    eyeCareFilter: EyeCareFilter,
    readerMargin: ReaderMargin,
    autoScrolling: Boolean,
    autoScrollSpeed: Float,
    tapZonesEnabled: Boolean,
    volumeKeyNav: Boolean,
    onChangeMode: (ReaderMode) -> Unit,
    onChangeBrightness: (Float) -> Unit,
    onToggleLockRotation: () -> Unit,
    onToggleAutoNextChapter: () -> Unit,
    onChangeAutoNextChapterDelay: (Int) -> Unit,
    onToggleAutoNextManhwa: () -> Unit,
    onChangeEyeCare: (EyeCareFilter) -> Unit,
    onChangeMargin: (ReaderMargin) -> Unit,
    onToggleAutoScroll: () -> Unit,
    onChangeAutoScrollSpeed: (Float) -> Unit,
    onToggleTapZones: () -> Unit,
    onToggleVolumeKeyNav: () -> Unit,
    onReplayTour: () -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var selectedTab by remember { mutableIntStateOf(0) } // 0 = Tampilan, 1 = Navigasi
    val primary = MaterialTheme.colorScheme.primary
    val speedLabel = when {
        autoScrollSpeed < 180f -> "Pelan"
        autoScrollSpeed < 340f -> "Sedang"
        autoScrollSpeed < 520f -> "Cepat"
        else -> "Ekstra Cepat"
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 22.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Minimal header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Setelan Baca",
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Rounded.Close, contentDescription = "Tutup")
                }
            }

            // Clean 2-tab segmented switcher
            SegmentedPillBar(
                options = listOf("Tampilan", "Navigasi"),
                selectedIndex = selectedTab,
                onSelect = { selectedTab = it }
            )

            AnimatedContent(
                targetState = selectedTab,
                transitionSpec = { fadeIn() togetherWith fadeOut() },
                label = "readerSettingsTab"
            ) { tab ->
                if (tab == 0) {
                    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        // Mode Baca
                        SheetControlGroup(label = "MODE BACA") {
                            SegmentedPillBar(
                                options = listOf("Webtoon", "Manga RTL", "Komik LTR"),
                                selectedIndex = when (readerMode) {
                                    ReaderMode.WEBTOON -> 0
                                    ReaderMode.PAGED_RTL -> 1
                                    ReaderMode.PAGED_LTR -> 2
                                },
                                onSelect = { idx ->
                                    onChangeMode(
                                        when (idx) {
                                            0 -> ReaderMode.WEBTOON
                                            1 -> ReaderMode.PAGED_RTL
                                            else -> ReaderMode.PAGED_LTR
                                        }
                                    )
                                },
                                optionTestTags = listOf(
                                    "reader_mode_webtoon",
                                    "reader_mode_paged_rtl",
                                    "reader_mode_paged_ltr"
                                )
                            )
                        }

                        // Filter Kenyamanan Mata
                        SheetControlGroup(label = "FILTER MATA") {
                            SegmentedPillBar(
                                options = EyeCareFilter.entries.map { it.label },
                                selectedIndex = EyeCareFilter.entries.indexOf(eyeCareFilter),
                                onSelect = { idx -> onChangeEyeCare(EyeCareFilter.entries[idx]) },
                                optionTestTags = EyeCareFilter.entries.map { "eye_care_${it.name.lowercase()}" }
                            )
                        }

                        // Margin Samping (Webtoon)
                        if (readerMode == ReaderMode.WEBTOON) {
                            SheetControlGroup(label = "MARGIN SAMPING") {
                                SegmentedPillBar(
                                    options = ReaderMargin.entries.map { it.label },
                                    selectedIndex = ReaderMargin.entries.indexOf(readerMargin),
                                    onSelect = { idx -> onChangeMargin(ReaderMargin.entries[idx]) },
                                    optionTestTags = ReaderMargin.entries.map { "margin_${it.name.lowercase()}" }
                                )
                            }
                        }

                        // Kecerahan Layar
                        val isAutoBrightness = brightness < 0f
                        SheetControlGroup(
                            label = "KECERAHAN LAYAR",
                            trailing = {
                                TextButton(
                                    onClick = { onChangeBrightness(-1f) },
                                    modifier = Modifier.testTag("reader_brightness_auto_button")
                                ) {
                                    Text(
                                        text = if (isAutoBrightness) "Auto ✓" else "Auto (${(brightness * 100).toInt()}%)",
                                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                        color = if (isAutoBrightness) primary else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Brightness6,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp)
                                )
                                ReaderSlimSlider(
                                    value = if (isAutoBrightness) 0.5f else brightness.coerceIn(0.05f, 1f),
                                    onValueChange = onChangeBrightness,
                                    valueRange = 0.05f..1f,
                                    accent = primary,
                                    trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("reader_brightness_slider")
                                )
                            }
                        }

                        // Auto-Scroll (Webtoon) — compact row + slider
                        if (readerMode == ReaderMode.WEBTOON) {
                            SheetControlGroup(
                                label = "GULIR OTOMATIS",
                                trailing = {
                                    Text(
                                        text = speedLabel,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            ) {
                                Surface(
                                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                                    shape = RoundedCornerShape(16.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Text(
                                                text = if (autoScrolling) "Sedang berjalan" else "Gulir otomatis layar",
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = MaterialTheme.colorScheme.onSurface
                                            )
                                            Surface(
                                                onClick = {
                                                    onToggleAutoScroll()
                                                    if (!autoScrolling) onDismiss()
                                                },
                                                color = if (autoScrolling) primary else MaterialTheme.colorScheme.surfaceContainerHigh,
                                                shape = RoundedCornerShape(999.dp),
                                                modifier = Modifier.heightIn(min = 48.dp)
                                            ) {
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                                                ) {
                                                    Icon(
                                                        imageVector = if (autoScrolling) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                                        contentDescription = null,
                                                        tint = if (autoScrolling) Color.White else MaterialTheme.colorScheme.onSurface,
                                                        modifier = Modifier.size(16.dp)
                                                    )
                                                    Spacer(modifier = Modifier.width(4.dp))
                                                    Text(
                                                        text = if (autoScrolling) "Berhenti" else "Mulai",
                                                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                                        color = if (autoScrolling) Color.White else MaterialTheme.colorScheme.onSurface
                                                    )
                                                }
                                            }
                                        }
                                        ReaderSlimSlider(
                                            value = autoScrollSpeed,
                                            onValueChange = onChangeAutoScrollSpeed,
                                            valueRange = 80f..700f,
                                            accent = primary,
                                            trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .testTag("auto_scroll_speed_slider")
                                        )
                                    }
                                }
                            }
                        }
                        // Auto Lanjut Chapter — visible immediately on opening Setelan Baca
                        SheetControlGroup(label = "AUTO LANJUT CHAPTER") {
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                shape = RoundedCornerShape(16.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(bottom = if (autoNextChapter || autoNextManhwa) 12.dp else 0.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    ReaderToggleRow(
                                        title = "Auto Lanjut Chapter",
                                        hint = "Tampilkan bar loading di bawah gambar terakhir",
                                        checked = autoNextChapter,
                                        onCheckedChange = { onToggleAutoNextChapter() },
                                        testTag = "hud_auto_next_chapter"
                                    )
                                    AnimatedVisibility(visible = autoNextChapter || autoNextManhwa) {
                                        Box(modifier = Modifier.padding(horizontal = 12.dp)) {
                                            SegmentedPillBar(
                                                options = listOf("300ms", "1 dtk", "2 dtk", "5 dtk"),
                                                selectedIndex = when (autoNextChapterDelayMs) {
                                                    300 -> 0
                                                    1000 -> 1
                                                    2000 -> 2
                                                    else -> 3
                                                },
                                                onSelect = { idx ->
                                                    onChangeAutoNextChapterDelay(
                                                        when (idx) {
                                                            0 -> 300
                                                            1 -> 1000
                                                            2 -> 2000
                                                            else -> 5000
                                                        }
                                                    )
                                                },
                                                optionTestTags = listOf(
                                                    "auto_next_delay_300",
                                                    "auto_next_delay_1000",
                                                    "auto_next_delay_2000",
                                                    "auto_next_delay_5000"
                                                )
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                } else {
                    // Tab 2: Navigasi & Otomatisasi
                    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        SheetControlGroup(label = "PINDAH CHAPTER") {
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                shape = RoundedCornerShape(16.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column {
                                    ReaderToggleRow(
                                        title = "Lanjut Chapter Otomatis",
                                        hint = "Buka bab berikutnya saat selesai baca",
                                        checked = autoNextChapter,
                                        onCheckedChange = { onToggleAutoNextChapter() },
                                        testTag = "hud_auto_next_chapter_nav"
                                    )
                                    HorizontalDivider(
                                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                                        thickness = 0.75.dp,
                                        modifier = Modifier.padding(horizontal = 14.dp)
                                    )
                                    ReaderToggleRow(
                                        title = "Lanjut Judul Otomatis",
                                        hint = "Pindah ke komik offline lain saat tamat",
                                        checked = autoNextManhwa,
                                        onCheckedChange = { onToggleAutoNextManhwa() },
                                        testTag = "hud_auto_next_manhwa"
                                    )
                                }
                            }
                        }

                        AnimatedVisibility(visible = autoNextChapter || autoNextManhwa) {
                            SheetControlGroup(label = "JEDA LONCAT OTOMATIS") {
                                SegmentedPillBar(
                                    options = listOf("300ms", "1 dtk", "2 dtk", "5 dtk"),
                                    selectedIndex = when (autoNextChapterDelayMs) {
                                        300 -> 0
                                        1000 -> 1
                                        2000 -> 2
                                        else -> 3
                                    },
                                    onSelect = { idx ->
                                        onChangeAutoNextChapterDelay(
                                            when (idx) {
                                                0 -> 300
                                                1 -> 1000
                                                2 -> 2000
                                                else -> 5000
                                            }
                                        )
                                    },
                                    optionTestTags = listOf(
                                        "auto_next_delay_300_nav",
                                        "auto_next_delay_1000_nav",
                                        "auto_next_delay_2000_nav",
                                        "auto_next_delay_5000_nav"
                                    )
                                )
                            }
                        }

                        SheetControlGroup(label = "KONTROL SENTUH & TOMBOL") {
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                shape = RoundedCornerShape(16.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column {
                                    ReaderToggleRow(
                                        title = "Ketuk Tepi Layar",
                                        hint = "Kiri/kanan pindah, tengah buka menu",
                                        checked = tapZonesEnabled,
                                        onCheckedChange = { onToggleTapZones() },
                                        testTag = "hud_tap_zones"
                                    )
                                    HorizontalDivider(
                                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                                        thickness = 0.75.dp,
                                        modifier = Modifier.padding(horizontal = 14.dp)
                                    )
                                    ReaderToggleRow(
                                        title = "Tombol Volume",
                                        hint = "Pindah halaman pakai tombol Vol +/-",
                                        checked = volumeKeyNav,
                                        onCheckedChange = { onToggleVolumeKeyNav() },
                                        testTag = "hud_volume_key_nav"
                                    )
                                    HorizontalDivider(
                                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                                        thickness = 0.75.dp,
                                        modifier = Modifier.padding(horizontal = 14.dp)
                                    )
                                    ReaderToggleRow(
                                        title = "Kunci Rotasi Layar",
                                        hint = "Tahan posisi layar saat membaca",
                                        checked = lockRotation,
                                        onCheckedChange = { onToggleLockRotation() },
                                        testTag = "hud_lock_rotation_switch"
                                    )
                                }
                            }
                        }

                        TextButton(
                            onClick = {
                                onDismiss()
                                onReplayTour()
                            },
                            modifier = Modifier
                                .align(Alignment.CenterHorizontally)
                                .testTag("reader_replay_tour_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.HelpOutline,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Putar Ulang Panduan Baca")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SheetControlGroup(
    label: String,
    trailing: (@Composable () -> Unit)? = null,
    content: @Composable () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f)
            )
            trailing?.invoke()
        }
        content()
    }
}

@Composable
private fun SegmentedPillBar(
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    optionTestTags: List<String> = emptyList()
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            options.forEachIndexed { idx, label ->
                val selected = idx == selectedIndex
                val tagMod = optionTestTags.getOrNull(idx)?.let { Modifier.testTag(it) } ?: Modifier
                Surface(
                    color = if (selected) MaterialTheme.colorScheme.primary else Color.Transparent,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { onSelect(idx) }
                        .then(tagMod)
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 10.dp)
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
                            ),
                            color = if (selected) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ReaderToggleRow(
    title: String,
    hint: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = hint,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(testTag)
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QuickChapterSwitcherSheet(
    title: String,
    chapters: List<ChapterEntity>,
    currentChapterId: String?,
    onSelectChapter: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = false)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Pindah Chapter Cepat",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        text = title,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Rounded.Close, contentDescription = "Tutup")
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp)
            ) {
                items(chapters.asReversed(), key = { it.chapterId }) { ch ->
                    val isCurrent = ch.chapterId == currentChapterId
                    Surface(
                        color = if (isCurrent) {
                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                        } else {
                            Color.Transparent
                        },
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                onSelectChapter(ch.chapterId)
                                onDismiss()
                            }
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Chapter ${Formatters.formatChapterNumber(ch.chapterNumber)}",
                                style = MaterialTheme.typography.titleSmall,
                                color = if (isCurrent) {
                                    MaterialTheme.colorScheme.primary
                                } else if (ch.isRead) {
                                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                },
                                modifier = Modifier.weight(1f)
                            )
                            if (ch.isDownloaded) {
                                Icon(
                                    imageVector = Icons.Rounded.DownloadDone,
                                    contentDescription = "Offline",
                                    tint = MaterialTheme.colorScheme.secondary,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QuickLocalComicSwitcherSheet(
    comics: List<LocalComicEntity>,
    currentComicId: String?,
    onSelectComic: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = false)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Pindah Komik Lokal",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        text = "${comics.size} arsip ZIP di katalog lokal",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Rounded.Close, contentDescription = "Tutup")
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp)
            ) {
                items(comics, key = { it.comicId }) { comic ->
                    val isCurrent = comic.comicId == currentComicId
                    Surface(
                        color = if (isCurrent) {
                            MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f)
                        } else {
                            Color.Transparent
                        },
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                onSelectComic(comic.comicId)
                                onDismiss()
                            }
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = comic.title,
                                    style = MaterialTheme.typography.titleSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    color = if (isCurrent) {
                                        MaterialTheme.colorScheme.secondary
                                    } else if (comic.isRead) {
                                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f)
                                    } else {
                                        MaterialTheme.colorScheme.onSurface
                                    }
                                )
                                Text(
                                    text = "${comic.totalPages} hal • ${(comic.lastReadPercent * 100).toInt()}%",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            if (comic.isRead) {
                                Icon(
                                    imageVector = Icons.Rounded.DownloadDone,
                                    contentDescription = "Sudah dibaca",
                                    tint = MaterialTheme.colorScheme.secondary,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}
