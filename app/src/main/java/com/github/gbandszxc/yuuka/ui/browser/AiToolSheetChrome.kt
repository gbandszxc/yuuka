package com.github.gbandszxc.yuuka.ui.browser

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.gbandszxc.yuuka.R
import com.github.gbandszxc.yuuka.ui.components.GlassButton
import com.github.gbandszxc.yuuka.ui.components.GlassCard
import com.github.gbandszxc.yuuka.ui.components.GlassIconActionButton
import com.github.gbandszxc.yuuka.ui.theme.LocalYuukaColors
import com.github.gbandszxc.yuuka.ui.theme.LocalYuukaMotion
import com.github.gbandszxc.yuuka.ui.theme.YuukaIcons
import com.github.gbandszxc.yuuka.ui.theme.YuukaShapes
import com.github.gbandszxc.yuuka.ui.theme.YuukaSpacing
import com.github.gbandszxc.yuuka.ui.theme.YuukaType

@Composable
internal fun AiSheetHeader(
    icon: ImageVector,
    title: String,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    badge: (@Composable () -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
) {
    val colors = LocalYuukaColors.current
    Row(
        modifier = modifier.fillMaxWidth().heightIn(min = 38.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.xs),
    ) {
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
        ) {
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clip(YuukaShapes.chip)
                    .background(colors.accentSoft),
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
                text = title,
                color = colors.textPrimary,
                style = YuukaType.title,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            badge?.invoke()
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            actions()
            GlassIconActionButton(
                icon = YuukaIcons.Close,
                contentDescription = stringResource(R.string.common_close),
                onClick = onDismiss,
                iconSize = 18.dp,
                tint = colors.textSecondary,
                modifier = Modifier.size(36.dp),
            )
        }
    }
}

@Composable
internal fun AiSheetDividerOrProgress(
    active: Boolean,
    progress: Float? = null,
    modifier: Modifier = Modifier,
) {
    val colors = LocalYuukaColors.current
    if (!active) {
        HorizontalDivider(
            modifier = modifier.fillMaxWidth(),
            color = colors.divider,
            thickness = 0.5.dp,
        )
        return
    }
    if (progress != null) {
        val animated by animateFloatAsState(
            targetValue = progress.coerceIn(0.04f, 1f),
            animationSpec = LocalYuukaMotion.current.effectsTween(220),
            label = "ai-sheet-progress",
        )
        LinearProgressIndicator(
            progress = { animated },
            color = colors.accent,
            trackColor = colors.accentSoft,
            strokeCap = StrokeCap.Round,
            drawStopIndicator = {},
            modifier = modifier.fillMaxWidth().height(2.5.dp),
        )
    } else {
        LinearProgressIndicator(
            color = colors.accent,
            trackColor = colors.accentSoft,
            strokeCap = StrokeCap.Round,
            modifier = modifier.fillMaxWidth().height(2.5.dp),
        )
    }
}

@Composable
internal fun <T> AiCompactSegment(
    options: List<T>,
    selected: T,
    labelOf: (T) -> String,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalYuukaColors.current
    val motion = LocalYuukaMotion.current
    val selectedIndex = options.indexOf(selected).coerceAtLeast(0)

    BoxWithConstraints(
        modifier = modifier
            .height(34.dp)
            .clip(YuukaShapes.pill)
            .background(colors.surfaceSunken)
            .border(0.5.dp, colors.divider, YuukaShapes.pill)
            .padding(3.dp),
    ) {
        val count = options.size.coerceAtLeast(1)
        val segmentWidth = maxWidth / count
        val offsetX by animateDpAsState(
            targetValue = segmentWidth * selectedIndex,
            animationSpec = motion.pillSlideSpring(),
            label = "ai-compact-segment",
        )

        Box(
            modifier = Modifier
                .offset { IntOffset(offsetX.roundToPx(), 0) }
                .width(segmentWidth)
                .height(28.dp)
                .shadow(1.5.dp, YuukaShapes.pill, clip = false)
                .clip(YuukaShapes.pill)
                .background(if (colors.isDark) colors.surfaceElevated else colors.surface),
        )

        Row(
            modifier = Modifier.fillMaxSize(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            options.forEach { option ->
                val isSelected = option == selected
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(28.dp)
                        .clip(YuukaShapes.pill)
                        .selectable(
                            selected = isSelected,
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            role = Role.Tab,
                        ) { onSelect(option) },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = labelOf(option),
                        color = if (isSelected) colors.textPrimary else colors.textSecondary,
                        style = YuukaType.caption.copy(
                            fontSize = 12.5.sp,
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
internal fun AiCompactOptionRow(
    label: String,
    modifier: Modifier = Modifier,
    content: @Composable RowScope.() -> Unit,
) {
    val colors = LocalYuukaColors.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 44.dp)
            .padding(horizontal = YuukaSpacing.md, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
    ) {
        Text(
            text = label,
            color = colors.textSecondary,
            style = YuukaType.label,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.weight(1f))
        content()
    }
}

@Composable
internal fun AiUnconfiguredCard(
    icon: ImageVector,
    message: String,
    buttonText: String,
    onConfigure: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalYuukaColors.current
    GlassCard(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(YuukaSpacing.xl),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(YuukaSpacing.md),
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(YuukaShapes.chip)
                    .background(colors.accentSoft),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = colors.accent,
                    modifier = Modifier.size(20.dp),
                )
            }
            Text(
                text = message,
                color = colors.textPrimary,
                style = YuukaType.bodyMedium,
            )
            GlassButton(
                text = buttonText,
                leadingIcon = YuukaIcons.Settings,
                onClick = onConfigure,
                modifier = Modifier.heightIn(min = 42.dp),
            )
        }
    }
}
