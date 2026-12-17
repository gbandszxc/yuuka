package com.github.gbandszxc.yuuka.ui.screens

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
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.github.gbandszxc.yuuka.plugin.PluginIds
import com.github.gbandszxc.yuuka.plugin.PluginRuntimeState
import com.github.gbandszxc.yuuka.ui.components.GlassButton
import com.github.gbandszxc.yuuka.ui.components.GlassButtonTone
import com.github.gbandszxc.yuuka.ui.components.GlassCard
import com.github.gbandszxc.yuuka.ui.components.GlassDialog
import com.github.gbandszxc.yuuka.ui.components.GlassSwitch
import com.github.gbandszxc.yuuka.ui.components.GlassTextField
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
    onTogglePlugin: (pluginId: String, enabled: Boolean) -> Unit,
    onUpdatePluginConfig: (pluginId: String, configJson: String) -> Unit,
    onShowToast: (String) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalYuukaColors.current
    var configuringPlugin by remember { mutableStateOf<PluginRuntimeState?>(null) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .yuukaCanvasBackdrop(),
    ) {
        GlassTopBar(
            title = "插件中心",
            onBack = onBack,
            actions = {
                val enabledCount = plugins.count { it.enabled }
                ValueChip(
                    text = "$enabledCount/${plugins.size} 已启用",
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
            verticalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
        ) {
            items(plugins, key = { it.id }) { plugin ->
                GlassCard(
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
                            text = plugin.name,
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
                                    .clickable { configuringPlugin = plugin },
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = YuukaIcons.Settings,
                                    contentDescription = "插件设置",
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
            PluginIds.ADBLOCK -> AdBlockConfigDialog(
                plugin = targetConfig,
                onDismiss = { configuringPlugin = null },
                onSave = { nextJson ->
                    onUpdatePluginConfig(targetConfig.id, nextJson)
                    configuringPlugin = null
                    onShowToast("广告拦截规则已保存")
                },
            )

            PluginIds.APPLINK_GUARD -> AppLinkGuardConfigDialog(
                plugin = targetConfig,
                onDismiss = { configuringPlugin = null },
                onSave = { nextJson ->
                    onUpdatePluginConfig(targetConfig.id, nextJson)
                    configuringPlugin = null
                    onShowToast("外链协议白名单已保存")
                },
            )

            else -> configuringPlugin = null
        }
    }
}

@Composable
private fun AdBlockConfigDialog(
    plugin: PluginRuntimeState,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit,
) {
    val colors = LocalYuukaColors.current
    val initialBlocked = remember(plugin.configJson) {
        extractJsonStringList(plugin.configJson, "customDomains", "blockedDomains").joinToString("\n")
    }
    val initialAllowed = remember(plugin.configJson) {
        extractJsonStringList(plugin.configJson, "allowDomains", "whitelist").joinToString("\n")
    }
    var customDomainsText by remember(plugin.configJson) { mutableStateOf(initialBlocked) }
    var allowDomainsText by remember(plugin.configJson) { mutableStateOf(initialAllowed) }

    GlassDialog(
        visible = true,
        onDismissRequest = onDismiss,
    ) {
        Text(plugin.name, color = colors.textPrimary, style = YuukaType.headline)
        Spacer(Modifier.height(YuukaSpacing.md))

        Text("自定义屏蔽域名", color = colors.textSecondary, style = YuukaType.label)
        Spacer(Modifier.height(YuukaSpacing.xs))
        GlassTextField(
            value = customDomainsText,
            onValueChange = { customDomainsText = it },
            placeholder = "每行一个域名，例如 ad.example.com",
            singleLine = false,
            maxLines = 5,
            modifier = Modifier.fillMaxWidth(),
        )

        Spacer(Modifier.height(YuukaSpacing.md))

        Text("放行白名单域名", color = colors.textSecondary, style = YuukaType.label)
        Spacer(Modifier.height(YuukaSpacing.xs))
        GlassTextField(
            value = allowDomainsText,
            onValueChange = { allowDomainsText = it },
            placeholder = "每行一个域名，例如 example.com",
            singleLine = false,
            maxLines = 5,
            modifier = Modifier.fillMaxWidth(),
        )

        Spacer(Modifier.height(YuukaSpacing.xl))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.md),
        ) {
            GlassButton(
                text = "取消",
                tone = GlassButtonTone.Tonal,
                onClick = onDismiss,
                modifier = Modifier.weight(1f),
            )
            GlassButton(
                text = "保存",
                onClick = {
                    val blocked = splitDomainLines(customDomainsText)
                    val allowed = splitDomainLines(allowDomainsText)
                    val json = JSONObject()
                        .put("customDomains", JSONArray(blocked))
                        .put("allowDomains", JSONArray(allowed))
                        .toString()
                    onSave(json)
                },
                modifier = Modifier.weight(1f),
            )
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
        Text(plugin.name, color = colors.textPrimary, style = YuukaType.headline)
        Spacer(Modifier.height(YuukaSpacing.md))

        Text("允许唤醒的协议名", color = colors.textSecondary, style = YuukaType.label)
        Spacer(Modifier.height(YuukaSpacing.xs))
        GlassTextField(
            value = schemesText,
            onValueChange = { schemesText = it },
            placeholder = "每行一个协议，例如 bilibili / weixin",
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
                text = "取消",
                tone = GlassButtonTone.Tonal,
                onClick = onDismiss,
                modifier = Modifier.weight(1f),
            )
            GlassButton(
                text = "保存",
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

private fun extractJsonStringList(configJson: String, vararg keys: String): List<String> = runCatching {
    val obj = JSONObject(configJson.ifBlank { "{}" })
    for (key in keys) {
        val arr = obj.optJSONArray(key) ?: continue
        return@runCatching List(arr.length()) { idx -> arr.optString(idx) }.filter { it.isNotBlank() }
    }
    emptyList()
}.getOrDefault(emptyList())

private fun splitDomainLines(raw: String): List<String> = raw
    .split('\n', ',', ';', ' ')
    .map { it.trim() }
    .filter { it.isNotEmpty() }
    .distinct()
