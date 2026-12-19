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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.github.gbandszxc.yuuka.R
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
                actions.onShowToast(context.getString(R.string.ctx_image_action_failed))
            }
        }
    }

    if (confirmSearch && image != null) {
        GlassDialog(true, { confirmSearch = false }) {
            Column(verticalArrangement = Arrangement.spacedBy(YuukaSpacing.lg)) {
                Text(stringResource(R.string.ctx_lens_confirm_title), style = YuukaType.title, color = colors.textPrimary)
                Text(stringResource(R.string.ctx_lens_confirm_body), style = YuukaType.body, color = colors.textSecondary)
                Row(horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.sm)) {
                    GlassButton(stringResource(R.string.common_cancel), { confirmSearch = false }, Modifier.weight(1f), tone = GlassButtonTone.Tonal)
                    GlassButton(stringResource(R.string.ctx_lens_search_action), {
                        dismiss()
                        actions.onCreateTab("https://lens.google.com/uploadbyurl?url=" + Uri.encode(image), tab.isIncognito)
                    }, Modifier.weight(1f))
                }
            }
        }
        return
    }

    val viewImageLabel = stringResource(R.string.ctx_view_image)
    val saveImageLabel = stringResource(R.string.ctx_save_image)
    val copyImageLabel = stringResource(R.string.ctx_copy_image)
    val shareImageLabel = stringResource(R.string.ctx_share_image)
    val searchImageLabel = stringResource(R.string.ctx_search_image)
    val markAdLabel = stringResource(R.string.ctx_mark_ad)
    val copyImageUrlLabel = stringResource(R.string.ctx_copy_image_url)
    val openBgLabel = stringResource(R.string.ctx_open_background)
    val openNewTabLabel = stringResource(R.string.ctx_open_new_tab)
    val openIncognitoLabel = stringResource(R.string.ctx_open_incognito)
    val copyLinkLabel = stringResource(R.string.common_copy_link)
    val shareLinkLabel = stringResource(R.string.ctx_share_link)

    val images = buildList {
        if (image == null) return@buildList
        val remote = image.toHttpUrlOrNull()
        add(ContextAction(YuukaIcons.Image, viewImageLabel) {
            useImage { actions.onCreateTab(it, tab.isIncognito) }
        })
        add(ContextAction(YuukaIcons.Download, saveImageLabel) {
            useImage { actions.onDownloadMedia(it, "") }
        })
        add(ContextAction(YuukaIcons.Copy, copyImageLabel) {
            useImage {
                transferImage(context, view, it, share = false)
                actions.onShowToast(context.getString(R.string.ctx_image_copied))
            }
        })
        add(ContextAction(YuukaIcons.Share, shareImageLabel) {
            useImage { transferImage(context, view, it, share = true) }
        })
        if (remote != null) {
            add(ContextAction(YuukaIcons.Search, searchImageLabel) { confirmSearch = true })
            if (host != null) {
                add(ContextAction(YuukaIcons.Shield, markAdLabel) {
                    dismiss()
                    val key = imageRuleKey(image)
                    actions.onUpdateSite(host) { it.copy(blockedImages = it.blockedImages + key) }
                    if (tab.url != image) view.hideMarkedImage(image)
                    actions.onShowToast(context.getString(R.string.ctx_image_blocked))
                })
            }
            add(ContextAction(YuukaIcons.Globe, copyImageUrlLabel) {
                copyToClipboard(context, image)
                actions.onShowToast(context.getString(R.string.ctx_image_url_copied))
                dismiss()
            })
            add(ContextAction(YuukaIcons.TabGrid, openBgLabel) {
                dismiss()
                actions.onOpenInBackground(image, tab.isIncognito)
            })
        }
    }
    val links = buildList {
        if (link == null) return@buildList
        if (link.toHttpUrlOrNull() != null) {
            add(ContextAction(YuukaIcons.Plus, openNewTabLabel) {
                actions.onCreateTab(link, tab.isIncognito)
                dismiss()
            })
            add(ContextAction(YuukaIcons.Incognito, openIncognitoLabel) {
                actions.onCreateTab(link, true)
                dismiss()
            })
        }
        add(ContextAction(YuukaIcons.Copy, copyLinkLabel) {
            copyToClipboard(context, link)
            actions.onShowToast(context.getString(R.string.common_link_copied))
            dismiss()
        })
        add(ContextAction(YuukaIcons.Share, shareLinkLabel) {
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
                Text(stringResource(R.string.ctx_unavailable), style = YuukaType.body, color = colors.textSecondary)
            }
            HorizontalDivider(Modifier.padding(vertical = 8.dp), color = colors.divider)
            GlassButton(stringResource(R.string.common_cancel), dismiss, Modifier.fillMaxWidth(), tone = GlassButtonTone.Tonal)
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
