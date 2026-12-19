package com.github.gbandszxc.yuuka.i18n

import android.app.LocaleManager
import android.content.Context
import android.os.LocaleList
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalConfiguration
import com.github.gbandszxc.yuuka.R
import com.github.gbandszxc.yuuka.data.repository.AppLanguage
import com.github.gbandszxc.yuuka.data.repository.HomeTextColor
import com.github.gbandszxc.yuuka.data.repository.ScriptCheckInterval
import com.github.gbandszxc.yuuka.plugin.AdRuleSource
import com.github.gbandszxc.yuuka.plugin.PluginIds
import java.util.Locale

object AppLocale {
    private val defaultQuickDialTitles: Map<String, Set<String>> = mapOf(
        "bookmarks" to setOf("书签", "Bookmarks"),
        "history" to setOf("历史记录", "History"),
        "downloads" to setOf("下载", "Downloads"),
        "userscripts" to setOf("油猴脚本", "Userscripts"),
        "plugins" to setOf("扩展插件", "Extensions"),
        "incognito" to setOf("无痕标签", "Incognito Tab"),
        "settings" to setOf("设置", "Settings"),
        "accounts" to setOf("账号与同步", "Account & Sync"),
    )

    fun toLocaleList(language: AppLanguage): LocaleList =
        language.localeTag?.let { LocaleList.forLanguageTags(it) } ?: LocaleList.getEmptyLocaleList()

    fun fromLocaleList(locales: LocaleList): AppLanguage {
        if (locales.isEmpty) return AppLanguage.Auto
        return when (locales.get(0)?.language?.lowercase(Locale.ROOT)) {
            "zh" -> AppLanguage.Chinese
            "en" -> AppLanguage.English
            else -> AppLanguage.Auto
        }
    }

    fun readSystemOverride(context: Context): AppLanguage {
        val manager = context.getSystemService(LocaleManager::class.java) ?: return AppLanguage.Auto
        return fromLocaleList(manager.applicationLocales)
    }

    fun sync(context: Context, language: AppLanguage) {
        val manager = context.getSystemService(LocaleManager::class.java) ?: return
        val target = toLocaleList(language)
        if (manager.applicationLocales != target) {
            manager.applicationLocales = target
        }
    }

    fun userscriptLocaleTag(locale: Locale): String =
        if (locale.language.equals("zh", ignoreCase = true)) "zh-CN" else "en"

    fun activeLocale(context: Context): Locale {
        val locales = context.resources.configuration.locales
        return if (locales.isEmpty) Locale.getDefault() else locales.get(0) ?: Locale.getDefault()
    }

    @StringRes
    fun pluginNameRes(pluginId: String): Int = when (pluginId) {
        PluginIds.ADBLOCK -> R.string.plugin_adblock
        PluginIds.READER -> R.string.plugin_reader
        PluginIds.DEVTOOLS -> R.string.plugin_devtools
        PluginIds.MEDIA_SNIFFER -> R.string.plugin_media_sniffer
        PluginIds.WEB_DARK -> R.string.plugin_web_dark
        PluginIds.UNLOCK_COPY_ZOOM -> R.string.plugin_unlock_copy_zoom
        PluginIds.APPLINK_GUARD -> R.string.plugin_applink_guard
        else -> R.string.plugin_adblock
    }

    @StringRes
    fun webDavPresetNameRes(presetId: String): Int = when (presetId) {
        "jianguoyun" -> R.string.webdav_preset_jianguoyun
        "koofr" -> R.string.webdav_preset_koofr
        "infinicloud" -> R.string.webdav_preset_infinicloud
        else -> R.string.webdav_preset_custom
    }

    @StringRes
    fun quickDialPresetTitleRes(presetId: String): Int = when (presetId) {
        "bookmarks" -> R.string.quick_dial_bookmarks
        "history" -> R.string.quick_dial_history
        "downloads" -> R.string.quick_dial_downloads
        "userscripts" -> R.string.quick_dial_userscripts
        "plugins" -> R.string.quick_dial_plugins
        "incognito" -> R.string.quick_dial_incognito
        "settings" -> R.string.quick_dial_settings
        "accounts" -> R.string.quick_dial_accounts
        else -> R.string.quick_dial_bookmarks
    }

    fun isDefaultQuickDialTitle(presetId: String, title: String): Boolean {
        val trimmed = title.trim()
        if (trimmed.isEmpty()) return true
        return defaultQuickDialTitles[presetId]?.contains(trimmed) == true
    }

    @StringRes
    fun homeTextColorLabelRes(color: HomeTextColor): Int = when (color) {
        HomeTextColor.Auto -> R.string.home_text_color_auto
        HomeTextColor.Light -> R.string.home_text_color_light
        HomeTextColor.Dark -> R.string.home_text_color_dark
    }

    @StringRes
    fun scriptCheckIntervalLabelRes(interval: ScriptCheckInterval): Int = when (interval) {
        ScriptCheckInterval.Manual -> R.string.script_interval_manual
        ScriptCheckInterval.SixHours -> R.string.script_interval_6h
        ScriptCheckInterval.Daily -> R.string.script_interval_daily
        ScriptCheckInterval.Weekly -> R.string.script_interval_weekly
    }

    internal fun adRuleSourceLabel(source: AdRuleSource, context: Context): String = when (source) {
        AdRuleSource.China -> "EasyList China"
        AdRuleSource.AdAway -> "AdAway"
        AdRuleSource.Autumn -> context.getString(R.string.adblock_source_autumn)
    }
}

@Composable
fun currentAppLocale(): Locale {
    val locales = LocalConfiguration.current.locales
    return if (locales.isEmpty) Locale.getDefault() else locales.get(0) ?: Locale.getDefault()
}

@Composable
fun currentUserscriptLocaleTag(): String = AppLocale.userscriptLocaleTag(currentAppLocale())
