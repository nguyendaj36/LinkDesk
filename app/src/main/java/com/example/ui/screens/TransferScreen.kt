package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Notes
import androidx.compose.material.icons.filled.PermMedia
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.R
import com.example.data.local.TransferDirection
import com.example.data.local.TransferItemEntity
import com.example.data.local.TransferItemType
import com.example.data.local.TransferStatus
import com.example.data.preferences.LinkDeskSettings
import com.example.data.storage.FileStorageManager
import com.example.network.ActiveTransferProgress
import com.example.ui.theme.MonoCodeStyle
import com.example.viewmodel.TransferFilterType
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun TransferScreen(
    settings: LinkDeskSettings,
    transferItems: List<TransferItemEntity>,
    selectedFilter: TransferFilterType,
    activeProgress: ActiveTransferProgress?,
    onSelectFilter: (TransferFilterType) -> Unit,
    onPickMedia: () -> Unit,
    onPickFiles: () -> Unit,
    onPickSaveFolder: () -> Unit,
    onSendText: (String) -> Unit,
    onDeleteTransfer: (TransferItemEntity) -> Unit,
    onShowMessage: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var showSendTextDialog by remember { mutableStateOf(false) }

    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 680.dp),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // 1. Configurable Save Folder Banner
            item {
                SaveLocationStrip(
                    folderLabel = settings.saveFolderDisplayName,
                    organizeByType = settings.organizeByType,
                    onChangeFolder = onPickSaveFolder
                )
            }

            // 2. Quick-Send Action Grid (Photo/Video, Any File, Text, Clipboard)
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        QuickSendTile(
                            title = stringResource(R.string.transfer_quick_media),
                            subtitle = "Photo Picker",
                            icon = Icons.Filled.PermMedia,
                            accent = MaterialTheme.colorScheme.primary,
                            onClick = onPickMedia,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("send_media_button")
                        )
                        QuickSendTile(
                            title = stringResource(R.string.transfer_quick_file),
                            subtitle = "PDF, ZIP, Doc…",
                            icon = Icons.Filled.AttachFile,
                            accent = MaterialTheme.colorScheme.secondary,
                            onClick = onPickFiles,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("send_file_button")
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        QuickSendTile(
                            title = stringResource(R.string.transfer_quick_text),
                            subtitle = "Ghi chú & Link",
                            icon = Icons.Filled.Notes,
                            accent = MaterialTheme.colorScheme.tertiary,
                            onClick = { showSendTextDialog = true },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("send_text_button")
                        )
                        QuickSendTile(
                            title = stringResource(R.string.transfer_quick_clipboard),
                            subtitle = "Gửi nhanh 1 chạm",
                            icon = Icons.Filled.ContentPaste,
                            accent = MaterialTheme.colorScheme.primary,
                            onClick = {
                                val clip = readClipboardText(context)
                                if (clip.isNullOrBlank()) {
                                    onShowMessage("Clipboard hiện đang trống")
                                } else {
                                    onSendText(clip)
                                }
                            },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("send_clipboard_button")
                        )
                    }
                }
            }

            // 3. Active Transfer Progress Indicator
            item {
                AnimatedVisibility(visible = activeProgress != null) {
                    activeProgress?.let { prog ->
                        Card(
                            shape = RoundedCornerShape(16.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f)),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = if (prog.direction == TransferDirection.SENT) "Đang gửi: ${prog.title}"
                                        else "Đang nhận: ${prog.title}",
                                        style = MaterialTheme.typography.titleSmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Text(
                                        text = "${(prog.progress * 100).toInt()}%",
                                        style = MonoCodeStyle,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                                LinearProgressIndicator(
                                    progress = { prog.progress.coerceIn(0f, 1f) },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(6.dp)
                                        .clip(RoundedCornerShape(999.dp))
                                )
                                Text(
                                    text = "${FileStorageManager.formatBytes(prog.bytesTransferred)} / ${FileStorageManager.formatBytes(prog.totalBytes)}",
                                    style = MonoCodeStyle,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }

            // 4. Filter Chips
            item {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val filters = listOf(
                        TransferFilterType.ALL to R.string.filter_all,
                        TransferFilterType.IMAGE to R.string.filter_image,
                        TransferFilterType.VIDEO to R.string.filter_video,
                        TransferFilterType.FILE to R.string.filter_file,
                        TransferFilterType.TEXT to R.string.filter_text
                    )
                    items(filters) { (filter, resId) ->
                        FilterChip(
                            selected = selectedFilter == filter,
                            onClick = { onSelectFilter(filter) },
                            label = { Text(stringResource(resId)) }
                        )
                    }
                }
            }

            // 5. History List or Empty Illustration
            if (transferItems.isEmpty()) {
                item {
                    Card(
                        shape = RoundedCornerShape(22.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Image(
                                painter = painterResource(id = R.drawable.img_empty_transfer_1795431144029),
                                contentDescription = stringResource(R.string.cd_empty_transfer),
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(172.dp)
                                    .clip(RoundedCornerShape(16.dp))
                            )
                            Text(
                                text = stringResource(R.string.transfer_empty_title),
                                style = MaterialTheme.typography.titleMedium
                            )
                            Text(
                                text = stringResource(R.string.transfer_empty_subtitle),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }
            } else {
                items(transferItems, key = { it.id }) { item ->
                    TransferHistoryCard(
                        item = item,
                        onOpen = {
                            if (item.localUri.isNotBlank()) {
                                openUriExternally(context, item.localUri, item.mimeType, onShowMessage)
                            }
                        },
                        onCopyText = {
                            val txt = item.textContent.ifBlank { item.title }
                            val cb = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            cb?.setPrimaryClip(ClipData.newPlainText("LinkDesk", txt))
                            onShowMessage("Đã sao chép văn bản")
                        },
                        onDelete = { onDeleteTransfer(item) }
                    )
                }
            }

            item { Spacer(Modifier.height(12.dp)) }
        }
    }

    if (showSendTextDialog) {
        SendTextDialog(
            onDismiss = { showSendTextDialog = false },
            onSend = { text ->
                showSendTextDialog = false
                onSendText(text)
            }
        )
    }
}

@Composable
private fun SaveLocationStrip(
    folderLabel: String,
    organizeByType: Boolean,
    onChangeFolder: () -> Unit
) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.weight(1f)
            ) {
                Icon(
                    Icons.Filled.FolderOpen,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.secondary
                )
                Column {
                    Text(
                        text = stringResource(R.string.save_location_label),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = if (organizeByType) "$folderLabel (tự phân loại)" else folderLabel,
                        style = MonoCodeStyle,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            TextButton(
                onClick = onChangeFolder,
                modifier = Modifier.testTag("transfer_change_folder_button")
            ) {
                Text(stringResource(R.string.action_change_folder))
            }
        }
    }
}

@Composable
private fun QuickSendTile(
    title: String,
    subtitle: String,
    icon: ImageVector,
    accent: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, accent.copy(alpha = 0.35f)),
        modifier = modifier.height(82.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Surface(
                color = accent.copy(alpha = 0.16f),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.size(44.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(icon, contentDescription = title, tint = accent)
                }
            }
            Column {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun TransferHistoryCard(
    item: TransferItemEntity,
    onOpen: () -> Unit,
    onCopyText: () -> Unit,
    onDelete: () -> Unit
) {
    val isSent = item.direction == TransferDirection.SENT.name
    val type = runCatching { TransferItemType.valueOf(item.itemType) }.getOrDefault(TransferItemType.FILE)
    val dirColor = if (isSent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary
    val timeFormatted = remember(item.timestamp) {
        SimpleDateFormat("HH:mm • dd/MM", Locale.getDefault()).format(Date(item.timestamp))
    }

    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Thumbnail or Type Icon
            if ((type == TransferItemType.IMAGE || type == TransferItemType.VIDEO) && item.localUri.isNotBlank()) {
                AsyncImage(
                    model = Uri.parse(item.localUri),
                    contentDescription = stringResource(R.string.cd_media_preview),
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(54.dp)
                        .clip(RoundedCornerShape(12.dp))
                )
            } else {
                Surface(
                    color = dirColor.copy(alpha = 0.14f),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.size(54.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        val icon = when (type) {
                            TransferItemType.IMAGE -> Icons.Filled.Image
                            TransferItemType.VIDEO -> Icons.Filled.Videocam
                            TransferItemType.TEXT -> Icons.Filled.Notes
                            TransferItemType.FILE -> Icons.AutoMirrored.Filled.InsertDriveFile
                        }
                        Icon(icon, contentDescription = null, tint = dirColor)
                    }
                }
            }

            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = if (isSent) Icons.Filled.ArrowUpward else Icons.Filled.ArrowDownward,
                        contentDescription = null,
                        tint = dirColor,
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        text = if (isSent) stringResource(R.string.direction_sent) else stringResource(R.string.direction_received),
                        style = MaterialTheme.typography.labelMedium,
                        color = dirColor
                    )
                    Text(
                        text = "• $timeFormatted",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Text(
                    text = if (type == TransferItemType.TEXT) item.textContent.ifBlank { item.title } else item.title,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )

                val metaText = buildString {
                    if (type != TransferItemType.TEXT && item.fileSizeBytes > 0L) {
                        append(FileStorageManager.formatBytes(item.fileSizeBytes))
                        append(" • ")
                    }
                    append(item.savedFolderLabel.ifBlank { item.peerName })
                    if (item.status == TransferStatus.FAILED.name) {
                        append(" • Lỗi")
                    }
                }
                Text(
                    text = metaText,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (item.status == TransferStatus.FAILED.name) MaterialTheme.colorScheme.error
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                if (type == TransferItemType.TEXT) {
                    IconButton(onClick = onCopyText) {
                        Icon(
                            Icons.Filled.ContentCopy,
                            contentDescription = stringResource(R.string.action_copy_text),
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                } else if (item.localUri.isNotBlank()) {
                    IconButton(onClick = onOpen) {
                        Icon(
                            Icons.AutoMirrored.Filled.OpenInNew,
                            contentDescription = stringResource(R.string.action_open_item),
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                }
                IconButton(onClick = onDelete) {
                    Icon(
                        Icons.Filled.DeleteOutline,
                        contentDescription = stringResource(R.string.action_delete_record),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun SendTextDialog(
    onDismiss: () -> Unit,
    onSend: (String) -> Unit
) {
    var text by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.send_text_dialog_title)) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                placeholder = { Text(stringResource(R.string.send_text_placeholder)) },
                minLines = 3,
                maxLines = 6,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("send_text_dialog_input")
            )
        },
        confirmButton = {
            Button(
                onClick = { if (text.isNotBlank()) onSend(text) },
                modifier = Modifier.testTag("send_text_confirm_button")
            ) {
                Text(stringResource(R.string.action_send_now))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        }
    )
}

private fun readClipboardText(context: Context): String? {
    val cb = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
    return cb?.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString()
}

private fun openUriExternally(
    context: Context,
    uriString: String,
    mimeType: String,
    onShowMessage: (String) -> Unit
) {
    runCatching {
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(Uri.parse(uriString), mimeType.ifBlank { "*/*" })
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }.onFailure {
        onShowMessage("Không tìm thấy ứng dụng hỗ trợ mở tệp này")
    }
}
