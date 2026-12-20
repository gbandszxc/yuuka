package com.github.gbandszxc.yuuka.ui.browser

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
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
import com.github.gbandszxc.yuuka.ui.theme.YuukaIcons
import com.github.gbandszxc.yuuka.ui.theme.YuukaShapes
import com.github.gbandszxc.yuuka.ui.theme.YuukaSpacing
import com.github.gbandszxc.yuuka.ui.theme.YuukaType

internal sealed interface GroupDialog {
    data object Create : GroupDialog
    data object Edit : GroupDialog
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
) {
    val colors = LocalYuukaColors.current
    val accent = if (current.isIncognito) Color(0xFF8B5CF6) else colors.accent
    val options = groups.keys.sortedBy { it.name }.let {
        if (it.size == 1 && it.single().name.isEmpty()) emptyList() else it
    }
    val scroll = rememberLazyListState()
    LaunchedEffect(current, options) {
        options.indexOf(current).takeIf { it >= 0 }?.let { scroll.scrollToItem(it) }
    }
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = YuukaSpacing.md).padding(bottom = YuukaSpacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LazyRow(
            state = scroll,
            modifier = Modifier.weight(1f),
            horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
        ) {
            items(options, key = { it.name }) { group ->
                val active = group == current
                val edit = active && group.name.isNotEmpty()
                val tint = if (active) accent else colors.textSecondary
                Row(
                    modifier = Modifier.height(40.dp).clip(YuukaShapes.pill)
                        .background(if (active) accent.copy(alpha = 0.13f) else colors.surface)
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
        GlassCircleButton(
            icon = YuukaIcons.NewGroup,
            contentDescription = stringResource(R.string.tabs_create_group),
            onClick = onCreate,
            size = 38.dp,
            iconTint = accent,
        )
        GlassCircleButton(
            icon = YuukaIcons.Trash,
            enabled = groups.isNotEmpty(),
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
    val edit = request == GroupDialog.Edit
    var choose by remember(request) { mutableStateOf(request is GroupDialog.Move) }
    var input by remember(request) { mutableStateOf(if (edit) current.name else "") }
    val ungrouped = TabGroup(current.isIncognito)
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
                val target = current.copy(name = input.trim())
                val duplicate = target.name == label || target in groups && (!edit || target != current)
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
                        enabled = target.name.isNotEmpty() && target != current && !duplicate,
                    )
                }
            }
        }
    }
}
