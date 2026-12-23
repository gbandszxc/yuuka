package com.github.gbandszxc.yuuka.ui.browser

import android.content.ClipData
import android.content.ClipboardManager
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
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
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.gbandszxc.yuuka.R
import com.github.gbandszxc.yuuka.ai.AiUsage
import com.github.gbandszxc.yuuka.ai.summary.SummaryCitation
import com.github.gbandszxc.yuuka.ai.summary.SummaryMode
import com.github.gbandszxc.yuuka.ai.summary.SummaryQaTurn
import com.github.gbandszxc.yuuka.ai.summary.TabSummaryState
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PageSummarySheet(
    visible: Boolean,
    progress: Animatable<Float, AnimationVector1D>,
    state: TabSummaryState?,
    hasConfiguredModel: Boolean,
    isRouteInteractive: Boolean,
    onSelectMode: (SummaryMode) -> Unit,
    onGenerate: () -> Unit,
    onCancel: () -> Unit,
    onCopy: (String) -> Unit,
    onJumpToCitation: (String) -> Unit,
    onAskFollowUp: (String) -> Unit,
    onOpenAiModels: () -> Unit,
    onOpenLink: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = LocalYuukaColors.current
    val compact = LocalConfiguration.current.screenWidthDp < 600
    val focusManager = LocalFocusManager.current
    var question by rememberSaveable { mutableStateOf("") }

    val selectedMode = state?.mode ?: SummaryMode.Auto
    val summaryText = state?.summaryMarkdown.orEmpty()
    val isSummaryStreaming = state?.isStreaming == true
    val isQaStreaming = state?.qaTurns?.any { it.isStreaming } == true
    val isAnyStreaming = isSummaryStreaming || isQaStreaming
    val hasContent = summaryText.isNotBlank() || state?.qaTurns?.isNotEmpty() == true
    val totalTokens = state?.usage?.totalTokens() ?: 0

    BackHandler(enabled = visible && isRouteInteractive, onBack = onDismiss)

    GlassAnchoredSheet(
        visible = visible,
        onDismiss = { if (isRouteInteractive) onDismiss() },
        origin = TransformOrigin(0.5f, 0.96f),
        alignment = Alignment.BottomCenter,
        modifier = Modifier
            .browserToolSheetBounds(compact)
            .heightIn(min = if (compact) 300.dp else 340.dp, max = if (compact) 640.dp else 680.dp),
        progress = progress,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    horizontal = if (compact) YuukaSpacing.md else YuukaSpacing.lg,
                    vertical = if (compact) YuukaSpacing.md else YuukaSpacing.lg,
                ),
            verticalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(30.dp)
                        .clip(CircleShape)
                        .background(colors.accentSoft),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = YuukaIcons.Ai,
                        contentDescription = null,
                        tint = colors.accent,
                        modifier = Modifier.size(16.dp),
                    )
                }
                Spacer(Modifier.width(YuukaSpacing.xs))
                Text(
                    text = stringResource(R.string.ai_summary_title),
                    color = colors.textPrimary,
                    style = YuukaType.title,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (summaryText.isNotBlank()) {
                    GlassIconActionButton(
                        icon = YuukaIcons.Copy,
                        contentDescription = stringResource(R.string.common_copy),
                        onClick = { onCopy(summaryText) },
                    )
                }
                if (hasConfiguredModel) {
                    GlassIconActionButton(
                        icon = if (isSummaryStreaming) YuukaIcons.Pause else YuukaIcons.Refresh,
                        contentDescription = stringResource(
                            if (isSummaryStreaming) R.string.common_stop else R.string.ai_summary_regenerate,
                        ),
                        tint = if (isSummaryStreaming) colors.danger else colors.textSecondary,
                        onClick = { if (isSummaryStreaming) onCancel() else onGenerate() },
                    )
                }
                GlassIconActionButton(
                    icon = YuukaIcons.Close,
                    contentDescription = stringResource(R.string.common_close),
                    onClick = onDismiss,
                )
            }

            if (hasConfiguredModel) {
                val modeLabels = SummaryMode.entries.associateWith { modeLabel(it) }
                GlassSegmentedPill(
                    options = SummaryMode.entries,
                    selected = selectedMode,
                    labelOf = modeLabels::getValue,
                    onSelect = onSelectMode,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            if (state != null && (state.url.isNotBlank() || totalTokens > 0 || summaryText.isNotBlank())) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.xs),
                    verticalArrangement = Arrangement.spacedBy(YuukaSpacing.xs),
                ) {
                    ValueChip(
                        text = modeLabel(state.detectedKind),
                        tint = colors.accentSoft,
                        textColor = colors.accent,
                    )
                    if (totalTokens > 0) {
                        ValueChip(
                            text = stringResource(R.string.ai_summary_tokens, formatSummaryTokenCount(totalTokens)),
                            tint = colors.surfaceSunken,
                            textColor = colors.textSecondary,
                        )
                    }
                }
            }

            HorizontalDivider(color = colors.divider, thickness = 0.75.dp)

            if (!hasConfiguredModel) {
                SummaryEmptyModelCard(onOpenAiModels = onOpenAiModels)
            } else {
                val scrollState = rememberScrollState()
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                        .verticalScroll(scrollState),
                    verticalArrangement = Arrangement.spacedBy(YuukaSpacing.md),
                ) {
                    state?.error?.let { errorMessage ->
                        SummaryErrorCard(
                            error = errorMessage,
                            onRetry = onGenerate,
                        )
                    }

                    when {
                        summaryText.isNotBlank() -> {
                            AiMarkdownContent(
                                markdown = summaryText,
                                onCopyCode = onCopy,
                                onOpenUrl = onOpenLink,
                            )
                            if (isSummaryStreaming) {
                                SummaryStreamingIndicator()
                            }
                            if (state != null && state.citations.isNotEmpty()) {
                                CitationJumpRow(
                                    citations = state.citations,
                                    onJump = { anchorId ->
                                        onJumpToCitation(anchorId)
                                        onDismiss()
                                    },
                                )
                            }
                        }

                        isSummaryStreaming -> {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = YuukaSpacing.xxl),
                                contentAlignment = Alignment.Center,
                            ) {
                                SummaryStreamingIndicator()
                            }
                        }

                        state?.error == null -> {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = YuukaSpacing.xl),
                                contentAlignment = Alignment.Center,
                            ) {
                                GlassButton(
                                    text = stringResource(R.string.ai_summary_generate),
                                    leadingIcon = YuukaIcons.Ai,
                                    onClick = onGenerate,
                                )
                            }
                        }
                    }

                    if (state != null && state.qaTurns.isNotEmpty()) {
                        HorizontalDivider(color = colors.divider, thickness = 0.75.dp)
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(YuukaSpacing.md),
                        ) {
                            state.qaTurns.forEach { turn ->
                                SummaryQaTurnCard(
                                    turn = turn,
                                    onCopy = onCopy,
                                    onOpenLink = onOpenLink,
                                    onJumpToCitation = { anchorId ->
                                        onJumpToCitation(anchorId)
                                        onDismiss()
                                    },
                                )
                            }
                        }
                    }
                }

                if (hasContent) {
                    val submitQuestion: () -> Unit = {
                        val trimmed = question.trim()
                        if (trimmed.isNotEmpty() && !isAnyStreaming) {
                            question = ""
                            focusManager.clearFocus()
                            onAskFollowUp(trimmed)
                        }
                    }
                    HorizontalDivider(color = colors.divider, thickness = 0.75.dp)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.xs),
                    ) {
                        GlassTextField(
                            value = question,
                            onValueChange = { question = it },
                            placeholder = stringResource(R.string.ai_summary_ask_placeholder),
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                            keyboardActions = KeyboardActions(onSend = { submitQuestion() }),
                            modifier = Modifier.weight(1f),
                        )
                        GlassCircleButton(
                            icon = if (isAnyStreaming) YuukaIcons.Pause else YuukaIcons.Send,
                            contentDescription = stringResource(
                                if (isAnyStreaming) R.string.common_stop else R.string.ai_summary_ask_send,
                            ),
                            onClick = { if (isAnyStreaming) onCancel() else submitQuestion() },
                            enabled = isAnyStreaming || question.isNotBlank(),
                            size = 42.dp,
                            tint = if (isAnyStreaming) colors.dangerSoft else colors.accent,
                            iconTint = if (isAnyStreaming) colors.danger else colors.onAccent,
                            shadowElevation = 4.dp,
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun ReaderSummaryCard(
    state: TabSummaryState?,
    hasConfiguredModel: Boolean,
    onGenerate: () -> Unit,
    onCancel: () -> Unit,
    onOpenFullSheet: () -> Unit,
    onOpenAiModels: () -> Unit,
    paperTextPrimary: Color,
    paperTextSecondary: Color,
    paperDivider: Color,
    modifier: Modifier = Modifier,
) {
    val baseColors = LocalYuukaColors.current
    val context = LocalContext.current
    val summaryText = state?.summaryMarkdown.orEmpty()
    val isStreaming = state?.isStreaming == true
    val hasSummary = summaryText.isNotBlank()
    var expanded by rememberSaveable { mutableStateOf(hasSummary || isStreaming) }

    val paperColors = remember(baseColors, paperTextPrimary, paperTextSecondary, paperDivider) {
        baseColors.copy(
            textPrimary = paperTextPrimary,
            textSecondary = paperTextSecondary,
            textMuted = paperTextSecondary.copy(alpha = 0.72f),
            divider = paperDivider,
            surface = Color.Transparent,
            surfaceSunken = paperDivider.copy(alpha = (paperDivider.alpha * 0.85f).coerceIn(0.06f, 0.14f)),
        )
    }

    val cardBg = paperDivider.copy(alpha = (paperDivider.alpha * 0.55f).coerceIn(0.05f, 0.12f))
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(YuukaShapes.card)
            .background(cardBg)
            .border(0.75.dp, paperDivider, YuukaShapes.card),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 48.dp)
                .clickable(role = Role.Button) { expanded = !expanded }
                .padding(horizontal = YuukaSpacing.md, vertical = YuukaSpacing.sm),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
        ) {
            Icon(
                imageVector = YuukaIcons.Ai,
                contentDescription = null,
                tint = baseColors.accent,
                modifier = Modifier.size(16.dp),
            )
            Text(
                text = stringResource(R.string.ai_summary_title),
                color = paperTextPrimary,
                style = YuukaType.label.copy(fontWeight = FontWeight.SemiBold),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (state != null && (hasSummary || isStreaming)) {
                ValueChip(
                    text = modeLabel(state.detectedKind),
                    tint = paperDivider,
                    textColor = paperTextSecondary,
                )
            }
            if (hasConfiguredModel && !hasSummary && !isStreaming) {
                Box(
                    modifier = Modifier
                        .clip(YuukaShapes.pill)
                        .background(baseColors.accentSoft)
                        .clickable(role = Role.Button) {
                            expanded = true
                            onGenerate()
                        }
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                ) {
                    Text(
                        text = stringResource(R.string.ai_summary_generate),
                        color = baseColors.accent,
                        style = YuukaType.caption.copy(fontWeight = FontWeight.Medium),
                        maxLines = 1,
                    )
                }
            } else {
                Icon(
                    imageVector = if (expanded) YuukaIcons.ChevronDown else YuukaIcons.ChevronRight,
                    contentDescription = stringResource(if (expanded) R.string.common_hide else R.string.common_show),
                    tint = paperTextSecondary,
                    modifier = Modifier.size(18.dp),
                )
            }
        }

        if (expanded) {
            HorizontalDivider(color = paperDivider, thickness = 0.75.dp)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(YuukaSpacing.md),
                verticalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
            ) {
                val errorMessage = state?.error
                when {
                    !hasConfiguredModel -> {
                        GlassButton(
                            text = stringResource(R.string.ai_summary_configure_model),
                            leadingIcon = YuukaIcons.Settings,
                            onClick = onOpenAiModels,
                            compact = true,
                        )
                    }

                    errorMessage != null -> {
                        Text(
                            text = errorMessage,
                            color = baseColors.danger,
                            style = YuukaType.caption,
                        )
                        GlassButton(
                            text = stringResource(R.string.common_retry),
                            onClick = onGenerate,
                            tone = GlassButtonTone.Tonal,
                            compact = true,
                        )
                    }

                    isStreaming && !hasSummary -> {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            CompositionLocalProvider(LocalYuukaColors provides paperColors) {
                                SummaryStreamingIndicator()
                            }
                            GlassButton(
                                text = stringResource(R.string.common_stop),
                                onClick = onCancel,
                                tone = GlassButtonTone.Danger,
                                compact = true,
                            )
                        }
                    }

                    hasSummary -> {
                        CompositionLocalProvider(LocalYuukaColors provides paperColors) {
                            AiMarkdownContent(
                                markdown = summaryText,
                                onCopyCode = { code ->
                                    context.getSystemService(ClipboardManager::class.java)
                                        ?.setPrimaryClip(ClipData.newPlainText("code", code))
                                },
                                onOpenUrl = { onOpenFullSheet() },
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (isStreaming) {
                                GlassButton(
                                    text = stringResource(R.string.common_stop),
                                    onClick = onCancel,
                                    tone = GlassButtonTone.Danger,
                                    compact = true,
                                )
                                Spacer(Modifier.width(YuukaSpacing.xs))
                            }
                            GlassButton(
                                text = stringResource(R.string.ai_summary_open_full),
                                leadingIcon = YuukaIcons.Expand,
                                onClick = onOpenFullSheet,
                                tone = GlassButtonTone.Tonal,
                                compact = true,
                            )
                        }
                    }

                    else -> {
                        GlassButton(
                            text = stringResource(R.string.ai_summary_generate),
                            leadingIcon = YuukaIcons.Ai,
                            onClick = onGenerate,
                            compact = true,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SummaryEmptyModelCard(onOpenAiModels: () -> Unit) {
    val colors = LocalYuukaColors.current
    GlassCard(
        modifier = Modifier.fillMaxWidth(),
        backgroundColor = colors.surfaceSunken.copy(alpha = 0.6f),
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
                text = stringResource(R.string.ai_summary_no_model),
                color = colors.textPrimary,
                style = YuukaType.bodyMedium,
            )
            GlassButton(
                text = stringResource(R.string.ai_summary_configure_model),
                leadingIcon = YuukaIcons.Settings,
                onClick = onOpenAiModels,
            )
        }
    }
}

@Composable
private fun SummaryErrorCard(error: String, onRetry: () -> Unit) {
    val colors = LocalYuukaColors.current
    GlassCard(
        modifier = Modifier.fillMaxWidth(),
        backgroundColor = colors.dangerSoft,
        contentPadding = PaddingValues(YuukaSpacing.md),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
        ) {
            Text(
                text = error,
                color = colors.danger,
                style = YuukaType.caption,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            GlassButton(
                text = stringResource(R.string.common_retry),
                onClick = onRetry,
                tone = GlassButtonTone.Tonal,
                compact = true,
            )
        }
    }
}

@Composable
private fun SummaryStreamingIndicator() {
    val colors = LocalYuukaColors.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
    ) {
        CircularProgressIndicator(
            color = colors.accent,
            strokeWidth = 2.dp,
            modifier = Modifier.size(16.dp),
        )
        Text(
            text = stringResource(R.string.ai_summary_streaming),
            color = colors.textSecondary,
            style = YuukaType.caption,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CitationJumpRow(
    citations: List<SummaryCitation>,
    onJump: (String) -> Unit,
) {
    val colors = LocalYuukaColors.current
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.xs),
        verticalArrangement = Arrangement.spacedBy(YuukaSpacing.xs),
    ) {
        citations.forEach { citation ->
            Row(
                modifier = Modifier
                    .clip(YuukaShapes.pill)
                    .background(colors.accentSoft)
                    .border(0.75.dp, colors.accent.copy(alpha = 0.25f), YuukaShapes.pill)
                    .clickable(role = Role.Button) { onJump(citation.anchorId) }
                    .padding(horizontal = 10.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Icon(
                    imageVector = YuukaIcons.Crosshair,
                    contentDescription = null,
                    tint = colors.accent,
                    modifier = Modifier.size(12.dp),
                )
                Text(
                    text = citation.label,
                    color = colors.accent,
                    style = YuukaType.caption.copy(fontSize = 11.5.sp, fontWeight = FontWeight.Medium),
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun SummaryQaTurnCard(
    turn: SummaryQaTurn,
    onCopy: (String) -> Unit,
    onOpenLink: (String) -> Unit,
    onJumpToCitation: (String) -> Unit,
) {
    val colors = LocalYuukaColors.current
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(YuukaSpacing.xs),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
        ) {
            Box(
                modifier = Modifier
                    .clip(YuukaShapes.control)
                    .background(colors.accentSoft)
                    .padding(horizontal = YuukaSpacing.md, vertical = YuukaSpacing.sm),
            ) {
                Text(
                    text = turn.question,
                    color = colors.textPrimary,
                    style = YuukaType.bodyMedium,
                )
            }
        }
        when {
            turn.error != null -> {
                Text(
                    text = turn.error,
                    color = colors.danger,
                    style = YuukaType.caption,
                )
            }

            turn.answer.isNotBlank() -> {
                AiMarkdownContent(
                    markdown = turn.answer,
                    onCopyCode = onCopy,
                    onOpenUrl = onOpenLink,
                )
                if (turn.isStreaming) {
                    SummaryStreamingIndicator()
                }
                if (turn.citations.isNotEmpty()) {
                    CitationJumpRow(
                        citations = turn.citations,
                        onJump = onJumpToCitation,
                    )
                }
            }

            turn.isStreaming -> SummaryStreamingIndicator()
        }
    }
}

@Composable
private fun modeLabel(mode: SummaryMode): String = stringResource(
    when (mode) {
        SummaryMode.Auto -> R.string.ai_summary_mode_auto
        SummaryMode.Article -> R.string.ai_summary_mode_article
        SummaryMode.Discussion -> R.string.ai_summary_mode_discussion
        SummaryMode.Terms -> R.string.ai_summary_mode_terms
    },
)

private fun AiUsage.totalTokens(): Int = inputTokens + outputTokens + cacheReadTokens

private fun formatSummaryTokenCount(count: Int): String = when {
    count >= 1_000_000 -> String.format(Locale.US, "%.1fM", count / 1_000_000.0).replace(".0M", "M")
    count >= 1_000 -> String.format(Locale.US, "%.1fk", count / 1_000.0).replace(".0k", "k")
    else -> count.toString()
}
