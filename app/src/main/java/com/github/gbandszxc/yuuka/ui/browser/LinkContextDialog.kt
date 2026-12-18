package com.github.gbandszxc.yuuka.ui.browser

import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.github.gbandszxc.yuuka.browser.imageRuleKey
import com.github.gbandszxc.yuuka.browser.hideMarkedImage
import com.github.gbandszxc.yuuka.browser.resolveImageSource
import com.github.gbandszxc.yuuka.browser.transferImage
import com.github.gbandszxc.yuuka.data.repository.siteHost
import com.github.gbandszxc.yuuka.ui.BrowserWorkspaceActions
import com.github.gbandszxc.yuuka.ui.BrowserWorkspaceState
import com.github.gbandszxc.yuuka.ui.components.GlassButton
import com.github.gbandszxc.yuuka.ui.components.GlassButtonTone
import com.github.gbandszxc.yuuka.ui.components.GlassDialog
import com.github.gbandszxc.yuuka.ui.theme.LocalYuukaColors
import com.github.gbandszxc.yuuka.ui.theme.YuukaIcons
import com.github.gbandszxc.yuuka.ui.theme.YuukaShapes
import com.github.gbandszxc.yuuka.ui.theme.YuukaSpacing
import com.github.gbandszxc.yuuka.ui.theme.YuukaType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

private data class ContextAction(val icon: ImageVector, val label: String, val run: () -> Unit)

@Composable
internal fun LinkContextDialog(state: BrowserWorkspaceState, actions: BrowserWorkspaceActions) {
    val scope = rememberCoroutineScope()
    val target = state.pendingLinkContext ?: return
    val tab = state.activeTab ?: return
    val view = state.activeWebView ?: return
    val context = LocalContext.current
    val colors = LocalYuukaColors.current
    val dismiss = actions.onDismissLinkContext
    val image = target.imageUrl?.takeIf {
        it.startsWith("data:image/", true) || it.startsWith("blob:") || it.toHttpUrlOrNull() != null
    }
    val link = target.linkUrl?.takeIf(String::isNotBlank)
    val host = siteHost(tab.url)
    var confirmSearch by remember(target) { mutableStateOf(false) }

    fun useImage(block: suspend (String) -> Unit) {
        dismiss()
        scope.launch {
            try {
                block(view.resolveImageSource(checkNotNull(image)))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                actions.onShowToast("无法读取或分享这张图片")
            }
        }
    }

    if (confirmSearch && image != null) {
        GlassDialog(true, { confirmSearch = false }) {
            Column(verticalArrangement = Arrangement.spacedBy(YuukaSpacing.lg)) {
                Text("使用 Google Lens 以图搜图？", style = YuukaType.title, color = colors.textPrimary)
                Text("将向 Google 发送图片链接，链接可能包含访问凭据。", style = YuukaType.body, color = colors.textSecondary)
                Row(horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.sm)) {
                    GlassButton("取消", { confirmSearch = false }, Modifier.weight(1f), tone = GlassButtonTone.Tonal)
                    GlassButton("搜图", {
                        dismiss()
                        actions.onCreateTab("https://lens.google.com/uploadbyurl?url=" + Uri.encode(image), tab.isIncognito)
                    }, Modifier.weight(1f))
                }
            }
        }
        return
    }

    val images = buildList {
        if (image == null) return@buildList
        val remote = image.toHttpUrlOrNull()
        add(ContextAction(YuukaIcons.Image, "查看图片") {
            useImage { actions.onCreateTab(it, tab.isIncognito) }
        })
        add(ContextAction(YuukaIcons.Download, "保存图片") {
            useImage { actions.onDownloadMedia(it, "") }
        })
        add(ContextAction(YuukaIcons.Copy, "复制图片") {
            useImage {
                transferImage(context, view, it, share = false)
                actions.onShowToast("已复制图片")
            }
        })
        add(ContextAction(YuukaIcons.Share, "分享图片") {
            useImage { transferImage(context, view, it, share = true) }
        })
        if (remote != null) {
            add(ContextAction(YuukaIcons.Search, "以图搜图") { confirmSearch = true })
            if (host != null) {
                add(ContextAction(YuukaIcons.Shield, "标记广告") {
                    dismiss()
                    val key = imageRuleKey(image)
                    actions.onUpdateSite(host) { it.copy(blockedImages = it.blockedImages + key) }
                    if (tab.url != image) view.hideMarkedImage(image)
                    actions.onShowToast("已在本站屏蔽此图片")
                })
            }
            add(ContextAction(YuukaIcons.Globe, "复制图片链接") {
                copyToClipboard(context, image)
                actions.onShowToast("已复制图片链接")
                dismiss()
            })
            add(ContextAction(YuukaIcons.TabGrid, "后台打开") {
                dismiss()
                actions.onOpenInBackground(image, tab.isIncognito)
            })
        }
    }
    val links = buildList {
        if (link == null) return@buildList
        if (link.toHttpUrlOrNull() != null) {
            add(ContextAction(YuukaIcons.Plus, "新标签页打开") {
                actions.onCreateTab(link, tab.isIncognito)
                dismiss()
            })
            add(ContextAction(YuukaIcons.Incognito, "无痕打开") {
                actions.onCreateTab(link, true)
                dismiss()
            })
        }
        add(ContextAction(YuukaIcons.Copy, "复制链接") {
            copyToClipboard(context, link)
            actions.onShowToast("已复制链接")
            dismiss()
        })
        add(ContextAction(YuukaIcons.Share, "分享链接") {
            actions.onShareUrl(target.title, link)
            dismiss()
        })
    }
    GlassDialog(true, dismiss) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
            if (images.isNotEmpty()) ActionGrid(images)
            if (links.isNotEmpty()) {
                if (images.isNotEmpty()) HorizontalDivider(Modifier.padding(vertical = 8.dp), color = colors.divider)
                ActionGrid(links)
            }
            if (images.isEmpty() && links.isEmpty()) {
                Text("无法获取图片或链接", style = YuukaType.body, color = colors.textSecondary)
            }
            HorizontalDivider(Modifier.padding(vertical = 8.dp), color = colors.divider)
            GlassButton("取消", dismiss, Modifier.fillMaxWidth(), tone = GlassButtonTone.Tonal)
        }
    }
}

@Composable
private fun ActionGrid(items: List<ContextAction>) {
    val colors = LocalYuukaColors.current
    items.chunked(2).forEach { pair ->
        Row(Modifier.fillMaxWidth()) {
            pair.forEach { item ->
                Row(
                    modifier = Modifier.weight(1f).heightIn(min = 52.dp).clip(YuukaShapes.control)
                        .clickable(role = Role.Button, onClick = item.run).padding(horizontal = 6.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
                ) {
                    Icon(item.icon, null, Modifier.size(20.dp), tint = colors.accent)
                    Text(item.label, color = colors.textPrimary, style = YuukaType.bodyMedium)
                }
            }
            if (pair.size == 1) Spacer(Modifier.weight(1f))
        }
    }
}
