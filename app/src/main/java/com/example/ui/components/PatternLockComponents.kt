package com.example.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlin.math.hypot

/**
 * Tactile 3x3 gesture pattern lock pad (indices 0..8, row-major).
 */
@Composable
fun PatternLockPad(
    isError: Boolean,
    enabled: Boolean = true,
    onPatternComplete: (List<Int>) -> Unit,
    modifier: Modifier = Modifier
) {
    val haptics = LocalHapticFeedback.current
    val selected = remember { mutableStateListOf<Int>() }
    var dragPos by remember { mutableStateOf<Offset?>(null) }
    var completionToken by remember { mutableIntStateOf(0) }
    var isDragging by remember { mutableStateOf(false) }

    val currentOnPatternComplete by rememberUpdatedState(onPatternComplete)
    val currentIsError by rememberUpdatedState(isError)

    val primaryColor = MaterialTheme.colorScheme.primary
    val errorColor = MaterialTheme.colorScheme.error
    val idleDotColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)
    val idleRingColor = MaterialTheme.colorScheme.outlineVariant

    val activeColor by animateColorAsState(
        targetValue = if (isError) errorColor else primaryColor,
        label = "patternActiveColor"
    )

    // Keep wrong pattern visibly highlighted in red briefly before clearing
    LaunchedEffect(completionToken, isError) {
        if (completionToken == 0 || isDragging) return@LaunchedEffect
        if (currentIsError) {
            delay(520L)
        } else {
            delay(140L)
        }
        if (!isDragging) {
            selected.clear()
            dragPos = null
        }
    }

    Box(
        modifier = modifier
            .aspectRatio(1f)
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    isDragging = true
                    selected.clear()
                    dragPos = down.position

                    fun dotCenter(index: Int): Offset {
                        val row = index / 3
                        val col = index % 3
                        val cellW = size.width / 3f
                        val cellH = size.height / 3f
                        return Offset(col * cellW + cellW / 2f, row * cellH + cellH / 2f)
                    }

                    fun findHitDot(pos: Offset): Int? {
                        val threshold = (minOf(size.width, size.height) / 3f) * 0.42f
                        for (i in 0 until 9) {
                            val c = dotCenter(i)
                            if (hypot(pos.x - c.x, pos.y - c.y) <= threshold) return i
                        }
                        return null
                    }

                    fun addDotWithMidpoint(dot: Int) {
                        if (dot in selected) return
                        val prev = selected.lastOrNull()
                        if (prev != null) {
                            val r1 = prev / 3
                            val c1 = prev % 3
                            val r2 = dot / 3
                            val c2 = dot % 3
                            // Automatically connect jumped collinear midpoint dot (standard Android UX)
                            if ((r1 + r2) % 2 == 0 && (c1 + c2) % 2 == 0) {
                                val mid = ((r1 + r2) / 2) * 3 + ((c1 + c2) / 2)
                                if (mid !in selected) {
                                    selected.add(mid)
                                }
                            }
                        }
                        selected.add(dot)
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    }

                    findHitDot(down.position)?.let { addDotWithMidpoint(it) }

                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) {
                            change.consume()
                            break
                        }
                        change.consume()
                        dragPos = change.position
                        findHitDot(change.position)?.let { addDotWithMidpoint(it) }
                    }

                    isDragging = false
                    val completed = selected.toList()
                    dragPos = null
                    if (completed.isNotEmpty()) {
                        currentOnPatternComplete(completed)
                        completionToken++
                    }
                }
            }
            .testTag("pattern_lock_pad")
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val cellW = size.width / 3f
            val cellH = size.height / 3f
            val outerR = minOf(cellW, cellH) * 0.28f
            val innerR = minOf(cellW, cellH) * 0.085f
            val lineWidth = minOf(cellW, cellH) * 0.055f

            fun center(index: Int): Offset {
                val r = index / 3
                val c = index % 3
                return Offset(c * cellW + cellW / 2f, r * cellH + cellH / 2f)
            }

            // Draw connecting segments between selected dots
            for (i in 0 until selected.size - 1) {
                drawLine(
                    color = activeColor.copy(alpha = 0.85f),
                    start = center(selected[i]),
                    end = center(selected[i + 1]),
                    strokeWidth = lineWidth,
                    cap = StrokeCap.Round
                )
            }
            // Trailing line to active finger
            val lastDot = selected.lastOrNull()
            val tail = dragPos
            if (lastDot != null && tail != null) {
                drawLine(
                    color = activeColor.copy(alpha = 0.45f),
                    start = center(lastDot),
                    end = tail,
                    strokeWidth = lineWidth * 0.8f,
                    cap = StrokeCap.Round
                )
            }

            // Draw 9 nodes
            for (i in 0 until 9) {
                val c = center(i)
                val isSelected = i in selected
                if (isSelected) {
                    drawCircle(
                        color = activeColor.copy(alpha = 0.2f),
                        radius = outerR,
                        center = c
                    )
                    drawCircle(
                        color = activeColor,
                        radius = outerR * 0.48f,
                        center = c
                    )
                } else {
                    drawCircle(
                        color = idleRingColor.copy(alpha = 0.45f),
                        radius = outerR * 0.78f,
                        center = c
                    )
                    drawCircle(
                        color = idleDotColor,
                        radius = innerR,
                        center = c
                    )
                }
            }
        }
    }
}

@Composable
fun PatternLockGateOverlay(
    onVerify: (List<Int>) -> Boolean,
    onUnlocked: () -> Unit,
    modifier: Modifier = Modifier
) {
    val haptics = LocalHapticFeedback.current
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var isError by remember { mutableStateOf(false) }
    var errorTrigger by remember { mutableIntStateOf(0) }
    val shakeOffset = remember { Animatable(0f) }

    // Block back navigation while app is locked
    BackHandler(enabled = true) { /* stay locked */ }

    LaunchedEffect(errorTrigger) {
        if (errorTrigger == 0) return@LaunchedEffect
        isError = true
        listOf(-18f, 18f, -12f, 12f, -6f, 0f).forEach { target ->
            shakeOffset.animateTo(target, animationSpec = tween(42))
        }
        delay(340L)
        isError = false
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .pointerInput(Unit) {
                awaitEachGesture {
                    val event = awaitPointerEvent()
                    event.changes.forEach { it.consume() }
                }
            }
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 28.dp, vertical = 28.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .widthIn(max = 360.dp)
                .graphicsLayer { translationX = shakeOffset.value }
        ) {
            Surface(
                shape = CircleShape,
                color = if (isError) {
                    MaterialTheme.colorScheme.error.copy(alpha = 0.16f)
                } else {
                    MaterialTheme.colorScheme.primaryContainer
                },
                modifier = Modifier
                    .size(64.dp)
                    .border(
                        1.dp,
                        if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary.copy(alpha = 0.4f),
                        CircleShape
                    )
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = if (isError) Icons.Rounded.Lock else Icons.Rounded.LockOpen,
                        contentDescription = "Kunci Aplikasi",
                        tint = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(30.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(18.dp))
            Text(
                text = "Aplikasi Terkunci",
                style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onBackground
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = errorMessage ?: "Gambar pola untuk membuka",
                style = MaterialTheme.typography.bodyMedium,
                color = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )

            Spacer(modifier = Modifier.height(28.dp))
            PatternLockPad(
                isError = isError,
                onPatternComplete = { pattern ->
                    if (pattern.size < 4) {
                        errorTrigger++
                        errorMessage = "Minimal 4 titik"
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    } else if (onVerify(pattern)) {
                        errorMessage = null
                        onUnlocked()
                    } else {
                        errorTrigger++
                        errorMessage = "Pola salah, coba lagi"
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp)
            )
        }
    }
}

@Composable
fun PatternVerifyDialog(
    title: String = "Verifikasi Pola Lama",
    subtitle: String = "Gambar pola saat ini",
    onVerify: (List<Int>) -> Boolean,
    onVerified: () -> Unit,
    onDismiss: () -> Unit
) {
    val haptics = LocalHapticFeedback.current
    var isError by remember { mutableStateOf(false) }
    var helperText by remember { mutableStateOf(subtitle) }

    LaunchedEffect(isError) {
        if (isError) {
            delay(560L)
            isError = false
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Lock,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Text(text = title, style = MaterialTheme.typography.titleMedium)
            }
        },
        text = {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = helperText,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(14.dp))
                PatternLockPad(
                    isError = isError,
                    onPatternComplete = { drawn ->
                        if (drawn.size < 4) {
                            isError = true
                            helperText = "Minimal 4 titik"
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        } else if (onVerify(drawn)) {
                            onVerified()
                        } else {
                            isError = true
                            helperText = "Pola salah, coba lagi"
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 6.dp)
                )
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Batal")
            }
        },
        shape = RoundedCornerShape(20.dp)
    )
}

@Composable
fun PatternSetupDialog(
    title: String = "Buat Pola Baru",
    onPatternSaved: (List<Int>) -> Unit,
    onDismiss: () -> Unit
) {
    val haptics = LocalHapticFeedback.current
    var firstPattern by remember { mutableStateOf<List<Int>?>(null) }
    var isError by remember { mutableStateOf(false) }
    var helperText by remember { mutableStateOf("Sambungkan minimal 4 titik") }

    LaunchedEffect(isError) {
        if (isError) {
            delay(560L)
            isError = false
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Lock,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Text(text = title, style = MaterialTheme.typography.titleMedium)
            }
        },
        text = {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = helperText,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(14.dp))
                PatternLockPad(
                    isError = isError,
                    onPatternComplete = { drawn ->
                        val step1 = firstPattern
                        if (step1 == null) {
                            if (drawn.size < 4) {
                                isError = true
                                helperText = "Minimal 4 titik"
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            } else {
                                firstPattern = drawn
                                helperText = "Gambar ulang untuk konfirmasi"
                            }
                        } else {
                            if (drawn == step1) {
                                onPatternSaved(drawn)
                            } else {
                                isError = true
                                helperText = "Pola tidak cocok, ulangi"
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            }
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 6.dp)
                )
            }
        },
        confirmButton = {
            if (firstPattern != null) {
                TextButton(
                    onClick = {
                        firstPattern = null
                        helperText = "Sambungkan minimal 4 titik"
                        isError = false
                    }
                ) {
                    Text("Ulangi")
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Batal")
            }
        },
        shape = RoundedCornerShape(20.dp)
    )
}

