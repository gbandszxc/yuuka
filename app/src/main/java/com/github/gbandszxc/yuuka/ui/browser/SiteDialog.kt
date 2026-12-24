package com.github.gbandszxc.yuuka.ui.browser

import androidx.compose.foundation.background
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
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.github.gbandszxc.yuuka.R
import com.github.gbandszxc.yuuka.ai.translate.TranslateDisplayMode
import com.github.gbandszxc.yuuka.ai.translate.TranslatePhase
import com.github.gbandszxc.yuuka.ai.userscript.previewActive
import com.github.gbandszxc.yuuka.data.repository.SiteSettings
import com.github.gbandszxc.yuuka.i18n.currentAppLocale
import com.github.gbandszxc.yuuka.plugin.PluginIds
import com.github.gbandszxc.yuuka.ui.BrowserWorkspaceActions
import com.github.gbandszxc.yuuka.ui.BrowserWorkspaceState
import com.github.gbandszxc.yuuka.ui.components.ClearBrowsingDataDialog
import com.github.gbandszxc.yuuka.ui.components.GlassButton
import com.github.gbandszxc.yuuka.ui.components.GlassButtonTone
import com.github.gbandszxc.yuuka.ui.components.GlassDialog
import com.github.gbandszxc.yuuka.ui.components.GlassSlider
import com.github.gbandszxc.yuuka.ui.components.SettingActionRow
import com.github.gbandszxc.yuuka.ui.components.SettingSwitchRow
import com.github.gbandszxc.yuuka.ui.components.ValueChip
import com.github.gbandszxc.yuuka.ui.theme.LocalYuukaColors
import com.github.gbandszxc.yuuka.ui.theme.YuukaIcons
import com.github.gbandszxc.yuuka.ui.theme.YuukaShapes
import com.github.gbandszxc.yuuka.ui.theme.YuukaSpacing
import com.github.gbandszxc.yuuka.ui.theme.YuukaType
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.security.MessageDigest
import java.text.DateFormat
import kotlin.math.roundToInt

private data class SiteAiAction(
    val icon: ImageVector,
    val label: String,
    val active: Boolean = false,
    val loading: Boolean = false,
    val onClick: () -> Unit,
)

@Composable
internal fun SiteDialog(
    state: BrowserWorkspaceState,
    actions: BrowserWorkspaceActions,
    dismiss: () -> Unit,
    onOpenTranslate: () -> Unit = {},
    onOpenSummary: () -> Unit = {},
    onOpenAutofill: () -> Unit = {},
    onOpenAiUserscript: () -> Unit = {},
) {
    val tab = state.activeTab ?: return
    val page = tab.url.toHttpUrlOrNull()
    val colors = LocalYuukaColors.current
    val context = LocalContext.current
    val locale = currentAppLocale()
    val view = state.activeWebView
    if (page == null || view == null) {
        GlassDialog(true, dismiss) {
            Text(stringResource(R.string.site_info_unavailable), style = YuukaType.bodyMedium, color = colors.textPrimary)
        }
        return
    }
    val host = page.host
    val rule = (if (tab.isIncognito) tab.privateSites else state.settings.sites)[host] ?: SiteSettings()
    val certificate = remember(view, page, tab.isLoading) {
        if (!tab.isLoading && page.isHttps && view.url?.toHttpUrlOrNull() == page) view.certificate?.x509Certificate else null
    }
    var details by remember { mutableStateOf(false) }
    var clearing by remember(view, page) { mutableStateOf(false) }
    if (clearing) {
        ClearBrowsingDataDialog(
            visible = true,
            site = page,
            incognito = tab.isIncognito,
            onDismiss = { clearing = false },
            onConfirm = { selection ->
                dismiss()
                actions.onClearSiteData(view, page, selection)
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
                val format = remember(locale) {
                    DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT, locale)
                }
                val fingerprint = remember(certificate) {
                    MessageDigest.getInstance("SHA-256").digest(certificate.encoded)
                        .joinToString(":") { "%02X".format(it) }
                }
                SelectionContainer {
                    Column(verticalArrangement = Arrangement.spacedBy(YuukaSpacing.sm)) {
                        listOf(
                            stringResource(R.string.site_cert_issued_to) to certificate.subjectX500Principal.name,
                            stringResource(R.string.site_cert_issued_by) to certificate.issuerX500Principal.name,
                            stringResource(R.string.site_cert_validity) to stringResource(
                                R.string.site_cert_validity_range,
                                format.format(certificate.notBefore),
                                format.format(certificate.notAfter),
                            ),
                            stringResource(R.string.site_cert_sig_alg) to certificate.sigAlgName,
                            stringResource(R.string.site_cert_sha256) to fingerprint,
                        ).forEach { (name, value) ->
                            Text(name, style = YuukaType.label, color = colors.textSecondary)
                            Text(value, style = YuukaType.body, color = colors.textPrimary)
                        }
                    }
                }
                GlassButton(stringResource(R.string.common_back), { details = false }, Modifier.fillMaxWidth(), tone = GlassButtonTone.Tonal)
                return@Column
            }
            if (!details) {
                val aiActions = buildList {
                    if (state.pluginStates[PluginIds.AI_TRANSLATE]?.enabled == true) {
                        val translateState = state.tabTranslateState
                        val translateLabel = when {
                            translateState == null -> stringResource(R.string.menu_ai_translate)
                            translateState.isTranslating && translateState.totalCount > 0 -> stringResource(
                                R.string.ai_translate_status_translating,
                                translateState.translatedCount,
                                translateState.totalCount,
                            )
                            translateState.isTranslating ->
                                stringResource(R.string.ai_translate_status_translating_init)
                            translateState.phase == TranslatePhase.Ready &&
                                translateState.translatedCount > 0 &&
                                translateState.displayMode != TranslateDisplayMode.Original ->
                                stringResource(R.string.ai_translate_status_done_short)
                            translateState.phase == TranslatePhase.Paused ->
                                stringResource(R.string.ai_translate_phase_paused)
                            else -> stringResource(R.string.menu_ai_translate)
                        }
                        val translateActive = translateState != null && (
                            translateState.isTranslating ||
                                (translateState.phase == TranslatePhase.Ready &&
                                    translateState.translatedCount > 0 &&
                                    translateState.displayMode != TranslateDisplayMode.Original)
                            )
                        add(
                            SiteAiAction(
                                icon = YuukaIcons.Language,
                                label = translateLabel,
                                active = translateActive,
                                loading = translateState?.isTranslating == true,
                                onClick = { dismiss(); onOpenTranslate() },
                            ),
                        )
                    }
                    if (state.pluginStates[PluginIds.AI_SUMMARY]?.enabled == true) {
                        add(
                            SiteAiAction(
                                icon = YuukaIcons.Ai,
                                label = stringResource(R.string.menu_ai_summary),
                                active = state.tabSummaryState?.isStreaming == true,
                                onClick = { dismiss(); onOpenSummary() },
                            ),
                        )
                    }
                    if (state.pluginStates[PluginIds.AI_AUTOFILL]?.enabled == true) {
                        add(
                            SiteAiAction(
                                icon = YuukaIcons.Edit,
                                label = stringResource(R.string.menu_ai_autofill),
                                onClick = { dismiss(); onOpenAutofill() },
                            ),
                        )
                    }
                    if (state.pluginStates[PluginIds.AI_USERSCRIPT]?.enabled == true) {
                        val usState = state.tabAiUserscriptState
                        val usRunning = usState?.activeSession?.running == true
                        val usPreviewing = usState?.previewActive == true
                        add(
                            SiteAiAction(
                                icon = YuukaIcons.Code,
                                label = stringResource(
                                    if (usPreviewing) R.string.ai_userscript_previewing
                                    else R.string.menu_ai_userscript,
                                ),
                                active = usRunning || usPreviewing,
                                loading = usRunning,
                                onClick = { dismiss(); onOpenAiUserscript() },
                            ),
                        )
                    }
                }
                if (aiActions.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(YuukaSpacing.sm)) {
                        aiActions.chunked(2).forEach { rowItems ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
                            ) {
                                rowItems.forEach { item ->
                                    SiteAiActionTile(
                                        action = item,
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                                if (rowItems.size == 1 && aiActions.size > 2) {
                                    Spacer(Modifier.weight(1f))
                                }
                            }
                        }
                    }
                    HorizontalDivider(color = colors.divider, thickness = 0.5.dp)
                }
            }
            if (certificate != null) {
                SettingActionRow(YuukaIcons.Lock, stringResource(R.string.site_view_cert), { details = true }, valueBadge = "HTTPS")
            } else {
                Text(
                    stringResource(
                        when {
                            !page.isHttps -> R.string.site_http_insecure
                            tab.isLoading -> R.string.site_loading
                            else -> R.string.site_cert_unavailable
                        },
                    ),
                    color = colors.textSecondary, style = YuukaType.body,
                )
            }
            HorizontalDivider(color = colors.divider, thickness = 0.5.dp)
            SettingSwitchRow(YuukaIcons.Image, stringResource(R.string.site_load_images), !rule.blockImages, { enabled ->
                actions.onUpdateSite(host) { it.copy(blockImages = !enabled) }
                actions.onShowToast(context.getString(R.string.site_reload_to_apply))
            })
            if (state.settings.acceptCookies) {
                SettingSwitchRow(YuukaIcons.Shield, stringResource(R.string.settings_block_third_party_cookies),
                    rule.blockThirdParty ?: state.settings.blockThirdPartyCookies, { blocked ->
                        actions.onUpdateSite(host) { it.copy(blockThirdParty = blocked) }
                    })
            }
            val percent = rule.textZoom ?: state.settings.textZoomPercent
            var zoom by remember(percent) { mutableIntStateOf(percent) }
            val zoomDesc = stringResource(R.string.site_text_zoom_desc)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.settings_text_zoom), Modifier.weight(1f), style = YuukaType.bodyMedium, color = colors.textPrimary)
                ValueChip("$zoom%")
            }
            GlassSlider(
                zoom.toFloat(), modifier = Modifier.semantics { contentDescription = zoomDesc },
                onValueChange = { zoom = (it / 5).roundToInt() * 5 },
                valueRange = 50f..200f,
                onValueChangeFinished = { actions.onUpdateSite(host) { it.copy(textZoom = zoom) } },
            )
            if (rule != SiteSettings()) {
                if (rule.blockedImages.isNotEmpty()) {
                    val count = rule.blockedImages.size
                    SettingActionRow(
                        YuukaIcons.Shield,
                        stringResource(R.string.site_unblock_images),
                        {
                            actions.onUpdateSite(host) { it.copy(blockedImages = emptySet()) }
                            actions.onShowToast(context.getString(R.string.site_images_unblocked))
                        },
                        valueBadge = pluralStringResource(R.plurals.site_blocked_images_count, count, count),
                        showChevron = false,
                    )
                }
                GlassButton(stringResource(R.string.site_reset_defaults), { actions.onUpdateSite(host) { SiteSettings() } },
                    Modifier.fillMaxWidth(), tone = GlassButtonTone.Tonal)
            }
            HorizontalDivider(color = colors.divider, thickness = 0.5.dp)
            SettingActionRow(YuukaIcons.Trash, stringResource(R.string.site_clear_data), { clearing = true }, iconTint = colors.danger)
        }
    }
}

@Composable
private fun SiteAiActionTile(
    action: SiteAiAction,
    modifier: Modifier = Modifier,
) {
    val colors = LocalYuukaColors.current
    val contentColor = if (action.active) colors.accent else colors.textPrimary
    Row(
        modifier = modifier
            .heightIn(min = 48.dp)
            .clip(YuukaShapes.control)
            .background(if (action.active) colors.accentSoft else colors.surfaceElevated)
            .clickable(role = Role.Button, onClick = action.onClick)
            .padding(horizontal = YuukaSpacing.md, vertical = YuukaSpacing.sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.sm, Alignment.CenterHorizontally),
    ) {
        if (action.loading) {
            CircularProgressIndicator(
                modifier = Modifier.size(15.dp),
                strokeWidth = 1.8.dp,
                color = colors.accent,
            )
        } else {
            Icon(
                imageVector = action.icon,
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(18.dp),
            )
        }
        Text(
            text = action.label,
            color = contentColor,
            style = YuukaType.label,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
