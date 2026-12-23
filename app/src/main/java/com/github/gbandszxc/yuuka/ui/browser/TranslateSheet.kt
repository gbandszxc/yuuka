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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.github.gbandszxc.yuuka.R
import com.github.gbandszxc.yuuka.ai.translate.PageTranslateController
import com.github.gbandszxc.yuuka.ai.translate.TabTranslateState
import com.github.gbandszxc.yuuka.ai.translate.TranslateColorTheme
import com.github.gbandszxc.yuuka.ai.translate.TranslateDisplayMode
import com.github.gbandszxc.yuuka.ai.translate.TranslatePhase
import com.github.gbandszxc.yuuka.ai.translate.TranslateScope
import com.github.gbandszxc.yuuka.ai.translate.TranslateStylePreset
import com.github.gbandszxc.yuuka.ai.translate.TranslateTargetLang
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
import java.util.Locale

@Composable
fun TranslateSheet(
    visible: Boolean,
    progress: Animatable<Float, AnimationVector1D>,
    isCompactWidth: Boolean,
    isRouteInteractive: Boolean,
    hasAiProfile: Boolean,
    state: TabTranslateState,
    onStartOrResume: () -> Unit,
    onRetranslate: () -> Unit,
    onClear: () -> Unit,
    onSelectDisplayMode: (TranslateDisplayMode) -> Unit,
    onSelectStylePreset: (TranslateStylePreset) -> Unit,
    onSelectColorTheme: (TranslateColorTheme) -> Unit,
    onSelectScope: (TranslateScope) -> Unit,
    onToggleGlossaryPass: (Boolean) -> Unit,
    onSelectTargetLang: (TranslateTargetLang) -> Unit,
    onTranslateInput: () -> Unit,
    onAddGlossaryTerm: (source: String, target: String) -> Unit,
    onDeleteGlossaryTerm: (termId: String) -> Unit,
    onOpenAiModels: () -> Unit,
    onDismiss: () -> Unit,
) {
    BackHandler(enabled = visible && isRouteInteractive, onBack = onDismiss)
    GlassAnchoredSheet(
        visible = visible,
        onDismiss = { if (isRouteInteractive) onDismiss() },
        origin = TransformOrigin(0.5f, 0.96f),
        alignment = Alignment.BottomCenter,
        modifier = Modifier
            .browserToolSheetBounds(isCompactWidth)
            .heightIn(max = if (isCompactWidth) 640.dp else 680.dp),
        progress = progress,
    ) {
        TranslateSheetContent(
            hasAiProfile = hasAiProfile,
            state = state,
            onStartOrResume = onStartOrResume,
            onRetranslate = onRetranslate,
            onClear = onClear,
            onSelectDisplayMode = onSelectDisplayMode,
            onSelectStylePreset = onSelectStylePreset,
            onSelectColorTheme = onSelectColorTheme,
            onSelectScope = onSelectScope,
            onToggleGlossaryPass = onToggleGlossaryPass,
            onSelectTargetLang = onSelectTargetLang,
            onTranslateInput = onTranslateInput,
            onAddGlossaryTerm = onAddGlossaryTerm,
            onDeleteGlossaryTerm = onDeleteGlossaryTerm,
            onOpenAiModels = onOpenAiModels,
            onDismiss = onDismiss,
        )
    }
}

@Composable
private fun TranslateSheetContent(
    hasAiProfile: Boolean,
    state: TabTranslateState,
    onStartOrResume: () -> Unit,
    onRetranslate: () -> Unit,
    onClear: () -> Unit,
    onSelectDisplayMode: (TranslateDisplayMode) -> Unit,
    onSelectStylePreset: (TranslateStylePreset) -> Unit,
    onSelectColorTheme: (TranslateColorTheme) -> Unit,
    onSelectScope: (TranslateScope) -> Unit,
    onToggleGlossaryPass: (Boolean) -> Unit,
    onSelectTargetLang: (TranslateTargetLang) -> Unit,
    onTranslateInput: () -> Unit,
    onAddGlossaryTerm: (source: String, target: String) -> Unit,
    onDeleteGlossaryTerm: (termId: String) -> Unit,
    onOpenAiModels: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = LocalYuukaColors.current
    val modeOriginal = stringResource(R.string.ai_translate_mode_original)
    val modeBilingual = stringResource(R.string.ai_translate_mode_bilingual)
    val modeTranslated = stringResource(R.string.ai_translate_mode_translated)
    val scopeMain = stringResource(R.string.ai_translate_scope_main)
    val scopeFull = stringResource(R.string.ai_translate_scope_full)
    val styleColor = stringResource(R.string.ai_translate_style_color)
    val styleUnderline = stringResource(R.string.ai_translate_style_underline)
    val styleTint = stringResource(R.string.ai_translate_style_tint)

    val phaseText = when (state.phase) {
        TranslatePhase.Idle -> stringResource(R.string.ai_translate_phase_idle)
        TranslatePhase.Pass1 -> stringResource(R.string.ai_translate_phase_pass1)
        TranslatePhase.Pass2 -> if (state.totalCount > 0) {
            "${state.translatedCount}/${state.totalCount}"
        } else {
            stringResource(R.string.ai_translate_phase_pass2)
        }
        TranslatePhase.Ready -> if (state.totalCount > 0) {
            "${state.translatedCount}/${state.totalCount}"
        } else {
            stringResource(R.string.ai_translate_phase_ready)
        }
        TranslatePhase.Error -> stringResource(R.string.ai_translate_phase_error)
    }
    val phaseTint = when (state.phase) {
        TranslatePhase.Ready -> colors.success.copy(alpha = 0.16f)
        TranslatePhase.Pass1, TranslatePhase.Pass2 -> colors.accentSoft
        TranslatePhase.Error -> colors.dangerSoft
        TranslatePhase.Idle -> colors.surfaceElevated
    }
    val phaseTextColor = when (state.phase) {
        TranslatePhase.Ready -> colors.success
        TranslatePhase.Pass1, TranslatePhase.Pass2 -> colors.accent
        TranslatePhase.Error -> colors.danger
        TranslatePhase.Idle -> colors.textSecondary
    }
    val totalTokens = state.usage?.let { it.inputTokens + it.outputTokens + it.cacheReadTokens } ?: 0

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(YuukaSpacing.lg),
        verticalArrangement = Arrangement.spacedBy(YuukaSpacing.md),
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
                    imageVector = YuukaIcons.Language,
                    contentDescription = null,
                    tint = colors.accent,
                    modifier = Modifier.size(18.dp),
                )
            }
            Text(
                text = stringResource(R.string.ai_translate_title),
                color = colors.textPrimary,
                style = YuukaType.title,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            ValueChip(text = phaseText, tint = phaseTint, textColor = phaseTextColor)
            if (totalTokens > 0) {
                ValueChip(
                    text = stringResource(R.string.ai_translate_usage_tokens, formatCompactTokens(totalTokens)),
                )
            }
            Spacer(Modifier.weight(1f))
            GlassCircleButton(
                icon = YuukaIcons.Close,
                contentDescription = stringResource(R.string.common_close),
                onClick = onDismiss,
                size = 40.dp,
            )
        }

        if (!hasAiProfile) {
            GlassCard(
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(YuukaSpacing.xl),
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(YuukaSpacing.md),
                ) {
                    Icon(
                        imageVector = YuukaIcons.Ai,
                        contentDescription = null,
                        tint = colors.accent,
                        modifier = Modifier.size(30.dp),
                    )
                    Text(
                        text = stringResource(R.string.ai_translate_no_model),
                        color = colors.textPrimary,
                        style = YuukaType.bodyMedium,
                    )
                    GlassButton(
                        text = stringResource(R.string.ai_translate_configure_model),
                        leadingIcon = YuukaIcons.Settings,
                        onClick = onOpenAiModels,
                        modifier = Modifier.heightIn(min = 48.dp),
                    )
                }
            }
            return@Column
        }

        val errorMessage = state.error?.takeIf { it.isNotBlank() }
        if (state.phase == TranslatePhase.Error && errorMessage != null) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(YuukaShapes.control)
                    .background(colors.dangerSoft)
                    .padding(horizontal = YuukaSpacing.md, vertical = YuukaSpacing.sm),
            ) {
                Text(
                    text = errorMessage,
                    color = colors.danger,
                    style = YuukaType.caption,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        GlassSegmentedPill(
            options = TranslateDisplayMode.entries,
            selected = state.displayMode,
            labelOf = { mode ->
                when (mode) {
                    TranslateDisplayMode.Original -> modeOriginal
                    TranslateDisplayMode.Bilingual -> modeBilingual
                    TranslateDisplayMode.TranslatedOnly -> modeTranslated
                }
            },
            onSelect = onSelectDisplayMode,
            modifier = Modifier.fillMaxWidth(),
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
        ) {
            GlassSegmentedPill(
                options = TranslateScope.entries,
                selected = state.scope,
                labelOf = { scope ->
                    when (scope) {
                        TranslateScope.MainContent -> scopeMain
                        TranslateScope.FullPage -> scopeFull
                    }
                },
                onSelect = onSelectScope,
                modifier = Modifier.weight(1f),
            )
            Row(
                modifier = Modifier
                    .heightIn(min = 40.dp)
                    .clip(YuukaShapes.pill)
                    .background(if (state.useGlossaryPass) colors.accentSoft else colors.surfaceElevated)
                    .border(
                        width = 0.75.dp,
                        color = if (state.useGlossaryPass) colors.accent else colors.divider,
                        shape = YuukaShapes.pill,
                    )
                    .toggleable(
                        value = state.useGlossaryPass,
                        role = Role.Switch,
                        onValueChange = onToggleGlossaryPass,
                    )
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = if (state.useGlossaryPass) YuukaIcons.Check else YuukaIcons.Reader,
                    contentDescription = null,
                    tint = if (state.useGlossaryPass) colors.accent else colors.textSecondary,
                    modifier = Modifier.size(15.dp),
                )
                Text(
                    text = stringResource(R.string.ai_translate_glossary_first),
                    color = if (state.useGlossaryPass) colors.accent else colors.textSecondary,
                    style = YuukaType.label,
                    maxLines = 1,
                )
            }
        }

        LazyRow(
            modifier = Modifier.fillMaxWidth().selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
        ) {
            items(TranslateTargetLang.entries, key = { it.code }) { lang ->
                val selected = lang == state.targetLang
                Box(
                    modifier = Modifier
                        .heightIn(min = 40.dp)
                        .clip(YuukaShapes.pill)
                        .background(if (selected) colors.accentSoft else colors.surfaceElevated)
                        .border(0.75.dp, if (selected) colors.accent else colors.divider, YuukaShapes.pill)
                        .selectable(selected = selected, role = Role.RadioButton) {
                            onSelectTargetLang(lang)
                        }
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = stringResource(lang.labelRes),
                        color = if (selected) colors.accent else colors.textSecondary,
                        style = YuukaType.label,
                        maxLines = 1,
                    )
                }
            }
        }

        GlassSegmentedPill(
            options = TranslateStylePreset.entries,
            selected = state.stylePreset,
            labelOf = { preset ->
                when (preset) {
                    TranslateStylePreset.ColorText -> styleColor
                    TranslateStylePreset.Underline -> styleUnderline
                    TranslateStylePreset.SubtleTint -> styleTint
                }
            },
            onSelect = onSelectStylePreset,
            modifier = Modifier.fillMaxWidth(),
        )

        Row(
            modifier = Modifier.fillMaxWidth().selectableGroup(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
        ) {
            TranslateColorTheme.entries.forEach { theme ->
                val selected = theme == state.colorTheme
                val swatchColor = Color(if (colors.isDark) theme.previewDarkArgb else theme.previewLightArgb)
                val themeLabel = stringResource(theme.labelRes)
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .semantics { contentDescription = themeLabel }
                        .selectable(selected = selected, role = Role.RadioButton) {
                            onSelectColorTheme(theme)
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .size(30.dp)
                            .clip(CircleShape)
                            .then(
                                if (selected) {
                                    Modifier.border(2.dp, swatchColor, CircleShape)
                                } else {
                                    Modifier.border(0.75.dp, colors.divider, CircleShape)
                                },
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(20.dp)
                                .clip(CircleShape)
                                .background(swatchColor),
                        )
                    }
                }
            }
            Spacer(Modifier.weight(1f))
            ValueChip(
                text = stringResource(state.colorTheme.labelRes),
                tint = Color(if (colors.isDark) state.colorTheme.previewDarkArgb else state.colorTheme.previewLightArgb)
                    .copy(alpha = if (colors.isDark) 0.16f else 0.10f),
                textColor = Color(if (colors.isDark) state.colorTheme.previewDarkArgb else state.colorTheme.previewLightArgb),
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val isRunningOrDone = state.active || state.translatedCount > 0 || state.phase == TranslatePhase.Ready
            GlassButton(
                text = stringResource(
                    if (isRunningOrDone) R.string.ai_translate_action_retranslate else R.string.ai_translate_action_start,
                ),
                leadingIcon = if (isRunningOrDone) YuukaIcons.Refresh else YuukaIcons.Language,
                onClick = if (isRunningOrDone) onRetranslate else onStartOrResume,
                modifier = Modifier.weight(1f).heightIn(min = 48.dp),
            )
            GlassButton(
                text = stringResource(R.string.ai_translate_action_input),
                leadingIcon = if (state.inputTranslating) null else YuukaIcons.Edit,
                tone = GlassButtonTone.Tonal,
                enabled = !state.inputTranslating,
                onClick = onTranslateInput,
                modifier = Modifier.weight(1f).heightIn(min = 48.dp),
            )
            if (isRunningOrDone) {
                GlassCircleButton(
                    icon = YuukaIcons.Trash,
                    contentDescription = stringResource(R.string.common_clear),
                    onClick = onClear,
                    size = 44.dp,
                    tint = colors.dangerSoft,
                    iconTint = colors.danger,
                    shadowElevation = 2.dp,
                )
            }
        }

        if (state.inputTranslating || state.lastInputStatus != null) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.xs),
            ) {
                if (state.inputTranslating) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(14.dp),
                        strokeWidth = 2.dp,
                        color = colors.accent,
                    )
                }
                state.lastInputStatus?.let { status ->
                    val statusLabel = when (status) {
                        PageTranslateController.INPUT_STATUS_DONE -> stringResource(R.string.ai_translate_input_done)
                        PageTranslateController.INPUT_STATUS_NO_INPUT -> stringResource(R.string.ai_translate_input_missing)
                        PageTranslateController.INPUT_STATUS_ERROR -> stringResource(R.string.ai_translate_input_error)
                        else -> status
                    }
                    val statusTint = if (status == PageTranslateController.INPUT_STATUS_DONE) {
                        colors.success.copy(alpha = 0.16f)
                    } else {
                        colors.dangerSoft
                    }
                    val statusColor = if (status == PageTranslateController.INPUT_STATUS_DONE) {
                        colors.success
                    } else {
                        colors.danger
                    }
                    ValueChip(text = statusLabel, tint = statusTint, textColor = statusColor)
                }
            }
        }

        TranslateBriefAndGlossaryCard(
            state = state,
            onAddGlossaryTerm = onAddGlossaryTerm,
            onDeleteGlossaryTerm = onDeleteGlossaryTerm,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TranslateBriefAndGlossaryCard(
    state: TabTranslateState,
    onAddGlossaryTerm: (source: String, target: String) -> Unit,
    onDeleteGlossaryTerm: (termId: String) -> Unit,
) {
    val colors = LocalYuukaColors.current
    var expanded by rememberSaveable(state.tabId) { mutableStateOf(false) }
    var sourceInput by rememberSaveable(state.tabId) { mutableStateOf("") }
    var targetInput by rememberSaveable(state.tabId) { mutableStateOf("") }

    val brief = state.brief
    val userLowerKeys = remember(state.userGlossary) {
        state.userGlossary.mapTo(HashSet()) { it.sourceTerm.lowercase(Locale.ROOT) }
    }
    val aiOnlyGlossary = remember(brief, userLowerKeys) {
        brief?.glossary?.entries
            ?.filter { it.key.lowercase(Locale.ROOT) !in userLowerKeys }
            .orEmpty()
    }
    val totalGlossaryCount = state.userGlossary.size + aiOnlyGlossary.size

    fun submitTerm() {
        val src = sourceInput.trim()
        val dst = targetInput.trim()
        if (src.isEmpty() || dst.isEmpty()) return
        sourceInput = ""
        targetInput = ""
        onAddGlossaryTerm(src, dst)
    }

    GlassCard(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 52.dp)
                .clickable(role = Role.Button) { expanded = !expanded }
                .padding(horizontal = YuukaSpacing.lg, vertical = YuukaSpacing.md),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
        ) {
            Icon(
                imageVector = YuukaIcons.Reader,
                contentDescription = null,
                tint = colors.accent,
                modifier = Modifier.size(18.dp),
            )
            Text(
                text = stringResource(R.string.ai_translate_brief_title),
                color = colors.textPrimary,
                style = YuukaType.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            brief?.detectedLang?.takeIf { it.isNotBlank() }?.let { lang ->
                ValueChip(text = lang, tint = colors.accentSoft, textColor = colors.accent)
            }
            brief?.domainTone?.takeIf { it.isNotBlank() }?.let { tone ->
                ValueChip(text = tone)
            }
            if (totalGlossaryCount > 0) {
                ValueChip(text = totalGlossaryCount.toString())
            }
            Spacer(Modifier.weight(1f))
            Icon(
                imageVector = if (expanded) YuukaIcons.ChevronDown else YuukaIcons.ChevronRight,
                contentDescription = null,
                tint = colors.textMuted,
                modifier = Modifier.size(18.dp),
            )
        }

        if (expanded) {
            HorizontalDivider(color = colors.divider, thickness = 0.75.dp)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(YuukaSpacing.md),
                verticalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
            ) {
                brief?.keepOriginal?.takeIf { it.isNotEmpty() }?.let { keepList ->
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.xs),
                        verticalArrangement = Arrangement.spacedBy(YuukaSpacing.xs),
                    ) {
                        ValueChip(
                            text = stringResource(R.string.ai_translate_keep_original),
                            tint = colors.accentSoft,
                            textColor = colors.accent,
                        )
                        keepList.forEach { term ->
                            ValueChip(text = term)
                        }
                    }
                }

                if (aiOnlyGlossary.isNotEmpty()) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.xs),
                        verticalArrangement = Arrangement.spacedBy(YuukaSpacing.xs),
                    ) {
                        aiOnlyGlossary.forEach { (src, dst) ->
                            ValueChip(text = "$src → $dst")
                        }
                    }
                }

                state.userGlossary.forEach { entry ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(YuukaShapes.control)
                            .background(colors.surfaceElevated)
                            .padding(start = YuukaSpacing.md, end = YuukaSpacing.xs, top = 4.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "${entry.sourceTerm} → ${entry.targetTerm}",
                            color = colors.textPrimary,
                            style = YuukaType.label,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        GlassIconActionButton(
                            icon = YuukaIcons.Trash,
                            contentDescription = stringResource(R.string.common_delete),
                            onClick = { onDeleteGlossaryTerm(entry.id) },
                            iconSize = 16.dp,
                            tint = colors.danger,
                            modifier = Modifier.size(40.dp),
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.xs),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    GlassTextField(
                        value = sourceInput,
                        onValueChange = { sourceInput = it },
                        placeholder = stringResource(R.string.ai_translate_glossary_source),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                        modifier = Modifier.weight(1f),
                    )
                    GlassTextField(
                        value = targetInput,
                        onValueChange = { targetInput = it },
                        placeholder = stringResource(R.string.ai_translate_glossary_target),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { submitTerm() }),
                        modifier = Modifier.weight(1f),
                    )
                    GlassCircleButton(
                        icon = YuukaIcons.Plus,
                        contentDescription = stringResource(R.string.common_add),
                        enabled = sourceInput.isNotBlank() && targetInput.isNotBlank(),
                        onClick = ::submitTerm,
                        size = 42.dp,
                        tint = colors.accent,
                        iconTint = colors.onAccent,
                        shadowElevation = 2.dp,
                    )
                }
            }
        }
    }
}

private fun formatCompactTokens(tokens: Int): String =
    if (tokens < 1000) tokens.toString() else String.format(Locale.US, "%.1fk", tokens / 1000f)
