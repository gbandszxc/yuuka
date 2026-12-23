package com.github.gbandszxc.yuuka.ui.browser

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.gbandszxc.yuuka.R
import com.github.gbandszxc.yuuka.ai.summary.TabSummaryState
import com.github.gbandszxc.yuuka.plugin.ReaderArticle
import com.github.gbandszxc.yuuka.ui.components.GlassAnchoredOverlay
import com.github.gbandszxc.yuuka.ui.components.GlassButton
import com.github.gbandszxc.yuuka.ui.components.GlassButtonTone
import com.github.gbandszxc.yuuka.ui.components.GlassCapsule
import com.github.gbandszxc.yuuka.ui.components.GlassCircleButton
import com.github.gbandszxc.yuuka.ui.components.ValueChip
import com.github.gbandszxc.yuuka.ui.theme.LocalYuukaColors
import com.github.gbandszxc.yuuka.ui.theme.YuukaIcons
import com.github.gbandszxc.yuuka.ui.theme.YuukaShapes
import com.github.gbandszxc.yuuka.ui.theme.YuukaSpacing
import com.github.gbandszxc.yuuka.ui.theme.YuukaType
import com.github.gbandszxc.yuuka.ui.theme.yuukaTopSystemInsets

private enum class ReaderPaperTheme(
    val background: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val divider: Color,
    val swatch: Color,
) {
    Light(
        background = Color(0xFFFAFBFD),
        textPrimary = Color(0xFF1A1D24),
        textSecondary = Color(0xFF5A6475),
        divider = Color(0x180F172A),
        swatch = Color(0xFFFFFFFF),
    ),
    Sepia(
        background = Color(0xFFF3EBD8),
        textPrimary = Color(0xFF3E3022),
        textSecondary = Color(0xFF7A6652),
        divider = Color(0x223E3022),
        swatch = Color(0xFFEBDDC0),
    ),
    Graphite(
        background = Color(0xFF181A1F),
        textPrimary = Color(0xFFE5E9F0),
        textSecondary = Color(0xFF94A3B8),
        divider = Color(0x22FFFFFF),
        swatch = Color(0xFF22252C),
    ),
}

@Composable
fun ReaderOverlay(
    visible: Boolean,
    progress: Animatable<Float, AnimationVector1D>,
    loading: Boolean,
    article: ReaderArticle?,
    showAiSummary: Boolean = false,
    summaryState: TabSummaryState? = null,
    hasConfiguredAiModel: Boolean = false,
    onSummarize: () -> Unit = {},
    onCancelSummary: () -> Unit = {},
    onOpenFullSummary: () -> Unit = {},
    onOpenAiModels: () -> Unit = {},
    onDismiss: () -> Unit,
) {
    val colors = LocalYuukaColors.current
    var paperTheme by remember(colors.isDark) {
        mutableStateOf(if (colors.isDark) ReaderPaperTheme.Graphite else ReaderPaperTheme.Light)
    }
    var fontSizeSp by remember { mutableIntStateOf(18) }

    BackHandler(enabled = visible) {
        onDismiss()
    }

    GlassAnchoredOverlay(
        visible = visible,
        onDismiss = null,
        origin = TransformOrigin(0.5f, 0.9f),
        alignment = Alignment.Center,
        slideOffsetRatioY = 0.14f,
        collapsedScale = 0.88f,
        progress = progress,
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(paperTheme.background)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {},
                ),
        ) {
            when {
                loading -> {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator(color = colors.accent)
                    }
                }
                article == null -> {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(YuukaSpacing.md),
                        ) {
                            Icon(
                                imageVector = YuukaIcons.Reader,
                                contentDescription = null,
                                tint = paperTheme.textSecondary,
                                modifier = Modifier.size(40.dp),
                            )
                            Text(
                                text = stringResource(R.string.reader_unavailable),
                                color = paperTheme.textPrimary,
                                style = YuukaType.title,
                            )
                            GlassButton(
                                text = stringResource(R.string.common_close),
                                onClick = onDismiss,
                                tone = GlassButtonTone.Tonal,
                            )
                        }
                    }
                }
                else -> {
                    val paragraphs = remember(article.text) {
                        article.text
                            .split('\n')
                            .map { it.trim() }
                            .filter { it.isNotEmpty() }
                    }
                    SelectionContainer {
                        androidx.compose.foundation.lazy.LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            contentPadding = androidx.compose.foundation.layout.PaddingValues(
                                start = YuukaSpacing.xl,
                                end = YuukaSpacing.xl,
                                top = 78.dp,
                                bottom = YuukaSpacing.xxxl,
                            ),
                        ) {
                            item {
                                Column(
                                    modifier = Modifier
                                        .widthIn(max = 720.dp)
                                        .fillMaxWidth()
                                        .yuukaTopSystemInsets(),
                                ) {
                                    if (article.title.isNotBlank()) {
                                        Text(
                                            text = article.title,
                                            color = paperTheme.textPrimary,
                                            fontSize = (fontSizeSp + 7).sp,
                                            lineHeight = (fontSizeSp + 14).sp,
                                            fontWeight = FontWeight.Bold,
                                        )
                                        Spacer(Modifier.height(YuukaSpacing.md))
                                    }
                                    if (article.byline.isNotBlank()) {
                                        ValueChip(
                                            text = article.byline,
                                            tint = paperTheme.divider,
                                            textColor = paperTheme.textSecondary,
                                        )
                                        Spacer(Modifier.height(YuukaSpacing.md))
                                    }
                                    HorizontalDivider(color = paperTheme.divider, thickness = 0.75.dp)
                                    if (showAiSummary) {
                                        Spacer(Modifier.height(YuukaSpacing.md))
                                        ReaderSummaryCard(
                                            state = summaryState,
                                            hasConfiguredModel = hasConfiguredAiModel,
                                            onGenerate = onSummarize,
                                            onCancel = onCancelSummary,
                                            onOpenFullSheet = onOpenFullSummary,
                                            onOpenAiModels = onOpenAiModels,
                                            paperTextPrimary = paperTheme.textPrimary,
                                            paperTextSecondary = paperTheme.textSecondary,
                                            paperDivider = paperTheme.divider,
                                        )
                                    }
                                    Spacer(Modifier.height(YuukaSpacing.xl))
                                }
                            }
                            items(paragraphs.size) { index ->
                                Column(modifier = Modifier.widthIn(max = 720.dp).fillMaxWidth()) {
                                    Text(
                                        text = paragraphs[index],
                                        color = paperTheme.textPrimary,
                                        fontSize = fontSizeSp.sp,
                                        lineHeight = (fontSizeSp * 1.65f).sp,
                                    )
                                    Spacer(Modifier.height(YuukaSpacing.lg))
                                }
                            }
                        }
                    }
                }
            }

            Row(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .widthIn(max = 760.dp)
                    .fillMaxWidth()
                    .yuukaTopSystemInsets()
                    .padding(horizontal = YuukaSpacing.lg, vertical = YuukaSpacing.sm),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                GlassCircleButton(
                    icon = YuukaIcons.Close,
                    contentDescription = stringResource(R.string.reader_close_desc),
                    onClick = onDismiss,
                    size = 42.dp,
                )

                Row(
                    horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (showAiSummary) {
                        GlassCircleButton(
                            icon = YuukaIcons.Ai,
                            contentDescription = stringResource(R.string.reader_ai_summary_desc),
                            onClick = onOpenFullSummary,
                            size = 42.dp,
                        )
                    }
                    GlassCapsule(
                        tint = colors.glassStrong,
                        shadowElevation = 10.dp,
                        opticalSheen = true,
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .clip(YuukaShapes.pill)
                                    .clickable(
                                        enabled = fontSizeSp > 14,
                                        role = Role.Button,
                                    ) { fontSizeSp = (fontSizeSp - 2).coerceAtLeast(14) }
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                            ) {
                                Text(
                                    text = "A-",
                                    color = if (fontSizeSp > 14) colors.textPrimary else colors.textMuted,
                                    style = YuukaType.label,
                                )
                            }
                            Text(
                                text = "$fontSizeSp",
                                color = colors.textSecondary,
                                style = YuukaType.caption,
                                modifier = Modifier.padding(horizontal = 4.dp),
                            )
                            Box(
                                modifier = Modifier
                                    .clip(YuukaShapes.pill)
                                    .clickable(
                                        enabled = fontSizeSp < 28,
                                        role = Role.Button,
                                    ) { fontSizeSp = (fontSizeSp + 2).coerceAtMost(28) }
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                            ) {
                                Text(
                                    text = "A+",
                                    color = if (fontSizeSp < 28) colors.textPrimary else colors.textMuted,
                                    style = YuukaType.label,
                                )
                            }
                        }
                    }

                    GlassCapsule(
                        tint = colors.glassStrong,
                        shadowElevation = 10.dp,
                        opticalSheen = true,
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            ReaderPaperTheme.entries.forEach { theme ->
                                val selected = theme == paperTheme
                                Box(
                                    modifier = Modifier
                                        .size(24.dp)
                                        .clip(CircleShape)
                                        .background(theme.swatch)
                                        .border(
                                            width = if (selected) 2.dp else 1.dp,
                                            color = if (selected) colors.accent else colors.outline,
                                            shape = CircleShape,
                                        )
                                        .clickable(role = Role.RadioButton) { paperTheme = theme },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
