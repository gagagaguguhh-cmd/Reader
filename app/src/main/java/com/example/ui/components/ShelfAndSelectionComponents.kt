package com.example.ui.components

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DriveFileMove
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.SelectAll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/**
 * Compact action bar displayed when multi-select mode is active in Katalog or Lokal.
 */
@Composable
fun SelectionActionBar(
    selectedCount: Int,
    totalCount: Int,
    accentColor: Color,
    onSelectAll: () -> Unit,
    onToggleFavoriteSelected: (() -> Unit)? = null,
    onAssignShelf: () -> Unit,
    onDeleteSelected: () -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = RoundedCornerShape(14.dp),
        modifier = modifier
            .fillMaxWidth()
            .border(1.dp, accentColor.copy(alpha = 0.5f), RoundedCornerShape(14.dp))
            .testTag("selection_action_bar")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = onCancel,
                modifier = Modifier.testTag("selection_cancel_button")
            ) {
                Icon(Icons.Rounded.Close, contentDescription = "Batal pilih")
            }
            Text(
                text = "$selectedCount/$totalCount dipilih",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            IconButton(
                onClick = onSelectAll,
                modifier = Modifier.testTag("selection_select_all_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.SelectAll,
                    contentDescription = "Pilih semua",
                    tint = accentColor
                )
            }
            if (onToggleFavoriteSelected != null) {
                IconButton(
                    onClick = onToggleFavoriteSelected,
                    enabled = selectedCount > 0,
                    modifier = Modifier.testTag("selection_favorite_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Favorite,
                        contentDescription = "Favoritkan pilihan",
                        tint = Color(0xFFF43F5E)
                    )
                }
            }
            IconButton(
                onClick = onAssignShelf,
                enabled = selectedCount > 0,
                modifier = Modifier.testTag("selection_shelf_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.DriveFileMove,
                    contentDescription = "Pindahkan ke rak",
                    tint = accentColor
                )
            }
            IconButton(
                onClick = onDeleteSelected,
                enabled = selectedCount > 0,
                modifier = Modifier.testTag("selection_delete_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.DeleteOutline,
                    contentDescription = "Hapus pilihan",
                    tint = MaterialTheme.colorScheme.error
                )
            }
        }
    }
}

/**
 * Dialog for creating and deleting custom shelves/categories with option to delete contents too.
 */
@Composable
fun ManageShelvesDialog(
    title: String,
    shelves: List<String>,
    itemCountByShelf: Map<String, Int>,
    onAddShelf: (String) -> Unit,
    onDeleteShelfKeepItems: (String) -> Unit,
    onDeleteShelfWithItems: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var newShelfName by remember { mutableStateOf("") }
    var shelfPendingDelete by remember { mutableStateOf<String?>(null) }

    shelfPendingDelete?.let { targetShelf ->
        val count = itemCountByShelf[targetShelf] ?: 0
        AlertDialog(
            onDismissRequest = { shelfPendingDelete = null },
            title = { Text("Hapus Rak \"$targetShelf\"?") },
            text = {
                Text(
                    if (count > 0) {
                        "Ada $count judul di dalam rak ini. Anda bisa menghapus label rak saja (komik tetap aman) atau menghapus beserta seluruh isinya."
                    } else {
                        "Rak \"$targetShelf\" kosong dan akan dihapus."
                    }
                )
            },
            confirmButton = {
                Column(horizontalAlignment = Alignment.End) {
                    if (count > 0) {
                        TextButton(
                            onClick = {
                                onDeleteShelfWithItems(targetShelf)
                                shelfPendingDelete = null
                            },
                            modifier = Modifier.testTag("confirm_delete_shelf_and_items")
                        ) {
                            Text(
                                text = "Hapus Rak + $count Isi",
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                    Button(
                        onClick = {
                            onDeleteShelfKeepItems(targetShelf)
                            shelfPendingDelete = null
                        },
                        modifier = Modifier.testTag("confirm_delete_shelf_only")
                    ) {
                        Text(if (count > 0) "Hapus Rak Saja" else "Hapus")
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = { shelfPendingDelete = null }) {
                    Text("Batal")
                }
            }
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = newShelfName,
                        onValueChange = { if (it.length <= 28) newShelfName = it },
                        placeholder = { Text("Nama rak baru…", style = MaterialTheme.typography.bodySmall) },
                        singleLine = true,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("new_shelf_name_input")
                    )
                    Button(
                        onClick = {
                            val clean = newShelfName.trim()
                            if (clean.isNotEmpty()) {
                                onAddShelf(clean)
                                newShelfName = ""
                            }
                        },
                        enabled = newShelfName.isNotBlank(),
                        modifier = Modifier
                            .height(52.dp)
                            .testTag("add_shelf_button")
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = "Tambah rak", modifier = Modifier.size(18.dp))
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Spacer(modifier = Modifier.height(8.dp))

                if (shelves.isEmpty()) {
                    Text(
                        text = "Belum ada rak kustom. Buat rak seperti \"Sedang Dibaca\" atau \"Tunda\" di atas.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 8.dp)
                    )
                } else {
                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height((shelves.size * 56).coerceAtMost(240).dp)
                    ) {
                        items(shelves, key = { it }) { shelf ->
                            val count = itemCountByShelf[shelf] ?: 0
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.FolderOpen,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = shelf,
                                        style = MaterialTheme.typography.bodyMedium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "$count judul",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                IconButton(
                                    onClick = { shelfPendingDelete = shelf },
                                    modifier = Modifier.testTag("delete_shelf_btn_$shelf")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.DeleteOutline,
                                        contentDescription = "Hapus rak $shelf",
                                        tint = MaterialTheme.colorScheme.error
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = onDismiss) {
                Text("Selesai")
            }
        }
    )
}

/**
 * Dialog for assigning one or multiple titles to a custom shelf (or removing from shelf).
 */
@Composable
fun AssignShelfDialog(
    title: String,
    currentShelf: String?,
    shelves: List<String>,
    onSelectShelf: (String) -> Unit,
    onCreateAndAssign: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var quickNew by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = quickNew,
                        onValueChange = { if (it.length <= 28) quickNew = it },
                        placeholder = { Text("Buat rak baru…", style = MaterialTheme.typography.bodySmall) },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    Button(
                        onClick = {
                            val clean = quickNew.trim()
                            if (clean.isNotEmpty()) {
                                onCreateAndAssign(clean)
                                quickNew = ""
                            }
                        },
                        enabled = quickNew.isNotBlank(),
                        modifier = Modifier.height(52.dp)
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = "Buat rak", modifier = Modifier.size(18.dp))
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))
                val options = listOf("") + shelves
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height((options.size * 48).coerceAtMost(240).dp)
                ) {
                    items(options, key = { it }) { shelf ->
                        val isSelected = currentShelf == shelf
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onSelectShelf(shelf) }
                                .padding(vertical = 10.dp, horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = if (isSelected) {
                                    Icons.Rounded.CheckCircle
                                } else {
                                    Icons.Rounded.RadioButtonUnchecked
                                },
                                contentDescription = null,
                                tint = if (isSelected) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(
                                text = shelf.ifBlank { "Tanpa Rak" },
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Batal")
            }
        },
        confirmButton = {}
    )
}
