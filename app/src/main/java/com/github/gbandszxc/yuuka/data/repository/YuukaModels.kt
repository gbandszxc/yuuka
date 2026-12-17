package com.github.gbandszxc.yuuka.data.repository

import java.net.URLEncoder

enum class ThemeMode {
    System,
    Light,
    Dark,
}

enum class MotionSpeedPreset(val durationScale: Float) {
    Snappy(0.75f),
    Balanced(1.0f),
    Gentle(1.25f),
}

enum class SearchEngine(val displayName: String, val searchUrlTemplate: String) {
    Bing("Bing", "https://www.bing.com/search?q=%s"),
    Google("Google", "https://www.google.com/search?q=%s"),
    DuckDuckGo("DuckDuckGo", "https://duckduckgo.com/?q=%s"),
    Baidu("Baidu", "https://www.baidu.com/s?wd=%s"),
    Custom("Custom", "");

    fun buildSearchUrl(query: String, customSearchUrl: String): String {
        val encoded = URLEncoder.encode(query, Charsets.UTF_8.name())
        if (this != Custom) {
            return searchUrlTemplate.replace("%s", encoded)
        }
        val custom = customSearchUrl.trim()
        if (custom.isEmpty()) {
            return Bing.searchUrlTemplate.replace("%s", encoded)
        }
        return when {
            "%s" in custom -> custom.replace("%s", encoded)
            "{searchTerms}" in custom -> custom.replace("{searchTerms}", encoded)
            else -> "$custom$encoded"
        }
    }
}

enum class UserAgentMode {
    Mobile,
    Desktop,
    Custom,
}

object MenuActionCatalog {
    const val NEW_TAB = "new_tab"
    const val INCOGNITO = "incognito"
    const val BOOKMARK_PAGE = "bookmark_page"
    const val DESKTOP_UA = "desktop_ua"
    const val FIND_IN_PAGE = "find_in_page"
    const val RELOAD = "reload"
    const val SHARE = "share"
    const val COPY_URL = "copy_url"
    const val HOME_CUSTOMIZE = "home_customize"
    const val CLEAR_DATA = "clear_data"

    val defaultIds: List<String> = listOf(
        NEW_TAB,
        INCOGNITO,
        BOOKMARK_PAGE,
        DESKTOP_UA,
        FIND_IN_PAGE,
        RELOAD,
        SHARE,
        COPY_URL,
    )

    val allIds: List<String> = listOf(
        NEW_TAB,
        INCOGNITO,
        BOOKMARK_PAGE,
        DESKTOP_UA,
        FIND_IN_PAGE,
        RELOAD,
        SHARE,
        COPY_URL,
        HOME_CUSTOMIZE,
        CLEAR_DATA,
    )

    private val validSet = allIds.toSet()

    fun sanitize(rawCsv: String): List<String> {
        if (rawCsv.isBlank()) return emptyList()
        return rawCsv.split(',')
            .map { it.trim() }
            .filter { it in validSet }
            .distinct()
    }
}

data class ClearDataSelection(
    val clearHistory: Boolean = true,
    val clearCache: Boolean = true,
    val clearCookies: Boolean = false,
    val clearSiteStorage: Boolean = false,
    val clearFormData: Boolean = false,
    val clearDownloadRecords: Boolean = false,
) {
    val hasAnySelected: Boolean
        get() = clearHistory ||
            clearCache ||
            clearCookies ||
            clearSiteStorage ||
            clearFormData ||
            clearDownloadRecords
}

data class BrowserSettings(
    val themeMode: ThemeMode = ThemeMode.System,
    val motionPreset: MotionSpeedPreset = MotionSpeedPreset.Balanced,
    val searchEngine: SearchEngine = SearchEngine.Bing,
    val customSearchUrl: String = "",
    val defaultUaMode: UserAgentMode = UserAgentMode.Mobile,
    val customUa: String = "",
    val autoHideToolbar: Boolean = true,
    val textZoomPercent: Int = 100,
    val javaScriptEnabled: Boolean = true,
    val acceptCookies: Boolean = true,
    val doNotTrack: Boolean = false,
    val blockThirdPartyCookies: Boolean = false,
    val homeShowLogo: Boolean = true,
    val homeGridColumns: Int = 5,
    val homeGridRows: Int = 3,
    val homeWallpaperFileName: String? = null,
    val homeWallpaperUpdatedAt: Long = 0L,
    val menuActionIds: List<String> = MenuActionCatalog.defaultIds,
    val updatedAt: Long = 0L,
)

data class SyncResult(
    val success: Boolean,
    val message: String,
    val syncedAt: Long = System.currentTimeMillis(),
    val uploadedCount: Int = 0,
    val downloadedCount: Int = 0,
)

data class UserProfile(
    val nickname: String = "Yuuka",
    val bio: String = "",
    val avatarFileName: String? = null,
    val avatarPath: String? = null,
    val updatedAt: Long = 0L,
)

data class WebDavConfigSummary(
    val presetId: String,
    val serverUrl: String,
    val remotePath: String,
    val username: String,
    val hasPassword: Boolean,
    val syncSettings: Boolean,
    val syncBookmarks: Boolean,
    val syncProfile: Boolean,
    val syncUserscripts: Boolean,
    val syncHome: Boolean = true,
    val lastSyncAt: Long?,
    val lastSyncStatus: String?,
)

data class WebDavConfigEditable(
    val presetId: String,
    val serverUrl: String,
    val remotePath: String,
    val username: String,
    val password: String,
    val syncSettings: Boolean,
    val syncBookmarks: Boolean,
    val syncProfile: Boolean,
    val syncUserscripts: Boolean,
    val syncHome: Boolean = true,
    val lastSyncAt: Long?,
    val lastSyncStatus: String?,
)
