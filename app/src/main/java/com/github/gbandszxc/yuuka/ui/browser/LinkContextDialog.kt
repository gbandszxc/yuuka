package com.github.gbandszxc.yuuka.ui.browser

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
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
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.github.gbandszxc.yuuka.R
import com.github.gbandszxc.yuuka.browser.WebLinkContextTarget
import com.github.gbandszxc.yuuka.browser.hideMarkedImage
import com.github.gbandszxc.yuuka.browser.imageRuleKey
import com.github.gbandszxc.yuuka.browser.resolveImageSource
import com.github.gbandszxc.yuuka.browser.transferImage
import com.github.gbandszxc.yuuka.data.repository.siteHost
import com.github.gbandszxc.yuuka.ui.BrowserWorkspaceActions
import com.github.gbandszxc.yuuka.ui.BrowserWorkspaceState
import com.github.gbandszxc.yuuka.ui.components.GlassAnchoredSheet
import com.github.gbandszxc.yuuka.ui.components.GlassButton
import com.github.gbandszxc.yuuka.ui.components.GlassButtonTone
import com.github.gbandszxc.yuuka.ui.components.GlassDialog
import com.github.gbandszxc.yuuka.ui.components.GlassSegmentedPill
import com.github.gbandszxc.yuuka.ui.theme.LocalYuukaColors
import com.github.gbandszxc.yuuka.ui.theme.YuukaIcons
import com.github.gbandszxc.yuuka.ui.theme.YuukaShapes
import com.github.gbandszxc.yuuka.ui.theme.YuukaSpacing
import com.github.gbandszxc.yuuka.ui.theme.YuukaType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

private data class ContextAction(val icon: ImageVector, val label: Int, val run: () -> Unit)

internal fun WebLinkContextTarget.previewImageUrl(): String? = imageUrl?.takeIf {
    it.startsWith("data:image/", true) || it.startsWith("blob:") || it.toHttpUrlOrNull() != null
}

@Composable
internal fun LinkContextDialog(
    state: BrowserWorkspaceState,
    actions: BrowserWorkspaceActions,
    image: String?,
    progress: Animatable<Float, AnimationVector1D>,
) {
    val scope = rememberCoroutineScope()
    val target = state.pendingLinkContext
    val tab = state.activeTab
    val view = state.activeWebView
    val context = LocalContext.current
    val colors = LocalYuukaColors.current
    val dismiss = actions.onDismissLinkContext
    val link = target?.linkUrl?.takeIf(String::isNotBlank)
    val links = buildList {
        if (link == null || tab == null) return@buildList
        if (link.toHttpUrlOrNull() != null) {
            add(ContextAction(YuukaIcons.Plus, R.string.ctx_open_new_tab) {
                actions.onCreateTab(link, tab.isIncognito)
                dismiss()
            })
            add(ContextAction(YuukaIcons.Incognito, R.string.ctx_open_incognito) {
                actions.onCreateTab(link, true)
                dismiss()
            })
        }
        add(ContextAction(YuukaIcons.Copy, R.string.common_copy_link) {
            copyToClipboard(context, link)
            actions.onShowToast(context.getString(R.string.common_link_copied))
            dismiss()
        })
        add(ContextAction(YuukaIcons.Share, R.string.ctx_share_link) {
            actions.onShareUrl(target.title, link)
            dismiss()
        })
    }

    fun useImage(block: suspend (String) -> Unit) {
        if (view == null || image == null) return
        dismiss()
        scope.launch {
            try {
                block(view.resolveImageSource(image))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                actions.onShowToast(context.getString(R.string.ctx_image_action_failed))
            }
        }
    }

    fun openImage() = useImage { actions.onCreateTab(it, tab?.isIncognito == true) }

    val visible = image != null && tab != null && view != null
    BackHandler(enabled = visible && state.isRouteInteractive, onBack = dismiss)
    GlassAnchoredSheet(
        visible = visible,
        onDismiss = dismiss,
        origin = TransformOrigin.Center,
        alignment = Alignment.Center,
        slideOffsetRatioY = 0f,
        collapsedScale = 1f,
        progress = progress,
        modifier = Modifier.widthIn(max = 420.dp).fillMaxWidth(),
        layout = { sheet ->
            ImagePreviewLayout(visible, view, target?.imageOrigin, { progress.value }, sheet) {
                if (image != null && view != null) ImagePreview(view, image, target?.imageOrigin, ::openImage)
            }
        },
    ) {
        if (image == null || tab == null || view == null) return@GlassAnchoredSheet
        var confirmSearch by remember(target) { mutableStateOf(false) }
        if (confirmSearch) {
            SearchImageDialog(onCancel = { confirmSearch = false }) {
                dismiss()
                actions.onCreateTab("https://lens.google.com/uploadbyurl?url=" + Uri.encode(image), tab.isIncognito)
            }
        }
        val images = buildList {
            add(ContextAction(YuukaIcons.Image, R.string.ctx_view_image, ::openImage))
            add(ContextAction(YuukaIcons.Download, R.string.ctx_save_image) {
                useImage { actions.onDownloadMedia(it, "") }
            })
            add(ContextAction(YuukaIcons.Share, R.string.ctx_share_image) {
                useImage { transferImage(context, view, it) }
            })
            if (image.startsWith("data:", true) || image.startsWith("blob:")) return@buildList
            add(ContextAction(YuukaIcons.Copy, R.string.ctx_copy_image_url) {
                copyToClipboard(context, image)
                actions.onShowToast(context.getString(R.string.ctx_image_url_copied))
                dismiss()
            })
            add(ContextAction(YuukaIcons.Search, R.string.ctx_search_image) { confirmSearch = true })
            val host = siteHost(tab.url) ?: return@buildList
            add(ContextAction(YuukaIcons.Shield, R.string.ctx_mark_ad) {
                dismiss()
                val key = imageRuleKey(image)
                actions.onUpdateSite(host) { it.copy(blockedImages = it.blockedImages + key) }
                if (tab.url != image) view.hideMarkedImage(image)
                actions.onShowToast(context.getString(R.string.ctx_image_blocked))
            })
        }
        var selected by remember(target) { mutableStateOf(R.string.image_clip_label) }
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(YuukaSpacing.sm),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (links.isNotEmpty()) {
                GlassSegmentedPill(
                    options = listOf(R.string.image_clip_label, R.string.ctx_link),
                    selected = selected,
                    labelOf = { context.getString(it) },
                    onSelect = { selected = it },
                    modifier = Modifier.padding(bottom = YuukaSpacing.xs).widthIn(max = 216.dp),
                )
            }
            if (selected == R.string.ctx_link) ActionGrid(links, 2) else ActionGrid(images, 3)
        }
    }
    if (target == null || image != null) return
    GlassDialog(true, dismiss) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
            if (links.isEmpty()) {
                Text(stringResource(R.string.ctx_unavailable), style = YuukaType.body, color = colors.textSecondary)
            } else {
                ActionGrid(links, 2, compact = false)
            }
            HorizontalDivider(Modifier.padding(vertical = 8.dp), color = colors.divider)
            GlassButton(stringResource(R.string.common_cancel), dismiss, Modifier.fillMaxWidth(), tone = GlassButtonTone.Tonal)
        }
    }
}

@Composable
private fun SearchImageDialog(onCancel: () -> Unit, onSearch: () -> Unit) {
    val colors = LocalYuukaColors.current
    GlassDialog(true, onCancel) {
        Column(verticalArrangement = Arrangement.spacedBy(YuukaSpacing.lg)) {
            Text(stringResource(R.string.ctx_lens_confirm_title), style = YuukaType.title, color = colors.textPrimary)
            Text(stringResource(R.string.ctx_lens_confirm_body), style = YuukaType.body, color = colors.textSecondary)
            Row(horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.sm)) {
                GlassButton(stringResource(R.string.common_cancel), onCancel, Modifier.weight(1f), tone = GlassButtonTone.Tonal)
                GlassButton(stringResource(R.string.ctx_lens_search_action), onSearch, Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun ActionGrid(items: List<ContextAction>, columns: Int, compact: Boolean = true) {
    val colors = LocalYuukaColors.current
    items.chunked(columns).forEach { row ->
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            row.forEach { item ->
                val modifier = Modifier.weight(1f).heightIn(min = if (compact) 60.dp else 52.dp)
                    .clip(YuukaShapes.control).clickable(role = Role.Button, onClick = item.run)
                if (compact) {
                    Column(
                        modifier.padding(vertical = YuukaSpacing.sm, horizontal = YuukaSpacing.xs),
                        verticalArrangement = Arrangement.spacedBy(YuukaSpacing.xs, Alignment.CenterVertically),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Icon(item.icon, null, Modifier.size(22.dp), tint = colors.accent)
                        Text(stringResource(item.label), style = YuukaType.label, color = colors.textPrimary, textAlign = TextAlign.Center)
                    }
                } else {
                    Row(
                        modifier.padding(horizontal = 6.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
                    ) {
                        Icon(item.icon, null, Modifier.size(20.dp), tint = colors.accent)
                        Text(stringResource(item.label), color = colors.textPrimary, style = YuukaType.bodyMedium)
                    }
                }
            }
            repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
        }
    }
}
