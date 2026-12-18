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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.github.gbandszxc.yuuka.data.db.HistoryEntity
import com.github.gbandszxc.yuuka.ui.components.GlassButton
import com.github.gbandszxc.yuuka.ui.components.GlassButtonTone
import com.github.gbandszxc.yuuka.ui.components.DeleteConfirmDialog
import com.github.gbandszxc.yuuka.ui.components.GroupedListRow
import com.github.gbandszxc.yuuka.ui.components.GlassCircleButton
import com.github.gbandszxc.yuuka.ui.components.GlassDialog
import com.github.gbandszxc.yuuka.ui.components.GlassTextField
import com.github.gbandszxc.yuuka.ui.components.GlassTopBar
import com.github.gbandszxc.yuuka.ui.components.ValueChip
import com.github.gbandszxc.yuuka.ui.theme.LocalYuukaColors
import com.github.gbandszxc.yuuka.ui.theme.YuukaIcons
import com.github.gbandszxc.yuuka.ui.theme.YuukaShapes
import com.github.gbandszxc.yuuka.ui.theme.YuukaSpacing
import com.github.gbandszxc.yuuka.ui.theme.YuukaType
import com.github.gbandszxc.yuuka.ui.theme.yuukaCanvasBackdrop
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.launch

@Composable
fun HistoryScreen(
    history: List<HistoryEntity>,
    onOpenUrl: (String) -> Unit,
    onDeleteItem: suspend (Long) -> Unit,
    onClearAll: suspend () -> Unit,
    onShowToast: (String) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalYuukaColors.current
    val scope = rememberCoroutineScope()
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var pendingDelete by remember { mutableStateOf<HistoryEntity?>(null) }
    var showClearConfirm by remember { mutableStateOf(false) }

    val zone = remember { ZoneId.systemDefault() }
    val today = remember { LocalDate.now(zone) }
    val yesterday = remember(today) { today.minusDays(1) }
    val timeFmt = remember { DateTimeFormatter.ofPattern("HH:mm") }
    val dateTimeFmt = remember { DateTimeFormatter.ofPattern("MM-dd HH:mm") }

    val grouped = remember(history, searchQuery, today) {
        val q = searchQuery.trim().lowercase()
        val filtered = if (q.isEmpty()) {
            history
        } else {
            history.filter {
                it.title.lowercase().contains(q) || it.url.lowercase().contains(q)
            }
        }
        val todayList = mutableListOf<HistoryEntity>()
        val yesterdayList = mutableListOf<HistoryEntity>()
        val earlierList = mutableListOf<HistoryEntity>()

        for (item in filtered) {
            val d = Instant.ofEpochMilli(item.visitedAt).atZone(zone).toLocalDate()
            when (d) {
                today -> todayList += item
                yesterday -> yesterdayList += item
                else -> earlierList += item
            }
        }
        buildList {
            if (todayList.isNotEmpty()) add("今天" to todayList)
            if (yesterdayList.isNotEmpty()) add("昨天" to yesterdayList)
            if (earlierList.isNotEmpty()) add("更早" to earlierList)
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .yuukaCanvasBackdrop(),
    ) {
        GlassTopBar(
            title = "历史记录",
            onBack = onBack,
            actions = {
                if (history.isNotEmpty()) {
                    GlassCircleButton(
                        icon = YuukaIcons.Trash,
                        contentDescription = "清空",
                        iconTint = colors.danger,
                        onClick = { showClearConfirm = true },
                    )
                }
            },
        )

        GlassTextField(
            value = searchQuery,
            onValueChange = { searchQuery = it },
            placeholder = "搜索标题或网址",
            leadingIcon = YuukaIcons.Search,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = YuukaSpacing.lg),
            trailing = if (searchQuery.isNotEmpty()) {
                {
                    Icon(
                        imageVector = YuukaIcons.Close,
                        contentDescription = "清空",
                        tint = colors.textMuted,
                        modifier = Modifier
                            .size(18.dp)
                            .clip(YuukaShapes.pill)
                            .clickable { searchQuery = "" },
                    )
                }
            } else {
                null
            },
        )

        Spacer(Modifier.height(YuukaSpacing.md))

        if (grouped.isEmpty()) {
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
                        imageVector = YuukaIcons.History,
                        contentDescription = null,
                        tint = colors.textMuted,
                        modifier = Modifier.size(40.dp),
                    )
                    Text(
                        text = if (searchQuery.isNotBlank()) "无匹配记录" else "暂无浏览历史",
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
            ) {
                grouped.forEach { (sectionLabel, itemsInSection) ->
                    item(key = "header_$sectionLabel") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = YuukaSpacing.md, bottom = YuukaSpacing.sm),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = sectionLabel,
                                color = colors.textSecondary,
                                style = YuukaType.label,
                                modifier = Modifier.weight(1f),
                            )
                            ValueChip(text = "${itemsInSection.size}")
                        }
                    }
                    itemsIndexed(itemsInSection, key = { _, item -> item.id }) { index, item ->
                        val formattedTime = remember(item.visitedAt, sectionLabel) {
                            val zdt = Instant.ofEpochMilli(item.visitedAt).atZone(zone)
                            if (sectionLabel == "更早") zdt.format(dateTimeFmt) else zdt.format(timeFmt)
                        }
                        GroupedListRow(index, itemsInSection.size,
                            onClick = { onOpenUrl(item.url) },
                            contentPadding = PaddingValues(horizontal = YuukaSpacing.lg, vertical = YuukaSpacing.md),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(34.dp)
                                        .clip(YuukaShapes.chip)
                                        .background(colors.surfaceElevated),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = YuukaIcons.Globe,
                                        contentDescription = null,
                                        tint = colors.accent,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                                Spacer(Modifier.width(YuukaSpacing.md))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = item.title.ifBlank { item.url },
                                        color = colors.textPrimary,
                                        style = YuukaType.bodyMedium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = item.url,
                                        color = colors.textMuted,
                                        style = YuukaType.caption,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                Spacer(Modifier.width(YuukaSpacing.sm))
                                ValueChip(text = formattedTime)
                                Spacer(Modifier.width(YuukaSpacing.xs))
                                Icon(
                                    imageVector = YuukaIcons.Close,
                                    contentDescription = "删除",
                                    tint = colors.textMuted,
                                    modifier = Modifier
                                        .size(32.dp)
                                        .clip(YuukaShapes.pill)
                                        .clickable {
                                            pendingDelete = item
                                        }
                                        .padding(7.dp),
                                )
                            }
                        }
                    }
                }
                item {
                    Spacer(Modifier.navigationBarsPadding())
                }
            }
        }
    }

    pendingDelete?.let { item ->
        DeleteConfirmDialog(
            title = "删除历史记录？",
            name = item.title.ifBlank { item.url },
            onDismiss = { pendingDelete = null },
            onConfirm = {
                pendingDelete = null
                scope.launch { onDeleteItem(item.id) }
            },
        )
    }

    GlassDialog(
        visible = showClearConfirm,
        onDismissRequest = { showClearConfirm = false },
    ) {
        Text("清空历史记录", color = colors.textPrimary, style = YuukaType.headline)
        Spacer(Modifier.height(YuukaSpacing.md))
        Text("确定清空全部本地浏览历史记录？", color = colors.textSecondary, style = YuukaType.body)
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
                        onClearAll()
                        onShowToast("历史记录已清空")
                    }
                },
                modifier = Modifier.weight(1f),
            )
        }
    }
}
