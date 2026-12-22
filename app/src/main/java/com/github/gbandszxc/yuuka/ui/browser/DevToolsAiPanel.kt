package com.github.gbandszxc.yuuka.ui.browser

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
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
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.gbandszxc.yuuka.R
import com.github.gbandszxc.yuuka.ai.AgentMessage
import com.github.gbandszxc.yuuka.ai.AiApiProtocol
import com.github.gbandszxc.yuuka.ai.AiProviderPresets
import com.github.gbandszxc.yuuka.ai.AiProviderProfile
import com.github.gbandszxc.yuuka.ai.AiUsage
import com.github.gbandszxc.yuuka.ai.DevToolsChatSessionState
import com.github.gbandszxc.yuuka.ai.DevToolsTabAiState
import com.github.gbandszxc.yuuka.ai.JsApprovalDecision
import com.github.gbandszxc.yuuka.ai.JsApprovalMode
import com.github.gbandszxc.yuuka.ai.PendingJsApproval
import com.github.gbandszxc.yuuka.data.repository.AiConfigState
import com.github.gbandszxc.yuuka.ui.components.GlassButton
import com.github.gbandszxc.yuuka.ui.components.GlassButtonTone
import com.github.gbandszxc.yuuka.ui.components.GlassCard
import com.github.gbandszxc.yuuka.ui.components.GlassDialog
import com.github.gbandszxc.yuuka.ui.components.GlassIconActionButton
import com.github.gbandszxc.yuuka.ui.components.GlassSearchField
import com.github.gbandszxc.yuuka.ui.components.ValueChip
import com.github.gbandszxc.yuuka.ui.theme.LocalYuukaColors
import com.github.gbandszxc.yuuka.ui.theme.LocalYuukaMotion
import com.github.gbandszxc.yuuka.ui.theme.YuukaIcons
import com.github.gbandszxc.yuuka.ui.theme.YuukaShapes
import com.github.gbandszxc.yuuka.ui.theme.YuukaSpacing
import com.github.gbandszxc.yuuka.ui.theme.YuukaType
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject

private val SessionTimeFormatter: DateTimeFormatter =
    DateTimeFormatter.ofPattern("HH:mm").withZone(ZoneId.systemDefault())

private val AiMonoStyle = TextStyle(
    fontFamily = FontFamily.Monospace,
    fontSize = 12.sp,
    lineHeight = 17.sp,
)

private val AiMonoSmallStyle = TextStyle(
    fontFamily = FontFamily.Monospace,
    fontSize = 11.sp,
    lineHeight = 15.sp,
)

private val UserBubbleShape = RoundedCornerShape(
    topStart = 16.dp,
    topEnd = 16.dp,
    bottomStart = 16.dp,
    bottomEnd = 5.dp,
)

private val AssistantCardShape = RoundedCornerShape(16.dp)
private val ToolCardShape = RoundedCornerShape(12.dp)
private val ComposerShape = RoundedCornerShape(22.dp)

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
    val modelCache = remember { mutableStateMapOf<String, List<String>>() }
    val expandedReasoning = remember(tabId, activeSessionId) { mutableStateMapOf<String, Boolean>() }
    val expandedTools = remember(tabId, activeSessionId) { mutableStateMapOf<String, Boolean>() }
    val listState = rememberLazyListState()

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
    val messages = session?.messages.orEmpty()
    val visibleMessages = remember(messages) { messages.filter(AgentMessage::shouldRender) }
    val running = session?.running == true
    val approvalMode = session?.approvalMode ?: JsApprovalMode.Ask
    val pendingApproval = session?.pendingApproval
    val attachedElementLabel = session?.attachedElementLabel?.takeIf { it.isNotBlank() }
    val totalUsage = session?.totalUsage ?: AiUsage()
    val userMessageCount = remember(visibleMessages) { visibleMessages.count { it is AgentMessage.User } }

    val lastMsg = visibleMessages.lastOrNull()
    val lastContentLen = when (lastMsg) {
        is AgentMessage.Assistant -> lastMsg.text.length + lastMsg.reasoning.length + (lastMsg.error?.length ?: 0)
        is AgentMessage.Tool -> lastMsg.output.length
        is AgentMessage.User -> lastMsg.text.length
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
        if (trimmed.isEmpty() || running) return
        draft = ""
        onSendMessage(trimmed)
    }

    if (modelPickerOpen && activeProfile != null) {
        DevToolsModelSwitcherDialog(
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
            sessions = historySessions,
            activeSessionId = activeSessionId,
            onSelect = { sid ->
                historyDialogOpen = false
                onSelectSession(sid)
            },
            onDelete = onDeleteSession,
            onDismiss = { historyDialogOpen = false },
        )
    }

    Column(
        modifier = modifier.fillMaxWidth().heightIn(min = 240.dp),
        verticalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
    ) {
        AiHeaderStrip(
            activeProfile = activeProfile,
            totalUsage = totalUsage,
            approvalMode = approvalMode,
            historySessions = historySessions,
            activeSessionId = activeSessionId,
            hasOtherSavedSessions = hasOtherSavedSessions,
            canNewChat = messages.isNotEmpty() || running,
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
                AiUnconfiguredCard(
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
                        is AgentMessage.User -> AiUserBubble(message)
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
                        )
                    }
                }
                item(key = "bottom_anchor") {
                    Spacer(Modifier.height(1.dp))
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
                onSend = ::submitDraft,
                onCancelRun = onCancelRun,
            )
        }
    }
}

@Composable
private fun AiHeaderStrip(
    activeProfile: AiProviderProfile?,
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
                        imageVector = YuukaIcons.Ai,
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
private fun AiCapsuleActionIcon(
    icon: ImageVector,
    contentDescription: String,
    enabled: Boolean,
    onClick: () -> Unit,
    showBadgeDot: Boolean = false,
) {
    val colors = LocalYuukaColors.current
    val clickMod = if (enabled) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier
    Box(
        modifier = Modifier
            .size(width = 32.dp, height = 34.dp)
            .then(clickMod),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = if (enabled) colors.textPrimary else colors.textMuted.copy(alpha = 0.5f),
            modifier = Modifier.size(15.dp),
        )
        if (showBadgeDot) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .offset(x = (-6).dp, y = 7.dp)
                    .size(5.dp)
                    .clip(CircleShape)
                    .background(colors.accent),
            )
        }
    }
}

@Composable
private fun AiUnconfiguredCard(onOpenSettings: () -> Unit) {
    val colors = LocalYuukaColors.current
    GlassCard(
        modifier = Modifier.fillMaxWidth().widthIn(max = 360.dp),
        contentPadding = PaddingValues(YuukaSpacing.xl),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(YuukaSpacing.md),
        ) {
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(CircleShape)
                    .background(colors.accentSoft),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = YuukaIcons.Ai,
                    contentDescription = null,
                    tint = colors.accent,
                    modifier = Modifier.size(21.dp),
                )
            }
            Text(
                text = stringResource(R.string.devtools_ai_unconfigured),
                color = colors.textPrimary,
                style = YuukaType.bodyMedium,
            )
            GlassButton(
                text = stringResource(R.string.devtools_ai_open_settings),
                onClick = onOpenSettings,
                tone = GlassButtonTone.Primary,
                leadingIcon = YuukaIcons.Settings,
            )
        }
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
private fun AiUserBubble(message: AgentMessage.User) {
    val colors = LocalYuukaColors.current
    Box(
        modifier = Modifier.fillMaxWidth(),
        contentAlignment = Alignment.CenterEnd,
    ) {
        Column(
            modifier = Modifier
                .padding(start = 44.dp)
                .widthIn(max = 460.dp)
                .clip(UserBubbleShape)
                .background(colors.accentSoft)
                .border(0.75.dp, colors.accent.copy(alpha = 0.25f), UserBubbleShape)
                .padding(horizontal = 13.dp, vertical = 9.dp),
            verticalArrangement = Arrangement.spacedBy(YuukaSpacing.xs),
        ) {
            if (!message.pickedElementLabel.isNullOrBlank()) {
                Box(
                    modifier = Modifier
                        .clip(YuukaShapes.pill)
                        .background(colors.surface.copy(alpha = if (colors.isDark) 0.55f else 0.78f))
                        .padding(horizontal = 8.dp, vertical = 2.dp),
                ) {
                    Text(
                        text = stringResource(R.string.devtools_ai_user_element_prefix, message.pickedElementLabel),
                        color = colors.accent,
                        style = AiMonoSmallStyle,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            SelectionContainer {
                Text(
                    text = message.text,
                    color = colors.textPrimary,
                    style = YuukaType.body.copy(fontSize = 14.5.sp, lineHeight = 21.sp),
                )
            }
        }
    }
}

@Composable
private fun AiAssistantCard(
    message: AgentMessage.Assistant,
    reasoningExpanded: Boolean,
    onToggleReasoning: () -> Unit,
    onCopy: (String) -> Unit,
    onOpenUrl: (String) -> Unit,
) {
    val colors = LocalYuukaColors.current
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (message.reasoning.isNotBlank()) {
            val reasoningLabel = stringResource(
                if (message.isStreaming && message.text.isBlank()) {
                    R.string.devtools_ai_thinking
                } else {
                    R.string.devtools_ai_thought
                },
            )
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    modifier = Modifier
                        .clip(YuukaShapes.pill)
                        .background(colors.surfaceSunken.copy(alpha = 0.75f))
                        .border(0.75.dp, colors.divider, YuukaShapes.pill)
                        .clickable(role = Role.Button, onClick = onToggleReasoning)
                        .padding(horizontal = 9.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(
                        imageVector = YuukaIcons.Ai,
                        contentDescription = null,
                        tint = colors.textMuted,
                        modifier = Modifier.size(12.dp),
                    )
                    Text(
                        text = reasoningLabel,
                        color = colors.textSecondary,
                        style = YuukaType.caption,
                        maxLines = 1,
                    )
                    Icon(
                        imageVector = YuukaIcons.ChevronRight,
                        contentDescription = null,
                        tint = colors.textMuted,
                        modifier = Modifier
                            .size(12.dp)
                            .graphicsLayer { rotationZ = if (reasoningExpanded) 90f else 0f },
                    )
                }
                if (reasoningExpanded) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(YuukaShapes.control)
                            .background(colors.surfaceSunken)
                            .border(0.75.dp, colors.divider, YuukaShapes.control)
                            .padding(YuukaSpacing.sm),
                    ) {
                        SelectionContainer {
                            Text(
                                text = message.reasoning,
                                color = colors.textSecondary,
                                style = AiMonoSmallStyle,
                            )
                        }
                    }
                }
            }
        }

        if (message.text.isNotBlank()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(AssistantCardShape)
                    .background(if (colors.isDark) colors.surfaceElevated else colors.surface)
                    .border(0.75.dp, colors.divider, AssistantCardShape)
                    .padding(horizontal = 13.dp, vertical = 11.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                AiMarkdownContent(
                    markdown = message.text,
                    onCopyCode = onCopy,
                    onOpenUrl = onOpenUrl,
                )
                if (!message.isStreaming) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                    ) {
                        Row(
                            modifier = Modifier
                                .clip(YuukaShapes.pill)
                                .background(colors.surfaceSunken.copy(alpha = 0.7f))
                                .clickable(role = Role.Button) { onCopy(message.text) }
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(
                                imageVector = YuukaIcons.Copy,
                                contentDescription = null,
                                tint = colors.textSecondary,
                                modifier = Modifier.size(12.dp),
                            )
                            Text(
                                text = stringResource(R.string.devtools_ai_copy),
                                color = colors.textSecondary,
                                style = YuukaType.caption,
                            )
                        }
                    }
                }
            }
        } else if (message.isStreaming && message.reasoning.isBlank() && message.toolCalls.isEmpty()) {
            AiStreamingDots()
        }

        if (message.error != null) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(ToolCardShape)
                    .background(colors.dangerSoft)
                    .border(0.75.dp, colors.danger.copy(alpha = 0.35f), ToolCardShape)
                    .padding(horizontal = YuukaSpacing.md, vertical = YuukaSpacing.sm),
            ) {
                SelectionContainer {
                    Text(
                        text = stringResource(R.string.devtools_ai_error_prefix, message.error),
                        color = colors.danger,
                        style = YuukaType.caption,
                    )
                }
            }
        }
    }
}

@Composable
private fun AiStreamingDots() {
    val colors = LocalYuukaColors.current
    val animationsEnabled = LocalYuukaMotion.current.systemAnimationsEnabled
    val alpha = if (animationsEnabled) {
        val transition = rememberInfiniteTransition(label = "ai-streaming-dots")
        val animated by transition.animateFloat(
            initialValue = 0.35f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 650),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "ai-streaming-alpha",
        )
        animated
    } else {
        0.75f
    }

    Row(
        modifier = Modifier
            .clip(AssistantCardShape)
            .background(if (colors.isDark) colors.surfaceElevated else colors.surface)
            .border(0.75.dp, colors.divider, AssistantCardShape)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        repeat(3) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .graphicsLayer { this.alpha = alpha }
                    .clip(CircleShape)
                    .background(colors.accent),
            )
        }
    }
}

@Composable
private fun AiToolCard(
    message: AgentMessage.Tool,
    expanded: Boolean,
    onToggle: () -> Unit,
    onCopy: (String) -> Unit,
) {
    val colors = LocalYuukaColors.current
    val borderColor = if (message.isError) colors.danger.copy(alpha = 0.38f) else colors.divider
    val statusColor = if (message.isError) colors.danger else colors.success

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(ToolCardShape)
            .background(colors.surfaceSunken.copy(alpha = 0.55f))
            .border(0.75.dp, borderColor, ToolCardShape),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 34.dp)
                .clickable(role = Role.Button, onClick = onToggle)
                .padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(statusColor),
            )
            Text(
                text = message.toolName,
                color = colors.textPrimary,
                style = AiMonoSmallStyle.copy(fontWeight = FontWeight.SemiBold),
                maxLines = 1,
            )
            if (message.argumentsSummary.isNotBlank()) {
                Text(
                    text = message.argumentsSummary,
                    color = colors.textMuted,
                    style = AiMonoSmallStyle,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            } else {
                Spacer(Modifier.weight(1f))
            }
            Text(
                text = "${message.durationMs}ms",
                color = colors.textMuted,
                style = AiMonoSmallStyle,
                maxLines = 1,
            )
            Icon(
                imageVector = YuukaIcons.ChevronRight,
                contentDescription = null,
                tint = colors.textMuted,
                modifier = Modifier
                    .size(13.dp)
                    .graphicsLayer { rotationZ = if (expanded) 90f else 0f },
            )
        }

        if (expanded) {
            HorizontalDivider(color = colors.divider, thickness = 0.5.dp)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(colors.surfaceSunken),
            ) {
                val preview = message.output.ifBlank { message.argumentsSummary }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 200.dp)
                        .verticalScroll(rememberScrollState())
                        .padding(start = 10.dp, top = 8.dp, bottom = 8.dp, end = 36.dp),
                    verticalArrangement = Arrangement.spacedBy(YuukaSpacing.xs),
                ) {
                    if (message.argumentsSummary.isNotBlank() && message.output.isNotBlank()) {
                        Text(
                            text = message.argumentsSummary,
                            color = colors.textMuted,
                            style = AiMonoSmallStyle,
                        )
                    }
                    SelectionContainer {
                        Text(
                            text = preview,
                            color = if (message.isError) colors.danger else colors.textPrimary,
                            style = AiMonoSmallStyle,
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .clip(YuukaShapes.pill)
                        .clickable(role = Role.Button) { onCopy(preview) }
                        .padding(8.dp),
                ) {
                    Icon(
                        imageVector = YuukaIcons.Copy,
                        contentDescription = stringResource(R.string.devtools_ai_copy),
                        tint = colors.textMuted,
                        modifier = Modifier.size(14.dp),
                    )
                }
            }
        }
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

@Composable
private fun AiComposerBar(
    draft: String,
    onDraftChange: (String) -> Unit,
    running: Boolean,
    attachedElementLabel: String?,
    onClearAttachedElement: () -> Unit,
    onStartElementPicker: () -> Unit,
    onSend: () -> Unit,
    onCancelRun: () -> Unit,
) {
    val colors = LocalYuukaColors.current
    val inputTextStyle = YuukaType.body.copy(fontSize = 14.5.sp, lineHeight = 20.sp)

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(YuukaSpacing.xs),
    ) {
        if (attachedElementLabel != null) {
            Row(
                modifier = Modifier
                    .clip(YuukaShapes.pill)
                    .background(colors.accentSoft)
                    .border(0.75.dp, colors.accent.copy(alpha = 0.4f), YuukaShapes.pill)
                    .padding(start = 10.dp, end = 4.dp, top = 2.dp, bottom = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = stringResource(R.string.devtools_ai_user_element_prefix, attachedElementLabel),
                    color = colors.accent,
                    style = AiMonoSmallStyle,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = 220.dp),
                )
                Box(
                    modifier = Modifier
                        .size(24.dp)
                        .clip(CircleShape)
                        .clickable(role = Role.Button, onClick = onClearAttachedElement),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = YuukaIcons.Close,
                        contentDescription = stringResource(R.string.common_close),
                        tint = colors.accent,
                        modifier = Modifier.size(13.dp),
                    )
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(ComposerShape)
                .background(colors.surfaceSunken)
                .border(0.75.dp, colors.divider, ComposerShape)
                .padding(4.dp),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            val pickDesc = stringResource(R.string.devtools_ai_pick_element)
            val hasElement = attachedElementLabel != null
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(if (hasElement) colors.accentSoft else colors.surface)
                    .border(
                        0.75.dp,
                        if (hasElement) colors.accent.copy(alpha = 0.42f) else colors.divider,
                        CircleShape,
                    )
                    .clickable(role = Role.Button, onClick = onStartElementPicker)
                    .semantics { contentDescription = pickDesc },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = YuukaIcons.Crosshair,
                    contentDescription = null,
                    tint = if (hasElement) colors.accent else colors.textSecondary,
                    modifier = Modifier.size(17.dp),
                )
            }

            Box(
                modifier = Modifier
                    .weight(1f)
                    .defaultMinSize(minHeight = 36.dp)
                    .padding(horizontal = 4.dp, vertical = 7.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                if (draft.isEmpty()) {
                    Text(
                        text = stringResource(R.string.devtools_ai_input_placeholder),
                        color = colors.textMuted,
                        style = inputTextStyle,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                BasicTextField(
                    value = draft,
                    onValueChange = onDraftChange,
                    singleLine = false,
                    maxLines = 4,
                    textStyle = inputTextStyle.copy(color = colors.textPrimary),
                    cursorBrush = SolidColor(colors.accent),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(onSend = { onSend() }),
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            val canSend = draft.isNotBlank()
            val sendModifier = when {
                running -> Modifier.clickable(role = Role.Button, onClick = onCancelRun)
                canSend -> Modifier.clickable(role = Role.Button, onClick = onSend)
                else -> Modifier
            }
            val actionDesc = stringResource(if (running) R.string.devtools_ai_stop else R.string.devtools_ai_send)
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(
                        when {
                            running -> colors.danger
                            canSend -> colors.accent
                            else -> colors.surface
                        },
                    )
                    .border(
                        0.75.dp,
                        if (running || canSend) Color.Transparent else colors.divider,
                        CircleShape,
                    )
                    .then(sendModifier)
                    .semantics { contentDescription = actionDesc },
                contentAlignment = Alignment.Center,
            ) {
                if (running) {
                    Box(
                        modifier = Modifier
                            .size(12.dp)
                            .clip(RoundedCornerShape(3.dp))
                            .background(colors.onAccent),
                    )
                } else {
                    Icon(
                        imageVector = YuukaIcons.Send,
                        contentDescription = null,
                        tint = if (canSend) colors.onAccent else colors.textMuted,
                        modifier = Modifier.size(17.dp),
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DevToolsModelSwitcherDialog(
    profiles: List<AiProviderProfile>,
    activeProfile: AiProviderProfile,
    modelCache: MutableMap<String, List<String>>,
    onFetchModels: suspend (AiProviderProfile) -> Result<List<String>>,
    onSelectModel: (profileId: String, model: String) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val colors = LocalYuukaColors.current
    val scope = rememberCoroutineScope()
    var targetProfileId by remember(activeProfile.id) { mutableStateOf(activeProfile.id) }
    val targetProfile = profiles.firstOrNull { it.id == targetProfileId } ?: activeProfile
    val cacheKey = "${targetProfile.id}|${targetProfile.baseUrl}|${targetProfile.protocol.wireId}"
    var query by remember(cacheKey) { mutableStateOf("") }
    var fetching by remember { mutableStateOf(false) }
    var dialogToast by remember { mutableStateOf<String?>(null) }
    var dialogToastVersion by remember { mutableIntStateOf(0) }

    fun showDialogToast(msg: String) {
        dialogToast = msg
        dialogToastVersion++
    }

    LaunchedEffect(dialogToastVersion) {
        if (dialogToastVersion == 0) return@LaunchedEffect
        delay(3500L)
        dialogToast = null
    }

    suspend fun fetchFor(profile: AiProviderProfile, key: String, showErrors: Boolean) {
        if (fetching) return
        fetching = true
        val result = onFetchModels(profile)
        fetching = false
        result.onSuccess { list ->
            modelCache[key] = list
            if (showErrors && list.isEmpty()) {
                showDialogToast(context.getString(R.string.ai_models_no_models_found))
            }
        }.onFailure { err ->
            if (showErrors) {
                showDialogToast(err.message ?: context.getString(R.string.ai_models_no_models_found))
            }
        }
    }

    LaunchedEffect(cacheKey) {
        if (cacheKey !in modelCache) {
            fetchFor(targetProfile, cacheKey, showErrors = false)
        }
    }

    val preset = remember(targetProfile.presetId) { AiProviderPresets.byId(targetProfile.presetId) }
    val fetched = modelCache[cacheKey].orEmpty()
    val allModels = remember(targetProfile.model, preset, fetched) {
        (listOf(targetProfile.model) + preset.suggestedModels + fetched)
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
    }
    val needle = query.trim()
    val filteredModels = remember(allModels, needle) {
        if (needle.isEmpty()) allModels
        else allModels.filter { it.contains(needle, ignoreCase = true) }
    }
    val showCustomOption = needle.isNotEmpty() && allModels.none { it.equals(needle, ignoreCase = true) }

    GlassDialog(
        visible = true,
        onDismissRequest = onDismiss,
        maxWidth = 460.dp,
        toastMessage = dialogToast,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
        ) {
            Text(
                text = stringResource(R.string.devtools_ai_switch_model),
                color = colors.textPrimary,
                style = YuukaType.title,
                modifier = Modifier.weight(1f),
            )
            if (fetching) {
                CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    strokeWidth = 2.dp,
                    color = colors.accent,
                )
            }
            GlassButton(
                text = stringResource(
                    if (fetching) R.string.ai_models_fetching_models
                    else R.string.ai_models_fetch_models,
                ),
                onClick = { scope.launch { fetchFor(targetProfile, cacheKey, showErrors = true) } },
                tone = GlassButtonTone.Tonal,
                enabled = !fetching,
                leadingIcon = if (fetching) null else YuukaIcons.Refresh,
                compact = true,
            )
        }

        Spacer(Modifier.height(YuukaSpacing.sm))

        if (profiles.size > 1) {
            Text(
                text = stringResource(R.string.devtools_ai_provider_label),
                color = colors.textSecondary,
                style = YuukaType.caption,
            )
            Spacer(Modifier.height(YuukaSpacing.xs))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.xs),
                verticalArrangement = Arrangement.spacedBy(YuukaSpacing.xs),
            ) {
                profiles.forEach { profile ->
                    val selected = profile.id == targetProfile.id
                    Box(
                        modifier = Modifier
                            .clip(YuukaShapes.pill)
                            .background(if (selected) colors.accentSoft else colors.surfaceSunken)
                            .border(
                                0.75.dp,
                                if (selected) colors.accent else colors.divider,
                                YuukaShapes.pill,
                            )
                            .clickable(role = Role.Tab) { targetProfileId = profile.id }
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                    ) {
                        Text(
                            text = profile.name.ifBlank { profile.model },
                            color = if (selected) colors.accent else colors.textSecondary,
                            style = YuukaType.caption,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        } else {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.xs),
            ) {
                Text(
                    text = targetProfile.name.ifBlank { targetProfile.model },
                    color = colors.textSecondary,
                    style = YuukaType.caption,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                ValueChip(text = protocolChipLabel(targetProfile.protocol))
            }
        }

        Spacer(Modifier.height(YuukaSpacing.md))

        GlassSearchField(
            query = query,
            onQueryChange = { query = it },
            placeholder = stringResource(R.string.ai_models_model_placeholder),
        )

        Spacer(Modifier.height(YuukaSpacing.sm))

        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 300.dp),
        ) {
            if (showCustomOption) {
                item(key = "custom:$needle") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 46.dp)
                            .clip(YuukaShapes.control)
                            .clickable { onSelectModel(targetProfile.id, needle) }
                            .padding(horizontal = YuukaSpacing.sm, vertical = YuukaSpacing.sm),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
                    ) {
                        Icon(
                            imageVector = YuukaIcons.Plus,
                            contentDescription = null,
                            tint = colors.accent,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = stringResource(R.string.devtools_ai_use_custom_model, needle),
                            color = colors.accent,
                            style = YuukaType.label.copy(fontFamily = FontFamily.Monospace),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    HorizontalDivider(thickness = 0.5.dp, color = colors.divider)
                }
            }
            if (filteredModels.isEmpty() && !showCustomOption) {
                item(key = "empty") {
                    Text(
                        text = stringResource(R.string.ai_models_no_models_found),
                        color = colors.textSecondary,
                        style = YuukaType.body,
                        modifier = Modifier.padding(vertical = YuukaSpacing.lg),
                    )
                }
            } else {
                items(filteredModels, key = { it }) { id ->
                    val selected = targetProfile.id == activeProfile.id && id == activeProfile.model
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 46.dp)
                            .clip(YuukaShapes.control)
                            .background(if (selected) colors.accentSoft else Color.Transparent)
                            .clickable(role = Role.RadioButton) { onSelectModel(targetProfile.id, id) }
                            .padding(horizontal = YuukaSpacing.sm, vertical = YuukaSpacing.sm),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
                    ) {
                        Text(
                            text = id,
                            color = if (selected) colors.accent else colors.textPrimary,
                            style = YuukaType.label.copy(fontFamily = FontFamily.Monospace),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        if (selected) {
                            Icon(
                                imageVector = YuukaIcons.Check,
                                contentDescription = null,
                                tint = colors.accent,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                    HorizontalDivider(thickness = 0.5.dp, color = colors.divider)
                }
            }
        }

        Spacer(Modifier.height(YuukaSpacing.md))

        GlassButton(
            text = stringResource(R.string.common_close),
            onClick = onDismiss,
            tone = GlassButtonTone.Tonal,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun AiSessionHistoryDialog(
    sessions: List<DevToolsChatSessionState>,
    activeSessionId: String,
    onSelect: (String) -> Unit,
    onDelete: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = LocalYuukaColors.current
    GlassDialog(
        visible = true,
        onDismissRequest = onDismiss,
        maxWidth = 460.dp,
    ) {
        Text(
            text = stringResource(R.string.devtools_ai_history),
            color = colors.textPrimary,
            style = YuukaType.title,
        )

        Spacer(Modifier.height(YuukaSpacing.md))

        if (sessions.isEmpty()) {
            Text(
                text = stringResource(R.string.devtools_ai_history_empty),
                color = colors.textSecondary,
                style = YuukaType.body,
                modifier = Modifier.padding(vertical = YuukaSpacing.lg),
            )
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 340.dp),
            ) {
                items(sessions, key = { it.sessionId }) { item ->
                    val isCurrent = item.sessionId == activeSessionId
                    val title = item.displayTitle.ifBlank { stringResource(R.string.devtools_ai_session_untitled) }
                    val timeText = remember(item.updatedAt) {
                        SessionTimeFormatter.format(Instant.ofEpochMilli(item.updatedAt))
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 56.dp)
                            .clip(YuukaShapes.control)
                            .background(if (isCurrent) colors.accentSoft else Color.Transparent)
                            .clickable(role = Role.Button) { onSelect(item.sessionId) }
                            .padding(start = YuukaSpacing.sm, end = 2.dp, top = 8.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.xs),
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            Text(
                                text = title,
                                color = if (isCurrent) colors.accent else colors.textPrimary,
                                style = YuukaType.bodyMedium.copy(fontSize = 14.sp),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(
                                    text = stringResource(R.string.devtools_ai_session_turns, item.turnCount),
                                    color = colors.textMuted,
                                    style = YuukaType.caption,
                                )
                                Text(
                                    text = timeText,
                                    color = colors.textMuted,
                                    style = AiMonoSmallStyle,
                                )
                                if (isCurrent) {
                                    ValueChip(
                                        text = stringResource(R.string.devtools_ai_session_current),
                                        tint = colors.accentSoft,
                                        textColor = colors.accent,
                                    )
                                }
                            }
                        }
                        GlassIconActionButton(
                            icon = YuukaIcons.Trash,
                            contentDescription = stringResource(R.string.common_delete),
                            onClick = { onDelete(item.sessionId) },
                            iconSize = 16.dp,
                            tint = colors.danger,
                            modifier = Modifier.size(38.dp),
                        )
                    }
                    HorizontalDivider(thickness = 0.5.dp, color = colors.divider)
                }
            }
        }

        Spacer(Modifier.height(YuukaSpacing.md))

        GlassButton(
            text = stringResource(R.string.common_close),
            onClick = onDismiss,
            tone = GlassButtonTone.Tonal,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun protocolChipLabel(protocol: AiApiProtocol): String = when (protocol) {
    AiApiProtocol.OpenAiChat -> stringResource(R.string.ai_models_protocol_chat)
    AiApiProtocol.OpenAiResponses -> stringResource(R.string.ai_models_protocol_responses)
    AiApiProtocol.Anthropic -> stringResource(R.string.ai_models_protocol_anthropic)
}

private fun AgentMessage.shouldRender(): Boolean = when (this) {
    is AgentMessage.Assistant ->
        text.isNotBlank() ||
            reasoning.isNotBlank() ||
            error != null ||
            (isStreaming && toolCalls.isEmpty())
    is AgentMessage.User, is AgentMessage.Tool -> true
}

private fun AgentMessage.itemKey(): String = when (this) {
    is AgentMessage.User -> "u:$id"
    is AgentMessage.Assistant -> "a:$id"
    is AgentMessage.Tool -> "t:$id"
}

private fun parsePickedElementRef(json: String): Pair<String, String>? = runCatching {
    val obj = JSONObject(json)
    val selector = obj.optString("selector").trim()
    val tag = obj.optString("tag").trim().lowercase(Locale.ROOT)
    val id = obj.optString("id").trim()
    val firstClass = obj.optString("className")
        .trim()
        .split(Regex("\\s+"))
        .firstOrNull { it.isNotBlank() }
        .orEmpty()
    val label = buildString {
        append(tag.ifBlank { selector })
        if (id.isNotBlank()) append('#').append(id)
        if (firstClass.isNotBlank()) append('.').append(firstClass)
    }
    if (selector.isBlank() && label.isBlank()) null else label to selector
}.getOrNull()

private fun formatTokenCount(count: Int): String = when {
    count >= 1_000_000 -> String.format(Locale.US, "%.1fM", count / 1_000_000.0).replace(".0M", "M")
    count >= 1_000 -> String.format(Locale.US, "%.1fk", count / 1_000.0).replace(".0k", "k")
    else -> count.toString()
}
