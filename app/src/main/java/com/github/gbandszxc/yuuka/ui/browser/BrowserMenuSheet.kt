package com.github.gbandszxc.yuuka.ui.browser

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.github.gbandszxc.yuuka.data.repository.MenuActionCatalog
import com.github.gbandszxc.yuuka.plugin.PluginIds
import com.github.gbandszxc.yuuka.ui.AppRoute
import com.github.gbandszxc.yuuka.ui.BrowserWorkspaceActions
import com.github.gbandszxc.yuuka.ui.BrowserWorkspaceState
import com.github.gbandszxc.yuuka.ui.components.GlassAnchoredSheet
import com.github.gbandszxc.yuuka.ui.components.GlassButton
import com.github.gbandszxc.yuuka.ui.components.GlassButtonTone
import com.github.gbandszxc.yuuka.ui.components.GlassCard
import com.github.gbandszxc.yuuka.ui.components.GlassCircleButton
import com.github.gbandszxc.yuuka.ui.components.GlassDialog
import com.github.gbandszxc.yuuka.ui.components.ValueChip
import com.github.gbandszxc.yuuka.ui.theme.LocalYuukaColors
import com.github.gbandszxc.yuuka.ui.theme.LocalYuukaMotion
import com.github.gbandszxc.yuuka.ui.theme.YuukaIcons
import com.github.gbandszxc.yuuka.ui.theme.YuukaShapes
import com.github.gbandszxc.yuuka.ui.theme.YuukaSpacing
import com.github.gbandszxc.yuuka.ui.theme.YuukaType
import com.github.gbandszxc.yuuka.ui.theme.yuukaBottomSystemInsets
import com.github.gbandszxc.yuuka.ui.theme.yuukaTopSystemInsets
import kotlin.math.roundToInt

private data class MenuActionSpec(
    val id: String,
    val label: String,
    val icon: ImageVector,
    val active: Boolean = false,
    val enabled: Boolean = true,
    val onClick: () -> Unit,
)

private data class MenuLibraryDestination(
    val label: String,
    val icon: ImageVector,
    val route: AppRoute,
    val badgeCount: Int = 0,
)

@Composable
fun BrowserMenuSheet(
    visible: Boolean,
    state: BrowserWorkspaceState,
    actions: BrowserWorkspaceActions,
    onDismiss: () -> Unit,
    onOpenFindInPage: () -> Unit,
    onOpenReader: () -> Unit,
    onOpenDevTools: (initialTab: Int) -> Unit,
    onOpenHomeCustomize: () -> Unit,
    onOpenClearData: () -> Unit,
) {
    val colors = LocalYuukaColors.current
    val context = LocalContext.current
    val tab = state.activeTab
    val isHome = tab?.isHome != false
    val isIncognito = tab?.isIncognito == true
    val isDesktopUa = tab?.isDesktopUa == true
    val isLoading = tab?.isLoading == true
    val blockedCount = tab?.blockedAdsCount ?: 0
    var showCustomizeDialog by remember { mutableStateOf(false) }

    val groups = state.menuCommands.groupBy { it.scriptId }
    var selectedScript by remember(visible, tab?.id) { mutableStateOf<String?>(null) }
    val commands = groups[selectedScript]

    BackHandler(enabled = visible) {
        if (commands != null) selectedScript = null else onDismiss()
    }

    val origin = if (state.isCompactWidth) {
        TransformOrigin(0.92f, 0.96f)
    } else {
        TransformOrigin(0.92f, 0.04f)
    }

    val sheetModifier = if (state.isCompactWidth) {
        Modifier
            .fillMaxWidth()
            .yuukaBottomSystemInsets()
            .padding(horizontal = YuukaSpacing.md, vertical = YuukaSpacing.sm)
            .heightIn(max = 640.dp)
    } else {
        Modifier
            .widthIn(max = 400.dp)
            .fillMaxWidth()
            .yuukaTopSystemInsets()
            .padding(top = 74.dp, end = YuukaSpacing.lg, bottom = YuukaSpacing.lg)
            .heightIn(max = 680.dp)
    }

    val specById = mapOf(
        MenuActionCatalog.NEW_TAB to MenuActionSpec(
            id = MenuActionCatalog.NEW_TAB,
            label = "新标签页",
            icon = YuukaIcons.Plus,
            onClick = {
                actions.onCreateTab(null, false)
                onDismiss()
            },
        ),
        MenuActionCatalog.INCOGNITO to MenuActionSpec(
            id = MenuActionCatalog.INCOGNITO,
            label = "无痕模式",
            icon = YuukaIcons.Incognito,
            active = isIncognito,
            onClick = {
                actions.onCreateTab(null, true)
                onDismiss()
            },
        ),
        MenuActionCatalog.BOOKMARK_PAGE to MenuActionSpec(
            id = MenuActionCatalog.BOOKMARK_PAGE,
            label = if (state.isCurrentPageBookmarked) "取消收藏" else "收藏网页",
            icon = if (state.isCurrentPageBookmarked) YuukaIcons.BookmarkFilled else YuukaIcons.Bookmark,
            active = state.isCurrentPageBookmarked,
            enabled = !isHome,
            onClick = {
                actions.onToggleBookmark()
                onDismiss()
            },
        ),
        MenuActionCatalog.DESKTOP_UA to MenuActionSpec(
            id = MenuActionCatalog.DESKTOP_UA,
            label = "桌面版",
            icon = YuukaIcons.Desktop,
            active = isDesktopUa,
            onClick = {
                actions.onToggleDesktopUa()
                onDismiss()
            },
        ),
        MenuActionCatalog.FIND_IN_PAGE to MenuActionSpec(
            id = MenuActionCatalog.FIND_IN_PAGE,
            label = "页内查找",
            icon = YuukaIcons.Search,
            enabled = !isHome,
            onClick = {
                onDismiss()
                onOpenFindInPage()
            },
        ),
        MenuActionCatalog.RELOAD to MenuActionSpec(
            id = MenuActionCatalog.RELOAD,
            label = if (isLoading) "停止" else "刷新",
            icon = if (isLoading) YuukaIcons.Close else YuukaIcons.Refresh,
            enabled = !isHome,
            onClick = {
                if (isLoading) actions.onStopLoading() else actions.onReload()
                onDismiss()
            },
        ),
        MenuActionCatalog.SHARE to MenuActionSpec(
            id = MenuActionCatalog.SHARE,
            label = "分享",
            icon = YuukaIcons.Share,
            enabled = !isHome && tab.url.isNotBlank(),
            onClick = {
                if (tab != null) {
                    actions.onShareUrl(tab.title, tab.url)
                }
                onDismiss()
            },
        ),
        MenuActionCatalog.COPY_URL to MenuActionSpec(
            id = MenuActionCatalog.COPY_URL,
            label = "复制链接",
            icon = YuukaIcons.Copy,
            enabled = !isHome && tab.url.isNotBlank(),
            onClick = {
                if (tab != null && tab.url.isNotBlank()) {
                    copyToClipboard(context, tab.url)
                    actions.onShowToast("已复制链接")
                }
                onDismiss()
            },
        ),
        MenuActionCatalog.HOME_CUSTOMIZE to MenuActionSpec(
            id = MenuActionCatalog.HOME_CUSTOMIZE,
            label = "主页定制",
            icon = YuukaIcons.Image,
            onClick = {
                onDismiss()
                onOpenHomeCustomize()
            },
        ),
        MenuActionCatalog.CLEAR_DATA to MenuActionSpec(
            id = MenuActionCatalog.CLEAR_DATA,
            label = "清理数据",
            icon = YuukaIcons.Trash,
            onClick = {
                onDismiss()
                onOpenClearData()
            },
        ),
    )

    val quickActions = state.settings.menuActionIds.mapNotNull { specById[it] }
    val readerEnabled = state.pluginStates[PluginIds.READER]?.enabled == true
    val devToolsEnabled = state.pluginStates[PluginIds.DEVTOOLS]?.enabled == true
    val mediaSnifferEnabled = state.pluginStates[PluginIds.MEDIA_SNIFFER]?.enabled == true
    val hasActivePlugins = readerEnabled || devToolsEnabled || mediaSnifferEnabled

    val libraryDestinations = listOf(
        MenuLibraryDestination("书签", YuukaIcons.Bookmark, AppRoute.Bookmarks()),
        MenuLibraryDestination("历史", YuukaIcons.History, AppRoute.History),
        MenuLibraryDestination("下载", YuukaIcons.Download, AppRoute.Downloads),
        MenuLibraryDestination(
            "脚本",
            YuukaIcons.Script,
            AppRoute.Userscripts,
            badgeCount = state.scriptUpdates,
        ),
        MenuLibraryDestination("插件", YuukaIcons.Plugin, AppRoute.Plugins),
    )

    GlassAnchoredSheet(
        visible = visible,
        onDismiss = onDismiss,
        origin = origin,
        alignment = if (state.isCompactWidth) Alignment.BottomEnd else Alignment.TopEnd,
        modifier = sheetModifier,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(YuukaSpacing.lg),
            verticalArrangement = Arrangement.spacedBy(YuukaSpacing.md),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.xs),
            ) {
                AccountAvatarBadge(
                    account = state.activeAccount,
                    size = 38.dp,
                    modifier = Modifier.clip(CircleShape).clickable(role = Role.Button, onClickLabel = "账号与同步") {
                        onDismiss()
                        actions.onOpenRoute(AppRoute.ProfileSync)
                    },
                )

                Spacer(Modifier.weight(1f))

                GlassCircleButton(
                    icon = YuukaIcons.Sliders,
                    contentDescription = "编辑菜单",
                    size = 36.dp,
                    tint = colors.surfaceElevated,
                    onClick = {
                        onDismiss()
                        showCustomizeDialog = true
                    },
                )
                GlassCircleButton(
                    icon = YuukaIcons.Settings,
                    contentDescription = "设置",
                    size = 36.dp,
                    tint = colors.surfaceElevated,
                    onClick = {
                        onDismiss()
                        actions.onOpenRoute(AppRoute.Settings)
                    },
                )
            }

            if (blockedCount > 0 || isIncognito || isDesktopUa) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.xs),
                ) {
                    if (blockedCount > 0) {
                        Row(
                            modifier = Modifier
                                .clip(YuukaShapes.pill)
                                .background(colors.success.copy(alpha = 0.14f))
                                .padding(horizontal = 10.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(
                                imageVector = YuukaIcons.Shield,
                                contentDescription = null,
                                tint = colors.success,
                                modifier = Modifier.size(13.dp),
                            )
                            Text(
                                text = "已拦截 $blockedCount",
                                color = colors.success,
                                style = YuukaType.caption,
                            )
                        }
                    }
                    if (isIncognito) {
                        ValueChip(
                            text = "无痕模式",
                            tint = colors.incognitoTint,
                            textColor = colors.textPrimary,
                        )
                    }
                    if (isDesktopUa) {
                        ValueChip(
                            text = "桌面版",
                            tint = colors.accentSoft,
                            textColor = colors.accent,
                        )
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(YuukaShapes.card)
                    .background(colors.surfaceElevated)
                    .border(0.75.dp, colors.divider, YuukaShapes.card)
                    .padding(vertical = 10.dp, horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                libraryDestinations.forEach { dest ->
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clip(YuukaShapes.control)
                            .clickable(role = Role.Button) {
                                onDismiss()
                                actions.onOpenRoute(dest.route)
                            }
                            .padding(vertical = 4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .width(44.dp)
                                .height(24.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = dest.icon,
                                contentDescription = dest.label,
                                tint = colors.textPrimary,
                                modifier = Modifier.size(20.dp),
                            )
                            if (dest.badgeCount > 0) {
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .offset(y = (-3).dp)
                                        .clip(YuukaShapes.pill)
                                        .background(colors.accent)
                                        .border(1.dp, colors.surfaceElevated, YuukaShapes.pill)
                                        .padding(horizontal = 5.dp, vertical = 1.dp),
                                ) {
                                    Text(
                                        text = "${dest.badgeCount}",
                                        color = colors.onAccent,
                                        style = YuukaType.caption,
                                    )
                                }
                            }
                        }
                        Text(
                            text = dest.label,
                            color = colors.textSecondary,
                            style = YuukaType.caption,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            if (quickActions.isEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(YuukaShapes.control)
                        .background(colors.surfaceElevated)
                        .clickable {
                            onDismiss()
                            showCustomizeDialog = true
                        }
                        .padding(horizontal = YuukaSpacing.md, vertical = YuukaSpacing.md),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = YuukaIcons.Sliders,
                        contentDescription = null,
                        tint = colors.accent,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(YuukaSpacing.sm))
                    Text(
                        text = "自定义常用操作",
                        color = colors.accent,
                        style = YuukaType.label,
                    )
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(YuukaSpacing.sm)) {
                    quickActions.chunked(4).forEach { rowActions ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.xs),
                        ) {
                            rowActions.forEach { action ->
                                QuickActionTile(
                                    action = action,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            repeat(4 - rowActions.size) {
                                Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                }
            }

            if (state.menuCommands.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(YuukaSpacing.xs)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(YuukaShapes.control)
                            .clickable {
                                if (commands != null) {
                                    selectedScript = null
                                } else {
                                    onDismiss()
                                    actions.onOpenRoute(AppRoute.Userscripts)
                                }
                            }
                            .padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = if (commands == null) YuukaIcons.Script else YuukaIcons.Back,
                            contentDescription = null,
                            tint = colors.accent,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(YuukaSpacing.sm))
                        Text(
                            text = commands?.first()?.scriptName ?: "脚本菜单",
                            color = colors.textSecondary,
                            style = YuukaType.label,
                            modifier = Modifier.weight(1f),
                        )
                    }

                    GlassCard(
                        backgroundColor = colors.surfaceElevated,
                        shape = YuukaShapes.control,
                        contentPadding = PaddingValues(0.dp),
                    ) {
                        val rows = commands ?: groups.values.map { it.first() }
                        rows.forEachIndexed { idx, cmd ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        if (commands == null) {
                                            selectedScript = cmd.scriptId
                                        } else {
                                            actions.onInvokeMenuCommand(cmd.commandId)
                                            onDismiss()
                                        }
                                    }
                                    .padding(horizontal = YuukaSpacing.md, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
                            ) {
                                Text(
                                    text = if (commands == null) cmd.scriptName else cmd.caption,
                                    color = colors.textPrimary,
                                    style = YuukaType.label,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                if (commands == null) {
                                    Icon(
                                        imageVector = YuukaIcons.ChevronRight,
                                        contentDescription = null,
                                        tint = colors.textMuted,
                                        modifier = Modifier.size(15.dp),
                                    )
                                }
                            }
                            if (idx < rows.lastIndex) {
                                HorizontalDivider(
                                    color = colors.divider,
                                    thickness = 0.5.dp,
                                    modifier = Modifier.padding(horizontal = YuukaSpacing.md),
                                )
                            }
                        }
                    }
                }
            }

            if (hasActivePlugins) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
                ) {
                    if (readerEnabled) {
                        PluginActionChip(
                            icon = YuukaIcons.Reader,
                            label = "阅读模式",
                            enabled = !isHome,
                            onClick = {
                                onDismiss()
                                onOpenReader()
                            },
                            modifier = Modifier.weight(1f),
                        )
                    }
                    if (devToolsEnabled) {
                        PluginActionChip(
                            icon = YuukaIcons.WebViewChip,
                            label = "网页调试",
                            enabled = true,
                            onClick = {
                                onDismiss()
                                onOpenDevTools(0)
                            },
                            modifier = Modifier.weight(1f),
                        )
                    }
                    if (mediaSnifferEnabled) {
                        PluginActionChip(
                            icon = YuukaIcons.MediaPlay,
                            label = "媒体嗅探",
                            enabled = true,
                            onClick = {
                                onDismiss()
                                onOpenDevTools(2)
                            },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
    }

    MenuCustomizeDialog(
        visible = showCustomizeDialog,
        enabledIds = state.settings.menuActionIds,
        onSaveOrder = { nextIds ->
            actions.onUpdateSettings { it.copy(menuActionIds = nextIds) }
        },
        onDismiss = { showCustomizeDialog = false },
    )
}

@Composable
fun MenuCustomizeDialog(
    visible: Boolean,
    enabledIds: List<String>,
    onSaveOrder: (List<String>) -> Unit,
    onDismiss: () -> Unit,
) {
    if (!visible) return
    val colors = LocalYuukaColors.current
    var draftIds by remember(visible, enabledIds) { mutableStateOf(enabledIds) }
    val disabledIds = remember(draftIds) {
        val activeSet = draftIds.toSet()
        MenuActionCatalog.allIds.filterNot { it in activeSet }
    }

    GlassDialog(
        visible = true,
        onDismissRequest = onDismiss,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "自定义工具菜单",
                color = colors.textPrimary,
                style = YuukaType.headline,
                modifier = Modifier.weight(1f),
            )
            ValueChip(
                text = "恢复默认",
                tint = colors.surfaceElevated,
                textColor = colors.textSecondary,
                modifier = Modifier
                    .clip(YuukaShapes.pill)
                    .clickable { draftIds = MenuActionCatalog.defaultIds },
            )
        }

        Spacer(Modifier.height(YuukaSpacing.md))

        val scroll = rememberScrollState()
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f, fill = false)
                .heightIn(max = 380.dp)
                .verticalScroll(scroll),
            verticalArrangement = Arrangement.spacedBy(YuukaSpacing.md),
        ) {
            if (draftIds.isNotEmpty()) {
                DraggableMenuActions(draftIds, scroll) { draftIds = it }
            }

            if (disabledIds.isNotEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(YuukaShapes.card)
                        .background(colors.surfaceSunken),
                ) {
                    disabledIds.forEachIndexed { index, id ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    draftIds = draftIds + id
                                }
                                .heightIn(min = 48.dp)
                                .padding(horizontal = YuukaSpacing.md),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = menuActionIcon(id),
                                contentDescription = null,
                                tint = colors.textMuted,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(YuukaSpacing.md))
                            Text(
                                text = menuActionLabel(id),
                                color = colors.textSecondary,
                                style = YuukaType.bodyMedium,
                                modifier = Modifier.weight(1f),
                            )
                            Icon(
                                imageVector = YuukaIcons.Plus,
                                contentDescription = "添加",
                                tint = colors.accent,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                        if (index < disabledIds.lastIndex) {
                            HorizontalDivider(
                                color = colors.divider,
                                thickness = 0.5.dp,
                                modifier = Modifier.padding(horizontal = YuukaSpacing.md),
                            )
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(YuukaSpacing.lg))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
        ) {
            GlassButton(
                text = "取消",
                tone = GlassButtonTone.Tonal,
                onClick = onDismiss,
                modifier = Modifier.weight(1f),
            )
            GlassButton(
                text = "保存",
                onClick = {
                    onSaveOrder(draftIds)
                    onDismiss()
                },
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun DraggableMenuActions(ids: List<String>, scroll: ScrollState, onChange: (List<String>) -> Unit) {
    val colors = LocalYuukaColors.current
    val motion = LocalYuukaMotion.current
    val rowHeight = 52.dp
    val rowPx = with(LocalDensity.current) { rowHeight.roundToPx().toFloat() }
    var from by remember(ids) { mutableIntStateOf(-1) }
    var viewportY by remember { mutableFloatStateOf(0f) }
    fun draggedTop(): Float {
        val top = viewportY.coerceIn(0f, (scroll.viewportSize - rowPx).coerceAtLeast(0f))
        return (top + scroll.value).coerceAtMost(ids.lastIndex * rowPx)
    }
    fun target() = (draggedTop() / rowPx).roundToInt()

    LaunchedEffect(from, rowPx) {
        if (from < 0) return@LaunchedEffect
        scroll.scroll {
            var last = withFrameMillis { it }
            while (from >= 0) {
                val now = withFrameMillis { it }
                val step = rowPx * (now - last).coerceAtMost(50) / 150f
                last = now
                val edge = minOf(rowPx, scroll.viewportSize / 3f)
                val center = viewportY + rowPx / 2
                val remaining = ids.size * rowPx - scroll.viewportSize - scroll.value
                when {
                    center < edge -> scrollBy(-step)
                    center > scroll.viewportSize - edge && remaining > 0 -> scrollBy(minOf(step, remaining))
                }
            }
        }
    }

    Column(Modifier.fillMaxWidth().clip(YuukaShapes.card).background(colors.surfaceElevated)) {
        val to = if (from >= 0) target() else -1
        ids.forEachIndexed { index, id ->
            val moving = index == from
            val shift = when {
                index > from && index <= to -> -rowPx
                index < from && index >= to -> rowPx
                else -> 0f
            }
            val offset = if (from >= 0 && !moving) {
                animateFloatAsState(shift, motion.spatialSpring(), label = "menuOrder")
            } else null
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(rowHeight)
                    .zIndex(if (moving) 1f else 0f)
                    .graphicsLayer {
                        translationY = if (moving) draggedTop() - index * rowPx else offset?.value ?: 0f
                    }
                    .then(if (moving) Modifier.background(colors.surface).background(colors.accentSoft) else Modifier)
                    .reorderActions(index, ids.lastIndex) { onChange(ids.moved(index, it)) },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = YuukaIcons.DragHandle,
                    contentDescription = null,
                    tint = if (moving) colors.accent else colors.textMuted,
                    modifier = Modifier
                        .size(48.dp)
                        .pointerInput(ids, rowPx) {
                            if (ids.size == 1) return@pointerInput
                            detectVerticalDragGestures(
                                onDragStart = {
                                    viewportY = index * rowPx - scroll.value
                                    from = index
                                },
                                onDragCancel = { from = -1 },
                                onDragEnd = {
                                    val end = target()
                                    if (index != end) onChange(ids.moved(index, end))
                                    from = -1
                                },
                            ) { change, delta ->
                                change.consume()
                                viewportY += delta
                            }
                        }
                        .padding(14.dp),
                )
                Icon(menuActionIcon(id), null, Modifier.size(18.dp), tint = colors.accent)
                Spacer(Modifier.width(YuukaSpacing.sm))
                Text(
                    text = menuActionLabel(id),
                    color = colors.textPrimary,
                    style = YuukaType.bodyMedium,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Icon(
                    imageVector = YuukaIcons.Close,
                    contentDescription = "移除${menuActionLabel(id)}",
                    tint = colors.danger,
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .clickable(role = Role.Button) { onChange(ids - id) }
                        .padding(16.dp),
                )
            }
        }
    }
}

private fun menuActionLabel(id: String): String = when (id) {
    MenuActionCatalog.NEW_TAB -> "新标签页"
    MenuActionCatalog.INCOGNITO -> "无痕模式"
    MenuActionCatalog.BOOKMARK_PAGE -> "收藏网页"
    MenuActionCatalog.DESKTOP_UA -> "桌面版"
    MenuActionCatalog.FIND_IN_PAGE -> "页内查找"
    MenuActionCatalog.RELOAD -> "刷新 / 停止"
    MenuActionCatalog.SHARE -> "分享"
    MenuActionCatalog.COPY_URL -> "复制链接"
    MenuActionCatalog.HOME_CUSTOMIZE -> "主页定制"
    MenuActionCatalog.CLEAR_DATA -> "清理数据"
    else -> id
}

private fun menuActionIcon(id: String): ImageVector = when (id) {
    MenuActionCatalog.NEW_TAB -> YuukaIcons.Plus
    MenuActionCatalog.INCOGNITO -> YuukaIcons.Incognito
    MenuActionCatalog.BOOKMARK_PAGE -> YuukaIcons.Bookmark
    MenuActionCatalog.DESKTOP_UA -> YuukaIcons.Desktop
    MenuActionCatalog.FIND_IN_PAGE -> YuukaIcons.Search
    MenuActionCatalog.RELOAD -> YuukaIcons.Refresh
    MenuActionCatalog.SHARE -> YuukaIcons.Share
    MenuActionCatalog.COPY_URL -> YuukaIcons.Copy
    MenuActionCatalog.HOME_CUSTOMIZE -> YuukaIcons.Image
    MenuActionCatalog.CLEAR_DATA -> YuukaIcons.Trash
    else -> YuukaIcons.Settings
}

@Composable
private fun QuickActionTile(
    action: MenuActionSpec,
    modifier: Modifier = Modifier,
) {
    val colors = LocalYuukaColors.current
    Column(
        modifier = modifier
            .graphicsLayer { alpha = if (action.enabled) 1f else 0.4f }
            .clip(YuukaShapes.control)
            .clickable(
                enabled = action.enabled,
                role = Role.Button,
                onClick = action.onClick,
            )
            .padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(CircleShape)
                .background(if (action.active) colors.accentSoft else colors.surfaceElevated)
                .border(
                    width = if (action.active) 1.dp else 0.5.dp,
                    color = if (action.active) colors.accent else colors.divider,
                    shape = CircleShape,
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = action.icon,
                contentDescription = action.label,
                tint = if (action.active) colors.accent else colors.textPrimary,
                modifier = Modifier.size(19.dp),
            )
        }
        Text(
            text = action.label,
            color = if (action.active) colors.accent else colors.textSecondary,
            style = YuukaType.caption,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun PluginActionChip(
    icon: ImageVector,
    label: String,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalYuukaColors.current
    Row(
        modifier = modifier
            .graphicsLayer { alpha = if (enabled) 1f else 0.4f }
            .clip(YuukaShapes.control)
            .background(colors.accentSoft)
            .border(0.75.dp, colors.accent.copy(alpha = 0.28f), YuukaShapes.control)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = YuukaSpacing.sm, vertical = 10.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = colors.accent,
            modifier = Modifier.size(16.dp),
        )
        Spacer(Modifier.width(4.dp))
        Text(
            text = label,
            color = colors.accent,
            style = YuukaType.caption,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
