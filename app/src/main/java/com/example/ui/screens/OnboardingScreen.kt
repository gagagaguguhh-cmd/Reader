package com.example.ui.screens

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.BuildConfig
import com.example.data.local.UserPreferences
import com.example.data.remote.SuggestType
import com.example.ui.components.PatternSetupDialog
import com.example.ui.components.SuggestFeedbackSheet
import kotlinx.coroutines.launch

private const val TOTAL_ONBOARDING_STEPS = 3

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun OnboardingScreen(
    prefs: UserPreferences,
    callbacks: OnboardingSetupCallbacks,
    onPatternSaved: (List<Int>) -> Unit,
    onFinish: () -> Unit,
    modifier: Modifier = Modifier
) {
    val stepLabels = listOf("Pengenalan", "Tampilan", "Sumber & Privasi")
    val pagerState = rememberPagerState(pageCount = { TOTAL_ONBOARDING_STEPS })
    val scope = rememberCoroutineScope()
    var showPatternSetup by remember { mutableStateOf(false) }
    var showSuggestSheet by remember { mutableStateOf(false) }

    val effectiveCallbacks = remember(callbacks) {
        callbacks.copy(onOpenPatternSetup = { showPatternSetup = true })
    }

    val isLastPage = pagerState.currentPage == TOTAL_ONBOARDING_STEPS - 1
    val progressFraction by animateFloatAsState(
        targetValue = (pagerState.currentPage + 1).toFloat() / TOTAL_ONBOARDING_STEPS.toFloat(),
        animationSpec = spring(stiffness = 380f),
        label = "onboardingProgress"
    )

    if (showPatternSetup) {
        PatternSetupDialog(
            title = if (prefs.patternHash.isNotBlank()) "Ubah Pola Kunci" else "Buat Pola Baru",
            onPatternSaved = { pattern ->
                showPatternSetup = false
                onPatternSaved(pattern)
            },
            onDismiss = { showPatternSetup = false }
        )
    }

    if (showSuggestSheet) {
        SuggestFeedbackSheet(
            appVersion = BuildConfig.VERSION_NAME,
            initialType = SuggestType.FITUR,
            onDismiss = { showSuggestSheet = false }
        )
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 20.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Clean Top Bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 520.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "${pagerState.currentPage + 1}/$TOTAL_ONBOARDING_STEPS • ${stepLabels[pagerState.currentPage]}",
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.weight(1f))
                TextButton(
                    onClick = onFinish,
                    modifier = Modifier.testTag("onboarding_skip_button")
                ) {
                    Text(
                        text = if (isLastPage) "Tutup" else "Lewati",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // Minimal Progress Bar
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 520.dp)
                    .padding(top = 2.dp, bottom = 10.dp)
                    .height(4.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(progressFraction.coerceIn(0f, 1f))
                        .height(4.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary)
                )
            }

            // 3-step Pager
            HorizontalPager(
                state = pagerState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .widthIn(max = 520.dp)
            ) { index ->
                when (index) {
                    0 -> OnboardingWelcomeStep(
                        onOpenSuggestFeedback = { showSuggestSheet = true }
                    )
                    1 -> OnboardingLookAndReadStep(
                        prefs = prefs,
                        callbacks = effectiveCallbacks
                    )
                    else -> OnboardingSourcesAndPrivacyStep(
                        prefs = prefs,
                        callbacks = effectiveCallbacks
                    )
                }
            }

            // Page indicator dots
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(vertical = 12.dp)
            ) {
                repeat(TOTAL_ONBOARDING_STEPS) { index ->
                    val selected = pagerState.currentPage == index
                    val passed = index < pagerState.currentPage
                    val width by animateDpAsState(
                        targetValue = if (selected) 24.dp else 8.dp,
                        animationSpec = spring(stiffness = 420f),
                        label = "dotWidth"
                    )
                    Box(
                        modifier = Modifier
                            .height(8.dp)
                            .width(width)
                            .clip(CircleShape)
                            .background(
                                when {
                                    selected -> MaterialTheme.colorScheme.primary
                                    passed -> MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)
                                    else -> MaterialTheme.colorScheme.outlineVariant
                                }
                            )
                    )
                }
            }

            // Bottom Navigation Buttons
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 520.dp)
                    .padding(bottom = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (pagerState.currentPage > 0) {
                    OutlinedButton(
                        onClick = {
                            scope.launch {
                                pagerState.animateScrollToPage(pagerState.currentPage - 1)
                            }
                        },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .height(52.dp)
                            .testTag("onboarding_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Kembali",
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Kembali")
                    }
                }
                Button(
                    onClick = {
                        if (isLastPage) {
                            onFinish()
                        } else {
                            scope.launch {
                                pagerState.animateScrollToPage(pagerState.currentPage + 1)
                            }
                        }
                    },
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(52.dp)
                        .testTag(if (isLastPage) "onboarding_start_button" else "onboarding_next_button")
                ) {
                    Text(
                        text = if (isLastPage) "Mulai Baca" else "Lanjut",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Icon(
                        imageVector = if (isLastPage) Icons.Rounded.Check else Icons.AutoMirrored.Rounded.ArrowForward,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}
