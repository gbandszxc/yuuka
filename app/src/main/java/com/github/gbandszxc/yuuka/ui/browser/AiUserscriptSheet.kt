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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.gbandszxc.yuuka.R
import com.github.gbandszxc.yuuka.ai.AiModelRole
import com.github.gbandszxc.yuuka.ai.AiProviderProfile
import com.github.gbandszxc.yuuka.ai.AiUsage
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
    val colors = LocalYuukaColors.current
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
        val session = tabState?.activeSession
        val activeSessionId = session?.sessionId ?: "empty"
        val pageHost = remember(pageUrl) { extractDisplayHost(pageUrl) }
        val messages = session?.messages.orEmpty()
        val running = session?.running == true
        val pendingImages = session?.pendingImages.orEmpty()
        val previewActive = tabState?.previewActive == true
        val previewError = tabState?.previewError?.takeIf { it.isNotBlank() }
        val draft = session?.draft
        val editableCode = session?.editableCode.orEmpty()
        val targetRepairId = session?.targetRepairScriptId
        val targetRepairName = session?.targetRepairScriptName?.takeIf { it.isNotBlank() }
            ?: targetRepairId?.let { id -> installedScripts.firstOrNull { it.id == id }?.metadata?.displayName() }

        var repairPickerOpen by remember { mutableStateOf(false) }
        var codeExpanded by rememberSaveable(tabId, activeSessionId) { mutableStateOf(false) }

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

            AiAgentChatScaffold(
                tabId = tabId,
                activeSessionId = activeSessionId,
                profiles = aiConfigState.profiles,
                activeProfile = activeProfile,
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
                canNewChat = messages.isNotEmpty() || running || pendingImages.isNotEmpty() || draft != null,
                attachedElementLabel = session?.attachedElementLabel?.takeIf { it.isNotBlank() },
                pendingImages = pendingImages,
                placeholder = stringResource(R.string.ai_userscript_input_placeholder),
                unconfiguredMessage = stringResource(R.string.ai_userscript_no_model),
                onSendMessage = onSendMessage,
                onCancelRun = onCancel,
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
                scrollTriggerKey = draft != null || previewActive || previewError != null,
                headerExtraChip = {
                    if (targetRepairName != null) {
                        Row(
                            modifier = Modifier
                                .height(34.dp)
                                .clip(YuukaShapes.pill)
                                .background(colors.warning.copy(alpha = 0.14f))
                                .border(0.75.dp, colors.warning.copy(alpha = 0.4f), YuukaShapes.pill)
                                .clickable(role = Role.Button) { repairPickerOpen = true }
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
                                    .clickable(role = Role.Button) { onSelectRepairScript(null, null) },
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
                    } else if (installedScripts.isNotEmpty()) {
                        Row(
                            modifier = Modifier
                                .height(34.dp)
                                .clip(YuukaShapes.pill)
                                .background(colors.surface)
                                .border(0.75.dp, colors.divider, YuukaShapes.pill)
                                .clickable(role = Role.Button) { repairPickerOpen = true }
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
                },
                emptyContent = {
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
                },
                bottomAccessory = {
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
                },
                modifier = Modifier.weight(1f),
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
