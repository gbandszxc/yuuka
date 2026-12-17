package com.github.gbandszxc.yuuka.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.graphics.StrokeCap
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
import com.github.gbandszxc.yuuka.ui.components.ValueChip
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
    onOpenFile: (DownloadRecord) -> Boolean,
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
                    bottom = YuukaSpacing.xxl,
                ),
                verticalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
            ) {
                items(downloads, key = { it.id }) { record ->
                    DownloadItemCard(
                        record = record,
                        onOpen = {
                            if (!onOpenFile(record)) {
                                onShowToast("未找到可打开此文件的应用")
                            }
                        },
                        onCancel = { onCancelDownload(record.id) },
                        onRetry = {
                            if (!onRetryDownload(record.id)) {
                                onShowToast("该任务不支持重试")
                            }
                        },
                        onDelete = {
                            if (record.status == DownloadStatus.Completed && !record.contentUri.isNullOrBlank()) {
                                pendingDeleteTarget = record
                            } else {
                                onDeleteDownload(record.id, false)
                            }
                        },
                    )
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
            Text("删除下载项", color = colors.textPrimary, style = YuukaType.headline)
            Spacer(Modifier.height(YuukaSpacing.sm))
            Text(
                text = targetDelete.filename,
                color = colors.textSecondary,
                style = YuukaType.bodyMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(YuukaSpacing.xl))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
            ) {
                GlassButton(
                    text = "仅移除记录",
                    tone = GlassButtonTone.Tonal,
                    onClick = {
                        val id = targetDelete.id
                        pendingDeleteTarget = null
                        onDeleteDownload(id, false)
                    },
                    modifier = Modifier.weight(1f),
                )
                GlassButton(
                    text = "删除文件",
                    tone = GlassButtonTone.Danger,
                    onClick = {
                        val id = targetDelete.id
                        pendingDeleteTarget = null
                        onDeleteDownload(id, true)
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
private fun DownloadItemCard(
    record: DownloadRecord,
    onOpen: () -> Unit,
    onCancel: () -> Unit,
    onRetry: () -> Unit,
    onDelete: () -> Unit,
) {
    val colors = LocalYuukaColors.current
    val isActive = record.status == DownloadStatus.Running || record.status == DownloadStatus.Pending
    val (statusLabel, statusTint, statusTextColor) = when (record.status) {
        DownloadStatus.Pending -> Triple("等待中", colors.surfaceElevated, colors.textSecondary)
        DownloadStatus.Running -> Triple(
            if (record.totalBytes > 0L) "${(record.progress * 100).toInt()}%" else "下载中",
            colors.accentSoft,
            colors.accent,
        )
        DownloadStatus.Completed -> Triple("已完成", colors.success.copy(alpha = 0.16f), colors.success)
        DownloadStatus.Failed -> Triple("失败", colors.dangerSoft, colors.danger)
        DownloadStatus.Cancelled -> Triple("已取消", colors.surfaceElevated, colors.textMuted)
    }

    GlassCard(
        onClick = if (record.status == DownloadStatus.Completed) onOpen else null,
        contentPadding = PaddingValues(YuukaSpacing.lg),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(YuukaShapes.chip)
                    .background(if (isActive) colors.accentSoft else colors.surfaceElevated),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = YuukaIcons.Download,
                    contentDescription = null,
                    tint = if (isActive) colors.accent else colors.textSecondary,
                    modifier = Modifier.size(18.dp),
                )
            }
            Spacer(Modifier.width(YuukaSpacing.md))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = record.filename,
                    color = colors.textPrimary,
                    style = YuukaType.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(2.dp))
                val sizeLabel = when {
                    record.status == DownloadStatus.Completed -> formatBytes(record.downloadedBytes)
                    record.totalBytes > 0L -> "${formatBytes(record.downloadedBytes)} / ${formatBytes(record.totalBytes)}"
                    record.downloadedBytes > 0L -> formatBytes(record.downloadedBytes)
                    else -> record.mimeType
                }
                Text(
                    text = sizeLabel,
                    color = colors.textMuted,
                    style = YuukaType.caption,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.width(YuukaSpacing.sm))
            ValueChip(
                text = statusLabel,
                tint = statusTint,
                textColor = statusTextColor,
            )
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
            if (record.totalBytes > 0L) {
                LinearProgressIndicator(
                    progress = { record.progress },
                    color = colors.accent,
                    trackColor = colors.surfaceSunken,
                    strokeCap = StrokeCap.Round,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(5.dp),
                )
            } else {
                LinearProgressIndicator(
                    color = colors.accent,
                    trackColor = colors.surfaceSunken,
                    strokeCap = StrokeCap.Round,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(5.dp),
                )
            }
        }

        if (record.status == DownloadStatus.Failed && !record.errorMessage.isNullOrBlank()) {
            Spacer(Modifier.height(YuukaSpacing.xs))
            Text(
                text = record.errorMessage,
                color = colors.danger,
                style = YuukaType.caption,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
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
