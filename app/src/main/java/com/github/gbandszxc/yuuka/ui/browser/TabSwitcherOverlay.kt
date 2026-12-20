package com.github.gbandszxc.yuuka.ui.browser

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.github.gbandszxc.yuuka.R
import com.github.gbandszxc.yuuka.browser.BrowserTabState
import com.github.gbandszxc.yuuka.browser.TabGroup
import com.github.gbandszxc.yuuka.ui.BrowserWorkspaceActions
import com.github.gbandszxc.yuuka.ui.BrowserWorkspaceState
import com.github.gbandszxc.yuuka.ui.components.DeleteConfirmDialog
import com.github.gbandszxc.yuuka.ui.components.GlassCircleButton
import com.github.gbandszxc.yuuka.ui.components.GlassDialog
import com.github.gbandszxc.yuuka.ui.components.SettingActionRow
import com.github.gbandszxc.yuuka.ui.components.GlassSegmentedPill
import androidx.compose.ui.graphics.Brush
import com.github.gbandszxc.yuuka.ui.components.YuukaLogo
import com.github.gbandszxc.yuuka.ui.theme.LocalYuukaColors
import com.github.gbandszxc.yuuka.ui.theme.LocalYuukaMotion
import com.github.gbandszxc.yuuka.ui.theme.YuukaIcons
import com.github.gbandszxc.yuuka.ui.theme.YuukaShapes
import com.github.gbandszxc.yuuka.ui.theme.YuukaSpacing
import com.github.gbandszxc.yuuka.ui.theme.YuukaType
import com.github.gbandszxc.yuuka.ui.theme.yuukaCanvasBackdrop
import com.github.gbandszxc.yuuka.ui.theme.yuukaLiquidGlass
import com.github.gbandszxc.yuuka.ui.theme.yuukaSystemBarCutoutInsets
import kotlin.math.abs

private enum class TabFilterMode {
    Normal,
    Incognito,
}

private enum class CloseScope { Group, Mode, All }

@Composable
fun TabSwitcherOverlay(
    visible: Boolean,
    state: BrowserWorkspaceState,
    actions: BrowserWorkspaceActions,
    onDismiss: () -> Unit,
) {
    val colors = LocalYuukaColors.current
    val motion = LocalYuukaMotion.current
    val listMode = state.settings.tabListMode

    var filterMode by remember(visible, state.activeAccount.id) {
        mutableStateOf(
            if (state.activeTab?.isIncognito == true) {
                TabFilterMode.Incognito
            } else {
                TabFilterMode.Normal
            },
        )
    }

    BackHandler(enabled = visible) {
        onDismiss()
    }

    val normalTabs = remember(state.tabs) { state.tabs.filterNot { it.isIncognito } }
    val incognitoTabs = remember(state.tabs) { state.tabs.filter { it.isIncognito } }
    val incognito = filterMode == TabFilterMode.Incognito
    val modeTabs = if (incognito) incognitoTabs else normalTabs
    val groups = remember(visible, modeTabs) {
        if (!visible) emptyMap() else modeTabs.groupBy { it.group }
    }
    val ungrouped = TabGroup(incognito)
    var selected by remember(visible, state.activeAccount.id, filterMode) {
        mutableStateOf(state.activeTab?.group)
    }
    val group = selected?.takeIf { it in groups }
        ?: state.activeTab?.group?.takeIf { it in groups }
        ?: modeTabs.firstOrNull()?.group ?: ungrouped
    val displayedTabs = groups[group].orEmpty().asReversed()
    var dialog by remember(visible, state.activeAccount.id, group) { mutableStateOf<GroupDialog?>(null) }
    dialog?.let { request ->
        TabGroupDialog(
            request = request,
            current = group,
            groups = groups.keys,
            onDismiss = { dialog = null },
            onConfirm = { target ->
                dialog = null
                when (request) {
                    GroupDialog.Create -> {
                        actions.onCreateTabInGroup(target)
                        onDismiss()
                    }
                    GroupDialog.Edit -> actions.onRenameGroup(group, target.name)
                    is GroupDialog.Move -> actions.onMoveTab(request.tabId, target)
                }
                selected = target
            },
        )
    }
    var chooseClose by remember(visible, state.activeAccount.id, group) { mutableStateOf(false) }
    var closeScope by remember(visible, state.activeAccount.id, group) { mutableStateOf<CloseScope?>(null) }
    val allTitle = if (incognito) R.string.tabs_close_all_incognito_desc else R.string.tabs_close_all_normal
    if (chooseClose && closeScope == null) {
        GlassDialog(true, { chooseClose = false }) {
            SettingActionRow(
                YuukaIcons.Folder, stringResource(R.string.tabs_close_group), { closeScope = CloseScope.Group },
                valueBadge = displayedTabs.size.toString(),
            )
            SettingActionRow(
                if (incognito) YuukaIcons.Incognito else YuukaIcons.Globe,
                stringResource(allTitle), { closeScope = CloseScope.Mode },
                valueBadge = modeTabs.size.toString(), iconTint = colors.danger,
            )
            if (normalTabs.isNotEmpty() && incognitoTabs.isNotEmpty()) {
                SettingActionRow(
                    YuukaIcons.Trash, stringResource(R.string.tabs_close_both), { closeScope = CloseScope.All },
                    valueBadge = state.tabs.size.toString(), iconTint = colors.danger,
                )
            }
        }
    }
    closeScope?.let { scope ->
        val targets = when (scope) {
            CloseScope.Group -> displayedTabs
            CloseScope.Mode -> modeTabs
            CloseScope.All -> state.tabs
        }
        val title = when {
            scope == CloseScope.All -> stringResource(R.string.tabs_close_both_title)
            scope == CloseScope.Group -> stringResource(
                R.string.tabs_close_group_title,
                group.name.ifEmpty {
                    stringResource(if (groups.size > 1) R.string.tabs_default_group else R.string.tabs_ungrouped)
                },
            )
            incognito -> stringResource(R.string.tabs_close_all_incognito_title)
            else -> stringResource(R.string.tabs_close_normal_title)
        }
        DeleteConfirmDialog(
            title = title,
            name = if (scope == CloseScope.All) {
                stringResource(R.string.tabs_close_both_body, normalTabs.size, incognitoTabs.size)
            } else pluralStringResource(
                if (incognito) R.plurals.tabs_close_all_incognito_body else R.plurals.tabs_close_body,
                targets.size, targets.size,
            ),
            onDismiss = {
                chooseClose = false
                closeScope = null
            },
            onConfirm = {
                chooseClose = false
                closeScope = null
                actions.onCloseTabs(targets.mapTo(mutableSetOf()) { it.id })
            },
            confirmLabel = stringResource(R.string.tabs_close_all),
        )
    }

    val origin = if (state.isCompactWidth) {
        TransformOrigin(0.78f, 0.94f)
    } else {
        TransformOrigin(0.82f, 0.08f)
    }

    Box(modifier = Modifier.fillMaxSize()) {
        AnimatedVisibility(
            visible = visible,
            enter = fadeIn(motion.effectsTween(180)),
            exit = fadeOut(motion.effectsTween(140)),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(colors.scrim)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onDismiss,
                    ),
            )
        }

        AnimatedVisibility(
            visible = visible,
            enter = motion.originExpandEnter(origin, initialScale = 0.88f),
            exit = motion.originCollapseExit(origin, targetScale = 0.88f),
            modifier = Modifier.fillMaxSize(),
        ) {
            BoxWithConstraints(
                modifier = Modifier.fillMaxSize().yuukaSystemBarCutoutInsets(),
            ) {
                val panelHeight = (maxHeight * 0.62f + 52.dp).coerceAtLeast(320.dp).coerceAtMost(maxHeight)
                Column(
                    modifier = Modifier.align(Alignment.BottomCenter)
                        .widthIn(max = 620.dp)
                        .fillMaxWidth()
                        .heightIn(max = panelHeight)
                        .clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))
                        .background(colors.canvas),
                ) {
                    Row(
                        modifier = Modifier
                            .align(Alignment.CenterHorizontally)
                            .widthIn(max = 400.dp)
                            .fillMaxWidth()
                            .padding(horizontal = YuukaSpacing.md, vertical = YuukaSpacing.sm),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.xs),
                    ) {
                        GlassSegmentedPill(
                            options = TabFilterMode.entries,
                            selected = filterMode,
                            onSelect = { filterMode = it },
                            modifier = Modifier.weight(1f),
                        ) { mode, selected ->
                            val normal = mode == TabFilterMode.Normal
                            val count = if (normal) normalTabs.size else incognitoTabs.size
                            val tint = if (selected) colors.accent else colors.textSecondary
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Icon(
                                    imageVector = if (normal) YuukaIcons.Globe else YuukaIcons.Incognito,
                                    contentDescription = stringResource(if (normal) R.string.tabs_normal_desc else R.string.tabs_incognito_desc),
                                    tint = tint,
                                    modifier = Modifier.size(18.dp),
                                )
                                Text(
                                    text = if (count > 99) "99+" else count.toString(),
                                    color = tint,
                                    style = YuukaType.label,
                                    maxLines = 1,
                                )
                            }
                        }
                        GlassSegmentedPill(
                            options = listOf(false, true),
                            selected = listMode,
                            onSelect = { mode -> actions.onUpdateSettings { it.copy(tabListMode = mode) } },
                            modifier = Modifier.width(92.dp),
                        ) { list, selected ->
                            Icon(
                                imageVector = if (list) YuukaIcons.TabList else YuukaIcons.TabGrid,
                                contentDescription = stringResource(if (list) R.string.tabs_list_view else R.string.tabs_grid_view),
                                tint = if (selected) colors.accent else colors.textSecondary,
                                modifier = Modifier.size(19.dp),
                            )
                        }
                        if (filterMode == TabFilterMode.Normal) {
                            GlassCircleButton(
                                icon = YuukaIcons.ReopenTab,
                                enabled = state.canReopenClosedTab,
                                contentDescription = stringResource(R.string.tabs_reopen_closed),
                                onClick = {
                                    actions.onReopenClosedTab()
                                    onDismiss()
                                },
                                size = 40.dp,
                                iconTint = colors.accent,
                            )
                        }
                        GlassCircleButton(
                            icon = YuukaIcons.Close,
                            contentDescription = stringResource(R.string.tabs_close_switcher),
                            onClick = onDismiss,
                            size = 40.dp,
                        )
                    }
                    TabGroupBar(
                        groups = groups,
                        current = group,
                        onSelect = { selected = it },
                        onCreate = { dialog = GroupDialog.Create },
                        onEdit = { dialog = GroupDialog.Edit },
                        onCloseTabs = {
                            if (groups.size == 1) {
                                closeScope = CloseScope.Mode
                            } else {
                                chooseClose = true
                            }
                        },
                    )
                    if (displayedTabs.isEmpty()) {
                        Text(
                            text = stringResource(
                                if (filterMode == TabFilterMode.Incognito) R.string.tabs_empty_incognito else R.string.tabs_empty_normal,
                            ),
                            color = colors.textSecondary,
                            style = YuukaType.bodyMedium,
                            modifier = Modifier.align(Alignment.CenterHorizontally).padding(YuukaSpacing.lg),
                        )
                    } else {
                        val activeIndex = displayedTabs.indexOfFirst { it.id == state.activeTab?.id }.coerceAtLeast(0)
                        val cell: @Composable (BrowserTabState) -> Unit = { tab ->
                            TabThumbnailCard(
                                tab = tab,
                                thumbnail = if (visible && !listMode) {
                                    remember(tab.id, state.thumbnailVersion) { state.thumbnailProvider(tab.id) }
                                } else null,
                                listMode = listMode,
                                isActive = tab.id == state.activeTab?.id,
                                onSelect = {
                                    actions.onSelectTab(tab.id)
                                    onDismiss()
                                },
                                onClose = { actions.onCloseTab(tab.id) },
                                onMove = { dialog = GroupDialog.Move(tab.id) },
                            )
                        }
                        val content = Modifier.weight(1f, fill = false).fillMaxWidth()
                        androidx.compose.runtime.key(group, listMode) {
                            if (listMode) {
                                LazyColumn(
                                    state = rememberLazyListState(activeIndex),
                                    reverseLayout = true,
                                    modifier = content.padding(horizontal = YuukaSpacing.md)
                                        .clip(YuukaShapes.control).background(colors.surface),
                                ) {
                                    items(displayedTabs, key = { it.id }) { cell(it) }
                                }
                            } else {
                                val rows = if (panelHeight >= 456.dp && displayedTabs.size > 1) 2 else 1
                                val columns = displayedTabs.chunked(rows)
                                LazyRow(
                                    state = rememberLazyListState(activeIndex / rows),
                                    modifier = content,
                                    contentPadding = PaddingValues(horizontal = YuukaSpacing.md, vertical = 4.dp),
                                    horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.sm, Alignment.CenterHorizontally),
                                    verticalAlignment = Alignment.Bottom,
                                ) {
                                    items(columns, key = { it.first().id }) { column ->
                                        Column(verticalArrangement = Arrangement.spacedBy(YuukaSpacing.sm)) {
                                            column.asReversed().forEach { tab ->
                                                androidx.compose.runtime.key(tab.id) { cell(tab) }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    GlassCircleButton(
                        modifier = Modifier.align(Alignment.CenterHorizontally).padding(vertical = YuukaSpacing.sm),
                        icon = YuukaIcons.Plus,
                        contentDescription = stringResource(R.string.common_new_tab),
                        onClick = {
                            actions.onCreateTabInGroup(group)
                            onDismiss()
                        },
                        size = 48.dp,
                        tint = if (filterMode == TabFilterMode.Incognito) {
                            Color(0xFF7C3AED)
                        } else {
                            colors.accent
                        },
                        iconTint = Color.White,
                        shadowElevation = 6.dp,
                    )
                }
            }
        }
    }
}

@Composable
private fun TabThumbnailCard(
    tab: BrowserTabState,
    thumbnail: android.graphics.Bitmap?,
    listMode: Boolean,
    isActive: Boolean,
    onSelect: () -> Unit,
    onClose: () -> Unit,
    onMove: () -> Unit,
) {
    val colors = LocalYuukaColors.current
    val motion = LocalYuukaMotion.current
    val host = remember(tab.url) { extractDisplayHost(tab.url) }
    val displayTitle = tab.title.ifBlank {
        when {
            tab.isHome -> stringResource(R.string.common_home)
            host.isNotBlank() -> host
            else -> stringResource(R.string.common_new_tab)
        }
    }
    val activeAccent = if (tab.isIncognito) Color(0xFF8B5CF6) else colors.accent
    val cardShape = YuukaShapes.control
    var drag by remember(tab.id) { mutableStateOf(0f) }
    val offset by animateFloatAsState(drag, motion.pillSlideSpring(), label = "tab-swipe")
    val layout = if (listMode) {
        Modifier.fillMaxWidth()
    } else {
        Modifier.width(148.dp).height(132.dp)
    }

    Box(
        modifier = layout
            .graphicsLayer {
                translationX = if (listMode) offset else 0f
                translationY = if (listMode) 0f else offset
                val extent = if (listMode) size.width else size.height
                alpha = (1f - abs(offset) / extent.coerceAtLeast(1f)).coerceIn(0.25f, 1f)
            }
            .pointerInput(tab.id, listMode) {
                val reset = { drag = 0f }
                if (listMode) {
                    detectHorizontalDragGestures(
                        onDragCancel = reset,
                        onDragEnd = {
                            if (abs(drag) >= minOf(size.width * 0.3f, 120.dp.toPx())) onClose()
                            reset()
                        },
                    ) { change, delta ->
                        change.consume()
                        drag += delta
                    }
                } else {
                    detectVerticalDragGestures(
                        onDragCancel = reset,
                        onDragEnd = {
                            if (-drag >= size.height * 0.3f) onClose()
                            reset()
                        },
                    ) { change, delta ->
                        change.consume()
                        drag = (drag + delta).coerceAtMost(0f)
                    }
                }
            }
            .then(if (listMode) {
                Modifier.background(if (isActive) activeAccent.copy(alpha = 0.12f) else colors.surface)
            } else Modifier.yuukaLiquidGlass(
                shape = cardShape,
                tint = if (tab.isIncognito) colors.incognitoTint else colors.glassStrong,
                shadowElevation = 3.dp,
                opticalSheen = false,
            )
            .clip(cardShape)
            .border(
                width = if (isActive) 2.dp else 0.75.dp,
                color = if (isActive) activeAccent else colors.divider,
                shape = cardShape,
            ))
            .combinedClickable(
                role = Role.Button,
                onClick = onSelect,
                onLongClickLabel = stringResource(R.string.tabs_move_group),
                onLongClick = onMove,
            ),
    ) {
        if (!listMode) Box(Modifier.matchParentSize(), contentAlignment = Alignment.Center) {
            val thumbBitmap = remember(thumbnail) { thumbnail?.asImageBitmap() }
            when {
                !tab.isHome && thumbBitmap != null -> {
                    Image(
                        bitmap = thumbBitmap,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                tab.isHome -> {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .yuukaCanvasBackdrop(),
                        contentAlignment = Alignment.Center,
                    ) {
                        YuukaLogo(modifier = Modifier.size(40.dp))
                    }
                }
                else -> {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(YuukaSpacing.xs),
                        modifier = Modifier.padding(YuukaSpacing.md),
                    ) {
                        Icon(
                            imageVector = if (tab.isIncognito) YuukaIcons.Incognito else YuukaIcons.Globe,
                            contentDescription = null,
                            tint = colors.textMuted,
                            modifier = Modifier.size(28.dp),
                        )
                        if (host.isNotBlank()) {
                            Text(
                                text = host,
                                color = colors.textSecondary,
                                style = YuukaType.caption,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
        val cardOverlayBrush = remember(colors.surface) {
            Brush.verticalGradient(
                0f to colors.surface,
                0.48f to colors.surface.copy(alpha = 0.96f),
                0.7f to colors.surface.copy(alpha = 0.87f),
                1f to colors.surface.copy(alpha = 0f),
            )
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .then(if (listMode) Modifier else Modifier.background(cardOverlayBrush))
                .padding(
                    start = YuukaSpacing.md, end = YuukaSpacing.xs,
                    top = if (listMode) 6.dp else 0.dp, bottom = if (listMode) 6.dp else 12.dp,
                ),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val faviconBitmap = remember(tab.favicon) { tab.favicon?.asImageBitmap() }
            if (faviconBitmap != null && !tab.isHome) {
                Image(
                    bitmap = faviconBitmap,
                    contentDescription = null,
                    modifier = Modifier
                        .size(16.dp)
                        .clip(RoundedCornerShape(4.dp)),
                )
            } else {
                Icon(
                    imageVector = when {
                        tab.isHome -> YuukaIcons.Home
                        tab.isIncognito -> YuukaIcons.Incognito
                        else -> YuukaIcons.Globe
                    },
                    contentDescription = null,
                    tint = if (isActive) activeAccent else colors.textSecondary,
                    modifier = Modifier.size(16.dp),
                )
            }
            Spacer(Modifier.width(YuukaSpacing.xs))
            Text(
                text = displayTitle,
                color = colors.textPrimary,
                style = if (listMode) YuukaType.bodyMedium else YuukaType.caption,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Box(
                modifier = Modifier
                    .size(if (listMode) 44.dp else 36.dp)
                    .clip(YuukaShapes.pill)
                    .clickable(role = Role.Button, onClick = onClose),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = YuukaIcons.Close,
                    contentDescription = stringResource(R.string.browser_close_tab),
                    tint = colors.textSecondary,
                    modifier = if (listMode) Modifier.size(14.dp) else Modifier
                        .size(22.dp).background(colors.textPrimary.copy(alpha = 0.08f), CircleShape).padding(4.dp),
                )
            }
        }
    }
}
