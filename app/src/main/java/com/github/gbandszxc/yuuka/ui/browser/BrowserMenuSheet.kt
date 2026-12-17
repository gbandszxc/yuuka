package com.github.gbandszxc.yuuka.ui.browser

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.github.gbandszxc.yuuka.plugin.PluginIds
import com.github.gbandszxc.yuuka.ui.AppRoute
import com.github.gbandszxc.yuuka.ui.BrowserWorkspaceActions
import com.github.gbandszxc.yuuka.ui.BrowserWorkspaceState
import com.github.gbandszxc.yuuka.ui.components.GlassAnchoredSheet
import com.github.gbandszxc.yuuka.ui.components.GlassCard
import com.github.gbandszxc.yuuka.ui.components.ValueChip
import com.github.gbandszxc.yuuka.ui.theme.LocalYuukaColors
import com.github.gbandszxc.yuuka.ui.theme.YuukaIcons
import com.github.gbandszxc.yuuka.ui.theme.YuukaShapes
import com.github.gbandszxc.yuuka.ui.theme.YuukaSpacing
import com.github.gbandszxc.yuuka.ui.theme.YuukaType

private data class MenuGridAction(
    val label: String,
    val icon: ImageVector,
    val active: Boolean = false,
    val enabled: Boolean = true,
    val onClick: () -> Unit,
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
) {
    val colors = LocalYuukaColors.current
    val tab = state.activeTab
    val isHome = tab?.isHome != false
    val isIncognito = tab?.isIncognito == true
    val isDesktopUa = tab?.isDesktopUa == true
    val isLoading = tab?.isLoading == true
    val blockedCount = tab?.blockedAdsCount ?: 0

    BackHandler(enabled = visible) {
        onDismiss()
    }

    val origin = if (state.isCompactWidth) {
        TransformOrigin(0.92f, 0.96f)
    } else {
        TransformOrigin(0.92f, 0.04f)
    }

    val sheetModifier = if (state.isCompactWidth) {
        Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .displayCutoutPadding()
            .padding(horizontal = YuukaSpacing.md, vertical = YuukaSpacing.sm)
            .heightIn(max = 620.dp)
    } else {
        Modifier
            .widthIn(max = 400.dp)
            .fillMaxWidth()
            .statusBarsPadding()
            .displayCutoutPadding()
            .padding(top = 74.dp, end = YuukaSpacing.lg, bottom = YuukaSpacing.lg)
            .heightIn(max = 660.dp)
    }

    val quickActions = listOf(
        MenuGridAction(
            label = "新标签页",
            icon = YuukaIcons.Plus,
            onClick = {
                actions.onCreateTab(null, false)
                onDismiss()
            },
        ),
        MenuGridAction(
            label = "无痕模式",
            icon = YuukaIcons.Incognito,
            active = isIncognito,
            onClick = {
                actions.onCreateTab(null, true)
                onDismiss()
            },
        ),
        MenuGridAction(
            label = "桌面版",
            icon = YuukaIcons.Desktop,
            active = isDesktopUa,
            onClick = {
                actions.onToggleDesktopUa()
                onDismiss()
            },
        ),
        MenuGridAction(
            label = if (state.isCurrentPageBookmarked) "已收藏" else "收藏",
            icon = if (state.isCurrentPageBookmarked) YuukaIcons.BookmarkFilled else YuukaIcons.Bookmark,
            active = state.isCurrentPageBookmarked,
            enabled = !isHome,
            onClick = {
                actions.onToggleBookmark()
                onDismiss()
            },
        ),
        MenuGridAction(
            label = "页内查找",
            icon = YuukaIcons.Search,
            enabled = !isHome,
            onClick = {
                onDismiss()
                onOpenFindInPage()
            },
        ),
        MenuGridAction(
            label = if (isLoading) "停止" else "刷新",
            icon = if (isLoading) YuukaIcons.Close else YuukaIcons.Refresh,
            enabled = !isHome,
            onClick = {
                if (isLoading) actions.onStopLoading() else actions.onReload()
                onDismiss()
            },
        ),
        MenuGridAction(
            label = "主页",
            icon = YuukaIcons.Home,
            enabled = !isHome,
            onClick = {
                actions.onGoHome()
                onDismiss()
            },
        ),
        MenuGridAction(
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
    )

    val readerEnabled = state.pluginStates[PluginIds.READER]?.enabled == true
    val devToolsEnabled = state.pluginStates[PluginIds.DEVTOOLS]?.enabled == true
    val mediaSnifferEnabled = state.pluginStates[PluginIds.MEDIA_SNIFFER]?.enabled == true
    val hasActivePlugins = readerEnabled || devToolsEnabled || mediaSnifferEnabled

    val managementRoutes = listOf(
        Triple("书签", YuukaIcons.Bookmark, AppRoute.Bookmarks()),
        Triple("历史记录", YuukaIcons.History, AppRoute.History),
        Triple("下载管理", YuukaIcons.Download, AppRoute.Downloads),
        Triple("油猴脚本", YuukaIcons.Script, AppRoute.Userscripts),
        Triple("插件中心", YuukaIcons.Plugin, AppRoute.Plugins),
        Triple("设置", YuukaIcons.Settings, AppRoute.Settings),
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
            if (blockedCount > 0 || isIncognito || isDesktopUa) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.xs),
                    verticalAlignment = Alignment.CenterVertically,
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

            Column(verticalArrangement = Arrangement.spacedBy(YuukaSpacing.sm)) {
                quickActions.chunked(4).forEach { rowActions ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
                    ) {
                        rowActions.forEach { action ->
                            QuickActionTile(
                                action = action,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }

            if (state.menuCommands.isNotEmpty()) {
                HorizontalDivider(color = colors.divider, thickness = 0.75.dp)

                Column(verticalArrangement = Arrangement.spacedBy(YuukaSpacing.sm)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(YuukaShapes.control)
                            .clickable {
                                onDismiss()
                                actions.onOpenRoute(AppRoute.Userscripts)
                            }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = YuukaIcons.Script,
                            contentDescription = null,
                            tint = colors.accent,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(YuukaSpacing.sm))
                        Text(
                            text = "脚本菜单",
                            color = colors.textPrimary,
                            style = YuukaType.bodyMedium,
                            modifier = Modifier.weight(1f),
                        )
                        ValueChip(text = "${state.menuCommands.size}")
                    }

                    GlassCard(
                        backgroundColor = colors.surfaceElevated,
                        shape = YuukaShapes.control,
                        contentPadding = PaddingValues(vertical = YuukaSpacing.xs),
                    ) {
                        state.menuCommands.forEachIndexed { idx, cmd ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        actions.onInvokeMenuCommand(cmd.commandId)
                                        onDismiss()
                                    }
                                    .padding(horizontal = YuukaSpacing.md, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
                            ) {
                                ValueChip(
                                    text = cmd.scriptName,
                                    tint = colors.accentSoft,
                                    textColor = colors.accent,
                                    modifier = Modifier.widthIn(max = 120.dp),
                                )
                                Text(
                                    text = cmd.caption,
                                    color = colors.textPrimary,
                                    style = YuukaType.label,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                Icon(
                                    imageVector = YuukaIcons.ChevronRight,
                                    contentDescription = null,
                                    tint = colors.textMuted,
                                    modifier = Modifier.size(15.dp),
                                )
                            }
                            if (idx < state.menuCommands.lastIndex) {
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
                HorizontalDivider(color = colors.divider, thickness = 0.75.dp)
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
                            label = "媒体嗅探 (${state.sniffedMedia.size})",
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

            HorizontalDivider(color = colors.divider, thickness = 0.75.dp)

            Column(verticalArrangement = Arrangement.spacedBy(YuukaSpacing.sm)) {
                managementRoutes.chunked(3).forEach { rowRoutes ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
                    ) {
                        rowRoutes.forEach { (label, icon, route) ->
                            GlassCard(
                                modifier = Modifier.weight(1f),
                                shape = YuukaShapes.control,
                                backgroundColor = colors.surfaceElevated,
                                onClick = {
                                    onDismiss()
                                    actions.onOpenRoute(route)
                                },
                                contentPadding = PaddingValues(vertical = 12.dp, horizontal = 8.dp),
                            ) {
                                Column(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Icon(
                                        imageVector = icon,
                                        contentDescription = null,
                                        tint = colors.textPrimary,
                                        modifier = Modifier.size(19.dp),
                                    )
                                    val displayLabel = if (route is AppRoute.Userscripts && state.enabledUserscripts.isNotEmpty()) {
                                        "$label (${state.enabledUserscripts.size})"
                                    } else {
                                        label
                                    }
                                    Text(
                                        text = displayLabel,
                                        color = colors.textPrimary,
                                        style = YuukaType.caption,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun QuickActionTile(
    action: MenuGridAction,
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
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(YuukaShapes.control)
                .background(if (action.active) colors.accentSoft else colors.surfaceElevated)
                .border(
                    width = if (action.active) 1.dp else 0.75.dp,
                    color = if (action.active) colors.accent else colors.divider,
                    shape = YuukaShapes.control,
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = action.icon,
                contentDescription = action.label,
                tint = if (action.active) colors.accent else colors.textPrimary,
                modifier = Modifier.size(20.dp),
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
