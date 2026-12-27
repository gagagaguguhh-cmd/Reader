package com.example.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.data.local.ReaderMode

const val READER_TOUR_TOTAL_STEPS = 2

/**
 * Concise 2-step interactive tour shown on the user's first chapter.
 * Step 0: Visual 3-column tap-zone schematic over the live comic page.
 * Step 1: Compact center guide highlighting the chapter bar, quick actions, and help icon.
 */
@Composable
fun ReaderTourOverlay(
    visible: Boolean,
    step: Int,
    readerMode: ReaderMode,
    tapZonesEnabled: Boolean,
    onStepChange: (Int) -> Unit,
    onComplete: () -> Unit,
    modifier: Modifier = Modifier
) {
    val safeStep = step.coerceIn(0, READER_TOUR_TOTAL_STEPS - 1)
    val isPaged = readerMode != ReaderMode.WEBTOON
    val isRtl = readerMode == ReaderMode.PAGED_RTL
    val isLastStep = safeStep == READER_TOUR_TOTAL_STEPS - 1

    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(),
        exit = fadeOut(),
        modifier = modifier
    ) {
        BackHandler(enabled = visible) {
            if (safeStep > 0) onStepChange(safeStep - 1) else onComplete()
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = if (safeStep == 0) 0.56f else 0.44f))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = { /* consume taps behind tour */ }
                )
        ) {
            if (safeStep == 0 && tapZonesEnabled) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .statusBarsPadding()
                        .navigationBarsPadding()
                        .padding(horizontal = 8.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    TapZoneHintColumn(
                        label = if (isPaged && isRtl) "Lanjut" else "Sebelumnya",
                        color = Color(0xFF60A5FA),
                        modifier = Modifier
                            .weight(0.28f)
                            .fillMaxHeight()
                    )
                    TapZoneHintColumn(
                        label = "Tengah\nBuka Menu",
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .weight(0.44f)
                            .fillMaxHeight()
                    )
                    TapZoneHintColumn(
                        label = if (isPaged && isRtl) "Sebelumnya" else "Lanjut",
                        color = Color(0xFF34D399),
                        modifier = Modifier
                            .weight(0.28f)
                            .fillMaxHeight()
                    )
                }
            }

            Surface(
                color = Color(0xF511131A),
                shape = RoundedCornerShape(22.dp),
                shadowElevation = 12.dp,
                modifier = Modifier
                    .align(if (safeStep == 0) Alignment.BottomCenter else Alignment.Center)
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = if (safeStep == 0) 24.dp else 0.dp)
                    .widthIn(max = 400.dp)
                    .fillMaxWidth()
                    .border(
                        width = 1.dp,
                        color = Color.White.copy(alpha = 0.14f),
                        shape = RoundedCornerShape(22.dp)
                    )
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Langkah ${safeStep + 1}/$READER_TOUR_TOTAL_STEPS",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.primary
                        )
                        Spacer(modifier = Modifier.weight(1f))
                        TextButton(
                            onClick = onComplete,
                            modifier = Modifier.testTag("reader_tour_skip_button")
                        ) {
                            Text("Lewati", color = Color.White.copy(alpha = 0.72f))
                        }
                    }

                    AnimatedContent(
                        targetState = safeStep,
                        transitionSpec = { fadeIn() togetherWith fadeOut() },
                        label = "readerTourStep"
                    ) { idx ->
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(42.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.2f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = if (idx == 0) Icons.Rounded.TouchApp else Icons.Rounded.Tune,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(22.dp)
                                    )
                                }
                                Text(
                                    text = if (idx == 0) "Zona Sentuh" else "Navigasi Cepat",
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                    color = Color.White
                                )
                            }

                            if (idx == 0) {
                                Text(
                                    text = if (tapZonesEnabled) {
                                        "Ketuk tengah layar untuk buka/tutup menu, sisi kiri & kanan untuk pindah halaman."
                                    } else {
                                        "Ketuk di mana saja untuk membuka atau menyembunyikan menu baca."
                                    },
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = Color.White.copy(alpha = 0.88f)
                                )
                                Text(
                                    text = "Cubit 2 jari atau ketuk 2× cepat untuk memperbesar gambar.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color.White.copy(alpha = 0.68f)
                                )
                            } else {
                                Text(
                                    text = "Gunakan bilah bawah untuk pindah chapter cepat, geser halaman, atau buka Setelan. Ketuk ikon ? di atas untuk memutar ulang panduan ini.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = Color.White.copy(alpha = 0.88f)
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    TourMiniPill(Icons.Rounded.SkipPrevious, "Ch. Lalu", Modifier.weight(1f))
                                    TourMiniPill(Icons.Rounded.SkipNext, "Ch. Lanjut", Modifier.weight(1f), highlighted = true)
                                    TourMiniPill(Icons.Rounded.Tune, "Setelan", Modifier.weight(1f))
                                }
                            }
                        }
                    }

                    // Progress dots
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        repeat(READER_TOUR_TOTAL_STEPS) { idx ->
                            val selected = idx == safeStep
                            val width by animateDpAsState(
                                targetValue = if (selected) 22.dp else 7.dp,
                                animationSpec = spring(stiffness = 420f),
                                label = "tourDotWidth"
                            )
                            Box(
                                modifier = Modifier
                                    .padding(horizontal = 3.dp)
                                    .height(7.dp)
                                    .width(width)
                                    .clip(CircleShape)
                                    .background(
                                        if (selected) MaterialTheme.colorScheme.primary
                                        else Color.White.copy(alpha = 0.28f)
                                    )
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (safeStep > 0) {
                            OutlinedButton(
                                onClick = { onStepChange(safeStep - 1) },
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("reader_tour_back_button")
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                    contentDescription = "Kembali",
                                    tint = Color.White,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Kembali", color = Color.White)
                            }
                        }
                        Button(
                            onClick = { if (isLastStep) onComplete() else onStepChange(safeStep + 1) },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = Color.White
                            ),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("reader_tour_next_button")
                        ) {
                            Text(
                                text = if (isLastStep) "Mulai Baca" else "Lanjut",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Icon(
                                imageVector = if (isLastStep) Icons.Rounded.Check else Icons.AutoMirrored.Rounded.ArrowForward,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TapZoneHintColumn(
    label: String,
    color: Color,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(18.dp))
            .background(color.copy(alpha = 0.14f))
            .border(1.5.dp, color.copy(alpha = 0.55f), RoundedCornerShape(18.dp)),
        contentAlignment = Alignment.TopCenter
    ) {
        Surface(
            color = Color(0xCC0D0F14),
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier.padding(top = 80.dp, start = 6.dp, end = 6.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                color = color,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)
            )
        }
    }
}

@Composable
private fun TourMiniPill(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    modifier: Modifier = Modifier,
    highlighted: Boolean = false
) {
    val tint = if (highlighted) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.78f)
    Surface(
        color = if (highlighted) MaterialTheme.colorScheme.primary.copy(alpha = 0.16f) else Color.White.copy(alpha = 0.06f),
        shape = RoundedCornerShape(10.dp),
        modifier = modifier.border(
            width = 1.dp,
            color = if (highlighted) MaterialTheme.colorScheme.primary.copy(alpha = 0.45f) else Color.White.copy(alpha = 0.08f),
            shape = RoundedCornerShape(10.dp)
        )
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
            modifier = Modifier.padding(vertical = 7.dp, horizontal = 6.dp)
        ) {
            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(14.dp))
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = tint,
                maxLines = 1
            )
        }
    }
}
