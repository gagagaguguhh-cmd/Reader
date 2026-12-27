package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.AutoStories
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.Feedback
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.data.local.AppThemeMode
import com.example.data.local.ReaderMode
import com.example.data.local.UserPreferences
import com.example.ui.components.sourceBadgeSolidColor

/**
 * Friendly callbacks for the streamlined 3-step first-launch onboarding flow.
 */
data class OnboardingSetupCallbacks(
    val onThemeMode: (AppThemeMode) -> Unit,
    val onReaderMode: (ReaderMode) -> Unit,
    val onEnabledBrowserSources: (Set<String>) -> Unit,
    val onBlurNsfwCovers: (Boolean) -> Unit,
    val onOpenPatternSetup: () -> Unit,
    val onDisablePatternLock: () -> Unit
)

@Composable
private fun OnboardingStepScaffold(
    icon: ImageVector,
    title: String,
    subtitle: String,
    content: @Composable () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Spacer(modifier = Modifier.height(10.dp))
        Box(
            modifier = Modifier
                .size(64.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = title,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(30.dp)
            )
        }
        Spacer(modifier = Modifier.height(16.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(max = 320.dp)
        )
        Spacer(modifier = Modifier.height(22.dp))
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 460.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            content()
        }
        Spacer(modifier = Modifier.height(12.dp))
    }
}

@Composable
private fun OnboardingGroupCard(
    title: String? = null,
    content: @Composable () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (!title.isNullOrBlank()) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp)
            )
        }
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            shape = RoundedCornerShape(18.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                content()
            }
        }
    }
}

/**
 * Step 1: Simple, welcoming brand intro — zero jargon, zero tab brochure wall.
 */
@Composable
fun OnboardingWelcomeStep(
    onOpenSuggestFeedback: () -> Unit = {}
) {
    val highlights = listOf(
        Triple(Icons.Rounded.AutoStories, "Baca Nyaman Tanpa Gangguan", "Dukung Webtoon vertikal, Manga RTL, dan Komik LTR dengan filter mata."),
        Triple(Icons.Rounded.CloudDownload, "Offline & Arsip Lokal", "Unduh chapter untuk dibaca tanpa kuota, atau buka file ZIP/CBZ dari HP."),
        Triple(Icons.Rounded.Public, "Pilih Sumber Sendiri", "Atur situs favoritmu dan jaga privasi koleksi dengan blur cover 18+."),
        Triple(Icons.Rounded.Feedback, "Usulan ke Developer", "Minta sumber komik baru, usul fitur, atau lapor bug langsung kapan saja (butuh internet saat mengirim).")
    )

    OnboardingStepScaffold(
        icon = Icons.Rounded.AutoStories,
        title = "Selamat Datang!",
        subtitle = "Siapkan aplikasi baca komikmu dalam 3 langkah cepat."
    ) {
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            shape = RoundedCornerShape(20.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                highlights.forEachIndexed { idx, (icon, label, desc) ->
                    Row(
                        verticalAlignment = Alignment.Top,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = icon,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = desc,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    if (idx < highlights.lastIndex) {
                        HorizontalDivider(
                            thickness = 0.75.dp,
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
                        )
                    }
                }
            }
        }

        OutlinedButton(
            onClick = onOpenSuggestFeedback,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .testTag("onboarding_suggest_feedback_button")
        ) {
            Icon(
                imageVector = Icons.Rounded.Feedback,
                contentDescription = null,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text("Kirim Saran ke Developer")
        }
    }
}

/**
 * Step 2: Live Theme selector + visual Reader Mode picker.
 */
@Composable
fun OnboardingLookAndReadStep(
    prefs: UserPreferences,
    callbacks: OnboardingSetupCallbacks
) {
    val accent = MaterialTheme.colorScheme.primary

    OnboardingStepScaffold(
        icon = Icons.Rounded.Palette,
        title = "Tampilan & Gaya Baca",
        subtitle = "Tema langsung berubah saat kamu memilih."
    ) {
        OnboardingGroupCard(title = "TEMA APLIKASI") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(
                    Triple(AppThemeMode.AMOLED, "AMOLED", Color(0xFF000000)),
                    Triple(AppThemeMode.DARK, "Gelap", Color(0xFF1A1C22)),
                    Triple(AppThemeMode.LIGHT, "Terang", Color(0xFFF6F7FB))
                ).forEach { (mode, label, previewBg) ->
                    val selected = prefs.themeMode == mode
                    val previewFg = if (mode == AppThemeMode.LIGHT) Color(0xFF1B1D24) else Color(0xFFECEEF4)
                    Surface(
                        onClick = { callbacks.onThemeMode(mode) },
                        color = if (selected) accent.copy(alpha = 0.14f) else MaterialTheme.colorScheme.surface,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .weight(1f)
                            .border(
                                width = if (selected) 2.dp else 1.dp,
                                color = if (selected) accent else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                                shape = RoundedCornerShape(14.dp)
                            )
                            .testTag("onboarding_theme_${mode.name}")
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(42.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(previewBg)
                                    .border(1.dp, Color.Gray.copy(alpha = 0.28f), RoundedCornerShape(8.dp)),
                                contentAlignment = Alignment.Center
                            ) {
                                if (selected) {
                                    Icon(
                                        imageVector = Icons.Rounded.CheckCircle,
                                        contentDescription = "Terpilih",
                                        tint = accent,
                                        modifier = Modifier.size(20.dp)
                                    )
                                } else {
                                    Text(
                                        text = "Aa",
                                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                        color = previewFg
                                    )
                                }
                            }
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            }
        }

        OnboardingGroupCard(title = "MODE BACA UTAMA") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(
                    Triple(ReaderMode.WEBTOON, "Webtoon (Gulir Bawah)", Icons.Rounded.SwapVert),
                    Triple(ReaderMode.PAGED_RTL, "Manga (Geser Kanan → Kiri)", Icons.AutoMirrored.Rounded.MenuBook),
                    Triple(ReaderMode.PAGED_LTR, "Komik (Geser Kiri → Kanan)", Icons.AutoMirrored.Rounded.MenuBook)
                ).forEach { (mode, label, icon) ->
                    val selected = prefs.readerMode == mode
                    Surface(
                        onClick = { callbacks.onReaderMode(mode) },
                        color = if (selected) accent.copy(alpha = 0.14f) else MaterialTheme.colorScheme.surface,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(
                                width = if (selected) 1.5.dp else 0.dp,
                                color = if (selected) accent else Color.Transparent,
                                shape = RoundedCornerShape(12.dp)
                            )
                            .testTag("onboarding_reader_mode_${mode.name}")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(
                                imageVector = icon,
                                contentDescription = null,
                                tint = if (selected) accent else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(20.dp)
                            )
                            Text(
                                text = label,
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                                ),
                                color = if (selected) accent else MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.weight(1f)
                            )
                            if (selected) {
                                Icon(
                                    imageVector = Icons.Rounded.CheckCircle,
                                    contentDescription = "Terpilih",
                                    tint = accent,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Step 3: Comic sources selector (with clear 18+ labels), blur cover 18+ toggle, and optional pattern lock.
 */
@Composable
fun OnboardingSourcesAndPrivacyStep(
    prefs: UserPreferences,
    callbacks: OnboardingSetupCallbacks
) {
    val hasPattern = prefs.patternLockEnabled && prefs.patternHash.isNotBlank()
    val enabled = prefs.enabledBrowserSources

    fun toggleSource(sourceId: String) {
        val next = if (sourceId in enabled) {
            if (enabled.size > 1) enabled - sourceId else enabled
        } else {
            enabled + sourceId
        }
        callbacks.onEnabledBrowserSources(next)
    }

    OnboardingStepScaffold(
        icon = Icons.Rounded.Lock,
        title = "Sumber & Privasi",
        subtitle = "Pilih situs yang mau tampil di Jelajah dan atur keamanan."
    ) {
        OnboardingGroupCard(title = "SUMBER DI TAB JELAJAH") {
            BROWSER_SITES.forEachIndexed { idx, site ->
                val checked = site.source in enabled
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { toggleSource(site.source) }
                        .padding(vertical = 4.dp)
                        .testTag("onboarding_source_${site.source}"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(RoundedCornerShape(9.dp))
                            .background(sourceBadgeSolidColor(site.source)),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = site.badgeText,
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                            color = Color.White
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = site.label,
                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            if (site.isAdult) {
                                Surface(
                                    color = MaterialTheme.colorScheme.error.copy(alpha = 0.16f),
                                    shape = RoundedCornerShape(4.dp)
                                ) {
                                    Text(
                                        text = "18+",
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                        color = MaterialTheme.colorScheme.error,
                                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                                    )
                                }
                            }
                        }
                        Text(
                            text = site.description,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1
                        )
                    }
                    Checkbox(
                        checked = checked,
                        onCheckedChange = { toggleSource(site.source) }
                    )
                }
                if (idx < BROWSER_SITES.lastIndex) {
                    HorizontalDivider(
                        thickness = 0.75.dp,
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
                    )
                }
            }
        }

        OnboardingGroupCard(title = "PRIVASI (OPSIONAL)") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { callbacks.onBlurNsfwCovers(!prefs.blurNsfwCovers) }
                    .padding(vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.VisibilityOff,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Blur Cover 18+",
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "Ketuk cover untuk membuka blur",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = prefs.blurNsfwCovers,
                    onCheckedChange = callbacks.onBlurNsfwCovers,
                    modifier = Modifier.testTag("onboarding_blur_nsfw_switch")
                )
            }
            HorizontalDivider(
                thickness = 0.75.dp,
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (hasPattern) "Kunci Pola 3×3 Aktif" else "Kunci Pola 3×3",
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = if (hasPattern) "Aplikasi terkunci saat dibuka" else "Bisa diaktifkan kapan saja di Setelan",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (hasPattern) {
                    OutlinedButton(
                        onClick = callbacks.onDisablePatternLock,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("onboarding_disable_pattern_button")
                    ) {
                        Text("Matikan")
                    }
                } else {
                    Button(
                        onClick = callbacks.onOpenPatternSetup,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("onboarding_setup_pattern_button")
                    ) {
                        Text("Buat Pola")
                    }
                }
            }
        }
    }
}
