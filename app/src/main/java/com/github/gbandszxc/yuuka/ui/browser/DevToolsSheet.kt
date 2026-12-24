package com.github.gbandszxc.yuuka.ui.browser

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.gbandszxc.yuuka.R
import com.github.gbandszxc.yuuka.ui.AppRoute
import com.github.gbandszxc.yuuka.ui.BrowserWorkspaceActions
import com.github.gbandszxc.yuuka.ui.BrowserWorkspaceState
import com.github.gbandszxc.yuuka.ui.DevToolsPanel
import com.github.gbandszxc.yuuka.ui.components.GlassAnchoredSheet
import com.github.gbandszxc.yuuka.ui.components.GlassCircleButton
import com.github.gbandszxc.yuuka.ui.theme.LocalYuukaColors
import com.github.gbandszxc.yuuka.ui.theme.YuukaIcons
import com.github.gbandszxc.yuuka.ui.theme.YuukaShapes
import com.github.gbandszxc.yuuka.ui.theme.YuukaSpacing
import com.github.gbandszxc.yuuka.ui.theme.YuukaType

@Composable
fun DevToolsSheet(
    panel: DevToolsPanel?,
    onSelectPanel: (DevToolsPanel) -> Unit,
    progress: Animatable<Float, AnimationVector1D>,
    pickedElementJson: String?,
    onClearPickedElementJson: () -> Unit,
    onStartElementPickerFor: (DevToolsPanel) -> Unit,
    state: BrowserWorkspaceState,
    actions: BrowserWorkspaceActions,
    onDismiss: () -> Unit,
) {
    val colors = LocalYuukaColors.current
    val visible = panel != null
    val compact = state.isCompactWidth
    BackHandler(enabled = visible && state.isRouteInteractive, onBack = onDismiss)

    GlassAnchoredSheet(
        visible = visible,
        onDismiss = { if (state.isRouteInteractive) onDismiss() },
        origin = TransformOrigin(0.5f, 0.96f),
        alignment = Alignment.BottomCenter,
        modifier = Modifier.browserToolSheetBounds(compact).heightIn(
            min = if (compact) 360.dp else 400.dp,
            max = if (compact) 640.dp else 680.dp,
        ),
        progress = progress,
    ) {
        val selectedPanel = panel ?: return@GlassAnchoredSheet
        val isHome = state.activeTab?.isHome != false
        LaunchedEffect(state.activeTab?.id, isHome) {
            if (!isHome) actions.onEnsureDevToolsInjected()
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    horizontal = if (compact) 12.dp else YuukaSpacing.lg,
                    vertical = if (compact) 12.dp else YuukaSpacing.lg,
                ),
            verticalArrangement = Arrangement.spacedBy(if (compact) 10.dp else YuukaSpacing.md),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
            ) {
                DevToolsTabStrip(
                    selected = selectedPanel,
                    onSelect = onSelectPanel,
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

            if (isHome) {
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
                    DevToolsPanel.Ai -> DevToolsAiPanel(
                        aiConfigState = state.aiConfigState,
                        tabState = state.devToolsAiTabState,
                        tabId = state.activeTab.id,
                        pageHost = extractDisplayHost(state.activeTab.url),
                        pickedElementJson = pickedElementJson,
                        onClearPickedElementJson = onClearPickedElementJson,
                        onAttachElement = actions.onAttachAiElement,
                        onClearAttachedElement = actions.onClearAiAttachedElement,
                        onAttachImage = actions.onAttachAiImage,
                        onAttachScreenshot = actions.onAttachAiScreenshot,
                        onRemovePendingImage = actions.onRemoveAiPendingImage,
                        onStartElementPicker = { onStartElementPickerFor(DevToolsPanel.Ai) },
                        onSendMessage = actions.onSendAiMessage,
                        onCancelRun = actions.onCancelAiRun,
                        onRespondApproval = actions.onRespondAiJsApproval,
                        onSetApprovalMode = actions.onSetAiJsApprovalMode,
                        onSelectModel = actions.onSelectAiModel,
                        onFetchModels = actions.onFetchAiModels,
                        onNewSession = actions.onNewAiSession,
                        onSelectSession = actions.onSelectAiSession,
                        onDeleteSession = actions.onDeleteAiSession,
                        onOpenAiModels = { actions.onOpenRoute(AppRoute.AiModels) },
                        onOpenUrl = { url ->
                            onDismiss()
                            actions.onCreateTab(url, state.activeTab.isIncognito)
                        },
                        onShowToast = actions.onShowToast,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    DevToolsPanel.Console -> ConsoleTabContent(
                        logs = state.devToolsLogs,
                        activeTabId = state.activeTab.id,
                        onExecuteCommand = actions.onExecuteDevToolsConsole,
                        onClear = actions.onClearDevToolsLogs,
                        onShowToast = actions.onShowToast,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    DevToolsPanel.Elements -> ElementsTabContent(
                        pickedElementJson = pickedElementJson,
                        onClearPickedElementJson = onClearPickedElementJson,
                        onStartElementPicker = { onStartElementPickerFor(DevToolsPanel.Elements) },
                        onEvaluate = actions.onEvaluateJavascript,
                        onShowToast = actions.onShowToast,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    DevToolsPanel.Network -> NetworkTabContent(
                        entries = state.devToolsNetwork,
                        onClear = actions.onClearDevToolsNetwork,
                        onOpenInTab = { url ->
                            onDismiss()
                            actions.onCreateTab(url, state.activeTab.isIncognito)
                        },
                        onShowToast = actions.onShowToast,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    DevToolsPanel.Storage -> StorageTabContent(
                        webView = state.activeWebView,
                        pageUrl = state.activeTab.url,
                        onEvaluate = actions.onEvaluateJavascript,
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
    selected: DevToolsPanel,
    onSelect: (DevToolsPanel) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalYuukaColors.current
    BoxWithConstraints(
        modifier = modifier
            .clip(YuukaShapes.pill)
            .background(colors.surfaceSunken)
            .border(0.75.dp, colors.divider, YuukaShapes.pill)
            .padding(3.dp),
    ) {
        Row(
            modifier = Modifier
                .horizontalScroll(rememberScrollState())
                .widthIn(min = maxWidth)
                .selectableGroup(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            DevToolsPanel.entries.forEach { panel ->
                val isSelected = panel == selected
                Box(
                    modifier = Modifier
                        .defaultMinSize(minWidth = 34.dp)
                        .clip(YuukaShapes.pill)
                        .background(if (isSelected) colors.glassSelected else colors.surfaceSunken)
                        .selectable(selected = isSelected, role = Role.Tab) { onSelect(panel) }
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = stringResource(panel.labelRes),
                        color = if (isSelected) colors.accent else colors.textSecondary,
                        style = YuukaType.label.copy(fontSize = 12.5.sp),
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
        }
    }
}
