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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.webkit.WebViewFeature
import com.github.gbandszxc.yuuka.R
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
    val enabled: Boolean = true,
    val onToggle: (ClearDataSelection) -> ClearDataSelection,
)

@Composable
fun ClearBrowsingDataDialog(
    visible: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (ClearDataSelection) -> Unit,
    site: HttpUrl? = null,
    incognito: Boolean = false,
    aiCacheEnabled: Boolean = false,
) {
    if (!visible) return
    val colors = LocalYuukaColors.current
    var selection by remember(site, incognito, aiCacheEnabled) {
        mutableStateOf(
            ClearDataSelection(
                clearHistory = site == null,
                clearCache = site == null,
                clearAiCache = false,
            ),
        )
    }
    val fullDomain = site?.let {
        selection.fullSiteDomain(it, WebViewFeature.isFeatureSupported(WebViewFeature.DELETE_BROWSING_DATA))
    }

    val options = listOfNotNull(
        if (incognito) null else ClearDataOption(stringResource(R.string.clear_data_history), selection.clearHistory) {
            it.copy(clearHistory = !it.clearHistory)
        },
        ClearDataOption(
            stringResource(if (site != null && fullDomain == null) R.string.clear_data_offline_cache else R.string.clear_data_cache),
            selection.clearCache,
        ) {
            it.copy(clearCache = !it.clearCache)
        },
        ClearDataOption(stringResource(R.string.clear_data_cookies), selection.clearCookies) {
            it.copy(clearCookies = !it.clearCookies)
        },
        ClearDataOption(stringResource(R.string.clear_data_site_storage), selection.clearSiteStorage) {
            it.copy(clearSiteStorage = !it.clearSiteStorage)
        },
        ClearDataOption(
            stringResource(if (site == null) R.string.clear_data_form_autofill else R.string.clear_data_form_hints),
            selection.clearFormData,
        ) {
            it.copy(clearFormData = !it.clearFormData)
        },
        if (incognito) null else ClearDataOption(stringResource(R.string.clear_data_downloads), selection.clearDownloadRecords) {
            it.copy(clearDownloadRecords = !it.clearDownloadRecords)
        },
        if (site == null) ClearDataOption(
            label = stringResource(R.string.clear_data_ai_cache),
            checked = selection.clearAiCache && aiCacheEnabled,
            enabled = aiCacheEnabled,
        ) {
            it.copy(clearAiCache = !it.clearAiCache)
        } else null,
    )

    var confirming by remember(site, incognito, aiCacheEnabled) { mutableStateOf(false) }
    if (confirming) {
        val listSep = stringResource(R.string.common_list_sep)
        val fullDomainNote = fullDomain?.let { stringResource(R.string.clear_site_full_domain_note, it) }
        val subdomainNote = if (site != null && selection.clearCookies && fullDomain == null) {
            stringResource(R.string.clear_site_subdomain_note)
        } else null
        val sharedProfileNote = if (site != null && (selection.clearCookies || selection.clearCache || selection.clearSiteStorage) &&
            !WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)
        ) {
            stringResource(R.string.clear_site_shared_profile_note)
        } else null
        DeleteConfirmDialog(
            title = stringResource(if (site == null) R.string.clear_data_confirm_title else R.string.clear_site_data_confirm_title),
            name = buildString {
                if (site != null) appendLine(site.host)
                append(options.filter { it.checked && it.enabled }.joinToString(listSep) { it.label })
                if (fullDomainNote != null) append(fullDomainNote)
                if (subdomainNote != null) append(subdomainNote)
                if (sharedProfileNote != null) append(sharedProfileNote)
            },
            expandName = site != null,
            confirmLabel = stringResource(R.string.common_clear),
            onDismiss = { confirming = false },
            onConfirm = {
                onConfirm(selection.copy(clearAiCache = selection.clearAiCache && site == null && aiCacheEnabled))
                onDismiss()
            },
        )
        return
    }

    GlassDialog(
        visible = true,
        onDismissRequest = onDismiss,
    ) {
        Text(
            stringResource(if (site == null) R.string.clear_data_title else R.string.clear_site_data_title),
            color = colors.textPrimary,
            style = YuukaType.headline,
        )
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
                        .clickable(enabled = option.enabled, role = Role.Checkbox) {
                            selection = option.onToggle(selection)
                        }
                        .padding(horizontal = YuukaSpacing.md, vertical = 13.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    androidx.compose.material3.Checkbox(
                        checked = option.checked,
                        onCheckedChange = null,
                        enabled = option.enabled,
                    )
                    Spacer(Modifier.width(YuukaSpacing.md))
                    Text(
                        text = option.label,
                        color = if (option.enabled) colors.textPrimary else colors.textMuted,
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
        val selectableOptions = options.filter { it.enabled }
        SelectionBar(
            selected = selectableOptions.count { it.checked },
            total = selectableOptions.size,
            onSelect = { next ->
                selection = ClearDataSelection(
                    clearHistory = next && !incognito,
                    clearCache = next,
                    clearCookies = next,
                    clearSiteStorage = next,
                    clearFormData = next,
                    clearDownloadRecords = next && !incognito,
                    clearAiCache = next && site == null && aiCacheEnabled,
                )
            },
        ) {
            Text(stringResource(R.string.common_cancel), style = YuukaType.label, color = colors.textSecondary, modifier = Modifier
                .clip(YuukaShapes.pill).clickable(onClick = onDismiss).padding(horizontal = 10.dp, vertical = 14.dp))
            GlassButton(
                text = stringResource(R.string.common_clear),
                tone = GlassButtonTone.Danger,
                enabled = options.any { it.checked && it.enabled },
                onClick = { confirming = true },
            )
        }
    }
}
