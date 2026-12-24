package com.github.gbandszxc.yuuka.ui.browser

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.gbandszxc.yuuka.R
import com.github.gbandszxc.yuuka.ai.AgentImageAttachment
import com.github.gbandszxc.yuuka.ai.AgentMessage
import com.github.gbandszxc.yuuka.ai.AiModelRole
import com.github.gbandszxc.yuuka.ai.AiProviderProfile
import com.github.gbandszxc.yuuka.ai.AiUsage
import com.github.gbandszxc.yuuka.ai.resolvedSupportsVision
import com.github.gbandszxc.yuuka.ai.userscript.TabUserscriptAiState
import com.github.gbandszxc.yuuka.ai.userscript.UserscriptDraftState
import com.github.gbandszxc.yuuka.ai.userscript.draft
import com.github.gbandszxc.yuuka.ai.userscript.editableCode
import com.github.gbandszxc.yuuka.ai.userscript.hasOtherSavedSessions
import com.github.gbandszxc.yuuka.ai.userscript.historySessions
import com.github.gbandszxc.yuuka.ai.userscript.previewActive
import com.github.gbandszxc.yuuka.ai.userscript.previewError
import com.github.gbandszxc.yuuka.ai.userscript.targetRepairScriptId
import com.github.gbandszxc.yuuka.ai.userscript.targetRepairScriptName
import com.github.gbandszxc.yuuka.data.repository.AiConfigState
import com.github.gbandszxc.yuuka.ui.components.GlassAnchoredSheet
import com.github.gbandszxc.yuuka.ui.components.GlassButton
import com.github.gbandszxc.yuuka.ui.components.GlassButtonTone
import com.github.gbandszxc.yuuka.ui.components.GlassDialog
import com.github.gbandszxc.yuuka.ui.components.GlassIconActionButton
import com.github.gbandszxc.yuuka.ui.components.ValueChip
import com.github.gbandszxc.yuuka.ui.theme.LocalYuukaColors
import com.github.gbandszxc.yuuka.ui.theme.YuukaIcons
import com.github.gbandszxc.yuuka.ui.theme.YuukaShapes
import com.github.gbandszxc.yuuka.ui.theme.YuukaSpacing
import com.github.gbandszxc.yuuka.ui.theme.YuukaType
import com.github.gbandszxc.yuuka.userscript.UserscriptSummary
import com.github.gbandszxc.yuuka.userscript.UserscriptUrlMatcher

private val UserscriptCodeStyle = TextStyle(
    fontFamily = FontFamily.Monospace,
    fontSize = 12.sp,
    lineHeight = 17.sp,
)

@Composable
fun AiUserscriptSheet(
    visible: Boolean,
    progress: Animatable<Float, AnimationVector1D>,
    isCompactWidth: Boolean,
    isRouteInteractive: Boolean,
    tabId: String,
    pageUrl: String,
    aiConfigState: AiConfigState,
    tabState: TabUserscriptAiState?,
    installedScripts: List<UserscriptSummary>,
    onSendMessage: (String) -> Unit,
    onCancel: () -> Unit,
    onSelectRepairScript: (String?, String?) -> Unit,
    onEditableCodeChange: (String) -> Unit,
    onStartPreview: () -> Unit,
    onRevertPreview: () -> Unit,
    onInstall: () -> Unit,
    onClearDraft: () -> Unit,
    onClearAttachedElement: () -> Unit,
    onAttachImage: (Bitmap) -> Unit,
    onAttachScreenshot: () -> Unit,
    onRemovePendingImage: (String) -> Unit,
    onStartElementPicker: () -> Unit,
    onNewSession: () -> Unit,
    onSelectSession: (String) -> Unit,
    onDeleteSession: (String) -> Unit,
    onSelectModel: (profileId: String, model: String) -> Unit,
    onFetchModels: suspend (AiProviderProfile) -> Result<List<String>>,
    onOpenAiModels: () -> Unit,
    onOpenUrl: (String) -> Unit,
    onShowToast: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val colors = LocalYuukaColors.current
    val focusManager = LocalFocusManager.current
    BackHandler(enabled = visible && isRouteInteractive, onBack = onDismiss)

    GlassAnchoredSheet(
        visible = visible,
        onDismiss = { if (isRouteInteractive) onDismiss() },
        origin = TransformOrigin(0.5f, 0.96f),
        alignment = Alignment.BottomCenter,
        modifier = Modifier
            .browserToolSheetBounds(isCompactWidth)
            .heightIn(
                min = if (isCompactWidth) 380.dp else 440.dp,
                max = if (isCompactWidth) 660.dp else 720.dp,
            ),
        progress = progress,
    ) {
        val activeProfile = aiConfigState.profileFor(AiModelRole.Smart)
            ?: aiConfigState.profileFor(AiModelRole.Default)
        val visionSupported = activeProfile?.resolvedSupportsVision() == true
        val session = tabState?.activeSession
        val activeSessionId = session?.sessionId ?: "empty"
        val historySessions = tabState?.historySessions.orEmpty()
        val hasOtherSavedSessions = tabState?.hasOtherSavedSessions == true
        val pageHost = remember(pageUrl) { extractDisplayHost(pageUrl) }
        val messages = session?.messages.orEmpty()
        val visibleMessages = remember(messages) { messages.filter(AgentMessage::shouldRender) }
        val running = session?.running == true
        val attachedElementLabel = session?.attachedElementLabel?.takeIf { it.isNotBlank() }
        val pendingImages = session?.pendingImages.orEmpty()
        val totalUsage = session?.totalUsage ?: AiUsage()
        val previewActive = tabState?.previewActive == true
        val previewError = tabState?.previewError?.takeIf { it.isNotBlank() }
        val draft = session?.draft
        val editableCode = session?.editableCode.orEmpty()
        val targetRepairId = session?.targetRepairScriptId
        val targetRepairName = session?.targetRepairScriptName?.takeIf { it.isNotBlank() }
            ?: targetRepairId?.let { id -> installedScripts.firstOrNull { it.id == id }?.metadata?.displayName() }

        var inputDraft by rememberSaveable(tabId, activeSessionId) { mutableStateOf("") }
        var modelPickerOpen by remember { mutableStateOf(false) }
        var historyDialogOpen by remember { mutableStateOf(false) }
        var repairPickerOpen by remember { mutableStateOf(false) }
        var attachMenuOpen by remember { mutableStateOf(false) }
        var previewImage by remember { mutableStateOf<AgentImageAttachment?>(null) }
        var codeExpanded by rememberSaveable(tabId, activeSessionId) { mutableStateOf(false) }
        val modelCache = remember { mutableStateMapOf<String, List<String>>() }
        val expandedReasoning = remember(tabId, activeSessionId) { mutableStateMapOf<String, Boolean>() }
        val expandedTools = remember(tabId, activeSessionId) { mutableStateMapOf<String, Boolean>() }
        val listState = rememberLazyListState()
        val openImagePicker = rememberImagePicker(allowUrl = false, maxEdge = 1280, onPicked = onAttachImage)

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
        LaunchedEffect(tabId, activeSessionId, visibleMessages.size, lastContentLen) {
            if (visibleMessages.isEmpty() || !nearBottom) return@LaunchedEffect
            val isStreamingTail = lastMsg is AgentMessage.Assistant && lastMsg.isStreaming
            if (isStreamingTail) {
                listState.scrollToItem(visibleMessages.size)
            } else {
                listState.animateScrollToItem(visibleMessages.size)
            }
        }

        fun copyText(text: String) {
            copyToClipboard(context, text)
            onShowToast(context.getString(R.string.devtools_ai_copied))
        }

        fun submitInput() {
            val trimmed = inputDraft.trim()
            if ((trimmed.isEmpty() && pendingImages.isEmpty()) || running) return
            inputDraft = ""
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

        if (repairPickerOpen) {
            RepairScriptPickerDialog(
                pageUrl = pageUrl,
                installedScripts = installedScripts,
                selectedScriptId = targetRepairId,
                onSelect = { id, name ->
                    repairPickerOpen = false
                    onSelectRepairScript(id, name)
                },
                onDismiss = { repairPickerOpen = false },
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
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            AiSheetHeader(
                icon = YuukaIcons.Script,
                title = stringResource(R.string.ai_userscript_title),
                onDismiss = onDismiss,
            )

            AiSheetDividerOrProgress(active = running)

            if (activeProfile == null) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 200.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    AiUnconfiguredChatCard(
                        message = stringResource(R.string.ai_userscript_no_model),
                        onOpenSettings = {
                            focusManager.clearFocus()
                            onOpenAiModels()
                        },
                    )
                }
                return@GlassAnchoredSheet
            }

            UserscriptHeaderStrip(
                activeProfile = activeProfile,
                visionSupported = visionSupported,
                targetRepairName = targetRepairName,
                canPickRepair = installedScripts.isNotEmpty(),
                totalUsage = totalUsage,
                historyCount = historySessions.size,
                hasOtherSavedSessions = hasOtherSavedSessions,
                canNewChat = messages.isNotEmpty() || running || pendingImages.isNotEmpty() || draft != null,
                onModelClick = { modelPickerOpen = true },
                onRepairClick = { repairPickerOpen = true },
                onClearRepair = { onSelectRepairScript(null, null) },
                onOpenHistory = { historyDialogOpen = true },
                onNewChat = onNewSession,
                onOpenSettings = {
                    focusManager.clearFocus()
                    onOpenAiModels()
                },
            )

            if (visibleMessages.isEmpty()) {
                Box(
                    modifier = Modifier
                        .weight(1f, fill = true)
                        .fillMaxWidth()
                        .heightIn(min = 120.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .background(colors.accentSoft),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = YuukaIcons.Script,
                                contentDescription = null,
                                tint = colors.accent,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                        if (pageHost.isNotBlank() || targetRepairName != null) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                if (pageHost.isNotBlank()) {
                                    ValueChip(
                                        text = pageHost,
                                        tint = colors.surfaceSunken,
                                        textColor = colors.textSecondary,
                                    )
                                }
                                if (targetRepairName != null) {
                                    ValueChip(
                                        text = stringResource(R.string.ai_userscript_repair_target, targetRepairName),
                                        tint = colors.accentSoft,
                                        textColor = colors.accent,
                                    )
                                }
                            }
                        }
                    }
                }
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.weight(1f, fill = true).fillMaxWidth(),
                    contentPadding = PaddingValues(top = 4.dp, bottom = 8.dp),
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
                        Box(Modifier.height(1.dp))
                    }
                }
            }

            if (previewError != null) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(YuukaShapes.control)
                        .background(colors.dangerSoft)
                        .border(0.75.dp, colors.danger.copy(alpha = 0.35f), YuukaShapes.control)
                        .padding(horizontal = YuukaSpacing.md, vertical = 7.dp),
                ) {
                    Text(
                        text = previewError,
                        color = colors.danger,
                        style = YuukaType.caption,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            if (draft != null || editableCode.isNotBlank()) {
                UserscriptDraftBar(
                    draft = draft,
                    editableCode = editableCode,
                    running = running,
                    previewActive = previewActive,
                    codeExpanded = codeExpanded,
                    onToggleCode = { codeExpanded = !codeExpanded },
                    onEditableCodeChange = onEditableCodeChange,
                    onStartPreview = onStartPreview,
                    onRevertPreview = onRevertPreview,
                    onViewPage = onDismiss,
                    onInstall = onInstall,
                    onClearDraft = onClearDraft,
                )
            }

            AiComposerBar(
                draft = inputDraft,
                onDraftChange = { inputDraft = it },
                running = running,
                attachedElementLabel = attachedElementLabel,
                onClearAttachedElement = onClearAttachedElement,
                onStartElementPicker = onStartElementPicker,
                visionSupported = visionSupported,
                pendingImages = pendingImages,
                onAttachImageClick = { attachMenuOpen = true },
                onRemovePendingImage = onRemovePendingImage,
                placeholder = stringResource(R.string.ai_userscript_input_placeholder),
                onSend = ::submitInput,
                onCancelRun = onCancel,
            )
        }
    }
}

@Composable
private fun UserscriptHeaderStrip(
    activeProfile: AiProviderProfile,
    visionSupported: Boolean,
    targetRepairName: String?,
    canPickRepair: Boolean,
    totalUsage: AiUsage,
    historyCount: Int,
    hasOtherSavedSessions: Boolean,
    canNewChat: Boolean,
    onModelClick: () -> Unit,
    onRepairClick: () -> Unit,
    onClearRepair: () -> Unit,
    onOpenHistory: () -> Unit,
    onNewChat: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val colors = LocalYuukaColors.current
    val totalPromptTokens = totalUsage.inputTokens + totalUsage.cacheReadTokens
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
                Row(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .height(32.dp)
                        .clip(YuukaShapes.pill)
                        .background(colors.accentSoft)
                        .border(0.75.dp, colors.accent.copy(alpha = 0.28f), YuukaShapes.pill)
                        .clickable(role = Role.Button, onClick = onModelClick)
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
                        text = activeProfile.model.ifBlank { activeProfile.name },
                        color = colors.accent,
                        style = YuukaType.caption,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    Icon(
                        imageVector = YuukaIcons.ChevronDown,
                        contentDescription = null,
                        tint = colors.accent,
                        modifier = Modifier.size(12.dp),
                    )
                }

                if (targetRepairName != null) {
                    Row(
                        modifier = Modifier
                            .height(32.dp)
                            .clip(YuukaShapes.pill)
                            .background(colors.warning.copy(alpha = 0.14f))
                            .border(0.75.dp, colors.warning.copy(alpha = 0.4f), YuukaShapes.pill)
                            .clickable(role = Role.Button, onClick = onRepairClick)
                            .padding(start = 8.dp, end = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = targetRepairName,
                            color = colors.warning,
                            style = YuukaType.caption,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        Box(
                            modifier = Modifier
                                .size(24.dp)
                                .clip(CircleShape)
                                .clickable(role = Role.Button, onClick = onClearRepair),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = YuukaIcons.Close,
                                contentDescription = stringResource(R.string.common_close),
                                tint = colors.warning,
                                modifier = Modifier.size(12.dp),
                            )
                        }
                    }
                } else if (canPickRepair) {
                    Row(
                        modifier = Modifier
                            .height(32.dp)
                            .clip(YuukaShapes.pill)
                            .background(colors.surface)
                            .border(0.75.dp, colors.divider, YuukaShapes.pill)
                            .clickable(role = Role.Button, onClick = onRepairClick)
                            .padding(horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            imageVector = YuukaIcons.Code,
                            contentDescription = null,
                            tint = colors.textSecondary,
                            modifier = Modifier.size(12.dp),
                        )
                        Text(
                            text = stringResource(R.string.ai_userscript_repair_chip),
                            color = colors.textSecondary,
                            style = YuukaType.caption,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
            }

            Row(
                modifier = Modifier
                    .height(32.dp)
                    .clip(YuukaShapes.pill)
                    .background(colors.surface)
                    .border(0.75.dp, colors.divider, YuukaShapes.pill),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AiCapsuleActionIcon(
                    icon = YuukaIcons.History,
                    contentDescription = stringResource(R.string.devtools_ai_history),
                    enabled = historyCount > 0,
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
            val formatted = formatTokenCount(totalPromptTokens)
            val cacheText = if (totalUsage.cacheReadTokens > 0) {
                val pct = ((totalUsage.cacheReadTokens * 100L) / totalPromptTokens).toInt().coerceIn(0, 100)
                stringResource(R.string.devtools_ai_cache_hit, formatted, pct)
            } else {
                formatted
            }
            ValueChip(
                text = cacheText,
                tint = if (totalUsage.cacheReadTokens > 0) colors.success.copy(alpha = 0.14f) else colors.surfaceSunken,
                textColor = if (totalUsage.cacheReadTokens > 0) colors.success else colors.textMuted,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun UserscriptDraftBar(
    draft: UserscriptDraftState?,
    editableCode: String,
    running: Boolean,
    previewActive: Boolean,
    codeExpanded: Boolean,
    onToggleCode: () -> Unit,
    onEditableCodeChange: (String) -> Unit,
    onStartPreview: () -> Unit,
    onRevertPreview: () -> Unit,
    onViewPage: () -> Unit,
    onInstall: () -> Unit,
    onClearDraft: () -> Unit,
) {
    val colors = LocalYuukaColors.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(YuukaShapes.control)
            .background(if (colors.isDark) colors.surfaceElevated else colors.surface)
            .border(
                0.75.dp,
                if (previewActive) colors.accent.copy(alpha = 0.45f) else colors.divider,
                YuukaShapes.control,
            )
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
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
                Text(
                    text = draft?.metadata?.displayName() ?: stringResource(R.string.ai_userscript_draft_title),
                    color = colors.textPrimary,
                    style = YuukaType.label,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                draft?.metadata?.version?.let { ver ->
                    ValueChip(text = "v$ver")
                }
                when {
                    previewActive -> ValueChip(
                        text = stringResource(R.string.ai_userscript_previewing),
                        tint = colors.accentSoft,
                        textColor = colors.accent,
                    )
                    draft?.installedVersionLabel != null -> ValueChip(
                        text = stringResource(R.string.ai_userscript_installed, draft.installedVersionLabel),
                        tint = colors.success.copy(alpha = 0.14f),
                        textColor = colors.success,
                    )
                    draft?.verified == true -> ValueChip(
                        text = stringResource(R.string.ai_userscript_verified),
                        tint = colors.success.copy(alpha = 0.14f),
                        textColor = colors.success,
                    )
                    draft != null -> ValueChip(
                        text = stringResource(R.string.ai_userscript_unverified),
                        tint = colors.warning.copy(alpha = 0.14f),
                        textColor = colors.warning,
                    )
                }
            }

            GlassIconActionButton(
                icon = YuukaIcons.Code,
                contentDescription = stringResource(R.string.ai_userscript_code),
                onClick = onToggleCode,
                iconSize = 16.dp,
                tint = if (codeExpanded) colors.accent else colors.textSecondary,
                modifier = Modifier.size(32.dp),
            )
            GlassIconActionButton(
                icon = YuukaIcons.Trash,
                contentDescription = stringResource(R.string.ai_userscript_clear_draft),
                onClick = onClearDraft,
                iconSize = 15.dp,
                tint = colors.textMuted,
                modifier = Modifier.size(32.dp),
            )
        }

        if (codeExpanded) {
            if (draft != null) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.xs),
                    verticalArrangement = Arrangement.spacedBy(YuukaSpacing.xs),
                ) {
                    draft.metadata.matches.firstOrNull()?.let { ValueChip(text = it) }
                    ValueChip(text = draft.metadata.runAt.wire)
                    if (draft.replacingScriptId != null) {
                        ValueChip(
                            text = stringResource(R.string.ai_userscript_update_badge),
                            tint = colors.warning.copy(alpha = 0.16f),
                            textColor = colors.warning,
                        )
                    }
                    draft.verifyReport?.takeIf { it.isNotBlank() }?.let { rep ->
                        ValueChip(
                            text = rep,
                            tint = colors.surfaceSunken,
                            textColor = colors.textSecondary,
                        )
                    }
                }
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 110.dp, max = 200.dp)
                    .clip(YuukaShapes.chip)
                    .background(colors.surfaceSunken)
                    .border(0.75.dp, colors.divider, YuukaShapes.chip)
                    .verticalScroll(rememberScrollState())
                    .padding(YuukaSpacing.sm),
            ) {
                BasicTextField(
                    value = editableCode,
                    onValueChange = onEditableCodeChange,
                    textStyle = UserscriptCodeStyle.copy(color = colors.textPrimary),
                    cursorBrush = SolidColor(colors.accent),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }

        if (previewActive) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                GlassButton(
                    text = stringResource(R.string.ai_userscript_revert),
                    onClick = onRevertPreview,
                    tone = GlassButtonTone.Danger,
                    leadingIcon = YuukaIcons.ReopenTab,
                    compact = true,
                    modifier = Modifier.weight(1f),
                )
                GlassButton(
                    text = stringResource(R.string.ai_userscript_view_page),
                    onClick = onViewPage,
                    tone = GlassButtonTone.Tonal,
                    leadingIcon = YuukaIcons.Eye,
                    compact = true,
                    modifier = Modifier.weight(1f),
                )
                GlassButton(
                    text = stringResource(R.string.ai_userscript_confirm_install),
                    onClick = onInstall,
                    tone = GlassButtonTone.Primary,
                    leadingIcon = YuukaIcons.Check,
                    compact = true,
                    enabled = !running && editableCode.isNotBlank(),
                    modifier = Modifier.weight(1.15f),
                )
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                GlassButton(
                    text = stringResource(R.string.ai_userscript_preview),
                    onClick = onStartPreview,
                    tone = GlassButtonTone.Primary,
                    leadingIcon = YuukaIcons.Eye,
                    compact = true,
                    enabled = !running && editableCode.isNotBlank(),
                    modifier = Modifier.weight(1f),
                )
                GlassButton(
                    text = stringResource(
                        if (draft?.replacingScriptId != null) {
                            R.string.ai_userscript_save_update
                        } else {
                            R.string.ai_userscript_install
                        },
                    ),
                    onClick = onInstall,
                    tone = GlassButtonTone.Tonal,
                    leadingIcon = YuukaIcons.Check,
                    compact = true,
                    enabled = !running && editableCode.isNotBlank(),
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun RepairScriptPickerDialog(
    pageUrl: String,
    installedScripts: List<UserscriptSummary>,
    selectedScriptId: String?,
    onSelect: (String?, String?) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = LocalYuukaColors.current
    val (matched, others) = remember(installedScripts, pageUrl) {
        if (pageUrl.isBlank()) emptyList<UserscriptSummary>() to installedScripts
        else installedScripts.partition { UserscriptUrlMatcher.matches(it.metadata, pageUrl) }
    }
    var showOthers by remember { mutableStateOf(matched.isEmpty()) }

    GlassDialog(visible = true, onDismissRequest = onDismiss, maxWidth = 460.dp) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
        ) {
            Text(
                text = stringResource(R.string.ai_userscript_pick_repair_title),
                color = colors.textPrimary,
                style = YuukaType.title,
            )
            if (matched.isEmpty() && others.isEmpty()) {
                Text(
                    text = stringResource(R.string.ai_userscript_no_scripts),
                    color = colors.textMuted,
                    style = YuukaType.body,
                    modifier = Modifier.padding(vertical = YuukaSpacing.md),
                )
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().heightIn(max = 320.dp),
                ) {
                    if (matched.isNotEmpty()) {
                        item(key = "hdr_matched") {
                            Text(
                                text = stringResource(R.string.ai_userscript_matched_scripts),
                                color = colors.textSecondary,
                                style = YuukaType.caption,
                                modifier = Modifier.padding(vertical = 4.dp),
                            )
                        }
                        items(matched, key = { "m:${it.id}" }) { script ->
                            RepairScriptRow(
                                script = script,
                                selected = selectedScriptId == script.id,
                                onClick = { onSelect(script.id, script.metadata.displayName()) },
                            )
                        }
                    }
                    if (others.isNotEmpty()) {
                        item(key = "hdr_others") {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .defaultMinSize(minHeight = 40.dp)
                                    .clip(YuukaShapes.control)
                                    .clickable(role = Role.Button) { showOthers = !showOthers }
                                    .padding(horizontal = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Icon(
                                    imageVector = if (showOthers) YuukaIcons.ChevronDown else YuukaIcons.ChevronRight,
                                    contentDescription = null,
                                    tint = colors.textMuted,
                                    modifier = Modifier.size(15.dp),
                                )
                                Text(
                                    text = stringResource(R.string.ai_userscript_other_scripts),
                                    color = colors.textSecondary,
                                    style = YuukaType.caption,
                                )
                                ValueChip(text = others.size.toString())
                            }
                        }
                        if (showOthers) {
                            items(others, key = { "o:${it.id}" }) { script ->
                                RepairScriptRow(
                                    script = script,
                                    selected = selectedScriptId == script.id,
                                    onClick = { onSelect(script.id, script.metadata.displayName()) },
                                )
                            }
                        }
                    }
                }
            }
            GlassButton(
                text = stringResource(R.string.common_close),
                onClick = onDismiss,
                tone = GlassButtonTone.Tonal,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun RepairScriptRow(
    script: UserscriptSummary,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val colors = LocalYuukaColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 48.dp)
            .clip(YuukaShapes.control)
            .background(if (selected) colors.accentSoft else colors.surface.copy(alpha = 0f))
            .clickable(role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = YuukaSpacing.sm, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
    ) {
        Text(
            text = script.metadata.displayName(),
            color = if (selected) colors.accent else colors.textPrimary,
            style = YuukaType.bodyMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        ValueChip(text = "v${script.metadata.version}")
        if (selected) {
            Icon(
                imageVector = YuukaIcons.Check,
                contentDescription = null,
                tint = colors.accent,
                modifier = Modifier.size(16.dp),
            )
        }
    }
    HorizontalDivider(color = colors.divider, thickness = 0.5.dp)
}
