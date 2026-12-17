package com.github.gbandszxc.yuuka.ui.browser

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyHorizontalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.github.gbandszxc.yuuka.browser.BrowserTabState
import com.github.gbandszxc.yuuka.ui.BrowserWorkspaceActions
import com.github.gbandszxc.yuuka.ui.BrowserWorkspaceState
import com.github.gbandszxc.yuuka.ui.components.GlassButton
import com.github.gbandszxc.yuuka.ui.components.GlassButtonTone
import com.github.gbandszxc.yuuka.ui.components.GlassCapsule
import com.github.gbandszxc.yuuka.ui.components.GlassCircleButton
import com.github.gbandszxc.yuuka.ui.components.GlassSegmentedPill
import com.github.gbandszxc.yuuka.ui.components.ValueChip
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

private enum class TabFilterMode {
    Normal,
    Incognito,
}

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

    var filterMode by remember(visible) {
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
    val displayedTabs = if (filterMode == TabFilterMode.Incognito) incognitoTabs else normalTabs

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
                    .background(if (listMode) colors.scrim else colors.canvas.copy(alpha = 0.86f))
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
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .yuukaSystemBarCutoutInsets(),
            ) {
                val panel = if (listMode) {
                    Modifier.align(Alignment.BottomCenter).fillMaxWidth().fillMaxHeight(0.78f)
                        .clip(YuukaShapes.card).background(colors.canvas)
                } else Modifier.fillMaxSize()
                Column(modifier = panel) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = YuukaSpacing.lg, vertical = YuukaSpacing.md),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
                    ) {
                        GlassSegmentedPill(
                            options = TabFilterMode.entries,
                            selected = filterMode,
                            labelOf = { mode ->
                                when (mode) {
                                    TabFilterMode.Normal -> "普通 (${normalTabs.size})"
                                    TabFilterMode.Incognito -> "无痕 (${incognitoTabs.size})"
                                }
                            },
                            onSelect = { filterMode = it },
                            modifier = Modifier
                                .weight(1f)
                                .widthIn(max = 280.dp),
                        )

                        if (filterMode == TabFilterMode.Normal && state.canReopenClosedTab) {
                            GlassCapsule(
                                tint = colors.glassTint,
                                shadowElevation = 8.dp,
                                opticalSheen = true,
                            ) {
                                Row(
                                    modifier = Modifier
                                        .height(42.dp)
                                        .clickable(role = Role.Button) {
                                            actions.onReopenClosedTab()
                                            onDismiss()
                                        }
                                        .padding(horizontal = YuukaSpacing.md),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Icon(
                                        imageVector = YuukaIcons.Refresh,
                                        contentDescription = null,
                                        tint = colors.accent,
                                        modifier = Modifier.size(15.dp),
                                    )
                                    Text(
                                        text = "恢复关闭",
                                        color = colors.textPrimary,
                                        style = YuukaType.label,
                                    )
                                }
                            }
                        }

                        if (filterMode == TabFilterMode.Incognito && incognitoTabs.isNotEmpty()) {
                            GlassCapsule(
                                tint = colors.dangerSoft,
                                shadowElevation = 6.dp,
                                opticalSheen = false,
                            ) {
                                Row(
                                    modifier = Modifier
                                        .height(42.dp)
                                        .clickable(role = Role.Button) {
                                            actions.onCloseAllIncognito()
                                        }
                                        .padding(horizontal = YuukaSpacing.md),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Icon(
                                        imageVector = YuukaIcons.Trash,
                                        contentDescription = null,
                                        tint = colors.danger,
                                        modifier = Modifier.size(15.dp),
                                    )
                                    Text(
                                        text = "全部清除",
                                        color = colors.danger,
                                        style = YuukaType.label,
                                    )
                                }
                            }
                        }

                        GlassCircleButton(
                            icon = YuukaIcons.Close,
                            contentDescription = "关闭标签页切换器",
                            onClick = onDismiss,
                            size = 42.dp,
                        )
                    }

                    GlassSegmentedPill(
                        options = listOf(false, true),
                        selected = listMode,
                        labelOf = { if (it) "列表" else "卡片" },
                        onSelect = { mode -> actions.onUpdateSettings { it.copy(tabListMode = mode) } },
                        modifier = Modifier.align(Alignment.CenterHorizontally).width(168.dp),
                    )
                    if (displayedTabs.isEmpty()) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth(),
                            contentAlignment = Alignment.Center,
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(YuukaSpacing.md),
                            ) {
                                Icon(
                                    imageVector = if (filterMode == TabFilterMode.Incognito) {
                                        YuukaIcons.Incognito
                                    } else {
                                        YuukaIcons.Globe
                                    },
                                    contentDescription = null,
                                    tint = colors.textMuted,
                                    modifier = Modifier.size(44.dp),
                                )
                                Text(
                                    text = if (filterMode == TabFilterMode.Incognito) {
                                        "暂无无痕标签页"
                                    } else {
                                        "暂无标签页"
                                    },
                                    color = colors.textSecondary,
                                    style = YuukaType.title,
                                )
                                GlassButton(
                                    text = if (filterMode == TabFilterMode.Incognito) {
                                        "新建无痕标签"
                                    } else {
                                        "新建标签页"
                                    },
                                    onClick = {
                                        actions.onCreateTab(null, filterMode == TabFilterMode.Incognito)
                                        onDismiss()
                                    },
                                    tone = GlassButtonTone.Primary,
                                    leadingIcon = YuukaIcons.Plus,
                                )
                            }
                        }
                    } else {
                        val activeIndex = displayedTabs.indexOfFirst { it.id == state.activeTab?.id }.coerceAtLeast(0)
                        val cells: LazyGridScope.() -> Unit = {
                            items(displayedTabs, key = { it.id }) { tab ->
                                TabThumbnailCard(
                                    tab = tab,
                                    listMode = listMode,
                                    isActive = tab.id == state.activeTab?.id,
                                    onSelect = {
                                        actions.onSelectTab(tab.id)
                                        onDismiss()
                                    },
                                    onClose = { actions.onCloseTab(tab.id) },
                                )
                            }
                        }
                        val gridModifier = Modifier.weight(1f).fillMaxWidth()
                        val spacing = Arrangement.spacedBy(YuukaSpacing.md)
                        val padding = PaddingValues(YuukaSpacing.lg, YuukaSpacing.md, YuukaSpacing.lg, 90.dp)
                        androidx.compose.runtime.key(filterMode, listMode) {
                            val gridState = rememberLazyGridState(activeIndex)
                            if (listMode) {
                                LazyVerticalGrid(
                                    columns = GridCells.Fixed(1),
                                    state = gridState,
                                    modifier = gridModifier,
                                    contentPadding = padding,
                                    verticalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
                                    content = cells,
                                )
                            } else {
                                LazyHorizontalGrid(
                                    rows = GridCells.Adaptive(210.dp),
                                    state = gridState,
                                    modifier = gridModifier,
                                    contentPadding = padding,
                                    horizontalArrangement = spacing,
                                    verticalArrangement = spacing,
                                    content = cells,
                                )
                            }
                        }
                    }
                }

                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = YuukaSpacing.lg),
                ) {
                    GlassCircleButton(
                        icon = YuukaIcons.Plus,
                        contentDescription = "新建标签页",
                        onClick = {
                            actions.onCreateTab(null, filterMode == TabFilterMode.Incognito)
                            onDismiss()
                        },
                        size = 56.dp,
                        tint = if (filterMode == TabFilterMode.Incognito) {
                            Color(0xFF7C3AED)
                        } else {
                            colors.accent
                        },
                        iconTint = Color.White,
                        shadowElevation = 16.dp,
                    )
                }
            }
        }
    }
}

@Composable
private fun TabThumbnailCard(
    tab: BrowserTabState,
    listMode: Boolean,
    isActive: Boolean,
    onSelect: () -> Unit,
    onClose: () -> Unit,
) {
    val colors = LocalYuukaColors.current
    val host = remember(tab.url) { extractDisplayHost(tab.url) }
    val displayTitle = tab.title.ifBlank {
        when {
            tab.isHome -> "主页"
            host.isNotBlank() -> host
            else -> "新标签页"
        }
    }
    val activeAccent = if (tab.isIncognito) Color(0xFF8B5CF6) else colors.accent
    val cardShape = if (listMode) YuukaShapes.control else YuukaShapes.card
    var drag by remember(tab.id) { mutableStateOf(0f) }
    val offset by animateFloatAsState(drag, label = "tab-swipe")
    val layout = if (listMode) Modifier.fillMaxWidth() else {
        Modifier.aspectRatio(0.76f, matchHeightConstraintsFirst = true)
            .graphicsLayer {
                translationY = offset
                alpha = (1f + offset / size.height.coerceAtLeast(1f)).coerceIn(0.25f, 1f)
            }
            .pointerInput(tab.id) {
                detectVerticalDragGestures(
                    onDragCancel = { drag = 0f },
                    onDragEnd = {
                        if (-drag >= size.height * 0.3f) onClose()
                        drag = 0f
                    },
                ) { change, delta ->
                    change.consume()
                    drag = (drag + delta).coerceAtMost(0f)
                }
            }
    }

    Column(
        modifier = layout
            .yuukaLiquidGlass(
                shape = cardShape,
                tint = if (tab.isIncognito) colors.incognitoTint else colors.glassStrong,
                shadowElevation = if (isActive) 14.dp else 8.dp,
                opticalSheen = true,
            )
            .clip(cardShape)
            .border(
                width = if (isActive) 2.dp else 0.75.dp,
                color = if (isActive) activeAccent else colors.divider,
                shape = cardShape,
            )
            .clickable(role = Role.Button, onClick = onSelect),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = YuukaSpacing.md, end = YuukaSpacing.xs, top = 6.dp, bottom = 6.dp),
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
                    .size(if (listMode) 44.dp else 32.dp)
                    .clip(YuukaShapes.pill)
                    .clickable(role = Role.Button, onClick = onClose),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = YuukaIcons.Close,
                    contentDescription = "关闭标签页",
                    tint = colors.textSecondary,
                    modifier = Modifier.size(14.dp),
                )
            }
        }

        if (listMode) return@Column

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(start = 6.dp, end = 6.dp, bottom = 6.dp)
                .clip(YuukaShapes.thumb)
                .background(colors.surfaceSunken),
            contentAlignment = Alignment.Center,
        ) {
            val thumbBitmap = remember(tab.thumbnail) { tab.thumbnail?.asImageBitmap() }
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

            if (!tab.isHome && host.isNotBlank()) {
                ValueChip(
                    text = host,
                    tint = colors.glassStrong,
                    textColor = colors.textSecondary,
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(6.dp)
                        .widthIn(max = 140.dp),
                )
            }
        }
    }
}
