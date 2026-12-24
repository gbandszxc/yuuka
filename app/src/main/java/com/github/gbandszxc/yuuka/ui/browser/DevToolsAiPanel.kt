package com.github.gbandszxc.yuuka.ui.browser

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.github.gbandszxc.yuuka.R
import com.github.gbandszxc.yuuka.ai.AiProviderProfile
import com.github.gbandszxc.yuuka.ai.AiUsage
import com.github.gbandszxc.yuuka.ai.DevToolsTabAiState
import com.github.gbandszxc.yuuka.ai.JsApprovalDecision
import com.github.gbandszxc.yuuka.ai.JsApprovalMode
import com.github.gbandszxc.yuuka.ai.PendingJsApproval
import com.github.gbandszxc.yuuka.ai.approvalMode
import com.github.gbandszxc.yuuka.ai.hasOtherSavedSessions
import com.github.gbandszxc.yuuka.ai.historySessions
import com.github.gbandszxc.yuuka.ai.pendingApproval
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
    val session = tabState?.activeSession
    val activeSessionId = session?.sessionId ?: "empty"
    val messages = session?.messages.orEmpty()
    val running = session?.running == true
    val approvalMode = session?.approvalMode ?: JsApprovalMode.Ask
    val pendingApproval = session?.pendingApproval
    val attachedElementLabel = session?.attachedElementLabel?.takeIf { it.isNotBlank() }
    val pendingImages = session?.pendingImages.orEmpty()

    LaunchedEffect(pickedElementJson) {
        val raw = pickedElementJson ?: return@LaunchedEffect
        if (raw.isNotBlank()) {
            parsePickedElementRef(raw)?.let { (label, selector) ->
                onAttachElement(label, selector)
            }
        }
        onClearPickedElementJson()
    }

    AiAgentChatScaffold(
        tabId = tabId,
        activeSessionId = activeSessionId,
        profiles = aiConfigState.profiles,
        activeProfile = aiConfigState.activeProfile,
        messages = messages,
        running = running,
        totalUsage = session?.totalUsage ?: AiUsage(),
        historySessions = tabState?.historySessions.orEmpty().map {
            AiSessionHistoryItem(
                sessionId = it.sessionId,
                title = it.displayTitle,
                turnCount = it.turnCount,
                updatedAt = it.updatedAt,
            )
        },
        hasOtherSavedSessions = tabState?.hasOtherSavedSessions == true,
        canNewChat = messages.isNotEmpty() || running || pendingImages.isNotEmpty(),
        attachedElementLabel = attachedElementLabel,
        pendingImages = pendingImages,
        placeholder = stringResource(R.string.devtools_ai_input_placeholder),
        unconfiguredMessage = stringResource(R.string.devtools_ai_unconfigured),
        onSendMessage = onSendMessage,
        onCancelRun = onCancelRun,
        onClearAttachedElement = onClearAttachedElement,
        onStartElementPicker = onStartElementPicker,
        onAttachImage = onAttachImage,
        onAttachScreenshot = onAttachScreenshot,
        onRemovePendingImage = onRemovePendingImage,
        onNewSession = onNewSession,
        onSelectSession = onSelectSession,
        onDeleteSession = onDeleteSession,
        onSelectModel = onSelectModel,
        onFetchModels = onFetchModels,
        onOpenAiModels = onOpenAiModels,
        onOpenUrl = onOpenUrl,
        onShowToast = onShowToast,
        showHeaderDivider = true,
        scrollTriggerKey = pendingApproval != null,
        headerExtraChip = {
            JsApprovalModeChip(
                approvalMode = approvalMode,
                onToggle = {
                    val next = if (approvalMode == JsApprovalMode.Ask) {
                        JsApprovalMode.AutoAllowSession
                    } else {
                        JsApprovalMode.Ask
                    }
                    onSetApprovalMode(next)
                },
            )
        },
        emptyContent = {
            AiQuickActionsGrid(
                pageHost = pageHost,
                hasAttachedElement = attachedElementLabel != null,
                onSendPrompt = onSendMessage,
            )
        },
        bottomAccessory = {
            if (pendingApproval != null) {
                AiApprovalCard(
                    approval = pendingApproval,
                    onDecision = { decision -> onRespondApproval(pendingApproval.toolCallId, decision) },
                )
            }
        },
        modifier = modifier.heightIn(min = 240.dp),
    )
}

@Composable
private fun JsApprovalModeChip(
    approvalMode: JsApprovalMode,
    onToggle: () -> Unit,
) {
    val colors = LocalYuukaColors.current
    val isAutoAllow = approvalMode == JsApprovalMode.AutoAllowSession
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
            .clickable(role = Role.Button, onClick = onToggle)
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
