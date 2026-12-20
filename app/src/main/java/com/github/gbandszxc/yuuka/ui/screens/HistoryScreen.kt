package com.github.gbandszxc.yuuka.ui.screens

import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.github.gbandszxc.yuuka.R
import com.github.gbandszxc.yuuka.data.db.HistoryEntity
import com.github.gbandszxc.yuuka.ui.components.DeleteConfirmDialog
import com.github.gbandszxc.yuuka.ui.components.GroupedListRow
import com.github.gbandszxc.yuuka.ui.components.GlassCircleButton
import com.github.gbandszxc.yuuka.ui.components.GlassSearchField
import com.github.gbandszxc.yuuka.ui.components.CardHeading
import com.github.gbandszxc.yuuka.ui.components.EmptyListCard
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun rememberCollapsedSections(query: String = ""): MutableState<Set<String>> {
    val browsing = rememberSaveable { mutableStateOf(emptySet<String>()) }
    return if (query.isBlank()) browsing else remember(query) { mutableStateOf(emptySet()) }
}

@Composable
internal fun recordDateLabel(date: LocalDate): String {
    val today = LocalDate.now()
    return when (date) {
        today -> stringResource(R.string.history_today)
        today.minusDays(1) -> stringResource(R.string.history_yesterday)
        else -> date.toString()
    }
}

@Composable
internal fun RecordSectionHeader(
    title: String,
    count: Int,
    collapsed: Boolean = false,
    onToggle: (() -> Unit)? = null,
) {
    GroupedListRow(0, if (collapsed) 1 else count + 1, onClick = onToggle) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            if (onToggle != null) {
                Icon(
                    YuukaIcons.ChevronRight,
                    stringResource(if (collapsed) R.string.section_expand else R.string.section_collapse),
                    Modifier.size(18.dp).rotate(if (collapsed) 0f else 90f),
                    tint = LocalYuukaColors.current.textSecondary,
                )
                Spacer(Modifier.width(YuukaSpacing.sm))
            }
            CardHeading(title, Modifier.weight(1f))
            ValueChip(text = count.toString())
        }
    }
}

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
    val historyClearedMessage = stringResource(R.string.toast_history_cleared)
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var collapsed by rememberCollapsedSections(searchQuery)
    var pendingDelete by remember { mutableStateOf<HistoryEntity?>(null) }
    var showClearConfirm by remember { mutableStateOf(false) }

    val zone = remember { ZoneId.systemDefault() }
    val timeFmt = remember { DateTimeFormatter.ofPattern("HH:mm") }
    var grouped by remember { mutableStateOf<Map<LocalDate, List<HistoryEntity>>?>(null) }
    LaunchedEffect(history, searchQuery) {
        val query = searchQuery.trim()
        if (query.isNotEmpty()) delay(100)
        grouped = withContext(Dispatchers.Default) {
            history.asSequence()
                .filter { query.isEmpty() || it.title.contains(query, true) || it.url.contains(query, true) }
                .groupBy { Instant.ofEpochMilli(it.visitedAt).atZone(zone).toLocalDate() }
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .yuukaCanvasBackdrop(),
    ) {
        GlassTopBar(
            title = stringResource(R.string.settings_browsing_history),
            onBack = onBack,
            actions = {
                if (history.isNotEmpty()) {
                    GlassCircleButton(
                        icon = YuukaIcons.Trash,
                        contentDescription = stringResource(R.string.common_clear),
                        iconTint = colors.danger,
                        onClick = { showClearConfirm = true },
                    )
                }
            },
        )

        GlassSearchField(
            query = searchQuery,
            onQueryChange = { searchQuery = it },
            placeholder = stringResource(R.string.history_search_placeholder),
            modifier = Modifier.padding(horizontal = YuukaSpacing.lg),
        )

        Spacer(Modifier.height(YuukaSpacing.md))

        val sections = grouped
        if (sections == null) return@Column
        if (sections.isEmpty()) {
            EmptyListCard(
                YuukaIcons.History,
                if (searchQuery.isNotBlank()) {
                    stringResource(R.string.history_no_matches)
                } else {
                    stringResource(R.string.history_empty)
                },
                Modifier.padding(horizontal = YuukaSpacing.lg),
            )
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = YuukaSpacing.lg,
                    end = YuukaSpacing.lg,
                    bottom = YuukaSpacing.xxl,
                ),
            ) {
                sections.entries.forEachIndexed { group, (date, itemsInSection) ->
                    val key = "header_$date"
                    val folded = key in collapsed
                    item(key = key) {
                        if (group > 0) Spacer(Modifier.height(YuukaSpacing.lg))
                        RecordSectionHeader(recordDateLabel(date), itemsInSection.size, folded) {
                            collapsed = if (folded) collapsed - key else collapsed + key
                        }
                    }
                    if (folded) return@forEachIndexed
                    itemsIndexed(itemsInSection, key = { _, item -> item.id }) { index, item ->
                        val formattedTime = remember(item.visitedAt) {
                            Instant.ofEpochMilli(item.visitedAt).atZone(zone).format(timeFmt)
                        }
                        GroupedListRow(index + 1, itemsInSection.size + 1,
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
                                        color = colors.textSecondary,
                                        style = YuukaType.label,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                Spacer(Modifier.width(YuukaSpacing.sm))
                                ValueChip(text = formattedTime)
                                Spacer(Modifier.width(YuukaSpacing.xs))
                                Icon(
                                    imageVector = YuukaIcons.Close,
                                    contentDescription = stringResource(R.string.common_delete),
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
            title = stringResource(R.string.history_delete_title),
            name = item.title.ifBlank { item.url },
            onDismiss = { pendingDelete = null },
            onConfirm = {
                pendingDelete = null
                scope.launch { onDeleteItem(item.id) }
            },
        )
    }

    if (showClearConfirm) {
        DeleteConfirmDialog(
            title = stringResource(R.string.history_clear_title),
            name = stringResource(R.string.history_clear_confirm),
            confirmLabel = stringResource(R.string.common_clear),
            onDismiss = { showClearConfirm = false },
            onConfirm = {
                showClearConfirm = false
                scope.launch {
                    onClearAll()
                    onShowToast(historyClearedMessage)
                }
            },
        )
    }
}
