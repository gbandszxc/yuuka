package com.github.gbandszxc.yuuka.ui.browser

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.gbandszxc.yuuka.R
import com.github.gbandszxc.yuuka.ai.AgentMessage
import com.github.gbandszxc.yuuka.ai.AiProviderProfile
import com.github.gbandszxc.yuuka.ai.AiUsage
import com.github.gbandszxc.yuuka.ai.DevToolsChatSessionState
import com.github.gbandszxc.yuuka.ai.JsApprovalDecision
import com.github.gbandszxc.yuuka.ai.JsApprovalMode
import com.github.gbandszxc.yuuka.ai.PendingJsApproval
import com.github.gbandszxc.yuuka.data.repository.AiConfigState
import com.github.gbandszxc.yuuka.ui.components.GlassButton
import com.github.gbandszxc.yuuka.ui.components.GlassButtonTone
import com.github.gbandszxc.yuuka.ui.components.GlassCard
import com.github.gbandszxc.yuuka.ui.components.GlassDialog
import com.github.gbandszxc.yuuka.ui.components.GlassTextField
import com.github.gbandszxc.yuuka.ui.components.ValueChip
import com.github.gbandszxc.yuuka.ui.theme.LocalYuukaColors
import com.github.gbandszxc.yuuka.ui.theme.LocalYuukaMotion
import com.github.gbandszxc.yuuka.ui.theme.YuukaIcons
import com.github.gbandszxc.yuuka.ui.theme.YuukaShapes
import com.github.gbandszxc.yuuka.ui.theme.YuukaSpacing
import com.github.gbandszxc.yuuka.ui.theme.YuukaType
import java.util.Locale
import org.json.JSONObject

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

private val AssistantBubbleShape = RoundedCornerShape(
    topStart = 16.dp,
    topEnd = 16.dp,
    bottomStart = 5.dp,
    bottomEnd = 16.dp,
)

private sealed interface AiContentBlock {
    data class Text(val value: String) : AiContentBlock
    data class Code(val language: String, val value: String) : AiContentBlock
}

@Composable
internal fun DevToolsAiPanel(
    aiConfigState: AiConfigState,
    session: DevToolsChatSessionState?,
    tabId: String,
    pickedElementJson: String?,
    onClearPickedElementJson: () -> Unit,
    onAttachElement: (label: String, selector: String) -> Unit,
    onClearAttachedElement: () -> Unit,
    onStartElementPicker: () -> Unit,
    onSendMessage: (String) -> Unit,
    onCancelRun: () -> Unit,
    onRespondApproval: (toolCallId: String, decision: JsApprovalDecision) -> Unit,
    onSetApprovalMode: (JsApprovalMode) -> Unit,
    onSelectProfile: (String) -> Unit,
    onClearSession: () -> Unit,
    onOpenAiModels: () -> Unit,
    onShowToast: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var draft by rememberSaveable(tabId) { mutableStateOf("") }
    var modelPickerOpen by remember { mutableStateOf(false) }
    val expandedReasoning = remember(tabId) { mutableStateMapOf<String, Boolean>() }
    val expandedTools = remember(tabId) { mutableStateMapOf<String, Boolean>() }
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

    val lastMsg = visibleMessages.lastOrNull()
    val lastContentLen = when (lastMsg) {
        is AgentMessage.Assistant -> lastMsg.text.length + lastMsg.reasoning.length + (lastMsg.error?.length ?: 0)
        is AgentMessage.Tool -> lastMsg.output.length
        is AgentMessage.User -> lastMsg.text.length
        null -> 0
    }

    LaunchedEffect(tabId, visibleMessages.size, lastContentLen, pendingApproval != null) {
        if (visibleMessages.isEmpty()) return@LaunchedEffect
        val lastIndex = visibleMessages.lastIndex
        val isStreamingTail = lastMsg is AgentMessage.Assistant && lastMsg.isStreaming
        if (isStreamingTail) {
            listState.scrollToItem(lastIndex)
        } else {
            listState.animateScrollToItem(lastIndex)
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

    if (modelPickerOpen && aiConfigState.profiles.size > 1) {
        AiModelPickerDialog(
            profiles = aiConfigState.profiles,
            activeProfileId = activeProfile?.id,
            onSelect = { id ->
                modelPickerOpen = false
                onSelectProfile(id)
            },
            onOpenSettings = {
                modelPickerOpen = false
                onOpenAiModels()
            },
            onDismiss = { modelPickerOpen = false },
        )
    }

    Column(
        modifier = modifier.fillMaxWidth().heightIn(min = 240.dp),
        verticalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
    ) {
        AiHeaderStrip(
            activeProfile = activeProfile,
            hasMultipleProfiles = aiConfigState.profiles.size > 1,
            totalUsage = totalUsage,
            approvalMode = approvalMode,
            canClearSession = messages.isNotEmpty() || running,
            onModelClick = {
                if (aiConfigState.profiles.size > 1) {
                    modelPickerOpen = true
                } else {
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
            onNewChat = onClearSession,
            onOpenSettings = onOpenAiModels,
        )

        if (activeProfile == null) {
            Box(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentAlignment = Alignment.Center,
            ) {
                AiUnconfiguredCard(onOpenSettings = onOpenAiModels)
            }
        } else if (visibleMessages.isEmpty()) {
            Box(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentAlignment = Alignment.Center,
            ) {
                AiQuickActionsGrid(
                    hasAttachedElement = attachedElementLabel != null,
                    onSendPrompt = onSendMessage,
                )
            }
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(vertical = YuukaSpacing.xs),
                verticalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
            ) {
                items(visibleMessages, key = { it.itemKey() }) { message ->
                    when (message) {
                        is AgentMessage.User -> AiUserBubble(message)
                        is AgentMessage.Assistant -> AiAssistantBubble(
                            message = message,
                            reasoningExpanded = expandedReasoning[message.id] == true,
                            onToggleReasoning = {
                                expandedReasoning[message.id] = !(expandedReasoning[message.id] ?: false)
                            },
                            onCopy = ::copyText,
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
    hasMultipleProfiles: Boolean,
    totalUsage: AiUsage,
    approvalMode: JsApprovalMode,
    canClearSession: Boolean,
    onModelClick: () -> Unit,
    onToggleApprovalMode: () -> Unit,
    onNewChat: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val colors = LocalYuukaColors.current
    val totalPromptTokens = totalUsage.inputTokens + totalUsage.cacheReadTokens
    val isAutoAllow = approvalMode == JsApprovalMode.AutoAllowSession

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.xs),
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .horizontalScroll(rememberScrollState()),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.xs),
        ) {
            val modelLabel = activeProfile?.let { it.name.ifBlank { it.model } }
                ?: stringResource(R.string.devtools_ai_switch_model)
            val modelDesc = stringResource(R.string.devtools_ai_switch_model)
            Box(
                modifier = Modifier
                    .defaultMinSize(minHeight = 40.dp)
                    .clip(YuukaShapes.pill)
                    .clickable(
                        onClickLabel = modelDesc,
                        role = Role.Button,
                        onClick = onModelClick,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Row(
                    modifier = Modifier
                        .clip(YuukaShapes.pill)
                        .background(colors.accentSoft)
                        .border(0.75.dp, colors.accent.copy(alpha = 0.35f), YuukaShapes.pill)
                        .padding(horizontal = 9.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(YuukaIcons.MotionWave, null, tint = colors.accent, modifier = Modifier.size(13.dp))
                    Text(
                        text = modelLabel,
                        color = colors.accent,
                        style = YuukaType.caption,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.widthIn(max = 128.dp),
                    )
                    if (hasMultipleProfiles) {
                        Icon(YuukaIcons.ChevronRight, null, tint = colors.accent, modifier = Modifier.size(12.dp))
                    }
                }
            }

            if (totalPromptTokens > 0) {
                val formatted = formatTokenCount(totalPromptTokens)
                if (totalUsage.cacheReadTokens > 0) {
                    val pct = ((totalUsage.cacheReadTokens * 100L) / totalPromptTokens).toInt().coerceIn(0, 100)
                    ValueChip(
                        text = stringResource(R.string.devtools_ai_cache_hit, formatted, pct),
                        tint = colors.success.copy(alpha = 0.14f),
                        textColor = colors.success,
                    )
                } else {
                    ValueChip(text = formatted)
                }
            }

            val approvalLabel = stringResource(
                if (isAutoAllow) R.string.devtools_ai_js_mode_auto else R.string.devtools_ai_js_mode_ask,
            )
            Box(
                modifier = Modifier
                    .defaultMinSize(minHeight = 40.dp)
                    .clip(YuukaShapes.pill)
                    .clickable(role = Role.Button, onClick = onToggleApprovalMode),
                contentAlignment = Alignment.Center,
            ) {
                Row(
                    modifier = Modifier
                        .clip(YuukaShapes.pill)
                        .background(if (isAutoAllow) colors.warning.copy(alpha = 0.16f) else colors.surfaceElevated)
                        .border(
                            0.75.dp,
                            if (isAutoAllow) colors.warning.copy(alpha = 0.45f) else colors.divider,
                            YuukaShapes.pill,
                        )
                        .padding(horizontal = 9.dp, vertical = 5.dp),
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
                    )
                }
            }
        }

        AiHeaderIconButton(
            icon = YuukaIcons.Plus,
            contentDescription = stringResource(R.string.devtools_ai_new_chat),
            enabled = canClearSession,
            onClick = onNewChat,
        )
        AiHeaderIconButton(
            icon = YuukaIcons.Settings,
            contentDescription = stringResource(R.string.devtools_ai_open_settings),
            onClick = onOpenSettings,
        )
    }
}

@Composable
private fun AiHeaderIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
) {
    val colors = LocalYuukaColors.current
    val clickModifier = if (enabled) {
        Modifier.clickable(role = Role.Button, onClick = onClick)
    } else {
        Modifier
    }
    Box(
        modifier = Modifier
            .size(40.dp)
            .clip(CircleShape)
            .then(clickModifier),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(32.dp)
                .clip(CircleShape)
                .background(colors.surfaceElevated)
                .border(0.75.dp, colors.divider, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = if (enabled) colors.textPrimary else colors.textMuted,
                modifier = Modifier.size(15.dp),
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
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(colors.accentSoft),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = YuukaIcons.MotionWave,
                    contentDescription = null,
                    tint = colors.accent,
                    modifier = Modifier.size(22.dp),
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
    hasAttachedElement: Boolean,
    onSendPrompt: (String) -> Unit,
) {
    val errorsLabel = stringResource(R.string.devtools_ai_quick_errors)
    val errorsPrompt = stringResource(R.string.devtools_ai_quick_errors_prompt)
    val networkLabel = stringResource(R.string.devtools_ai_quick_network)
    val networkPrompt = stringResource(R.string.devtools_ai_quick_network_prompt)
    val layoutLabel = stringResource(R.string.devtools_ai_quick_layout)
    val layoutPrompt = stringResource(R.string.devtools_ai_quick_layout_prompt)
    val elementLabel = stringResource(R.string.devtools_ai_quick_element)
    val elementPrompt = stringResource(R.string.devtools_ai_quick_element_prompt)

    Column(
        modifier = Modifier.fillMaxWidth().widthIn(max = 420.dp),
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

@Composable
private fun AiQuickActionChip(
    icon: ImageVector,
    label: String,
    highlighted: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalYuukaColors.current
    Row(
        modifier = modifier
            .defaultMinSize(minHeight = 48.dp)
            .clip(YuukaShapes.control)
            .background(if (highlighted) colors.accentSoft else colors.surfaceElevated)
            .border(
                0.75.dp,
                if (highlighted) colors.accent.copy(alpha = 0.45f) else colors.divider,
                YuukaShapes.control,
            )
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = YuukaSpacing.md, vertical = YuukaSpacing.sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (highlighted) colors.accent else colors.textSecondary,
            modifier = Modifier.size(16.dp),
        )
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
                .border(0.75.dp, colors.accent.copy(alpha = 0.28f), UserBubbleShape)
                .padding(horizontal = YuukaSpacing.md, vertical = YuukaSpacing.sm),
            verticalArrangement = Arrangement.spacedBy(YuukaSpacing.xs),
        ) {
            if (!message.pickedElementLabel.isNullOrBlank()) {
                Box(
                    modifier = Modifier
                        .clip(YuukaShapes.pill)
                        .background(colors.surface.copy(alpha = if (colors.isDark) 0.55f else 0.72f))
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
                    style = YuukaType.body,
                )
            }
        }
    }
}

@Composable
private fun AiAssistantBubble(
    message: AgentMessage.Assistant,
    reasoningExpanded: Boolean,
    onToggleReasoning: () -> Unit,
    onCopy: (String) -> Unit,
) {
    val colors = LocalYuukaColors.current
    Column(
        modifier = Modifier.fillMaxWidth().padding(end = 20.dp),
        verticalArrangement = Arrangement.spacedBy(YuukaSpacing.xs),
    ) {
        if (message.reasoning.isNotBlank()) {
            val reasoningLabel = stringResource(
                if (message.isStreaming && message.text.isBlank()) {
                    R.string.devtools_ai_thinking
                } else {
                    R.string.devtools_ai_thought
                },
            )
            Column(verticalArrangement = Arrangement.spacedBy(YuukaSpacing.xs)) {
                Row(
                    modifier = Modifier
                        .clip(YuukaShapes.pill)
                        .background(colors.surfaceElevated)
                        .border(0.75.dp, colors.divider, YuukaShapes.pill)
                        .clickable(role = Role.Button, onClick = onToggleReasoning)
                        .padding(horizontal = 9.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(
                        imageVector = YuukaIcons.MotionWave,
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
            val blocks = remember(message.text) { parseAiContentBlocks(message.text) }
            val codeBg = colors.surfaceSunken
            val codeColor = colors.accent
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(AssistantBubbleShape)
                    .background(colors.surfaceElevated)
                    .border(0.75.dp, colors.divider, AssistantBubbleShape)
                    .padding(horizontal = YuukaSpacing.md, vertical = YuukaSpacing.sm),
                verticalArrangement = Arrangement.spacedBy(YuukaSpacing.xs),
            ) {
                blocks.forEach { block ->
                    when (block) {
                        is AiContentBlock.Text -> {
                            val formatted = remember(block.value, codeBg, codeColor) {
                                buildInlineMarkdown(block.value, codeBg, codeColor)
                            }
                            SelectionContainer {
                                Text(
                                    text = formatted,
                                    color = colors.textPrimary,
                                    style = YuukaType.body,
                                )
                            }
                        }
                        is AiContentBlock.Code -> AiCodeBlock(
                            language = block.language,
                            code = block.value,
                            onCopy = onCopy,
                        )
                    }
                }
                if (!message.isStreaming) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                    ) {
                        Row(
                            modifier = Modifier
                                .clip(YuukaShapes.pill)
                                .clickable(role = Role.Button) { onCopy(message.text) }
                                .padding(horizontal = 6.dp, vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(
                                imageVector = YuukaIcons.Copy,
                                contentDescription = stringResource(R.string.devtools_ai_copy),
                                tint = colors.textMuted,
                                modifier = Modifier.size(13.dp),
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
                    .clip(YuukaShapes.control)
                    .background(colors.dangerSoft)
                    .border(0.75.dp, colors.danger.copy(alpha = 0.35f), YuukaShapes.control)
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
private fun AiCodeBlock(
    language: String,
    code: String,
    onCopy: (String) -> Unit,
) {
    val colors = LocalYuukaColors.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(YuukaShapes.chip)
            .background(colors.surfaceSunken)
            .border(0.75.dp, colors.divider, YuukaShapes.chip),
    ) {
        if (language.isNotBlank() || code.isNotBlank()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = YuukaSpacing.sm, end = 4.dp, top = 4.dp, bottom = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = language,
                    color = colors.textMuted,
                    style = AiMonoSmallStyle,
                    maxLines = 1,
                    modifier = Modifier.weight(1f),
                )
                Box(
                    modifier = Modifier
                        .clip(YuukaShapes.pill)
                        .clickable(role = Role.Button) { onCopy(code) }
                        .padding(4.dp),
                ) {
                    Icon(
                        imageVector = YuukaIcons.Copy,
                        contentDescription = stringResource(R.string.devtools_ai_copy),
                        tint = colors.textMuted,
                        modifier = Modifier.size(13.dp),
                    )
                }
            }
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = YuukaSpacing.sm, vertical = 6.dp),
        ) {
            SelectionContainer {
                Text(
                    text = code,
                    color = colors.textPrimary,
                    style = AiMonoStyle,
                )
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
            .clip(AssistantBubbleShape)
            .background(colors.surfaceElevated)
            .border(0.75.dp, colors.divider, AssistantBubbleShape)
            .padding(horizontal = YuukaSpacing.md, vertical = 10.dp),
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
            .clip(YuukaShapes.control)
            .background(colors.surfaceElevated)
            .border(0.75.dp, borderColor, YuukaShapes.control),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 38.dp)
                .clickable(role = Role.Button, onClick = onToggle)
                .padding(horizontal = YuukaSpacing.sm, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(statusColor),
            )
            Text(
                text = message.toolName,
                color = colors.textPrimary,
                style = AiMonoStyle.copy(fontWeight = FontWeight.SemiBold),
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
            ValueChip(text = "${message.durationMs}ms")
            Icon(
                imageVector = YuukaIcons.ChevronRight,
                contentDescription = null,
                tint = colors.textMuted,
                modifier = Modifier
                    .size(14.dp)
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
                        .padding(start = YuukaSpacing.sm, top = YuukaSpacing.sm, bottom = YuukaSpacing.sm, end = 36.dp),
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
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.xs),
        ) {
            val pickDesc = stringResource(R.string.devtools_ai_pick_element)
            val hasElement = attachedElementLabel != null
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .clickable(role = Role.Button, onClick = onStartElementPicker)
                    .semantics { contentDescription = pickDesc },
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(if (hasElement) colors.accentSoft else colors.surfaceElevated)
                        .border(
                            0.75.dp,
                            if (hasElement) colors.accent.copy(alpha = 0.45f) else colors.divider,
                            CircleShape,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = YuukaIcons.Crosshair,
                        contentDescription = null,
                        tint = if (hasElement) colors.accent else colors.textSecondary,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }

            GlassTextField(
                value = draft,
                onValueChange = onDraftChange,
                placeholder = stringResource(R.string.devtools_ai_input_placeholder),
                singleLine = false,
                maxLines = 3,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { onSend() }),
                modifier = Modifier.weight(1f),
            )

            val canSend = draft.isNotBlank()
            val sendModifier = when {
                running -> Modifier.clickable(role = Role.Button, onClick = onCancelRun)
                canSend -> Modifier.clickable(role = Role.Button, onClick = onSend)
                else -> Modifier
            }
            val actionDesc = stringResource(if (running) R.string.devtools_ai_stop else R.string.devtools_ai_send)
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .then(sendModifier)
                    .semantics { contentDescription = actionDesc },
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(
                            when {
                                running -> colors.danger
                                canSend -> colors.accent
                                else -> colors.surfaceElevated
                            },
                        )
                        .border(
                            0.75.dp,
                            if (running || canSend) Color.Transparent else colors.divider,
                            CircleShape,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    if (running) {
                        Box(
                            modifier = Modifier
                                .size(13.dp)
                                .clip(RoundedCornerShape(3.dp))
                                .background(colors.onAccent),
                        )
                    } else {
                        Icon(
                            imageVector = YuukaIcons.Send,
                            contentDescription = null,
                            tint = if (canSend) colors.onAccent else colors.textMuted,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AiModelPickerDialog(
    profiles: List<AiProviderProfile>,
    activeProfileId: String?,
    onSelect: (String) -> Unit,
    onOpenSettings: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = LocalYuukaColors.current
    GlassDialog(visible = true, onDismissRequest = onDismiss) {
        Column(verticalArrangement = Arrangement.spacedBy(YuukaSpacing.md)) {
            Text(
                text = stringResource(R.string.devtools_ai_switch_model),
                color = colors.textPrimary,
                style = YuukaType.title,
            )
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 320.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(YuukaSpacing.xs),
            ) {
                profiles.forEach { profile ->
                    val selected = profile.id == activeProfileId
                    val displayName = profile.name.ifBlank { profile.model }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp)
                            .clip(YuukaShapes.control)
                            .background(if (selected) colors.accentSoft else colors.surfaceElevated)
                            .border(
                                0.75.dp,
                                if (selected) colors.accent else colors.divider,
                                YuukaShapes.control,
                            )
                            .clickable(role = Role.RadioButton) { onSelect(profile.id) }
                            .padding(horizontal = YuukaSpacing.md, vertical = YuukaSpacing.sm),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
                    ) {
                        Text(
                            text = displayName,
                            color = if (selected) colors.accent else colors.textPrimary,
                            style = YuukaType.bodyMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        if (profile.name.isNotBlank() && profile.name != profile.model) {
                            ValueChip(
                                text = profile.model,
                                modifier = Modifier.widthIn(max = 150.dp),
                            )
                        }
                        if (selected) {
                            Icon(
                                imageVector = YuukaIcons.Check,
                                contentDescription = null,
                                tint = colors.accent,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
            ) {
                GlassButton(
                    text = stringResource(R.string.devtools_ai_open_settings),
                    onClick = onOpenSettings,
                    modifier = Modifier.weight(1f),
                    tone = GlassButtonTone.Tonal,
                )
                GlassButton(
                    text = stringResource(R.string.common_close),
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f),
                    tone = GlassButtonTone.Primary,
                )
            }
        }
    }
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

private fun parseAiContentBlocks(raw: String): List<AiContentBlock> {
    val lines = raw.split('\n')
    val blocks = mutableListOf<AiContentBlock>()
    val textBuf = StringBuilder()
    val codeBuf = StringBuilder()
    var inCode = false
    var codeLang = ""

    fun flushText() {
        val text = textBuf.toString().trim('\n')
        textBuf.clear()
        if (text.isNotEmpty()) blocks.add(AiContentBlock.Text(text))
    }

    fun flushCode() {
        val code = codeBuf.toString().trimEnd('\n')
        codeBuf.clear()
        if (code.isNotEmpty() || inCode) blocks.add(AiContentBlock.Code(codeLang, code))
    }

    for (line in lines) {
        val trimmed = line.trimStart()
        if (trimmed.startsWith("```")) {
            if (inCode) {
                flushCode()
                inCode = false
                codeLang = ""
            } else {
                flushText()
                inCode = true
                codeLang = trimmed.removePrefix("```").trim()
            }
        } else if (inCode) {
            if (codeBuf.isNotEmpty()) codeBuf.append('\n')
            codeBuf.append(line)
        } else {
            if (textBuf.isNotEmpty()) textBuf.append('\n')
            textBuf.append(line)
        }
    }
    if (inCode) flushCode() else flushText()
    return blocks
}

private fun buildInlineMarkdown(
    text: String,
    codeBg: Color,
    codeColor: Color,
): AnnotatedString = buildAnnotatedString {
    var i = 0
    while (i < text.length) {
        when {
            text[i] == '`' -> {
                val close = text.indexOf('`', startIndex = i + 1)
                if (close > i + 1) {
                    withStyle(
                        SpanStyle(
                            fontFamily = FontFamily.Monospace,
                            fontSize = 12.5.sp,
                            color = codeColor,
                            background = codeBg,
                        ),
                    ) {
                        append(text.substring(i + 1, close))
                    }
                    i = close + 1
                } else {
                    append(text[i])
                    i++
                }
            }
            text.startsWith("**", startIndex = i) -> {
                val close = text.indexOf("**", startIndex = i + 2)
                if (close > i + 2) {
                    withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) {
                        append(text.substring(i + 2, close))
                    }
                    i = close + 2
                } else {
                    append("**")
                    i += 2
                }
            }
            else -> {
                append(text[i])
                i++
            }
        }
    }
}
