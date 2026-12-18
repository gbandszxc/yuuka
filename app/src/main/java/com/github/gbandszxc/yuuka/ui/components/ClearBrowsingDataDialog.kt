package com.github.gbandszxc.yuuka.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.github.gbandszxc.yuuka.data.repository.ClearDataSelection
import com.github.gbandszxc.yuuka.ui.theme.LocalYuukaColors
import com.github.gbandszxc.yuuka.ui.theme.YuukaIcons
import com.github.gbandszxc.yuuka.ui.theme.YuukaShapes
import com.github.gbandszxc.yuuka.ui.theme.YuukaSpacing
import com.github.gbandszxc.yuuka.ui.theme.YuukaType

private data class ClearDataOption(
    val label: String,
    val checked: Boolean,
    val onToggle: (ClearDataSelection) -> ClearDataSelection,
)

@Composable
fun ClearBrowsingDataDialog(
    visible: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (ClearDataSelection) -> Unit,
) {
    if (!visible) return
    val colors = LocalYuukaColors.current
    var selection by remember { mutableStateOf(ClearDataSelection()) }

    val allSelected = selection.clearHistory &&
        selection.clearCache &&
        selection.clearCookies &&
        selection.clearSiteStorage &&
        selection.clearFormData &&
        selection.clearDownloadRecords

    val options = listOf(
        ClearDataOption("浏览历史", selection.clearHistory) {
            it.copy(clearHistory = !it.clearHistory)
        },
        ClearDataOption("网页缓存", selection.clearCache) {
            it.copy(clearCache = !it.clearCache)
        },
        ClearDataOption("Cookie 与登录状态", selection.clearCookies) {
            it.copy(clearCookies = !it.clearCookies)
        },
        ClearDataOption("站点存储数据", selection.clearSiteStorage) {
            it.copy(clearSiteStorage = !it.clearSiteStorage)
        },
        ClearDataOption("表单自动填充", selection.clearFormData) {
            it.copy(clearFormData = !it.clearFormData)
        },
        ClearDataOption("下载记录", selection.clearDownloadRecords) {
            it.copy(clearDownloadRecords = !it.clearDownloadRecords)
        },
    )

    var confirming by remember { mutableStateOf(false) }
    if (confirming) {
        DeleteConfirmDialog(
            title = "清除所选浏览数据？",
            name = options.filter { it.checked }.joinToString("、") { it.label },
            confirmLabel = "清除",
            onDismiss = { confirming = false },
            onConfirm = {
                onConfirm(selection)
                onDismiss()
            },
        )
        return
    }

    GlassDialog(
        visible = true,
        onDismissRequest = onDismiss,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "清除浏览数据",
                color = colors.textPrimary,
                style = YuukaType.headline,
                modifier = Modifier.weight(1f),
            )
            ValueChip(
                text = if (allSelected) "取消全选" else "全选",
                tint = colors.accentSoft,
                textColor = colors.accent,
                modifier = Modifier
                    .clip(YuukaShapes.pill)
                    .clickable {
                        val next = !allSelected
                        selection = ClearDataSelection(
                            clearHistory = next,
                            clearCache = next,
                            clearCookies = next,
                            clearSiteStorage = next,
                            clearFormData = next,
                            clearDownloadRecords = next,
                        )
                    },
            )
        }

        Spacer(Modifier.height(YuukaSpacing.md))

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(YuukaShapes.card)
                .background(colors.surfaceElevated),
        ) {
            options.forEachIndexed { index, option ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(role = Role.Checkbox) {
                            selection = option.onToggle(selection)
                        }
                        .padding(horizontal = YuukaSpacing.md, vertical = 13.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .size(22.dp)
                            .clip(CircleShape)
                            .background(if (option.checked) colors.accent else colors.surfaceSunken)
                            .border(
                                width = if (option.checked) 0.dp else 1.dp,
                                color = if (option.checked) colors.accent else colors.outline,
                                shape = CircleShape,
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (option.checked) {
                            Icon(
                                imageVector = YuukaIcons.Check,
                                contentDescription = null,
                                tint = colors.onAccent,
                                modifier = Modifier.size(13.dp),
                            )
                        }
                    }
                    Spacer(Modifier.width(YuukaSpacing.md))
                    Text(
                        text = option.label,
                        color = colors.textPrimary,
                        style = YuukaType.bodyMedium,
                    )
                }
                if (index < options.lastIndex) {
                    HorizontalDivider(
                        color = colors.divider,
                        thickness = 0.5.dp,
                        modifier = Modifier.padding(horizontal = YuukaSpacing.md),
                    )
                }
            }
        }

        Spacer(Modifier.height(YuukaSpacing.lg))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
        ) {
            GlassButton(
                text = "取消",
                tone = GlassButtonTone.Tonal,
                onClick = onDismiss,
                modifier = Modifier.weight(1f),
            )
            GlassButton(
                text = "清除所选",
                tone = GlassButtonTone.Danger,
                enabled = selection.hasAnySelected,
                onClick = { confirming = true },
                modifier = Modifier.weight(1f),
            )
        }
    }
}
