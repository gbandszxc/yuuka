package com.github.gbandszxc.yuuka.ui.screens

import android.app.Activity
import android.net.Uri
import android.provider.MediaStore
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Checkbox
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.github.gbandszxc.yuuka.browser.DownloadRecord
import com.github.gbandszxc.yuuka.browser.DownloadStatus
import com.github.gbandszxc.yuuka.ui.components.GlassButton
import com.github.gbandszxc.yuuka.ui.components.GlassButtonTone
import com.github.gbandszxc.yuuka.ui.components.GlassCard
import com.github.gbandszxc.yuuka.ui.components.GlassCircleButton
import com.github.gbandszxc.yuuka.ui.components.GlassDialog
import com.github.gbandszxc.yuuka.ui.components.GlassTopBar
import com.github.gbandszxc.yuuka.ui.theme.LocalYuukaColors
import com.github.gbandszxc.yuuka.ui.theme.YuukaIcons
import com.github.gbandszxc.yuuka.ui.theme.YuukaShapes
import com.github.gbandszxc.yuuka.ui.theme.YuukaSpacing
import com.github.gbandszxc.yuuka.ui.theme.YuukaType
import com.github.gbandszxc.yuuka.ui.theme.yuukaCanvasBackdrop
import java.util.Locale
import kotlinx.coroutines.launch

@Composable
fun DownloadsScreen(
    downloads: List<DownloadRecord>,
    onOpenFile: suspend (DownloadRecord, (Uri) -> Unit) -> Boolean,
    onCancelDownload: (String) -> Unit,
    onRetryDownload: (String) -> Boolean,
    onDeleteDownload: (id: String, deleteFile: Boolean) -> Unit,
    onClearCompleted: suspend () -> Unit,
    onShowToast: (String) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalYuukaColors.current
    val scope = rememberCoroutineScope()
    var pendingDeleteTarget by remember { mutableStateOf<DownloadRecord?>(null) }
    var showClearConfirm by remember { mutableStateOf(false) }

    val context = LocalContext.current
    var trashed by remember { mutableStateOf<Pair<DownloadRecord, Uri>?>(null) }
    fun open(record: DownloadRecord) {
        scope.launch {
            if (!onOpenFile(record) { uri -> trashed = record to uri }) {
                onShowToast("文件不存在或没有可打开它的应用")
            }
        }
    }
    val restore = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        val record = trashed?.first
        trashed = null
        if (result.resultCode == Activity.RESULT_OK && record != null) open(record)
    }
    trashed?.let { (record, uri) ->
        GlassDialog(visible = true, onDismissRequest = { trashed = null }) {
            Text("图片在回收站中", color = colors.textPrimary, style = YuukaType.headline)
            Spacer(Modifier.height(YuukaSpacing.md))
            Text(record.filename, color = colors.textSecondary, style = YuukaType.bodyMedium, maxLines = 2)
            Spacer(Modifier.height(YuukaSpacing.lg))
            Row(horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.sm)) {
                GlassButton("取消", { trashed = null }, Modifier.weight(1f), GlassButtonTone.Tonal)
                GlassButton("恢复并打开", modifier = Modifier.weight(1f), onClick = {
                    runCatching {
                        val request = MediaStore.createTrashRequest(context.contentResolver, listOf(uri), false)
                        restore.launch(IntentSenderRequest.Builder(request).build())
                    }.onFailure {
                        trashed = null
                        onShowToast("请在系统相册的最近删除中恢复图片")
                    }
                })
            }
        }
    }

    val activeDownloads = remember(downloads) {
        downloads.filter { it.status == DownloadStatus.Running || it.status == DownloadStatus.Pending }
    }
    val finishedDownloads = remember(downloads) {
        downloads.filter { it.status != DownloadStatus.Running && it.status != DownloadStatus.Pending }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .yuukaCanvasBackdrop(),
    ) {
        GlassTopBar(
            title = "下载",
            onBack = onBack,
            actions = {
                if (downloads.isNotEmpty()) {
                    GlassCircleButton(
                        icon = YuukaIcons.Trash,
                        contentDescription = "清空记录",
                        iconTint = colors.danger,
                        onClick = { showClearConfirm = true },
                    )
                }
            },
        )

        if (downloads.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(YuukaSpacing.xxl),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(YuukaSpacing.md),
                ) {
                    Icon(
                        imageVector = YuukaIcons.Download,
                        contentDescription = null,
                        tint = colors.textMuted,
                        modifier = Modifier.size(40.dp),
                    )
                    Text(
                        text = "暂无下载任务",
                        color = colors.textSecondary,
                        style = YuukaType.title,
                    )
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = YuukaSpacing.lg,
                    end = YuukaSpacing.lg,
                    top = YuukaSpacing.xs,
                    bottom = YuukaSpacing.xxl,
                ),
                verticalArrangement = Arrangement.spacedBy(YuukaSpacing.lg),
            ) {
                if (activeDownloads.isNotEmpty()) {
                    item(key = "active_group") {
                        DownloadGroupedListSection(
                            title = "进行中",
                            records = activeDownloads,
                            backgroundColor = colors.glassStrong,
                            onOpenFile = ::open,
                            onCancelDownload = onCancelDownload,
                            onRetryDownload = onRetryDownload,
                            onRequestDelete = { pendingDeleteTarget = it },
                            onShowToast = onShowToast,
                        )
                    }
                }
                if (finishedDownloads.isNotEmpty()) {
                    item(key = "finished_group") {
                        DownloadGroupedListSection(
                            title = if (activeDownloads.isNotEmpty()) "下载记录" else null,
                            records = finishedDownloads,
                            backgroundColor = colors.surface,
                            onOpenFile = ::open,
                            onCancelDownload = onCancelDownload,
                            onRetryDownload = onRetryDownload,
                            onRequestDelete = { pendingDeleteTarget = it },
                            onShowToast = onShowToast,
                        )
                    }
                }
                item {
                    Spacer(Modifier.navigationBarsPadding())
                }
            }
        }
    }

    val targetDelete = pendingDeleteTarget
    GlassDialog(
        visible = targetDelete != null,
        onDismissRequest = { pendingDeleteTarget = null },
    ) {
        if (targetDelete != null) {
            var deleteFile by remember(targetDelete.id) { mutableStateOf(false) }
            Text("删除下载记录？", color = colors.textPrimary, style = YuukaType.headline)
            Spacer(Modifier.height(YuukaSpacing.sm))
            Text(
                text = targetDelete.filename,
                color = colors.textSecondary,
                style = YuukaType.bodyMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (targetDelete.status == DownloadStatus.Completed && !targetDelete.contentUri.isNullOrBlank()) {
                Row(
                    modifier = Modifier.fillMaxWidth().height(48.dp)
                        .toggleable(deleteFile, role = androidx.compose.ui.semantics.Role.Checkbox) { deleteFile = it },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
                ) {
                    Checkbox(checked = deleteFile, onCheckedChange = null)
                    Text("同时删除磁盘文件", color = colors.textPrimary, style = YuukaType.bodyMedium)
                }
            }
            Spacer(Modifier.height(YuukaSpacing.md))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
            ) {
                GlassButton(
                    text = "取消",
                    tone = GlassButtonTone.Tonal,
                    onClick = { pendingDeleteTarget = null },
                    modifier = Modifier.weight(1f),
                )
                GlassButton(
                    text = "删除",
                    tone = GlassButtonTone.Danger,
                    onClick = {
                        val id = targetDelete.id
                        pendingDeleteTarget = null
                        onDeleteDownload(id, deleteFile)
                    },
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }

    GlassDialog(
        visible = showClearConfirm,
        onDismissRequest = { showClearConfirm = false },
    ) {
        Text("清空下载记录", color = colors.textPrimary, style = YuukaType.headline)
        Spacer(Modifier.height(YuukaSpacing.md))
        Text("确定清空所有下载记录（保留已保存文件）？", color = colors.textSecondary, style = YuukaType.body)
        Spacer(Modifier.height(YuukaSpacing.xl))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.md),
        ) {
            GlassButton(
                text = "取消",
                tone = GlassButtonTone.Tonal,
                onClick = { showClearConfirm = false },
                modifier = Modifier.weight(1f),
            )
            GlassButton(
                text = "清空",
                tone = GlassButtonTone.Danger,
                onClick = {
                    showClearConfirm = false
                    scope.launch {
                        onClearCompleted()
                        onShowToast("已清空下载记录")
                    }
                },
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun DownloadGroupedListSection(
    title: String?,
    records: List<DownloadRecord>,
    backgroundColor: androidx.compose.ui.graphics.Color,
    onOpenFile: (DownloadRecord) -> Unit,
    onCancelDownload: (String) -> Unit,
    onRetryDownload: (String) -> Boolean,
    onRequestDelete: (DownloadRecord) -> Unit,

    onShowToast: (String) -> Unit,
) {
    val colors = LocalYuukaColors.current
    Column(verticalArrangement = Arrangement.spacedBy(YuukaSpacing.sm)) {
        if (!title.isNullOrBlank()) {
            Text(
                text = title,
                color = colors.textSecondary,
                style = YuukaType.label,
                modifier = Modifier.padding(horizontal = YuukaSpacing.xs),
            )
        }
        GlassCard(
            backgroundColor = backgroundColor,
            shape = YuukaShapes.card,
            contentPadding = PaddingValues(0.dp),
        ) {
            records.forEachIndexed { index, record ->
                DownloadListRow(
                    record = record,
                    onOpen = { onOpenFile(record) },
                    onCancel = { onCancelDownload(record.id) },
                    onRetry = {
                        if (!onRetryDownload(record.id)) {
                            onShowToast("该任务不支持重试")
                        }
                    },
                    onDelete = { onRequestDelete(record) },
                )
                if (index < records.lastIndex) {
                    HorizontalDivider(
                        color = colors.divider,
                        thickness = 0.5.dp,
                        modifier = Modifier.padding(start = 68.dp, end = YuukaSpacing.lg),
                    )
                }
            }
        }
    }
}

@Composable
private fun DownloadListRow(
    record: DownloadRecord,
    onOpen: () -> Unit,
    onCancel: () -> Unit,
    onRetry: () -> Unit,
    onDelete: () -> Unit,
) {
    val colors = LocalYuukaColors.current
    val isActive = record.status == DownloadStatus.Running || record.status == DownloadStatus.Pending
    val fileIcon = resolveFileTypeIcon(record.filename, record.mimeType)
    val iconTint = when {
        isActive -> colors.accent
        record.status == DownloadStatus.Failed -> colors.danger
        record.status == DownloadStatus.Completed -> colors.accent
        else -> colors.textSecondary
    }
    val iconBg = when {
        isActive || record.status == DownloadStatus.Completed -> colors.accentSoft
        record.status == DownloadStatus.Failed -> colors.dangerSoft
        else -> colors.surfaceElevated
    }

    val statusText = when (record.status) {
        DownloadStatus.Pending -> "等待中"
        DownloadStatus.Running -> if (record.totalBytes > 0L) {
            "${formatBytes(record.downloadedBytes)} / ${formatBytes(record.totalBytes)} · ${(record.progress * 100).toInt()}%"
        } else {
            "${formatBytes(record.downloadedBytes)} · 下载中"
        }
        DownloadStatus.Completed -> "${formatBytes(record.downloadedBytes)} · 已完成"
        DownloadStatus.Failed -> record.errorMessage?.takeIf { it.isNotBlank() } ?: "下载失败"
        DownloadStatus.Cancelled -> "已取消"
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (record.status == DownloadStatus.Completed) Modifier.clickable(onClick = onOpen) else Modifier)
            .padding(horizontal = YuukaSpacing.lg, vertical = 12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(iconBg),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = fileIcon,
                    contentDescription = null,
                    tint = iconTint,
                    modifier = Modifier.size(19.dp),
                )
            }
            Spacer(Modifier.width(YuukaSpacing.md))
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = record.filename,
                    color = colors.textPrimary,
                    style = YuukaType.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = statusText,
                    color = if (record.status == DownloadStatus.Failed) colors.danger else colors.textMuted,
                    style = YuukaType.caption,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.width(YuukaSpacing.xs))
            when (record.status) {
                DownloadStatus.Pending, DownloadStatus.Running -> {
                    Icon(
                        imageVector = YuukaIcons.Close,
                        contentDescription = "取消",
                        tint = colors.danger,
                        modifier = Modifier
                            .size(32.dp)
                            .clip(YuukaShapes.pill)
                            .clickable(onClick = onCancel)
                            .padding(7.dp),
                    )
                }
                DownloadStatus.Failed, DownloadStatus.Cancelled -> {
                    if (!record.url.startsWith("blob://")) {
                        Icon(
                            imageVector = YuukaIcons.Refresh,
                            contentDescription = "重试",
                            tint = colors.accent,
                            modifier = Modifier
                                .size(32.dp)
                                .clip(YuukaShapes.pill)
                                .clickable(onClick = onRetry)
                                .padding(7.dp),
                        )
                    }
                    Icon(
                        imageVector = YuukaIcons.Trash,
                        contentDescription = "删除",
                        tint = colors.textMuted,
                        modifier = Modifier
                            .size(32.dp)
                            .clip(YuukaShapes.pill)
                            .clickable(onClick = onDelete)
                            .padding(7.dp),
                    )
                }
                DownloadStatus.Completed -> {
                    Icon(
                        imageVector = YuukaIcons.Trash,
                        contentDescription = "删除",
                        tint = colors.textMuted,
                        modifier = Modifier
                            .size(32.dp)
                            .clip(YuukaShapes.pill)
                            .clickable(onClick = onDelete)
                            .padding(7.dp),
                    )
                }
            }
        }

        if (isActive) {
            Spacer(Modifier.height(YuukaSpacing.sm))
            val fraction = if (record.totalBytes > 0L) record.progress.coerceIn(0.05f, 1f) else 0.35f
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 52.dp)
                    .height(3.dp)
                    .clip(YuukaShapes.pill)
                    .background(colors.surfaceSunken),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(fraction)
                        .height(3.dp)
                        .clip(YuukaShapes.pill)
                        .background(colors.accent),
                )
            }
        }
    }
}

private fun resolveFileTypeIcon(filename: String, mimeType: String): ImageVector {
    val lowerName = filename.lowercase(Locale.US)
    val lowerMime = mimeType.lowercase(Locale.US)
    return when {
        lowerMime.startsWith("image/") ||
            lowerName.endsWith(".png") ||
            lowerName.endsWith(".jpg") ||
            lowerName.endsWith(".jpeg") ||
            lowerName.endsWith(".webp") ||
            lowerName.endsWith(".gif") -> YuukaIcons.Image
        lowerMime.startsWith("video/") ||
            lowerMime.startsWith("audio/") ||
            lowerName.endsWith(".mp4") ||
            lowerName.endsWith(".mkv") ||
            lowerName.endsWith(".mov") ||
            lowerName.endsWith(".mp3") -> YuukaIcons.MediaPlay
        lowerName.endsWith(".apk") ||
            lowerName.endsWith(".apks") ||
            lowerName.endsWith(".apkm") ||
            lowerName.endsWith(".xapk") ||
            lowerName.endsWith(".zip") ||
            lowerName.endsWith(".7z") ||
            lowerName.endsWith(".tar") -> YuukaIcons.Archive
        else -> YuukaIcons.FileDoc
    }
}

private fun formatBytes(bytes: Long): String {
    if (bytes <= 0L) return "0 B"
    val kb = 1024.0
    val mb = kb * 1024.0
    val gb = mb * 1024.0
    return when {
        bytes >= gb -> String.format(Locale.US, "%.2f GB", bytes / gb)
        bytes >= mb -> String.format(Locale.US, "%.1f MB", bytes / mb)
        bytes >= kb -> String.format(Locale.US, "%.0f KB", bytes / kb)
        else -> "$bytes B"
    }
}
