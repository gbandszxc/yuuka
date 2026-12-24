package com.github.gbandszxc.yuuka.ui.browser

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.github.gbandszxc.yuuka.R
import com.github.gbandszxc.yuuka.ai.AgentImageAttachment
import com.github.gbandszxc.yuuka.ai.AgentMessage
import com.github.gbandszxc.yuuka.ai.AiProviderProfile
import com.github.gbandszxc.yuuka.ai.AiUsage
import com.github.gbandszxc.yuuka.ai.DevToolsChatSessionState
import com.github.gbandszxc.yuuka.ai.DevToolsTabAiState
import com.github.gbandszxc.yuuka.ai.JsApprovalDecision
import com.github.gbandszxc.yuuka.ai.JsApprovalMode
import com.github.gbandszxc.yuuka.ai.PendingJsApproval
import com.github.gbandszxc.yuuka.ai.approvalMode
import com.github.gbandszxc.yuuka.ai.hasOtherSavedSessions
import com.github.gbandszxc.yuuka.ai.historySessions
import com.github.gbandszxc.yuuka.ai.pendingApproval
import com.github.gbandszxc.yuuka.ai.resolvedSupportsVision
import com.github.gbandszxc.yuuka.data.repository.AiConfigState
import com.github.gbandszxc.yuuka.ui.components.GlassButton
import com.github.gbandszxc.yuuka.ui.components.GlassButtonTone
import com.github.gbandszxc.yuuka.ui.components.ValueChip
import com.github.gbandszxc.yuuka.ui.theme.LocalYuukaColors
import com.github.gbandszxc.yuuka.ui.theme.YuukaIcons
import com.github.gbandszxc.yuuka.ui.theme.YuukaShapes
import com.github.gbandszxc.yuuka.ui.theme.YuukaSpacing
import com.github.gbandszxc.yuuka.ui.theme.YuukaType

@Composable
internal fun DevToolsAiPanel(
    aiConfigState: AiConfigState,
    tabState: DevToolsTabAiState?,
    tabId: String,
    pageHost: String,
    pickedElementJson: String?,
    onClearPickedElementJson: () -> Unit,
    onAttachElement: (label: String, selector: String) -> Unit,
    onClearAttachedElement: () -> Unit,
    onAttachImage: (Bitmap) -> Unit,
    onAttachScreenshot: () -> Unit,
    onRemovePendingImage: (String) -> Unit,
    onStartElementPicker: () -> Unit,
    onSendMessage: (String) -> Unit,
    onCancelRun: () -> Unit,
    onRespondApproval: (toolCallId: String, decision: JsApprovalDecision) -> Unit,
    onSetApprovalMode: (JsApprovalMode) -> Unit,
    onSelectModel: (profileId: String, model: String) -> Unit,
    onFetchModels: suspend (AiProviderProfile) -> Result<List<String>>,
    onNewSession: () -> Unit,
    onSelectSession: (String) -> Unit,
    onDeleteSession: (String) -> Unit,
    onOpenAiModels: () -> Unit,
    onOpenUrl: (String) -> Unit,
    onShowToast: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val colors = LocalYuukaColors.current
    val focusManager = LocalFocusManager.current
    val session = tabState?.activeSession
    val activeSessionId = session?.sessionId ?: "empty"
    val historySessions = tabState?.historySessions.orEmpty()
    val hasOtherSavedSessions = tabState?.hasOtherSavedSessions == true

    var draft by rememberSaveable(tabId, activeSessionId) { mutableStateOf("") }
    var modelPickerOpen by remember { mutableStateOf(false) }
    var historyDialogOpen by remember { mutableStateOf(false) }
    var attachMenuOpen by remember { mutableStateOf(false) }
    var previewImage by remember { mutableStateOf<AgentImageAttachment?>(null) }
    val modelCache = remember { mutableStateMapOf<String, List<String>>() }
    val expandedReasoning = remember(tabId, activeSessionId) { mutableStateMapOf<String, Boolean>() }
    val expandedTools = remember(tabId, activeSessionId) { mutableStateMapOf<String, Boolean>() }
    val listState = rememberLazyListState()
    val openImagePicker = rememberImagePicker(allowUrl = false, maxEdge = 1280, onPicked = onAttachImage)

    LaunchedEffect(pickedElementJson) {
        val raw = pickedElementJson ?: return@LaunchedEffect
        if (raw.isNotBlank()) {
            parsePickedElementRef(raw)?.let { (label, selector) ->
                onAttachElement(label, selector)
            }
        }
        onClearPickedElementJson()
    }

    val activeProfile = aiConfigState.activeProfile
    val visionSupported = activeProfile?.resolvedSupportsVision() == true
    val messages = session?.messages.orEmpty()
    val visibleMessages = remember(messages) { messages.filter(AgentMessage::shouldRender) }
    val running = session?.running == true
    val approvalMode = session?.approvalMode ?: JsApprovalMode.Ask
    val pendingApproval = session?.pendingApproval
    val attachedElementLabel = session?.attachedElementLabel?.takeIf { it.isNotBlank() }
    val pendingImages = session?.pendingImages.orEmpty()
    val totalUsage = session?.totalUsage ?: AiUsage()
    val userMessageCount = remember(visibleMessages) { visibleMessages.count { it is AgentMessage.User } }

    val lastMsg = visibleMessages.lastOrNull()
    val lastContentLen = when (lastMsg) {
        is AgentMessage.Assistant -> lastMsg.text.length + lastMsg.reasoning.length + (lastMsg.error?.length ?: 0)
        is AgentMessage.Tool -> lastMsg.output.length + lastMsg.images.size
        is AgentMessage.User -> lastMsg.text.length + lastMsg.images.size
        null -> 0
    }
    val nearBottom by remember {
        derivedStateOf {
            val info = listState.layoutInfo
            val lastVisible = info.visibleItemsInfo.lastOrNull()?.index ?: 0
            info.totalItemsCount == 0 || lastVisible >= info.totalItemsCount - 2
        }
    }

    LaunchedEffect(tabId, activeSessionId, userMessageCount) {
        if (visibleMessages.isEmpty()) return@LaunchedEffect
        listState.scrollToItem(visibleMessages.size)
    }

    LaunchedEffect(tabId, activeSessionId, visibleMessages.size, lastContentLen, pendingApproval != null) {
        if (visibleMessages.isEmpty() || !nearBottom) return@LaunchedEffect
        val anchorIndex = visibleMessages.size
        val isStreamingTail = lastMsg is AgentMessage.Assistant && lastMsg.isStreaming
        if (isStreamingTail) {
            listState.scrollToItem(anchorIndex)
        } else {
            listState.animateScrollToItem(anchorIndex)
        }
    }

    fun copyText(text: String) {
        copyToClipboard(context, text)
        onShowToast(context.getString(R.string.devtools_ai_copied))
    }

    fun submitDraft() {
        val trimmed = draft.trim()
        if ((trimmed.isEmpty() && pendingImages.isEmpty()) || running) return
        draft = ""
        onSendMessage(trimmed)
    }

    if (modelPickerOpen && activeProfile != null) {
        AiModelSwitcherDialog(
            profiles = aiConfigState.profiles,
            activeProfile = activeProfile,
            modelCache = modelCache,
            onFetchModels = onFetchModels,
            onSelectModel = { profileId, model ->
                modelPickerOpen = false
                onSelectModel(profileId, model)
            },
            onDismiss = { modelPickerOpen = false },
        )
    }

    if (historyDialogOpen) {
        AiSessionHistoryDialog(
            sessions = historySessions.map {
                AiSessionHistoryItem(
                    sessionId = it.sessionId,
                    title = it.displayTitle,
                    turnCount = it.turnCount,
                    updatedAt = it.updatedAt,
                )
            },
            activeSessionId = activeSessionId,
            onSelect = { sid ->
                historyDialogOpen = false
                onSelectSession(sid)
            },
            onDelete = onDeleteSession,
            onDismiss = { historyDialogOpen = false },
        )
    }

    if (attachMenuOpen) {
        AiImageAttachDialog(
            onPickFromLibrary = openImagePicker,
            onCapturePage = onAttachScreenshot,
            onDismiss = { attachMenuOpen = false },
        )
    }

    previewImage?.let { img ->
        AiImageLightboxDialog(
            attachment = img,
            onDismiss = { previewImage = null },
        )
    }

    Column(
        modifier = modifier.fillMaxWidth().heightIn(min = 240.dp),
        verticalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
    ) {
        AiHeaderStrip(
            activeProfile = activeProfile,
            visionSupported = visionSupported,
            totalUsage = totalUsage,
            approvalMode = approvalMode,
            historySessions = historySessions,
            activeSessionId = activeSessionId,
            hasOtherSavedSessions = hasOtherSavedSessions,
            canNewChat = messages.isNotEmpty() || running || pendingImages.isNotEmpty(),
            onModelClick = {
                if (activeProfile != null) {
                    modelPickerOpen = true
                } else {
                    focusManager.clearFocus()
                    onOpenAiModels()
                }
            },
            onToggleApprovalMode = {
                val next = if (approvalMode == JsApprovalMode.Ask) {
                    JsApprovalMode.AutoAllowSession
                } else {
                    JsApprovalMode.Ask
                }
                onSetApprovalMode(next)
            },
            onOpenHistory = { historyDialogOpen = true },
            onNewChat = onNewSession,
            onOpenSettings = {
                focusManager.clearFocus()
                onOpenAiModels()
            },
        )

        if (activeProfile == null) {
            Box(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentAlignment = Alignment.Center,
            ) {
                AiUnconfiguredChatCard(
                    message = stringResource(R.string.devtools_ai_unconfigured),
                    onOpenSettings = {
                        focusManager.clearFocus()
                        onOpenAiModels()
                    },
                )
            }
        } else if (visibleMessages.isEmpty()) {
            Box(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentAlignment = Alignment.Center,
            ) {
                AiQuickActionsGrid(
                    pageHost = pageHost,
                    hasAttachedElement = attachedElementLabel != null,
                    onSendPrompt = onSendMessage,
                )
            }
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(top = 6.dp, bottom = 10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(visibleMessages, key = { it.itemKey() }) { message ->
                    when (message) {
                        is AgentMessage.User -> AiUserBubble(
                            message = message,
                            onOpenImage = { previewImage = it },
                        )
                        is AgentMessage.Assistant -> AiAssistantCard(
                            message = message,
                            reasoningExpanded = expandedReasoning[message.id] == true,
                            onToggleReasoning = {
                                expandedReasoning[message.id] = !(expandedReasoning[message.id] ?: false)
                            },
                            onCopy = ::copyText,
                            onOpenUrl = onOpenUrl,
                        )
                        is AgentMessage.Tool -> AiToolCard(
                            message = message,
                            expanded = expandedTools[message.id] == true,
                            onToggle = {
                                expandedTools[message.id] = !(expandedTools[message.id] ?: false)
                            },
                            onCopy = ::copyText,
                            onOpenImage = { previewImage = it },
                        )
                    }
                }
                item(key = "bottom_anchor") {
                    androidx.compose.foundation.layout.Spacer(Modifier.height(1.dp))
                }
            }
        }

        if (pendingApproval != null) {
            AiApprovalCard(
                approval = pendingApproval,
                onDecision = { decision -> onRespondApproval(pendingApproval.toolCallId, decision) },
            )
        }

        if (activeProfile != null) {
            AiComposerBar(
                draft = draft,
                onDraftChange = { draft = it },
                running = running,
                attachedElementLabel = attachedElementLabel,
                onClearAttachedElement = onClearAttachedElement,
                onStartElementPicker = onStartElementPicker,
                visionSupported = visionSupported,
                pendingImages = pendingImages,
                onAttachImageClick = { attachMenuOpen = true },
                onRemovePendingImage = onRemovePendingImage,
                placeholder = stringResource(R.string.devtools_ai_input_placeholder),
                onSend = ::submitDraft,
                onCancelRun = onCancelRun,
            )
        }
    }
}

@Composable
private fun AiHeaderStrip(
    activeProfile: AiProviderProfile?,
    visionSupported: Boolean,
    totalUsage: AiUsage,
    approvalMode: JsApprovalMode,
    historySessions: List<DevToolsChatSessionState>,
    activeSessionId: String,
    hasOtherSavedSessions: Boolean,
    canNewChat: Boolean,
    onModelClick: () -> Unit,
    onToggleApprovalMode: () -> Unit,
    onOpenHistory: () -> Unit,
    onNewChat: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val colors = LocalYuukaColors.current
    val totalPromptTokens = totalUsage.inputTokens + totalUsage.cacheReadTokens
    val isAutoAllow = approvalMode == JsApprovalMode.AutoAllowSession

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                val modelLabel = activeProfile?.let { it.model.ifBlank { it.name } }
                    ?: stringResource(R.string.devtools_ai_switch_model)
                Row(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .height(34.dp)
                        .clip(YuukaShapes.pill)
                        .background(colors.accentSoft)
                        .border(0.75.dp, colors.accent.copy(alpha = 0.28f), YuukaShapes.pill)
                        .clickable(
                            onClickLabel = stringResource(R.string.devtools_ai_switch_model),
                            role = Role.Button,
                            onClick = onModelClick,
                        )
                        .padding(horizontal = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(
                        imageVector = if (visionSupported) YuukaIcons.Eye else YuukaIcons.Ai,
                        contentDescription = null,
                        tint = colors.accent,
                        modifier = Modifier.size(13.dp),
                    )
                    Text(
                        text = modelLabel,
                        color = colors.accent,
                        style = YuukaType.caption,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (activeProfile != null) {
                        Icon(
                            imageVector = YuukaIcons.ChevronDown,
                            contentDescription = null,
                            tint = colors.accent,
                            modifier = Modifier.size(12.dp),
                        )
                    }
                }

                val approvalLabel = stringResource(
                    if (isAutoAllow) R.string.devtools_ai_js_mode_auto else R.string.devtools_ai_js_mode_ask,
                )
                Row(
                    modifier = Modifier
                        .height(34.dp)
                        .clip(YuukaShapes.pill)
                        .background(if (isAutoAllow) colors.warning.copy(alpha = 0.16f) else colors.surface)
                        .border(
                            0.75.dp,
                            if (isAutoAllow) colors.warning.copy(alpha = 0.45f) else colors.divider,
                            YuukaShapes.pill,
                        )
                        .clickable(role = Role.Button, onClick = onToggleApprovalMode)
                        .padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(
                        imageVector = YuukaIcons.Shield,
                        contentDescription = null,
                        tint = if (isAutoAllow) colors.warning else colors.textSecondary,
                        modifier = Modifier.size(12.dp),
                    )
                    Text(
                        text = approvalLabel,
                        color = if (isAutoAllow) colors.warning else colors.textSecondary,
                        style = YuukaType.caption,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }

            Row(
                modifier = Modifier
                    .height(34.dp)
                    .clip(YuukaShapes.pill)
                    .background(colors.surface)
                    .border(0.75.dp, colors.divider, YuukaShapes.pill),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AiCapsuleActionIcon(
                    icon = YuukaIcons.History,
                    contentDescription = stringResource(R.string.devtools_ai_history),
                    enabled = historySessions.isNotEmpty(),
                    showBadgeDot = hasOtherSavedSessions,
                    onClick = onOpenHistory,
                )
                Box(
                    modifier = Modifier
                        .width(0.5.dp)
                        .fillMaxHeight(0.52f)
                        .background(colors.divider.copy(alpha = 0.6f)),
                )
                AiCapsuleActionIcon(
                    icon = YuukaIcons.Plus,
                    contentDescription = stringResource(R.string.devtools_ai_new_chat),
                    enabled = canNewChat,
                    onClick = onNewChat,
                )
                Box(
                    modifier = Modifier
                        .width(0.5.dp)
                        .fillMaxHeight(0.52f)
                        .background(colors.divider.copy(alpha = 0.6f)),
                )
                AiCapsuleActionIcon(
                    icon = YuukaIcons.Settings,
                    contentDescription = stringResource(R.string.devtools_ai_open_settings),
                    enabled = true,
                    onClick = onOpenSettings,
                )
            }
        }

        if (totalPromptTokens > 0) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                val formatted = formatTokenCount(totalPromptTokens)
                if (totalUsage.cacheReadTokens > 0) {
                    val pct = ((totalUsage.cacheReadTokens * 100L) / totalPromptTokens).toInt().coerceIn(0, 100)
                    ValueChip(
                        text = stringResource(R.string.devtools_ai_cache_hit, formatted, pct),
                        tint = colors.success.copy(alpha = 0.14f),
                        textColor = colors.success,
                    )
                } else {
                    ValueChip(
                        text = formatted,
                        tint = colors.surfaceSunken,
                        textColor = colors.textMuted,
                    )
                }

                if (historySessions.size > 1) {
                    val idx = historySessions.indexOfFirst { it.sessionId == activeSessionId }
                    val badgeText = if (idx >= 0) "${idx + 1}/${historySessions.size}" else "${historySessions.size}"
                    ValueChip(
                        text = badgeText,
                        tint = colors.surfaceSunken,
                        textColor = colors.textSecondary,
                        modifier = Modifier
                            .clip(YuukaShapes.pill)
                            .clickable(role = Role.Button, onClick = onOpenHistory),
                    )
                }
            }
        }

        HorizontalDivider(
            color = colors.divider.copy(alpha = 0.55f),
            thickness = 0.5.dp,
        )
    }
}

@Composable
private fun AiQuickActionsGrid(
    pageHost: String,
    hasAttachedElement: Boolean,
    onSendPrompt: (String) -> Unit,
) {
    val colors = LocalYuukaColors.current
    val errorsLabel = stringResource(R.string.devtools_ai_quick_errors)
    val errorsPrompt = stringResource(R.string.devtools_ai_quick_errors_prompt)
    val networkLabel = stringResource(R.string.devtools_ai_quick_network)
    val networkPrompt = stringResource(R.string.devtools_ai_quick_network_prompt)
    val layoutLabel = stringResource(R.string.devtools_ai_quick_layout)
    val layoutPrompt = stringResource(R.string.devtools_ai_quick_layout_prompt)
    val elementLabel = stringResource(R.string.devtools_ai_quick_element)
    val elementPrompt = stringResource(R.string.devtools_ai_quick_element_prompt)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .widthIn(max = 420.dp)
            .padding(vertical = YuukaSpacing.sm),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(YuukaSpacing.md),
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(YuukaSpacing.xs),
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(colors.accentSoft),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = YuukaIcons.Ai,
                    contentDescription = null,
                    tint = colors.accent,
                    modifier = Modifier.size(19.dp),
                )
            }
            if (pageHost.isNotBlank()) {
                ValueChip(
                    text = pageHost,
                    tint = colors.surfaceSunken,
                    textColor = colors.textSecondary,
                )
            }
        }

        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
            ) {
                AiQuickActionChip(
                    icon = YuukaIcons.Terminal,
                    label = errorsLabel,
                    highlighted = false,
                    onClick = { onSendPrompt(errorsPrompt) },
                    modifier = Modifier.weight(1f),
                )
                AiQuickActionChip(
                    icon = YuukaIcons.Network,
                    label = networkLabel,
                    highlighted = false,
                    onClick = { onSendPrompt(networkPrompt) },
                    modifier = Modifier.weight(1f),
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
            ) {
                AiQuickActionChip(
                    icon = YuukaIcons.Code,
                    label = layoutLabel,
                    highlighted = false,
                    onClick = { onSendPrompt(layoutPrompt) },
                    modifier = Modifier.weight(1f),
                )
                AiQuickActionChip(
                    icon = YuukaIcons.Crosshair,
                    label = elementLabel,
                    highlighted = hasAttachedElement,
                    onClick = { onSendPrompt(elementPrompt) },
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun AiQuickActionChip(
    icon: ImageVector,
    label: String,
    highlighted: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalYuukaColors.current
    val surfaceColor = when {
        highlighted -> colors.accentSoft
        colors.isDark -> colors.surfaceElevated
        else -> colors.surface
    }
    Row(
        modifier = modifier
            .defaultMinSize(minHeight = 48.dp)
            .clip(YuukaShapes.control)
            .background(surfaceColor)
            .border(
                0.75.dp,
                if (highlighted) colors.accent.copy(alpha = 0.42f) else colors.divider,
                YuukaShapes.control,
            )
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            modifier = Modifier
                .size(28.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(if (highlighted) colors.accent.copy(alpha = 0.16f) else colors.accentSoft),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = colors.accent,
                modifier = Modifier.size(15.dp),
            )
        }
        Text(
            text = label,
            color = if (highlighted) colors.accent else colors.textPrimary,
            style = YuukaType.label,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun AiApprovalCard(
    approval: PendingJsApproval,
    onDecision: (JsApprovalDecision) -> Unit,
) {
    val colors = LocalYuukaColors.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(YuukaShapes.control)
            .background(colors.warning.copy(alpha = 0.12f))
            .border(1.dp, colors.warning.copy(alpha = 0.65f), YuukaShapes.control)
            .padding(YuukaSpacing.sm),
        verticalArrangement = Arrangement.spacedBy(YuukaSpacing.xs),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(
                imageVector = YuukaIcons.Shield,
                contentDescription = null,
                tint = colors.warning,
                modifier = Modifier.size(15.dp),
            )
            Text(
                text = stringResource(R.string.devtools_ai_approval_title),
                color = colors.textPrimary,
                style = YuukaType.label,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        if (approval.reason.isNotBlank()) {
            Text(
                text = approval.reason,
                color = colors.textSecondary,
                style = YuukaType.caption,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 120.dp)
                .clip(YuukaShapes.chip)
                .background(colors.surfaceSunken)
                .border(0.75.dp, colors.divider, YuukaShapes.chip)
                .verticalScroll(rememberScrollState())
                .padding(YuukaSpacing.sm),
        ) {
            SelectionContainer {
                Text(
                    text = approval.code,
                    color = colors.textPrimary,
                    style = AiMonoStyle,
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.xs),
        ) {
            GlassButton(
                text = stringResource(R.string.devtools_ai_approval_allow_once),
                onClick = { onDecision(JsApprovalDecision.AllowOnce) },
                modifier = Modifier.weight(1f),
                tone = GlassButtonTone.Primary,
                compact = true,
            )
            GlassButton(
                text = stringResource(R.string.devtools_ai_approval_allow_session),
                onClick = { onDecision(JsApprovalDecision.AllowSession) },
                modifier = Modifier.weight(1f),
                tone = GlassButtonTone.Tonal,
                compact = true,
            )
            GlassButton(
                text = stringResource(R.string.devtools_ai_approval_deny),
                onClick = { onDecision(JsApprovalDecision.Deny) },
                modifier = Modifier.weight(1f),
                tone = GlassButtonTone.Danger,
                compact = true,
            )
        }
    }
}
