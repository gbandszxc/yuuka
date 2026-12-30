package com.github.gbandszxc.yuuka.ui.browser

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.github.gbandszxc.yuuka.R
import com.github.gbandszxc.yuuka.browser.BrowserTabState
import com.github.gbandszxc.yuuka.browser.TabGroup
import com.github.gbandszxc.yuuka.ui.components.GlassButton
import com.github.gbandszxc.yuuka.ui.components.GlassButtonTone
import com.github.gbandszxc.yuuka.ui.components.GlassCircleButton
import com.github.gbandszxc.yuuka.ui.components.GlassDialog
import com.github.gbandszxc.yuuka.ui.components.GlassTextField
import com.github.gbandszxc.yuuka.ui.components.SettingActionRow
import com.github.gbandszxc.yuuka.ui.theme.LocalYuukaColors
import com.github.gbandszxc.yuuka.ui.theme.LocalYuukaMotion
import com.github.gbandszxc.yuuka.ui.theme.YuukaIcons
import com.github.gbandszxc.yuuka.ui.theme.YuukaShapes
import com.github.gbandszxc.yuuka.ui.theme.YuukaSpacing
import com.github.gbandszxc.yuuka.ui.theme.YuukaType

internal sealed interface GroupDialog {
    data object Create : GroupDialog
    data class Edit(val target: TabGroup) : GroupDialog
    data class Move(val tabId: String) : GroupDialog
}

@Composable
internal fun TabGroupBar(
    groups: Map<TabGroup, List<BrowserTabState>>,
    current: TabGroup,
    onSelect: (TabGroup) -> Unit,
    onCreate: () -> Unit,
    onEdit: () -> Unit,
    onCloseTabs: () -> Unit,
    closeEnabled: Boolean = true,
    isDragging: Boolean = false,
    hoveredGroup: TabGroup? = null,
    hoveredNewGroup: Boolean = false,
    pulsingGroup: TabGroup? = null,
    scrollState: LazyListState = rememberLazyListState(),
    onBarBounds: (Rect) -> Unit = {},
    onGroupChipBounds: (TabGroup, Rect?) -> Unit = { _, _ -> },
    onNewGroupBounds: (String, Rect?) -> Unit = { _, _ -> },
) {
    val colors = LocalYuukaColors.current
    val motion = LocalYuukaMotion.current
    val accent = if (current.isIncognito) Color(0xFF8B5CF6) else colors.accent
    val options = groups.keys.sortedBy { it.name }.let {
        if (it.size == 1 && it.single().name.isEmpty()) emptyList() else it
    }
    LaunchedEffect(current, options) {
        options.indexOf(current).takeIf { it >= 0 }?.let { scrollState.scrollToItem(it) }
    }
    val newGroupPillScaleState = animateFloatAsState(
        targetValue = when {
            hoveredNewGroup -> 1.08f
            isDragging -> 1f
            else -> 0.85f
        },
        animationSpec = if (hoveredNewGroup) motion.pressSpring() else motion.spatialSpring(),
        label = "new-group-pill-scale",
    )
    val newGroupPillAlphaState = animateFloatAsState(
        targetValue = if (options.isEmpty() && isDragging) 1f else 0f,
        animationSpec = motion.effectsTween(160),
        label = "new-group-pill-alpha",
    )
    val showNewGroupPill by remember {
        derivedStateOf { newGroupPillAlphaState.value > 0.01f }
    }
    val newGroupButtonScaleState = animateFloatAsState(
        targetValue = if (hoveredNewGroup) 1.12f else 1f,
        animationSpec = motion.pressSpring(),
        label = "new-group-btn-scale",
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .onGloballyPositioned { onBarBounds(it.boundsInWindow()) }
            .padding(horizontal = YuukaSpacing.md)
            .padding(bottom = YuukaSpacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (options.isNotEmpty()) {
                LazyRow(
                    state = scrollState,
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
                ) {
                    items(options, key = { it.name }) { group ->
                        val active = group == current
                        val edit = active && group.name.isNotEmpty()
                        val hovered = isDragging && hoveredGroup == group && !active
                        val isPulseTarget = pulsingGroup == group
                        val pulseScale = remember(group) { Animatable(1f) }
                        LaunchedEffect(isPulseTarget, motion.systemAnimationsEnabled) {
                            if (isPulseTarget && motion.systemAnimationsEnabled) {
                                pulseScale.snapTo(1f)
                                pulseScale.animateTo(1.10f, motion.pressSpring())
                                pulseScale.animateTo(1f, motion.spatialSpring())
                            } else {
                                pulseScale.snapTo(1f)
                            }
                        }
                        val hoverScaleState = animateFloatAsState(
                            targetValue = if (hovered) 1.08f else 1f,
                            animationSpec = motion.pressSpring(),
                            label = "group-chip-hover",
                        )
                        val tint = if (active || hovered) accent else colors.textSecondary
                        DisposableEffect(group) {
                            onDispose { onGroupChipBounds(group, null) }
                        }
                        Row(
                            modifier = Modifier
                                .height(40.dp)
                                .graphicsLayer {
                                    val combined = hoverScaleState.value * pulseScale.value
                                    scaleX = combined
                                    scaleY = combined
                                }
                                .onGloballyPositioned { onGroupChipBounds(group, it.boundsInWindow()) }
                                .clip(YuukaShapes.pill)
                                .background(
                                    when {
                                        hovered -> accent.copy(alpha = 0.22f)
                                        active -> accent.copy(alpha = 0.13f)
                                        else -> colors.surface
                                    },
                                )
                                .then(
                                    when {
                                        hovered -> Modifier.border(1.5.dp, accent, YuukaShapes.pill)
                                        isDragging && !active -> Modifier.border(1.dp, colors.outline, YuukaShapes.pill)
                                        else -> Modifier
                                    },
                                )
                                .semantics { selected = active }
                                .clickable(
                                    role = Role.Tab,
                                    onClickLabel = if (edit) stringResource(R.string.tabs_edit_group) else null,
                                    onClick = { if (edit) onEdit() else onSelect(group) },
                                )
                                .padding(horizontal = YuukaSpacing.md),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                group.name.ifEmpty {
                                    stringResource(if (groups.size > 1) R.string.tabs_default_group else R.string.tabs_ungrouped)
                                },
                                modifier = Modifier.widthIn(max = 130.dp),
                                color = tint, style = YuukaType.label, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                            Text(groups[group].orEmpty().size.toString(), color = tint, style = YuukaType.caption)
                            if (edit) Icon(YuukaIcons.Edit, null, Modifier.size(14.dp), tint)
                        }
                    }
                }
            } else if (isDragging || showNewGroupPill) {
                DisposableEffect(isDragging) {
                    onDispose { onNewGroupBounds("pill", null) }
                }
                Row(
                    modifier = Modifier
                        .height(40.dp)
                        .graphicsLayer {
                            val s = newGroupPillScaleState.value
                            scaleX = s
                            scaleY = s
                            alpha = newGroupPillAlphaState.value
                        }
                        .then(
                            if (isDragging) {
                                Modifier.onGloballyPositioned { onNewGroupBounds("pill", it.boundsInWindow()) }
                            } else {
                                Modifier
                            },
                        )
                        .clip(YuukaShapes.pill)
                        .background(if (hoveredNewGroup) accent.copy(alpha = 0.22f) else colors.surface)
                        .border(
                            width = if (hoveredNewGroup) 1.5.dp else 1.dp,
                            color = if (hoveredNewGroup) accent else colors.outline,
                            shape = YuukaShapes.pill,
                        )
                        .padding(horizontal = YuukaSpacing.md),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(YuukaIcons.NewGroup, null, Modifier.size(16.dp), tint = if (hoveredNewGroup) accent else colors.textSecondary)
                    Text(
                        text = stringResource(R.string.tabs_create_group),
                        color = if (hoveredNewGroup) accent else colors.textSecondary,
                        style = YuukaType.label,
                        maxLines = 1,
                    )
                }
            }
        }
        DisposableEffect(Unit) {
            onDispose { onNewGroupBounds("button", null) }
        }
        Box(
            modifier = Modifier
                .graphicsLayer {
                    val s = newGroupButtonScaleState.value
                    scaleX = s
                    scaleY = s
                }
                .onGloballyPositioned { onNewGroupBounds("button", it.boundsInWindow()) }
                .then(
                    if (hoveredNewGroup) {
                        Modifier.border(1.5.dp, accent, YuukaShapes.pill)
                    } else {
                        Modifier
                    },
                ),
        ) {
            GlassCircleButton(
                icon = YuukaIcons.NewGroup,
                contentDescription = stringResource(R.string.tabs_create_group),
                onClick = onCreate,
                size = 38.dp,
                tint = if (hoveredNewGroup) accent.copy(alpha = 0.22f) else colors.glassTint,
                iconTint = accent,
            )
        }
        GlassCircleButton(
            icon = YuukaIcons.Trash,
            enabled = groups.isNotEmpty() && closeEnabled,
            contentDescription = stringResource(R.string.tabs_close_multiple),
            onClick = onCloseTabs,
            size = 38.dp,
            tint = colors.dangerSoft,
            iconTint = colors.danger,
        )
    }
}

@Composable
internal fun TabGroupDialog(
    request: GroupDialog,
    current: TabGroup,
    groups: Set<TabGroup>,
    onDismiss: () -> Unit,
    onConfirm: (TabGroup) -> Unit,
) {
    val colors = LocalYuukaColors.current
    val editTarget = (request as? GroupDialog.Edit)?.target
    val edit = editTarget != null
    val activeTarget = editTarget ?: current
    var choose by remember(request) { mutableStateOf(request is GroupDialog.Move) }
    var input by remember(request) { mutableStateOf(if (edit) activeTarget.name else "") }
    val ungrouped = TabGroup(activeTarget.isIncognito)
    val label = stringResource(if (groups.size > 1) R.string.tabs_default_group else R.string.tabs_ungrouped)
    GlassDialog(visible = true, onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier.verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(YuukaSpacing.md),
        ) {
            val title = when {
                choose -> R.string.tabs_move_group
                edit -> R.string.tabs_edit_group
                else -> R.string.tabs_create_group
            }
            Text(stringResource(title), color = colors.textPrimary, style = YuukaType.title)
            if (choose) {
                SettingActionRow(YuukaIcons.NewGroup, stringResource(R.string.tabs_create_group), { choose = false })
                for (group in (groups + ungrouped - current).sortedBy { it.name }) {
                    SettingActionRow(
                        icon = YuukaIcons.Folder,
                        title = group.name.ifEmpty { label },
                        onClick = { onConfirm(group) },
                        showChevron = false,
                    )
                }
            } else {
                val target = activeTarget.copy(name = input.trim())
                val duplicate = target.name == label || target in groups && (!edit || target != activeTarget)
                GlassTextField(
                    value = input,
                    onValueChange = { input = it },
                    placeholder = stringResource(R.string.tabs_group_name),
                    leadingIcon = YuukaIcons.Folder,
                )
                if (duplicate && target.name.isNotEmpty()) {
                    Text(stringResource(R.string.tabs_group_exists), color = colors.danger, style = YuukaType.label)
                }
                if (edit) {
                    GlassButton(
                        stringResource(R.string.tabs_ungroup), { onConfirm(ungrouped) },
                        modifier = Modifier.fillMaxWidth(), tone = GlassButtonTone.Tonal,
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.sm)) {
                    GlassButton(stringResource(R.string.common_cancel), onDismiss, Modifier.weight(1f), GlassButtonTone.Tonal)
                    GlassButton(
                        text = stringResource(if (edit) R.string.common_save else R.string.common_create),
                        onClick = { onConfirm(target) },
                        modifier = Modifier.weight(1f),
                        enabled = target.name.isNotEmpty() && target != activeTarget && !duplicate,
                    )
                }
            }
        }
    }
}
