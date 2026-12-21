package com.github.gbandszxc.yuuka.ui.screens

import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Checkbox
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.github.gbandszxc.yuuka.R
import com.github.gbandszxc.yuuka.browser.DownloadRecord
import com.github.gbandszxc.yuuka.browser.DownloadStatus
import com.github.gbandszxc.yuuka.ui.components.DeleteConfirmDialog
import com.github.gbandszxc.yuuka.ui.components.GlassButton
import com.github.gbandszxc.yuuka.ui.components.GlassButtonTone
import com.github.gbandszxc.yuuka.ui.components.GroupedListRow
import com.github.gbandszxc.yuuka.ui.components.GlassCircleButton
import com.github.gbandszxc.yuuka.ui.components.GlassDialog
import com.github.gbandszxc.yuuka.ui.components.GlassDialogActions
import com.github.gbandszxc.yuuka.ui.components.GlassSearchField
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import com.github.gbandszxc.yuuka.ui.components.EmptyListCard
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
    removedDownloadIds: suspend (List<DownloadRecord>) -> Set<String>,
    onOpenFile: (DownloadRecord) -> Boolean,
    onPauseDownload: (String) -> Unit,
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
    val noAppMessage = stringResource(R.string.toast_no_app_for_file)
    val recordsClearedMessage = stringResource(R.string.toast_download_records_cleared)
    var pendingDeleteTarget by remember { mutableStateOf<DownloadRecord?>(null) }
    var showClearConfirm by remember { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var category by rememberSaveable { mutableStateOf(DownloadCategory.All) }
    val filter = DownloadFilter(category, query.trim())
    val focus = LocalFocusManager.current
    var collapsed by rememberCollapsedSections(if (filter.active) "${category.name}:${filter.query}" else "")
    val browseState = rememberLazyListState()
    val listState = if (filter.active) key(filter) { rememberLazyListState() } else browseState

    val activeDownloads = remember(downloads, filter) {
        downloads.filter { it.isUnfinished && filter.matches(it) }
    }
    val finishedDownloads = remember(downloads) {
        downloads.filterNot { it.isUnfinished }
    }

    val history = remember(finishedDownloads) {
        val zone = ZoneId.systemDefault()
        finishedDownloads.sortedByDescending { it.createdAtMs }.groupBy {
            Instant.ofEpochMilli(it.createdAtMs).atZone(zone).toLocalDate()
        }
    }
    val finishedSections = remember(history, filter) {
        if (!filter.active) history else history.mapValues { (_, records) ->
            records.filter(filter::matches)
        }.filterValues { it.isNotEmpty() }
    }
    val sections = remember(activeDownloads, finishedSections) {
        buildMap<LocalDate?, List<DownloadRecord>> {
            if (activeDownloads.isNotEmpty()) put(null, activeDownloads)
            putAll(finishedSections)
        }
    }
    val retryUnsupportedMessage = stringResource(R.string.toast_download_retry_unsupported)
    var removed by remember { mutableStateOf(emptySet<String>()) }
    LifecycleResumeEffect(finishedDownloads) {
        val refresh = scope.launch { removed = removedDownloadIds(finishedDownloads) }
        onPauseOrDispose { refresh.cancel() }
    }
    fun open(record: DownloadRecord) {
        scope.launch {
            val missing = removedDownloadIds(listOf(record))
            if (record.id in missing) {
                removed = removed + record.id
                pendingDeleteTarget = record
            } else if (!onOpenFile(record)) {
                onShowToast(noAppMessage)
            }
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .yuukaCanvasBackdrop(),
    ) {
        GlassTopBar(
            title = stringResource(R.string.common_downloads),
            onBack = onBack,
            actions = {
                if (filter.active) {
                    GlassButton(
                        text = stringResource(R.string.download_reset_filter),
                        leadingIcon = YuukaIcons.ReopenTab,
                        tone = GlassButtonTone.Tonal,
                        compact = true,
                        onClick = {
                            focus.clearFocus()
                            query = ""
                            category = DownloadCategory.All
                        },
                    )
                } else if (finishedDownloads.isNotEmpty()) {
                    GlassCircleButton(
                        icon = YuukaIcons.Trash,
                        contentDescription = stringResource(R.string.common_clear),
                        iconTint = colors.danger,
                        onClick = { showClearConfirm = true },
                    )
                }
            },
        )

        DownloadFilters(
            query = query,
            onQueryChange = { query = it },
            category = category,
            onCategoryChange = {
                focus.clearFocus()
                category = it
            },
        )
        if (sections.isEmpty()) {
            EmptyListCard(
                if (filter.active) YuukaIcons.Search else YuukaIcons.Download,
                stringResource(if (filter.active) R.string.download_no_matches else R.string.download_empty),
                Modifier.padding(horizontal = YuukaSpacing.lg, vertical = YuukaSpacing.xs),
            )
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize().imePadding(),
                contentPadding = PaddingValues(
                    start = YuukaSpacing.lg,
                    end = YuukaSpacing.lg,
                    top = YuukaSpacing.xs,
                    bottom = YuukaSpacing.xxl,
                ),
            ) {
                sections.entries.forEachIndexed { group, (date, records) ->
                    val key = "header_$date"
                    val folded = key in collapsed
                    item(key = key) {
                        if (group > 0) Spacer(Modifier.height(YuukaSpacing.lg))
                        if (date == null) {
                            val heading = if (records.any { it.status == DownloadStatus.Paused }) {
                                R.string.download_unfinished
                            } else {
                                R.string.download_in_progress
                            }
                            RecordSectionHeader(stringResource(heading), records.size)
                        } else {
                            RecordSectionHeader(recordDateLabel(date), records.size, folded) {
                                collapsed = if (folded) collapsed - key else collapsed + key
                            }
                        }
                    }
                    if (folded) return@forEachIndexed
                    itemsIndexed(records, key = { _, record -> record.id }) { index, record ->
                        GroupedListRow(index + 1, records.size + 1, contentPadding = PaddingValues(0.dp)) {
                            DownloadListRow(
                                record = record,
                                removed = record.id in removed,
                                onOpen = { open(record) },
                                onPause = { onPauseDownload(record.id) },
                                onCancel = { onCancelDownload(record.id) },
                                onRetry = {
                                    if (!onRetryDownload(record.id)) onShowToast(retryUnsupportedMessage)
                                },
                                onDelete = { pendingDeleteTarget = record },
                            )
                        }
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
            val missing = targetDelete.id in removed
            var deleteFile by remember(targetDelete.id, missing) { mutableStateOf(false) }
            Text(
                if (missing) {
                    stringResource(R.string.download_file_missing_delete_title)
                } else {
                    stringResource(R.string.download_delete_record_title)
                },
                color = colors.textPrimary,
                style = YuukaType.headline,
            )
            Spacer(Modifier.height(YuukaSpacing.sm))
            Text(
                text = targetDelete.filename,
                color = colors.textSecondary,
                style = YuukaType.bodyMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (!missing && targetDelete.status == DownloadStatus.Completed && !targetDelete.contentUri.isNullOrBlank()) {
                Row(
                    modifier = Modifier.fillMaxWidth().height(48.dp)
                        .toggleable(deleteFile, role = androidx.compose.ui.semantics.Role.Checkbox) { deleteFile = it },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
                ) {
                    Checkbox(checked = deleteFile, onCheckedChange = null)
                    Text(
                        stringResource(R.string.download_delete_file_too),
                        color = colors.textPrimary,
                        style = YuukaType.bodyMedium,
                    )
                }
            }
            Spacer(Modifier.height(YuukaSpacing.md))
            GlassDialogActions(
                confirmText = stringResource(R.string.common_delete),
                onCancel = { pendingDeleteTarget = null },
                onConfirm = {
                    val id = targetDelete.id
                    pendingDeleteTarget = null
                    onDeleteDownload(id, !missing && deleteFile)
                },
                confirmTone = GlassButtonTone.Danger,
            )
        }
    }

    if (showClearConfirm) {
        DeleteConfirmDialog(
            title = stringResource(R.string.download_clear_title),
            name = stringResource(R.string.download_clear_confirm),
            confirmLabel = stringResource(R.string.common_clear),
            onDismiss = { showClearConfirm = false },
            onConfirm = {
                showClearConfirm = false
                scope.launch {
                    onClearCompleted()
                    onShowToast(recordsClearedMessage)
                }
            },
        )
    }
}

@Composable
private fun DownloadFilters(
    query: String,
    onQueryChange: (String) -> Unit,
    category: DownloadCategory,
    onCategoryChange: (DownloadCategory) -> Unit,
) {
    @Composable
    fun Search(modifier: Modifier) {
        GlassSearchField(
            query = query,
            onQueryChange = onQueryChange,
            placeholder = stringResource(R.string.download_search_placeholder),
            modifier = modifier.height(48.dp),
        )
    }

    @Composable
    fun Categories(modifier: Modifier) {
        val selectedChip = remember { BringIntoViewRequester() }
        val inset = with(LocalDensity.current) { YuukaSpacing.lg.toPx() }
        var bounds by remember(category, inset) { mutableStateOf<Rect?>(null) }
        LaunchedEffect(bounds) { bounds?.let { selectedChip.bringIntoView(it) } }
        Row(
            modifier = modifier
                .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                .drawWithCache {
                    val edge = (inset / size.width).coerceAtMost(0.5f)
                    val mask = Brush.horizontalGradient(
                        0f to Color.Transparent, edge to Color.Black,
                        1f - edge to Color.Black, 1f to Color.Transparent,
                    )
                    onDrawWithContent {
                        drawContent()
                        drawRect(mask, blendMode = BlendMode.DstIn)
                    }
                }
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = YuukaSpacing.lg),
            horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
        ) {
            DownloadCategory.entries.forEach { option ->
                val active = category == option
                val reveal = if (active) {
                    Modifier.bringIntoViewRequester(selectedChip).onSizeChanged {
                        bounds = Rect(-inset, 0f, it.width + inset, it.height.toFloat())
                    }
                } else Modifier
                GlassButton(
                    text = stringResource(option.label),
                    onClick = { onCategoryChange(option) },
                    tone = if (active) GlassButtonTone.Primary else GlassButtonTone.Tonal,
                    compact = true,
                    modifier = Modifier.widthIn(min = 48.dp).semantics { selected = active }.then(reveal),
                )
            }
        }
    }

    BoxWithConstraints(Modifier.fillMaxWidth()) {
        if (maxWidth >= 720.dp) {
            Row(Modifier.fillMaxWidth().padding(bottom = YuukaSpacing.sm), verticalAlignment = Alignment.CenterVertically) {
                Search(Modifier.padding(start = YuukaSpacing.lg).width(280.dp))
                Categories(Modifier.weight(1f))
            }
        } else {
            Column {
                Search(Modifier.padding(horizontal = YuukaSpacing.lg))
                Categories(Modifier.fillMaxWidth().padding(top = YuukaSpacing.xs))
            }
        }
    }
}

@Composable
private fun DownloadListRow(
    record: DownloadRecord,
    removed: Boolean,
    onOpen: () -> Unit,
    onPause: () -> Unit,
    onCancel: () -> Unit,
    onRetry: () -> Unit,
    onDelete: () -> Unit,
) {
    val colors = LocalYuukaColors.current
    val isActive = record.isActive
    val fileIcon = remember(record.filename, record.mimeType, record.url) { record.fileCategory().icon }
    val iconTint = when {
        removed -> colors.textMuted
        isActive -> colors.accent
        record.status == DownloadStatus.Failed -> colors.danger
        record.status == DownloadStatus.Completed -> colors.accent
        else -> colors.textSecondary
    }
    val iconBg = when {
        removed -> colors.surfaceElevated
        isActive || record.status == DownloadStatus.Completed -> colors.accentSoft
        record.status == DownloadStatus.Failed -> colors.dangerSoft
        else -> colors.surfaceElevated
    }

    val statusText = when (record.status) {
        DownloadStatus.Pending -> stringResource(R.string.download_status_pending)
        DownloadStatus.Running -> if (record.totalBytes > 0L) {
            "${formatBytes(record.downloadedBytes)} / ${formatBytes(record.totalBytes)} · ${(record.progress * 100).toInt()}%"
        } else {
            stringResource(R.string.download_status_running, formatBytes(record.downloadedBytes))
        }
        DownloadStatus.Paused -> when {
            record.ranges == null -> stringResource(R.string.download_paused_restart)
            else -> {
                val label = stringResource(if (record.errorMessage == null) R.string.download_paused else R.string.download_interrupted)
                "$label · ${formatBytes(record.downloadedBytes)} · ${(record.progress * 100).toInt()}%"
            }
        }
        DownloadStatus.Completed -> if (removed) {
            stringResource(R.string.download_status_removed)
        } else {
            stringResource(R.string.download_status_completed, formatBytes(record.downloadedBytes))
        }
        DownloadStatus.Failed -> record.errorMessage?.takeIf { it.isNotBlank() }
            ?: stringResource(R.string.download_error_failed)
        DownloadStatus.Cancelled -> stringResource(R.string.download_status_cancelled)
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
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = statusText,
                    color = if (record.status == DownloadStatus.Failed) colors.danger else colors.textSecondary,
                    style = YuukaType.label,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.width(YuukaSpacing.xs))
            @Composable
            fun Action(icon: ImageVector, label: Int, color: Color, onClick: () -> Unit) {
                Icon(
                    imageVector = icon,
                    contentDescription = stringResource(label),
                    tint = color,
                    modifier = Modifier.size(48.dp).clip(YuukaShapes.pill)
                        .clickable(onClick = onClick).padding(14.dp),
                )
            }
            if (record.isUnfinished) {
                if (record.status == DownloadStatus.Paused) {
                    Action(YuukaIcons.MediaPlay, R.string.download_resume, colors.accent, onRetry)
                } else if (record.canPause) {
                    Action(YuukaIcons.Pause, R.string.download_pause, colors.accent, onPause)
                }
                Action(YuukaIcons.Close, R.string.common_cancel, colors.danger, onCancel)
            } else {
                if (record.status != DownloadStatus.Completed && !record.url.startsWith("blob://")) {
                    Action(YuukaIcons.Refresh, R.string.common_retry, colors.accent, onRetry)
                }
                Action(YuukaIcons.Trash, R.string.common_delete, colors.textMuted, onDelete)
            }
        }

        if (isActive || record.status == DownloadStatus.Paused && record.ranges != null) {
            Spacer(Modifier.height(YuukaSpacing.sm))
            val fraction = if (record.totalBytes > 0L) record.progress else 0.35f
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
                        .background(if (isActive) colors.accent else colors.textMuted),
                )
            }
        }
    }
}

private val DownloadCategory.label: Int
    get() = when (this) {
        DownloadCategory.All -> R.string.common_all
        DownloadCategory.Images -> R.string.download_images
        DownloadCategory.Video -> R.string.download_video
        DownloadCategory.Audio -> R.string.download_audio
        DownloadCategory.Documents -> R.string.download_documents
        DownloadCategory.Apps -> R.string.download_apps
        DownloadCategory.Archives -> R.string.download_archives
        DownloadCategory.Other -> R.string.download_other
    }

private val DownloadCategory.icon: ImageVector
    get() = when (this) {
        DownloadCategory.All -> YuukaIcons.Download
        DownloadCategory.Images -> YuukaIcons.Image
        DownloadCategory.Video -> YuukaIcons.Video
        DownloadCategory.Audio -> YuukaIcons.Audio
        DownloadCategory.Documents -> YuukaIcons.FileDoc
        DownloadCategory.Apps -> YuukaIcons.TabGrid
        DownloadCategory.Archives -> YuukaIcons.Archive
        DownloadCategory.Other -> YuukaIcons.File
    }

internal fun formatBytes(bytes: Long): String {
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
