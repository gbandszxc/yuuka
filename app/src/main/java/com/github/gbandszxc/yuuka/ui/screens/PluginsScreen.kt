package com.github.gbandszxc.yuuka.ui.screens

import android.content.Context
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.runtime.rememberCoroutineScope
import com.github.gbandszxc.yuuka.plugin.AdRuleSource
import com.github.gbandszxc.yuuka.ui.components.GlassCard
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.github.gbandszxc.yuuka.R
import com.github.gbandszxc.yuuka.i18n.AppLocale
import com.github.gbandszxc.yuuka.plugin.AdRuleError
import com.github.gbandszxc.yuuka.plugin.AdRuleException
import com.github.gbandszxc.yuuka.plugin.PluginIds
import com.github.gbandszxc.yuuka.plugin.PluginRuntimeState
import com.github.gbandszxc.yuuka.ui.components.GlassButton
import com.github.gbandszxc.yuuka.ui.components.GlassButtonTone
import com.github.gbandszxc.yuuka.ui.components.GroupedListRow
import com.github.gbandszxc.yuuka.ui.components.GlassDialog
import com.github.gbandszxc.yuuka.ui.components.GlassSwitch
import com.github.gbandszxc.yuuka.ui.components.GlassTextField
import com.github.gbandszxc.yuuka.ui.components.CardHeading
import com.github.gbandszxc.yuuka.ui.components.GlassTopBar
import com.github.gbandszxc.yuuka.ui.components.ValueChip
import com.github.gbandszxc.yuuka.ui.theme.LocalYuukaColors
import com.github.gbandszxc.yuuka.ui.theme.YuukaIcons
import com.github.gbandszxc.yuuka.ui.theme.YuukaShapes
import com.github.gbandszxc.yuuka.ui.theme.YuukaSpacing
import com.github.gbandszxc.yuuka.ui.theme.YuukaType
import com.github.gbandszxc.yuuka.ui.theme.yuukaCanvasBackdrop
import org.json.JSONArray
import org.json.JSONObject

@Composable
fun PluginsScreen(
    plugins: List<PluginRuntimeState>,
    openAdBlock: Boolean,
    onTogglePlugin: (pluginId: String, enabled: Boolean) -> Unit,
    onUpdatePluginConfig: (pluginId: String, configJson: String) -> Unit,
    onShowToast: (String) -> Unit,
    onBack: () -> Unit,
    onOpenAdBlock: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val colors = LocalYuukaColors.current
    val adBlockSavedMessage = stringResource(R.string.toast_adblock_saved)
    val appLinkWhitelistSavedMessage = stringResource(R.string.toast_applink_whitelist_saved)
    var configuringPlugin by remember { mutableStateOf<PluginRuntimeState?>(null) }
    val adBlock = if (openAdBlock) plugins.find { it.id == PluginIds.ADBLOCK }
        else configuringPlugin?.takeIf { it.id == PluginIds.ADBLOCK }
    adBlock?.let { plugin ->
        val dismiss = { if (openAdBlock) onBack() else configuringPlugin = null }
        AdBlockSettings(plugin, onShowToast, onDismiss = dismiss) { json ->
            onUpdatePluginConfig(plugin.id, json)
            dismiss()
            onShowToast(adBlockSavedMessage)
        }
        return
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .yuukaCanvasBackdrop(),
    ) {
        GlassTopBar(
            title = stringResource(R.string.settings_plugin_center),
            onBack = onBack,
            actions = {
                val enabledCount = plugins.count { it.enabled }
                ValueChip(
                    text = stringResource(R.string.plugins_enabled_counter, enabledCount, plugins.size),
                    tint = if (enabledCount > 0) colors.accentSoft else colors.surfaceElevated,
                    textColor = if (enabledCount > 0) colors.accent else colors.textSecondary,
                )
            },
        )

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = YuukaSpacing.lg,
                end = YuukaSpacing.lg,
                bottom = YuukaSpacing.xxl,
            ),
        ) {
            itemsIndexed(plugins, key = { _, item -> item.id }) { index, plugin ->
                GroupedListRow(index, plugins.size,
                    onClick = { onTogglePlugin(plugin.id, !plugin.enabled) },
                    contentPadding = PaddingValues(horizontal = YuukaSpacing.lg, vertical = YuukaSpacing.md),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(YuukaShapes.chip)
                                .background(if (plugin.enabled) colors.accentSoft else colors.surfaceElevated),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = pluginIcon(plugin.iconKey),
                                contentDescription = null,
                                tint = if (plugin.enabled) colors.accent else colors.textSecondary,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                        Spacer(Modifier.width(YuukaSpacing.md))
                        Text(
                            text = stringResource(AppLocale.pluginNameRes(plugin.id)),
                            color = colors.textPrimary,
                            style = YuukaType.title,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        if (plugin.hasSettings) {
                            Spacer(Modifier.width(YuukaSpacing.xs))
                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(YuukaShapes.pill)
                                    .background(colors.surfaceElevated)
                                    .clickable {
                                        if (plugin.id == PluginIds.ADBLOCK && !openAdBlock) onOpenAdBlock()
                                        else configuringPlugin = plugin
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = YuukaIcons.Settings,
                                    contentDescription = stringResource(R.string.plugin_settings_desc),
                                    tint = colors.textSecondary,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                        Spacer(Modifier.width(YuukaSpacing.sm))
                        GlassSwitch(
                            checked = plugin.enabled,
                            onCheckedChange = { next -> onTogglePlugin(plugin.id, next) },
                        )
                    }
                }
            }
            item {
                Spacer(Modifier.navigationBarsPadding())
            }
        }
    }

    val targetConfig = configuringPlugin
    if (targetConfig != null) {
        when (targetConfig.id) {
            PluginIds.APPLINK_GUARD -> AppLinkGuardConfigDialog(
                plugin = targetConfig,
                onDismiss = { configuringPlugin = null },
                onSave = { nextJson ->
                    onUpdatePluginConfig(targetConfig.id, nextJson)
                    configuringPlugin = null
                    onShowToast(appLinkWhitelistSavedMessage)
                },
            )

            else -> configuringPlugin = null
        }
    }
}

@Composable
private fun AdBlockSettings(
    plugin: PluginRuntimeState,
    onShowToast: (String) -> Unit,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit,
) {
    val colors = LocalYuukaColors.current
    val context = LocalContext.current
    val tooManyRulesMessage = stringResource(R.string.adblock_error_too_many_rules)
    val parsedConfig by androidx.compose.runtime.produceState(
        initialValue = Triple("", "", emptySet<String>()),
        key1 = plugin.configJson,
    ) {
        value = withContext(Dispatchers.Default) {
            val obj = runCatching { JSONObject(plugin.configJson.ifBlank { "{}" }) }.getOrNull()
            val blocked = obj?.let { extractJsonStringList(it, "customDomains", "blockedDomains").joinToString("\n") }.orEmpty()
            val allowed = obj?.let { extractJsonStringList(it, "allowDomains", "whitelist").joinToString("\n") }.orEmpty()
            val subs = obj?.let { extractJsonStringList(it, "subscriptions").toSet() }.orEmpty()
            Triple(blocked, allowed, subs)
        }
    }
    var customDomainsText by remember(plugin.configJson, parsedConfig.first) { mutableStateOf(parsedConfig.first) }
    var allowDomainsText by remember(plugin.configJson, parsedConfig.second) { mutableStateOf(parsedConfig.second) }

    val scope = rememberCoroutineScope()
    var selected by remember(plugin.configJson, parsedConfig.third) { mutableStateOf(parsedConfig.third) }
    var saving by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().yuukaCanvasBackdrop()) {
        GlassTopBar(stringResource(R.string.plugin_adblock), onBack = onDismiss)
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(YuukaSpacing.lg)) {
            GlassCard {
                CardHeading(
                    stringResource(R.string.adblock_subscriptions_heading),
                    Modifier.padding(start = YuukaSpacing.lg, top = YuukaSpacing.lg, bottom = YuukaSpacing.xs),
                )
                AdRuleSource.entries.forEach { source ->
                    val checked = source.name in selected
                    Row(
                        Modifier.fillMaxWidth().clickable(enabled = !saving) {
                            selected = if (checked) selected - source.name else selected + source.name
                        }.padding(horizontal = YuukaSpacing.lg, vertical = 15.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            AppLocale.adRuleSourceLabel(source, context),
                            color = colors.textPrimary,
                            style = YuukaType.body,
                            modifier = Modifier.weight(1f),
                        )
                        Checkbox(checked, null)
                    }
                }
            }
            Spacer(Modifier.height(YuukaSpacing.lg))
            GlassCard(contentPadding = PaddingValues(YuukaSpacing.lg)) {
                CardHeading(stringResource(R.string.adblock_blocked_heading))
                Spacer(Modifier.height(YuukaSpacing.sm))
                GlassTextField(
                    value = customDomainsText,
                    onValueChange = { customDomainsText = it },
                    placeholder = stringResource(R.string.adblock_blocked_placeholder),
                    singleLine = false,
                    maxLines = 5,
                    modifier = Modifier.fillMaxWidth(),
                )

                Spacer(Modifier.height(YuukaSpacing.lg))

                CardHeading(stringResource(R.string.adblock_allowed_heading))
                Spacer(Modifier.height(YuukaSpacing.sm))
                GlassTextField(
                    value = allowDomainsText,
                    onValueChange = { allowDomainsText = it },
                    placeholder = stringResource(R.string.adblock_allowed_placeholder),
                    singleLine = false,
                    maxLines = 5,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            Spacer(Modifier.height(YuukaSpacing.xl))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.md),
            ) {
                GlassButton(
                    text = stringResource(R.string.common_cancel),
                    tone = GlassButtonTone.Tonal,
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f),
                )
                GlassButton(
                    text = if (saving) {
                        stringResource(R.string.common_downloading_ellipsis)
                    } else {
                        stringResource(R.string.common_save)
                    },
                    enabled = !saving,
                    onClick = {
                        saving = true
                        scope.launch {
                            try {
                                val json = withContext(Dispatchers.IO) {
                                    val domains = AdRuleSource.entries.filter { it.name in selected }
                                        .flatMapTo(mutableSetOf()) { it.download() }
                                    JSONObject()
                                        .put("customDomains", JSONArray(splitDomainLines(customDomainsText)))
                                        .put("allowDomains", JSONArray(splitDomainLines(allowDomainsText)))
                                        .put("subscriptions", JSONArray(selected))
                                        .put("subscribedDomains", JSONArray(domains))
                                        .toString().also {
                                            check(it.toByteArray().size < 1_500_000) { tooManyRulesMessage }
                                        }
                                }
                                onSave(json)
                            } catch (e: kotlinx.coroutines.CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                onShowToast(
                                    context.getString(
                                        R.string.toast_adblock_save_failed,
                                        adblockErrorReason(e, context),
                                    ),
                                )
                            } finally {
                                saving = false
                            }
                        }
                    },
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun AppLinkGuardConfigDialog(
    plugin: PluginRuntimeState,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit,
) {
    val colors = LocalYuukaColors.current
    val initialAllowed = remember(plugin.configJson) {
        extractJsonStringList(plugin.configJson, "allowedSchemes").joinToString("\n")
    }
    var schemesText by remember(plugin.configJson) { mutableStateOf(initialAllowed) }

    GlassDialog(
        visible = true,
        onDismissRequest = onDismiss,
    ) {
        Text(stringResource(AppLocale.pluginNameRes(plugin.id)), color = colors.textPrimary, style = YuukaType.headline)
        Spacer(Modifier.height(YuukaSpacing.md))

        Text(stringResource(R.string.applink_allowed_schemes), color = colors.textSecondary, style = YuukaType.label)
        Spacer(Modifier.height(YuukaSpacing.xs))
        GlassTextField(
            value = schemesText,
            onValueChange = { schemesText = it },
            placeholder = stringResource(R.string.applink_schemes_placeholder),
            singleLine = false,
            maxLines = 6,
            modifier = Modifier.fillMaxWidth(),
        )

        Spacer(Modifier.height(YuukaSpacing.xl))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.md),
        ) {
            GlassButton(
                text = stringResource(R.string.common_cancel),
                tone = GlassButtonTone.Tonal,
                onClick = onDismiss,
                modifier = Modifier.weight(1f),
            )
            GlassButton(
                text = stringResource(R.string.common_save),
                onClick = {
                    val schemes = splitDomainLines(schemesText).map {
                        it.lowercase().removeSuffix("://")
                    }
                    val json = JSONObject()
                        .put("allowedSchemes", JSONArray(schemes))
                        .toString()
                    onSave(json)
                },
                modifier = Modifier.weight(1f),
            )
        }
    }
}

private fun pluginIcon(iconKey: String): ImageVector = when (iconKey) {
    "shield" -> YuukaIcons.Shield
    "article" -> YuukaIcons.Reader
    "terminal" -> YuukaIcons.Script
    "movie" -> YuukaIcons.MediaPlay
    "dark_mode" -> YuukaIcons.SunMoon
    "content_copy" -> YuukaIcons.Copy
    "link_off" -> YuukaIcons.Lock
    else -> YuukaIcons.Plugin
}

private fun extractJsonStringList(obj: JSONObject, vararg keys: String): List<String> {
    for (key in keys) {
        val arr = obj.optJSONArray(key) ?: continue
        return List(arr.length()) { idx -> arr.optString(idx) }.filter { it.isNotBlank() }
    }
    return emptyList()
}

private fun extractJsonStringList(configJson: String, vararg keys: String): List<String> = runCatching {
    extractJsonStringList(JSONObject(configJson.ifBlank { "{}" }), *keys)
}.getOrDefault(emptyList())

private fun splitDomainLines(raw: String): List<String> = raw
    .split('\n', ',', ';', ' ')
    .map { it.trim() }
    .filter { it.isNotEmpty() }
    .distinct()

private fun adblockErrorReason(error: Exception, context: Context): String =
    when (error) {
        is AdRuleException -> when (error.error) {
            AdRuleError.Http -> context.getString(R.string.adblock_error_http, error.httpCode)
            AdRuleError.FileTooLarge -> context.getString(R.string.adblock_error_file_too_large)
            AdRuleError.EmptyDomains -> context.getString(R.string.adblock_error_empty)
        }
        else -> context.getString(R.string.adblock_error_check_network)
    }
