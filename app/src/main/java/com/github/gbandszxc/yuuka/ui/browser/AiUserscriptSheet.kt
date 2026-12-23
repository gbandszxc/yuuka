package com.github.gbandszxc.yuuka.ui.browser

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
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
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
import com.github.gbandszxc.yuuka.ai.AiUsage
import com.github.gbandszxc.yuuka.ai.userscript.AiUserscriptAgent
import com.github.gbandszxc.yuuka.ai.userscript.AiUserscriptMode
import com.github.gbandszxc.yuuka.ai.userscript.TabUserscriptAiState
import com.github.gbandszxc.yuuka.data.repository.AiConfigState
import com.github.gbandszxc.yuuka.ui.components.GlassAnchoredSheet
import com.github.gbandszxc.yuuka.ui.components.GlassButton
import com.github.gbandszxc.yuuka.ui.components.GlassButtonTone
import com.github.gbandszxc.yuuka.ui.components.GlassCard
import com.github.gbandszxc.yuuka.ui.components.GlassCircleButton
import com.github.gbandszxc.yuuka.ui.components.GlassIconActionButton
import com.github.gbandszxc.yuuka.ui.components.GlassSegmentedPill
import com.github.gbandszxc.yuuka.ui.components.GlassTextField
import com.github.gbandszxc.yuuka.ui.components.ValueChip
import com.github.gbandszxc.yuuka.ui.theme.LocalYuukaColors
import com.github.gbandszxc.yuuka.ui.theme.YuukaIcons
import com.github.gbandszxc.yuuka.ui.theme.YuukaShapes
import com.github.gbandszxc.yuuka.ui.theme.YuukaSpacing
import com.github.gbandszxc.yuuka.ui.theme.YuukaType
import com.github.gbandszxc.yuuka.userscript.UserscriptSummary
import com.github.gbandszxc.yuuka.userscript.UserscriptUrlMatcher
import java.util.Locale

private val UserscriptCodeStyle = TextStyle(
    fontFamily = FontFamily.Monospace,
    fontSize = 12.sp,
    lineHeight = 17.sp,
)

@OptIn(ExperimentalLayoutApi::class)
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
    onModeChange: (AiUserscriptMode) -> Unit,
    onPromptChange: (String) -> Unit,
    onSelectRepairScript: (String?) -> Unit,
    onEditableCodeChange: (String) -> Unit,
    onGenerate: () -> Unit,
    onCancel: () -> Unit,
    onPreview: () -> Unit,
    onInstall: () -> Unit,
    onClearDraft: () -> Unit,
    onOpenAiModels: () -> Unit,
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
                min = if (isCompactWidth) 360.dp else 400.dp,
                max = if (isCompactWidth) 660.dp else 720.dp,
            ),
        progress = progress,
    ) {
        val state = tabState ?: TabUserscriptAiState(tabId = tabId, url = pageUrl)
        val activeProfile = aiConfigState.profileFor(AiModelRole.Smart)
            ?: aiConfigState.profileFor(AiModelRole.Default)
        val pageHost = remember(pageUrl) { extractDisplayHost(pageUrl) }
        val (matchedScripts, otherScripts) = remember(installedScripts, pageUrl) {
            if (pageUrl.isBlank()) {
                emptyList<UserscriptSummary>() to installedScripts
            } else {
                installedScripts.partition { UserscriptUrlMatcher.matches(it.metadata, pageUrl) }
            }
        }
        var showOtherScripts by remember(tabId) { mutableStateOf(false) }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    horizontal = if (isCompactWidth) 12.dp else YuukaSpacing.lg,
                    vertical = if (isCompactWidth) 12.dp else YuukaSpacing.lg,
                ),
            verticalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
            ) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(YuukaShapes.chip)
                        .background(colors.accentSoft),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = YuukaIcons.Script,
                        contentDescription = null,
                        tint = colors.accent,
                        modifier = Modifier.size(18.dp),
                    )
                }
                Text(
                    text = stringResource(R.string.ai_userscript_title),
                    color = colors.textPrimary,
                    style = YuukaType.title,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (activeProfile != null) {
                    ValueChip(
                        text = activeProfile.model.ifBlank { activeProfile.name },
                        tint = colors.accentSoft,
                        textColor = colors.accent,
                        modifier = Modifier
                            .clip(YuukaShapes.pill)
                            .clickable(role = Role.Button, onClick = onOpenAiModels),
                    )
                }
                GlassCircleButton(
                    icon = YuukaIcons.Close,
                    contentDescription = stringResource(R.string.common_close),
                    onClick = onDismiss,
                    size = 40.dp,
                )
            }

            HorizontalDivider(color = colors.divider, thickness = 0.75.dp)

            if (activeProfile == null) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 240.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    GlassCard(
                        modifier = Modifier.fillMaxWidth(),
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
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                            Text(
                                text = stringResource(R.string.ai_userscript_no_model),
                                color = colors.textPrimary,
                                style = YuukaType.bodyMedium,
                            )
                            GlassButton(
                                text = stringResource(R.string.ai_userscript_open_models),
                                onClick = onOpenAiModels,
                                tone = GlassButtonTone.Primary,
                                leadingIcon = YuukaIcons.Settings,
                            )
                        }
                    }
                }
                return@GlassAnchoredSheet
            }

            Column(
                modifier = Modifier
                    .weight(1f, fill = false)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(YuukaSpacing.md),
            ) {
                val createLabel = stringResource(R.string.ai_userscript_mode_create)
                val repairLabel = stringResource(R.string.ai_userscript_mode_repair)
                GlassSegmentedPill(
                    options = AiUserscriptMode.entries,
                    selected = state.mode,
                    labelOf = { mode -> if (mode == AiUserscriptMode.Create) createLabel else repairLabel },
                    onSelect = onModeChange,
                    modifier = Modifier.fillMaxWidth(),
                )

                val totalTokens = state.usage?.let { it.inputTokens + it.outputTokens + it.cacheReadTokens } ?: 0
                if (pageHost.isNotBlank() || state.isRunning || totalTokens > 0) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.xs),
                        verticalArrangement = Arrangement.spacedBy(YuukaSpacing.xs),
                    ) {
                        if (pageHost.isNotBlank()) {
                            ValueChip(text = pageHost)
                        }
                        if (state.isRunning) {
                            StatusChip(label = localizedStatusMessage(state.statusMessage))
                        }
                        if (totalTokens > 0) {
                            ValueChip(
                                text = stringResource(
                                    R.string.ai_userscript_tokens_format,
                                    formatCompactTokens(totalTokens),
                                ),
                                tint = colors.surfaceSunken,
                                textColor = colors.textMuted,
                            )
                        }
                    }
                }

                when (state.mode) {
                    AiUserscriptMode.Create -> CreateModeSection(
                        prompt = state.prompt,
                        isRunning = state.isRunning,
                        onPromptChange = onPromptChange,
                        onGenerate = onGenerate,
                        onCancel = onCancel,
                    )
                    AiUserscriptMode.Repair -> RepairModeSection(
                        matchedScripts = matchedScripts,
                        otherScripts = otherScripts,
                        selectedScriptId = state.selectedRepairScriptId,
                        showOtherScripts = showOtherScripts,
                        onToggleOtherScripts = { showOtherScripts = !showOtherScripts },
                        prompt = state.prompt,
                        isRunning = state.isRunning,
                        onSelectScript = onSelectRepairScript,
                        onPromptChange = onPromptChange,
                        onRepair = onGenerate,
                        onCancel = onCancel,
                    )
                }

                state.error?.takeIf { it.isNotBlank() }?.let { err ->
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(YuukaShapes.control)
                            .background(colors.dangerSoft)
                            .padding(horizontal = YuukaSpacing.md, vertical = YuukaSpacing.sm),
                    ) {
                        Text(
                            text = err,
                            color = colors.danger,
                            style = YuukaType.caption,
                        )
                    }
                }

                val draft = state.draft
                if (draft != null || state.editableCode.isNotBlank()) {
                    HorizontalDivider(color = colors.divider, thickness = 0.75.dp)

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = stringResource(R.string.ai_userscript_draft_title),
                            color = colors.textPrimary,
                            style = YuukaType.title,
                            modifier = Modifier.weight(1f),
                        )
                        GlassIconActionButton(
                            icon = YuukaIcons.Trash,
                            contentDescription = stringResource(R.string.ai_userscript_clear_draft),
                            onClick = onClearDraft,
                            tint = colors.textMuted,
                        )
                    }

                    if (draft != null) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.xs),
                            verticalArrangement = Arrangement.spacedBy(YuukaSpacing.xs),
                        ) {
                            ValueChip(
                                text = draft.metadata.displayName(),
                                tint = colors.accentSoft,
                                textColor = colors.accent,
                            )
                            ValueChip(text = "v${draft.metadata.version}")
                            draft.metadata.matches.firstOrNull()?.let { matchRule ->
                                ValueChip(text = matchRule)
                            }
                            ValueChip(text = draft.metadata.runAt.wire)
                            if (draft.replacingScriptId != null) {
                                ValueChip(
                                    text = stringResource(R.string.ai_userscript_update_badge),
                                    tint = colors.warning.copy(alpha = 0.16f),
                                    textColor = colors.warning,
                                )
                            }
                        }

                        if (draft.summary.isNotBlank()) {
                            Text(
                                text = draft.summary,
                                color = colors.textSecondary,
                                style = YuukaType.caption,
                            )
                        }
                    }

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 160.dp, max = 260.dp)
                            .clip(YuukaShapes.control)
                            .background(colors.surfaceSunken)
                            .border(0.75.dp, colors.divider, YuukaShapes.control)
                            .verticalScroll(rememberScrollState())
                            .padding(YuukaSpacing.md),
                    ) {
                        BasicTextField(
                            value = state.editableCode,
                            onValueChange = onEditableCodeChange,
                            textStyle = UserscriptCodeStyle.copy(color = colors.textPrimary),
                            cursorBrush = SolidColor(colors.accent),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }

                    state.previewResult?.takeIf { it.isNotBlank() }?.let { res ->
                        ValueChip(
                            text = "${stringResource(R.string.ai_userscript_previewed)}: $res",
                            tint = colors.success.copy(alpha = 0.14f),
                            textColor = colors.success,
                        )
                    }

                    state.installedMessage?.takeIf { it.isNotBlank() }?.let { installed ->
                        ValueChip(
                            text = stringResource(R.string.ai_userscript_installed, installed),
                            tint = colors.success.copy(alpha = 0.14f),
                            textColor = colors.success,
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
                    ) {
                        GlassButton(
                            text = stringResource(R.string.ai_userscript_preview),
                            onClick = onPreview,
                            tone = GlassButtonTone.Tonal,
                            leadingIcon = YuukaIcons.MediaPlay,
                            enabled = !state.isRunning && state.editableCode.isNotBlank(),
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
                            tone = GlassButtonTone.Primary,
                            leadingIcon = YuukaIcons.Check,
                            enabled = !state.isRunning && state.editableCode.isNotBlank(),
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CreateModeSection(
    prompt: String,
    isRunning: Boolean,
    onPromptChange: (String) -> Unit,
    onGenerate: () -> Unit,
    onCancel: () -> Unit,
) {
    val templates = listOf(
        stringResource(R.string.ai_userscript_tpl_banner) to stringResource(R.string.ai_userscript_tpl_banner_prompt),
        stringResource(R.string.ai_userscript_tpl_price) to stringResource(R.string.ai_userscript_tpl_price_prompt),
        stringResource(R.string.ai_userscript_tpl_image) to stringResource(R.string.ai_userscript_tpl_image_prompt),
        stringResource(R.string.ai_userscript_tpl_width) to stringResource(R.string.ai_userscript_tpl_width_prompt),
    )

    Column(verticalArrangement = Arrangement.spacedBy(YuukaSpacing.sm)) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.xs),
            verticalArrangement = Arrangement.spacedBy(YuukaSpacing.xs),
        ) {
            templates.forEach { (label, text) ->
                TemplateChip(
                    label = label,
                    selected = prompt == text,
                    onClick = { onPromptChange(text) },
                )
            }
        }

        GlassTextField(
            value = prompt,
            onValueChange = onPromptChange,
            placeholder = stringResource(R.string.ai_userscript_prompt_hint),
            singleLine = false,
            maxLines = 4,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 84.dp),
        )

        GenerateActionButton(
            running = isRunning,
            enabled = prompt.isNotBlank(),
            actionLabel = stringResource(R.string.ai_userscript_generate),
            onAction = onGenerate,
            onCancel = onCancel,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RepairModeSection(
    matchedScripts: List<UserscriptSummary>,
    otherScripts: List<UserscriptSummary>,
    selectedScriptId: String?,
    showOtherScripts: Boolean,
    onToggleOtherScripts: () -> Unit,
    prompt: String,
    isRunning: Boolean,
    onSelectScript: (String?) -> Unit,
    onPromptChange: (String) -> Unit,
    onRepair: () -> Unit,
    onCancel: () -> Unit,
) {
    val colors = LocalYuukaColors.current
    Column(verticalArrangement = Arrangement.spacedBy(YuukaSpacing.sm)) {
        if (matchedScripts.isEmpty() && otherScripts.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(YuukaShapes.control)
                    .background(colors.surfaceSunken)
                    .padding(YuukaSpacing.md),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = stringResource(R.string.ai_userscript_no_scripts),
                    color = colors.textMuted,
                    style = YuukaType.label,
                )
            }
        } else {
            if (matchedScripts.isNotEmpty()) {
                Text(
                    text = stringResource(R.string.ai_userscript_matched_scripts),
                    color = colors.textSecondary,
                    style = YuukaType.caption,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.xs),
                    verticalArrangement = Arrangement.spacedBy(YuukaSpacing.xs),
                ) {
                    matchedScripts.forEach { script ->
                        ScriptSelectChip(
                            script = script,
                            selected = selectedScriptId == script.id,
                            onClick = { onSelectScript(script.id) },
                        )
                    }
                }
            }

            if (otherScripts.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp)
                        .clip(YuukaShapes.control)
                        .clickable(role = Role.Button, onClick = onToggleOtherScripts)
                        .padding(horizontal = YuukaSpacing.xs),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.xs),
                ) {
                    Icon(
                        imageVector = if (showOtherScripts) YuukaIcons.ChevronDown else YuukaIcons.ChevronRight,
                        contentDescription = null,
                        tint = colors.textMuted,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = stringResource(R.string.ai_userscript_other_scripts),
                        color = colors.textSecondary,
                        style = YuukaType.caption,
                    )
                    ValueChip(text = otherScripts.size.toString())
                }
                if (showOtherScripts || matchedScripts.isEmpty()) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.xs),
                        verticalArrangement = Arrangement.spacedBy(YuukaSpacing.xs),
                    ) {
                        otherScripts.forEach { script ->
                            ScriptSelectChip(
                                script = script,
                                selected = selectedScriptId == script.id,
                                onClick = { onSelectScript(script.id) },
                            )
                        }
                    }
                }
            }
        }

        GlassTextField(
            value = prompt,
            onValueChange = onPromptChange,
            placeholder = stringResource(R.string.ai_userscript_repair_note_hint),
            singleLine = false,
            maxLines = 3,
            modifier = Modifier.fillMaxWidth(),
        )

        GenerateActionButton(
            running = isRunning,
            enabled = !selectedScriptId.isNullOrBlank(),
            actionLabel = stringResource(R.string.ai_userscript_repair),
            onAction = onRepair,
            onCancel = onCancel,
        )
    }
}

@Composable
private fun GenerateActionButton(
    running: Boolean,
    enabled: Boolean,
    actionLabel: String,
    onAction: () -> Unit,
    onCancel: () -> Unit,
) {
    if (running) {
        GlassButton(
            text = stringResource(R.string.ai_userscript_stop),
            onClick = onCancel,
            tone = GlassButtonTone.Danger,
            leadingIcon = YuukaIcons.Close,
            modifier = Modifier.fillMaxWidth(),
        )
    } else {
        GlassButton(
            text = actionLabel,
            onClick = onAction,
            tone = GlassButtonTone.Primary,
            leadingIcon = YuukaIcons.Ai,
            enabled = enabled,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun TemplateChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val colors = LocalYuukaColors.current
    Row(
        modifier = Modifier
            .defaultMinSize(minHeight = 36.dp)
            .clip(YuukaShapes.pill)
            .background(if (selected) colors.accentSoft else colors.surfaceElevated)
            .border(
                0.75.dp,
                if (selected) colors.accent.copy(alpha = 0.45f) else colors.divider,
                YuukaShapes.pill,
            )
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            color = if (selected) colors.accent else colors.textPrimary,
            style = YuukaType.caption,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun ScriptSelectChip(
    script: UserscriptSummary,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val colors = LocalYuukaColors.current
    Row(
        modifier = Modifier
            .defaultMinSize(minHeight = 40.dp)
            .clip(YuukaShapes.control)
            .background(if (selected) colors.accentSoft else colors.surfaceElevated)
            .border(
                0.75.dp,
                if (selected) colors.accent else colors.divider,
                YuukaShapes.control,
            )
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(
            imageVector = YuukaIcons.Code,
            contentDescription = null,
            tint = if (selected) colors.accent else colors.textSecondary,
            modifier = Modifier.size(14.dp),
        )
        Text(
            text = script.metadata.displayName(),
            color = if (selected) colors.accent else colors.textPrimary,
            style = YuukaType.label,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        ValueChip(
            text = "v${script.metadata.version}",
            tint = colors.surfaceSunken,
            textColor = colors.textMuted,
        )
    }
}

@Composable
private fun StatusChip(label: String) {
    val colors = LocalYuukaColors.current
    Row(
        modifier = Modifier
            .clip(YuukaShapes.pill)
            .background(colors.accentSoft)
            .padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CircularProgressIndicator(
            modifier = Modifier.size(12.dp),
            strokeWidth = 1.6.dp,
            color = colors.accent,
        )
        Spacer(Modifier.width(6.dp))
        Text(
            text = label,
            color = colors.accent,
            style = YuukaType.caption,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun localizedStatusMessage(raw: String): String = when (raw) {
    AiUserscriptAgent.STATUS_INSPECTING -> stringResource(R.string.ai_userscript_status_inspecting)
    AiUserscriptAgent.STATUS_LOADING_SCRIPT -> stringResource(R.string.ai_userscript_status_loading_script)
    AiUserscriptAgent.STATUS_GENERATING, "" -> stringResource(R.string.ai_userscript_status_generating)
    "get_page_state" -> stringResource(R.string.ai_userscript_status_page_state)
    "query_dom" -> stringResource(R.string.ai_userscript_status_query_dom)
    "read_content" -> stringResource(R.string.ai_userscript_status_read_content)
    else -> raw
}

private fun formatCompactTokens(count: Int): String = when {
    count >= 1_000_000 -> String.format(Locale.US, "%.1fM", count / 1_000_000.0).replace(".0M", "M")
    count >= 1_000 -> String.format(Locale.US, "%.1fk", count / 1_000.0).replace(".0k", "k")
    else -> count.toString()
}
