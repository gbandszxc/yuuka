package com.github.gbandszxc.yuuka.ui.browser

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.TransformOrigin
import androidx.annotation.StringRes
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.gbandszxc.yuuka.R
import com.github.gbandszxc.yuuka.browser.SniffedMediaItem
import com.github.gbandszxc.yuuka.plugin.ConsoleLogEntry
import com.github.gbandszxc.yuuka.ui.BrowserWorkspaceActions
import com.github.gbandszxc.yuuka.ui.BrowserWorkspaceState
import com.github.gbandszxc.yuuka.ui.components.GlassAnchoredSheet
import com.github.gbandszxc.yuuka.ui.components.GlassButton
import com.github.gbandszxc.yuuka.ui.components.GlassButtonTone
import com.github.gbandszxc.yuuka.ui.components.DeleteConfirmDialog
import com.github.gbandszxc.yuuka.ui.components.GroupedListRow
import com.github.gbandszxc.yuuka.ui.components.GlassCircleButton
import com.github.gbandszxc.yuuka.ui.components.GlassSegmentedPill
import com.github.gbandszxc.yuuka.ui.components.GlassTextField
import com.github.gbandszxc.yuuka.ui.components.ValueChip
import com.github.gbandszxc.yuuka.ui.theme.LocalYuukaColors
import com.github.gbandszxc.yuuka.ui.theme.YuukaIcons
import com.github.gbandszxc.yuuka.ui.theme.YuukaShapes
import com.github.gbandszxc.yuuka.ui.theme.YuukaSpacing
import com.github.gbandszxc.yuuka.ui.theme.YuukaType
import com.github.gbandszxc.yuuka.ui.theme.yuukaBottomSystemInsets
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class DevToolsTab(@StringRes val labelRes: Int) {
    Console(R.string.devtools_tab_console),
    Eval(R.string.devtools_tab_eval),
    Media(R.string.devtools_tab_media),
}

private enum class ConsoleLevelFilter(@StringRes val labelRes: Int) {
    All(R.string.common_all),
    Error(R.string.devtools_filter_errors),
    Warn(R.string.devtools_filter_warnings),
}

private val ConsoleLogTimeFormatter: java.time.format.DateTimeFormatter =
    java.time.format.DateTimeFormatter.ofPattern("HH:mm:ss").withZone(java.time.ZoneId.systemDefault())

@Composable
fun DevToolsSheet(
    visible: Boolean,
    progress: Animatable<Float, AnimationVector1D>,
    initialTab: Int,
    state: BrowserWorkspaceState,
    actions: BrowserWorkspaceActions,
    onDismiss: () -> Unit,
) {
    val colors = LocalYuukaColors.current
    var selectedTab by remember(visible, initialTab) {
        mutableStateOf(
            DevToolsTab.entries.getOrElse(initialTab) { DevToolsTab.Console },
        )
    }

    BackHandler(enabled = visible) {
        onDismiss()
    }

    val sheetModifier = if (state.isCompactWidth) {
        Modifier
            .fillMaxWidth()
            .yuukaBottomSystemInsets()
            .imePadding()
            .padding(horizontal = YuukaSpacing.md, vertical = YuukaSpacing.sm)
            .heightIn(min = 340.dp, max = 560.dp)
    } else {
        Modifier
            .widthIn(max = 720.dp)
            .fillMaxWidth()
            .yuukaBottomSystemInsets()
            .imePadding()
            .padding(horizontal = YuukaSpacing.xl, vertical = YuukaSpacing.md)
            .heightIn(min = 380.dp, max = 600.dp)
    }

    GlassAnchoredSheet(
        visible = visible,
        onDismiss = onDismiss,
        origin = TransformOrigin(0.5f, 0.96f),
        alignment = Alignment.BottomCenter,
        modifier = sheetModifier,
        progress = progress,
    ) {
        val tabLabels = DevToolsTab.entries.associateWith { tab ->
            when (tab) {
                DevToolsTab.Media -> stringResource(R.string.devtools_tab_media_count, state.sniffedMedia.size)
                else -> stringResource(tab.labelRes)
            }
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(YuukaSpacing.lg),
            verticalArrangement = Arrangement.spacedBy(YuukaSpacing.md),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
            ) {
                GlassSegmentedPill(
                    options = DevToolsTab.entries,
                    selected = selectedTab,
                    labelOf = tabLabels::getValue,
                    onSelect = { selectedTab = it },
                    modifier = Modifier.weight(1f),
                )
                GlassCircleButton(
                    icon = YuukaIcons.Close,
                    contentDescription = stringResource(R.string.devtools_close),
                    onClick = onDismiss,
                    size = 40.dp,
                )
            }

            HorizontalDivider(color = colors.divider, thickness = 0.75.dp)

            when (selectedTab) {
                DevToolsTab.Console -> ConsoleTabContent(
                    logs = state.devToolsLogs,
                    activeTabId = state.activeTab?.id,
                    onClear = actions.onClearDevToolsLogs,
                    onShowToast = actions.onShowToast,
                    modifier = Modifier.weight(1f, fill = false),
                )
                DevToolsTab.Eval -> EvalJsTabContent(
                    onEvaluate = actions.onEvaluateJavascript,
                    modifier = Modifier.weight(1f, fill = false),
                )
                DevToolsTab.Media -> SniffedMediaTabContent(
                    items = state.sniffedMedia,
                    onDownload = actions.onDownloadMedia,
                    onShowToast = actions.onShowToast,
                    modifier = Modifier.weight(1f, fill = false),
                )
            }
        }
    }
}

@Composable
private fun ConsoleTabContent(
    logs: List<ConsoleLogEntry>,
    activeTabId: String?,
    onClear: () -> Unit,
    onShowToast: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalYuukaColors.current
    val context = LocalContext.current
    var filter by remember { mutableStateOf(ConsoleLevelFilter.All) }

    var confirmingClear by remember { mutableStateOf(false) }
    if (confirmingClear) {
        DeleteConfirmDialog(
            title = stringResource(R.string.devtools_clear_logs_title),
            name = pluralStringResource(R.plurals.devtools_clear_logs_body, logs.size, logs.size),
            onDismiss = { confirmingClear = false },
            onConfirm = { confirmingClear = false; onClear() },
            confirmLabel = stringResource(R.string.common_clear),
        )
    }
    val filtered = remember(logs, activeTabId, filter) {
        logs.asSequence()
            .filter { activeTabId == null || it.tabId == activeTabId }
            .filter { entry ->
                when (filter) {
                    ConsoleLevelFilter.All -> true
                    ConsoleLevelFilter.Error -> entry.level.equals("error", ignoreCase = true)
                    ConsoleLevelFilter.Warn -> entry.level.equals("warn", ignoreCase = true)
                }
            }
            .toList()
            .asReversed()
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.xs),
        ) {
            ConsoleLevelFilter.entries.forEach { levelFilter ->
                val selected = filter == levelFilter
                Box(
                    modifier = Modifier
                        .clip(YuukaShapes.pill)
                        .background(if (selected) colors.accentSoft else colors.surfaceElevated)
                        .border(
                            0.75.dp,
                            if (selected) colors.accent else colors.divider,
                            YuukaShapes.pill,
                        )
                        .clickable(role = Role.Tab) { filter = levelFilter }
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    Text(
                        text = stringResource(levelFilter.labelRes),
                        color = if (selected) colors.accent else colors.textSecondary,
                        style = YuukaType.caption,
                    )
                }
            }
            Spacer(Modifier.weight(1f))
            if (logs.isNotEmpty()) {
                Box(
                    modifier = Modifier
                        .clip(YuukaShapes.pill)
                        .background(colors.dangerSoft)
                        .clickable(role = Role.Button) { confirmingClear = true }
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    Text(
                        text = stringResource(R.string.common_clear),
                        color = colors.danger,
                        style = YuukaType.caption,
                    )
                }
            }
        }

        if (filtered.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(200.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = stringResource(R.string.devtools_no_logs),
                    color = colors.textMuted,
                    style = YuukaType.bodyMedium,
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 360.dp),
            ) {
                itemsIndexed(filtered, key = { _, log -> log.id }) { index, entry ->
                    ConsoleLogRow(
                        index = index,
                        count = filtered.size,
                        entry = entry,
                        onClick = {
                            copyToClipboard(context, entry.message)
                            onShowToast(context.getString(R.string.devtools_log_copied))
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun ConsoleLogRow(
    index: Int,
    count: Int,
    entry: ConsoleLogEntry,
    onClick: () -> Unit,
) {
    val colors = LocalYuukaColors.current
    val levelLower = entry.level.lowercase(Locale.US)
    val levelColor = when (levelLower) {
        "error" -> colors.danger
        "warn" -> colors.warning
        else -> colors.accent
    }
    val timeText = remember(entry.timestampMs) {
        ConsoleLogTimeFormatter.format(java.time.Instant.ofEpochMilli(entry.timestampMs))
    }

    GroupedListRow(
        index = index,
        count = count,
        onClick = onClick,
        contentPadding = PaddingValues(horizontal = YuukaSpacing.md, vertical = YuukaSpacing.sm),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.xs),
        ) {
            ValueChip(
                text = entry.level.uppercase(Locale.US),
                tint = levelColor.copy(alpha = 0.16f),
                textColor = levelColor,
            )
            Text(
                text = timeText,
                color = colors.textMuted,
                style = YuukaType.caption,
            )
            if (entry.source.isNotBlank()) {
                ValueChip(
                    text = extractDisplayHost(entry.source),
                    modifier = Modifier.widthIn(max = 140.dp),
                )
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(
            text = entry.message,
            color = colors.textPrimary,
            style = TextStyle(
                fontFamily = FontFamily.Monospace,
                fontSize = 12.sp,
                lineHeight = 17.sp,
            ),
            maxLines = 4,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun EvalJsTabContent(
    onEvaluate: (String, (String?) -> Unit) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalYuukaColors.current
    var script by remember { mutableStateOf("") }
    var output by remember { mutableStateOf("") }
    var confirmingClear by remember { mutableStateOf(false) }
    if (confirmingClear) {
        DeleteConfirmDialog(
            title = stringResource(R.string.devtools_clear_eval_title),
            name = script.ifBlank { output },
            onDismiss = { confirmingClear = false },
            onConfirm = {
                confirmingClear = false
                script = ""
                output = ""
            },
            confirmLabel = stringResource(R.string.common_clear),
        )
    }
    val snippets = remember {
        listOf(
            "document.title",
            "location.href",
            "__yuukaDevTools.summary()",
            "document.links.length",
        )
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.xs),
        ) {
            snippets.forEach { snippet ->
                Box(
                    modifier = Modifier
                        .clip(YuukaShapes.pill)
                        .background(colors.surfaceElevated)
                        .border(0.75.dp, colors.divider, YuukaShapes.pill)
                        .clickable { script = snippet }
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                ) {
                    Text(
                        text = snippet,
                        color = colors.textSecondary,
                        style = TextStyle(
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                        ),
                    )
                }
            }
        }

        GlassTextField(
            value = script,
            onValueChange = { script = it },
            placeholder = stringResource(R.string.devtools_eval_placeholder),
            singleLine = false,
            maxLines = 4,
            textStyle = TextStyle(
                fontFamily = FontFamily.Monospace,
                fontSize = 13.sp,
                lineHeight = 18.sp,
            ),
            modifier = Modifier.fillMaxWidth(),
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
        ) {
            GlassButton(
                text = stringResource(R.string.common_clear),
                enabled = script.isNotEmpty() || output.isNotEmpty(),
                onClick = { confirmingClear = true },
                tone = GlassButtonTone.Tonal,
                modifier = Modifier.weight(1f),
            )
            GlassButton(
                text = stringResource(R.string.devtools_run),
                onClick = {
                    val code = script.trim()
                    if (code.isNotEmpty()) {
                        onEvaluate(code) { res ->
                            output = res ?: "null"
                        }
                    }
                },
                enabled = script.isNotBlank(),
                tone = GlassButtonTone.Primary,
                modifier = Modifier.weight(1f),
            )
        }

        if (output.isNotEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 60.dp, max = 180.dp)
                    .clip(YuukaShapes.control)
                    .background(colors.surfaceSunken)
                    .border(0.75.dp, colors.divider, YuukaShapes.control)
                    .verticalScroll(rememberScrollState())
                    .padding(YuukaSpacing.md),
            ) {
                SelectionContainer {
                    Text(
                        text = output,
                        color = colors.textPrimary,
                        style = TextStyle(
                            fontFamily = FontFamily.Monospace,
                            fontSize = 12.sp,
                            lineHeight = 18.sp,
                        ),
                    )
                }
            }
        }
    }
}

@Composable
private fun SniffedMediaTabContent(
    items: List<SniffedMediaItem>,
    onDownload: (url: String, title: String) -> Unit,
    onShowToast: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalYuukaColors.current
    val context = LocalContext.current

    if (items.isEmpty()) {
        Box(
            modifier = modifier
                .fillMaxWidth()
                .height(220.dp),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
            ) {
                Icon(
                    imageVector = YuukaIcons.MediaPlay,
                    contentDescription = null,
                    tint = colors.textMuted,
                    modifier = Modifier.size(34.dp),
                )
                Text(
                    text = stringResource(R.string.devtools_no_media),
                    color = colors.textSecondary,
                    style = YuukaType.bodyMedium,
                )
            }
        }
        return
    }

    LazyColumn(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(max = 380.dp),
    ) {
        itemsIndexed(items, key = { _, item -> item.url }) { index, media ->
            SniffedMediaRow(
                index = index,
                count = items.size,
                item = media,
                onCopy = {
                    copyToClipboard(context, media.url)
                    onShowToast(context.getString(R.string.common_link_copied))
                },
                onDownload = {
                    onDownload(media.url, media.title)
                },
            )
        }
    }
}

@Composable
private fun SniffedMediaRow(
    index: Int,
    count: Int,
    item: SniffedMediaItem,
    onCopy: () -> Unit,
    onDownload: () -> Unit,
) {
    val colors = LocalYuukaColors.current
    GroupedListRow(
        index = index,
        count = count,
        contentPadding = PaddingValues(YuukaSpacing.md),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.xs),
                ) {
                    ValueChip(
                        text = item.mimeType,
                        tint = colors.accentSoft,
                        textColor = colors.accent,
                    )
                    Text(
                        text = item.title.ifBlank { extractDisplayHost(item.url) },
                        color = colors.textPrimary,
                        style = YuukaType.label,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    text = item.url,
                    color = colors.textMuted,
                    style = YuukaType.caption,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(YuukaShapes.pill)
                    .background(colors.surface)
                    .border(0.75.dp, colors.divider, YuukaShapes.pill)
                    .clickable(role = Role.Button, onClick = onCopy),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = YuukaIcons.Copy,
                    contentDescription = stringResource(R.string.devtools_copy_media_url),
                    tint = colors.textPrimary,
                    modifier = Modifier.size(16.dp),
                )
            }

            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(YuukaShapes.pill)
                    .background(colors.accent)
                    .clickable(role = Role.Button, onClick = onDownload),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = YuukaIcons.Download,
                    contentDescription = stringResource(R.string.devtools_download_media),
                    tint = colors.onAccent,
                    modifier = Modifier.size(16.dp),
                )
            }
        }
    }
}
