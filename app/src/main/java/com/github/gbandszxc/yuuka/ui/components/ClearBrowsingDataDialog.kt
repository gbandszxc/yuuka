package com.github.gbandszxc.yuuka.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.HorizontalDivider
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
import androidx.webkit.WebViewFeature
import com.github.gbandszxc.yuuka.browser.fullSiteDomain
import com.github.gbandszxc.yuuka.data.repository.ClearDataSelection
import com.github.gbandszxc.yuuka.ui.theme.LocalYuukaColors
import com.github.gbandszxc.yuuka.ui.theme.YuukaShapes
import com.github.gbandszxc.yuuka.ui.theme.YuukaSpacing
import com.github.gbandszxc.yuuka.ui.theme.YuukaType
import okhttp3.HttpUrl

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
    site: HttpUrl? = null,
    incognito: Boolean = false,
) {
    if (!visible) return
    val colors = LocalYuukaColors.current
    var selection by remember(site, incognito) {
        mutableStateOf(ClearDataSelection(clearHistory = site == null, clearCache = site == null))
    }
    val fullDomain = site?.let {
        selection.fullSiteDomain(it, WebViewFeature.isFeatureSupported(WebViewFeature.DELETE_BROWSING_DATA))
    }

    val options = listOfNotNull(
        if (incognito) null else ClearDataOption("浏览历史", selection.clearHistory) {
            it.copy(clearHistory = !it.clearHistory)
        },
        ClearDataOption(if (site != null && fullDomain == null) "网页离线缓存" else "网页缓存", selection.clearCache) {
            it.copy(clearCache = !it.clearCache)
        },
        ClearDataOption("Cookie 与登录状态", selection.clearCookies) {
            it.copy(clearCookies = !it.clearCookies)
        },
        ClearDataOption("站点存储数据", selection.clearSiteStorage) {
            it.copy(clearSiteStorage = !it.clearSiteStorage)
        },
        ClearDataOption(if (site == null) "表单自动填充" else "表单自动填充提示", selection.clearFormData) {
            it.copy(clearFormData = !it.clearFormData)
        },
        if (incognito) null else ClearDataOption("下载记录", selection.clearDownloadRecords) {
            it.copy(clearDownloadRecords = !it.clearDownloadRecords)
        },
    )

    var confirming by remember(site, incognito) { mutableStateOf(false) }
    if (confirming) {
        DeleteConfirmDialog(
            title = if (site == null) "清除所选浏览数据？" else "清除所选网站数据？",
            name = buildString {
                if (site != null) appendLine(site.host)
                append(options.filter { it.checked }.joinToString("、") { it.label })
                if (fullDomain != null) {
                    append("\n将清除 $fullDomain 及其子域的 Cookie、缓存和存储，并退出登录。")
                } else if (site != null && selection.clearCookies) {
                    append("\n共享 Cookie 的子域也可能退出登录。")
                }
                if (site != null && (selection.clearCookies || selection.clearCache || selection.clearSiteStorage) &&
                    !WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)
                ) {
                    append("\n当前内核可能与其他账号及无痕标签共享本站数据。")
                }
            },
            expandName = site != null,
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
        Text(if (site == null) "清除浏览数据" else "清除网站数据", color = colors.textPrimary, style = YuukaType.headline)
        if (site != null) {
            Spacer(Modifier.height(YuukaSpacing.xs))
            Text(site.host, color = colors.textSecondary, style = YuukaType.label, maxLines = 2)
        }
        Spacer(Modifier.height(YuukaSpacing.md))
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f, fill = false).verticalScroll(rememberScrollState()).clip(YuukaShapes.card)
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
                    androidx.compose.material3.Checkbox(option.checked, onCheckedChange = null)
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

        Spacer(Modifier.height(YuukaSpacing.md))
        SelectionBar(
            selected = options.count { it.checked },
            total = options.size,
            onSelect = { next ->
                selection = ClearDataSelection(
                    clearHistory = next && !incognito, clearCache = next, clearCookies = next,
                    clearSiteStorage = next, clearFormData = next, clearDownloadRecords = next && !incognito,
                )
            },
        ) {
            Text("取消", style = YuukaType.label, color = colors.textSecondary, modifier = Modifier
                .clip(YuukaShapes.pill).clickable(onClick = onDismiss).padding(horizontal = 10.dp, vertical = 14.dp))
            GlassButton(
                text = "清除",
                tone = GlassButtonTone.Danger,
                enabled = selection.hasAnySelected,
                onClick = { confirming = true },
            )
        }
    }
}
