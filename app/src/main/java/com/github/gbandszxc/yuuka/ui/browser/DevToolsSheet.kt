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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.github.gbandszxc.yuuka.R
import com.github.gbandszxc.yuuka.plugin.PluginIds
import com.github.gbandszxc.yuuka.ui.BrowserWorkspaceActions
import com.github.gbandszxc.yuuka.ui.BrowserWorkspaceState
import com.github.gbandszxc.yuuka.ui.DevToolsPanel
import com.github.gbandszxc.yuuka.ui.components.GlassAnchoredSheet
import com.github.gbandszxc.yuuka.ui.components.GlassCircleButton
import com.github.gbandszxc.yuuka.ui.components.ValueChip
import com.github.gbandszxc.yuuka.ui.theme.LocalYuukaColors
import com.github.gbandszxc.yuuka.ui.theme.YuukaIcons
import com.github.gbandszxc.yuuka.ui.theme.YuukaShapes
import com.github.gbandszxc.yuuka.ui.theme.YuukaSpacing
import com.github.gbandszxc.yuuka.ui.theme.YuukaType
import com.github.gbandszxc.yuuka.ui.theme.yuukaBottomSystemInsets

@Composable
fun DevToolsSheet(
    visible: Boolean,
    progress: Animatable<Float, AnimationVector1D>,
    initialPanel: DevToolsPanel,
    pickedElementJson: String?,
    onClearPickedElementJson: () -> Unit,
    onStartElementPicker: () -> Unit,
    state: BrowserWorkspaceState,
    actions: BrowserWorkspaceActions,
    onDismiss: () -> Unit,
) {
    val colors = LocalYuukaColors.current
    val devToolsEnabled = state.pluginStates[PluginIds.DEVTOOLS]?.enabled == true
    val mediaEnabled = state.pluginStates[PluginIds.MEDIA_SNIFFER]?.enabled == true
    val visiblePanels = remember(devToolsEnabled, mediaEnabled) {
        DevToolsPanel.visiblePanels(devToolsEnabled, mediaEnabled)
    }
    if (visiblePanels.isEmpty()) return

    var selectedPanel by remember(visible, initialPanel, visiblePanels) {
        mutableStateOf(if (initialPanel in visiblePanels) initialPanel else visiblePanels.first())
    }
    val audioPlayer = rememberDevToolsAudioPlayer()
    val isHome = state.activeTab?.isHome != false

    LaunchedEffect(visible, selectedPanel) {
        if (!visible || selectedPanel != DevToolsPanel.Media) {
            audioPlayer.stop()
        }
    }

    LaunchedEffect(visible, state.activeTab?.id, devToolsEnabled, mediaEnabled) {
        if (visible && !isHome) {
            if (devToolsEnabled) actions.onEnsureDevToolsInjected()
            if (mediaEnabled) actions.onRescanMedia()
        }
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
            .heightIn(min = 360.dp, max = 640.dp)
    } else {
        Modifier
            .widthIn(max = 760.dp)
            .fillMaxWidth()
            .yuukaBottomSystemInsets()
            .imePadding()
            .padding(horizontal = YuukaSpacing.xl, vertical = YuukaSpacing.md)
            .heightIn(min = 400.dp, max = 680.dp)
    }

    GlassAnchoredSheet(
        visible = visible,
        onDismiss = onDismiss,
        origin = TransformOrigin(0.5f, 0.96f),
        alignment = Alignment.BottomCenter,
        modifier = sheetModifier,
        progress = progress,
    ) {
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
                if (visiblePanels.size == 1 && visiblePanels.first() == DevToolsPanel.Media) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
                    ) {
                        Icon(YuukaIcons.Video, null, tint = colors.accent, modifier = Modifier.size(20.dp))
                        Text(
                            text = stringResource(R.string.menu_media_sniffer),
                            color = colors.textPrimary,
                            style = YuukaType.title,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        ValueChip(
                            text = state.sniffedMedia.size.toString(),
                            tint = colors.accentSoft,
                            textColor = colors.accent,
                        )
                    }
                } else {
                    DevToolsTabStrip(
                        panels = visiblePanels,
                        selected = selectedPanel,
                        mediaCount = state.sniffedMedia.size,
                        onSelect = { selectedPanel = it },
                        modifier = Modifier.weight(1f),
                    )
                }
                GlassCircleButton(
                    icon = YuukaIcons.Close,
                    contentDescription = stringResource(R.string.devtools_close),
                    onClick = onDismiss,
                    size = 40.dp,
                )
            }

            HorizontalDivider(color = colors.divider, thickness = 0.75.dp)

            if (isHome && selectedPanel != DevToolsPanel.Media) {
                Box(
                    modifier = Modifier.fillMaxWidth().height(200.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = stringResource(R.string.devtools_home_unavailable),
                        color = colors.textMuted,
                        style = YuukaType.bodyMedium,
                    )
                }
            } else {
                when (selectedPanel) {
                    DevToolsPanel.Console -> ConsoleTabContent(
                        logs = state.devToolsLogs,
                        activeTabId = state.activeTab?.id,
                        onExecuteCommand = actions.onExecuteDevToolsConsole,
                        onClear = actions.onClearDevToolsLogs,
                        onShowToast = actions.onShowToast,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    DevToolsPanel.Elements -> ElementsTabContent(
                        pickedElementJson = pickedElementJson,
                        onClearPickedElementJson = onClearPickedElementJson,
                        onStartElementPicker = onStartElementPicker,
                        onEvaluate = actions.onEvaluateJavascript,
                        onShowToast = actions.onShowToast,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    DevToolsPanel.Network -> NetworkTabContent(
                        entries = state.devToolsNetwork,
                        onClear = actions.onClearDevToolsNetwork,
                        onOpenInTab = { url ->
                            onDismiss()
                            actions.onCreateTab(url, state.activeTab?.isIncognito == true)
                        },
                        onShowToast = actions.onShowToast,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    DevToolsPanel.Storage -> StorageTabContent(
                        webView = state.activeWebView,
                        pageUrl = state.activeTab?.url.orEmpty(),
                        onEvaluate = actions.onEvaluateJavascript,
                        onShowToast = actions.onShowToast,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    DevToolsPanel.Media -> SniffedMediaTabContent(
                        items = state.sniffedMedia,
                        webView = state.activeWebView,
                        audioPlayer = audioPlayer,
                        onRescan = actions.onRescanMedia,
                        onClear = actions.onClearSniffedMedia,
                        onOpenInTab = { url ->
                            onDismiss()
                            actions.onCreateTab(url, state.activeTab?.isIncognito == true)
                        },
                        onDownload = actions.onDownloadMedia,
                        onShowToast = actions.onShowToast,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                }
            }
        }
    }
}

@Composable
private fun DevToolsTabStrip(
    panels: List<DevToolsPanel>,
    selected: DevToolsPanel,
    mediaCount: Int,
    onSelect: (DevToolsPanel) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalYuukaColors.current
    Row(
        modifier = modifier
            .clip(YuukaShapes.pill)
            .background(colors.surfaceSunken)
            .border(0.75.dp, colors.divider, YuukaShapes.pill)
            .horizontalScroll(rememberScrollState())
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        panels.forEach { panel ->
            val isSelected = panel == selected
            val label = if (panel == DevToolsPanel.Media) {
                stringResource(R.string.devtools_tab_media_count, mediaCount)
            } else {
                stringResource(panel.labelRes)
            }
            Box(
                modifier = Modifier
                    .clip(YuukaShapes.pill)
                    .background(if (isSelected) colors.glassSelected else colors.surfaceSunken)
                    .clickable(role = Role.Tab) { onSelect(panel) }
                    .padding(horizontal = 12.dp, vertical = 7.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = label,
                    color = if (isSelected) colors.accent else colors.textSecondary,
                    style = YuukaType.label,
                    maxLines = 1,
                )
            }
        }
    }
}
