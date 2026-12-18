package com.github.gbandszxc.yuuka.ui.browser

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.webkit.WebViewFeature
import com.github.gbandszxc.yuuka.browser.clearSiteData
import com.github.gbandszxc.yuuka.data.repository.SiteSettings
import com.github.gbandszxc.yuuka.ui.BrowserWorkspaceActions
import com.github.gbandszxc.yuuka.ui.BrowserWorkspaceState
import com.github.gbandszxc.yuuka.ui.components.DeleteConfirmDialog
import com.github.gbandszxc.yuuka.ui.components.GlassButton
import com.github.gbandszxc.yuuka.ui.components.GlassButtonTone
import com.github.gbandszxc.yuuka.ui.components.GlassDialog
import com.github.gbandszxc.yuuka.ui.components.GlassSlider
import com.github.gbandszxc.yuuka.ui.components.SettingActionRow
import com.github.gbandszxc.yuuka.ui.components.SettingSwitchRow
import com.github.gbandszxc.yuuka.ui.components.ValueChip
import com.github.gbandszxc.yuuka.ui.theme.LocalYuukaColors
import com.github.gbandszxc.yuuka.ui.theme.YuukaIcons
import com.github.gbandszxc.yuuka.ui.theme.YuukaSpacing
import com.github.gbandszxc.yuuka.ui.theme.YuukaType
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.security.MessageDigest
import java.text.DateFormat
import kotlin.math.roundToInt

@Composable
internal fun SiteDialog(state: BrowserWorkspaceState, actions: BrowserWorkspaceActions, dismiss: () -> Unit) {
    val tab = state.activeTab ?: return
    val page = tab.url.toHttpUrlOrNull()
    val colors = LocalYuukaColors.current
    val view = state.activeWebView
    if (page == null || view == null) {
        GlassDialog(true, dismiss) {
            Text("当前页面没有网站信息", style = YuukaType.bodyMedium, color = colors.textPrimary)
        }
        return
    }
    val host = page.host
    val rule = (if (tab.isIncognito) tab.privateSites else state.settings.sites)[host] ?: SiteSettings()
    val certificate = remember(view, page, tab.isLoading) {
        if (!tab.isLoading && page.isHttps && view.url?.toHttpUrlOrNull() == page) view.certificate?.x509Certificate else null
    }
    var details by remember { mutableStateOf(false) }
    var clearing by remember { mutableStateOf<Boolean?>(null) }
    clearing?.let { all ->
        val domain = page.topPrivateDomain() ?: host
        DeleteConfirmDialog(
            title = if (all) "清除网站数据？" else "清除登录信息？",
            name = if (all) "将清除 $domain 及其子域的 Cookie、缓存和网站存储，并退出登录。"
                else "将清除 $host 当前页面使用的 Cookie，可能同时退出共享登录的子域。",
            confirmLabel = "清除",
            onDismiss = { clearing = null },
            onConfirm = {
                dismiss()
                view.clearSiteData(page, all, actions.onShowToast)
            },
        )
        return
    }
    GlassDialog(true, { if (details) details = false else dismiss() }) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
        ) {
            Text(host, style = YuukaType.title, color = colors.textPrimary)
            if (details && certificate != null) {
                val format = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)
                val fingerprint = MessageDigest.getInstance("SHA-256").digest(certificate.encoded)
                    .joinToString(":") { "%02X".format(it) }
                SelectionContainer {
                    Column(verticalArrangement = Arrangement.spacedBy(YuukaSpacing.sm)) {
                        listOf(
                            "颁发给" to certificate.subjectX500Principal.name,
                            "颁发者" to certificate.issuerX500Principal.name,
                            "有效期" to "${format.format(certificate.notBefore)} 至 ${format.format(certificate.notAfter)}",
                            "签名算法" to certificate.sigAlgName,
                            "SHA-256 指纹" to fingerprint,
                        ).forEach { (name, value) ->
                            Text(name, style = YuukaType.label, color = colors.textSecondary)
                            Text(value, style = YuukaType.body, color = colors.textPrimary)
                        }
                    }
                }
                GlassButton("返回", { details = false }, Modifier.fillMaxWidth(), tone = GlassButtonTone.Tonal)
                return@Column
            }
            if (certificate != null) {
                SettingActionRow(YuukaIcons.Lock, "查看证书", { details = true }, valueBadge = "HTTPS")
            } else {
                Text(
                    when {
                        !page.isHttps -> "HTTP · 连接未加密"
                        tab.isLoading -> "正在加载网页"
                        else -> "无法获取此页证书"
                    },
                    color = colors.textSecondary, style = YuukaType.body,
                )
            }
            HorizontalDivider(color = colors.divider, thickness = 0.5.dp)
            SettingSwitchRow(YuukaIcons.Image, "加载网络图片", !rule.blockImages, { enabled ->
                actions.onUpdateSite(host) { it.copy(blockImages = !enabled) }
                actions.onShowToast("刷新页面后生效")
            })
            if (state.settings.acceptCookies) {
                SettingSwitchRow(YuukaIcons.Shield, "拦截第三方 Cookie",
                    rule.blockThirdParty ?: state.settings.blockThirdPartyCookies, { blocked ->
                        actions.onUpdateSite(host) { it.copy(blockThirdParty = blocked) }
                    })
            }
            val percent = rule.textZoom ?: state.settings.textZoomPercent
            var zoom by remember(percent) { mutableIntStateOf(percent) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("文字缩放", Modifier.weight(1f), style = YuukaType.bodyMedium, color = colors.textPrimary)
                ValueChip("$zoom%")
            }
            GlassSlider(
                zoom.toFloat(), modifier = Modifier.semantics { contentDescription = "本站文字缩放" },
                onValueChange = { zoom = (it / 5).roundToInt() * 5 },
                valueRange = 50f..200f,
                onValueChangeFinished = { actions.onUpdateSite(host) { it.copy(textZoom = zoom) } },
            )
            if (rule != SiteSettings()) {
                if (rule.blockedImages.isNotEmpty()) {
                    SettingActionRow(YuukaIcons.Shield, "取消图片屏蔽", {
                        actions.onUpdateSite(host) { it.copy(blockedImages = emptySet()) }
                        actions.onShowToast("已取消屏蔽，刷新网页即可恢复")
                    }, valueBadge = "${rule.blockedImages.size} 张", showChevron = false)
                }
                GlassButton("恢复默认设置", { actions.onUpdateSite(host) { SiteSettings() } },
                    Modifier.fillMaxWidth(), tone = GlassButtonTone.Tonal)
            }
            HorizontalDivider(color = colors.divider, thickness = 0.5.dp)
            SettingActionRow(YuukaIcons.Trash, "清除登录 Cookie", { clearing = false }, iconTint = colors.danger)
            if (WebViewFeature.isFeatureSupported(WebViewFeature.DELETE_BROWSING_DATA)) {
                SettingActionRow(YuukaIcons.Trash, "清除网站全部数据", { clearing = true }, iconTint = colors.danger)
            }
        }
    }
}
