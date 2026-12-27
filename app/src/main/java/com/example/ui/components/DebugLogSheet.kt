package com.example.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.util.AppDebugLogger
import com.example.util.DebugLogLevel

private enum class LogFilter(val label: String) {
    ALL("Semua"),
    ERROR("Error"),
    WARN("Warn"),
    INFO("Info")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DebugLogSheet(
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val context = LocalContext.current
    val entries by AppDebugLogger.entries.collectAsStateWithLifecycle()
    var selectedFilter by remember { mutableStateOf(LogFilter.ALL) }

    val errorCount = remember(entries) { entries.count { it.level == DebugLogLevel.ERROR } }
    val warnCount = remember(entries) { entries.count { it.level == DebugLogLevel.WARN } }
    val infoCount = remember(entries) { entries.count { it.level == DebugLogLevel.INFO } }

    val filteredEntries = remember(entries, selectedFilter) {
        when (selectedFilter) {
            LogFilter.ALL -> entries
            LogFilter.ERROR -> entries.filter { it.level == DebugLogLevel.ERROR }
            LogFilter.WARN -> entries.filter { it.level == DebugLogLevel.WARN }
            LogFilter.INFO -> entries.filter { it.level == DebugLogLevel.INFO }
        }
    }

    fun copyToClipboard(label: String, text: String, toastMessage: String) {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        if (cm == null) {
            Toast.makeText(context, "Clipboard tidak tersedia", Toast.LENGTH_SHORT).show()
            return
        }
        runCatching {
            cm.setPrimaryClip(ClipData.newPlainText(label, text))
            Toast.makeText(context, toastMessage, Toast.LENGTH_SHORT).show()
        }.onFailure {
            Toast.makeText(context, "Gagal menyalin log", Toast.LENGTH_SHORT).show()
        }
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
                .padding(horizontal = 16.dp)
                .padding(bottom = 16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Rounded.BugReport,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(22.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Log Diagnostik",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        text = "${filteredEntries.size}/${entries.size} catatan • data sensitif disamarkan",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.testTag("debug_log_close_button")
                ) {
                    Icon(Icons.Rounded.Close, contentDescription = "Tutup")
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Level filter chips
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                LogFilter.entries.forEach { filter ->
                    val count = when (filter) {
                        LogFilter.ALL -> entries.size
                        LogFilter.ERROR -> errorCount
                        LogFilter.WARN -> warnCount
                        LogFilter.INFO -> infoCount
                    }
                    FilterChip(
                        selected = selectedFilter == filter,
                        onClick = { selectedFilter = filter },
                        label = { Text("${filter.label} ($count)", maxLines = 1) },
                        modifier = Modifier.testTag("debug_log_filter_${filter.name.lowercase()}")
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = {
                        copyToClipboard(
                            label = "Reader Debug Log",
                            text = AppDebugLogger.formatAsText(filteredEntries),
                            toastMessage = "${filteredEntries.size} log disalin ke clipboard"
                        )
                    },
                    enabled = filteredEntries.isNotEmpty(),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("debug_log_copy_button")
                ) {
                    Icon(Icons.Rounded.ContentCopy, null, Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(if (selectedFilter == LogFilter.ALL) "Salin Semua" else "Salin ${selectedFilter.label}")
                }
                OutlinedButton(
                    onClick = { AppDebugLogger.clear() },
                    enabled = entries.isNotEmpty(),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("debug_log_clear_button")
                ) {
                    Icon(Icons.Rounded.DeleteOutline, null, Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Hapus")
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            if (filteredEntries.isEmpty()) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = if (entries.isEmpty()) {
                            "Belum ada log. Aktivitas jaringan, Cloudflare, dan ekstraksi komik akan tercatat otomatis di sini."
                        } else {
                            "Tidak ada catatan untuk filter ${selectedFilter.label}."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(14.dp)
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                        .heightIn(min = 140.dp, max = 440.dp),
                    contentPadding = PaddingValues(bottom = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(filteredEntries, key = { it.id }) { entry ->
                        val badgeBg = when (entry.level) {
                            DebugLogLevel.ERROR -> MaterialTheme.colorScheme.errorContainer
                            DebugLogLevel.WARN -> MaterialTheme.colorScheme.tertiaryContainer
                            DebugLogLevel.INFO -> MaterialTheme.colorScheme.secondaryContainer
                        }
                        val badgeFg = when (entry.level) {
                            DebugLogLevel.ERROR -> MaterialTheme.colorScheme.onErrorContainer
                            DebugLogLevel.WARN -> MaterialTheme.colorScheme.onTertiaryContainer
                            DebugLogLevel.INFO -> MaterialTheme.colorScheme.onSecondaryContainer
                        }
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable {
                                    copyToClipboard(
                                        label = "Reader Log #${entry.id}",
                                        text = AppDebugLogger.formatSingleEntry(entry),
                                        toastMessage = "Catatan disalin"
                                    )
                                }
                        ) {
                            Column(
                                modifier = Modifier.padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Surface(color = badgeBg, shape = RoundedCornerShape(6.dp)) {
                                        Text(
                                            text = entry.level.name,
                                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                            color = badgeFg,
                                            maxLines = 1,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                        )
                                    }
                                    Text(
                                        text = entry.tag,
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                        color = MaterialTheme.colorScheme.primary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Text(
                                        text = entry.timestamp,
                                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1
                                    )
                                }
                                Text(
                                    text = entry.message,
                                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                if (entry.details.isNotBlank()) {
                                    Text(
                                        text = entry.details,
                                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .background(
                                                MaterialTheme.colorScheme.surfaceContainerLowest,
                                                RoundedCornerShape(8.dp)
                                            )
                                            .padding(8.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
